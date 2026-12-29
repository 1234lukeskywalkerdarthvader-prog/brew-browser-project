package com.brew.browser

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

class SavedTab(val url: String, val title: String)

class Store(context: Context) {
    private val p = context.getSharedPreferences("brew", Context.MODE_PRIVATE)

    var adblock: Boolean
        get() = p.getBoolean("adblock", true)
        set(v) = p.edit().putBoolean("adblock", v).apply()
    var engine: String
        get() = p.getString("engine", "wizard") ?: "wizard"
        set(v) = p.edit().putString("engine", v).apply()
    var lastVersion: String
        get() = p.getString("version", "") ?: ""
        set(v) = p.edit().putString("version", v).apply()

    private fun read(key: String): List<SavedTab> {
        val a = JSONArray(p.getString(key, "[]"))
        return (0 until a.length()).map { a.getJSONObject(it).let { o -> SavedTab(o.getString("url"), o.optString("title")) } }
    }

    private fun write(key: String, list: List<SavedTab>) {
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("url", it.url).put("title", it.title)) }
        p.edit().putString(key, a.toString()).apply()
    }

    fun loadTabs() = read("tabs")
    fun activeTabIndex() = p.getInt("active", 0)
    fun saveTabs(tabs: List<SavedTab>, active: Int) {
        write("tabs", tabs)
        p.edit().putInt("active", active).apply()
    }

    fun bookmarks() = read("bookmarks")
    fun isBookmarked(url: String) = bookmarks().any { it.url == url }
    fun removeBookmark(url: String) = write("bookmarks", bookmarks().filter { it.url != url })
    fun toggleBookmark(url: String, title: String): Boolean {
        if (isBookmarked(url)) { removeBookmark(url); return false }
        write("bookmarks", listOf(SavedTab(url, title)) + bookmarks())
        return true
    }

    fun history() = read("history")
    fun clearHistory() = write("history", emptyList())
    fun addVisit(url: String, title: String) {
        if (!url.startsWith("http") || Uri.parse(url).host == Wizard.HOST) return
        write("history", (listOf(SavedTab(url, title)) + history().filter { it.url != url }).take(300))
    }

    /** The six most visited sites in recent history, for the bottle shelf. */
    fun topSitesJson(): String {
        val top = history().mapNotNull { Uri.parse(it.url).host }.groupingBy { it }.eachCount()
            .entries.sortedByDescending { it.value }.take(6)
        val a = JSONArray()
        val max = top.firstOrNull()?.value ?: 1
        for ((host, n) in top) {
            val label = host.removePrefix("www.").substringBefore('.').replaceFirstChar { it.uppercase() }
            a.put(JSONObject().put("url", "https://$host").put("label", label).put("level", n.toDouble() / max))
        }
        return a.toString()
    }
}
