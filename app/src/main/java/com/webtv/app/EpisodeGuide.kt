package com.webtv.app

/** Capítulos por temporada (para armar la lista aunque la página no la muestre completa). */
object EpisodeGuide {
    // Los Simpson, producción original (temporadas 1 a 37). Si el sitio tiene más o menos, el botón ＋ lo ajusta.
    private val simpsons = intArrayOf(
        13, 22, 24, 22, 22, 25, 25, 25, 25, 23, 22, 21, 22, 22, 22, 21, 22, 22, 20, 21,
        23, 22, 22, 22, 22, 22, 22, 22, 21, 23, 22, 22, 22, 22, 18, 22, 22
    )

    private fun isSimpsons(hint: String) = hint.contains("simpson", ignoreCase = true)

    fun seasonCount(hint: String) = if (isSimpsons(hint)) simpsons.size else 10

    fun episodeCount(hint: String, season: Int) =
        if (isSimpsons(hint)) simpsons.getOrElse(season - 1) { 22 } else 22
}

/** Aprende cómo se forman las URLs de los capítulos (…-26x16/) para poder abrir cualquiera. */
object EpisodeTemplate {
    private val patterns = listOf(
        Regex("(?<![0-9])(\\d{1,2})x(\\d{1,3})(?![0-9])", RegexOption.IGNORE_CASE),
        Regex("temporada[-_]?(\\d{1,2})[-_/]*(?:episodio|capitulo|cap|ep)[-_]?(\\d{1,3})", RegexOption.IGNORE_CASE),
        Regex("(?<![a-z0-9])s0?(\\d{1,2})e0?(\\d{1,3})(?![0-9])", RegexOption.IGNORE_CASE),
        Regex("season[-_]?(\\d{1,2})[-_/]*episode[-_]?(\\d{1,3})", RegexOption.IGNORE_CASE)
    )

    /** Temporada y capítulo que indica la URL, si los trae. */
    fun parseSE(url: String): Pair<Int, Int>? {
        val u = url.substringBefore('#').substringBefore('?')
        for (r in patterns) {
            val m = r.find(u) ?: continue
            return m.groupValues[1].toInt() to m.groupValues[2].toInt()
        }
        return null
    }

    /** …/los-simpson-26x16/  ->  …/los-simpson-{s}x{e}/ */
    fun derive(url: String, s: Int, e: Int): String? {
        val u = url.substringBefore('#').substringBefore('?')
        val re = Regex("(?<![0-9])(0*)" + s + "(\\D{1,14}?)(0*)" + e + "(?![0-9])")
        val m = re.find(u) ?: return null
        val sTok = if (m.groupValues[1].isNotEmpty()) "{s2}" else "{s}"
        val eTok = if (m.groupValues[3].isNotEmpty()) "{e2}" else "{e}"
        val tpl = u.substring(0, m.range.first) + sTok + m.groupValues[2] + eTok + u.substring(m.range.last + 1)
        return if (fill(tpl, s, e) == u) tpl else null      // comprobación: debe reconstruir la URL original
    }

    fun fill(tpl: String, s: Int, e: Int): String =
        tpl.replace("{s2}", "%02d".format(s)).replace("{e2}", "%02d".format(e))
            .replace("{s}", s.toString()).replace("{e}", e.toString())
}
