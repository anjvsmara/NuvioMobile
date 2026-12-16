package com.nuvio.app.features.details

import kotlin.test.Test

class EpisodeTextRecoveryPolicyTest {
    @Test
    fun testFillBoth() {
        check(mergeEpisodeText("Episode 1", null, 1, EpisodeText("Actual", "Synopsis")) == EpisodeText("Actual", "Synopsis"))
    }

    @Test
    fun testPreserveComplete() {
        check(mergeEpisodeText("Original", "Existing", 1, EpisodeText("Other", "Other")) == EpisodeText("Original", "Existing"))
    }

    @Test
    fun testFillOnlyMissingSynopsis() {
        check(mergeEpisodeText("Original", "", 1, EpisodeText("Other", "Synopsis")) == EpisodeText("Original", "Synopsis"))
    }

    @Test
    fun testEmptyProviderPreservesData() {
        check(mergeEpisodeText("Episode 1", null, 1, EpisodeText(" ", " ")) == EpisodeText("Episode 1", null))
    }

    @Test
    fun testGenericExactNumber() {
        check(needsEpisodeTextRecovery("episode 2", "Existing", 2, true)); check(!needsEpisodeTextRecovery("Episode 3", "Existing", 2, true))
    }

    @Test
    fun testCompleteNoRecovery() {
        check(!needsEpisodeTextRecovery("Original", "Existing", 2, true))
    }

    @Test
    fun testInvalidNumber() {
        check(!needsEpisodeTextRecovery("", null, 0, true))
    }

    @Test
    fun testSuccessfulEmptyDistinctFromFailure() {
        val c=EpisodeTextRecoveryCache<String>(); c.success("a", emptyMap()); check(c.cached("a") == emptyMap<Int, EpisodeText>()); check(!c.canRequest("a", 1000000))
    }

    @Test
    fun testTransientCooldown() {
        val c=EpisodeTextRecoveryCache<String>(); c.failure("a", 1000, 1); check(!c.canRequest("a", 60999)); check(c.canRequest("a", 61000)); check(c.cached("a") == null)
    }

    @Test
    fun testHonorLongerHold() {
        val c=EpisodeTextRecoveryCache<String>(); c.failure("a", 1000, 180000); c.failure("a", 2000, 60000); check(!c.canRequest("a", 180999)); check(c.canRequest("a", 181000))
    }

    @Test
    fun testFailureNeverReplacesSuccess() {
        val c=EpisodeTextRecoveryCache<String>(); c.success("a", mapOf(1 to EpisodeText("A", null))); c.failure("a", 0); check(c.cached("a")?.get(1)?.title=="A")
    }

    @Test
    fun testSeparateScopedKeys() {
        val c=EpisodeTextRecoveryCache<String>(); c.success("a:season1:en", emptyMap()); check(c.canRequest("a:season2:en",0)); check(c.canRequest("a:season1:id",0)); check(c.canRequest("b:season1:en",0))
    }

    @Test
    fun testClearScope() {
        val c=EpisodeTextRecoveryCache<String>(); c.success("a", emptyMap()); c.clear(); check(c.canRequest("a",0))
    }

    @Test
    fun testBoundedCapacity() {
        val c=EpisodeTextRecoveryCache<String>(2); c.success("a", emptyMap()); c.success("b", emptyMap()); c.success("c", emptyMap()); check(c.canRequest("a",0)); check(!c.canRequest("b",0)); check(!c.canRequest("c",0))
    }

    @Test
    fun testActiveHoldsCannotBeEvicted() {
        val c=EpisodeTextRecoveryCache<String>(2); c.failure("a",0); c.failure("b",0); check(!c.canRequest("c",1)); c.success("c",emptyMap(),1); check(!c.canRequest("a",1)); check(!c.canRequest("b",1)); check(c.canRequest("c",60000)); c.success("c",emptyMap(),60000); check(c.cached("c") != null)
    }

    @Test
    fun testFutureAndUnknownDateNotAdmitted() {
        check(!needsEpisodeTextRecovery("Episode 9", null, 9, false)); check(!needsEpisodeTextRecovery("Episode 9", null, 9, null))
    }

    @Test
    fun test22Rows8AiredOnly() {
        val rows=(1..22).filter { needsEpisodeTextRecovery("Episode $it", null, it, it <= 8) }; check(rows==(1..8).toList()); val c=EpisodeTextRecoveryCache<String>(); c.success("s", (1..22).associateWith { EpisodeText("Title $it", if (it<=8) "Overview $it" else null) }, 0, rows.toSet()); check(c.cached("s",rows.toSet())?.size==8); check(!c.canRequest("s",1000000,rows.toSet()))
    }

