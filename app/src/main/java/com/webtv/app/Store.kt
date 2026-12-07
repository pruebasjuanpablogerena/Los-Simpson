package com.webtv.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class Entry(val url: String, val fav: Boolean)

/** Guarda favoritos, recientes y ajustes. */
class Store(ctx: Context) {
    private val p = ctx.getSharedPreferences("webtv", Context.MODE_PRIVATE)

    fun entries(): MutableList<Entry> {
        val out = mutableListOf<Entry>()
        try {
            val arr = JSONArray(p.getString("entries", "[]"))
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out += Entry(o.getString("u"), o.optBoolean("f"))
            }
        } catch (_: Exception) {
        }
        return out
    }

    private fun save(l: List<Entry>) {
        val arr = JSONArray()
        l.forEach { arr.put(JSONObject().put("u", it.url).put("f", it.fav)) }
        p.edit().putString("entries", arr.toString()).apply()
    }

    fun addRecent(url: String) {
        val l = entries()
        val fav = l.firstOrNull { it.url == url }?.fav == true
        l.removeAll { it.url == url }
        l.add(0, Entry(url, fav))
        var recents = 0
        save(l.filter { if (it.fav) true else { recents++; recents <= 15 } })
    }

    fun isFav(url: String) = entries().any { it.url == url && it.fav }

    fun toggleFav(url: String): Boolean {
        val l = entries()
        val i = l.indexOfFirst { it.url == url }
        if (i < 0) { l.add(0, Entry(url, true)); save(l); return true }
        val nf = !l[i].fav
        l[i] = l[i].copy(fav = nf)
        save(l)
        return nf
    }

    fun remove(url: String) = save(entries().filter { it.url != url })

    var lastUrl: String?
        get() = p.getString("last", null)
        set(v) { p.edit().putString("last", v).apply() }

    var startUrl: String
        get() = p.getString("start", null) ?: DEFAULT_URL
        set(v) { p.edit().putString("start", v).apply() }

    var autoOpen: Boolean
        get() = p.getBoolean("auto", false)
        set(v) { p.edit().putBoolean("auto", v).apply() }

    var lastEpisodeUrl: String?
        get() = p.getString("lastEpUrl", null)
        set(v) { p.edit().putString("lastEpUrl", v).apply() }

    var lastEpisodeLabel: String?
        get() = p.getString("lastEpLabel", null)
        set(v) { p.edit().putString("lastEpLabel", v).apply() }

    var episodesJson: String?
        get() = p.getString("eps", null)
        set(v) { p.edit().putString("eps", v).apply() }

    var tipShown: Boolean
        get() = p.getBoolean("tip", false)
        set(v) { p.edit().putBoolean("tip", v).apply() }

    var adblock: Boolean
        get() = p.getBoolean("adblock", true)
        set(v) { p.edit().putBoolean("adblock", v).apply() }

    var customBlock: Set<String>
        get() = HashSet(p.getStringSet("customBlock", emptySet()) ?: emptySet())
        set(v) { p.edit().putStringSet("customBlock", HashSet(v)).apply() }

    var adAllow: Set<String>
        get() = HashSet(p.getStringSet("adAllow", emptySet()) ?: emptySet())
        set(v) { p.edit().putStringSet("adAllow", HashSet(v)).apply() }

    var allowedSites: Set<String>
        get() = HashSet(p.getStringSet("allowedSites", emptySet()) ?: emptySet())
        set(v) { p.edit().putStringSet("allowedSites", HashSet(v)).apply() }

    // ---- ajustes inteligentes
    var autoplay: Boolean
        get() = p.getBoolean("autoplay", true)
        set(v) { p.edit().putBoolean("autoplay", v).apply() }

    var autoNext: Boolean
        get() = p.getBoolean("autoNext", true)
        set(v) { p.edit().putBoolean("autoNext", v).apply() }

    var resume: Boolean
        get() = p.getBoolean("resume", true)
        set(v) { p.edit().putBoolean("resume", v).apply() }

    var autoResume: Boolean
        get() = p.getBoolean("autoResume", false)
        set(v) { p.edit().putBoolean("autoResume", v).apply() }

    // ---- memoria de servidores: dominio -> [veces que funcionó, veces que falló]
    @Synchronized
    private fun srvMap(): JSONObject =
        try { JSONObject(p.getString("srv", "{}") ?: "{}") } catch (_: Exception) { JSONObject() }

    @Synchronized
    fun serverScore(host: String): Int {
        val a = srvMap().optJSONArray(host) ?: return 0
        return a.optInt(0) - a.optInt(1)
    }

    @Synchronized
    fun noteServer(host: String, ok: Boolean) {
        val o = srvMap()
        val a = o.optJSONArray(host)
        var good = a?.optInt(0) ?: 0
        var bad = a?.optInt(1) ?: 0
        if (ok) { good++; bad /= 2 } else { bad++; good /= 2 }      // lo reciente pesa más
        o.put(host, JSONArray().put(good).put(bad))
        p.edit().putString("srv", o.toString()).apply()
    }

    // ---- estructura de capítulos aprendida
    var epTemplate: String?
        get() = p.getString("epTpl", null)
        set(v) { p.edit().putString("epTpl", v).apply() }

    var autoPicker: Boolean
        get() = p.getBoolean("autoPicker", true)
        set(v) { p.edit().putBoolean("autoPicker", v).apply() }

    var extraSeasons: Int
        get() = p.getInt("extraSeasons", 0)
        set(v) { p.edit().putInt("extraSeasons", v).apply() }

    fun extraFor(season: Int): Int =
        try { JSONObject(p.getString("extra", "{}") ?: "{}").optInt(season.toString(), 0) } catch (_: Exception) { 0 }

    fun addExtra(season: Int, n: Int) {
        val o = try { JSONObject(p.getString("extra", "{}") ?: "{}") } catch (_: Exception) { JSONObject() }
        o.put(season.toString(), o.optInt(season.toString(), 0) + n)
        p.edit().putString("extra", o.toString()).apply()
    }

    // ---- progreso de reproducción: clave -> [segundos, duración, fecha]
    private var progCache: JSONObject? = null
    private var lastProgSave = 0L

    @Synchronized
    private fun prog(): JSONObject {
        progCache?.let { return it }
        val o = try { JSONObject(p.getString("prog", "{}") ?: "{}") } catch (_: Exception) { JSONObject() }
        progCache = o
        return o
    }

    @Synchronized
    fun saveProgress(key: String, t: Double, d: Double, force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastProgSave < 5000) return
        lastProgSave = now
        val o = prog()
        o.put(key, JSONArray().put(t).put(d).put(now))
        while (o.length() > 150) {                       // conserva solo los 150 más recientes
            var oldest: String? = null
            var oldTs = Long.MAX_VALUE
            val it = o.keys()
            while (it.hasNext()) {
                val k = it.next()
                val ts = o.optJSONArray(k)?.optLong(2) ?: 0L
                if (ts < oldTs) { oldTs = ts; oldest = k }
            }
            if (oldest == null) break
            o.remove(oldest)
        }
        p.edit().putString("prog", o.toString()).apply()
    }

    @Synchronized
    fun pctOf(key: String): Int {
        val a = prog().optJSONArray(key) ?: return 0
        val d = a.optDouble(1, 0.0)
        return if (d > 0) ((a.optDouble(0, 0.0) / d) * 100).toInt().coerceIn(0, 100) else 0
    }

    /** Segundos desde donde retomar (0 si ya lo terminaste). */
    @Synchronized
    fun savedPosition(key: String): Double {
        val a = prog().optJSONArray(key) ?: return 0.0
        val t = a.optDouble(0, 0.0)
        val d = a.optDouble(1, 0.0)
        return if (d > 0 && t / d <= 0.95) t else 0.0
    }

    fun textZoom(default: Int) = p.getInt("tz", default)
    fun setTextZoom(v: Int) = p.edit().putInt("tz", v).apply()

    fun desktop(default: Boolean) = p.getBoolean("desktop", default)
    fun setDesktop(v: Boolean) = p.edit().putBoolean("desktop", v).apply()
}
