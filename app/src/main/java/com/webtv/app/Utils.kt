package com.webtv.app

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.net.Uri

/** ¿Estamos corriendo en una TV (Google TV / Android TV)? */
fun isTv(ctx: Context): Boolean {
    val ui = ctx.getSystemService(Context.UI_MODE_SERVICE) as UiModeManager
    return ui.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
        ctx.packageManager.hasSystemFeature("android.software.leanback")
}

/** Convierte lo que escribe el usuario en una URL válida (o una búsqueda en Google). */
fun normalizeUrl(raw: String): String {
    val s = raw.trim()
    if (s.isEmpty()) return ""
    if (Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://.*").matches(s)) return s
    val isLocal = s.startsWith("localhost") || Regex("^\\d{1,3}(\\.\\d{1,3}){3}(:\\d+)?(/.*)?$").matches(s)
    if (isLocal) return "http://$s"
    val looksLikeHost = !s.contains(' ') && s.contains('.')
    return if (looksLikeHost) "https://$s"
    else "https://www.google.com/search?q=" + Uri.encode(s)
}

/** Página que se abre automáticamente al iniciar la app. */
const val DEFAULT_URL = "https://lamovie.org/series/los-simpson-1989/"

/** Clave estable de una página para guardar el progreso (sin # ni ?). */
fun progKey(url: String): String = url.substringBefore('#').substringBefore('?').trimEnd('/')
