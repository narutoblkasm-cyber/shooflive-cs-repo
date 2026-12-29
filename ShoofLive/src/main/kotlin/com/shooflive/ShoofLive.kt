package com.shooflive

import android.util.Log
import com.lagradost.cloudstream3.HomePageList
import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.mainPageOf
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.newMovieLoadResponse
import com.lagradost.cloudstream3.newMovieSearchResponse
import com.lagradost.cloudstream3.newTvSeriesLoadResponse
import com.lagradost.cloudstream3.utils.ExtractorLink
import java.net.URLEncoder

/**
 * ============================================================================
 *  شوف لايف — ShoofLive (v4: shoooflive.vip)
 * ============================================================================
 *  Site: https://shooflive.vip (formerly www.shooflive.watch)
 *
 *  Data sources
 *  ------------
 *   * `/` + `/episodes/`, `/films/`, `/tvshows/`, `/turkish-series/`,
 *     `/arabic-series/`, `/foreign-series/` with `/page/N/` for pagination
 *   * `/search/?keywords=<query>` — full-text search of works
 *   * `/series/<slug>/` — series header + `.sv-eg a[data-ep]` episode grid
 *   * `/movies/<slug>/`, `/episode/<slug>/` — single item pages
 *
 *  Playback
 *  --------
 *  Item pages carry `window.pmEpisodeSources` with an
 *  `https://shooof.online/albaplayer/<slug>` iframe. That player page carries
 *  `<script type="application/json" id="sp-data">` with the whole server list
 *  (`servers[].src`, e.g. cdnplus.sbs / voe.sx / anafast.cyou / mp4plus.cyou /
 *  vidspeed.cyou / vk.com). Every embed is resolved by [ShoofLiveExtractors].
 *  Older `/play/<slug>` and `/albaplayer/` layouts remain supported as fallbacks.
 */
class ShoofLive : MainAPI() {

    companion object {
        private const val TAG = "ShoofLive"
        private const val BASE = ShoofLiveParser.BASE
        private const val PLAY_HOST = ShoofLiveParser.PLAY_HOST
        private const val ALBA_HOST = ShoofLiveParser.ALBA_HOST
    }

    override var lang = "ar"
    override var name = "شوف لايف (ShoofLive)"
    override val usesWebView = false
    override val hasMainPage = true
    override val hasQuickSearch = true
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(TvType.TvSeries, TvType.Movie)

    override val mainPage = mainPageOf(
        "" to "الرئيسية",
        "episodes" to "أحدث الحلقات",
        "films" to "الأفلام",
        "tvshows" to "المسلسلات",
        "turkish-series" to "المسلسلات التركية",
        "arabic-series" to "المسلسلات العربية",
        "foreign-series" to "المسلسلات الأجنبية"
    )

    // ------------------------------------------------------------------ http

    private suspend fun fetch(url: String, referer: String? = null): String? {
        return try {
            val res = app.get(url, headers = ShoofLiveExtractors.pageHeaders(referer), allowRedirects = true)
            if (res.code !in 200..299) {
                Log.i(TAG, "fetch $url -> HTTP ${res.code}")
                null
            } else res.text
        } catch (e: Throwable) {
            Log.i(TAG, "fetch $url failed: $e")
            null
        }
    }

    // ------------------------------------------------------------------ main page

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val path = request.data.trim('/')
        val url = when {
            path.isEmpty() && page <= 1 -> BASE
            path.isEmpty() -> "$BASE/episodes/page/$page/"
            page <= 1 -> "$BASE/$path/"
            else -> "$BASE/$path/page/$page/"
        }
        val html = fetch(url) ?: return newHomePageResponse(emptyList())
        val cards = ShoofLiveParser.parseCards(html)
        val seen = mutableSetOf<String>()

        fun unique(list: List<ShoofLiveParser.Card>) = list
            .filter { seen.add(it.url) }
            .map { it.toSearchItem() }

