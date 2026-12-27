package net.simoncor.pacer.domain

import kotlinx.serialization.Serializable

enum class BlockType { WARMUP, RUN, WALK, COOLDOWN }

/** One part of a schedule. [number] counts runs (and the walk after each run) from 1. */
data class Block(val type: BlockType, val seconds: Int, val startS: Int, val number: Int) {
    val endS: Int get() = startS + seconds
}

/** An interval plan such as 7 x 3:30 run / 1:30 walk, with optional warm-up and cool-down walks. */
@Serializable
data class Schedule(
    val id: String,
    val repeats: Int,
    val runSeconds: Int,
    val walkSeconds: Int,
    val warmupSeconds: Int = 0,
    val cooldownSeconds: Int = 0,
) {
    /** Whether it can be run: one from a file or a server can say anything. Wider than what the editor offers. */
    val isUsable: Boolean
        get() = repeats in 1..MAX_REPEATS &&
            runSeconds in 1..MAX_SECONDS &&
            listOf(walkSeconds, warmupSeconds, cooldownSeconds).all { it in 0..MAX_SECONDS }

    /** Made once: the clock asks for them twice a second. */
    val blocks: List<Block> by lazy {
        val list = mutableListOf<Block>()
        var t = 0
        fun add(type: BlockType, seconds: Int, number: Int) {
            if (seconds <= 0) return
            list += Block(type, seconds, t, number)
            t += seconds
        }
        add(BlockType.WARMUP, warmupSeconds, 0)
        for (i in 1..repeats) {
            add(BlockType.RUN, runSeconds, i)
            if (i < repeats) add(BlockType.WALK, walkSeconds, i)
        }
        add(BlockType.COOLDOWN, cooldownSeconds, 0)
        list
    }

    val totalSeconds: Int get() = blocks.lastOrNull()?.endS ?: 0

    /** Time spent in run blocks. */
    val runTotalSeconds: Int get() = blocks.filter { it.type == BlockType.RUN }.sumOf { it.seconds }

    /** Time spent in the walks between runs; warm-up and cool-down are not counted. */
    val walkTotalSeconds: Int get() = blocks.filter { it.type == BlockType.WALK }.sumOf { it.seconds }

    /** "7 × 3:30 / 1:30", or "30:00" for one block without walks. */
    val label: String
        get() {
            val run = Formatter.clock(runSeconds * 1000L)
            return if (repeats <= 1 || walkSeconds == 0) {
                if (repeats <= 1) run else "$repeats × $run"
            } else {
                "$repeats × $run / ${Formatter.clock(walkSeconds * 1000L)}"
            }
        }

    companion object {
        private const val MAX_REPEATS = 1000
        private const val MAX_SECONDS = 86_400
        const val STARTER_DEFAULT = "starter-7x330"

        val starters = listOf(
            Schedule(STARTER_DEFAULT, repeats = 7, runSeconds = 210, walkSeconds = 90),
            Schedule("starter-8x100", repeats = 8, runSeconds = 60, walkSeconds = 90, warmupSeconds = 300),
            Schedule("starter-5x500", repeats = 5, runSeconds = 300, walkSeconds = 60),
            Schedule("starter-30min", repeats = 1, runSeconds = 1800, walkSeconds = 0),
        )
    }
}

data class SchedulePosition(val index: Int, val block: Block, val remainingMs: Long, val next: Block?, val runs: Int)

enum class Cue { RUN, WALK, DONE, TICK }

object ScheduleClock {
    /** Where the run is in the schedule, or null once it is over. */
    fun at(schedule: Schedule, elapsedMs: Long): SchedulePosition? {
        val blocks = schedule.blocks
        val index = blocks.indexOfFirst { elapsedMs < it.endS * 1000L }
        if (index < 0) return null
        val block = blocks[index]
        return SchedulePosition(
            index = index,
            block = block,
            remainingMs = block.endS * 1000L - elapsedMs,
            next = blocks.getOrNull(index + 1),
            runs = schedule.repeats,
        )
    }

    /**
     * The cues between [fromMs] (exclusive) and [toMs] (inclusive): a cue at the start of every block, DONE at the
     * end, and a tick in each of the last three seconds before a change.
     */
    fun cues(schedule: Schedule, fromMs: Long, toMs: Long): List<Cue> {
        val events = mutableListOf<Pair<Long, Cue>>()
        val blocks = schedule.blocks
        blocks.forEach { b ->
            events += b.startS * 1000L to if (b.type == BlockType.RUN) Cue.RUN else Cue.WALK
        }
        val end = schedule.totalSeconds * 1000L
        if (end > 0) events += end to Cue.DONE
        val changes = blocks.drop(1).map { it.startS * 1000L } + end
        changes.forEach { at -> (1..3).forEach { k -> if (at - k * 1000L > 0) events += at - k * 1000L to Cue.TICK } }
        return events.filter { it.first in (fromMs + 1)..toMs }.sortedBy { it.first }.map { it.second }
    }
}

/**
 * Walking the plan asks for (warm-up, walk blocks, cool-down) is not a break: only stopping or walking where the plan
 * says run is. A segment counts as planned when at least half of it falls in such blocks, which leaves room for the
 * few seconds the break detection needs after each cue.
 */
object PlanWalks {
    fun isPlanned(segment: Segment, runStart: Long, plan: Schedule?): Boolean {
        if (plan == null || segment.type == SegmentType.RUN || segment.durationMs <= 0) return false
        val overlap = plan.blocks.filter { it.type != BlockType.RUN }.sumOf { block ->
            val from = maxOf(segment.startTime, runStart + block.startS * 1000L)
            val to = minOf(segment.endTime, runStart + block.endS * 1000L)
            (to - from).coerceAtLeast(0)
        }
        return overlap * 2 >= segment.durationMs
    }

    /** The segments that were breaks: off the run and not asked for by the plan. */
    fun breaks(segments: List<Segment>, runStart: Long, plan: Schedule?): List<Segment> =
        segments.filter { it.type != SegmentType.RUN && !isPlanned(it, runStart, plan) }
}
