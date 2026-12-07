package com.webtv.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

data class Embed(val url: String, val server: String, val language: String, val quality: String)
data class CatEp(val id: Int, val s: Int, val e: Int, val embeds: List<Embed>)

/**
 * Catálogo de LaMovie. El sitio NO tiene una URL por capítulo: usa una API interna
 * (/wp-api/v1) que entrega la lista de capítulos y los reproductores (embeds) de cada uno.
 * La app trae una copia incluida (assets/simpsons.json) y la actualiza desde la API.
 */
object Catalog {
    const val BASE = "https://lamovie.org"
    const val SCHEME = "lamovie://ep/"
    private const val UA =
        "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
    private val PRIORITY = listOf("vimeos.net", "goodstream", "voe")   // el mismo orden que usa el sitio

    @Volatile var slug = ""
    @Volatile var serieId = 0
    @Volatile var tmdbId = 0
    @Volatile var episodes: List<CatEp> = emptyList()
    @Volatile private var lastRefresh = 0L
    private val byId = ConcurrentHashMap<Int, CatEp>()

    fun urlOf(id: Int) = SCHEME + id
    fun idOf(url: String): Int? = if (url.startsWith(SCHEME)) url.removePrefix(SCHEME).toIntOrNull() else null

    /** Capítulos que el sitio no tiene con reproductor. */
    fun noPlayer(url: String): Boolean {
        val id = idOf(url) ?: return false
        return byId[id]?.embeds.isNullOrEmpty()
    }

    // ------------------------------------------------------------------ carga (caché o copia incluida)
    @Synchronized
    fun loadSeed(ctx: Context): Boolean {
        if (episodes.isNotEmpty()) return true
        val cache = File(ctx.filesDir, "catalog.json")
        val text = try {
            if (cache.exists()) cache.readText() else ctx.assets.open("simpsons.json").bufferedReader().use { it.readText() }
        } catch (_: Exception) {
            try { ctx.assets.open("simpsons.json").bufferedReader().use { it.readText() } } catch (_: Exception) { return false }
        }
        return try { parse(JSONObject(text)) } catch (_: Exception) { false }
    }

    private fun parse(o: JSONObject): Boolean {
        slug = o.optString("slug")
        serieId = o.optInt("id")
        tmdbId = o.optInt("tmdb")
        lastRefresh = o.optLong("t", 0L)
        val arr = o.optJSONArray("eps") ?: return false
        val list = ArrayList<CatEp>()
        for (i in 0 until arr.length()) {
            val a = arr.getJSONArray(i)
            val emb = ArrayList<Embed>()
            val ea = a.optJSONArray(3)
            if (ea != null) for (k in 0 until ea.length()) {
                val x = ea.getJSONArray(k)
                emb += Embed(x.optString(0), x.optString(1), x.optString(2), x.optString(3))
            }
            list += CatEp(a.getInt(0), a.getInt(1), a.getInt(2), emb)
        }
        list.sortWith(compareBy<CatEp>({ it.s }, { it.e }))
        byId.clear()
        list.forEach { byId[it.id] = it }
        episodes = list
        return list.isNotEmpty()
    }

    private fun save(ctx: Context) {
        try {
            val eps = JSONArray()
            episodes.forEach { c ->
                val ea = JSONArray()
                c.embeds.forEach { ea.put(JSONArray().put(it.url).put(it.server).put(it.language).put(it.quality)) }
                eps.put(JSONArray().put(c.id).put(c.s).put(c.e).put(ea))
            }
            val o = JSONObject().put("slug", slug).put("id", serieId).put("tmdb", tmdbId)
                .put("t", System.currentTimeMillis()).put("eps", eps)
            File(ctx.filesDir, "catalog.json").writeText(o.toString())
        } catch (_: Exception) {}
    }