        val groups = listOf(
            "مميزات شوف لايف" to cards.filter { it.isSlide },
            "أحدث الحلقات" to cards.filter { !it.isSlide && it.type == "episode" },
            "المسلسلات" to cards.filter { !it.isSlide && it.type == "series" },
            "الأفلام" to cards.filter { !it.isSlide && it.type == "movies" }
        )
        return newHomePageResponse(
            groups.mapNotNull { (title, group) ->
                val items = unique(group)
                items.takeIf { it.isNotEmpty() }?.let { HomePageList(title, it) }
            },
            hasNext = cards.isNotEmpty()
        )
    }

    private fun ShoofLiveParser.Card.toSearchItem() = newMovieSearchResponse(
        title.ifBlank { ShoofLiveParser.slugToTitle(url) },
        url,
        if (type == "movies") TvType.Movie else TvType.TvSeries
    ) {
        this.posterUrl = poster
    }

    // ------------------------------------------------------------------ search

    override suspend fun search(query: String): List<SearchResponse> {
        val q = query.trim()
        if (q.isBlank()) return emptyList()

        val results = mutableListOf<SearchResponse>()
        val seen = mutableSetOf<String>()
        val url = "$BASE/search/?keywords=${URLEncoder.encode(q, "UTF-8")}"
        val html = fetch(url) ?: return emptyList()

        val cards = ShoofLiveParser.parseCards(html) + ShoofLiveParser.parseSearchCards(html)
        for (card in cards) {
            if (!seen.add(card.url)) continue
            results += newMovieSearchResponse(
                card.title.ifBlank { ShoofLiveParser.slugToTitle(card.url) },
                card.url,
                if (card.type == "movies") TvType.Movie else TvType.TvSeries
            ) {
                this.posterUrl = card.poster
            }
        }
        return results
    }

    // ------------------------------------------------------------------ details

    override suspend fun load(url: String): LoadResponse {
        val target = url.trim()
        return when {
            target.contains("/series/") -> loadSeries(target)
            target.contains("/episode/") -> loadEpisode(target)
            else -> loadMovie(target)
        }
    }

    private suspend fun loadSeries(url: String): LoadResponse {
        val html = fetch(url) ?: throw Exception("تعذّر تحميل صفحة المسلسل")
        val meta = ShoofLiveParser.pageMeta(html)
        val title = meta.title?.takeIf { it.isNotBlank() }
            ?: ShoofLiveParser.firstH1(html).ifBlank { ShoofLiveParser.slugToTitle(url) }
        val poster = meta.poster ?: ShoofLiveParser.ldThumbnail(html)

        // Current layout: `.sv-eg a[data-ep]`; legacy layout: episode cards.
        val rawEpisodes = ShoofLiveParser.parseSeriesEpisodes(html, poster).ifEmpty {
            ShoofLiveParser.parseCards(html).filter { it.type == "episode" }
        }
        val seen = mutableSetOf<String>()
        val episodes = rawEpisodes.filter { seen.add(it.url) }.map { card ->
            newEpisode(card.url) {
                this.name = card.title.ifBlank { "الحلقة ${card.episode ?: 1}" }
                this.posterUrl = card.poster
                this.season = card.season ?: 1
                this.episode = card.episode ?: ShoofLiveParser.episodeOf(card.title)
            }
        }

        return newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
            this.posterUrl = poster
            this.plot = meta.plot
        }
    }

    private suspend fun loadEpisode(url: String): LoadResponse {
        val html = fetch(url) ?: throw Exception("تعذّر تحميل صفحة الحلقة")
        val meta = ShoofLiveParser.pageMeta(html)
        val title = meta.title?.takeIf { it.isNotBlank() }
            ?: ShoofLiveParser.firstH1(html).ifBlank { ShoofLiveParser.slugToTitle(url) }
        val poster = meta.poster ?: ShoofLiveParser.ldThumbnail(html)

        val episode = newEpisode(url) {
            this.name = title
            this.posterUrl = poster
            this.season = ShoofLiveParser.seasonOf(title) ?: 1
            this.episode = ShoofLiveParser.episodeOf(title) ?: 1
        }

        return newTvSeriesLoadResponse(title, url, TvType.TvSeries, listOf(episode)) {
            this.posterUrl = poster
            this.plot = meta.plot
        }
    }

    private suspend fun loadMovie(url: String): LoadResponse {
        val html = fetch(url) ?: throw Exception("تعذّر تحميل صفحة الفيلم")
        val meta = ShoofLiveParser.pageMeta(html)
        val title = meta.title?.takeIf { it.isNotBlank() }
            ?: ShoofLiveParser.firstH1(html).ifBlank { ShoofLiveParser.slugToTitle(url) }
        val poster = meta.poster ?: ShoofLiveParser.ldThumbnail(html)

        return newMovieLoadResponse(title, url, TvType.Movie, url) {
            this.posterUrl = poster
            this.plot = meta.plot
        }
    }

    // ------------------------------------------------------------------ playback

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val target = data.trim()
        if (target.isBlank()) return false

        val resolved = resolveEmbeds(target) ?: return false
        if (resolved.second.isEmpty()) return false

        var found = false
        for (embed in resolved.second) {
            Log.i(TAG, "resolve server ${embed.name} -> ${embed.url}")
            val ok = ShoofLiveExtractors.emit(
                embed.url,
                resolved.first,
                embed.name,
                subtitleCallback,
                callback
            )
            found = found || ok
        }
        return found
    }

    /**
     * Turns an item page (or a direct player url) into the referer and the list
     * of server embeds that [ShoofLiveExtractors] has to resolve.
     */
    private suspend fun resolveEmbeds(
        target: String
    ): Pair<String, List<ShoofLiveExtractors.Embed>>? {
        // Direct AlbaPlayer link (`shooof.online/albaplayer/<slug>`).
        if (target.contains(ALBA_HOST) && target.contains("/albaplayer/")) {
            val html = fetch(target, "$BASE/") ?: return null
            return target to playerEmbeds(html, target)
        }
        // Direct player link (`shooof.online/play/<slug>?serv=N`).
        if (target.contains(PLAY_HOST) && target.contains("/play/")) {
            val html = fetch(target, "$BASE/") ?: return null
            return target to playerEmbeds(html, target)
        }

        val html = fetch(target) ?: return null

        // 1) Current item pages: `window.pmEpisodeSources = ["<iframe src=...>"]`.
        val sources = ShoofLiveParser.pageMeta(html).sources
        for (source in sources) {
            val iframe = ShoofLiveParser.allIframes(source).firstOrNull { it.startsWith("http") }
                ?: continue
            val playerHtml = fetch(iframe, "$BASE/") ?: continue
            if (playerHtml.contains("sp-data") || playerHtml.contains("aplr-link")) {
                return iframe to playerEmbeds(playerHtml, iframe)
            }
            val inner = ShoofLiveParser.playerIframe(playerHtml) ?: ShoofLiveParser.firstIframe(playerHtml)
            if (inner != null) return iframe to listOf(ShoofLiveExtractors.Embed("سيرفر", inner))
        }

        // 2) Direct iframes / legacy wrapper pages.
        val base = resolvePlayerBase(html)
        if (base != null) {
            val playerHtml = fetch(base, "$BASE/") ?: return null
            return base to playerEmbeds(playerHtml, base)
        }

        // 3) Legacy `serversList li[data-server]` layout.
        val legacy = ShoofLiveParser.legacyServers(html)
        if (legacy.isNotEmpty()) {
            return target to legacy.map { ShoofLiveExtractors.Embed(it.name, it.href) }
        }
        return null
    }

    /** Finds the player url of an item page (current, legacy and wrapper layouts). */
    private suspend fun resolvePlayerBase(html: String): String? {
        ShoofLiveParser.albaBase(html)?.let { return it }
        ShoofLiveParser.playerBase(html)?.let { return it }

        val wrappers = ShoofLiveParser.allIframes(html).filter { it.contains("/embed/") }.toMutableList()
        ShoofLiveParser.ldEmbedUrl(html)?.let { wrappers += it }

        for (src in wrappers) {
            val wrapper = fetch(src, "$BASE/") ?: continue
            ShoofLiveParser.albaBase(wrapper)?.let { return it }
            ShoofLiveParser.playerBase(wrapper)?.let { return it }
        }
        return null
    }

    /**
     * Reads the `sp-data` JSON of the player and returns one embed per server
     * (`Cdnplus`, `Veo`, `AnaFast`, `MP4Plus`, `Vidspeeds`, `VK`). Falls back to
     * the legacy AlbaPlayer server menu or the `<noscript>` / first iframe.
     */
    private fun playerEmbeds(html: String, base: String): List<ShoofLiveExtractors.Embed> {
        val servers = ShoofLiveParser.parsePlayerServers(html)
        if (servers.isNotEmpty()) {
            return servers.map { ShoofLiveExtractors.Embed(it.name, it.href) }
        }
        val menu = ShoofLiveParser.parseAlbaMenu(html)
        if (menu.isNotEmpty()) {
            return menu.map { ShoofLiveExtractors.Embed(it.name, it.href) }
        }
        val iframe = ShoofLiveParser.playerIframe(html) ?: ShoofLiveParser.firstIframe(html)
        return iframe?.let { listOf(ShoofLiveExtractors.Embed("سيرفر", it)) } ?: emptyList()
    }
}
