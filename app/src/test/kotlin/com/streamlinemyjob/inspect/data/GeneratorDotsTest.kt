package com.streamlinemyjob.inspect.data

import com.streamlinemyjob.inspect.core.Role
import com.streamlinemyjob.inspect.testdata.DataGenerator
import com.streamlinemyjob.inspect.testdata.Mutation
import com.streamlinemyjob.inspect.testdata.SeedGenerator
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Random

/**
 * Overnight finding, 30 Nov: a generated seed with many area values, 100 findings and a few linked
 * regions could put every finding on an unlinked area, so the data had no dots (seed 1796011975441).
 * The generator now gives linked areas a finding first and the first finding on a linked area a dot.
 * These runs are the worst case (eight area lists of sixty values), with fixed seeds so they never flake.
 */
@RunWith(RobolectricTestRunner::class)
class GeneratorDotsTest {
    private fun dotsMade(seed: Long, findings: Int): Int {
        val random = Random(seed)
        val seedText = SeedGenerator.generate(random, ConfirmedSeed.listNames, SeedGenerator.Extreme.EIGHT_AREA_LISTS)
        TestDb(seedText).use { t ->
            val port = RepositoryAdapter(t.db, t.drawing)
            Mutation.relink(random, port)
            val linked = port.regionLinks().values.filterNotNull().isNotEmpty()
            assertTrue("the run needs a linked region", linked)
            DataGenerator.generate(random, port, findings = findings, start = Instant.now().truncatedTo(ChronoUnit.MILLIS), drawing = t.drawing)
            return t.snapshot().findings.count { it.dotX != null }
        }
    }

    @Test
    fun fewFindingsOnManyAreaValuesStillMakeADot() {
        for (seed in 1L..12L) assertTrue("seed $seed made no dot", dotsMade(seed, findings = 100) > 0)
    }

    @Test
    fun aSingleFindingOnALinkedAreaGetsADot() {
        for (seed in 1L..6L) assertTrue("seed $seed made no dot", dotsMade(seed, findings = 1) == 1)
    }
}
