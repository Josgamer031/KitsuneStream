package com.example.data

import com.example.model.AnimeDetail
import com.example.model.AnimeProvider
import com.example.model.AnimeRelation
import com.example.model.AnimeSchedule
import com.example.model.AnimeSummary
import com.example.model.DirectoryPage
import com.example.model.EpisodeItem
import com.example.model.EpisodePageRange
import com.example.model.HomeFeed
import com.example.model.LatestEpisode
import com.example.model.ScheduleDay
import com.example.model.ScheduleItem
import com.example.model.VideoServer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.util.Base64
import java.util.TimeZone

/**
 * Secondary provider parser for latanime.org (Doblado Español Latino).
 */
object LatanimeParser {

    const val BASE_URL = "https://latanime.org"

    private val lenientJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun normalizeUrl(raw: String): String {
        val t = raw.trim()
        if (t.isBlank() || t.startsWith("javascript:", true) || t.startsWith("#")) return ""
        return when {
            t.startsWith("http://") -> "https://${t.removePrefix("http://")}"
            t.startsWith("https://") -> t
            t.startsWith("//") -> "https:$t"
            t.startsWith("/") -> "$BASE_URL$t"
            else -> "$BASE_URL/$t"
        }
    }

    fun animePageUrl(slug: String): String = "$BASE_URL/anime/${slug.trim().trim('/')}"

    fun episodePageUrl(slug: String, episodeNumber: Int): String =
        "$BASE_URL/ver/${slug.trim().trim('/')}-episodio-$episodeNumber"

    private fun extractSlugFromUrl(rawUrl: String): String? {
        val normalized = normalizeUrl(rawUrl)
        if (normalized.isBlank()) return null
        val match = Regex("""/anime/([^/?#]+)""", RegexOption.IGNORE_CASE).find(normalized) ?: return null
        return match.groupValues[1].trim().trim('/').takeIf { it.isNotBlank() }
    }

    fun extractEpisodeFromUrl(rawUrl: String): Pair<String, Int>? {
        val normalized = normalizeUrl(rawUrl)
        if (normalized.isBlank()) return null
        val verMatch = Regex("""/ver/(.+?)-episodio-(\d+)(?:[/?#]|$)""", RegexOption.IGNORE_CASE)
            .find(normalized)
        if (verMatch != null) {
            val epSlug = verMatch.groupValues[1].trim().trim('/')
            val epNum = verMatch.groupValues[2].toIntOrNull()
            if (epSlug.isNotBlank() && epNum != null && epNum >= 1) {
                return epSlug to epNum
            }
        }
        val altMatch = Regex("""/anime/([^/]+)/episodio-(\d+)""", RegexOption.IGNORE_CASE).find(normalized)
        if (altMatch != null) {
            val epSlug = altMatch.groupValues[1].trim().trim('/')
            val epNum = altMatch.groupValues[2].toIntOrNull()
            if (epSlug.isNotBlank() && epNum != null && epNum >= 1) {
                return epSlug to epNum
            }
        }
        return null
    }

    private fun formatSlugTitle(slug: String): String =
        slug.trim().trim('/').split('-').filter { it.isNotBlank() }
            .joinToString(" ") { w -> w.replaceFirstChar { it.uppercaseChar() } }

    private fun extractImage(el: Element): String {
        val candidates = el.select("img").flatMap { img ->
            listOf(img.attr("data-src"), img.attr("data-lazy-src"), img.attr("src"))
        } + listOf(el.attr("data-src"), el.attr("src"))
        return candidates
            .map(::normalizeUrl)
            .firstOrNull { it.isNotBlank() && !it.startsWith("data:") && !it.contains("spinner") }
            .orEmpty()
    }

    private fun isDubOrCastellanoFlags(title: String, slug: String, extra: String = ""): Pair<Boolean, Boolean> {
        val combined = "$title $slug $extra".lowercase()
        val isSubOnly = Regex("""\bsubtitulado\b|\bsub\s+espa[nñ]ol\b|-sub-espanol$|-sub$""")
            .containsMatchIn(combined) && !combined.contains("latino") && !combined.contains("doblado")
        val isCastellano = combined.contains("castellano") && !combined.contains("latino")
        val hasDub = !isSubOnly || combined.contains("latino") || combined.contains("doblado")
        return (!hasDub || combined.contains("subtitulado")) to (hasDub || isCastellano)
    }

