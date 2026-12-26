package com.esheeq

import java.net.URLDecoder

/**
 * Pure parsing helpers for u.3seq.cam (قصة عشق / 3isk).
 * No Android / CloudStream dependency so it can be tested on a plain JVM.
 */
object EsheeqParser {

    const val BASE = "https://u.3seq.cam"
    private val BASE_RE = Regex("""^https?://(?:www\.)?(?:u\.)?3seq\.cam/""", RegexOption.IGNORE_CASE)

    data class Card(
        val url: String,
        val title: String,
        val poster: String?,
        val episode: Int?,
        val isSeries: Boolean
    )

    data class Server(val name: String, val id: String, val video: String, val serverId: String)

    private val BLOCK_RE = Regex("""<div class="block-post">([\s\S]*?)<div class="title">([\s\S]*?)</div>\s*</a>\s*</div>""")
    private val HREF_RE = Regex("""href=["'](https?://[^"']*/video/[^"']+)["']""")
    private val TITLE_ATTR_RE = Regex("""title=["']([^"']+)["']""")
    private val DATA_IMG_RE = Regex("""data-img=["']([^"']+)["']""")
    private val IMG_SRC_RE = Regex("""<img[^>]+src=["']([^"']+)["']""")
    private val EPISODE_NUM_RE = Regex("""class="episodeNum"[^>]*>[\s\S]*?<span>\s*(\d+)\s*</span>""")
    private val H1_RE = Regex("""<h1[^>]*>([\s\S]*?)</h1>""")
    private val POST_ID_RE = Regex("""vo_postID\s*=\s*["'](\d+)["']""")
    private val THEME_DIR_RE = Regex("""vo_theme_dir\s*=\s*["']([^"']+)["']""")
    private val SERVER_RE = Regex("""<li[^>]*onClick=["']getServer2\([^,]*,\s*(\d+)\s*,\s*(\d+)\s*\)\s*;?["'][^>]*id=["']([^"']+)["'][^>]*>([\s\S]*?)</li>""")
    private val SERVER_RE_ALT = Regex("""<li[^>]*id=["']([^"']+)["'][^>]*onClick=["']getServer2\([^,]*,\s*(\d+)\s*,\s*(\d+)\s*\)\s*;?["'][^>]*>([\s\S]*?)</li>""")
    private val IFRAME_RE = Regex("""<iframe[^>]*(?:data-src|src)=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val SEASON_RE = Regex("""<li[^>]*data-season=["'](\d+)["'][^>]*>([\s\S]*?)</li>""")
    private val EP_RE = Regex("""<a[^>]*class=["'][^"']*epNum[^"']*["'][^>]*href=["']([^"']+)["'][^>]*title=["']([^"']*)["'][^>]*>([\s\S]*?)</a>""")
    private val EP_NUM_RE = Regex("""<span>\s*(\d+)\s*</span>""")
    private val POSTER_RE = Regex("""class="poster"[\s\S]*?<img[^>]+src=["']([^"']+)["']""")
    private val OG_IMG_RE = Regex("""property=["']og:image["'][^>]+content=["']([^"']+)["']""")
    private val STORY_RE = Regex("""class="story"[^>]*>([\s\S]*?)</div>""")
    private val SERIES_TITLE_HINT_RE = Regex("""مسلسل\s+(.+?)(?:\s+الحلقة|\s+مترجم|\s+مدبلج|$)""")

    fun decodeEntities(input: String): String {
        var out = input
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#039;", "'")
            .replace("&apos;", "'")
            .replace("&nbsp;", " ")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
        out = Regex("&#(\\d+);").replace(out) { m ->
            runCatching { m.groupValues[1].toInt().toChar().toString() }.getOrDefault(m.value)
        }
        out = Regex("&#x([0-9a-fA-F]+);").replace(out) { m ->
            runCatching { m.groupValues[1].toInt(16).toChar().toString() }.getOrDefault(m.value)
        }
        return out
    }

    fun clean(input: String): String =
        decodeEntities(input.replace(Regex("<[^>]*>"), " ")).replace(Regex("\\s+"), " ").trim()

    fun normalizeUrl(input: String): String {
        val cleaned = decodeEntities(input).replace("\\/", "/").filterNot { it.isWhitespace() }
        return when {
            cleaned.startsWith("//") -> "https:$cleaned"
            cleaned.startsWith("http") -> cleaned
            cleaned.startsWith("/") -> BASE + cleaned
            cleaned.isBlank() -> cleaned
            else -> "$BASE/$cleaned"
        }
    }

    fun canonicalUrl(input: String): String {
        val n = normalizeUrl(input)
        return BASE_RE.replace(n) { "$BASE/" }
    }

    fun slugToTitle(url: String): String {
        val slug = url.trimEnd('/').substringAfterLast('/')
        return runCatching { URLDecoder.decode(slug, "UTF-8") }
            .getOrDefault(slug)
            .replace("-", " ")
            .replace("_", " ")
            .trim()
    }

    fun isSeriesUrl(url: String): Boolean {
        val u = canonicalUrl(url).trimEnd('/') + "/"
        return u.contains("/video/series/") && u != "$BASE/video/series/"
    }

    fun isSeriesListing(url: String): Boolean {
        val u = canonicalUrl(url).trimEnd('/') + "/"
        return u == "$BASE/video/series/"
    }

    fun parseCards(html: String): List<Card> {
        val out = mutableListOf<Card>()
        for (m in BLOCK_RE.findAll(html)) {
            val block = m.groupValues[1]
            val titleDiv = clean(m.groupValues[2])
            val href = HREF_RE.find(block)?.groupValues?.get(1) ?: continue
            val url = canonicalUrl(href)
            val titleAttr = TITLE_ATTR_RE.find(block)?.groupValues?.get(1)?.let { clean(it) }.orEmpty()
            val title = titleDiv.ifBlank { titleAttr }.ifBlank { slugToTitle(url) }
            val poster = DATA_IMG_RE.find(block)?.groupValues?.get(1)?.let { canonicalUrl(it) }
                ?: IMG_SRC_RE.find(block)?.groupValues?.get(1)?.let { canonicalUrl(it) }
                    ?.takeIf { it.startsWith("http") && !it.contains("grey.gif") }
            val episode = EPISODE_NUM_RE.find(block)?.groupValues?.get(1)?.toIntOrNull()
            val isSeries = isSeriesUrl(url) || (episode == null && !title.contains("حلقة"))
            out += Card(url = url, title = title, poster = poster, episode = episode, isSeries = isSeries)
        }
        return out
    }

    fun firstH1(html: String): String = H1_RE.find(html)?.let { clean(it.groupValues[1]) }.orEmpty()

    fun extractPostId(html: String): String? = POST_ID_RE.find(html)?.groupValues?.get(1)

    fun extractThemeDir(html: String): String? = THEME_DIR_RE.find(html)?.groupValues?.get(1)?.let { canonicalUrl(it) }

    fun parseServers(html: String): List<Server> {
        val out = mutableListOf<Server>()
        val seen = mutableSetOf<String>()
        // Try pattern where onClick comes before id
        for (m in SERVER_RE.findAll(html)) {
            val video = m.groupValues[1]
            val serverId = m.groupValues[2]
            val id = m.groupValues[3]
            val name = clean(m.groupValues[4]).ifBlank { "سيرفر" }
            val key = "$video|$serverId"
            if (seen.add(key)) out += Server(name, id, video, serverId)
        }
        if (out.isEmpty()) {
            for (m in SERVER_RE_ALT.findAll(html)) {
                val id = m.groupValues[1]
                val video = m.groupValues[2]
                val serverId = m.groupValues[3]
                val name = clean(m.groupValues[4]).ifBlank { "سيرفر" }
                val key = "$video|$serverId"
                if (seen.add(key)) out += Server(name, id, video, serverId)
            }
        }
        return out
    }

    fun parseIframeSrc(html: String): String? {
        for (m in IFRAME_RE.findAll(html)) {
            val src = normalizeUrl(m.groupValues[1])
            if (src.startsWith("http") && !src.contains("facebook.com") && !src.contains("google.com/recaptcha")) return src
        }
        return null
    }

    fun parseSeasons(html: String): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        for (m in SEASON_RE.findAll(html)) {
            val id = m.groupValues[1]
            val name = clean(m.groupValues[2]).ifBlank { "موسم" }
            out += id to name
        }
        return out
    }

    data class EpisodeLink(val url: String, val title: String, val number: Int?)

    fun parseEpisodes(html: String): List<EpisodeLink> {
        val out = mutableListOf<EpisodeLink>()
        val seen = mutableSetOf<String>()
        for (m in EP_RE.findAll(html)) {
            val url = canonicalUrl(m.groupValues[1])
            if (!seen.add(url)) continue
            val titleAttr = clean(m.groupValues[2])
            val body = m.groupValues[3]
            val num = EP_NUM_RE.find(body)?.groupValues?.get(1)?.toIntOrNull()
            val title = titleAttr.ifBlank { if (num != null) "الحلقة $num" else slugToTitle(url) }
            out += EpisodeLink(url, title, num)
        }
        return out
    }

    fun posterFromPage(html: String): String? {
        val p = POSTER_RE.find(html)?.groupValues?.get(1)?.let { canonicalUrl(it) }
        if (!p.isNullOrBlank() && p.startsWith("http")) return p
        val og = OG_IMG_RE.find(html)?.groupValues?.get(1)?.let { canonicalUrl(it) }
        if (!og.isNullOrBlank() && og.startsWith("http")) return og
        return null
    }

    fun storyFromPage(html: String): String? =
        STORY_RE.find(html)?.let { clean(it.groupValues[1]) }?.takeIf { it.isNotBlank() }

    fun seasonNumberFromName(name: String): Int? {
        val m = Regex("""(\d+)""").find(name) ?: return null
        return m.groupValues[1].toIntOrNull()
    }

    fun seriesTitleFromEpisode(title: String): String {
        val m = SERIES_TITLE_HINT_RE.find(title)
        return m?.groupValues?.get(1)?.trim()?.ifBlank { null } ?: title
    }

    // ---------------------------- extractor helpers (pure) ----------------------------

    private val PACKER_EVAL_RE = Regex(
        """(?s)\}\s*\('(.*)',\s*(.*?),\s*(\d+),\s*'(.*?)'\.split\('\|'\)"""
    )
    private val PACKER_WORD_RE = Regex("\\b[a-zA-Z0-9_]+\\b")
    private val VOE_PAYLOAD_RE = Regex("\\[\\s*\"([^\"]{40,})\"\\s*]")
    private val VOE_REDIRECT_RE = Regex("window\\.location\\.href\\s*=\\s*'([^']+)';")

    fun unPacker(html: String?): String? {
        if (html.isNullOrBlank()) return null
        val match = PACKER_EVAL_RE.find(html) ?: return null
        val payload = match.groupValues[1].replace("\\'", "'")
        val radix = match.groupValues[2].toIntOrNull() ?: return null
        val count = match.groupValues[3].toIntOrNull() ?: return null
        val symtab = match.groupValues[4].split("|")
        if (symtab.size != count) return null
        val out = StringBuilder(payload)
        var offset = 0
        for (word in PACKER_WORD_RE.findAll(payload)) {
            val x = runCatching { word.value.toInt(radix) }.getOrNull() ?: continue
            val value = symtab.getOrNull(x)?.takeIf { it.isNotEmpty() } ?: continue
            val start = word.range.first + offset
            val end = word.range.last + 1 + offset
            if (start < 0 || end > out.length) continue
            out.replace(start, end, value)
            offset += value.length - word.value.length
        }
        return out.toString()
    }

    fun sourcePairs(script: String): List<Pair<String, String?>> {
        val regex = Regex(
            """file\s*:\s*["'](https?://[^"']+)["'](?:\s*,\s*label\s*:\s*["']([^"']*)["'])?"""
        )
        return regex.findAll(script).map { it.groupValues[1] to it.groupValues.getOrNull(2) }
            .filter { it.first.isNotBlank() }
            .toList()
    }

    fun rot13(input: String): String {
        val sb = StringBuilder(input.length)
        for (c in input) {
            sb.append(
                when (c) {
                    in 'a'..'z' -> ('a' + ((c - 'a' + 13) % 26))
                    in 'A'..'Z' -> ('A' + ((c - 'A' + 13) % 26))
                    else -> c
                }
            )
        }
        return sb.toString()
    }

    private fun base64DecodeBytes(input: String): ByteArray? {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        val clean = input.trim().filter { it != '=' && it != '\n' && it != '\r' && it != ' ' }
        if (clean.isEmpty()) return null
        val out = java.io.ByteArrayOutputStream()
        var buffer = 0
        var bits = 0
        for (c in clean) {
            val v = alphabet.indexOf(c)
            if (v < 0) continue
            buffer = (buffer shl 6) or v
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out.write((buffer shr bits) and 0xFF)
            }
        }
        return out.toByteArray()
    }

    fun base64Decode(input: String): String? =
        base64DecodeBytes(input)?.let { String(it, Charsets.ISO_8859_1) }

    fun voePayload(html: String): String? = VOE_PAYLOAD_RE.find(html)?.groupValues?.get(1)
    fun voeRedirect(html: String): String? = VOE_REDIRECT_RE.find(html)?.groupValues?.get(1)

    fun decryptVoe(encoded: String): String? {
        return try {
            var s = rot13(encoded)
            for (p in listOf("@$", "^^", "~@", "%?", "*~", "!!", "#&")) s = s.replace(p, "_")
            s = s.replace("_", "")
            val stage1 = base64DecodeBytes(s) ?: return null
            val shifted = String(stage1, Charsets.ISO_8859_1)
                .map { c -> (c.code - 3).toChar() }
                .joinToString("")
                .reversed()
            val stage2 = base64DecodeBytes(shifted) ?: return null
            String(stage2, Charsets.UTF_8)
        } catch (_: Throwable) {
            null
        }
    }
}