    @Test
    fun testNewlyAiredRowCanRefreshOnce() {
        val c=EpisodeTextRecoveryCache<String>(); c.success("s", mapOf(1 to EpisodeText("One", "Overview"), 2 to EpisodeText("Episode 2", null)),0,setOf(1)); check(c.canRequest("s",1,setOf(1,2))); c.success("s",mapOf(2 to EpisodeText("Two", "New")),1,setOf(1,2)); check(c.cached("s",setOf(1,2))?.get(2)?.overview=="New"); check(c.cached("s",setOf(1))?.get(1)?.overview=="Overview"); check(!c.canRequest("s",1000000,setOf(1,2)))
    }

    @Test
    fun testNewReleaseCannotBypassActiveHold() {
        val c=EpisodeTextRecoveryCache<String>(); c.success("s",mapOf(1 to EpisodeText("One", "Existing")),0,setOf(1)); c.failure("s",1,60000,setOf(1,2)); check(!c.canRequest("s",2,setOf(1,2,3))); check(c.cached("s",setOf(1))?.get(1)?.overview=="Existing"); check(c.canRequest("s",60001,setOf(1,2,3)))
    }

    @Test
    fun testLegitimateBlankAiredIsCovered() {
        val c=EpisodeTextRecoveryCache<String>(); c.success("s",emptyMap(),0,setOf(1)); check(c.cached("s",setOf(1))==emptyMap<Int,EpisodeText>()); check(!c.canRequest("s",1000000,setOf(1)))
    }

    @Test
    fun testBlankRefreshPreservesPriorNonblankText() {
        val c=EpisodeTextRecoveryCache<String>(); c.success("s",mapOf(1 to EpisodeText("One", "Existing")),0,setOf(1)); c.success("s",mapOf(1 to EpisodeText("",null),2 to EpisodeText("Two",null)),1,setOf(1,2)); check(c.cached("s",setOf(1,2))?.get(1)==EpisodeText("One","Existing"))
    }

    @Test
    fun testSuccessCannotClearActiveHold() {
        val c=EpisodeTextRecoveryCache<String>(); c.failure("s",0,60000,setOf(1)); c.success("s",emptyMap(),1,setOf(1)); check(!c.canRequest("s",1,setOf(1))); check(c.cached("s",setOf(1))==null)
    }

    @Test
    fun testExactCanonicalDateAccepted() {
        val p=EpisodeText("Actual", "Synopsis", "2026-12-11"); check(matchingEpisodeText(p,"2026-12-11")==p)
    }

    @Test
    fun testDifferentDateRejected() {
        check(matchingEpisodeText(EpisodeText("Wrong", "Wrong", "2026-12-12"),"2026-12-11")==null)
    }

    @Test
    fun testUnknownDateRejected() {
        check(matchingEpisodeText(EpisodeText("Title", null),null)==null); check(matchingEpisodeText(EpisodeText("Title",null,"2026-12-11"),null)==null); check(matchingEpisodeText(EpisodeText("Title",null),"2026-12-11")==null)
    }

    @Test
    fun testCachedDateRetained() {
        val c=EpisodeTextRecoveryCache<String>(); val p=EpisodeText("Actual", "Synopsis", "2026-12-11"); c.success("s",mapOf(1 to p),0,setOf(1)); check(matchingEpisodeText(c.cached("s",setOf(1))?.get(1),"2026-12-11")==p); check(matchingEpisodeText(c.cached("s",setOf(1))?.get(1),"2026-12-12")==null)
    }

    @Test
    fun testChangedDateDoesNotInheritStaleText() {
        val c=EpisodeTextRecoveryCache<String>(); c.success("s",mapOf(1 to EpisodeText("Old", "Old", "2026-12-11")),0,setOf(1)); c.success("s",mapOf(1 to EpisodeText(null,null,"2026-12-12")),1,setOf(1)); check(c.cached("s",setOf(1))?.get(1)==EpisodeText(null,null,"2026-12-12"))
    }

    @Test
    fun testOriginalCacheCompleteSkipsRecovery() {
        check(episodeTextResolved("Episode 1", null, 1, EpisodeText("Actual", "Synopsis")))
    }

    @Test
    fun testOriginalCachePartialStillNeedsRecovery() {
        check(!episodeTextResolved("Episode 1", null, 1, EpisodeText("Actual", null)))
    }

    @Test
    fun testOriginalGenericTitleNotComplete() {
        check(!episodeTextResolved("Episode 1", null, 1, EpisodeText("Episode 1", "Synopsis")))
    }

    @Test
    fun testFreshPartialMergesValidOriginalText() {
        val a=EpisodeText("Fresh", null,"2026-12-11"); val b=EpisodeText("Old", "Synopsis","2026-12-11"); check(preferEpisodeText(a,b,1)==EpisodeText("Fresh","Synopsis","2026-12-11"))
    }

    @Test
    fun testDifferentDatesNotCombined() {
        val a=EpisodeText("Fresh",null,"2026-12-12"); val b=EpisodeText("Old","Wrong","2026-12-11"); check(preferEpisodeText(a,b,1)==a)
    }
}