    fun parseHome(html: String): HomeFeed {
        if (html.isBlank()) return HomeFeed(provider = AnimeProvider.LATANIME)
        val doc = Jsoup.parse(html, BASE_URL)

        val latestEpisodes = mutableListOf<LatestEpisode>()
        doc.select("a[href*='/ver/'][href*='-episodio-']").forEach { a ->
            if (a.closest("nav, footer") != null) return@forEach
            val (slug, epNum) = extractEpisodeFromUrl(a.attr("href")) ?: return@forEach
            if (latestEpisodes.any { it.animeSlug == slug && it.episodeNumber == epNum }) return@forEach
            val container = a.closest("div.col-6, div.col-md-4, article, li") ?: a
            val title = container.selectFirst("h2, h3, h4, h5, p")?.text()?.trim()
                ?.takeIf { it.isNotBlank() && !it.startsWith("episodio", true) }
                ?: formatSlugTitle(slug)
            latestEpisodes.add(
                LatestEpisode(
                    animeSlug = slug,
                    animeTitle = title,
                    episodeNumber = epNum,
                    episodeLabel = "Ep. $epNum",
                    episodeUrl = episodePageUrl(slug, epNum),
                    coverUrl = extractImage(container),
                    provider = AnimeProvider.LATANIME
                )
            )
        }

        val summaries = mutableListOf<AnimeSummary>()
        doc.select("a[href*='/anime/']").forEach { a ->
            if (a.closest("nav, footer") != null) return@forEach
            if (a.attr("href").contains("episodio-", true)) return@forEach
            val slug = extractSlugFromUrl(a.attr("href")) ?: return@forEach
            if (summaries.any { it.slug == slug }) return@forEach
            val container = a.closest("div.col-6, div.col-md-4, div.col-lg-3, article, li") ?: a
            val title = container.selectFirst("h2, h3, h4, h5, .seriedetails h3")?.text()?.trim()
                ?.takeIf { it.isNotBlank() } ?: formatSlugTitle(slug)
            val cover = extractImage(container)
            val (hasSub, hasDub) = isDubOrCastellanoFlags(title, slug, container.text())
            summaries.add(
                AnimeSummary(
                    slug = slug,
                    title = title,
                    url = animePageUrl(slug),
                    coverUrl = cover,
                    type = container.selectFirst(".infox span, .badge")?.text()?.trim().orEmpty(),
                    provider = AnimeProvider.LATANIME,
                    hasSub = hasSub,
                    hasDub = hasDub,
                    pairedSubSlug = if (hasSub) slug else "",
                    pairedDubSlug = if (hasDub) slug else ""
                )
            )
        }

        return HomeFeed(
            featured = summaries.take(8),
            latestEpisodes = latestEpisodes,
            airing = summaries.take(18),
            recentAdded = summaries.drop(6).ifEmpty { summaries }.take(24),
            provider = AnimeProvider.LATANIME
        )
    }

    fun parseDirectoryOrSearch(html: String, currentPage: Int): DirectoryPage {
        if (html.isBlank()) return DirectoryPage(emptyList(), currentPage, hasNextPage = false)
        val doc = Jsoup.parse(html, BASE_URL)
        val items = mutableListOf<AnimeSummary>()
        val seen = linkedSetOf<String>()

        doc.select("a[href*='/anime/']").forEach { a ->
            if (a.closest("nav, header, footer, aside") != null) return@forEach
            val slug = extractSlugFromUrl(a.attr("href")) ?: return@forEach
            if (!seen.add(slug)) return@forEach
            val card = a.closest("div.col-6, div.col-md-4, div.col-lg-3, div.search, article, li") ?: a
            val title = card.selectFirst("h3, h4, h5, .seriedetails h3")?.text()?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: a.attr("title").trim().takeIf { it.isNotBlank() }
                ?: formatSlugTitle(slug)
            val badge = card.selectFirst(".infox span, .badge, span")?.text()?.trim().orEmpty()
            val (hasSub, hasDub) = isDubOrCastellanoFlags(title, slug, badge)
            items.add(
                AnimeSummary(
                    slug = slug,
                    title = title,
                    url = animePageUrl(slug),
                    coverUrl = extractImage(card),
                    type = badge,
                    provider = AnimeProvider.LATANIME,
                    hasSub = hasSub,
                    hasDub = hasDub,
                    pairedSubSlug = if (hasSub) slug else "",
                    pairedDubSlug = if (hasDub) slug else ""
                )
            )
        }

        val hasNext = doc.selectFirst("a[rel='next'], .pagination a.next") != null ||
            doc.select(".pagination a").any { it.attr("href").contains("p=${currentPage + 1}") }
        return DirectoryPage(items = items, currentPage = currentPage, hasNextPage = hasNext)
    }