    // ------------------------------------------------------------------ API
    private fun apiGet(path: String, params: Map<String, String>): JSONObject {
        val q = params.entries.joinToString("&") {
            URLEncoder.encode(it.key, "UTF-8") + "=" + URLEncoder.encode(it.value, "UTF-8")
        }
        val c = URL("$BASE/wp-api/v1$path?$q").openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 12000
            c.readTimeout = 15000
            c.setRequestProperty("Accept", "application/json")
            c.setRequestProperty("User-Agent", UA)
            if (c.responseCode !in 200..299) throw IOException("HTTP ${c.responseCode}")
            val j = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            if (j.optBoolean("error", false)) throw IOException(j.optString("message", "API error"))
            return j.optJSONObject("data") ?: j
        } finally {
            c.disconnect()
        }
    }

    private fun parseEmbeds(a: JSONArray?): List<Embed> {
        val out = ArrayList<Embed>()
        if (a == null) return out
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            val u = o.optString("url")
            if (u.startsWith("http")) out += Embed(u, o.optString("server"), o.optString("language"), o.optString("quality"))
        }
        return out
    }

    private fun sortEmbeds(l: List<Embed>): List<Embed> {
        fun rank(e: Embed): Int {
            val i = PRIORITY.indexOfFirst { e.url.contains(it, ignoreCase = true) }
            return if (i >= 0) i else PRIORITY.size
        }
        return l.sortedBy { rank(it) }
    }

    /** Reproductores de un capítulo: primero la API (siempre al día), luego la copia incluida, luego el servidor alterno. */
    fun embedsFor(id: Int, s: Int, e: Int): List<Embed> {
        var list: List<Embed> = emptyList()
        try {
            list = parseEmbeds(apiGet("/player", mapOf("postId" to id.toString(), "demo" to "0")).optJSONArray("embeds"))
        } catch (_: Exception) {}
        if (list.isEmpty()) list = byId[id]?.embeds ?: emptyList()
        val sorted = sortEmbeds(list).toMutableList()
        if (tmdbId > 0 && sorted.none { it.url.contains("videoapp.zip") }) {
            sorted += Embed("https://videoapp.zip/e/tv/$tmdbId/$s/$e", "alterno", "Latino", "")
        }
        return sorted
    }

    /** Actualiza la lista de capítulos desde la API (como máximo cada 12 h). true si cambió algo. */
    fun refresh(ctx: Context): Boolean {
        if (slug.isEmpty() || serieId == 0) return false
        if (System.currentTimeMillis() - lastRefresh < 12 * 3600_000L) return false
        try {
            val first = apiGet(
                "/single/episodes/list",
                mapOf("_id" to serieId.toString(), "season" to "1", "page" to "1", "postsPerPage" to "50")
            )
            val sa = first.optJSONArray("seasons") ?: return false
            val seasons = (0 until sa.length()).map { sa.optInt(it) }.filter { it > 0 }.sorted()
            val out = ArrayList<CatEp>()
            for (s in seasons) {
                var page = 1
                var last = 1
                while (page <= last) {
                    val d = apiGet(
                        "/single/episodes/list",
                        mapOf("_id" to serieId.toString(), "season" to s.toString(), "page" to page.toString(), "postsPerPage" to "50")
                    )
                    last = d.optJSONObject("pagination")?.optInt("last_page", 1) ?: 1
                    val posts = d.optJSONArray("posts")
                    if (posts != null) for (i in 0 until posts.length()) {
                        val p = posts.getJSONObject(i)
                        val id = p.optInt("_id")
                        val sn = p.optInt("season_number", s)
                        val en = p.optInt("episode_number")
                        if (id > 0 && en > 0) out += CatEp(id, sn, en, byId[id]?.embeds ?: emptyList())
                    }
                    page++
                }
            }
            if (out.isNotEmpty() && out.size >= episodes.size * 0.9) {
                val changed = out.size != episodes.size
                out.sortWith(compareBy<CatEp>({ it.s }, { it.e }))
                byId.clear()
                out.forEach { byId[it.id] = it }
                episodes = out
                lastRefresh = System.currentTimeMillis()
                save(ctx)
                return changed
            }
        } catch (_: Exception) {}
        return false
    }

    /** Página mínima con el reproductor en un iframe, con la misma configuración y origen (Referer) que usa LaMovie. */
    fun playerHtml(embedUrl: String): String {
        val safe = embedUrl.replace("&", "&amp;").replace("\"", "&quot;")
        return "<!doctype html><html><head><meta charset=\"utf-8\">" +
            "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">" +
            "<style>html,body{margin:0;height:100%;background:#000;overflow:hidden}" +
            "iframe{position:fixed;top:0;left:0;width:100%;height:100%;border:0}</style></head><body>" +
            "<iframe src=\"$safe\" allowfullscreen " +
            "allow=\"accelerometer; autoplay; clipboard-write; encrypted-media; gyroscope; picture-in-picture; fullscreen\">" +
            "</iframe></body></html>"
    }
}
