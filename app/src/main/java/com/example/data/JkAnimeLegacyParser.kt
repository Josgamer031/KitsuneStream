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
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URLDecoder
import java.util.Base64
import java.util.TimeZone

/**
 * Secondary provider parser for jkanime.net (Subtitulado).
 */
object JkAnimeLegacyParser {

    const val BASE_URL = "https://jkanime.net"
    private const val CDN_URL = "https://cdn.jkdesu.com"

    private val lenientJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val NON_ANIME_SLUGS = setOf(
        "directorio", "buscar", "horario", "calendario", "emision", "estrenos",
        "peliculas", "ovas", "onas", "especiales", "genero", "generos", "letra",
        "top", "ajax", "user", "login", "registro", "perfil", "terminos",
        "privacidad", "terminos-y-condiciones", "politica-de-privacidad",
        "dmca", "contacto", "anime", "animes", "cdn-cgi", "assets"
    )

    private val GENERIC_TEXTS = setOf(
        "ver", "ver detalles", "ver detalle", "detalles", "detalle",
        "ver anime", "ver más", "ver mas", "ver todo", "siguiente", "anterior"
    )

    fun looksLikeJkAnimeHtml(html: String): Boolean {
        if (html.isBlank()) return false
        val l = html.lowercase()
        return l.contains("jkanime.net") ||
            l.contains("hero__items") ||
            l.contains("trending__anime") ||
            l.contains("anime__details__") ||
            l.contains("anime__pagination") ||
            l.contains("pagination_episodes") ||
            l.contains("bg-servers") ||
            l.contains("var video") ||
            l.contains("var servers") ||
            l.contains("var animes") ||
            l.contains("var emision") ||
            l.contains("var recientes") ||
            l.contains("var episodios") ||
            l.contains("custom_item2") ||
            l.contains("dir__page") ||
            l.contains("last_animes") ||
            l.contains("class=\"semana\"") ||
            l.contains("class='semana'") ||
            l.contains("class=\"ep-nav\"") ||
            l.contains("class='ep-nav'") ||
            l.contains("episode_page")
    }