    fun parseSchedule(
        html: String,
        targetTimeZone: TimeZone = TimeZone.getDefault(),
        use24Hour: Boolean = true
    ): AnimeSchedule {
        val daySpecs = listOf(
            "lunes" to "Lunes",
            "martes" to "Martes",
            "miercoles" to "Miércoles",
            "jueves" to "Jueves",
            "viernes" to "Viernes",
            "sabado" to "Sábado",
            "domingo" to "Domingo"
        )
        if (html.isBlank()) {
            return AnimeSchedule(
                provider = AnimeProvider.LATANIME,
                days = daySpecs.map { ScheduleDay(it.first, it.second, emptyList()) }
            )
        }
        val doc = Jsoup.parse(html, BASE_URL)
        val buckets = daySpecs.associate { it.first to mutableListOf<ScheduleItem>() }

        doc.select("h2, h3, h4").forEach { h ->
            val lower = h.text().trim().lowercase()
            val dayKey = when {
                lower.contains("lunes") -> "lunes"
                lower.contains("martes") -> "martes"
                lower.contains("miércoles") || lower.contains("miercoles") -> "miercoles"
                lower.contains("jueves") -> "jueves"
                lower.contains("viernes") -> "viernes"
                lower.contains("sábado") || lower.contains("sabado") -> "sabado"
                lower.contains("domingo") -> "domingo"
                else -> return@forEach
            }
            val list = buckets[dayKey] ?: return@forEach
            val section = h.closest("section, div.dia, div.day, div.tab-pane")
                ?: h.parent()
                ?: return@forEach
            section.select("a[href*='/anime/']").forEach { a ->
                val slug = extractSlugFromUrl(a.attr("href")) ?: return@forEach
                if (list.any { it.slug == slug }) return@forEach
                val card = a.closest("div.col-6, div.col-md-4, article, li") ?: a
                val title = card.selectFirst("h5, h4, h3")?.text()?.trim()
                    ?.takeIf { it.isNotBlank() } ?: formatSlugTitle(slug)
                val timeText = Regex("""\b\d{1,2}:\d{2}(?:\s*(?:am|pm|jst|utc|gmt[^\s]*))?""", RegexOption.IGNORE_CASE)
                    .find(card.text())?.value.orEmpty()
                list.add(
                    ScheduleItem(
                        slug = slug,
                        title = title,
                        url = animePageUrl(slug),
                        coverUrl = extractImage(card),
                        releaseTime = timeText,
                        episodeLabel = timeText.ifBlank { "En emisión" },
                        provider = AnimeProvider.LATANIME
                    )
                )
            }
        }
        val raw = AnimeSchedule(
            provider = AnimeProvider.LATANIME,
            days = daySpecs.map { (k, label) -> ScheduleDay(k, label, buckets[k].orEmpty()) }
        )
        return ScheduleTimeZoneHelper.convertScheduleToTimeZone(raw, targetTimeZone, use24Hour)
    }

