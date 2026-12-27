package com.brew.browser

import java.util.concurrent.atomic.AtomicInteger

object Adblock {
    val count = AtomicInteger(0)

    private val BLOCKED: Set<String> = (
        "doubleclick.net googlesyndication.com googleadservices.com adservice.google.com pagead2.googlesyndication.com " +
            "google-analytics.com adnxs.com adsrvr.org taboola.com outbrain.com criteo.com criteo.net rubiconproject.com " +
            "pubmatic.com openx.net casalemedia.com amazon-adsystem.com scorecardresearch.com quantserve.com moatads.com " +
            "adsafeprotected.com 2mdn.net advertising.com yieldmo.com media.net smartadserver.com adform.net bidswitch.net " +
            "contextweb.com lijit.com sharethrough.com indexww.com teads.tv zedo.com serving-sys.com mathtag.com bluekai.com " +
            "krxd.net demdex.net everesttech.net adcolony.com applovin.com hotjar.com mouseflow.com fullstory.com " +
            "ads.twitter.com analytics.twitter.com ads.linkedin.com ads.pinterest.com ads.tiktok.com analytics.tiktok.com " +
            "revcontent.com mgid.com adroll.com popads.net propellerads.com exoclick.com trafficjunky.net juicyads.com " +
            "adsterra.com clickadu.com hilltopads.net onclickads.net adskeeper.com yandexadexchange.net adition.com " +
            "tapad.com 33across.com triplelift.com gumgum.com conversantmedia.com spotxchange.com springserve.com " +
            "imrworldwide.com chartbeat.net outbrainimg.com ads-twitter.com amplitude.com"
        ).split(" ").toSet()

    fun isBlocked(host: String?): Boolean {
        var h = host ?: return false
        while (h.contains('.')) {
            if (h in BLOCKED) return true
            h = h.substringAfter('.')
        }
        return false
    }

    private const val CSS = "ins.adsbygoogle,.adsbygoogle,[id^=\"google_ads_\"],[id^=\"div-gpt-ad\"],.ad-banner,.advertisement," +
        "[aria-label=\"Advertisement\"],[data-ad-slot],iframe[src*=\"doubleclick.net\"],iframe[src*=\"googlesyndication\"]{display:none!important}"

    /** Hides ad slots that were left on the page. */
    val JS: String = "(function(){var s=document.createElement('style');s.textContent='" + CSS + "';(document.head||document.documentElement).appendChild(s)})()"
}
