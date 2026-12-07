package com.webtv.app

import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** Bloqueo de publicidad: lista de dominios de anuncios + patrones + lista propia editable desde la app. */
object AdBlock {

    private val base: Set<String> = hashSetOf(
        // Google / grandes redes de anuncios
        "doubleclick.net", "googlesyndication.com", "googleadservices.com", "adservice.google.com",
        "pagead2.googlesyndication.com", "imasdk.googleapis.com", "google-analytics.com",
        "amazon-adsystem.com", "adnxs.com", "rubiconproject.com", "pubmatic.com", "openx.net",
        "criteo.com", "criteo.net", "casalemedia.com", "smartadserver.com", "adform.net",
        "33across.com", "yieldmo.com", "sharethrough.com", "teads.tv", "moatads.com",
        "adsrvr.org", "advertising.com", "bidswitch.net", "contextweb.com", "lijit.com",
        // Popunder / popups / push (típicas de sitios de streaming)
        "popads.net", "popcash.net", "propellerads.com", "propellerclick.com", "exoclick.com",
        "exosrv.com", "exdynsrv.com", "juicyads.com", "trafficjunky.net", "trafficfactory.biz",
        "adsterra.com", "adsterratools.com", "hilltopads.net", "hilltopads.com", "onclickads.net",
        "onclkds.com", "clickadu.com", "clickaine.com", "adcash.com", "a-ads.com", "ad-maven.com",
        "admaven.com", "monetag.com", "popmyads.com", "tsyndicate.com", "realsrv.com", "magsrv.com",
        "adsco.re", "acscdn.com", "ero-advertising.com", "adxpansion.com", "trafficstars.com",
        "adtng.com", "plugrush.com", "zeropark.com", "evadav.com", "pushground.com", "pushengage.com",
        "cdn4ads.com", "adk2x.com", "adsrvmedia.net", "pop.mynativeplatform.com", "mnaspm.com",
        "richpush.co", "pushwhy.com", "notifpush.com", "clickaine.com", "dolohen.com", "go.oclasrv.com",
        // Publicidad nativa / recomendados
        "mgid.com", "taboola.com", "outbrain.com", "revcontent.com", "bidvertiser.com", "adskeeper.com",
        "adspyglass.com", "content.ad", "zergnet.com", "yllix.com", "adsco.re"
    )

    @Volatile var enabled = true
    @Volatile var custom: Set<String> = emptySet()   // dominios que la persona decidió bloquear
    @Volatile var allow: Set<String> = emptySet()    // dominios que la persona permitió aunque estén en la lista

    val blockedCount = AtomicInteger(0)
    val blockedHosts = ConcurrentHashMap<String, Int>()
    val seenHosts = ConcurrentHashMap<String, Int>()      // terceros que se cargaron (no bloqueados)
    val blockedNavs = ConcurrentHashMap<String, String>() // redirecciones / popups bloqueados: host -> url

    private val adPath = Regex(
        "(/ads?/|/adserver|/adframe|/advert|popunder|pop-under|/prebid|/banners?/|/vast[./?]|[?&]adunit)",
        RegexOption.IGNORE_CASE
    )

    private val mediaExt = Regex("\\.(m3u8|mpd|ts|m4s|mp4|webm|m4a|mp3|aac|key|vtt|srt)$", RegexOption.IGNORE_CASE)

    /** Dominio "registrable" aproximado (últimas 2 etiquetas, o 3 en co.uk, com.mx…). */
    fun reg(host: String): String {
        val l = host.lowercase().split('.')
        if (l.size <= 2) return host.lowercase()
        val second = l[l.size - 2]
        return if (l.last().length == 2 && second.length <= 3) l.takeLast(3).joinToString(".")
        else l.takeLast(2).joinToString(".")
    }

    fun sameSite(a: String, b: String) = reg(a) == reg(b)

    fun isBlockedHost(host: String): Boolean {
        var h = host.lowercase()
        while (true) {
            if (h in allow) return false
            if (h in base || h in custom) return true
            val i = h.indexOf('.')
            if (i < 0 || h.indexOf('.', i + 1) < 0) return false
            h = h.substring(i + 1)
        }
    }

    /** ¿Se debe bloquear esta petición (imagen, script, iframe…)? */
    fun shouldBlock(req: WebResourceRequest, pageHost: String?): Boolean {
        val scheme = req.url.scheme
        if (scheme != "http" && scheme != "https") return false
        val host = req.url.host?.lowercase() ?: return false
        val third = pageHost != null && !sameSite(host, pageHost)
        val path = req.url.path ?: ""
        val isMedia = mediaExt.containsMatchIn(path)          // trozos de video/audio/subtítulos: jamás se bloquean por patrón
        val blocked = isBlockedHost(host) || (third && !isMedia && host !in allow && adPath.containsMatchIn(req.url.toString()))
        if (blocked) {
            blockedCount.incrementAndGet()
            blockedHosts.merge(host, 1) { a, b -> a + b }
        } else if (third) {
            seenHosts.merge(host, 1) { a, b -> a + b }
        }
        return blocked
    }

    fun noteBlockedNav(key: String, url: String) {
        blockedCount.incrementAndGet()
        blockedNavs[key] = url
    }

    fun empty() = WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
}
