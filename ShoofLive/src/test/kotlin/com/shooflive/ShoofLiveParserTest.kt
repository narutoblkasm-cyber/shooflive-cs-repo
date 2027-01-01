package com.shooflive

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Pure-JVM regression tests against real HTML captured from شوف لايف.
 * Run with: gradle :ShoofLive:testDebugUnitTest
 */
class ShoofLiveParserTest {

    private fun fixture(name: String): String = File("../fixtures/$name").readText(Charsets.UTF_8)

    @Test
    fun canonicalizesWwwAndLegacyDomains() {
        val base = ShoofLiveParser.BASE
        assertEquals("$base/series/test/", ShoofLiveParser.canonicalUrl("https://shooflive.watch/series/test/"))
        assertEquals("$base/episode/test/", ShoofLiveParser.canonicalUrl("https://www.shooflive.cc/episode/test/"))
        assertEquals("$base/episode/x/", ShoofLiveParser.canonicalUrl("https:\\/\\/www.shooflive.watch\\/episode\\/x\\/"))
        assertEquals("مسلسل أشرف تيك", ShoofLiveParser.slugToTitle("$base/series/%d9%85%d8%b3%d9%84%d8%b3%d9%84-%d8%a3%d8%b4%d8%b1%d9%81-%d8%aa%d9%8a%d9%83/"))
        assertTrue(ShoofLiveParser.decodeJsEscapes("\\u003Ciframe src=\\u0022https:\\/\\/shooof.online\\/albaplayer\\/x\\u0022\\u003E")
            .contains("https://shooof.online/albaplayer/x"))
    }

    @Test
    fun parsesV4HomeSlidesAndCards() {
        val cards = ShoofLiveParser.parseCards(fixture("v4_home.html"))
        assertTrue(cards.size >= 100, "expected home cards, got ${cards.size}")
        val slides = cards.filter { it.isSlide }
        assertTrue(slides.size >= 6, "expected hero slides, got ${slides.size}")
        assertTrue(slides.all { it.title.isNotBlank() && it.title != "شاهد الآن" })
        assertTrue(slides.any { it.title == "مسلسل أشرف تيك" })
        assertTrue(cards.any { !it.isSlide && it.type == "episode" && it.episode != null })
        assertTrue(cards.all { it.url.startsWith("${ShoofLiveParser.BASE}/") })
        assertTrue(cards.all { !it.poster.isNullOrEmpty() })
    }

    @Test
    fun parsesV4Archives() {
        val episodes = ShoofLiveParser.parseCards(fixture("v4_episodes.html"))
        assertTrue(episodes.size >= 40)
        assertTrue(episodes.all { it.type == "episode" && it.episode != null })

        val films = ShoofLiveParser.parseCards(fixture("v4_films.html"))
        assertTrue(films.size >= 40)
        assertTrue(films.all { it.type == "movies" })
        assertTrue(films.any { it.title.contains("Crappy Birthday") })
    }

    @Test
    fun parsesV4SeriesEpisodeGrid() {
        val html = fixture("v4_series.html")
        val episodes = ShoofLiveParser.parseSeriesEpisodes(html)
        assertEquals(3, episodes.size)
        assertEquals(listOf(3, 2, 1), episodes.map { it.episode })
        assertTrue(episodes.all { it.url.startsWith("${ShoofLiveParser.BASE}/episode/") })
        assertTrue(episodes.all { !it.poster.isNullOrEmpty() })
    }

    @Test
    fun parsesV4ItemMetadataAndPlayerSources() {
        val episode = ShoofLiveParser.pageMeta(fixture("v4_episode.html"))
        assertEquals("مسلسل أشرف تيك الحلقة 3 مترجمة", episode.title)
        assertEquals("${ShoofLiveParser.BASE}/uploads/thumbs/wp-15173.webp", episode.poster)
        assertTrue(episode.plot.orEmpty().contains("أشرف تيك"))
        assertEquals(1, episode.sources.size)
        assertTrue(episode.sources.first().contains("https://shooof.online/albaplayer/esref-tek-2026-s01e003"))

        val movie = ShoofLiveParser.pageMeta(fixture("v4_movie.html"))
        assertEquals("فيلم Crappy Birthday to You 2026 مترجم", movie.title)
        assertTrue(movie.poster.orEmpty().startsWith("${ShoofLiveParser.BASE}/"))
        assertEquals(1, movie.sources.size)
        assertTrue(movie.sources.first().contains("shooof.online/albaplayer/crappy-birthday-to-you-2026"))
    }

    @Test
    fun parsesV4AlbaPlayerServers() {
        val html = fixture("v4_alba.html")
        val servers = ShoofLiveParser.parsePlayerServers(html)
        assertEquals(6, servers.size)
        assertTrue(servers.any { it.name == "Cdnplus" && it.href == "https://cdnplus.sbs/embed-qcwy7g9hue6f.html" })
        assertTrue(servers.any { it.href.contains("voe.sx/e/") })
        assertTrue(servers.any { it.href.contains("anafast.cyou/embed-") })
        assertTrue(servers.any { it.href.contains("mp4plus.cyou/embed-") })
        assertTrue(servers.any { it.href.contains("vidspeed.cyou/embed-") })
        assertTrue(servers.any { it.href.contains("vk.com/video_ext.php") && it.href.contains("&id=") })
        assertEquals("https://cdnplus.sbs/embed-qcwy7g9hue6f.html", ShoofLiveParser.playerIframe(html))
    }

