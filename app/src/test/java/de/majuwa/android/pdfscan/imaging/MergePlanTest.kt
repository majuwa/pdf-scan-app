package de.majuwa.android.pdfscan.imaging

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.exp

private const val TILE = 14

/** A further shot as the planner gets it, in light that is [tint] times that of the first one. */
private class Lit(
    val shot: FurtherShot,
    val tint: (u: Double, v: Double) -> DoubleArray = { _, _ -> doubleArrayOf(1.0, 1.0, 1.0) },
)

private fun tinted(
    pixels: IntArray,
    tint: (u: Double, v: Double) -> DoubleArray,
) = IntArray(pixels.size) {
    val factor =
        tint((it % ANALYSIS_WIDTH + 0.5) / ANALYSIS_WIDTH, (it / ANALYSIS_WIDTH + 0.5) / ANALYSIS_HEIGHT)

    fun channel(
        value: Int,
        index: Int,
    ) = (value * factor[index] + 0.5).toInt().coerceIn(0, 255)
    opaque(channel(red(pixels[it]), 0), channel(green(pixels[it]), 1), channel(blue(pixels[it]), 2))
}

private class Merged(
    val plan: MergePlan,
    val first: IntArray,
    val result: IntArray,
    val mask: GlareMask,
)

class MergePlanTest {
    private val page = PrintedPage()
    private val clean = analysisPixels { u, v -> page.at(u, v) }

    private fun merge(
        firstLight: List<Spot>,
        vararg others: Lit,
    ): Merged {
        val first = analysisPixels { u, v -> page.at(u, v) + firstLight.sumOf { it.at(u, v) } }
        val mask = glareOf(first)
        val donors =
            others.map { lit ->
                val found = align(page, lit.shot, firstLight)
                val pixels = tinted(through(lit.shot.photo, found.map), lit.tint)
                val view = ShotView(pixels, glareOf(pixels), ShotView.inside(found.map, mask))
                Donor(found.level, view, found.blocks) to pixels
            }
        val view = ShotView(first, mask, BooleanArray(mask.columns * mask.rows) { true })
        val plan = MergePlanner(view, donors.map { it.first }).plan()
        val result = first.copyOf()
        plan.blend?.let { blend ->
            blend.shots.forEach {
                blend.apply(it, result, donors[it - 1].second, ANALYSIS_WIDTH, ANALYSIS_HEIGHT, 0, ANALYSIS_HEIGHT)
            }
        }
        return Merged(plan, first, result, mask)
    }

    /** The mean difference in brightness from the page without glare around [u], [v]. */
    private fun error(
        pixels: IntArray,
        u: Double,
        v: Double,
    ): Double {
        var sum = 0.0
        var count = 0
        for (y in -40..40) {
            for (x in -40..40) {
                val i = ((v * ANALYSIS_HEIGHT).toInt() + y) * ANALYSIS_WIDTH + (u * ANALYSIS_WIDTH).toInt() + x
                sum += abs(lumaOf(pixels[i]) - lumaOf(clean[i]))
                count++
            }
        }
        return sum / count
    }

    private fun moved() = FurtherShot(page, moved(dx = 0.02, degrees = 1.0), spots = listOf(Spot(0.7, 0.7)))

    @Test
    fun `glare that moved is replaced with the print of the other shot`() {
        val merged = merge(listOf(Spot(0.3, 0.3)), Lit(moved()))

        assertEquals(1, merged.plan.summary.replacedAreas)
        assertTrue(error(merged.first, 0.3, 0.3) > 0.2)
        assertTrue("left ${error(merged.result, 0.3, 0.3)}", error(merged.result, 0.3, 0.3) < 0.04)
    }

