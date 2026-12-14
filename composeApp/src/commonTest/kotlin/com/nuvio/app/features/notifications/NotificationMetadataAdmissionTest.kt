package com.nuvio.app.features.notifications

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class NotificationMetadataAdmissionTest {
    @Test
    fun queuedRefreshKeepsItsOriginalProfileGeneration() = runTest {
        var generation = 1L
        var profile = 1
        var admitted = 0
        val mutex = Mutex(locked = true)
        fun enqueue() = async(start = CoroutineStart.UNDISPATCHED) {
            val queuedGeneration = generation
            val queuedProfile = profile
            mutex.withLock {
                requireNotificationMetadataAdmission {
                    generation == queuedGeneration && profile == queuedProfile
                }
                admitted++
            }
        }
        val stale = enqueue()
        generation++
        profile = 2
        val fresh = enqueue()
        mutex.unlock()
        assertFailsWith<CancellationException> { stale.await() }
        fresh.await()
        assertEquals(1, admitted)
        mutex.lock()
        val aba = enqueue()
        generation++
        profile = 1
        generation++
        profile = 2
        mutex.unlock()
        assertFailsWith<CancellationException> { aba.await() }
        assertEquals(1, admitted)
        mutex.lock()
        val valid = enqueue()
        mutex.unlock()
        valid.await()
        assertEquals(2, admitted)
    }

    @Test
    fun currentRefreshKeepsAllTargetsInOrder() = runTest {
        var count = 0
        val semaphore = Semaphore(4)
        val results = coroutineScope {
            (1..77).map { n ->
                async {
                    semaphore.withPermit {
                        withNotificationMetadataAdmission({ true }) { count++; n }
                    }
                }
            }.awaitAll()
        }
        assertEquals(77, count)
        assertEquals((1..77).toList(), results)
    }

    @Test
    fun staleBeforeFetchNeverCallsProvider() = runTest {
        var count = 0
        assertFailsWith<CancellationException> {
            withNotificationMetadataAdmission({ false }) { count++ }
        }
        assertEquals(0, count)
    }

    @Test
    fun staleAfterFetchCannotPublishResult() = runTest {
        var current = true
        assertFailsWith<CancellationException> {
            withNotificationMetadataAdmission({ current }) { current = false; 1 }
        }
    }

    @Test
    fun missingResultAndProviderFailureArePreserved() = runTest {
        val result: String? = withNotificationMetadataAdmission({ true }) { null }
        assertNull(result)
        val failure = IllegalStateException("fixture")
        assertSame(failure, assertFailsWith<IllegalStateException> {
            withNotificationMetadataAdmission({ true }) { throw failure }
        })
    }

    @Test
    fun cancelledCoroutineCannotStartFetch() = runTest {
        var count = 0
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            currentCoroutineContext().cancel()
            withNotificationMetadataAdmission({ true }) { count++ }
        }
        job.join()
        assertEquals(0, count)
        assertTrue(job.isCancelled)
    }

    @Test
    fun scopeInvalidationStopsQueuedMetadataWithoutSuppressingFreshRefresh() = runTest {
        var current = true
        var count = 0
        val fourStarted = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val semaphore = Semaphore(4)
        val refresh = async {
            coroutineScope {
                (1..77).map { n ->
                    async {
                        semaphore.withPermit {
                            withNotificationMetadataAdmission({ current }) {
                                count++
                                if (count == 4) fourStarted.complete(Unit)
                                release.await()
                                n
                            }
                        }
                    }
                }.awaitAll()
            }
        }
        fourStarted.await()
        current = false
        release.complete(Unit)
        assertFailsWith<CancellationException> { refresh.await() }
        assertEquals(4, count)
        current = true
        repeat(2) { withNotificationMetadataAdmission({ current }) { count++ } }
        assertEquals(6, count)
    }
}
