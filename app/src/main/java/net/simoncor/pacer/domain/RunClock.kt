package net.simoncor.pacer.domain

/**
 * The time during a run, in epoch milliseconds: the phone's clock at Start plus the time since boot that has passed.
 * Fixes, steps and the schedule all use it, so a phone clock that differs from GPS time, or is corrected halfway,
 * moves nothing. [bootMs] values are SystemClock.elapsedRealtime().
 */
class RunClock(private val startWallMs: Long, private val startBootMs: Long) {
    fun at(bootMs: Long): Long = startWallMs + (bootMs - startBootMs)

    fun atNanos(bootNanos: Long): Long = at(bootNanos / 1_000_000)
}