    fun parseAnimeDetail(slug: String, html: String): AnimeDetail {
        val cleanSlug = slug.trim().trim('/')
        if (html.isBlank()) {
            return AnimeDetail(
                slug = cleanSlug,
                animeId = "",
                title = formatSlugTitle(cleanSlug),
                coverUrl = "",
                synopsis = "",
                provider = AnimeProvider.LATANIME,
                hasSub = false,
                hasDub = true
            )
        }
        val doc = Jsoup.parse(html, BASE_URL)
        val title = doc.selectFirst("h1, h2")?.text()?.trim()
            ?.takeIf { it.isNotBlank() } ?: formatSlugTitle(cleanSlug)
        val cover = doc.selectFirst("meta[property='og:image']")?.attr("content")?.let(::normalizeUrl)
            ?.takeIf { it.isNotBlank() }
            ?: doc.selectFirst(".serieimgficha img, main img")?.let { extractImage(it) }.orEmpty()
        val synopsis = doc.selectFirst("p.my-2, .sinopsis p, main p")?.text()?.trim().orEmpty()
        val genres = doc.select("a[href*='genero='], a[href*='/genero/']")
            .map { it.text().trim() }
            .filter { it.length in 2..32 }
            .distinctBy { it.lowercase() }

        val targetBase = JkAnimeParser.canonicalAnimeBaseSlug(cleanSlug)
        val episodesByNum = linkedMapOf<Int, EpisodeItem>()
        doc.select("a[href*='/ver/'], a[href*='/episodio-']").forEach { a ->
            if (a.closest("nav, header, footer, aside, .related, #relations") != null) return@forEach
            val (epSlug, epNum) = extractEpisodeFromUrl(a.attr("href")) ?: return@forEach
            val matchesAnime = epSlug.equals(cleanSlug, ignoreCase = true) ||
                (JkAnimeParser.canonicalAnimeBaseSlug(epSlug).equals(targetBase, ignoreCase = true) &&
                    GlobalSearchMatcher.haveSameSeasonOrSeriesIdentity(
                        epSlug.replace('-', ' '),
                        epSlug,
                        cleanSlug.replace('-', ' '),
                        cleanSlug
                    ))
            if (!matchesAnime) return@forEach
            if (!episodesByNum.containsKey(epNum)) {
                episodesByNum[epNum] = EpisodeItem(
                    number = epNum,
                    label = "Episodio $epNum",
                    url = normalizeUrl(a.attr("href")),
                    thumbnailUrl = extractImage(a),
                    provider = AnimeProvider.LATANIME
                )
            }
        }

        val sortedEps = episodesByNum.values.sortedBy { it.number }
        val pageRanges = if (sortedEps.size > 24) {
            val totalPages = ((sortedEps.size - 1) / 24) + 1
            (1..totalPages).map { p ->
                val s = (p - 1) * 24 + 1
                val e = minOf(p * 24, sortedEps.size)
                EpisodePageRange(p, "$s - $e")
            }
        } else emptyList()

        val (hasSub, hasDub) = isDubOrCastellanoFlags(title, cleanSlug, doc.selectFirst("h1, main")?.text().orEmpty())
        val isCast = title.contains("castellano", ignoreCase = true) || cleanSlug.contains("castellano", ignoreCase = true)

        val relations = mutableListOf<AnimeRelation>()
        val seenRel = linkedSetOf(cleanSlug.lowercase())
        doc.select(".related a[href*='/anime/'], #relations a[href*='/anime/']").forEachIndexed { idx, a ->
            val relSlug = extractSlugFromUrl(a.attr("href")) ?: return@forEachIndexed
            if (!seenRel.add(relSlug.lowercase())) return@forEachIndexed
            relations.add(
                AnimeRelation(
                    slug = relSlug,
                    title = a.text().trim().ifBlank { formatSlugTitle(relSlug) },
                    coverUrl = extractImage(a),
                    relationType = "Saga",
                    chronologyOrder = idx + 1,
                    provider = AnimeProvider.LATANIME
                )
            )
        }

        return AnimeDetail(
            slug = cleanSlug,
            animeId = "",
            title = title,
            coverUrl = cover,
            synopsis = synopsis,
            genres = genres,
            episodes = sortedEps,
            pageRanges = pageRanges,
            relations = relations,
            provider = AnimeProvider.LATANIME,
            hasSub = hasSub,
            hasDub = hasDub,
            hasCastellano = isCast
        )
    }

