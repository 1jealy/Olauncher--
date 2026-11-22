package app.olaunchercf.helper

import app.olaunchercf.data.Prefs
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.*

/** Daily checklist: the items stay, the check marks start over every day. */
object Checklist {

    private fun today(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    fun items(prefs: Prefs): List<String> = parse(prefs.checklistItems)

    /** One item per line; empty lines are dropped. */
    fun setItems(prefs: Prefs, text: String) {
        val items = text.lines().map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        prefs.checklistItems = JSONArray(items).toString()
        // forget check marks of items that no longer exist
        prefs.checklistDone = JSONArray(done(prefs).filter { it in items }).toString()
    }

    fun done(prefs: Prefs): Set<String> =
        if (prefs.checklistDate == today()) parse(prefs.checklistDone).toSet() else emptySet()

    fun toggle(prefs: Prefs, item: String) {
        val done = done(prefs).toMutableSet()
        if (!done.remove(item)) done.add(item)
        prefs.checklistDate = today()
        prefs.checklistDone = JSONArray(done.toList()).toString()
    }

    private fun parse(json: String): List<String> {
        if (json.isEmpty()) return emptyList()
        return try {
            val array = JSONArray(json)
            (0 until array.length()).map { array.getString(it) }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
