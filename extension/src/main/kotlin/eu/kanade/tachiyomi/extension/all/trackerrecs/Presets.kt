package eu.kanade.tachiyomi.extension.all.trackerrecs

import org.json.JSONArray
import org.json.JSONObject

/**
 * Filters saved under a name. [values] is what `FilterList.values()` in Filters.kt gives. [mode] is the content
 * setting it was saved in; it's only offered in that one, as SFW and NSFW mode have different genres.
 */
class Preset(val name: String, val mode: ContentMode, val values: JSONObject)

/** The saved presets as one string, for the app's settings store. Every change returns the new list. */
object Presets {
    /** Anything unreadable is skipped, so one bad entry can't lose the others. */
    fun read(text: String?): List<Preset> {
        val all = runCatching { JSONArray(text.orEmpty()) }.getOrNull() ?: return emptyList()
        return all.objects().mapNotNull { o ->
            Preset(o.str("name") ?: return@mapNotNull null, ContentMode.of(o.str("mode")), o.obj("values") ?: return@mapNotNull null)
        }
    }

    fun write(presets: List<Preset>): String = JSONArray().apply {
        presets.forEach { put(JSONObject().put("name", it.name).put("mode", it.mode.key).put("values", it.values)) }
    }.toString()

    /** Saving under a name that's taken replaces the old one, in the same place. */
    fun add(presets: List<Preset>, new: Preset): List<Preset> {
        val at = presets.indexOfFirst { it.mode == new.mode && it.name.equals(new.name, ignoreCase = true) }
        return if (at < 0) presets + new else presets.toMutableList().also { it[at] = new }
    }
}
