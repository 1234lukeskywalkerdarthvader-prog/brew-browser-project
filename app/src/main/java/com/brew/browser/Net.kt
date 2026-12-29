package com.brew.browser

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

object Net {
    const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36"

    fun get(url: String, readTimeout: Int = 8000, headers: Map<String, String> = emptyMap()): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 6000
        c.readTimeout = readTimeout
        c.setRequestProperty("User-Agent", UA)
        c.setRequestProperty("Accept-Language", "en-US,en;q=0.9")
        for ((k, v) in headers) c.setRequestProperty(k, v)
        try {
            if (c.responseCode !in 200..299) throw IOException("HTTP " + c.responseCode)
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    /** Downloads an image into memory (used for "Set as Brew background"). */
    fun getImageBytes(url: String, referer: String?, maxBytes: Int): ByteArray {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 15000
        c.setRequestProperty("User-Agent", UA)
        c.setRequestProperty("Accept", "image/*")
        if (referer != null && (referer.startsWith("http://") || referer.startsWith("https://"))) c.setRequestProperty("Referer", referer)
        try {
            if (c.responseCode !in 200..299) throw IOException("HTTP " + c.responseCode)
            if ((c.contentType ?: "").startsWith("image/").not()) throw IOException("That link isn\u2019t an image")
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16384)
            c.inputStream.use { input ->
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > maxBytes) throw IOException("That image is too large")
                }
            }
            return out.toByteArray()
        } finally {
            c.disconnect()
        }
    }
}
