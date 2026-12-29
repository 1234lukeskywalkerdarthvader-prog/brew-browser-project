package com.brew.browser

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceResponse
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

/**
 * Wizard on Android. Brew pretends https://wizard.invalid is a website: every request to it is answered
 * here, so search pages work with back, forward and reload like any other page.
 */
object Wizard {
    const val HOST = "wizard.invalid"

    private val BANGS = mapOf(
        "w" to "https://en.wikipedia.org/w/index.php?search=",
        "yt" to "https://www.youtube.com/results?search_query=",
        "g" to "https://www.google.com/search?q=",
        "gh" to "https://github.com/search?q=",
        "ddg" to "https://duckduckgo.com/?q=",
        "maps" to "https://www.openstreetmap.org/search?query=",
        "so" to "https://stackoverflow.com/search?q=",
    )

    data class Result(val title: String, val url: String, val snippet: String)
    data class Panel(val title: String, val desc: String, val extract: String, val thumb: String, val url: String)
    data class Answer(val label: String, val value: String, val note: String)
    data class Img(val title: String, val thumb: String, val image: String, val page: String, val src: String)

    private val cache = object : LinkedHashMap<String, Pair<Long, String>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, String>>?): Boolean = size > 60
    }
    private var template: String? = null

    // ---------------- small helpers ----------------
    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    private fun esc(s: String): String {
        val b = StringBuilder(s.length + 16)
        for (c in s) {
            when (c) {
                '&' -> b.append("&amp;")
                '<' -> b.append("&lt;")
                '>' -> b.append("&gt;")
                '"' -> b.append("&quot;")
                '\'' -> b.append("&#39;")
                else -> b.append(c)
            }
        }
        return b.toString()
    }

    private fun decode(s: String): String {
        var r = s.replace("&nbsp;", " ").replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
        r = Regex("&#x([0-9a-fA-F]+);").replace(r) { m -> codePoint(m.groupValues[1].toInt(16)) }
        r = Regex("&#(\\d+);").replace(r) { m -> codePoint(m.groupValues[1].toInt()) }
        return r
    }

    private fun codePoint(n: Int): String = try { String(Character.toChars(n)) } catch (e: Exception) { "" }

    private fun stripTags(s: String): String =
        decode(s.replace(Regex("<[^>]+>"), "")).replace(Regex("\\s+"), " ").trim()

    private fun httpUrl(u: String): String =
        if (u.startsWith("http://") || u.startsWith("https://")) u else ""

    private fun terms(q: String): List<String> =
        Regex("[\\p{L}\\p{N}]+").findAll(q.lowercase()).map { it.value }.filter { it.length > 1 }.distinct().take(8).toList()

    private fun highlight(text: String, terms: List<String>): String {
        var h = esc(text)
        for (t in terms) h = h.replace(Regex(Regex.escape(esc(t)), RegexOption.IGNORE_CASE), "<b>$0</b>")
        return h
    }

    // ---------------- search sources ----------------
    fun parseDdg(html: String): List<Result> {
        val out = ArrayList<Result>()
        val starts = Regex("<div[^>]+class=\"([^\"]*\\bresult\\b[^\"]*)\"[^>]*>").findAll(html).toList()
        for (i in starts.indices) {
            if (starts[i].groupValues[1].contains("result--ad")) continue
            val from = starts[i].range.first
            val to = if (i + 1 < starts.size) starts[i + 1].range.first else html.length
            val seg = html.substring(from, to)
            val a = Regex("<a\\s[^>]*class=\"result__a\"[^>]*>([\\s\\S]*?)</a>").find(seg) ?: continue
            val hrefRaw = Regex("href=\"([^\"]+)\"").find(a.value)?.groupValues?.get(1) ?: continue
            var href = decode(hrefRaw)
            val u = Regex("[?&]uddg=([^&]+)").find(href)
            href = if (u != null) URLDecoder.decode(u.groupValues[1], "UTF-8") else if (href.startsWith("//")) "https:$href" else href
            val url = httpUrl(href)
            if (url.isEmpty()) continue
            val s = Regex("class=\"result__snippet\"[^>]*>([\\s\\S]*?)</(?:a|div)>").find(seg)
            out.add(Result(stripTags(a.groupValues[1]), url, if (s != null) stripTags(s.groupValues[1]) else ""))
        }
        return out
    }

    private fun ddg(q: String): List<Result> {
        val html = Net.get("https://html.duckduckgo.com/html/?kl=wt-wt&q=" + enc(q))
        val r = parseDdg(html)
        if (r.isEmpty() && Regex("anomaly|captcha|challenge", RegexOption.IGNORE_CASE).containsMatchIn(html)) {
            throw java.io.IOException("DuckDuckGo asked for a human check")
        }
        return r
    }

    private fun norm(s: String): String = s.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    private fun wiki(q: String): Panel? {
        val base = "https://en.wikipedia.org"
        val j = JSONObject(Net.get(base + "/w/api.php?action=query&list=search&srlimit=3&format=json&utf8=1&srsearch=" + enc(q)))
        val hits = j.optJSONObject("query")?.optJSONArray("search") ?: return null
        if (hits.length() == 0) return null
        val top = hits.getJSONObject(0).getString("title")
        val qn = norm(q)
        val tn = norm(top)
        val words = qn.split(" ").filter { it.isNotEmpty() }
        val strong = tn == qn || (words.isNotEmpty() && words.all { tn.contains(it) } && tn.split(" ").size <= words.size + 2)
        if (!strong) return null
        val s = JSONObject(Net.get(base + "/api/rest_v1/page/summary/" + enc(top.replace(' ', '_'))))
        if (s.optString("type") == "disambiguation" || s.optString("extract").isEmpty()) return null
        return Panel(
            s.optString("title"),
            s.optString("description"),
            s.optString("extract"),
            httpUrl(s.optJSONObject("thumbnail")?.optString("source").orEmpty()),
            httpUrl(s.optJSONObject("content_urls")?.optJSONObject("desktop")?.optString("page").orEmpty()),
        )
    }

    private fun suggest(q: String): String {
        return try {
            val arr = JSONArray(Net.get("https://duckduckgo.com/ac/?type=list&q=" + enc(q.take(100)), 4000))
            val list = arr.getJSONArray(1)
            val out = JSONArray()
            for (i in 0 until minOf(6, list.length())) out.put(list.getString(i))
            out.toString()
        } catch (e: Exception) {
            "[]"
        }
    }

    // ---------------- images ----------------
    fun parseDdgImages(json: String): List<Img> {
        val arr = JSONObject(json).optJSONArray("results") ?: return emptyList()
        val out = ArrayList<Img>()
        for (i in 0 until arr.length()) {
            val r = arr.optJSONObject(i) ?: continue
            val thumb = httpUrl(r.optString("thumbnail"))
            val image = httpUrl(r.optString("image"))
            if (thumb.isEmpty() || image.isEmpty()) continue
            out.add(Img(stripTags(r.optString("title")), thumb, image, httpUrl(r.optString("url")), "DuckDuckGo"))
        }
        return out
    }

    fun parseCommons(json: String): List<Img> {
        val pages = JSONObject(json).optJSONObject("query")?.optJSONObject("pages") ?: return emptyList()
        val list = ArrayList<JSONObject>()
        val keys = pages.keys()
        while (keys.hasNext()) list.add(pages.getJSONObject(keys.next()))
        list.sortBy { it.optInt("index") }
        val okTypes = setOf("image/jpeg", "image/png", "image/gif", "image/webp")
        val out = ArrayList<Img>()
        for (p in list) {
            val ii = p.optJSONArray("imageinfo")?.optJSONObject(0) ?: continue
            if (ii.optString("mime") !in okTypes) continue
            val image = httpUrl(ii.optString("url"))
            val thumb = httpUrl(ii.optString("thumburl").ifEmpty { ii.optString("url") })
            if (image.isEmpty() || thumb.isEmpty()) continue
            val title = p.optString("title").removePrefix("File:").replace(Regex("\\.[A-Za-z0-9]+$"), "").replace('_', ' ')
            out.add(Img(title, thumb, image, httpUrl(ii.optString("descriptionurl")), "Wikimedia Commons"))
        }
        return out
    }

    private fun imagesDdg(q: String): List<Img> {
        val html = Net.get("https://duckduckgo.com/?iax=images&ia=images&q=" + enc(q))
        val m = Regex("vqd=[\"']?([\\d-]+)[\"']?").find(html) ?: throw java.io.IOException("DuckDuckGo images need a check right now")
        val raw = Net.get(
            "https://duckduckgo.com/i.js?l=wt-wt&o=json&f=,,,,,&p=1&q=" + enc(q) + "&vqd=" + m.groupValues[1], 8000,
            mapOf("Referer" to "https://duckduckgo.com/", "Accept" to "application/json"),
        )
        return parseDdgImages(raw)
    }

    private fun imagesCommons(q: String): List<Img> {
        val raw = Net.get(
            "https://commons.wikimedia.org/w/api.php?action=query&generator=search&gsrnamespace=6&gsrlimit=40&prop=imageinfo" +
                "&iiprop=url%7Csize%7Cmime&iiurlwidth=360&format=json&gsrsearch=" + enc(q),
        )
        return parseCommons(raw)
    }

    fun mergeImages(lists: List<List<Img>>): List<Img> {
        val out = ArrayList<Img>()
        val seen = HashSet<String>()
        var n = 0
        while (out.size < 90) {
            var any = false
            for (l in lists) {
                if (n >= l.size) continue
                any = true
                val k = l[n].image.removePrefix("https://").removePrefix("http://").substringBefore('?')
                if (seen.add(k)) out.add(l[n])
            }
            if (!any) break
            n++
        }
        return out
    }

    // ---------------- Cast a Spell ----------------
    fun pickInteresting(pages: List<JSONObject>): String {
        val sorted = pages.sortedByDescending { it.optString("extract").length }
        val junk = Regex("may refer to|disambiguation|^List of ", RegexOption.IGNORE_CASE)
        val notJunk = { p: JSONObject -> !junk.containsMatchIn(p.optString("extract") + " " + p.optString("title")) }
        val best = sorted.firstOrNull { it.optString("extract").length >= 200 && notJunk(it) } ?: sorted.firstOrNull { notJunk(it) } ?: sorted.firstOrNull()
        return if (best == null) "" else httpUrl(best.optString("fullurl"))
    }

    /** A random, interesting Wikipedia article (call off the main thread). */
    fun randomArticle(): String {
        try {
            val raw = Net.get(
                "https://en.wikipedia.org/w/api.php?action=query&generator=random&grnnamespace=0&grnlimit=10&prop=extracts%7Cinfo" +
                    "&exintro=1&explaintext=1&exchars=400&exlimit=max&inprop=url&format=json",
            )
            val pages = JSONObject(raw).optJSONObject("query")?.optJSONObject("pages")
            if (pages != null) {
                val list = ArrayList<JSONObject>()
                val keys = pages.keys()
                while (keys.hasNext()) list.add(pages.getJSONObject(keys.next()))
                val url = pickInteresting(list)
                if (url.isNotEmpty()) return url
            }
        } catch (e: Exception) {
            // fall through
        }
        return "https://en.wikipedia.org/wiki/Special:Random"
    }

    /** The #1 result for a search (call off the main thread). */
    fun lucky(q: String): String {
        bang(q)?.let { return it }
        try {
            val first = ddg(q).firstOrNull()
            if (first != null) return first.url
        } catch (e: Exception) {
            // fall through
        }
        return "https://$HOST/search?q=" + enc(q)
    }

    // ---------------- shortcuts, quick answers, addresses ----------------
    fun bang(q: String): String? {
        val m = Regex("!(\\w+)\\s+(.+)").matchEntire(q.trim()) ?: return null
        val base = BANGS[m.groupValues[1].lowercase()] ?: return null
        return base + enc(m.groupValues[2])
    }

    /** Turns what you typed into a web address, or null if it is a search. */
    fun asUrl(input: String): String? {
        val s = input.trim()
        if (Regex("[a-zA-Z][a-zA-Z0-9+.-]*://.*").matches(s)) return if (s.startsWith("http", ignoreCase = true)) s else null
        if (Regex("localhost(:\\d+)?([/?#].*)?", RegexOption.IGNORE_CASE).matches(s) ||
            Regex("(\\d{1,3}\\.){3}\\d{1,3}(:\\d+)?([/?#].*)?").matches(s)
        ) return "http://$s"
        if (!s.contains(' ') && Regex("[^\\s/]+\\.[^\\s/.]{2,}(:\\d+)?([/?#].*)?").matches(s)) return "https://$s"
        return null
    }

    private class Calc(private val s: String) {
        private var i = 0
        private fun peek(): Char { while (i < s.length && s[i] == ' ') i++; return if (i < s.length) s[i] else '\u0000' }
        fun parse(): Double {
            val v = expr()
            if (peek() != '\u0000') throw IllegalArgumentException("extra input")
            return v
        }
        private fun expr(): Double {
            var v = term()
            while (true) {
                val c = peek()
                if (c == '+') { i++; v += term() } else if (c == '-') { i++; v -= term() } else return v
            }
        }
        private fun term(): Double {
            var v = unary()
            while (true) {
                val c = peek()
                if (c == '*') { i++; v *= unary() } else if (c == '/') { i++; v /= unary() } else if (c == '%') { i++; v %= unary() } else return v
            }
        }
        private fun unary(): Double {
            val c = peek()
            if (c == '-') { i++; return -unary() }
            if (c == '+') { i++; return unary() }
            return power()
        }
        private fun power(): Double {
            val b = atom()
            if (peek() == '^') { i++; return Math.pow(b, unary()) }
            return b
        }
        private fun atom(): Double {
            if (peek() == '(') {
                i++
                val v = expr()
                if (peek() != ')') throw IllegalArgumentException("missing )")
                i++
                return v
            }
            val start = i
            while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
            if (start == i) throw IllegalArgumentException("number expected")
            return s.substring(start, i).toDouble()
        }
    }

    fun instant(q: String): Answer? {
        val s = q.trim()
        if (s.length <= 100 && Regex("[\\d\\s+\\-*/().%^]+").matches(s) && s.any { it.isDigit() } && s.any { it in "+-*/^%" }) {
            try {
                val v = Calc(s).parse()
                if (!v.isNaN() && !v.isInfinite()) {
                    val r = Math.round(v * 1e10) / 1e10
                    val text = if (r == Math.floor(r) && Math.abs(r) < 1e15) r.toLong().toString() else r.toString()
                    return Answer(s, text, "")
                }
            } catch (e: Exception) {
                // not a sum
            }
        }
        val d = Regex("(?:roll\\s+)?(\\d{0,2})d(\\d{1,3})", RegexOption.IGNORE_CASE).matchEntire(s)
        if (d != null) {
            val n = (d.groupValues[1].toIntOrNull() ?: 1).coerceIn(1, 20)
            val sides = (d.groupValues[2].toIntOrNull() ?: 6).coerceAtLeast(2)
            val rolls = List(n) { 1 + (Math.random() * sides).toInt() }
            return Answer("Rolling " + n + "d" + sides, rolls.sum().toString(), if (n > 1) rolls.joinToString(" + ") else "")
        }
        return null
    }

    // ---------------- pages ----------------
    private fun render(ctx: Context, vars: Map<String, String>): String {
        val t = template ?: ctx.assets.open("wizard/results.html").bufferedReader().use { it.readText() }.also { template = it }
        val all = HashMap(vars)
        all.putIfAbsent("ACTION", "/search")
        return Regex("\\{\\{(\\w+)\\}\\}").replace(t) { m -> all[m.groupValues[1]] ?: "" }
    }

    private fun resultsHtml(ctx: Context, q: String): String {
        val b = bang(q)
        if (b != null) {
            val u = esc(b)
            return render(ctx, mapOf("TITLE" to "Wizard", "Q" to esc(q), "RESULTS" to "<p class=\"hello\">Taking you there… <a href=\"$u\">Tap here if nothing happens</a></p><script>location.replace(" + JSONObject.quote(b) + ")</script>"))
        }
        val ts = terms(q)
        var error = ""
        val wikiTask = FutureTask<Panel?> { try { wiki(q) } catch (e: Exception) { null } }
        Thread(wikiTask).start()
        val web: List<Result> = try { ddg(q) } catch (e: Exception) { error = e.message ?: "Unknown error"; emptyList() }
        val panel: Panel? = try { wikiTask.get(6, TimeUnit.SECONDS) } catch (e: Exception) { null }

        val ddgLink = "https://duckduckgo.com/?q=" + enc(q)
        val items = StringBuilder()
        for (r in web) {
            var host = ""
            var rest = ""
            try {
                val u = Uri.parse(r.url)
                host = (u.host ?: "").removePrefix("www.")
                rest = (u.path ?: "").trimEnd('/')
            } catch (e: Exception) {
                // show nothing
            }
            items.append("<article class=\"r\"><div class=\"u\">").append(esc(host)).append(esc(rest.take(60))).append("</div><h3><a href=\"")
                .append(esc(r.url)).append("\" rel=\"noopener noreferrer\">").append(esc(r.title.ifEmpty { r.url })).append("</a></h3><p>")
                .append(highlight(r.snippet, ts)).append("</p></article>")
        }
        val ans = instant(q)
        val answer = if (ans == null) "" else "<div class=\"ans\"><small>" + esc(ans.label) + "</small><div class=\"v\">" + esc(ans.value) + "</div>" +
            (if (ans.note.isEmpty()) "" else "<small>" + esc(ans.note) + "</small>") + "</div>"
        val panelHtml = if (panel == null) "" else "<div class=\"panel\">" +
            (if (panel.thumb.isEmpty()) "" else "<img src=\"" + esc(panel.thumb) + "\" alt=\"\" referrerpolicy=\"no-referrer\">") +
            "<h2>" + esc(panel.title) + "</h2><p class=\"d\">" + esc(panel.desc) + "</p><p>" + esc(panel.extract.take(500)) + (if (panel.extract.length > 500) "…" else "") + "</p>" +
            (if (panel.url.isEmpty()) "" else "<a href=\"" + esc(panel.url) + "\" rel=\"noopener noreferrer\">Read more on Wikipedia</a>") + "</div>"
        val err = if (web.isEmpty() && error.isNotEmpty()) "<div class=\"err\"><b>Wizard couldn’t reach its search sources.</b><br>" + esc(error) +
            "<br><a href=\"" + esc(ddgLink) + "\">Try this search on DuckDuckGo</a></div>" else ""
        val more = if (web.isEmpty()) (if (err.isEmpty() && items.isEmpty()) "<p>No results. Try different words.</p>" else "")
        else "<p class=\"more\">Results from DuckDuckGo. <a href=\"" + esc(ddgLink) + "\">See more on DuckDuckGo</a></p>"
        return render(ctx, mapOf("TITLE" to esc(q) + " – Wizard", "Q" to esc(q), "TABS" to tabs(q, false), "ANSWER" to answer, "ERROR" to err, "PANEL" to panelHtml, "RESULTS" to items.toString(), "MORE" to more))
    }

    private fun tabs(q: String, images: Boolean): String {
        val e = enc(q)
        return "<nav class=\"tabs\" aria-label=\"Search type\"><a href=\"/search?q=$e\"" + (if (!images) " class=\"on\"" else "") + ">All</a>" +
            "<a href=\"/images?q=$e\"" + (if (images) " class=\"on\"" else "") + ">Images</a></nav>"
    }

    private fun imagesHtml(ctx: Context, q: String): String {
        val ddgTask = FutureTask<List<Img>> { imagesDdg(q) }
        val comTask = FutureTask<List<Img>> { imagesCommons(q) }
        Thread(ddgTask).start()
        Thread(comTask).start()
        val lists = ArrayList<List<Img>>()
        val used = ArrayList<String>()
        var error = ""
        for ((name, task) in listOf("DuckDuckGo" to ddgTask, "Wikimedia Commons" to comTask)) {
            try {
                val r = task.get(10, TimeUnit.SECONDS)
                if (r.isNotEmpty()) { lists.add(r); used.add(name) }
            } catch (e: Exception) {
                error = e.cause?.message ?: e.message ?: "Unknown error"
            }
        }
        val images = mergeImages(lists)
        val json = JSONArray()
        val tiles = StringBuilder()
        for ((n, i) in images.withIndex()) {
            json.put(JSONObject().put("title", i.title).put("thumb", i.thumb).put("image", i.image).put("page", i.page).put("src", i.src))
            tiles.append("<button class=\"tile\" data-i=\"").append(n).append("\" aria-label=\"").append(esc(i.title.ifEmpty { "Image" }))
                .append("\"><img src=\"").append(esc(i.thumb)).append("\" alt=\"").append(esc(i.title)).append("\" loading=\"lazy\" referrerpolicy=\"no-referrer\"></button>")
        }
        val data = json.toString().replace("<", "\\u003c").replace(">", "\\u003e").replace("&", "\\u0026")
        val ddgLink = "https://duckduckgo.com/?iax=images&ia=images&q=" + enc(q)
        val err = if (images.isEmpty()) "<div class=\"err\"><b>" + (if (error.isNotEmpty()) "Wizard couldn’t reach its image sources." else "No images found.") + "</b><br>" +
            esc(error) + (if (error.isNotEmpty()) "<br>" else "") + "<a href=\"" + esc(ddgLink) + "\">Try this search on DuckDuckGo</a></div>" else ""
        val more = if (images.isEmpty()) "" else "<p class=\"more\">Images from " + esc(used.joinToString(" + ")) +
            ". Tap one to download it or set it as your background. Check an image’s license before you reuse it.</p>"
        val grid = err + "<div class=\"grid\" id=\"grid\">" + tiles + "</div><script type=\"application/json\" id=\"data\">" + data + "</script>"
        return render(ctx, mapOf("TITLE" to esc(q) + " – Images – Wizard", "Q" to esc(q), "ACTION" to "/images", "TABS" to tabs(q, true), "RESULTS" to grid, "MORE" to more))
    }

    private fun imagesPage(ctx: Context, q: String): String {
        if (q.isEmpty()) return page(ctx, q)
        val key = "img:" + q.lowercase()
        synchronized(cache) {
            val c = cache[key]
            if (c != null && System.currentTimeMillis() - c.first < 300000) return c.second
        }
        val html = imagesHtml(ctx, q)
        if (html.contains("class=\"tile\"")) synchronized(cache) { cache[key] = System.currentTimeMillis() to html }
        return html
    }

    private fun page(ctx: Context, q: String): String {
        if (q.isEmpty()) return render(ctx, mapOf("TITLE" to "Wizard", "Q" to "", "RESULTS" to "<p class=\"hello\">Search the web, with a little magic.</p>"))
        val key = q.lowercase()
        synchronized(cache) {
            val c = cache[key]
            if (c != null && System.currentTimeMillis() - c.first < 300000) return c.second
        }
        val html = resultsHtml(ctx, q)
        if (!html.contains("couldn’t reach its search sources")) synchronized(cache) { cache[key] = System.currentTimeMillis() to html }
        return html
    }

    private fun response(mime: String, body: ByteArray, status: Int = 200, cacheSeconds: Int = 0): WebResourceResponse {
        val headers = HashMap<String, String>()
        headers["Referrer-Policy"] = "no-referrer"
        if (cacheSeconds > 0) headers["Cache-Control"] = "max-age=$cacheSeconds"
        return WebResourceResponse(mime, "utf-8", status, when (status) { 200 -> "OK"; 404 -> "Not Found"; else -> "Error" }, headers, ByteArrayInputStream(body))
    }

    /** Answers a request for https://wizard.invalid/... (called off the main thread). */
    fun handle(ctx: Context, uri: Uri): WebResourceResponse {
        return try {
            when (uri.path) {
                "/", "/search" -> response("text/html", page(ctx, (uri.getQueryParameter("q") ?: "").trim().take(300)).toByteArray())
                "/images" -> response("text/html", imagesPage(ctx, (uri.getQueryParameter("q") ?: "").trim().take(300)).toByteArray())
                "/suggest" -> response("application/json", suggest(uri.getQueryParameter("q") ?: "").toByteArray())
                "/logo.svg" -> response("image/svg+xml", ctx.assets.open("wizard/logo.svg").use { it.readBytes() }, cacheSeconds = 86400)
                "/fonts/bricolage.woff2" -> response("font/woff2", ctx.assets.open("fonts/bricolage.woff2").use { it.readBytes() }, cacheSeconds = 86400)
                else -> response("text/html", "<h1>Not found</h1>".toByteArray(), 404)
            }
        } catch (e: Exception) {
            response("text/html", "<h1>Something went wrong</h1>".toByteArray(), 500)
        }
    }
}
