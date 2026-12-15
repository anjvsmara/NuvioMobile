package com.nuvio.app.features.anilist

import com.nuvio.app.features.tracking.buildTrackingMediaReference
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class AniListSafetyTest {
    private val media = AniListMedia(id = 42, episodes = 170, format = "TV")
    private val reference = buildTrackingMediaReference("series", "kitsu:123", "kitsu:123:10", seasonNumber = 1, episodeNumber = 10)
    private val remote = AniListEntry(id = 7, mediaId = 42, status = AniListListStatus.CURRENT, progress = 9, updatedAt = 100L, media = media)
    private val intent = AniListPendingCompletion(reference, 101_500L, 42, 7, 9, 100, AniListListStatus.CURRENT)

    @Test fun completionNeverReducesRemoteProgress() {
        for (progress in 0..170) {
            val decision = pendingCompletionDecision(intent, 42, 10, remote.copy(progress = progress), null)
            if (progress >= 10) assertEquals(PendingCompletionDecision.ACKNOWLEDGE, decision)
            else if (progress < 9) assertEquals(PendingCompletionDecision.CONFLICT, decision)
            else assertEquals(PendingCompletionDecision.SEND, decision)
        }
    }

    @Test fun newerManualResetOrDeletionWins() {
        assertEquals(PendingCompletionDecision.CONFLICT, pendingCompletionDecision(intent, 42, 10, remote.copy(progress = 0, updatedAt = 102), null))
        assertEquals(PendingCompletionDecision.CONFLICT, pendingCompletionDecision(intent, 42, 10, null, null))
        assertEquals(PendingCompletionDecision.CONFLICT, pendingCompletionDecision(intent, 42, 10, remote, 101_500L))
        assertEquals(PendingCompletionDecision.CONFLICT, pendingCompletionDecision(intent, 43, 10, remote, null))
        assertEquals(PendingCompletionDecision.CONFLICT, pendingCompletionDecision(intent, 42, 0, remote, null))
    }

    @Test fun alreadySavedWriteIsAcknowledgedAfterNetworkFailure() {
        assertEquals(PendingCompletionDecision.ACKNOWLEDGE, pendingCompletionDecision(intent, 42, 10, remote.copy(progress = 10, updatedAt = 103), null))
        assertEquals(PendingCompletionDecision.SEND, pendingCompletionDecision(intent.copy(knownUpdatedAt = 101), 42, 10, remote.copy(updatedAt = 101), null))
    }

    @Test fun outboxSurvivesStorageRoundTrip() {
        val snapshot = AniListSyncSnapshot(88, entries = listOf(remote), pendingCompletions = listOf(intent), manualWriteBarriers = mapOf(42L to 99L))
        val restored = aniListJson.decodeFromString(AniListSyncSnapshot.serializer(), aniListJson.encodeToString(AniListSyncSnapshot.serializer(), snapshot))
        assertEquals(88L, restored.viewerId)
        assertEquals(listOf(intent), restored.pendingCompletions)
        assertEquals(snapshot.manualWriteBarriers, restored.manualWriteBarriers)
    }

    private fun store(): AniListAuthStore = AniListAuthStore(object : AniListAuthPersistence {
        override fun read(profileId: Int): String? = null
        override fun write(profileId: Int, value: String?) {}
        override fun clear() {}
    }).also { it.authorize("test-token", null, it.scope()) }

    private fun chunk(id: Int, more: Boolean): String =
        """{"data":{"MediaListCollection":{"hasNextChunk":$more,"lists":[{"isCustomList":false,"entries":[{"id":$id,"mediaId":$id,"status":"CURRENT","progress":9,"updatedAt":100,"media":{"id":$id,"format":"TV"}}]}]}}}"""

    @Test fun collectionReadsAllChunksBeforeReturning() = runTest {
        var calls = 0
        val client = HttpClient(MockEngine {
            calls++
            respond(chunk(calls, calls == 1), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        })
        try {
            val store = store()
            val api = AniListApiClient(store, client, monotonicNow = { testScheduler.currentTime }) { 100_000L + testScheduler.currentTime }
            assertEquals(listOf(1L, 2L), api.collection(store.scope(), 88).map { it.mediaId })
            assertEquals(2, calls)
        } finally { client.close() }
    }

    @Test fun partialCollectionFailsInsteadOfReturningEmptyHistory() = runTest {
        val client = HttpClient(MockEngine {
            respond("""{"data":{"MediaListCollection":null},"errors":[{"message":"temporary failure"}]}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        })
        try {
            val store = store()
            val api = AniListApiClient(store, client, monotonicNow = { testScheduler.currentTime }) { 100_000L + testScheduler.currentTime }
            assertFailsWith<AniListApiException> { api.collection(store.scope(), 88) }
        } finally { client.close() }
    }

    @Test fun malformedProgressCannotBecomeZero() = runTest {
        val client = HttpClient(MockEngine {
            respond(chunk(1, false).replace("\"progress\":9,", ""), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        })
        try {
            val store = store()
            val api = AniListApiClient(store, client, monotonicNow = { testScheduler.currentTime }) { 100_000L + testScheduler.currentTime }
            assertFailsWith<AniListApiException> { api.collection(store.scope(), 88) }
        } finally { client.close() }
    }

    @Test fun rateLimitedMutationIsNotBlindlyReplayed() = runTest {
        var calls = 0
        val client = HttpClient(MockEngine {
            calls++
            respond("""{"errors":[{"message":"rate limited"}]}""", HttpStatusCode.TooManyRequests, headersOf(HttpHeaders.RetryAfter, "180"))
        })
        try {
            val store = store()
            val api = AniListApiClient(store, client, monotonicNow = { testScheduler.currentTime }) { 100_000L + testScheduler.currentTime }
            val error = assertFailsWith<AniListApiException> { api.saveEntry(store.scope(), 42, progress = 10) }
            assertEquals(429, error.status)
            assertTrue((error.retryAtEpochMs ?: 0) >= 280_000L)
            assertEquals(1, calls)
        } finally { client.close() }
    }
}