    @Test
    fun parsesRelativeCloudLinks() {
        val html = """
            <article class="sl-txt on"><h2><img alt="مسلسل تجريبي"></h2><a class="sl-play" href="/series/test-series/">شاهد الآن</a></article>
            <article class="hc"><a href="/episode/test-ep-1/" title="مسلسل تجريبي الحلقة 1"><em class="hc-n"><small>حلقة</small><b>1</b></em><span class="hc-p"><img src="/uploads/t.jpg"></span></a></article>
            <article class="sl-sc"><a href="/series/test-series/" title="مسلسل تجريبي"><span class="sl-cv"><img src="/uploads/c.jpg"></span><span class="sl-tx"><b>مسلسل تجريبي</b></span></a></article>
        """.trimIndent()
        val cards = ShoofLiveParser.parseCards(html)
        assertEquals(3, cards.size)
        assertTrue(cards.all { it.url.startsWith("${ShoofLiveParser.BASE}/") })
        assertEquals("مسلسل تجريبي", cards[0].title)
        assertTrue(cards[0].isSlide)
        assertEquals(1, cards[1].episode)
        assertEquals("episode", cards[1].type)
        assertEquals("series", cards[2].type)
    }

    @Test
    fun parsesV4SearchCards() {
        val cards = ShoofLiveParser.parseCards(fixture("v4_search.html"))
        assertTrue(cards.size >= 4)
        assertEquals("مسلسل أشرف تيك", cards.first().title)
        assertEquals("${ShoofLiveParser.BASE}/series/", cards.first().url.substringBefore("%"))
        assertTrue(cards.all { !it.poster.isNullOrEmpty() })
    }

    @Test
    fun parsesLegacyHomeSlidesAndCards() {
        val cards = ShoofLiveParser.parseCards(fixture("site_home.html"))
        assertTrue(cards.size >= 50, "expected home cards, got ${cards.size}")
        assertTrue(cards.any { it.isSlide && it.type == "series" })
        assertTrue(cards.any { !it.isSlide && it.type == "episode" && it.episode != null })
        assertTrue(cards.all { it.url.startsWith("${ShoofLiveParser.BASE}/") })
        assertTrue(cards.all { !it.poster.isNullOrEmpty() })
    }

    @Test
    fun parsesLegacySeriesEpisodeGrid() {
        val cards = ShoofLiveParser.parseCards(fixture("site_series.html"))
        val episodes = cards.filter { it.type == "episode" }
        assertTrue(episodes.isNotEmpty())
        assertTrue(episodes.any { it.episode != null })
        assertTrue(episodes.all { it.url.startsWith("${ShoofLiveParser.BASE}/episode/") })
    }

    @Test
    fun parsesLegacyEpisodeMetadataAndPlayerIframe() {
        val html = fixture("site_episode.html")
        assertEquals("مسلسل حبك نار الحلقة 16 مترجمة", ShoofLiveParser.firstH1(html))
        assertNotNull(ShoofLiveParser.ldThumbnail(html))
        assertEquals("${ShoofLiveParser.BASE}/embed/16990/", ShoofLiveParser.ldEmbedUrl(html))
        assertEquals("https://shooof.online/play/sevdan-bir-ates.S01E16", ShoofLiveParser.playerBase(html))
    }

    @Test
    fun parsesLegacyEmbedWrapper() {
        assertEquals(
            "https://shooof.online/play/sevdan-bir-ates.S01E16/",
            ShoofLiveParser.playerBase(fixture("site_embed.html"))
        )
    }

    @Test
    fun parsesLegacyPlayerServerData() {
        for (name in listOf("site_play.html", "site_play2.html")) {
            val servers = ShoofLiveParser.parsePlayerServers(fixture(name))
            assertEquals(4, servers.size, "$name server count")
            assertTrue(servers.any { it.href.contains("cdnplus.sbs/embed-") })
            assertTrue(servers.any { it.href.contains("voe.sx/e/") })
            assertFalse(servers.any { it.href.contains("shooof.online") })
        }
        assertEquals(
            "https://cdnplus.sbs/embed-rksiz0h4bkch.html",
            ShoofLiveParser.playerIframe(fixture("site_play.html"))
        )
    }

    @Test
    fun parsesLegacySearchCards() {
        val cards = ShoofLiveParser.parseSearchCards(fixture("site_search.html"))
        assertEquals(1, cards.size)
        assertEquals("مسلسل حبك نار", cards.first().title)
        assertEquals("${ShoofLiveParser.BASE}/series/", cards.first().url.substringBefore("%"))
    }

    @Test
    fun unpacksCdnplusAndDecryptsVoe() {
        val cdn = ShoofLiveParser.unPacker(fixture("site_cdnplus.html"))
        assertNotNull(cdn)
        assertTrue(cdn.contains("master.m3u8"))
        assertTrue(ShoofLiveParser.sourcePairs(cdn).isNotEmpty())

        val voeEntry = fixture("site_voe.html")
        val redirect = ShoofLiveParser.voeRedirect(voeEntry)
        assertNotNull(redirect)
        assertTrue(redirect.contains("brittanytotalunder.com/e/"))

        val payload = ShoofLiveParser.voePayload(fixture("site_voe_real.html"))
        assertNotNull(payload)
        val json = ShoofLiveParser.decryptVoe(payload)
        assertNotNull(json)
        assertTrue(json.contains("master.m3u8"))
    }
}
