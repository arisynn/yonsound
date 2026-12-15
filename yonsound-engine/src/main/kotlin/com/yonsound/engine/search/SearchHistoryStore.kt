package com.yonsound.engine.search

import com.yonsound.engine.api.DiagnosticOperation
import com.yonsound.engine.core.YonsoundDiagnostics
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

/**
 * Pure-Kotlin atomic JSON-backed store for recent local search queries (`yonsound_search_history.json`).
 * Keeps zero Android framework dependencies so it runs identically on Android and Windows Desktop.
 */
internal class SearchHistoryStore(
    private val storageFile: File? = null
) {
    private val _history = MutableStateFlow(loadFromDisk())
    val history: StateFlow<List<String>> = _history.asStateFlow()

    @Synchronized
    fun record(query: String) {
        val cleaned = normalizeQuery(query)
        if (cleaned.isEmpty()) return
        val key = cleaned.lowercase(Locale.ROOT)
        val next = buildList(MAX_ENTRIES) {
            add(cleaned)
            for (existing in _history.value) {
                if (size >= MAX_ENTRIES) break
                if (existing.lowercase(Locale.ROOT) != key) {
                    add(existing)
                }
            }
        }
        _history.value = next
        persistToDisk(next)
    }

    @Synchronized
    fun remove(query: String) {
        val key = normalizeQuery(query).lowercase(Locale.ROOT)
        if (key.isEmpty()) return
        val current = _history.value
        val next = current.filterNot { it.lowercase(Locale.ROOT) == key }
        if (next.size == current.size) return
        _history.value = next
        persistToDisk(next)
    }

    @Synchronized
    fun clear() {
        if (_history.value.isEmpty() && storageFile?.exists() != true) return
        _history.value = emptyList()
        persistToDisk(emptyList())
    }

    /**
     * Returns up to [limit] stored queries matching [prefix] (prefix matches first, then substring matches).
     */
    fun matching(prefix: String, limit: Int = 6): List<String> {
        if (limit <= 0) return emptyList()
        val cleaned = normalizeQuery(prefix).lowercase(Locale.ROOT)
        val snapshot = _history.value
        if (cleaned.isEmpty()) return snapshot.take(limit)

        val starts = ArrayList<String>(limit)
        val contains = ArrayList<String>(limit)
        for (item in snapshot) {
            val lower = item.lowercase(Locale.ROOT)
            when {
                lower.startsWith(cleaned) -> starts += item
                lower.contains(cleaned) -> contains += item
            }
        }
        return (starts + contains).take(limit)
    }

    private fun normalizeQuery(query: String): String =
        query.trim().replace(whitespaceRegex, " ")

    private fun persistToDisk(entries: List<String>) {
        val file = storageFile ?: return
        runCatching {
            file.parentFile?.mkdirs()
            val arr = JSONArray()
            entries.forEach { arr.put(it) }
            val root = JSONObject()
                .put("version", 1)
                .put("queries", arr)
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(root.toString())
            if (!tmp.renameTo(file)) {
                file.writeText(root.toString())
                tmp.delete()
            }
        }.onFailure {
            YonsoundDiagnostics.failure(DiagnosticOperation.LOCAL_LIBRARY, it)
        }
    }

    private fun loadFromDisk(): List<String> {
        val file = storageFile ?: return emptyList()
        if (!file.exists()) return emptyList()
        return runCatching {
            val root = JSONObject(file.readText())
            val arr = root.optJSONArray("queries") ?: return emptyList()
            val seen = HashSet<String>()
            val loaded = ArrayList<String>(arr.length().coerceAtMost(MAX_ENTRIES))
            for (i in 0 until arr.length()) {
                if (loaded.size >= MAX_ENTRIES) break
                val q = normalizeQuery(arr.optString(i))
                if (q.isNotEmpty() && seen.add(q.lowercase(Locale.ROOT))) {
                    loaded += q
                }
            }
            loaded
        }.getOrElse {
            YonsoundDiagnostics.failure(DiagnosticOperation.LOCAL_LIBRARY, it)
            emptyList()
        }
    }

    companion object {
        const val DEFAULT_FILE_NAME = "yonsound_search_history.json"
        const val MAX_ENTRIES = 30
        private val whitespaceRegex = Regex("\\s+")
    }
}
