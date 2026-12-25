package net.simoncor.pacer.sync

import android.util.Log
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.simoncor.pacer.data.RunRepository
import net.simoncor.pacer.domain.LatLon
import net.simoncor.pacer.domain.Weather

/** Adds the weather to runs that have none, once per run. */
class WeatherLookup(
    private val runs: RunRepository,
    private val ask: (LatLon, Instant) -> Weather? = OpenMeteo::weather,
) {
    private val oneAtATime = Mutex()

    /** Runs without an answer; asked again after the next start of the app. */
    private val unknown = mutableSetOf<Long>()

    /** Newest first. Stops at the first failure, such as no connection: the rest waits for the next time. */
    suspend fun fill() = oneAtATime.withLock {
        for (run in runs.withoutWeather()) {
            if (run.id in unknown) continue
            try {
                val halfway = Instant.ofEpochMilli(run.startTime + (run.endTime - run.startTime) / 2)
                val weather = ask(LatLon(run.lat, run.lon), halfway)
                if (weather == null) unknown += run.id else runs.setWeather(run.id, weather)
            } catch (e: IOException) {
                Log.i("Pacer", "No weather for now", e)
                return@withLock
            }
        }
    }
}
