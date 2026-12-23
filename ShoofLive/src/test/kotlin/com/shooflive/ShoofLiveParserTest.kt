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
        assertEquals(
            "https://www.shooflive.watch/series/test/",
            ShoofLiveParser.canonicalUrl("https://shooflive.watch/series/test/")
        )
        assertEquals(
            "https://www.shooflive.watch/episode/test/",
            ShoofLiveParser.canonicalUrl("https://www.shooflive.cc/episode/test/")
        )
        assertEquals("مسلسل أشرف تيك", ShoofLiveParser.slugToTitle("https://www.shooflive.watch/series/%d9%85%d8%b3%d9%84%d8%b3%d9%84-%d8%a3%d8%b4%d8%b1%d9%81-%d8%aa%d9%8a%d9%83/"))
    }

    @Test
    fun parsesHomeSlidesAndCards() {
        val cards = ShoofLiveParser.parseCards(fixture("site_home.html"))
        assertTrue(cards.size >= 50, "expected home cards, got ${cards.size}")
        assertTrue(cards.any { it.isSlide && it.type == "series" })
        assertTrue(cards.any { !it.isSlide && it.type == "episode" && it.episode != null })
        assertTrue(cards.all { it.url.startsWith("https://www.shooflive.watch/") })
        assertTrue(cards.all { !it.poster.isNullOrEmpty() })
    }

    @Test
    fun parsesSeriesEpisodeGrid() {
        val cards = ShoofLiveParser.parseCards(fixture("site_series.html"))
        val episodes = cards.filter { it.type == "episode" }
        assertTrue(episodes.isNotEmpty())
        assertTrue(episodes.any { it.episode != null })
        assertTrue(episodes.all { it.url.startsWith("https://www.shooflive.watch/episode/") })
    }

    @Test
    fun parsesEpisodeMetadataAndPlayerIframe() {
        val html = fixture("site_episode.html")
        assertEquals("مسلسل حبك نار الحلقة 16 مترجمة", ShoofLiveParser.firstH1(html))
        assertNotNull(ShoofLiveParser.ldThumbnail(html))
        assertEquals("https://www.shooflive.watch/embed/16990/", ShoofLiveParser.ldEmbedUrl(html))
        assertEquals("https://shooof.online/play/sevdan-bir-ates.S01E16", ShoofLiveParser.playerBase(html))
    }

    @Test
    fun parsesEmbedWrapper() {
        assertEquals(
            "https://shooof.online/play/sevdan-bir-ates.S01E16/",
            ShoofLiveParser.playerBase(fixture("site_embed.html"))
        )
    }

    @Test
    fun parsesPlayerServerData() {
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
    fun parsesSearchCardsAndRestResults() {
        val cards = ShoofLiveParser.parseSearchCards(fixture("site_search.html"))
        assertEquals(1, cards.size)
        assertEquals("مسلسل حبك نار", cards.first().title)
        assertEquals("https://www.shooflive.watch/series/", cards.first().url.substringBefore("%"))
        assertTrue(ShoofLiveParser.canonicalUrl("https:\\/\\/www.shooflive.watch\\/episode\\/x\\/").startsWith("https://www.shooflive.watch/"))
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
