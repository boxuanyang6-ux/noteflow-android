package com.ayato.notes.ui

import android.content.Context
import org.json.JSONArray

internal const val MAX_SEARCH_HISTORY_ITEMS = 8

interface SearchHistoryStore {
    fun load(): List<String>
    fun save(queries: List<String>)
}

object EmptySearchHistoryStore : SearchHistoryStore {
    override fun load(): List<String> = emptyList()

    override fun save(queries: List<String>) = Unit
}

class SharedPreferencesSearchHistoryStore(context: Context) : SearchHistoryStore {
    private val preferences = context.applicationContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE
    )

    override fun load(): List<String> {
        val encoded = preferences.getString(SEARCH_HISTORY_KEY, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(encoded)
            buildList {
                for (index in 0 until array.length()) {
                    array.optString(index).trim().takeIf(String::isNotEmpty)?.let(::add)
                }
            }
        }.getOrDefault(emptyList())
    }

    override fun save(queries: List<String>) {
        val array = JSONArray()
        queries.forEach { array.put(it) }
        preferences.edit().putString(SEARCH_HISTORY_KEY, array.toString()).apply()
    }

    private companion object {
        const val PREFERENCES_NAME = "noteflow_search_history"
        const val SEARCH_HISTORY_KEY = "recent_queries"
    }
}
