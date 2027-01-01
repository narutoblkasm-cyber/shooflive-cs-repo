package com.shooflive

import java.io.ByteArrayOutputStream
import java.net.URLDecoder

/**
 * Pure parsing/decoding helpers for شوف لايف (v4 = shoooflive.vip, plus legacy formats).
 *
 * This object has **no Android and no CloudStream dependency** on purpose: the
 * exact same code that ships inside the plugin can be compiled and executed on
 * a plain JVM, which allows the site parsing to be regression tested against
 * the live website without an emulator.
 */
object ShoofLiveParser {

    const val BASE = "https://shooflive.cloud"
    const val PLAY_HOST = "shooof.online"
    const val ALBA_HOST = "shooof.online"

    data class Card(
        val type: String,
        val url: String,
        val title: String,
        val poster: String?,
        val episode: Int?,
        val isSlide: Boolean = false,
        val season: Int? = null
    )

    data class Server(val name: String, val href: String)

    data class PageMeta(
        val title: String? = null,
        val poster: String? = null,
        val plot: String? = null,
        val embedUrl: String? = null,
        val sources: List<String> = emptyList()
    )

    private val ARTICLE_RE = Regex("<article([^>]*)>(.*?)</article>", RegexOption.DOT_MATCHES_ALL)
    private val ARTICLE_CLASS_RE = Regex("class=\"([^\"]*)\"")
    private val CARD_LINK_RE = Regex(
        """href=["']((?:https?://(?:www\.)?shooflive\.[a-z]+|)/(series|episode|episodes|movies|films|tvshows)/[^"'#?]*)["']""",
        RegexOption.IGNORE_CASE
    )
    private val OLD_BASE_RE = Regex(
        """^https?://(?:www\.)?shooflive\.[a-z]+/""",
        RegexOption.IGNORE_CASE
    )
    private val TITLE_ATTR_RE = Regex("title=[\"']([^\"']+)[\"']")
    private val TITLE_DIV_RE = Regex("<div class=\"title\">(.*?)</div>", RegexOption.DOT_MATCHES_ALL)
    private val H2_IMG_ALT_RE = Regex("<h2[^>]*>\\s*<img[^>]*alt=[\"']([^\"']*)[\"']")
    private val DATA_SRC_RE = Regex("data-(?:img|src|srcset)=[\"']([^\"']+)[\"']")
    private val DATA_SRC_UNQUOTED_RE = Regex("data-src=([^\\s>]+)")
    private val SRCSET_RE = Regex("srcset=[\"']([^\"']+)[\"']")
    private val IMG_SRC_RE = Regex("<img[^>]+src=[\"']([^\"']+)[\"']")
    private val EPISODE_BOX_RE = Regex("episodeNum[^>]*>(.*?)</div>", RegexOption.DOT_MATCHES_ALL)
    private val HC_EP_RE = Regex("class=\"hc-n\"[^>]*>[\\s\\S]*?<b>\\s*(\\d+)\\s*</b>")
    private val SV_EP_RE = Regex(
        """<a[^>]*href=["']([^"']*/(?:episode|episodes)/[^"']+)["'][^>]*data-ep=["'](\d+)["'][^>]*>([\s\S]*?)</a>"""
    )
    private val SV_EPOS_RE = Regex(
        """<a[^>]*href=["']([^"']*/(?:episode|episodes)/[^"']+)["'][^>]*>([\s\S]*?)</a>"""
    )
    private val SPAN_NUMBER_RE = Regex("<span[^>]*>(\\d+)</span>")
    private val H1_RE = Regex("<h1[^>]*>(.*?)</h1>", RegexOption.DOT_MATCHES_ALL)
    private val OG_TITLE_RE = Regex("property=[\"']og:title[\"'][^>]+content=[\"']([^\"']+)[\"']")
    private val OG_IMAGE_RE = Regex("property=[\"']og:image[\"'][^>]+content=[\"']([^\"']+)[\"']")
    private val META_DESC_RE = Regex("<meta[^>]+name=[\"']description[\"'][^>]+content=[\"']([^\"']*)[\"']")
    private val SINGLE_SERIES_RE =
        Regex("<div class=\"singleSeries\"[^>]*>(.*?)</div>\\s*</div>", RegexOption.DOT_MATCHES_ALL)
    private val LD_JSON_RE = Regex(
        "<script[^>]*type=\"application/ld\\+json\"[^>]*>(.*?)</script>",
        RegexOption.DOT_MATCHES_ALL
    )
    private val THUMBNAIL_RE = Regex("\"thumbnailUrl\"\\s*:\\s*\\[?\\s*\"([^\"]+)\"")
    private val LD_IMAGE_RE = Regex("\"image\"\\s*:\\s*\\[?\\s*\"([^\"]+)\"")
    private val LD_DESCRIPTION_RE = Regex("\"description\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
    private val LD_EMBED_RE = Regex("\"embedUrl\"\\s*:\\s*\"?([^\",]+)\"?")
    private val IFRAME_RE = Regex("<iframe[^>]*src=[\"']([^\"']+)[\"']", RegexOption.DOT_MATCHES_ALL)
    private val ALBA_MENU_RE = Regex(
        "<a[^>]*class=\"[^\"]*aplr-link[^\"]*\"[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>",
        RegexOption.DOT_MATCHES_ALL
    )
    private val SP_DATA_RE = Regex(
        """<script[^>]*id=["']sp-data["'][^>]*>([\s\S]*?)</script>"""
    )
    private val SP_SERVER_OBJ_RE = Regex("""\{[^{}]*"src"\s*:\s*"[^"]+"[^{}]*\}""")
    private val SP_NAME_RE = Regex("""["']name["']\s*:\s*"([^"]*)"""")
    private val SP_SRC_RE = Regex("""["']src["']\s*:\s*"([^"]*)"""")
    private val NOSCRIPT_IFRAME_RE = Regex(
        """<noscript>\s*<iframe[^>]*src=["']([^"']+)["']""",
        RegexOption.IGNORE_CASE
    )
    private val SEARCH_CARD_RE = Regex(
        "<a([^>]*class=\"[^\"]*slv2-card[^\"]*\"[^>]*)>(.*?)</a>",
        RegexOption.DOT_MATCHES_ALL
    )
    private val SEARCH_NAME_RE = Regex("<div class=\"slv2-name\">(.*?)</div>", RegexOption.DOT_MATCHES_ALL)
    private val SEASON_RE = Regex("الموسم\\s*(\\d+)")
    private val EPISODE_TITLE_RE = Regex("الحلقة\\s*(\\d+)")
    private val LEGACY_ITEM_RE =
        Regex("<li[^>]*data-server=\"([^\"]*)\"[^>]*>(.*?)</li>", RegexOption.DOT_MATCHES_ALL)
    private val PACKER_EVAL_RE = Regex(
        """(?s)\}\s*\('(.*)',\s*(.*?),\s*(\d+),\s*'(.*?)'\.split\('\|'\)"""
    )
    private val PACKER_WORD_RE = Regex("\\b[a-zA-Z0-9_]+\\b")
    private val VOE_PAYLOAD_RE = Regex("\\[\\s*\"([^\"]{40,})\"\\s*]")
    private val VOE_REDIRECT_RE = Regex("window\\.location\\.href\\s*=\\s*'([^']+)';")
    private val JS_UNICODE_RE = Regex("\\\\u([0-9a-fA-F]{4})")
    private val PM_VIDEO_DATA_RE = Regex("var pm_video_data\\s*=\\s*\\{([\\s\\S]*?)\\}\\s*;")
    private val PM_SOURCES_RE = Regex("window\\.pmEpisodeSources\\s*=\\s*(\\[[\\s\\S]*?\\])\\s*;")

    // ------------------------------------------------------------------ text helpers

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

    /** Unescapes JS `\u003Ciframe src=\u0022...\u0022` strings emitted by the site. */
    fun decodeJsEscapes(input: String): String {
        var out = JS_UNICODE_RE.replace(input) { m ->
            runCatching { m.groupValues[1].toInt(16).toChar().toString() }.getOrDefault(m.value)
        }
        out = out.replace("\\/", "/").replace("\\\"", "\"").replace("\\'", "'")
        return out
    }

    fun clean(input: String): String =
        decodeEntities(decodeJsEscapes(input.replace(Regex("<[^>]*>"), " ")))
            .replace(Regex("\\s+"), " ").trim()

    fun normalizeUrl(input: String): String {
        val cleaned = decodeJsEscapes(decodeEntities(input))
            .replace("\\/", "/")
            .filterNot { it.isWhitespace() }
        return if (cleaned.startsWith("//")) "https:$cleaned" else cleaned
    }

    /** Rewrites every historical site domain / www variant to the canonical URL. */
    fun canonicalUrl(input: String): String {
        val raw = normalizeUrl(input)
        val absolute = when {
            raw.startsWith("http://") || raw.startsWith("https://") -> raw
            raw.startsWith("//") -> "https:$raw"
            raw.startsWith("/") -> "$BASE$raw"
            raw.isNotBlank() -> "$BASE/$raw"
            else -> raw
        }
        return OLD_BASE_RE.replace(absolute) { "$BASE/" }
    }

    fun slugToTitle(url: String): String {
        val slug = url.trimEnd('/').substringAfterLast('/')
        return runCatching { URLDecoder.decode(slug, "UTF-8") }
            .getOrDefault(slug)
            .replace("-", " ")
            .replace("_", " ")
            .trim()
    }

    // ------------------------------------------------------------------ cards

    /** Cards of the home page (including hero slides), archives, search and series pages. */
    fun parseCards(html: String): List<Card> {
        val out = mutableListOf<Card>()
        for (m in ARTICLE_RE.findAll(html)) {
            val attrs = m.groupValues[1]
            val block = m.groupValues[2]
            val cls = ARTICLE_CLASS_RE.find(attrs)?.groupValues?.get(1).orEmpty()
            val isSlide = cls.contains("sl-txt") || cls.contains("slx-")

            val link = CARD_LINK_RE.find(block) ?: continue
            val url = canonicalUrl(link.groupValues[1])
            val type = normalizeType(link.groupValues[2])

            var title = (if (isSlide) H2_IMG_ALT_RE.find(block)?.groupValues?.get(1) else null)
                ?.let { clean(it) }.orEmpty()
            if (title.isBlank()) {
                title = TITLE_ATTR_RE.find(block)?.groupValues?.get(1)?.let { clean(it) }.orEmpty()
            }
            if (title.isBlank()) {
                title = TITLE_DIV_RE.find(block)?.let { clean(it.groupValues[1]) }.orEmpty()
            }
            if (title.isBlank() && cls.contains("sl-sc")) {
                // `<article class="sl-sc">` has `<span class="sl-tx"><b>...</b></span>`
                val tx = Regex("<span class=\"sl-tx\">(.*?)</span>", RegexOption.DOT_MATCHES_ALL)
                    .find(block)?.groupValues?.get(1)
                title = tx?.let { clean(it) }.orEmpty()
            }
            if (title.isBlank()) title = slugToTitle(url)

            out += Card(
                type = type,
                url = url,
                title = title,
                poster = extractPoster(block),
                episode = extractEpisodeNumber(block) ?: episodeOf(title),
                isSlide = isSlide,
                season = seasonOf(title)
            )
        }
        return out
    }

    /** Episode tiles of a `/series/<slug>/` page (`.sv-eg a[data-ep]`). */
    fun parseSeriesEpisodes(html: String, poster: String? = null): List<Card> {
        val out = mutableListOf<Card>()
        val seen = mutableSetOf<String>()
        for (m in SV_EP_RE.findAll(html)) {
            val url = canonicalUrl(m.groupValues[1])
            if (!seen.add(url)) continue
            val num = m.groupValues[2].toIntOrNull()
            val body = m.groupValues[3]
            val title = TITLE_ATTR_RE.find(m.value)?.groupValues?.get(1)?.let { clean(it) }
                ?.takeIf { it.isNotBlank() }
                ?: Regex("<span class=\"sv-t\">(.*?)</span>", RegexOption.DOT_MATCHES_ALL)
                    .find(body)?.let { clean(it.groupValues[1]) }
                ?: (if (num != null) "الحلقة $num" else slugToTitle(url))
            out += Card("episode", url, title, extractPoster(body) ?: poster, num ?: episodeOf(title), false, seasonOf(title))
        }
        // Fallback for series pages whose tiles do not carry data-ep
        if (out.isEmpty()) {
            for (m in SV_EPOS_RE.findAll(html)) {
                val url = canonicalUrl(m.groupValues[1])
                if (!seen.add(url) || !url.contains("/episode/")) continue
                val title = TITLE_ATTR_RE.find(m.value)?.groupValues?.get(1)?.let { clean(it) }
                    ?.takeIf { it.isNotBlank() } ?: slugToTitle(url)
                out += Card("episode", url, title, extractPoster(m.groupValues[2]) ?: poster, episodeOf(title), false, seasonOf(title))
            }
        }
        return out
    }

    /** Cards of the old "smart search" result page (`a.slv2-card`). */
    fun parseSearchCards(html: String): List<Card> {
        val out = mutableListOf<Card>()
        for (m in SEARCH_CARD_RE.findAll(html)) {
            val attrs = m.groupValues[1]
            val body = m.groupValues[2]
            val link = CARD_LINK_RE.find(attrs) ?: continue
            val url = canonicalUrl(link.groupValues[1])
            val type = normalizeType(link.groupValues[2])
            val name = SEARCH_NAME_RE.find(body)?.let { clean(it.groupValues[1]) }
                ?: TITLE_ATTR_RE.find(attrs)?.groupValues?.get(1)?.let { clean(it) }
                ?: slugToTitle(url)
            out += Card(type, url, name, extractPoster(body), null)
        }
        return out
    }

    private fun normalizeType(raw: String): String = when (raw.lowercase()) {
        "episodes", "episode" -> "episode"
        "movies", "films" -> "movies"
        else -> "series"
    }

    fun extractPoster(block: String): String? {
        val candidates = mutableListOf<String>()
        DATA_SRC_RE.findAll(block).forEach { candidates += it.groupValues[1] }
        DATA_SRC_UNQUOTED_RE.findAll(block).forEach { candidates += it.groupValues[1].trim('"') }
        SRCSET_RE.findAll(block).forEach { raw ->
            raw.groupValues[1].split(",").forEach { part ->
                candidates += part.trim().substringBefore(" ")
            }
        }
        IMG_SRC_RE.findAll(block).forEach { candidates += it.groupValues[1] }
        return candidates
            .map { canonicalUrl(it) }
            .firstOrNull {
                it.startsWith("http") && !it.contains("data:") &&
                        !it.contains("placeholder") && !it.contains("grey.gif") &&
                        !it.contains("wp-content/themes")
            }
    }

    fun extractEpisodeNumber(block: String): Int? {
        HC_EP_RE.find(block)?.groupValues?.get(1)?.toIntOrNull()?.let { return it }
        val box = EPISODE_BOX_RE.find(block)?.groupValues?.get(1) ?: return null
        return SPAN_NUMBER_RE.findAll(box).lastOrNull()?.groupValues?.get(1)?.toIntOrNull()
    }

    fun seasonOf(text: String): Int? = SEASON_RE.find(text)?.groupValues?.get(1)?.toIntOrNull()

    fun episodeOf(text: String): Int? =
        EPISODE_TITLE_RE.find(text)?.groupValues?.get(1)?.toIntOrNull()

    // ------------------------------------------------------------------ page metadata

    /** Reads OpenGraph / JSON-LD / `pm_video_data` / `window.pmEpisodeSources`. */
    fun pageMeta(html: String): PageMeta {
        val videoData = PM_VIDEO_DATA_RE.find(html)?.groupValues?.get(1).orEmpty()
        val title = Regex("""title\s*:\s*['"]([^'"]+)['"]""").find(videoData)?.groupValues?.get(1)
            ?.let { clean(it) }
            ?: OG_TITLE_RE.find(html)?.groupValues?.get(1)?.let { clean(it) }
            ?: firstH1(html).takeIf { it.isNotBlank() }
            ?: Regex("<title[^>]*>(.*?)</title>", RegexOption.DOT_MATCHES_ALL)
                .find(html)?.groupValues?.get(1)?.let { clean(it)?.replace(Regex("\\s*-\\s*شوف لايف\\s*$"), "") }

        val poster = OG_IMAGE_RE.find(html)?.groupValues?.get(1)?.let { canonicalUrl(it) }
            ?: Regex("""thumb_url\s*:\s*["']([^"']+)["']""").find(videoData)?.groupValues?.get(1)
                ?.let { canonicalUrl(it) }
            ?: ldThumbnail(html)

        val plot = META_DESC_RE.find(html)?.groupValues?.get(1)?.let { clean(it) }
            ?.takeIf { it.isNotBlank() && !it.startsWith("شوف لايف –") }
            ?: ldDescription(html)

        val embed = Regex("""embed_url\s*:\s*["']([^"']+)["']""").find(videoData)?.groupValues?.get(1)
            ?.let { canonicalUrl(it) }
            ?: ldEmbedUrl(html)

        val sources = PM_SOURCES_RE.find(html)?.groupValues?.get(1)
            ?.let { runCatching { org.json.JSONArray(it) }.getOrNull() }
            ?.let { arr ->
                (0 until arr.length()).mapNotNull { i ->
                    decodeJsEscapes(arr.optString(i)).takeIf { s -> s.isNotBlank() }
                }
            }
            ?: emptyList()

        return PageMeta(title, poster, plot, embed, sources)
    }

    fun firstH1(html: String): String =
        H1_RE.find(html)?.let { clean(it.groupValues[1]) }.orEmpty()

    fun seriesHeader(html: String): String =
        SINGLE_SERIES_RE.find(html)?.groupValues?.get(1).orEmpty()

    /** Prefers the VideoObject block (the first block is usually Organization/WebSite). */
    fun ldJson(html: String): String? {
        val blocks = LD_JSON_RE.findAll(html).map { it.groupValues[1].trim() }.toList()
        return blocks.firstOrNull {
            it.contains("\"VideoObject\"") || it.contains("thumbnailUrl") || it.contains("embedUrl")
        } ?: blocks.firstOrNull()
    }

    fun ldThumbnail(html: String): String? {
        val raw = ldJson(html) ?: return null
        val thumb = THUMBNAIL_RE.find(raw)?.groupValues?.get(1)
            ?: LD_IMAGE_RE.find(raw)?.groupValues?.get(1)
        return thumb?.let { canonicalUrl(it) }?.takeIf { it.startsWith("http") }
    }

    fun ldDescription(html: String): String? {
        val raw = ldJson(html) ?: return null
        val match = LD_DESCRIPTION_RE.find(raw)?.groupValues?.get(1) ?: return null
        return clean("\"$match\"").replace(Regex("^\"|\"$"), "").trim().takeIf { it.isNotBlank() }
    }

    fun firstIframe(html: String): String? =
        IFRAME_RE.find(html)?.groupValues?.get(1)?.let { normalizeUrl(it) }
            ?.let { if (it.startsWith("//")) "https:$it" else it }
            ?.takeIf { it.startsWith("http") }

    /** Every iframe of the page (in document order). */
    fun allIframes(html: String): List<String> =
        IFRAME_RE.findAll(html)
            .map { normalizeUrl(it.groupValues[1]) }
            .map { if (it.startsWith("//")) "https:$it" else it }
            .filter { it.startsWith("http") }
            .toList()

    /** The `embedUrl` of the JSON-LD block (`/embed/<id>/` of the site). */
    fun ldEmbedUrl(html: String): String? =
        ldJson(html)?.let { LD_EMBED_RE.find(it)?.groupValues?.get(1) }
            ?.let { canonicalUrl(it) }
            ?.takeIf { it.startsWith("$BASE/") }

    /** The `shooof.online/play/<slug>` iframe of the current item page. */
    fun playerBase(html: String): String? {
        for (m in IFRAME_RE.findAll(html)) {
            val src = normalizeUrl(m.groupValues[1])
            if (src.contains(PLAY_HOST) && src.contains("/play/")) return src
        }
        return null
    }

    /** The AlbaPlayer iframe of an item page. */
    fun albaBase(html: String): String? {
        for (m in IFRAME_RE.findAll(html)) {
            val src = normalizeUrl(m.groupValues[1])
            if (src.contains(ALBA_HOST) && src.contains("/albaplayer/")) return src
        }
        return null
    }

    /**
     * Servers of the player, read from `<script type="application/json" id="sp-data">`
     * (`servers[].src`), e.g. cdnplus.sbs / voe.sx / anafast.cyou.
     */
    fun parsePlayerServers(html: String): List<Server> {
        val data = SP_DATA_RE.find(html)?.groupValues?.get(1) ?: return emptyList()
        val out = mutableListOf<Server>()
        val seen = mutableSetOf<String>()
        for (obj in SP_SERVER_OBJ_RE.findAll(data)) {
            val src = SP_SRC_RE.find(obj.value)?.groupValues?.get(1)?.let { normalizeUrl(it) }
                ?.takeIf { it.startsWith("http") && seen.add(it) }
                ?: continue
            val name = SP_NAME_RE.find(obj.value)?.groupValues?.get(1)?.let { clean(it) }
                ?.takeIf { it.isNotBlank() } ?: "سيرفر"
            out += Server(name, src)
        }
        return out
    }

    /** `<noscript><iframe src="...">` fallback of the player. */
    fun playerIframe(html: String): String? =
        NOSCRIPT_IFRAME_RE.find(html)?.groupValues?.get(1)?.let { normalizeUrl(it) }
            ?.takeIf { it.startsWith("http") }

    /** The server menu of a legacy AlbaPlayer page. */
    fun parseAlbaMenu(html: String): List<Server> =
        ALBA_MENU_RE.findAll(html)
            .map {
                Server(
                    clean(it.groupValues[2]).ifBlank { "سيرفر" },
                    normalizeUrl(it.groupValues[1])
                )
            }
            .toList()

    fun voeRedirect(html: String): String? = VOE_REDIRECT_RE.find(html)?.groupValues?.get(1)

    fun voePayload(html: String): String? = VOE_PAYLOAD_RE.find(html)?.groupValues?.get(1)

    /** Legacy server list of the old theme (`serversList li[data-server]`). */
    fun legacyServers(html: String): List<Server> {
        val out = mutableListOf<Server>()
        for (m in LEGACY_ITEM_RE.findAll(html)) {
            val serverId = m.groupValues[1]
            val block = m.groupValues[2]
            val serverName = Regex("data-name=\"([^\"]*)\"").find(block)?.groupValues?.get(1).orEmpty()
            val url = when (serverName) {
                "youtube" -> "https://www.youtube.com/watch?v=$serverId"
                "express" -> serverId
                "dailymotion" -> Regex("src=\"([^\"]+)\"").find(block)?.groupValues?.get(1).orEmpty()
                "Multi HD" -> "https://w.shadwo.pro/albaplayer/-$serverId/"
                "estream" -> "https://arabveturk.com/embed-$serverId.html"
                "box" -> "https://youdboox.com/embed-$serverId.html"
                "now" -> "https://extreamnow.org/embed-$serverId.html"
                "ok" -> "https://ok.ru/videoembed/$serverId"
                "Red HD" -> "https://redload.co/e/$serverId"
                "Pro HD" -> "https://embedo.co/e/$serverId"
                else -> "https://shooof.online/albaplayer/$serverId"
            }
            if (url.startsWith("http")) out += Server(serverName.ifBlank { "سيرفر" }, url)
        }
        return out
    }

    // ------------------------------------------------------------------ P.A.C.K.E.R.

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

    // ------------------------------------------------------------------ VOE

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

    fun base64DecodeBytes(input: String): ByteArray? {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        val clean = input.trim().filter { it != '=' && it != '\n' && it != '\r' && it != ' ' }
        if (clean.isEmpty()) return null
        val out = ByteArrayOutputStream()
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
        } catch (e: Throwable) {
            null
        }
    }
}
