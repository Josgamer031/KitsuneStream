package com.example

import com.example.data.GlobalSearchMatcher
import com.example.data.JkAnimeLegacyParser
import com.example.data.JkAnimeParser
import com.example.data.LatanimeParser
import com.example.model.AnimeProvider
import com.example.model.AnimeSummary
import com.example.notifications.DeepLinkIntentHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64
import java.util.TimeZone

class SequelAndSecondaryProviderTest {

    @Test
    fun sequelIdentity_distinguishesSeasonOneFromSequelsAcrossAudioVariants() {
        assertFalse(
            GlobalSearchMatcher.haveSameSeasonOrSeriesIdentity(
                titleA = "Solo Leveling",
                slugA = "solo-leveling-latino",
                titleB = "Solo Leveling Temporada 2: Arise from the Shadow",
                slugB = "solo-leveling-season-2-latino"
            )
        )
        assertFalse(
            GlobalSearchMatcher.haveSameSeasonOrSeriesIdentity(
                titleA = "DanDaDan",
                slugA = "dandadan-latino",
                titleB = "DanDaDan 2nd Season",
                slugB = "dandadan-2nd-season-latino"
            )
        )
        assertTrue(
            GlobalSearchMatcher.haveSameSeasonOrSeriesIdentity(
                titleA = "Solo Leveling Temporada 2",
                slugA = "solo-leveling-2-latino",
                titleB = "Solo Leveling Season 2 (Español Latino)",
                slugB = "solo-leveling-season-2-doblado"
            )
        )
        assertEquals(
            "s2-p1-n",
            GlobalSearchMatcher.extractSeasonSignature(
                GlobalSearchMatcher.normalizeTitleKey("jujutsu kaisen 2nd season")
            )
        )
        assertEquals(
            "s1-p1-n",
            GlobalSearchMatcher.extractSeasonSignature(
                GlobalSearchMatcher.normalizeTitleKey("jujutsu kaisen latino")
            )
        )
    }

    @Test
    fun parseAlternateLanguageEpisodeUrls_ignoresPrequelLinksInsideRelationsOrSidebar() {
        val sequelEpUrl = "https://animegratis.net/anime/dandadan-2nd-season/episodio-1"
        val html = """
            <html>
            <body>
              <main>
                <div class="ep-actions">
                  <a href="/anime/dandadan-2nd-season-latino/episodio-1">Ver en Latino</a>
                </div>
                <section class="related">
                  <h3>Precuela</h3>
                  <a href="/anime/dandadan-latino/episodio-1">DanDaDan Latino Episodio 1</a>
                </section>
              </main>
              <aside>
                <a href="/anime/dandadan-latino/episodio-1">DanDaDan Ep 1</a>
              </aside>
            </body>
            </html>
        """.trimIndent()

        val altUrls = JkAnimeParser.parseAlternateLanguageEpisodeUrls(html, sequelEpUrl)
        assertTrue(altUrls.any { it.second.contains("dandadan-2nd-season-latino/episodio-1") })
        assertFalse(altUrls.any { it.second.contains("/dandadan-latino/episodio-1") })
    }

    @Test
    fun parseAnimeDetail_sequelLatinoDoesNotIncludePrequelEpisode1() {
        val html = """
            <html>
            <head><title>Jujutsu Kaisen Temporada 2 Latino</title></head>
            <body>
              <main>
                <h1>Jujutsu Kaisen Temporada 2 (Español Latino)</h1>
                <div class="episodes">
                  <a href="/anime/jujutsu-kaisen-2-latino/episodio-1">Episodio 1</a>
                  <a href="/anime/jujutsu-kaisen-2-latino/episodio-2">Episodio 2</a>
                </div>
                <div class="related">
                  <a href="/anime/jujutsu-kaisen-latino/episodio-1">Precuela Ep 1</a>
                </div>
              </main>
              <aside>
                <a href="/anime/jujutsu-kaisen-latino/episodio-3">Recomendado Ep 3</a>
              </aside>
            </body>
            </html>
        """.trimIndent()

        val detail = JkAnimeParser.parseAnimeDetail("jujutsu-kaisen-2-latino", html)
        assertEquals(listOf(1, 2), detail.episodes.map { it.number })
        assertTrue(detail.episodes.all { it.url.contains("jujutsu-kaisen-2-latino") })
        assertFalse(detail.episodes.any { it.url.contains("/jujutsu-kaisen-latino/") })
    }

    @Test
    fun parseHasNextEpisode_doesNotCountPrequelOrRelatedNextEpisode() {
        val html = """
            <html>
            <body>
              <main>
                <div class="ep-nav">
                  <a href="/anime/bleach-tybw-2-latino/episodio-1">Episodio anterior</a>
                </div>
                <section class="related">
                  <a href="/anime/bleach-latino/episodio-2">Siguiente precuela</a>
                </section>
              </main>
            </body>
            </html>
        """.trimIndent()

        val hasNext = JkAnimeParser.parseHasNextEpisode(html, "bleach-tybw-2-latino", 1)
        assertFalse(hasNext == true)
    }

