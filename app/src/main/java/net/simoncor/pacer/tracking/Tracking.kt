package net.simoncor.pacer.tracking

import android.content.Context
import android.content.Intent
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import net.simoncor.pacer.domain.LatLon
import net.simoncor.pacer.domain.Schedule
import net.simoncor.pacer.domain.SchedulePosition
import net.simoncor.pacer.sync.PacerJson

/** What the Run tab and the notification show while a run is recorded. */
data class LiveRun(
    val startTime: Long,
    val stats: LiveStats,
    val schedule: Schedule?,
    val position: SchedulePosition?,
    val route: List<LatLon>,
    /** This run writes a debug log. */
    val debugLog: Boolean = false,
)

/** The outcome of Stop. */
sealed interface Finished {
    data class Saved(val runId: Long) : Finished

    data object TooShort : Finished

    /** The run is still in its journal; the next app start tries again. */
    data object Failed : Finished
}

/** The bridge between the UI and [TrackingService]. */
object Tracking {
    private val _live = MutableStateFlow<LiveRun?>(null)
    val live = _live.asStateFlow()

    private val _finished = MutableSharedFlow<Finished>(extraBufferCapacity = 1)
    val finished = _finished.asSharedFlow()

    internal fun publish(run: LiveRun?) {
        _live.value = run
    }

    internal fun finished(result: Finished) {
        _finished.tryEmit(result)
    }

    fun start(context: Context, schedule: Schedule?) {
        val intent = Intent(context, TrackingService::class.java)
            .setAction(TrackingService.ACTION_START)
            .putExtra(TrackingService.EXTRA_SCHEDULE, schedule?.let { PacerJson.encodeToString(it) })
        context.startForegroundService(intent)
    }

    fun toggleBreak(context: Context) {
        context.startService(Intent(context, TrackingService::class.java).setAction(TrackingService.ACTION_BREAK))
    }

    fun stop(context: Context) {
        context.startService(Intent(context, TrackingService::class.java).setAction(TrackingService.ACTION_STOP))
    }
}
