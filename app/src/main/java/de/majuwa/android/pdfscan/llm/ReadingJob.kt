package de.majuwa.android.pdfscan.llm

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.IOException

/** An answer that reached its limit is asked for once more; nothing else is. */
private const val MAX_PER_STEP = 2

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

    /** Whether the page is still rendered as [renderKey] names it. */
    suspend fun isCurrent(
        id: String,
        renderKey: String,
    ): Boolean

    /** The pictures of the areas, or null when the page cannot be rendered or looks different by now. */
    suspend fun crops(
        id: String,
        renderKey: String,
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

/** A page with something to read, as it looked when its areas were counted. */
data class PendingPage(
    val id: String,
    val renderKey: String,
    val areas: Int,
)

/** What is left to read. */
data class Pending(
    val pages: List<PendingPage>,
) {
    val areas: Int get() = pages.sumOf { it.areas }
}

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
        val open = mutableListOf<PendingPage>()
        for (id in ids) {
            currentCoroutineContext().ensureActive()
            val page = pages.plan(id) ?: continue
            val count = page.regions.count { page.nextStep(it, strict, emptySet()) != null }
            if (count > 0) open.add(PendingPage(id, page.renderKey, count))
        }
        return Pending(open)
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
        for (page in pending.pages) {
            currentCoroutineContext().ensureActive()
            if (run.stopped != null) break
            run.page(page)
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

        /** The stored plan of the page as it was counted, or null when it has changed. */
        private suspend fun planOf(pending: PendingPage): ModelPage? =
            pages.plan(pending.id)?.takeIf { it.renderKey == pending.renderKey }

        suspend fun start(pending: PendingPage) {
            val page = planOf(pending) ?: return
            if (!page.started) saved(pending.id, page.copy(started = true))
        }

        /** A page that changed since it was counted is left, and its areas with it. */
        suspend fun page(pending: PendingPage) {
            var page = planOf(pending) ?: return
            val open = page.regions.indices.filter { next(page, it) != null }
            if (open.isEmpty()) return
            val crops = pages.crops(pending.id, page.renderKey, open.map { page.regions[it].region }) ?: return
            for ((index, crop) in open.zip(crops)) {
                if (stopped != null) return
                progress(++started, total)
                page = area(pending.id, page, index, crop) ?: return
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
            val requests = mutableMapOf<Step, Int>()
            // Whatever goes wrong with the answers: a step is never paid for more than twice.
            while (step != null && stopped == null && requests.getOrDefault(step, 0) < MAX_PER_STEP) {
                requests[step] = requests.getOrDefault(step, 0) + 1
                currentCoroutineContext().ensureActive()
                val asked = step
                val reading = page.regions[index]
                val images = if (asked == Step.SECOND) crops.second else crops.first
                val words = expectedWords(page.base, reading.region)
                val retry = reading.answers(asked).isNotEmpty()
                val body = requestBody(settings.model(asked), asked, words, images, settings.strict, retry)
                val refusal =
                    client.complete(
                        settings.key,
                        body,
                        asked,
                        settings.model(asked),
                        budget,
                        wanted = { pages.isCurrent(id, page.renderKey) },
                        store = { answer ->
                            cost += answer.cost
                            val regions = page.regions.toMutableList()
                            regions[index] = regions[index].with(answer)
                            page = page.copy(regions = regions)
                            changed = !pages.save(id, page)
                        },
                    )
                if (changed || refusal == Refusal.CHANGED) return null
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

                refusal == Refusal.REJECTED || refusal == Refusal.FAILED || refusal == Refusal.FLAGGED -> {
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
