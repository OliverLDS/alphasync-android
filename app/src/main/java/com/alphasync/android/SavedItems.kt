package com.alphasync.android

import android.content.SharedPreferences
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONException
import org.json.JSONObject

internal data class SavedMark(val date: String?, val value: String? = null) {
    fun olderThan(other: SavedMark): Boolean =
        date != null && (other.date == null || date < other.date)
}

internal class SavedItems(private val preferences: SharedPreferences? = null) {
    private var marks by mutableStateOf(restore(preferences?.getString("items", null)))

    fun contains(id: String): Boolean = id in marks

    fun toggle(id: String, mark: SavedMark) {
        update(if (contains(id)) marks - id else marks + (id to mark))
    }

    fun markSeen(id: String, current: SavedMark) {
        val previous = marks[id] ?: return
        if (!current.olderThan(previous) && current != previous) update(marks + (id to current))
    }

    fun signalChanged(id: String, current: SavedMark): Boolean {
        val previous = marks[id] ?: return false
        return previous.value != null && current.value != null &&
            previous.value != current.value && !current.olderThan(previous)
    }

    fun dateAdvanced(id: String, current: SavedMark): Boolean {
        val previous = marks[id] ?: return false
        return previous.value == current.value && previous.date != null &&
            current.date != null && previous.date < current.date
    }

    private fun update(next: Map<String, SavedMark>) {
        marks = next
        preferences?.edit()?.putString("items", JSONObject().apply {
            for ((id, mark) in next) {
                put(id, JSONObject().put("date", mark.date).put("value", mark.value))
            }
        }.toString())?.apply()
    }

    private fun restore(json: String?): Map<String, SavedMark> = try {
        if (json == null) emptyMap() else {
            val root = JSONObject(json)
            root.keys().asSequence().associateWith { id ->
                val mark = root.getJSONObject(id)
                SavedMark(mark.opt("date") as? String, mark.opt("value") as? String)
            }
        }
    } catch (_: JSONException) {
        emptyMap()
    }
}

@Composable
internal fun SavedFilter(selected: Boolean, toggle: () -> Unit) {
    FilterChip(selected = selected, onClick = toggle, label = { Text("Saved") })
}

@Composable
internal fun BookmarkButton(saved: Boolean, toggle: () -> Unit) {
    TextButton(onClick = toggle) { Text(if (saved) "Remove bookmark" else "Bookmark") }
}
