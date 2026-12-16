package net.simoncor.pacer

import net.simoncor.pacer.ui.run.StepRamp
import org.junit.Assert.assertEquals
import org.junit.Test

class ScheduleEditorTest {
    private val range = 10..3600

    /** Holds plus from [start] for [steps] steps, like a finger on the button. */
    private fun hold(start: Int, steps: Int, up: Boolean = true): List<Int> {
        var value = start
        return (1..steps).map { n -> StepRamp.next(value, n, up, range).also { value = it } }
    }

    @Test
    fun holdSpeedsUpFromTenSecondsToMinutesToFiveMinutes() {
        assertEquals(
            listOf(190, 200, 210, 220, 230, 240, 300, 360, 420, 480, 600, 900, 1200),
            hold(start = 180, steps = 13),
        )
    }

    @Test
    fun anHourTakesAboutFourSecondsOfHolding() {
        // 5 × 10 s, 5 × 1 min, then 11 × 5 min: 21 steps, about 4 s at one step per 180 ms.
        assertEquals(3600, hold(start = 10, steps = 21).last())
    }

    @Test
    fun biggerStepsLandOnRoundValues() {
        // An old 15 s value goes to the 10 s grid, a minute step to the next whole minute.
        assertEquals(220, StepRamp.next(215, 1, up = true, range))
        assertEquals(210, StepRamp.next(215, 1, up = false, range))
        assertEquals(240, StepRamp.next(200, 6, up = true, range))
        assertEquals(180, StepRamp.next(200, 6, up = false, range))
        assertEquals(600, StepRamp.next(480, 11, up = true, range))
    }

    @Test
    fun stepsStayWithinTheLimits() {
        assertEquals(10, StepRamp.next(10, 1, up = false, range))
        assertEquals(0, StepRamp.next(5, 1, up = false, 0..600))
        assertEquals(600, StepRamp.next(480, 11, up = true, 0..600))
        assertEquals(3600, hold(start = 3000, steps = 15).last())
    }
}
