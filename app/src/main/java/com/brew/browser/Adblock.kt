package com.brew.browser

import java.util.concurrent.atomic.AtomicInteger

/** A short starter list. Add more ad domains to HOSTS to block more. */
object Adblock {
    val count = AtomicInteger()

    private val HOSTS = setOf(
        "doubleclick.net", "googlesyndication.com", "googleadservices.com", "google-analytics.com",
        "googletagservices.com", "adservice.google.com", "amazon-adsystem.com", "adnxs.com",
        "taboola.com", "outbrain.com", "criteo.com", "criteo.net", "pubmatic.com", "rubiconproject.com",
        "openx.net", "scorecardresearch.com", "adsafeprotected.com", "moatads.com", "popads.net",
        "propellerads.com", "advertising.com", "smartadserver.com", "casalemedia.com", "quantserve.com",
    )

    fun isBlocked(host: String?): Boolean {
        var h = host?.lowercase() ?: return false
        while (h.contains('.')) {
            if (h in HOSTS) return true
            h = h.substringAfter('.')
        }
        return false
    }

    /** Hides the empty boxes left behind by blocked ads. */
    const val JS = "(function(){var s=document.createElement('style');" +
        "s.textContent='ins.adsbygoogle,[id^=\"google_ads\"],[id^=\"div-gpt-ad\"],.taboola,.OUTBRAIN{display:none!important}';" +
        "(document.head||document.documentElement).appendChild(s)})()"
}