    @Test
    fun latanimeParser_parsesDirectoryDetailAndServers() {
        val dirHtml = """
            <html><body><main>
              <div class="col-6">
                <a href="https://latanime.org/anime/frieren-latino" title="Frieren Latino">
                  <img data-src="https://latanime.org/uploads/frieren.jpg" />
                </a>
                <h3>Frieren (Español Latino)</h3>
                <span class="badge">Latino</span>
              </div>
            </main></body></html>
        """.trimIndent()
        val dir = LatanimeParser.parseDirectoryOrSearch(dirHtml, 1)
        assertEquals(1, dir.items.size)
        val item = dir.items.first()
        assertEquals("frieren-latino", item.slug)
        assertEquals(AnimeProvider.LATANIME, item.provider)
        assertTrue(item.hasDub)

        val detailHtml = """
            <html>
            <head><meta property="og:image" content="https://latanime.org/uploads/frieren.jpg" /></head>
            <body><main>
              <h1>Frieren (Español Latino)</h1>
              <p class="my-2">Una elfa maga emprende un nuevo viaje.</p>
              <a href="https://latanime.org/animes?genero=fantasia">Fantasía</a>
              <a href="/ver/frieren-latino-episodio-1">Ep 1</a>
              <a href="/ver/frieren-latino-episodio-2">Ep 2</a>
            </main></body></html>
        """.trimIndent()
        val detail = LatanimeParser.parseAnimeDetail("frieren-latino", detailHtml)
        assertEquals("Frieren (Español Latino)", detail.title)
        assertEquals(AnimeProvider.LATANIME, detail.provider)
        assertEquals(listOf(1, 2), detail.episodes.map { it.number })
        assertTrue(detail.hasDub)

        val encoded = Base64.getEncoder().encodeToString("https://streamtape.com/e/abc123".toByteArray())
        val epHtml = """
            <html><body>
              <ul class="cap_repro">
                <li><a class="play-video" data-player="$encoded" data-lang="latino">Streamtape</a></li>
              </ul>
            </body></html>
        """.trimIndent()
        val servers = LatanimeParser.parseEpisodeServers(
            epHtml,
            "https://latanime.org/ver/frieren-latino-episodio-1"
        )
        assertEquals(1, servers.size)
        assertEquals("https://streamtape.com/e/abc123", servers.first().decodedEmbedUrl)
        assertEquals("dub", servers.first().audioType)
    }

    @Test
    fun jkAnimeLegacyParser_parsesDirectoryEpisodesAndServers() {
        val jsonSearch = """
            {
              "current_page": 1,
              "last_page": 1,
              "data": [
                {
                  "slug": "dandadan",
                  "title": "Dandadan",
                  "type": "TV",
                  "status": "En emision",
                  "image": "https://cdn.jkdesu.com/assets/images/animes/image/dandadan.jpg"
                }
              ]
            }
        """.trimIndent()
        val dir = JkAnimeLegacyParser.parseDirectoryOrSearch(jsonSearch, 1)
        assertEquals(1, dir.items.size)
        assertEquals("dandadan", dir.items.first().slug)
        assertEquals(AnimeProvider.JKANIME, dir.items.first().provider)

        val epJson = """
            {
              "current_page": 1,
              "last_page": 2,
              "data": [
                {"number": 1, "title": "Episodio 1"},
                {"number": 2, "title": "Episodio 2"}
              ]
            }
        """.trimIndent()
        val epPage = JkAnimeLegacyParser.parseEpisodesPageResult("dandadan", epJson)
        assertEquals(listOf(1, 2), epPage.episodes.map { it.number })
        assertTrue(epPage.hasNextPage)

        val epHtml = """
            <html><body>
              <div class="bg-servers">
                <a class="btn-server">Desu</a>
              </div>
              <script>
                video[0] = '<iframe src="https://jkanime.net/um.php?e=xyz"></iframe>';
              </script>
            </body></html>
        """.trimIndent()
        val servers = JkAnimeLegacyParser.parseEpisodeServers(epHtml, "https://jkanime.net/dandadan/1/")
        assertEquals(1, servers.size)
        assertEquals("Desu", servers.first().name)
        assertTrue(servers.first().isInternalJkPlayer)
        assertEquals("sub", servers.first().audioType)
    }

    @Test
    fun deepLinkIntentHelper_buildsProviderSpecificWebUrls() {
        assertEquals(
            "https://jkanime.net/solo-leveling/3/",
            DeepLinkIntentHelper.buildEpisodeWebUrl("solo-leveling", 3, AnimeProvider.JKANIME)
        )
        assertEquals(
            "https://latanime.org/ver/solo-leveling-latino-episodio-3",
            DeepLinkIntentHelper.buildEpisodeWebUrl("solo-leveling-latino", 3, AnimeProvider.LATANIME)
        )
        assertEquals(
            "https://animegratis.net/anime/solo-leveling/episodio-3",
            DeepLinkIntentHelper.buildEpisodeWebUrl("solo-leveling", 3, AnimeProvider.ANIMEGRATIS)
        )
    }

    @Test
    fun jkAnimeLegacyParser_parsesAiringAndOvaSpecialDirectoryFormats() {
        val html = """
            <html><body>
              <script>
                let emision = [
                  {"slug": "sakamoto-days", "title": "Sakamoto Days", "type": "Anime", "status": "En emision"},
                  {"url": "https://jkanime.net/solo-leveling-2/5/", "title": "Solo Leveling 2", "type": "Anime"}
                ]
              </script>
              <div id="animes" class="row">
                <div class="card">
                  <a href="https://jkanime.net/frieren-especial/1/" title="Frieren Especial"><h5>Frieren Especial</h5></a>
                  <span class="badge">Especial</span>
                </div>
              </div>
            </body></html>
        """.trimIndent()

        val page = JkAnimeLegacyParser.parseDirectoryOrSearch(html, 1)
        assertEquals(3, page.items.size)
        assertEquals(listOf("sakamoto-days", "solo-leveling-2", "frieren-especial"), page.items.map { it.slug })
        assertEquals("Especial", page.items.last().type)

        val specialSummary = page.items.last()
        assertFalse(JkAnimeParser.isLikelySeriesNotOva(specialSummary, includeSpecials = true))
        val tvSummary = page.items.first().copy(type = "TV", status = "En emisión")
        assertTrue(JkAnimeParser.isLikelySeriesNotOva(tvSummary, includeSpecials = true))
    }
}
