package de.majuwa.android.pdfscan.llm

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.IOException

/** A run sends at most this many requests. */
const val MAX_CALLS = 40

/** The two pictures of an area for each of the first readings. Stronger models get those of the first. */
class RegionCrops(
    val first: List<ByteArray>,
    val second: List<ByteArray>,
)

/** The pages that a run reads. All of this works on the device. */
interface ReadingPages {
    /** The stored model page of the current rendering, else a new one that is stored, or null. */
    suspend fun plan(id: String): ModelPage?

    /** The pictures of the areas, or null when the page cannot be rendered. */
    suspend fun crops(
        id: String,
        regions: List<Region>,
    ): List<RegionCrops>?

    /** Stores [page]; false when the page is gone or looks different by now. Throws [IOException]. */
    suspend fun save(
        id: String,
        page: ModelPage,
    ): Boolean
}

/** What a run is allowed to use. Not a data class, so that the key is not printed. */
class RunSettings(
    val key: String,
    val strict: Boolean,
    private val haiku: String,
    private val sonnet: String,
    private val opus: String,
) {
    fun model(step: Step): String =
        when (step) {
            Step.FIRST, Step.SECOND -> haiku
            Step.SONNET -> sonnet
            Step.OPUS -> opus
        }
}

/** What is left to read. */
data class Pending(
    val pages: List<String>,
    val areas: Int,
)

/** How a run ended. [stopped] says why it ended early. */
data class RunOutcome(
    val areasRead: Int = 0,
    val areasLeft: Int = 0,
    val calls: Int = 0,
    val cost: Double = 0.0,
    val stopped: Refusal? = null,
    /** Stronger models that could not be used. */
    val unavailable: Set<Step> = emptySet(),
)

/** Reads the difficult areas of pages, one request at a time, and stores every answer. */
class ReadingJob(
    private val pages: ReadingPages,
    private val client: OpenRouter,
    private val maxCalls: Int = MAX_CALLS,
) {
    /** The pages among [ids] with something to ask. Sends nothing. */
    suspend fun pending(
        ids: List<String>,
        strict: Boolean,
    ): Pending {
        val open = mutableListOf<String>()
        var areas = 0
        for (id in ids) {
            currentCoroutineContext().ensureActive()
            val page = pages.plan(id) ?: continue
            val count = page.regions.count { page.nextStep(it, strict, emptySet()) != null }
            if (count > 0) open.add(id)
            areas += count
        }
        return Pending(open, areas)
    }

    /** Asks for what is missing on the pages of [pending]. Can be cancelled. */
    suspend fun run(
        pending: Pending,
        settings: RunSettings,
        progress: (area: Int, areas: Int) -> Unit,
    ): RunOutcome {
        val run = Run(settings, pending.areas, progress)
        // Marked first, so that the report lists what a run that ends early has left.
        pending.pages.forEach { run.start(it) }
        for (id in pending.pages) {
            currentCoroutineContext().ensureActive()
            if (run.stopped != null) break
            run.page(id)
        }
        return run.outcome()
    }

    private inner class Run(
        private val settings: RunSettings,
        private val total: Int,
        private val progress: (Int, Int) -> Unit,
    ) {
        private val budget = CallBudget(maxCalls)
        private val unavailable = mutableSetOf<Step>()
        private var started = 0
        private var read = 0
        private var cost = 0.0
        var stopped: Refusal? = null
            private set

        fun outcome() =
            RunOutcome(read, (total - read).coerceAtLeast(0), budget.used, cost, stopped, unavailable.toSet())

        suspend fun start(id: String) {
            val page = pages.plan(id) ?: return
            if (!page.started) saved(id, page.copy(started = true))
        }

        suspend fun page(id: String) {
            var page = pages.plan(id) ?: return
            val open = page.regions.indices.filter { next(page, it) != null }
            if (open.isEmpty()) return
            val crops = pages.crops(id, open.map { page.regions[it].region }) ?: return
            for ((index, crop) in open.zip(crops)) {
                if (stopped != null) return
                progress(++started, total)
                page = area(id, page, index, crop) ?: return
                if (next(page, index) == null && decide(page.base, page.glare, page.regions[index]) != null) read++
            }
        }

        private fun next(
            page: ModelPage,
            index: Int,
        ): Step? = page.nextStep(page.regions[index], settings.strict, unavailable)

        private suspend fun saved(
            id: String,
            page: ModelPage,
        ): Boolean =
            try {
                pages.save(id, page)
            } catch (ignored: IOException) {
                stopped = Refusal.SAVE
                false
            }

        /** Asks for all readings of one area. Returns the page with them, or null when it has changed. */
        private suspend fun area(
            id: String,
            start: ModelPage,
            index: Int,
            crops: RegionCrops,
        ): ModelPage? {
            var page = start
            var changed = false
            var step = next(page, index)
            while (step != null && stopped == null) {
                currentCoroutineContext().ensureActive()
                val asked = step
                val words = ocrWords(page.base, page.regions[index].region).size
                val images = if (asked == Step.SECOND) crops.second else crops.first
                val body = requestBody(settings.model(asked), asked, words, images, settings.strict)
                val refusal =
                    client.complete(settings.key, body, asked, settings.model(asked), budget) { answer ->
                        cost += answer.cost
                        val regions = page.regions.toMutableList()
                        regions[index] = regions[index].with(answer)
                        page = page.copy(regions = regions)
                        changed = !pages.save(id, page)
                    }
                if (changed) return null
                if (refusal != null && !handle(refusal, asked)) break
                step = next(page, index)
            }
            return page
        }

        /** Returns whether the area goes on with another step. */
        private fun handle(
            refusal: Refusal,
            step: Step,
        ): Boolean {
            val stronger = step == Step.SONNET || step == Step.OPUS
            val endsStep = refusal == Refusal.NO_MODEL || refusal == Refusal.REJECTED
            return when {
                stronger && endsStep -> {
                    unavailable.add(step)
                    true
                }

                refusal == Refusal.REJECTED || refusal == Refusal.FAILED -> {
                    false
                }

                else -> {
                    stopped = refusal
                    false
                }
            }
        }
    }
}