    @Test
    fun `pixels away from the glare stay as they are`() {
        val merged = merge(listOf(Spot(0.3, 0.3)), Lit(moved()))
        var changed = 0

        for (i in merged.result.indices) {
            if (merged.result[i] == merged.first[i]) continue
            changed++
            val column = i % ANALYSIS_WIDTH / TILE
            val row = i / ANALYSIS_WIDTH / TILE
            var near = false
            // The area grown by one tile, and the seam beside it.
            forEachAround(row * merged.mask.columns + column, merged.mask.columns, merged.mask.rows, 2) {
                near = near || merged.mask.tiles[it]
            }
            assertTrue("changed at $column, $row", near)
        }
        assertTrue(changed > 0)
    }

    @Test
    fun `a darker and warmer shot takes the light of the first one`() {
        val merged =
            merge(
                listOf(Spot(0.3, 0.3)),
                Lit(moved()) { u, _ -> doubleArrayOf(0.85 - 0.1 * u, 0.75 - 0.1 * u, 0.6 - 0.1 * u) },
            )

        assertEquals(1, merged.plan.summary.replacedAreas)
        assertTrue("left ${error(merged.result, 0.3, 0.3)}", error(merged.result, 0.3, 0.3) < 0.05)
    }

    @Test
    fun `glare in the same place stays`() {
        val spot = Spot(0.3, 0.3)

        val merged = merge(listOf(spot), Lit(FurtherShot(page, spots = listOf(spot))))

        assertNull(merged.plan.blend)
        assertEquals(0, merged.plan.summary.replacedAreas)
        assertEquals(0, merged.plan.summary.alone)
        assertArrayEquals(merged.first, merged.result)
    }

    @Test
    fun `three shots share a glare area that each covers in part`() {
        val merged =
            merge(
                listOf(Spot(0.5, 0.5, radius = 0.17)),
                Lit(FurtherShot(page, spots = listOf(Spot(0.68, 0.5, radius = 0.17)))),
                Lit(FurtherShot(page, spots = listOf(Spot(0.32, 0.5, radius = 0.17)))),
            )

        assertEquals(listOf(1, 2), merged.plan.blend?.shots)
        assertTrue("left ${error(merged.result, 0.5, 0.5)}", error(merged.result, 0.5, 0.5) < 0.04)
    }

    @Test
    fun `a strong shadow around the area refuses it`() {
        val merged =
            merge(
                listOf(Spot(0.3, 0.3)),
                Lit(moved()) { u, _ -> if (u < 0.3) doubleArrayOf(0.4, 0.4, 0.4) else doubleArrayOf(1.0, 1.0, 1.0) },
            )

        assertNull(merged.plan.blend)
    }

    @Test
    fun `another page is reported and not used`() {
        val merged = merge(listOf(Spot(0.3, 0.3)), Lit(FurtherShot(PrintedPage(seed = 99))))

        assertNull(merged.plan.blend)
        assertEquals(listOf(MatchLevel.NOT_MATCHED), merged.plan.summary.levels)
        assertEquals(0, merged.plan.summary.alone)
    }

    @Test
    fun `a bent page is not combined where it cannot be verified`() {
        val bent = FurtherShot(page, bend = 0.05, spots = listOf(Spot(0.7, 0.7)))

        val merged = merge(listOf(Spot(0.3, 0.3)), Lit(bent))

        assertNull(merged.plan.blend)
    }

    @Test
    fun `a buckle hidden under the glare is not combined where the seam would double the print`() {
        // 12 pixels of the page at the glare spot, fading out around it.
        val buckle = { u: Double, v: Double ->
            12.0 / PAGE_WIDTH * exp(-((u - 0.25) * (u - 0.25) + (v - 0.25) * (v - 0.25)) / 0.01)
        }

        val merged = merge(listOf(Spot(0.25, 0.25)), Lit(FurtherShot(page, moved(dx = 0.02), warp = buckle)))

        assertNull(merged.plan.blend)
    }

