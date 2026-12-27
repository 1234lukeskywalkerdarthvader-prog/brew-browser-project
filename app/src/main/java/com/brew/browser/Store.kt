package com.brew.browser

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

data class Mark(val url: String, val title: String)
data class Visit(val url: String, val title: String, val host: String, val t: Long)
data class Site(val label: String, val url: String, val level: Double)
data class SavedTab(val url: String, val title: String)

class Store(ctx: Context) {
    private val p = ctx.getSharedPreferences("brew", Context.MODE_PRIVATE)

    var adblock: Boolean
        get() = p.getBoolean("adblock", true)
        set(v) { p.edit().putBoolean("adblock", v).apply() }

    var engine: String
        get() = p.getString("engine", "wizard") ?: "wizard"
        set(v) { p.edit().putString("engine", v).apply() }

    var lastVersion: String
        get() = p.getString("lastVersion", "") ?: ""
        set(v) { p.edit().putString("lastVersion", v).apply() }

    private fun readArray(key: String): JSONArray =
        try { JSONArray(p.getString(key, "[]")) } catch (e: Exception) { JSONArray() }

    // ---- session ----
    fun saveTabs(tabs: List<SavedTab>, activeIndex: Int) {
        val arr = JSONArray()
        for (t in tabs) arr.put(JSONObject().put("url", t.url).put("title", t.title))
        p.edit().putString("tabs", arr.toString()).putInt("activeTab", activeIndex).apply()
    }

    fun loadTabs(): List<SavedTab> {
        val arr = readArray("tabs")
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            SavedTab(o.optString("url"), o.optString("title"))
        }
    }

    fun activeTabIndex(): Int = p.getInt("activeTab", 0)

    // ---- bookmarks ----
    fun bookmarks(): List<Mark> {
        val arr = readArray("bookmarks")
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Mark(o.optString("url"), o.optString("title"))
        }
    }

    private fun saveMarks(list: List<Mark>) {
        val arr = JSONArray()
        for (m in list) arr.put(JSONObject().put("url", m.url).put("title", m.title))
        p.edit().putString("bookmarks", arr.toString()).apply()
    }

    fun isBookmarked(url: String): Boolean = bookmarks().any { it.url == url }

    /** Returns true if the page is now bookmarked. */
    fun toggleBookmark(url: String, title: String): Boolean {
        val list = bookmarks().toMutableList()
        val i = list.indexOfFirst { it.url == url }
        val added = i < 0
        if (added) list.add(Mark(url, title)) else list.removeAt(i)
        saveMarks(list)
        return added
    }

    fun removeBookmark(url: String) {
        saveMarks(bookmarks().filter { it.url != url })
    }

    // ---- history ----
    fun history(): List<Visit> {
        val arr = readArray("history")
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Visit(o.optString("url"), o.optString("title"), o.optString("host"), o.optLong("t"))
        }
    }

    private fun saveHistory(list: List<Visit>) {
        val arr = JSONArray()
        for (v in list.take(500)) arr.put(JSONObject().put("url", v.url).put("title", v.title).put("host", v.host).put("t", v.t))
        p.edit().putString("history", arr.toString()).apply()
    }

    fun addVisit(url: String, title: String) {
        val uri = Uri.parse(url)
        val host = uri.host ?: return
        if (uri.scheme != "http" && uri.scheme != "https") return
        if (host == Wizard.HOST) return
        val list = history().toMutableList()
        if (list.isNotEmpty() && list[0].url == url) {
            if (list[0].title.isEmpty() && title.isNotEmpty()) {
                list[0] = list[0].copy(title = title)
                saveHistory(list)
            }
            return
        }
        list.add(0, Visit(url, title, host, System.currentTimeMillis()))
        saveHistory(list)
    }

    fun clearHistory() {
        p.edit().putString("history", "[]").apply()
    }

    // ---- bottle shortcuts on the new tab page ----
    private val defaults = listOf(
        "Mail" to "https://mail.google.com",
        "Video" to "https://www.youtube.com",
        "News" to "https://news.google.com",
        "Music" to "https://open.spotify.com",
        "Maps" to "https://maps.google.com",
        "Shop" to "https://www.amazon.com",
    )

    private fun bare(host: String): String = host.removePrefix("www.")

    fun topSites(): List<Site> {
        val counts = HashMap<String, Int>()
        for (v in history()) {
            val h = bare(v.host)
            counts[h] = (counts[h] ?: 0) + 1
        }
        val ranked = counts.entries.sortedByDescending { it.value }.take(6)
        val max = (ranked.firstOrNull()?.value ?: 1).toDouble()
        val out = ranked.map {
            val label = it.key.substringBefore('.').replaceFirstChar { c -> c.uppercase() }
            Site(label, "https://" + it.key, 0.25 + 0.75 * (it.value / max))
        }.toMutableList()
        for ((label, url) in defaults) {
            if (out.size >= 6) break
            val host = bare(Uri.parse(url).host.orEmpty())
            if (out.none { bare(Uri.parse(it.url).host.orEmpty()) == host }) out.add(Site(label, url, 0.18))
        }
        return out
    }

    fun topSitesJson(): String {
        val arr = JSONArray()
        for (s in topSites()) arr.put(JSONObject().put("label", s.label).put("url", s.url).put("level", s.level))
        return arr.toString()
    }
}
