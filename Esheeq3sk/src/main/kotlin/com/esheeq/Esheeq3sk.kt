package com.esheeq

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

class Esheeq3sk : MainAPI() {

    companion object {
        private const val TAG = "Esheeq3sk"
        private const val BASE = EsheeqParser.BASE
    }

    override var lang = "ar"
    override var name = "قصة عشق (3sk)"
    override val usesWebView = false
    override val hasMainPage = true
    override val hasQuickSearch = true
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(TvType.TvSeries, TvType.Movie)

    private suspend fun fetch(url: String, referer: String? = BASE): String? {
        return try {
            val res = app.get(url, headers = EsheeqExtractors.pageHeaders(referer), allowRedirects = true)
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

    override val mainPage = mainPageOf(
        "$BASE/sep/" to "أحدث الحلقات",
        "$BASE/video/series/" to "المسلسلات"
    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val base = request.data.trimEnd('/')
        val url = if (page <= 1) "$base/" else "$base/page/$page/"
        val html = fetch(url) ?: return newHomePageResponse(request.name, emptyList())
        val items = EsheeqParser.parseCards(html)
            .distinctBy { it.url }
            .map { it.toSearchItem() }
        return newHomePageResponse(request.name, items)
    }

    private fun EsheeqParser.Card.toSearchItem(): SearchResponse {
        val isSeries = isSeries || (episode == null && !title.contains("حلقة"))
        return newMovieSearchResponse(
            title.ifBlank { EsheeqParser.slugToTitle(url) },
            url,
            if (isSeries) TvType.TvSeries else TvType.TvSeries
        ) {
            this.posterUrl = poster
        }
    }

    // ------------------------------------------------------------------ search

    override suspend fun search(query: String): List<SearchResponse> {
        val q = query.trim()
        if (q.isBlank()) return emptyList()
        val url = "$BASE/?s=${URLEncoder.encode(q, "UTF-8")}"
        val html = fetch(url) ?: return emptyList()
        return EsheeqParser.parseCards(html)
            .distinctBy { it.url }
            .map { card ->
                val isSeries = card.isSeries
                newMovieSearchResponse(
                    card.title.ifBlank { EsheeqParser.slugToTitle(card.url) },
                    card.url,
                    if (isSeries) TvType.TvSeries else TvType.TvSeries
                ) {
                    this.posterUrl = card.poster
                }
            }
    }

    // ------------------------------------------------------------------ details

    override suspend fun load(url: String): LoadResponse {
        val target = url.trim()
        return if (EsheeqParser.isSeriesUrl(target)) loadSeries(target) else loadEpisode(target)
    }

    private suspend fun loadSeries(url: String): LoadResponse {
        val html = fetch(url) ?: throw Exception("فشل تحميل صفحة المسلسل")
        val title = EsheeqParser.firstH1(html).ifBlank { EsheeqParser.slugToTitle(url) }
        val poster = EsheeqParser.posterFromPage(html)
        val plot = EsheeqParser.storyFromPage(html)

        val episodes = mutableListOf<com.lagradost.cloudstream3.Episode>()
        val seen = mutableSetOf<String>()

        fun addEpisodes(from: List<EsheeqParser.EpisodeLink>, seasonNum: Int?) {
            for (ep in from) {
                if (!seen.add(ep.url)) continue
                episodes += newEpisode(ep.url) {
                    this.name = ep.title
                    this.season = seasonNum
                    this.episode = ep.number
                    this.posterUrl = poster
                }
            }
        }

        // default season episodes present on page
        val seasons = EsheeqParser.parseSeasons(html)
        val defaultSeasonId = seasons.firstOrNull()?.first
        val defaultSeasonNum = seasons.firstOrNull()?.second?.let { EsheeqParser.seasonNumberFromName(it) } ?: 1
        addEpisodes(EsheeqParser.parseEpisodes(html), defaultSeasonNum)

        // fetch other seasons
        val themeDir = EsheeqParser.extractThemeDir(html) ?: "$BASE/wp-content/themes/vo2025"
        for ((seasonId, seasonName) in seasons.drop(1)) {
            val seasonNum = EsheeqParser.seasonNumberFromName(seasonName) ?: defaultSeasonNum
            val seasonHtml = fetch("$themeDir/temp/ajax/seasons.php?seriesID=$seasonId", referer = url) ?: continue
            addEpisodes(EsheeqParser.parseEpisodes(seasonHtml), seasonNum)
        }

        // If no season blocks but episodes exist, keep them
        if (episodes.isEmpty()) {
            addEpisodes(EsheeqParser.parseEpisodes(html), 1)
        }

        // Sort by season/episode when available (descending episode within season is common, but keep stable)
        val sorted = episodes.sortedWith(compareBy({ it.season ?: Int.MAX_VALUE }, { it.episode ?: Int.MAX_VALUE }))

        return newTvSeriesLoadResponse(title, url, TvType.TvSeries, sorted) {
            this.posterUrl = poster
            this.plot = plot
        }
    }

    private suspend fun loadEpisode(url: String): LoadResponse {
        val html = fetch(url) ?: throw Exception("فشل تحميل صفحة الحلقة")
        val title = EsheeqParser.firstH1(html).ifBlank { EsheeqParser.slugToTitle(url) }
        val poster = EsheeqParser.posterFromPage(html)
        val plot = EsheeqParser.storyFromPage(html)

        // If it looks like an episode page, expose as a single-episode series so episode selection works nicely
        val isEpisode = title.contains("حلقة") || EsheeqParser.parseServers(html).isNotEmpty() || url.contains("episode")
        return if (isEpisode) {
            val epNum = Regex("""حلقة\s*(\d+)""").find(title)?.groupValues?.get(1)?.toIntOrNull()
            val episode = newEpisode(url) {
                this.name = title
                this.episode = epNum
                this.posterUrl = poster
            }
            newTvSeriesLoadResponse(title, url, TvType.TvSeries, listOf(episode)) {
                this.posterUrl = poster
                this.plot = plot
            }
        } else {
            newMovieLoadResponse(title, url, TvType.Movie, url) {
                this.posterUrl = poster
                this.plot = plot
            }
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

        // Accept direct watch URL or episode URL
        val watchUrl = when {
            target.contains("do=watch") -> target
            target.contains("/video/") -> if (target.contains("?")) "$target&do=watch" else "$target?do=watch"
            else -> target
        }

        val html = fetch(watchUrl, referer = target) ?: fetch(target) ?: return false
        val postId = EsheeqParser.extractPostId(html)
        val themeDir = EsheeqParser.extractThemeDir(html) ?: "$BASE/wp-content/themes/vo2025"
        val servers = EsheeqParser.parseServers(html)

        val embeds = mutableListOf<Pair<String, String>>() // name -> iframe url
        val seen = mutableSetOf<String>()

        // default iframe present on page
        EsheeqParser.parseIframeSrc(html)?.let { src ->
            if (seen.add(src)) embeds += ("سيرفر" to src)
        }

        // fetch each server via iframe2.php
        if (postId != null) {
            for (s in servers) {
                try {
                    val ajaxUrl = "$themeDir/temp/ajax/iframe2.php?id=$postId&video=${s.video}&serverId=${s.serverId}"
                    val resp = app.get(ajaxUrl, headers = EsheeqExtractors.pageHeaders(watchUrl).apply {
                        put("X-Requested-With", "XMLHttpRequest")
                    }).text
                    val src = EsheeqParser.parseIframeSrc(resp) ?: continue
                    if (seen.add(src)) embeds += (s.name to src)
                } catch (e: Throwable) {
                    Log.i(TAG, "server ${s.name} failed: $e")
                }
            }
        }

        if (embeds.isEmpty()) {
            // Fallback: maybe the page itself is an embed page
            val iframe = EsheeqParser.parseIframeSrc(html)
            if (iframe != null) embeds += ("سيرفر" to iframe)
        }

        var found = false
        for ((name, src) in embeds) {
            Log.i(TAG, "emit $name -> $src")
            val ok = EsheeqExtractors.emit(src, watchUrl, name, subtitleCallback, callback)
            found = found || ok
        }
        return found
    }
}