    fun parseEpisodeServers(html: String, episodeUrl: String): List<VideoServer> {
        if (html.isBlank()) return emptyList()
        val doc = Jsoup.parse(html, BASE_URL)
        val servers = mutableListOf<VideoServer>()
        val seen = linkedSetOf<String>()

        fun addServer(name: String, rawUrl: String, audioHint: String = "dub") {
            val trimmed = rawUrl.trim()
            val decoded = when {
                trimmed.startsWith("http://") || trimmed.startsWith("https://") -> trimmed
                trimmed.startsWith("//") -> "https:$trimmed"
                else -> runCatching {
                    String(Base64.getDecoder().decode(trimmed), Charsets.UTF_8).trim()
                }.getOrDefault("")
            }.let(::normalizeUrl)
            if (decoded.isBlank() || !seen.add(decoded.lowercase())) return
            val label = name.ifBlank { inferServerName(decoded) }
            val resolvedAudio = when {
                audioHint.contains("castellano", true) -> "castellano"
                audioHint.contains("sub", true) && !audioHint.contains("latino", true) -> "sub"
                else -> "dub"
            }
            servers.add(
                VideoServer(
                    name = label,
                    rawUrl = trimmed,
                    decodedEmbedUrl = decoded,
                    isInternalJkPlayer = false,
                    audioType = resolvedAudio
                )
            )
        }

        doc.select("ul.cap_repro a.play-video, a[data-player], button[data-player]").forEach { el ->
            val raw = el.attr("data-player").ifBlank { el.attr("data-url") }.trim()
            if (raw.isNotBlank()) {
                val hint = "${el.attr("data-lang")} ${el.text()} $episodeUrl"
                addServer(el.text().trim(), raw, hint)
            }
        }

        doc.select("script:not([src])").forEach { script ->
            val m = Regex("""var\s+servers\s*=\s*(\[.*?]);""", RegexOption.DOT_MATCHES_ALL).find(script.data())
            if (m != null) {
                val arr = runCatching { lenientJson.parseToJsonElement(m.groupValues[1]) as? JsonArray }.getOrNull()
                arr?.forEach { el ->
                    val obj = el as? JsonObject ?: return@forEach
                    val raw = obj["remote"]?.jsonPrimitive?.contentOrNull
                        ?: obj["url"]?.jsonPrimitive?.contentOrNull
                        ?: return@forEach
                    val name = obj["server"]?.jsonPrimitive?.contentOrNull
                        ?: obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    addServer(name, raw, "dub")
                }
            }
        }

        if (servers.isEmpty()) {
            doc.select("iframe[src], iframe[data-src]").forEach { iframe ->
                val src = iframe.attr("src").ifBlank { iframe.attr("data-src") }.trim()
                if (src.isNotBlank()) {
                    addServer(iframe.attr("title"), src, "dub")
                }
            }
        }
        return servers
    }

    fun parseHasNextEpisode(html: String, slug: String, episodeNumber: Int): Boolean? {
        if (html.isBlank()) return null
        val doc = Jsoup.parse(html, BASE_URL)
        val cleanSlug = slug.trim().trim('/')
        val targetBase = JkAnimeParser.canonicalAnimeBaseSlug(cleanSlug)
        val nextNum = episodeNumber + 1
        return doc.select("a[href*='/ver/'], a[href*='/episodio-']").any { a ->
            if (a.closest("nav, header, footer, aside, .related, #relations") != null) return@any false
            val (epSlug, epNum) = extractEpisodeFromUrl(a.attr("href")) ?: return@any false
            val matches = epSlug.equals(cleanSlug, ignoreCase = true) ||
                (JkAnimeParser.canonicalAnimeBaseSlug(epSlug).equals(targetBase, ignoreCase = true) &&
                    GlobalSearchMatcher.haveSameSeasonOrSeriesIdentity(
                        epSlug.replace('-', ' '),
                        epSlug,
                        cleanSlug.replace('-', ' '),
                        cleanSlug
                    ))
            matches && epNum >= nextNum
        }
    }

    private fun inferServerName(url: String): String {
        val l = url.lowercase()
        return when {
            l.contains("wish") -> "StreamWish"
            l.contains("filemoon") -> "Filemoon"
            l.contains("vidhide") -> "VidHide"
            l.contains("mp4upload") -> "Mp4Upload"
            l.contains("voe") -> "VOE"
            l.contains("ok.ru") -> "Ok.ru"
            l.contains("dood") -> "DoodStream"
            else -> "LatAnime"
        }
    }
}