    @Test
    fun `two further shots that do not fit each other under the glare are not put side by side`() {
        // A bulge in one of them, hidden under the glare of the first shot.
        val buckle = { u: Double, v: Double ->
            16.0 / PAGE_WIDTH * exp(-((u - 0.5) * (u - 0.5) + (v - 0.5) * (v - 0.5)) / 0.004)
        }

        val merged =
            merge(
                listOf(Spot(0.5, 0.5, radius = 0.17)),
                Lit(FurtherShot(page, spots = listOf(Spot(0.68, 0.5, radius = 0.17)), warp = buckle)),
                Lit(FurtherShot(page, spots = listOf(Spot(0.32, 0.5, radius = 0.17)))),
            )

        assertTrue(
            "shots ${merged.plan.blend?.shots}",
            (
                merged.plan.blend
                    ?.shots
                    ?.size ?: 0
            ) <= 1,
        )
    }

    // The checks one by one, on shots whose glare and blocks are given.

    private val spot = Spot(0.3, 0.3)
    private val glaring = analysisPixels { u, v -> page.at(u, v) + spot.at(u, v) }
    private val mask = glareOf(glaring)
    private val everywhere = BooleanArray(mask.columns * mask.rows) { true }
    private val noGlare = GlareMask(mask.width, mask.height, mask.columns, mask.rows, BooleanArray(everywhere.size))
    private val verified =
        (1..19).flatMap { row -> (1..19).map { CheckedBlock(it / 20.0, row / 20.0, verified = true) } }

    private fun planned(
        pixels: IntArray = clean,
        glare: GlareMask = noGlare,
        inside: BooleanArray = everywhere,
        blocks: List<CheckedBlock> = verified,
        level: MatchLevel = MatchLevel.EXACT,
        first: GlareMask = mask,
    ) = MergePlanner(
        ShotView(glaring, first, everywhere),
        listOf(Donor(level, ShotView(pixels, glare, inside), blocks)),
    ).plan()

    @Test
    fun `a clean exact shot is taken`() {
        assertNotNull(planned().blend)
    }

    @Test
    fun `a rough shot gives no pixels to another`() {
        assertNull(planned(level = MatchLevel.ROUGH).blend)
    }

    @Test
    fun `a light printed box that both shots show is not replaced`() {
        assertNull(planned(pixels = glaring).blend)
    }

    @Test
    fun `an area outside the other photo is not replaced`() {
        val right = BooleanArray(everywhere.size) { it % mask.columns > mask.columns / 2 }

        assertNull(planned(inside = right).blend)
    }

    @Test
    fun `an area without verified print nearby is not replaced`() {
        assertNull(planned(blocks = verified.filter { it.u > 0.7 }).blend)
    }

    @Test
    fun `an area with unverified print nearby is not replaced`() {
        val half = verified.map { CheckedBlock(it.u, it.v, verified = it.v < 0.3) }

        assertNull(planned(blocks = half).blend)
    }

    @Test
    fun `the clearly cleaner shot is used alone when nothing can be combined`() {
        assertEquals(1, planned(level = MatchLevel.ROUGH).summary.alone)
    }

    @Test
    fun `the first shot stays when the other is not matched, cut off or hardly better`() {
        assertEquals(0, planned(level = MatchLevel.NOT_MATCHED).summary.alone)
        val cut = BooleanArray(everywhere.size) { it != 0 }
        assertEquals(0, planned(level = MatchLevel.ROUGH, inside = cut).summary.alone)
        assertEquals(0, planned(level = MatchLevel.ROUGH, glare = mask).summary.alone)
    }

    @Test
    fun `the first shot stays without glare or when glare cannot be judged`() {
        val unjudged = GlareMask(mask.width, mask.height, mask.columns, mask.rows, mask.tiles, judged = false)

        assertEquals(0, planned(level = MatchLevel.ROUGH, first = noGlare).summary.alone)
        assertEquals(0, planned(level = MatchLevel.ROUGH, first = unjudged).summary.alone)
        assertEquals(0, planned(level = MatchLevel.ROUGH, glare = unjudged).summary.alone)
    }
}
