package net.simoncor.pacer.sync

import java.io.IOException
import java.security.GeneralSecurityException
import java.util.Base64
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.JsonObject
import net.simoncor.pacer.seal.ProfileKey
import net.simoncor.pacer.seal.RunParts

/**
 * A run as it travels to the server and back: [open] is what the server may read, [place] and [route] are boxes that
 * only the phones and browsers of the profile can open.
 */
@Serializable
data class SealedRun(val schema: String = SCHEMA, val open: JsonObject, val place: String, val route: String) {
    /**
     * Throws an [IOException] when it was sealed with another key, or damaged. Anyone on the server can change the open
     * part, so that is not trusted.
     */
    fun open(key: ProfileKey, id: String): RunDocument {
        val parts = RunParts(open, opened(key, PLACE, id, place), opened(key, ROUTE, id, route))
        val run = try {
            parts.join()
        } catch (e: IllegalArgumentException) {
            throw IOException("run $id is damaged", e)
        }
        return if (run.id == id) run else throw IOException("run $id says it is ${run.id}")
    }

    companion object {
        private const val SCHEMA = "pacer.sealed/v1"
        private const val PLACE = "place"
        private const val ROUTE = "route"

        /** [country] is the code of where it was, such as NL. */
        fun of(run: RunDocument, country: String?, key: ProfileKey): SealedRun {
            val parts = RunParts.split(run, country?.ifEmpty { null })
            fun box(kind: String, content: JsonObject) =
                Base64.getEncoder().encodeToString(key.seal(kind, run.id, content.toString()))
            return SealedRun(open = parts.open, place = box(PLACE, parts.place), route = box(ROUTE, parts.route))
        }

        /** What the box for lists says about run [id]. */
        fun place(key: ProfileKey, id: String, box: String): Place = opened(key, PLACE, id, box)

        private inline fun <reified T> opened(key: ProfileKey, kind: String, id: String, box: String): T = try {
            PacerJson.decodeFromString(key.open(kind, id, Base64.getDecoder().decode(box)))
        } catch (e: GeneralSecurityException) {
            throw IOException("run $id does not open", e)
        } catch (e: IllegalArgumentException) {
            throw IOException("run $id is damaged", e)
        }
    }

    @Serializable
    data class Place(val name: String? = null)
}
