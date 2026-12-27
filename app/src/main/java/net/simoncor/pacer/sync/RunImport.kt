package net.simoncor.pacer.sync

import java.io.EOFException
import java.io.InputStream
import java.time.Instant
import java.util.zip.GZIPInputStream
import java.util.zip.ZipException
import kotlin.math.abs
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.descriptors.element
import kotlinx.serialization.encoding.CompositeDecoder
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.decodeStructure
import kotlinx.serialization.json.decodeFromStream
import net.simoncor.pacer.data.RunRepository
import net.simoncor.pacer.domain.LatLon
import net.simoncor.pacer.domain.RecordedRun
import net.simoncor.pacer.domain.Segment
import net.simoncor.pacer.domain.SegmentType
import net.simoncor.pacer.domain.TrackPoint

/** Reads an export (or a single run document) back into runs, one at a time: the inverse of [RunExport]. */
@OptIn(ExperimentalSerializationApi::class)
object RunImport {
    /** What an import did. [complete] is false when the file broke off or went bad after some runs. */
    data class Result(val imported: Int, val duplicates: Int, val invalid: Int, val complete: Boolean)

    /**
     * Passes the runs in a full export (`pacer.export/v1`) or a single run document (`pacer.run/v1`) to [save], leaving
     * out runs whose id is in [existingIds] and runs that do not convert; nothing is overwritten. [open] is called
     * twice: first for the kind of file, then for the runs. The file may be compressed with gzip. Null when it is not a
     * Pacer file.
     */
    fun read(open: () -> InputStream, existingIds: Set<String>, save: (RecordedRun) -> Unit): Result? {
        val seen = existingIds.toMutableSet()
        var imported = 0
        var duplicates = 0
        var invalid = 0
        fun add(doc: RunDocument) {
            val run = if (doc.id in seen) null.also { duplicates++ } else toRecordedRun(doc) ?: null.also { invalid++ }
            if (run != null) {
                save(run)
                seen += doc.id
                imported++
            }
        }
        val complete = try {
            when (unzipped(open).use { schemaOf(it) }?.substringBefore('/')) {
                "pacer.export" -> unzipped(open).use { input ->
                    val each = { doc: RunDocument -> add(doc).also { input.refill() } }
                    PacerJson.decodeFromStream(ExportRuns(each), input)
                }
                "pacer.run" -> add(unzipped(open).use { PacerJson.decodeFromStream(RunDocument.serializer(), it) })
                else -> return null
            }
            true
        } catch (ignored: SerializationException) {
            false
        } catch (ignored: EOFException) {
            false
        } catch (ignored: ZipException) {
            false
        } catch (ignored: LimitedStream.TooLarge) {
            false
        }
        return Result(imported, duplicates, invalid, complete)
    }

    /** Looks at the content for that: the name says little after a trip through other apps. */
    private fun unzipped(open: () -> InputStream): LimitedStream {
        val input = open().buffered()
        input.mark(2)
        val zipped = input.read() == 0x1f && input.read() == 0x8b
        input.reset()
        return LimitedStream(if (zipped) GZIPInputStream(input) else input)
    }

    /** The kind of file. Reads no further than that, so damage later in the file does not matter here. */
    private fun schemaOf(input: InputStream): String? {
        var schema: String? = null
        val stopAtSchema = object : DeserializationStrategy<Unit> {
            override val descriptor = buildClassSerialDescriptor("Schema") { element<String>("schema") }

            override fun deserialize(decoder: Decoder) = decoder.decodeStructure(descriptor) {
                while (decodeElementIndex(descriptor) != CompositeDecoder.DECODE_DONE) {
                    schema = decodeStringElement(descriptor, 0)
                    throw SerializationException("found it")
                }
            }
        }
        try {
            PacerJson.decodeFromStream(stopAtSchema, input)
        } catch (ignored: SerializationException) {
            // Either the stop above or not JSON, and then there is no schema.
        }
        return schema
    }

    /** Hands each run of an export to [onRun] as soon as it is read, instead of building a list. */
    private class ExportRuns(private val onRun: (RunDocument) -> Unit) : DeserializationStrategy<Unit> {
        private val run = RunDocument.serializer()
        private val runs = object : DeserializationStrategy<Unit> {
            override val descriptor = ListSerializer(run).descriptor

            override fun deserialize(decoder: Decoder) = decoder.decodeStructure(descriptor) {
                while (true) {
                    val index = decodeElementIndex(descriptor)
                    if (index == CompositeDecoder.DECODE_DONE) break
                    onRun(decodeSerializableElement(descriptor, index, run))
                }
            }
        }

        override val descriptor = buildClassSerialDescriptor("ExportRuns") { element("runs", runs.descriptor) }

        override fun deserialize(decoder: Decoder) = decoder.decodeStructure(descriptor) {
            while (decodeElementIndex(descriptor) != CompositeDecoder.DECODE_DONE) {
                decodeSerializableElement(descriptor, 0, runs)
            }
        }
    }

    /** The run in [doc], or null when its track columns do not line up, its times do not parse or it was not on earth. */
    fun toRecordedRun(doc: RunDocument): RecordedRun? = runCatching {
        val start = Instant.parse(doc.startTime).toEpochMilli()
        val track = doc.track
        val size = track.t.size
        val columns = listOfNotNull(
            track.lat.size,
            track.lon.size,
            track.accuracyM.size,
            track.speedMps.size,
            track.segment.size,
            track.altitudeM?.size,
            track.cadenceSpm?.size,
        )
        if (columns.any { it != size }) return null
        if (track.lat.any { abs(it) > 90 } || track.lon.any { abs(it) > 180 }) return null
        RecordedRun(
            id = doc.id,
            startTime = start,
            endTime = Instant.parse(doc.endTime).toEpochMilli(),
            points = List(size) { i ->
                TrackPoint(
                    time = start + track.t[i],
                    position = LatLon(track.lat[i], track.lon[i]),
                    accuracyM = track.accuracyM[i],
                    speedMps = track.speedMps[i],
                    segmentIndex = track.segment[i],
                    altitudeM = track.altitudeM?.get(i),
                    cadenceSpm = track.cadenceSpm?.get(i),
                )
            },
            segments = doc.segments.map {
                Segment(
                    index = it.index,
                    type = SegmentType.valueOf(it.type),
                    startTime = Instant.parse(it.startTime).toEpochMilli(),
                    endTime = Instant.parse(it.endTime).toEpochMilli(),
                    distanceM = it.distanceM,
                    auto = it.auto,
                )
            },
            isDemo = doc.demo,
            schedule = doc.schedule,
            plan = doc.plan?.takeIf { it.isUsable },
            barometer = doc.barometer,
            weather = doc.weather,
            name = RunRepository.cleanName(doc.name),
            namedAt = doc.namedAt?.let { Instant.parse(it).toEpochMilli() },
        )
    }.getOrNull()
}