    fun looksLikeJkAnimeJson(raw: String): Boolean {
        val t = raw.trim()
        if (!t.startsWith("{")) return false
        return t.contains("\"current_page\"") && t.contains("\"data\"")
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

    fun animePageUrl(slug: String): String = "$BASE_URL/${slug.trim().trim('/')}/"

    fun episodePageUrl(slug: String, epNumber: Int): String =
        "$BASE_URL/${slug.trim().trim('/')}/$epNumber/"

    fun defaultCoverUrl(slug: String): String =
        "$CDN_URL/assets/images/animes/image/${slug.trim().trim('/')}.jpg"

    private fun extractSlugFromJkUrl(rawUrl: String): String? {
        val normalized = normalizeUrl(rawUrl)
        if (normalized.isBlank()) return null
        val path = normalized.substringAfter("://").substringAfter("/", "")
            .substringBefore("?").substringBefore("#").trim('/')
        if (path.isBlank()) return null
        val parts = path.split("/").filter { it.isNotBlank() }
        val candidate = when {
            parts.size == 1 -> parts[0]
            parts.size == 2 && parts[0].equals("anime", true) -> parts[1]
            else -> return null
        }
        val lower = candidate.lowercase()
        if (lower in NON_ANIME_SLUGS || lower.all { it.isDigit() } || lower.contains(".")) return null
        return candidate
    }

    private fun extractEpisodeFromJkUrl(rawUrl: String): Pair<String, Int>? {
        val normalized = normalizeUrl(rawUrl)
        if (normalized.isBlank()) return null
        val path = normalized.substringAfter("://").substringAfter("/", "")
            .substringBefore("?").substringBefore("#").trim('/')
        val parts = path.split("/").filter { it.isNotBlank() }
        if (parts.size == 2) {
            val slug = parts[0]
            val ep = parts[1].toIntOrNull()
            if (slug.lowercase() !in NON_ANIME_SLUGS && ep != null && ep >= 1) {
                return slug to ep
            }
        }
        if (parts.size == 3 && parts[0].equals("anime", true)) {
            val slug = parts[1]
            val ep = Regex("""(?:episodio-)?(\d+)""", RegexOption.IGNORE_CASE)
                .find(parts[2])?.groupValues?.getOrNull(1)?.toIntOrNull()
            if (slug.lowercase() !in NON_ANIME_SLUGS && ep != null && ep >= 1) {
                return slug to ep
            }
        }
        return null
    }

    private fun formatSlugTitle(slug: String): String =
        slug.trim().trim('/').split('-')
            .filter { it.isNotBlank() }
            .joinToString(" ") { w -> w.replaceFirstChar { it.uppercaseChar() } }

    private fun isDecorativeImage(url: String): Boolean {
        val l = url.lowercase()
        return l.isBlank() ||
            l.startsWith("data:") ||
            l.contains("loading.gif") ||
            l.contains("spinner") ||
            l.contains("placeholder")
    }

    fun normalizeJkStatus(raw: String): String {
        val clean = raw.trim()
        if (clean.isBlank()) return ""
        return when (clean.lowercase()) {
            "1", "emision", "emisión", "en emision", "en emisión", "airing", "ongoing" -> "En emisión"
            "2", "0", "finalizado", "finalizada", "finalizados", "concluido", "concluida", "concluidos",
            "terminado", "finished", "completed", "complete" -> "Finalizado"
            "3", "estreno", "proximamente", "próximamente", "upcoming" -> "Próximamente"
            else -> clean
        }
    }

    private fun extractImageFromNode(el: Element): String {
        val candidates = mutableListOf<String>()
        el.select("[data-setbg]").forEach { node ->
            candidates.add(normalizeUrl(node.attr("data-setbg")))
        }
        val selfBg = el.attr("data-setbg")
        if (selfBg.isNotBlank()) candidates.add(normalizeUrl(selfBg))

        val styleBg = Regex("""url\(['"]?([^'")]+)['"]?\)""", RegexOption.IGNORE_CASE)
            .find(el.attr("style"))?.groupValues?.getOrNull(1).orEmpty()
        if (styleBg.isNotBlank()) candidates.add(normalizeUrl(styleBg))
        el.select("[style]").forEach { styled ->
            val bg = Regex("""url\(['"]?([^'")]+)['"]?\)""", RegexOption.IGNORE_CASE)
                .find(styled.attr("style"))?.groupValues?.getOrNull(1).orEmpty()
            if (bg.isNotBlank()) candidates.add(normalizeUrl(bg))
        }

        el.select("img").forEach { img ->
            listOf("data-cfsrc", "data-src", "data-lazy-src", "src").forEach { attr ->
                val raw = img.attr(attr).trim()
                if (raw.isNotBlank()) candidates.add(normalizeUrl(raw))
            }
            listOf("data-srcset", "srcset").forEach { attr ->
                val raw = img.attr(attr).trim().substringBefore(",").trim().substringBefore(" ").trim()
                if (raw.isNotBlank()) candidates.add(normalizeUrl(raw))
            }
        }
        el.select("noscript").forEach { ns ->
            val innerDoc = Jsoup.parseBodyFragment(ns.html())
            innerDoc.select("img").forEach { img ->
                listOf("data-cfsrc", "data-src", "src").forEach { attr ->
                    val raw = img.attr(attr).trim()
                    if (raw.isNotBlank()) candidates.add(normalizeUrl(raw))
                }
            }
        }
        return candidates.firstOrNull { it.isNotBlank() && !isDecorativeImage(it) }.orEmpty()
    }

    fun parseHome(html: String): HomeFeed {
        if (html.isBlank()) return HomeFeed(provider = AnimeProvider.JKANIME)
        val doc = Jsoup.parse(html, BASE_URL)

        val featured = mutableListOf<AnimeSummary>()
        doc.select(".hero__items").forEach { hero ->
            val link = hero.selectFirst("a[href]") ?: return@forEach
            val slug = extractSlugFromJkUrl(link.attr("href")) ?: return@forEach
            if (featured.any { it.slug == slug }) return@forEach
            val title = hero.selectFirst("h2, h3, h4")?.text()?.trim()
                ?.takeIf { it.isNotBlank() } ?: formatSlugTitle(slug)
            val cover = extractImageFromNode(hero).ifBlank { defaultCoverUrl(slug) }
            val type = hero.selectFirst(".label")?.text()?.trim().orEmpty()
            val synopsis = hero.selectFirst("p")?.text()?.trim().orEmpty()
            featured.add(
                AnimeSummary(
                    slug = slug,
                    title = title,
                    url = animePageUrl(slug),
                    coverUrl = cover,
                    type = type,
                    synopsisSnippet = synopsis,
                    provider = AnimeProvider.JKANIME,
                    hasSub = true,
                    hasDub = false,
                    pairedSubSlug = slug
                )
            )
        }

        val latestEpisodes = mutableListOf<LatestEpisode>()
        fun appendLatestEpisode(slug: String, epNum: Int, rawTitle: String, rawEpLabel: String, rawCover: String) {
            if (slug.isBlank() || epNum < 1) return
            if (latestEpisodes.any { it.animeSlug == slug && it.episodeNumber == epNum }) return
            val cleanedTitle = rawTitle.trim()
                .replace(Regex("""\s*[-–·|]?\s*(?:Ep(?:isodio)?|Cap(?:[ií]tulo)?)\.?\s*\d+.*$""", RegexOption.IGNORE_CASE), "")
                .trim()
            val title = cleanedTitle.takeIf { it.isNotBlank() && it.lowercase() !in GENERIC_TEXTS }
                ?: formatSlugTitle(slug)
            val epLabel = rawEpLabel.trim().takeIf { it.isNotBlank() } ?: "Ep. $epNum"
            latestEpisodes.add(
                LatestEpisode(
                    animeSlug = slug,
                    animeTitle = title,
                    episodeNumber = epNum,
                    episodeLabel = epLabel,
                    episodeUrl = episodePageUrl(slug, epNum),
                    coverUrl = rawCover.trim(),
                    provider = AnimeProvider.JKANIME
                )
            )
        }

        doc.select(
            ".trending__anime .anime__item, .anime__item a[href], " +
                ".maximo .custom_item2, .maximo a[href], " +
                ".listadoanime-home a[href], .anime_programing a[href], " +
                "#recientes a[href], .capitulos a[href], .episode__item a[href]"
        ).forEach { node ->
            if (node.closest("nav, header, footer, aside, .popular__product, .hero") != null) return@forEach
            val itemEl = node.closest(
                ".anime__item, .custom_item2, .custom_item, .card, .side-row, .episode__item, .item, article, li, .col-6, .col-md-4, .col-lg-3, .col-lg-2"
            ) ?: if (node.tagName() == "a") node.parent() ?: node else node
            val epAnchor = if (node.tagName() == "a") node else itemEl.selectFirst("a[href]") ?: return@forEach
            val (slug, epNum) = extractEpisodeFromJkUrl(epAnchor.attr("href")) ?: return@forEach
            val headingTitle = itemEl.selectFirst("h5, h4, h3, .anime__item__text a, .card-title, .title, strong")?.text()?.trim().orEmpty()
            val attrTitle = epAnchor.attr("title").trim()
                .ifBlank { epAnchor.selectFirst("img")?.attr("alt")?.trim().orEmpty() }
            val epLabel = itemEl.selectFirst(".ep, .num, .episode, .badge")?.text()?.trim().orEmpty()
            val cover = extractImageFromNode(itemEl)
            appendLatestEpisode(slug, epNum, headingTitle.ifBlank { attrTitle }, epLabel, cover)
        }

        // Fallback HTML scan: any episode link (/<slug>/<ep>/) inside main/section/row containers
        if (latestEpisodes.isEmpty()) {
            doc.select("main a[href], section a[href], .row a[href], #animes a[href]").forEach { epAnchor ->
                if (epAnchor.closest("nav, header, footer, aside, .popular__product, .hero") != null) return@forEach
                val (slug, epNum) = extractEpisodeFromJkUrl(epAnchor.attr("href")) ?: return@forEach
                val container = epAnchor.closest(
                    ".anime__item, .custom_item2, .custom_item, .card, .side-row, .episode__item, .item, article, li, .col-6, .col-md-4, .col-lg-3, .col-lg-2"
                ) ?: epAnchor.parent() ?: epAnchor
                val title = container.selectFirst("h5, h4, h3, .card-title, .title, strong")?.text()?.trim().orEmpty()
                    .ifBlank { epAnchor.attr("title").trim() }
                    .ifBlank { epAnchor.text().trim() }
                    .ifBlank { container.selectFirst("img")?.attr("alt")?.trim().orEmpty() }
                val epLabel = container.selectFirst(".ep, .num, .episode, .badge")?.text()?.trim().orEmpty()
                val cover = extractImageFromNode(container)
                appendLatestEpisode(slug, epNum, title, epLabel, cover)
            }
        }

        val airing = mutableListOf<AnimeSummary>()
        val recentAdded = mutableListOf<AnimeSummary>()

        fun addSummaryTo(target: MutableList<AnimeSummary>, slug: String, title: String, cover: String, type: String = "") {
            if (target.any { it.slug == slug }) return
            target.add(
                AnimeSummary(
                    slug = slug,
                    title = title.takeIf { it.isNotBlank() && it.lowercase() !in GENERIC_TEXTS } ?: formatSlugTitle(slug),
                    url = animePageUrl(slug),
                    coverUrl = cover.ifBlank { defaultCoverUrl(slug) },
                    type = type,
                    provider = AnimeProvider.JKANIME,
                    hasSub = true,
                    hasDub = false,
                    pairedSubSlug = slug
                )
            )
        }

        fun collectCardsFromContainer(container: Element, target: MutableList<AnimeSummary>) {
            val cards = container.select(".anime__item, .side-row, .col-6, .col-md-4, .col-lg-3, .card, .custom_item2")
            val nodes = if (cards.isNotEmpty()) cards else container.select("a[href]")
            nodes.forEach { card ->
                if (card.closest(".popular__product") != null) return@forEach
                val links = if (card.tagName() == "a") listOf(card) else card.select("a[href]")
                val slug = links.firstNotNullOfOrNull {
                    val href = it.attr("href")
                    extractSlugFromJkUrl(href) ?: extractEpisodeFromJkUrl(href)?.first
                } ?: return@forEach
                val headingTitle = card.selectFirst("h5, h4, h3")?.text()?.trim().orEmpty()
                val linkTitle = links.firstOrNull {
                    val t = it.text().trim()
                    t.isNotBlank() && t.lowercase() !in GENERIC_TEXTS
                }?.text()?.trim().orEmpty()
                val title = headingTitle.ifBlank { linkTitle }
                val cover = extractImageFromNode(card)
                addSummaryTo(target, slug, title, cover)
            }
        }

        doc.select(".section-title h4, .section-title h3, .section-title h2, .section-title h5, section h2, section h3, section h4").forEach { heading ->
            val parentSection = heading.closest("section")
            if (parentSection?.hasClass("popular__product") == true || heading.closest(".popular__product, aside") != null) {
                return@forEach
            }
            val titleLower = heading.text().trim().lowercase()
            val container = parentSection ?: heading.closest(".section-title")?.nextElementSibling() ?: heading.nextElementSibling() ?: return@forEach
            when {
                titleLower.contains("emisión") || titleLower.contains("emision") -> {
                    collectCardsFromContainer(container, airing)
                }
                titleLower.contains("reciente") || titleLower.contains("agregado") -> {
                    collectCardsFromContainer(container, recentAdded)
                }
            }
        }

        if (airing.isEmpty()) {
            doc.select("#emision, .emision, .en-emision").forEach { box ->
                collectCardsFromContainer(box, airing)
            }
        }

        doc.select(".last_animes").forEach { lastBox ->
            collectCardsFromContainer(lastBox, recentAdded)
        }

        // Parse embedded script arrays: var emision = [...]; var recientes = [...]; var ultimos / episodios = [...]
        doc.select("script:not([src])").forEach { script ->
            val body = script.data()
            extractNamedArrayFromScript(body, "emision").forEach { obj ->
                val slug = obj.str("slug")
                if (slug.isNotBlank()) {
                    addSummaryTo(
                        airing,
                        slug,
                        obj.str("title", "titulo", "name"),
                        normalizeJkImage(obj.str("image", "imagen", "cover"), slug),
                        obj.str("type", "tipo")
                    )
                }
            }
            extractNamedArrayFromScript(body, "recientes").forEach { obj ->
                val slug = obj.str("slug")
                if (slug.isNotBlank()) {
                    addSummaryTo(
                        recentAdded,
                        slug,
                        obj.str("title", "titulo", "name"),
                        normalizeJkImage(obj.str("image", "imagen", "cover"), slug),
                        obj.str("type", "tipo")
                    )
                }
            }
            listOf("ultimos", "ultimos_episodios", "episodios", "capitulos", "recientes").forEach { varName ->
                extractNamedArrayFromScript(body, varName).forEach { obj ->
                    val rawUrl = obj.str("url", "href", "link")
                    val fromUrl = if (rawUrl.isNotBlank()) extractEpisodeFromJkUrl(rawUrl) else null
                    val slug = obj.str("slug", "anime_slug").ifBlank { fromUrl?.first.orEmpty() }
                    val epNum = obj.str("number", "num", "episodio", "ep", "capitulo", "cap").toIntOrNull()
                        ?: fromUrl?.second
                    if (slug.isNotBlank() && epNum != null && epNum >= 1) {
                        val imgRaw = obj.str("image", "imagen", "cover", "thumb")
                        appendLatestEpisode(
                            slug = slug,
                            epNum = epNum,
                            rawTitle = obj.str("title", "titulo", "name", "anime"),
                            rawEpLabel = "Ep. $epNum",
                            rawCover = if (imgRaw.isBlank()) "" else normalizeJkImage(imgRaw, slug)
                        )
                    }
                }
            }
        }

        val coverBySlug = (featured + airing + recentAdded)
            .filter { it.coverUrl.isNotBlank() }
            .associate { it.slug to it.coverUrl }
        val enrichedEpisodes = latestEpisodes.map { ep ->
            if (ep.coverUrl.isBlank()) {
                ep.copy(coverUrl = coverBySlug[ep.animeSlug].orEmpty().ifBlank { defaultCoverUrl(ep.animeSlug) })
            } else {
                ep
            }
        }

        return HomeFeed(
            featured = featured,
            latestEpisodes = enrichedEpisodes,
            airing = airing,
            recentAdded = recentAdded,
            provider = AnimeProvider.JKANIME
        )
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
                provider = AnimeProvider.JKANIME,
                days = daySpecs.map { ScheduleDay(it.first, it.second, emptyList()) }
            )
        }
        val doc = Jsoup.parse(html, BASE_URL)
        val buckets = daySpecs.associate { it.first to mutableListOf<ScheduleItem>() }
        doc.select(".semana").forEach { block ->
            val heading = block.selectFirst("h3, h2, h4")?.text()?.trim().orEmpty().lowercase()
            val dayKey = when {
                heading.contains("lunes") -> "lunes"
                heading.contains("martes") -> "martes"
                heading.contains("miércoles") || heading.contains("miercoles") -> "miercoles"
                heading.contains("jueves") -> "jueves"
                heading.contains("viernes") -> "viernes"
                heading.contains("sábado") || heading.contains("sabado") -> "sabado"
                heading.contains("domingo") -> "domingo"
                else -> return@forEach
            }
            val list = buckets[dayKey] ?: return@forEach
            block.select(".box, .anime__item, article, li").forEach { card ->
                val a = card.selectFirst("a[href]") ?: return@forEach
                val slug = extractSlugFromJkUrl(a.attr("href")) ?: return@forEach
                if (list.any { it.slug == slug }) return@forEach
                val title = card.selectFirst("h5, h4, h3")?.text()?.trim()
                    ?.takeIf { it.isNotBlank() } ?: formatSlugTitle(slug)
                val cover = extractImageFromNode(card).ifBlank { defaultCoverUrl(slug) }
                val hora = card.selectFirst(".hora, time, span.time")?.text()?.trim().orEmpty()
                list.add(
                    ScheduleItem(
                        slug = slug,
                        title = title,
                        url = animePageUrl(slug),
                        coverUrl = cover,
                        releaseTime = hora,
                        episodeLabel = hora.ifBlank { "En emisión" },
                        provider = AnimeProvider.JKANIME
                    )
                )
            }
        }
        val raw = AnimeSchedule(
            provider = AnimeProvider.JKANIME,
            days = daySpecs.map { (k, label) -> ScheduleDay(k, label, buckets[k].orEmpty()) }
        )
        val hasTz = ScheduleTimeZoneHelper.detectPageSourceTimeZone(html) != null
        return if (hasTz) {
            ScheduleTimeZoneHelper.convertScheduleToTimeZone(raw, targetTimeZone, use24Hour)
        } else {
            raw
        }
    }

    fun parseDirectoryOrSearch(htmlOrJson: String, currentPage: Int): DirectoryPage {
        val trimmed = htmlOrJson.trim()
        if (trimmed.isBlank()) return DirectoryPage(emptyList(), currentPage, hasNextPage = false)

        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            return parseLaravelSearchJson(trimmed, currentPage)
        }

        val doc = Jsoup.parse(trimmed, BASE_URL)
        val docTitleLower = doc.title().lowercase()
        val h1Lower = doc.selectFirst("h1")?.text().orEmpty().lowercase()
        if (docTitleLower.contains("404") || h1Lower.contains("404") || h1Lower.contains("error 404")) {
            return DirectoryPage(emptyList(), currentPage, hasNextPage = false)
        }

        val items = mutableListOf<AnimeSummary>()
        val seen = linkedSetOf<String>()

        fun addSummary(summary: AnimeSummary) {
            if (summary.slug.lowercase() !in NON_ANIME_SLUGS && seen.add(summary.slug)) {
                items.add(summary)
            }
        }

        // 1. Embedded <script> var animes / emision / ovas / especiales = [...]; var meta = ...
        var scriptHasNext = false
        doc.select("script:not([src])").forEach { script ->
            val body = script.data()
            listOf("animes", "emision", "ovas", "especiales", "finalizados", "concluidos").forEach { varName ->
                extractNamedArrayFromScript(body, varName).forEach { obj ->
                    val slug = obj.str("slug").ifBlank {
                        val rawUrl = obj.str("url", "href", "link")
                        extractSlugFromJkUrl(rawUrl) ?: extractEpisodeFromJkUrl(rawUrl)?.first.orEmpty()
                    }
                    if (slug.isNotBlank()) {
                        addSummary(
                            AnimeSummary(
                                slug = slug,
                                title = obj.str("title", "titulo", "name").ifBlank { formatSlugTitle(slug) },
                                url = animePageUrl(slug),
                                coverUrl = normalizeJkImage(obj.str("image", "imagen", "cover"), slug),
                                type = obj.str("type", "tipo"),
                                status = normalizeJkStatus(obj.str("status", "estado")),
                                provider = AnimeProvider.JKANIME,
                                hasSub = true,
                                hasDub = false,
                                pairedSubSlug = slug
                            )
                        )
                    }
                }
            }
            val metaMatch = Regex("""(?:var|let|const)\s+meta\s*=\s*(\{[^;]+\})""").find(body)
            if (metaMatch != null) {
                val metaObj = runCatching { lenientJson.parseToJsonElement(metaMatch.groupValues[1]).jsonObject }.getOrNull()
                val cur = metaObj?.get("current_page")?.jsonPrimitive?.intOrNull ?: currentPage
                val last = metaObj?.get("last_page")?.jsonPrimitive?.intOrNull ?: cur
                if (last > cur) scriptHasNext = true
            }
        }

        // 2. .custom_item2 & .dir__page .card & .anime__item & .search-item (strictly excluding nav/header/footer/aside)
        val selectors = listOf(
            ".custom_item2",
            ".custom_item",
            ".dir__page .card",
            ".page_directorio .card",
            ".directorio .card",
            "#directorio .card",
            "#animes .card",
            ".listadoanime .anime__item",
            ".anime__list .anime__item",
            ".listadoanime .card",
            ".anime__page__content .anime__item",
            ".row .anime__item",
            ".anime__item",
            ".search-item",
            ".col-lg-2 .card, .col-md-4 .card, .col-6 .card",
            "main .card"
        )
        for (sel in selectors) {
            doc.select(sel).forEach { card ->
                if (card.closest("nav, header, footer, aside, .anime__sidebar__view, .popular__product") != null) return@forEach
                val anchor = card.selectFirst("a[href]") ?: return@forEach
                val href = anchor.attr("href")
                val slug = extractSlugFromJkUrl(href) ?: extractEpisodeFromJkUrl(href)?.first ?: return@forEach
                val title = card.selectFirst("h5, h4, h3, .card-title")?.text()?.trim()
                    ?.takeIf { it.isNotBlank() && it.lowercase() !in GENERIC_TEXTS }
                    ?: anchor.attr("title").trim().takeIf { it.isNotBlank() && it.lowercase() !in GENERIC_TEXTS }
                    ?: anchor.text().trim().takeIf { it.isNotBlank() && it.lowercase() !in GENERIC_TEXTS }
                    ?: formatSlugTitle(slug)
                val cover = extractImageFromNode(card).ifBlank { defaultCoverUrl(slug) }
                val epBadge = card.selectFirst("li.ep, .ep")?.text()?.trim().orEmpty()
                val type = card.selectFirst("li.type, .type")?.text()?.trim().orEmpty()
                val badgeSpan = card.selectFirst("span.badge")?.text()?.trim().orEmpty()
                val rawStatus = card.selectFirst("li.status, li.estado, .status, .estado")?.text()?.trim()
                    ?.ifBlank { badgeSpan }.orEmpty().ifBlank { badgeSpan }
                    .ifBlank {
                        if (epBadge.contains("emision", true) || epBadge.contains("finaliz", true) || epBadge.contains("conclu", true)) epBadge else ""
                    }

                addSummary(
                    AnimeSummary(
                        slug = slug,
                        title = title,
                        url = animePageUrl(slug),
                        coverUrl = cover,
                        type = type.ifBlank { badgeSpan },
                        status = normalizeJkStatus(rawStatus),
                        episodeBadge = epBadge,
                        provider = AnimeProvider.JKANIME,
                        hasSub = true,
                        hasDub = false,
                        pairedSubSlug = slug
                    )
                )
            }
        }

        if (items.isEmpty()) {
            val container = doc.selectFirst("#animes, .dir__page, .anime__page__content, main, body") ?: doc
            container.select("a[href]").forEach { anchor ->
                if (anchor.closest("nav, header, footer, aside, .popular__product") != null) return@forEach
                val href = anchor.attr("href")
                val slug = extractSlugFromJkUrl(href) ?: extractEpisodeFromJkUrl(href)?.first ?: return@forEach
                val title = anchor.attr("title").trim()
                    .ifBlank { anchor.text().trim() }
                    .takeIf { it.isNotBlank() && it.lowercase() !in GENERIC_TEXTS }
                    ?: formatSlugTitle(slug)
                addSummary(
                    AnimeSummary(
                        slug = slug,
                        title = title,
                        url = animePageUrl(slug),
                        coverUrl = extractImageFromNode(anchor).ifBlank { defaultCoverUrl(slug) },
                        provider = AnimeProvider.JKANIME,
                        hasSub = true,
                        hasDub = false,
                        pairedSubSlug = slug
                    )
                )
            }
        }

        val hasNextHtml = doc.selectFirst("a[rel='next'], a.next, li.next a") != null ||
            doc.select("a.page-link, .pagination a").any { a ->
                val h = a.attr("href")
                h.contains("page=${currentPage + 1}") ||
                    h.contains("p=${currentPage + 1}") ||
                    h.trimEnd('/').endsWith("/${currentPage + 1}") ||
                    a.text().trim() == "${currentPage + 1}"
            }

        return DirectoryPage(
            items = items,
            currentPage = currentPage,
            hasNextPage = scriptHasNext || hasNextHtml
        )
    }

    private fun parseLaravelSearchJson(raw: String, currentPage: Int): DirectoryPage {
        val root = runCatching { lenientJson.parseToJsonElement(raw) }.getOrNull()
            ?: return DirectoryPage(emptyList(), currentPage, false)
        val obj = root as? JsonObject
        val arr: JsonArray? = when {
            root is JsonArray -> root
            obj != null -> obj["data"] as? JsonArray ?: obj["animes"] as? JsonArray
            else -> null
        }
        val items = mutableListOf<AnimeSummary>()
        arr?.forEach { el ->
            val itemObj = el as? JsonObject ?: return@forEach
            val slug = itemObj.str("slug").trim().trim('/')
            if (slug.isBlank() || slug.lowercase() in NON_ANIME_SLUGS) return@forEach
            val imgRaw = itemObj.str("image", "imagen", "cover")
            val cover = if (imgRaw.isBlank()) "" else normalizeJkImage(imgRaw, slug)
            items.add(
                AnimeSummary(
                    slug = slug,
                    title = itemObj.str("title", "titulo", "name").ifBlank { formatSlugTitle(slug) },
                    url = animePageUrl(slug),
                    coverUrl = cover,
                    type = itemObj.str("type", "tipo"),
                    status = normalizeJkStatus(itemObj.str("status", "estado")),
                    provider = AnimeProvider.JKANIME,
                    hasSub = true,
                    hasDub = false,
                    pairedSubSlug = slug
                )
            )
        }
        val last = obj?.get("last_page")?.jsonPrimitive?.intOrNull ?: currentPage
        val cur = obj?.get("current_page")?.jsonPrimitive?.intOrNull ?: currentPage
        return DirectoryPage(
            items = items,
            currentPage = cur,
            hasNextPage = last > cur
        )
    }

    fun parseAnimeDetail(slug: String, html: String): AnimeDetail {
        val cleanSlug = slug.trim().trim('/')
        if (html.isBlank()) {
            return AnimeDetail(
                slug = cleanSlug,
                animeId = "",
                title = formatSlugTitle(cleanSlug),
                coverUrl = defaultCoverUrl(cleanSlug),
                synopsis = "",
                provider = AnimeProvider.JKANIME,
                hasSub = true,
                hasDub = false
            )
        }
        val doc = Jsoup.parse(html, BASE_URL)

        val title = doc.selectFirst(".anime__details__title h3, h1")?.text()?.trim()
            ?.takeIf { it.isNotBlank() } ?: formatSlugTitle(cleanSlug)
        val altTitle = doc.selectFirst(".anime__details__title span")?.text()?.trim().orEmpty()
        val picEl = doc.selectFirst(".anime__details__pic")
        val coverUrl = picEl?.let { extractImageFromNode(it) }?.ifBlank { null }
            ?: doc.selectFirst("meta[property='og:image']")?.attr("content")?.let(::normalizeUrl)?.ifBlank { null }
            ?: defaultCoverUrl(cleanSlug)
        val synopsis = doc.selectFirst(".anime__details__text p")?.text()?.trim().orEmpty()

        var type = ""
        var status = ""
        var totalEpText = ""
        val genres = mutableListOf<String>()
        val relations = mutableListOf<AnimeRelation>()
        val seenRelSlugs = linkedSetOf(cleanSlug.lowercase())

        doc.select(".anime__details__widget li").forEach { li ->
            val fullText = li.text().trim()
            val labelLower = fullText.substringBefore(":").trim().lowercase()
            val valText = fullText.substringAfter(":", "").trim()
            when {
                labelLower.contains("tipo") -> type = valText
                labelLower.contains("estado") -> status = valText
                labelLower.contains("episodios") -> totalEpText = valText
                labelLower.contains("genero") || labelLower.contains("género") -> {
                    li.select("a").forEach { g ->
                        val gt = g.text().trim()
                        if (gt.isNotBlank() && genres.none { it.equals(gt, ignoreCase = true) }) {
                            genres.add(gt)
                        }
                    }
                }
                labelLower.contains("precuela") ||
                    labelLower.contains("secuela") ||
                    labelLower.contains("spin-off") ||
                    labelLower.contains("spinoff") -> {
                    val relType = when {
                        labelLower.contains("precuela") -> "Precuela"
                        labelLower.contains("secuela") -> "Secuela"
                        else -> "Spin-off"
                    }
                    li.select("a[href]").forEachIndexed { idx, a ->
                        val relSlug = extractSlugFromJkUrl(a.attr("href")) ?: return@forEachIndexed
                        if (!seenRelSlugs.add(relSlug.lowercase())) return@forEachIndexed
                        relations.add(
                            AnimeRelation(
                                slug = relSlug,
                                title = a.text().trim().ifBlank { formatSlugTitle(relSlug) },
                                coverUrl = defaultCoverUrl(relSlug),
                                relationType = relType,
                                chronologyOrder = idx + 1,
                                provider = AnimeProvider.JKANIME
                            )
                        )
                    }
                }
            }
        }

        // Section.related cards (skip current anime and non-anime links, enrich cover/pelicula type if already added)
        doc.select("section.related .card, .related .card").forEachIndexed { idx, card ->
            val a = card.selectFirst("a[href]") ?: return@forEachIndexed
            val relSlug = extractSlugFromJkUrl(a.attr("href")) ?: return@forEachIndexed
            if (relSlug.equals(cleanSlug, ignoreCase = true)) return@forEachIndexed
            val cardCover = extractImageFromNode(card).ifBlank { defaultCoverUrl(relSlug) }
            val existingIdx = relations.indexOfFirst { it.slug.equals(relSlug, ignoreCase = true) }
            if (existingIdx >= 0) {
                if (cardCover.isNotBlank()) {
                    relations[existingIdx] = relations[existingIdx].copy(coverUrl = cardCover)
                }
                return@forEachIndexed
            }
            if (!seenRelSlugs.add(relSlug.lowercase())) return@forEachIndexed
            val badge = card.selectFirst(".badge")?.text()?.trim().orEmpty().ifBlank { "Relacionado" }
            val relTitle = card.selectFirst("h5, h4, h3")?.text()?.trim()
                ?.takeIf { it.isNotBlank() } ?: formatSlugTitle(relSlug)
            relations.add(
                AnimeRelation(
                    slug = relSlug,
                    title = relTitle,
                    coverUrl = cardCover,
                    relationType = badge,
                    chronologyOrder = relations.size + idx + 1,
                    provider = AnimeProvider.JKANIME
                )
            )
        }

        // Extract numeric animeId (from data-anime-id, pagination_episodes/{id}, or pagination('id', n))
        val numericAttrId = doc.selectFirst("[data-anime-id]")?.attr("data-anime-id")?.trim()
            ?.takeIf { it.all(Char::isDigit) && it.isNotBlank() }
        val rawHtml = html
        val scriptAjaxId = Regex("""pagination_episodes/(\d+)""").find(rawHtml)?.groupValues?.get(1)
        val onclickId = Regex("""pagination\(\s*['"](\d+)['"]""").find(rawHtml)?.groupValues?.get(1)
        val animeId = numericAttrId ?: scriptAjaxId ?: onclickId ?: ""

        // Extract page ranges and sort ascending by page index
        val pageRanges = doc.select(".anime__pagination a.numbers, #episode_page a")
            .mapIndexedNotNull { idx, a ->
                val label = a.text().trim()
                val hrefPage = Regex("""#pag(?:ina)?(\d+)|#p(\d+)""", RegexOption.IGNORE_CASE)
                    .find(a.attr("href"))
                    ?.let { m -> (m.groupValues[1].ifBlank { m.groupValues[2] }).toIntOrNull() }
                val onclickPage = Regex("""pagination\([^,]+,\s*(\d+)\)""")
                    .find(a.attr("onclick"))?.groupValues?.get(1)?.toIntOrNull()
                val pageNum = onclickPage ?: hrefPage ?: (idx + 1)
                if (label.isNotBlank()) EpisodePageRange(page = pageNum, label = label) else null
            }
            .distinctBy { it.page }
            .sortedBy { it.page }

        val episodesByNum = linkedMapOf<Int, EpisodeItem>()
        // Embedded var episodios = [...]
        doc.select("script:not([src])").forEach { script ->
            extractNamedArrayFromScript(script.data(), "episodios").forEach { obj ->
                val epNum = obj["number"]?.jsonPrimitive?.intOrNull ?: return@forEach
                if (!episodesByNum.containsKey(epNum)) {
                    val epImg = obj.str("image", "imagen").let(::normalizeUrl)
                    episodesByNum[epNum] = EpisodeItem(
                        number = epNum,
                        label = obj.str("title", "titulo").ifBlank { "Episodio $epNum" },
                        url = episodePageUrl(cleanSlug, epNum),
                        thumbnailUrl = epImg,
                        provider = AnimeProvider.JKANIME
                    )
                }
            }
        }
        // Direct episode anchors on page (strictly matching cleanSlug & excluding nav/aside/related)
        doc.select("a[href]").forEach { a ->
            if (a.closest("nav, header, footer, aside, section.related, .related") != null) return@forEach
            val (epSlug, epNum) = extractEpisodeFromJkUrl(a.attr("href")) ?: return@forEach
            if (!epSlug.equals(cleanSlug, ignoreCase = true)) return@forEach
            if (!episodesByNum.containsKey(epNum)) {
                episodesByNum[epNum] = EpisodeItem(
                    number = epNum,
                    label = "Episodio $epNum",
                    url = episodePageUrl(cleanSlug, epNum),
                    thumbnailUrl = extractImageFromNode(a),
                    provider = AnimeProvider.JKANIME
                )
            }
        }

        return AnimeDetail(
            slug = cleanSlug,
            animeId = animeId,
            title = title,
            alternativeTitle = altTitle,
            coverUrl = coverUrl,
            synopsis = synopsis,
            status = status,
            type = type,
            totalEpisodesText = totalEpText,
            genres = genres,
            episodes = episodesByNum.values.sortedBy { it.number },
            pageRanges = pageRanges,
            relations = relations,
            provider = AnimeProvider.JKANIME,
            hasSub = true,
            hasDub = false
        )
    }

    fun parseEpisodesPageResult(slug: String, responseBody: String): JkAnimeParser.EpisodePageResult {
        val cleanSlug = slug.trim().trim('/')
        val trimmed = responseBody.trim()
        if (trimmed.isBlank()) return JkAnimeParser.EpisodePageResult(emptyList())

        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            val root = runCatching { lenientJson.parseToJsonElement(trimmed) }.getOrNull()
                ?: return JkAnimeParser.EpisodePageResult(emptyList())
            val obj = root as? JsonObject
            val arr = when {
                root is JsonArray -> root
                obj != null -> obj["data"] as? JsonArray
                else -> null
            }
            val episodes = arr.orEmpty().mapNotNull { el ->
                val epObj = el as? JsonObject ?: return@mapNotNull null
                val num = epObj["number"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
                val label = epObj.str("title").ifBlank { "Episodio $num" }
                val img = normalizeUrl(epObj.str("image"))
                EpisodeItem(
                    number = num,
                    label = label,
                    url = episodePageUrl(cleanSlug, num),
                    thumbnailUrl = img,
                    provider = AnimeProvider.JKANIME
                )
            }.sortedBy { it.number }
            val current = obj?.get("current_page")?.jsonPrimitive?.intOrNull ?: 1
            val last = obj?.get("last_page")?.jsonPrimitive?.intOrNull
            return JkAnimeParser.EpisodePageResult(
                episodes = episodes,
                hasNextPage = last != null && current < last,
                lastPage = last
            )
        }

        val doc = Jsoup.parse(trimmed, BASE_URL)
        val eps = doc.select("a[href]").mapNotNull { a ->
            val (epSlug, num) = extractEpisodeFromJkUrl(a.attr("href")) ?: return@mapNotNull null
            if (!epSlug.equals(cleanSlug, ignoreCase = true)) return@mapNotNull null
            EpisodeItem(
                number = num,
                label = "Episodio $num",
                url = episodePageUrl(cleanSlug, num),
                thumbnailUrl = extractImageFromNode(a),
                provider = AnimeProvider.JKANIME
            )
        }.distinctBy { it.number }.sortedBy { it.number }
        return JkAnimeParser.EpisodePageResult(episodes = eps, hasNextPage = false)
    }

    fun parseEpisodeServers(html: String, episodeUrl: String): List<VideoServer> {
        if (html.isBlank()) return emptyList()
        val doc = Jsoup.parse(html, BASE_URL)
        val buttonNames = doc.select(".bg-servers .btn-server, .bg-servers a")
            .map { it.text().trim() }
            .filter { it.isNotBlank() }

        val servers = mutableListOf<VideoServer>()
        val seenUrls = linkedSetOf<String>()

        fun add(name: String, rawUrl: String, internal: Boolean) {
            val decoded = decodeJkEmbed(rawUrl)
            if (decoded.isBlank() || !seenUrls.add(decoded.lowercase())) return
            servers.add(
                VideoServer(
                    name = name.ifBlank { inferName(decoded) },
                    rawUrl = rawUrl,
                    decodedEmbedUrl = decoded,
                    isInternalJkPlayer = internal,
                    audioType = "sub"
                )
            )
        }

        doc.select("script:not([src])").forEach { script ->
            val body = script.data()
            // video[i] = '<iframe src="..."></iframe>';
            Regex("""video\[(\d+)\]\s*=\s*['"](.*?)['"]\s*;""", RegexOption.DOT_MATCHES_ALL)
                .findAll(body)
                .forEach { m ->
                    val idx = m.groupValues[1].toIntOrNull() ?: 0
                    val innerHtml = m.groupValues[2].replace("\\/", "/")
                    val src = Regex("""src\s*=\s*['"]([^'"]+)['"]""", RegexOption.IGNORE_CASE)
                        .find(innerHtml)?.groupValues?.get(1).orEmpty()
                    if (src.isNotBlank()) {
                        val isInternal = src.contains("um.php") || src.contains("um2.php") || src.contains("jkplayer")
                        add(buttonNames.getOrNull(idx).orEmpty(), src, isInternal)
                    }
                }

            // var servers = [{ "remote": "...", "server": "..." }]
            val serversMatch = Regex("""var\s+servers\s*=\s*(\[.*?]);""", RegexOption.DOT_MATCHES_ALL).find(body)
            if (serversMatch != null) {
                val arr = runCatching { lenientJson.parseToJsonElement(serversMatch.groupValues[1]).jsonArray }.getOrNull()
                arr?.forEach { el ->
                    val obj = el as? JsonObject ?: return@forEach
                    val remote = obj.str("remote", "url", "embed")
                    val name = obj.str("server", "name")
                    if (remote.isNotBlank()) {
                        add(name, remote, internal = false)
                    }
                }
            }
        }

        if (servers.isEmpty()) {
            doc.select("iframe[src], iframe[data-src]").forEach { iframe ->
                val src = iframe.attr("src").ifBlank { iframe.attr("data-src") }.trim()
                if (src.isNotBlank()) {
                    add(iframe.attr("title"), src, internal = src.contains("um.php"))
                }
            }
        }
        return servers
    }

    fun parseHasNextEpisode(html: String, slug: String, episodeNumber: Int): Boolean? {
        if (html.isBlank()) return null
        val doc = Jsoup.parse(html, BASE_URL)
        val cleanSlug = slug.trim().trim('/')
        val nextNum = episodeNumber + 1
        val navLinks = doc.select(".ep-nav a[href], a[rel='next'], main a[href]")
        val hasExactNext = navLinks.any { a ->
            val (epSlug, epNum) = extractEpisodeFromJkUrl(a.attr("href")) ?: return@any false
            epSlug.equals(cleanSlug, ignoreCase = true) && epNum >= nextNum
        }
        if (hasExactNext) return true
        val textNext = doc.select(".ep-nav a[href]").any { a ->
            val t = a.text().lowercase()
            (t.contains("siguiente") || t.contains("next")) &&
                extractEpisodeFromJkUrl(a.attr("href"))?.first?.equals(cleanSlug, ignoreCase = true) == true
        }
        return textNext
    }

    private fun decodeJkEmbed(rawUrl: String): String {
        val clean = normalizeUrl(rawUrl.replace("\\/", "/"))
        if (clean.isBlank()) return ""
        // Handle jkanime.net/c4.php?u=<base64>&s=streamwish
        if (clean.contains("c4.php", ignoreCase = true)) {
            val uParam = Regex("""[?&]u=([^&]+)""").find(clean)?.groupValues?.get(1).orEmpty()
            if (uParam.isNotBlank()) {
                val urlDecoded = runCatching { URLDecoder.decode(uParam, "UTF-8") }.getOrDefault(uParam)
                val b64Decoded = runCatching {
                    String(Base64.getDecoder().decode(urlDecoded), Charsets.UTF_8).trim()
                }.getOrDefault("")
                if (b64Decoded.startsWith("http://") || b64Decoded.startsWith("https://")) {
                    return b64Decoded
                }
            }
        }
        return clean
    }

    private fun inferName(url: String): String {
        val l = url.lowercase()
        return when {
            l.contains("um.php") || l.contains("um2.php") -> "Desu"
            l.contains("wish") -> "StreamWish"
            l.contains("filemoon") -> "Filemoon"
            l.contains("vidhide") -> "VidHide"
            l.contains("mp4upload") -> "Mp4Upload"
            l.contains("voe") -> "VOE"
            l.contains("ok.ru") -> "Ok.ru"
            else -> "JKAnime"
        }
    }

    private fun normalizeJkImage(raw: String, slug: String): String {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return defaultCoverUrl(slug)
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://") || trimmed.startsWith("//") || trimmed.startsWith("/")) {
            return normalizeUrl(trimmed)
        }
        return "$CDN_URL/assets/images/animes/image/$trimmed"
    }

    private fun extractNamedArrayFromScript(body: String, varName: String): List<JsonObject> {
        val assignRegex = Regex("""(?:(?:var|let|const)\s+|window\.)$varName\s*=\s*""")
        val match = assignRegex.find(body) ?: return emptyList()
        var start = match.range.last + 1
        while (start < body.length && body[start].isWhitespace()) start++
        if (start >= body.length) return emptyList()
        val openChar = body[start]
        val closeChar = when (openChar) {
            '[' -> ']'
            '{' -> '}'
            else -> return emptyList()
        }
        var depth = 0
        var inString = false
        var stringQuote = '\u0000'
        var escaped = false
        var end = -1
        for (i in start until body.length) {
            val c = body[i]
            if (escaped) {
                escaped = false
                continue
            }
            if (inString) {
                if (c == '\\') {
                    escaped = true
                } else if (c == stringQuote) {
                    inString = false
                }
                continue
            }
            if (c == '"' || c == '\'') {
                inString = true
                stringQuote = c
                continue
            }
            if (c == openChar) {
                depth++
            } else if (c == closeChar) {
                depth--
                if (depth == 0) {
                    end = i
                    break
                }
            }
        }
        if (end <= start) return emptyList()
        val jsonSlice = body.substring(start, end + 1)
        val parsed = runCatching { lenientJson.parseToJsonElement(jsonSlice) }.getOrNull() ?: return emptyList()
        val arr = when (parsed) {
            is JsonArray -> parsed
            is JsonObject -> parsed["data"] as? JsonArray ?: parsed["animes"] as? JsonArray
            else -> null
        } ?: return emptyList()
        return arr.mapNotNull { it as? JsonObject }
    }

    private fun JsonObject.str(vararg keys: String): String {
        for (k in keys) {
            val v = this[k]?.jsonPrimitive?.contentOrNull?.trim()
            if (!v.isNullOrBlank()) return v
        }
        return ""
    }
}
