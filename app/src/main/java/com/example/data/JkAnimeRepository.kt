package com.example.data

import android.content.Context
import com.example.ads.EpisodeAdCadence
import com.example.ads.EpisodeAdCadenceResult
import com.example.model.AnimeDetail
import com.example.model.AnimeNewsArticle
import com.example.model.AnimeNewsDetail
import com.example.model.AnimeNewsPage
import com.example.model.AnimeProvider
import com.example.model.AnimeRelation
import com.example.model.AnimeSchedule
import com.example.model.AnimeSummary
import com.example.model.AppColorTheme
import com.example.model.CloudSyncState
import com.example.model.CustomAnimeCollection
import com.example.model.DirectoryFilter
import com.example.model.DirectoryPage
import com.example.model.EpisodeItem
import com.example.model.EpisodePageRange
import com.example.model.FavoriteAnime
import com.example.model.GlobalSearchPage
import com.example.model.HomeFeed
import com.example.model.HomeSupplementarySections
import com.example.model.KitsuneJson
import com.example.model.NewsCategory
import com.example.model.ResolvedVideo
import com.example.model.ScheduleDay
import com.example.model.ScheduleItem
import com.example.model.UserPreferences
import com.example.model.UserProfile
import com.example.model.VideoServer
import com.example.model.WatchHistoryEntry
import com.example.model.WatchStatus
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import com.example.widget.WidgetSnapshotStore
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import org.jsoup.Jsoup
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

class JkAnimeRepository(context: Context? = null) {

    val httpClient = JkAnimeHttpClient()
    val cloudflareBridge = CloudflareWebBridge(httpClient).also { bridge ->
        httpClient.webFetchHandler = { url, referer ->
            bridge.fetchAutomatically(url, referer)
        }
        httpClient.webRenderedHandler = { url, referer, hasRenderedContent ->
            bridge.fetchRenderedPageHtml(url, referer, hasRenderedContent)
        }
        httpClient.webSniffHandler = { url, referer ->
            bridge.sniffDirectMediaUrl(url, referer)
        }
    }
    private val streamResolver = VideoStreamResolver(httpClient)
    private val appContext = context?.applicationContext
    private val repositoryScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val historyStore = appContext?.let { WatchHistoryStore(it) }
    private val favoritesStore = appContext?.let { FavoritesStore(it) }
    private val profileStore = appContext?.let { ProfileStore(it) }
    private val collectionsStore = appContext?.let { CustomCollectionsStore(it) }
    private val preferencesStore = appContext?.let { UserPreferencesStore(it) }
    private val episodeDownloadStore = appContext?.let { com.example.downloads.EpisodeDownloadStore(it) }
    val offlineDownloadManager = appContext?.let { ctx ->
        episodeDownloadStore?.let { store ->
            com.example.downloads.OfflineDownloadManager(
                context = ctx,
                okHttpClient = httpClient.okHttpClient,
                store = store,
                streamResolver = { slug, episodeNum, provider, epUrl, excludedServerKeys, audioMode ->
                    resolveEpisodeStream(slug, episodeNum, provider, epUrl, excludedServerKeys, audioMode)
                }
            )
        }
    }

    init {
        if (preferencesStore != null && offlineDownloadManager != null) {
            repositoryScope.launch {
                preferencesStore.preferencesFlow
                    .map { it.downloadsWifiOnly }
                    .distinctUntilChanged()
                    .collect { wifiOnly ->
                        offlineDownloadManager.setWifiOnly(wifiOnly)
                    }
            }
        }
    }

    fun requireAppContext(): Context =
        appContext ?: throw IllegalStateException("App context is unavailable")

    fun createCommunityRepository(): com.example.community.CommunityRepository? = appContext?.let { ctx ->
        runCatching {
            if (FirebaseApp.getApps(ctx).isNotEmpty() || FirebaseApp.initializeApp(ctx) != null) {
                com.example.community.CommunityRepository(ctx)
            } else {
                null
            }
        }.getOrNull()
    }

    suspend fun resolveEpisodeStream(
        slug: String,
        episodeNumber: Int,
        provider: AnimeProvider,
        episodeUrl: String = "",
        excludedServerKeys: Set<String> = emptySet(),
        audioMode: String = ""
    ): Result<ResolvedVideo> = runCatching {
        val info = getEpisodePlaybackInfo(slug, episodeNumber, provider, episodeUrl).getOrThrow()
        val epUrl = info.resolvedEpisodeUrl.ifBlank {
            resolveEpisodeUrl(slug, episodeNumber, provider, episodeUrl)
        }
        val requestedAudio = com.example.model.OfflineEpisodeDownload.normalizeAudioType(audioMode)
        val audioFilteredServers = if (requestedAudio.isNotBlank()) {
            val exactMatches = info.servers.filter { it.audioType.equals(requestedAudio, ignoreCase = true) }
            if (exactMatches.isNotEmpty()) {
                exactMatches
            } else {
                val hasAnyTagged = info.servers.any {
                    it.audioType.trim().lowercase() in setOf("sub", "dub", "castellano")
                }
                if (hasAnyTagged) {
                    val label = when (requestedAudio) {
                        "dub" -> "doblado latino"
                        "castellano" -> "castellano"
                        else -> "subtitulado"
                    }
                    throw IllegalStateException("El episodio $episodeNumber no tiene servidores disponibles en $label.")
                }
                info.servers
            }
        } else {
            info.servers
        }
        val candidates = prioritizeDownloadServers(audioFilteredServers, provider)
            .filter { it.decodedEmbedUrl.isNotBlank() || it.rawUrl.isNotBlank() }
            .filter { server ->
                if (excludedServerKeys.isEmpty()) return@filter true
                val name = server.name.trim().lowercase()
                val embed = (server.decodedEmbedUrl.ifBlank { server.rawUrl }).trim().lowercase()
                excludedServerKeys.none { key ->
                    key.startsWith("$name|$embed|") || (embed.isNotBlank() && key.contains("|$embed|"))
                }
            }
        if (candidates.isEmpty()) {
            throw IllegalStateException("No hay servidores descargables disponibles para este episodio.")
        }

        // Phase 1: fast static HTTP extraction across prioritized servers
        for (server in candidates) {
            val resolved = runCatching {
                withTimeoutOrNull(8_500L) {
                    streamResolver.resolve(
                        server = server,
                        episodePageUrl = epUrl,
                        providerBaseUrl = provider.baseUrl,
                        allowWebSniff = false,
                        forceWebSniff = false
                    )
                }
            }.getOrNull()
            if (resolved != null && resolved.isDirectStream && !resolved.streamUrl.isNullOrBlank()) {
                val host = com.example.downloads.OfflineMediaEngine.extractHost(resolved.streamUrl).orEmpty()
                val candidateKey = "${resolved.serverName.trim().lowercase()}|${resolved.embedUrl.trim().lowercase()}|$host"
                if (candidateKey !in excludedServerKeys) {
                    return@runCatching resolved
                }
            }
        }

        // Phase 2: fallback live WebView stream sniffer across top candidates
        for (server in candidates.take(4)) {
            val resolved = runCatching {
                withTimeoutOrNull(14_000L) {
                    streamResolver.resolve(
                        server = server,
                        episodePageUrl = epUrl,
                        providerBaseUrl = provider.baseUrl,
                        allowWebSniff = true,
                        forceWebSniff = false
                    )
                }
            }.getOrNull()
            if (resolved != null && resolved.isDirectStream && !resolved.streamUrl.isNullOrBlank()) {
                val host = com.example.downloads.OfflineMediaEngine.extractHost(resolved.streamUrl).orEmpty()
                val candidateKey = "${resolved.serverName.trim().lowercase()}|${resolved.embedUrl.trim().lowercase()}|$host"
                if (candidateKey !in excludedServerKeys) {
                    return@runCatching resolved
                }
            }
        }

        throw IllegalStateException("Ningún servidor ofreció un enlace directo descargable.")
    }

    private fun prioritizeDownloadServers(
        servers: List<VideoServer>,
        provider: AnimeProvider
    ): List<VideoServer> {
        val priority = listOf(
            "ok.ru", "okru", "mp4upload", "voe", "streamwish", "filemoon",
            "vidhide", "streamtape", "mixdrop", "dood", "yourupload"
        )
        return servers.sortedBy { server ->
            val lower = "${server.name} ${server.decodedEmbedUrl}".lowercase()
            val idx = priority.indexOfFirst { lower.contains(it) }
            if (idx >= 0) idx else priority.size
        }
    }
    private val cloudSyncRepo: CloudSyncRepository? = appContext?.let { ctx ->
        runCatching {
            if (FirebaseApp.getApps(ctx).isNotEmpty() || FirebaseApp.initializeApp(ctx) != null) {
                CloudSyncRepository(ctx)
            } else {
                null
            }
        }.getOrNull()
    }
    private val cloudSyncMutex = Mutex()
    private val lastCloudHistorySyncAt = ConcurrentHashMap<String, Long>()

    private val _cloudSyncState = MutableStateFlow(CloudSyncState())
    val cloudSyncState: StateFlow<CloudSyncState> = _cloudSyncState.asStateFlow()

    private val _selectedProvider = MutableStateFlow(AnimeProvider.ANIMEGRATIS)
    val selectedProvider: StateFlow<AnimeProvider> = _selectedProvider.asStateFlow()

    private val _pendingExploreGenre = MutableStateFlow<Pair<AnimeProvider, String>?>(null)
    val pendingExploreGenre: StateFlow<Pair<AnimeProvider, String>?> = _pendingExploreGenre.asStateFlow()

    private val _pendingExploreFilter = MutableStateFlow<DirectoryFilter?>(null)
    val pendingExploreFilter: StateFlow<DirectoryFilter?> = _pendingExploreFilter.asStateFlow()

    private val coverCache = ConcurrentHashMap<String, String>()
    private val detailAudioCache = ConcurrentHashMap<String, Pair<Boolean, Boolean>>()
    private val episodeUrlCache = ConcurrentHashMap<String, Map<Int, String>>()
    private val maxEpisodeCache = ConcurrentHashMap<String, Int>()
    private val detailKnownExhaustiveCache = ConcurrentHashMap<String, Boolean>()
    @Volatile
    private var jkDirectoryFilterOptions: JkAnimeParser.DirectoryFilterOptions? = null
    private val jkFilterOptionsMutex = Mutex()
    @Volatile
    private var lastHomeHtmlCache: Pair<Long, String>? = null
    private val discoveredSectionUrls = ConcurrentHashMap<String, String>()
    private val discoveredGenreUrls = ConcurrentHashMap<String, String>()
    private val unfilteredDirectoryBaseline = ConcurrentHashMap<String, List<String>>()
    private val typedPage1Baseline = ConcurrentHashMap<String, List<String>>()
    private val typedNextPageUrls = ConcurrentHashMap<String, String>()
    private val knownNonMovieSlugs = ConcurrentHashMap.newKeySet<String>()
    private val verifiedNonMovieSlugs = ConcurrentHashMap.newKeySet<String>()
    private val verifiedMovieSlugs = ConcurrentHashMap.newKeySet<String>()
    @Volatile
    private var learnedGenreParam: String? = null
    @Volatile
    private var learnedGenrePathPrefix: String? = null
    private data class TimedCacheEntry<T>(val value: T, val cachedAtMs: Long)

    private val directoryPageCache = ConcurrentHashMap<String, TimedCacheEntry<DirectoryPage>>()
    private val deadUrlCache = ConcurrentHashMap.newKeySet<String>()
    private val learnedFilterUrlMap = ConcurrentHashMap<String, String>()
    @Volatile
    private var cachedDubSlugsEntry: TimedCacheEntry<Set<String>>? = null

    private val supplementarySectionsCache = ConcurrentHashMap<AnimeProvider, TimedCacheEntry<HomeSupplementarySections>>()
    private val homeFeedCache = ConcurrentHashMap<AnimeProvider, TimedCacheEntry<HomeFeed>>()
    private val scheduleCache = ConcurrentHashMap<AnimeProvider, TimedCacheEntry<AnimeSchedule>>()
    private val animeDetailCache = ConcurrentHashMap<String, TimedCacheEntry<AnimeDetail>>()
    private val episodesPageCache = ConcurrentHashMap<String, TimedCacheEntry<JkAnimeParser.EpisodePageResult>>()
    private val relationsCache = ConcurrentHashMap<String, TimedCacheEntry<List<AnimeRelation>>>()
    private val newsCache = ConcurrentHashMap<String, TimedCacheEntry<AnimeNewsPage>>()
    private val newsDetailCache = ConcurrentHashMap<String, TimedCacheEntry<AnimeNewsDetail>>()
    private val wpCategoryIdsCache = ConcurrentHashMap<String, Int>()
    private val wpCategoryMutex = Mutex()
    private val hasHandledFirstEpisodeInSession = java.util.concurrent.atomic.AtomicBoolean(false)

    // Bidirectional cache mapping "providerId:slug" -> counterpart slug ("" = verified absent in session)
    private val pairedCounterpartSlugCache = ConcurrentHashMap<String, String>()

    private val pairedCounterpartProviderCache = ConcurrentHashMap<String, Pair<AnimeProvider, String>>()

    private val pairedPrefs
        get() = appContext?.getSharedPreferences("kitsune_paired_anime_cache", Context.MODE_PRIVATE)

    private val playerPrefs
        get() = appContext?.getSharedPreferences("kitsune_player_prefs", Context.MODE_PRIVATE)

    init {
        hydratePairedAnimeCacheFromDisk()
    }

    private fun hydratePairedAnimeCacheFromDisk() {
        val prefs = pairedPrefs ?: return
        runCatching {
            val editor = prefs.edit()
            var removedStale = false
            for ((subSlug, rawDub) in prefs.all) {
                val dubSlug = rawDub as? String ?: continue
                if (subSlug.isBlank() || dubSlug.isBlank()) continue
                val sameSeriesAndSeason = GlobalSearchMatcher.haveSameSeasonOrSeriesIdentity(
                    titleA = subSlug.replace('-', ' '),
                    slugA = subSlug,
                    titleB = dubSlug.replace('-', ' '),
                    slugB = dubSlug
                )
                if (!sameSeriesAndSeason) {
                    editor.remove(subSlug)
                    removedStale = true
                    continue
                }
                pairedCounterpartSlugCache["${AnimeProvider.ANIMEGRATIS.id}:$subSlug"] = dubSlug
                pairedCounterpartSlugCache["${AnimeProvider.ANIMEGRATIS.id}:$dubSlug"] = subSlug
                pairedCounterpartProviderCache["${AnimeProvider.ANIMEGRATIS.id}:$subSlug"] =
                    AnimeProvider.ANIMEGRATIS to dubSlug
                pairedCounterpartProviderCache["${AnimeProvider.ANIMEGRATIS.id}:$dubSlug"] =
                    AnimeProvider.ANIMEGRATIS to subSlug
            }
            if (removedStale) {
                editor.apply()
            }
        }
    }

    fun registerPairedAnime(subSlug: String, dubSlug: String) {
        val cleanSub = subSlug.trim()
        val cleanDub = dubSlug.trim()
        if (cleanSub.isBlank() || cleanDub.isBlank()) return
        val sameSeriesAndSeason = GlobalSearchMatcher.haveSameSeasonOrSeriesIdentity(
            titleA = cleanSub.replace('-', ' '),
            slugA = cleanSub,
            titleB = cleanDub.replace('-', ' '),
            slugB = cleanDub
        )
        if (!sameSeriesAndSeason) return
        val prev = pairedCounterpartSlugCache.put("${AnimeProvider.ANIMEGRATIS.id}:$cleanSub", cleanDub)
        pairedCounterpartProviderCache["${AnimeProvider.ANIMEGRATIS.id}:$cleanSub"] =
            AnimeProvider.ANIMEGRATIS to cleanDub
        if (cleanDub != cleanSub) {
            pairedCounterpartSlugCache["${AnimeProvider.ANIMEGRATIS.id}:$cleanDub"] = cleanSub
            pairedCounterpartProviderCache["${AnimeProvider.ANIMEGRATIS.id}:$cleanDub"] =
                AnimeProvider.ANIMEGRATIS to cleanSub
        }
        if (prev != cleanDub) {
            runCatching {
                val prefs = pairedPrefs ?: return@runCatching
                val editor = prefs.edit()
                if (prefs.all.size > 800) {
                    prefs.all.keys.take(150).forEach { editor.remove(it) }
                }
                editor.putString(cleanSub, cleanDub).apply()
            }
        }
    }

    fun getCachedCounterpartSlug(provider: AnimeProvider, slug: String): String? {
        val key = "${provider.id}:${slug.trim()}"
        return pairedCounterpartSlugCache[key]?.takeIf { it.isNotBlank() }
            ?: pairedCounterpartProviderCache[key]?.second?.takeIf { it.isNotBlank() }
    }

    fun savePreferredServerName(provider: AnimeProvider, serverName: String) {
        val clean = serverName.trim().lowercase()
        if (clean.isBlank() || clean == "descarga offline") return
        runCatching {
            playerPrefs?.edit()?.putString("pref_server_${provider.id}", clean)?.apply()
        }
    }

    fun getPreferredServerName(provider: AnimeProvider): String? =
        runCatching {
            playerPrefs?.getString("pref_server_${provider.id}", null)?.takeIf { it.isNotBlank() }
        }.getOrNull()

    private fun registerPairsFromSummaries(items: List<AnimeSummary>) {
        items.forEach { item ->
            if (item.pairedSubSlug.isNotBlank() && item.pairedDubSlug.isNotBlank()) {
                registerPairedAnime(item.pairedSubSlug, item.pairedDubSlug)
            }
        }
    }

    private fun registerPairsFromGlobalItems(items: List<com.example.model.GlobalSearchItem>) {
        items.forEach { item ->
            val jk = item.jkAnime
            val lat = item.latAnime
            if (jk != null && lat != null) {
                if (jk.provider == lat.provider) {
                    if (jk.provider == AnimeProvider.ANIMEGRATIS) {
                        registerPairedAnime(jk.slug, lat.slug)
                    } else {
                        pairedCounterpartSlugCache["${jk.provider.id}:${jk.slug}"] = lat.slug
                        pairedCounterpartSlugCache["${lat.provider.id}:${lat.slug}"] = jk.slug
                        pairedCounterpartProviderCache["${jk.provider.id}:${jk.slug}"] = lat.provider to lat.slug
                        pairedCounterpartProviderCache["${lat.provider.id}:${lat.slug}"] = jk.provider to jk.slug
                    }
                } else {
                    pairedCounterpartSlugCache["${jk.provider.id}:${jk.slug}"] = lat.slug
                    pairedCounterpartSlugCache["${lat.provider.id}:${lat.slug}"] = jk.slug
                    pairedCounterpartProviderCache["${jk.provider.id}:${jk.slug}"] = lat.provider to lat.slug
                    pairedCounterpartProviderCache["${lat.provider.id}:${lat.slug}"] = jk.provider to jk.slug
                }
            } else if (jk != null && jk.pairedSubSlug.isNotBlank() && jk.pairedDubSlug.isNotBlank() && jk.provider == AnimeProvider.ANIMEGRATIS) {
                registerPairedAnime(jk.pairedSubSlug, jk.pairedDubSlug)
            }
        }
    }

    fun getCachedHomeSupplementarySections(provider: AnimeProvider): HomeSupplementarySections? =
        supplementarySectionsCache[provider]?.value

    fun getCachedUnifiedHomeSupplementarySections(): HomeSupplementarySections? =
        supplementarySectionsCache[_selectedProvider.value]?.value

    fun trimMemoryCaches() {
        coverCache.clear()
        animeDetailCache.clear()
        episodesPageCache.clear()
        relationsCache.clear()
        newsCache.clear()
        newsDetailCache.clear()
        episodeUrlCache.clear()
        directoryPageCache.clear()
        typedPage1Baseline.clear()
        typedNextPageUrls.clear()
        deadUrlCache.clear()
        cachedDubSlugsEntry = null
        lastHomeHtmlCache = null
        httpClient.clearUnlockedHtmlCache()
    }

    private fun recordDeadUrl(url: String) {
        if (deadUrlCache.size >= 200) {
            deadUrlCache.clear()
        }
        deadUrlCache.add(url)
    }

    private fun stripPageQueryParam(url: String): String {
        val cleaned = url
            .replace(Regex("""([?&])page=\d+&?"""), "$1")
            .trimEnd('?', '&')
        return cleaned
    }

    private fun learnedFilterKey(filter: DirectoryFilter): String? {
        if (filter.query.isNotBlank() || filter.genre.isNotBlank()) return null
        val dirKey = if (filter.audio.equals("dub", ignoreCase = true)) "dub" else "all"
        val t = filter.type.trim().lowercase()
        val s = filter.status.trim().lowercase()
        return when {
            t in setOf("peliculas", "pelicula", "movie") && s.isBlank() -> "$dirKey:type:peliculas"
            t in setOf("ovas", "ova") && s.isBlank() -> "$dirKey:type:ovas"
            s in setOf("finalizado", "finalizados", "concluido") && t.isBlank() -> "$dirKey:status:finalizado"
            s in setOf("emision", "en-emision") && t.isBlank() -> "$dirKey:status:emision"
            else -> null
        }
    }

    private fun recordLearnedFilterUrl(filter: DirectoryFilter, url: String) {
        val key = learnedFilterKey(filter) ?: return
        if (url.isNotBlank()) {
            learnedFilterUrlMap[key] = stripPageQueryParam(url)
        }
    }

    init {
        if (cloudSyncRepo != null) {
            val auth = runCatching { Firebase.auth }.getOrNull()
            if (auth != null) {
                repositoryScope.launch {
                    var hadAuthenticatedUser = auth.currentUser != null
                    auth.authStateFlow().collect { user ->
                        if (user == null) {
                            _cloudSyncState.value = CloudSyncState(
                                isSignedIn = false,
                                userEmail = "",
                                userName = ""
                            )
                            if (hadAuthenticatedUser) {
                                hadAuthenticatedUser = false
                                preferencesStore?.clearAdFreeEntitlement()
                            }
                        } else {
                            hadAuthenticatedUser = true
                            _cloudSyncState.value = _cloudSyncState.value.copy(
                                isSignedIn = true,
                                userEmail = user.email.orEmpty(),
                                userName = user.displayName.orEmpty().ifBlank { user.email.orEmpty() },
                                errorMessage = null
                            )
                            syncWithCloudNow()
                        }
                    }
                }
            }
        }
    }

    private fun currentSignedInUserId(): String? {
        if (cloudSyncRepo == null) return null
        return runCatching { Firebase.auth.currentUser?.uid }.getOrNull()
    }

    suspend fun syncWithCloudNow(): Result<CloudSyncResult> = cloudSyncMutex.withLock {
        val repo = cloudSyncRepo ?: return@withLock Result.failure(
            IllegalStateException("Servicio de nube no disponible en este dispositivo.")
        )
        val user = runCatching { Firebase.auth.currentUser }.getOrNull()
            ?: return@withLock Result.failure(
                IllegalStateException("Inicia sesión con Google para sincronizar.")
            )
        _cloudSyncState.value = _cloudSyncState.value.copy(
            isSignedIn = true,
            userEmail = user.email.orEmpty(),
            userName = user.displayName.orEmpty().ifBlank { user.email.orEmpty() },
            isSyncing = true,
            errorMessage = null
        )
        val localProfiles = profileStore?.backfillMissingCloudAvatars().orEmpty()
        val localFavs = favoritesStore?.favoritesFlow?.firstOrNull().orEmpty()
        val localHist = historyStore?.historyFlow?.firstOrNull().orEmpty()
        val result = repo.syncAll(user.uid, localProfiles, localFavs, localHist)
        result.onSuccess { syncRes ->
            profileStore?.mergeFromCloud(syncRes.mergedProfiles)
            favoritesStore?.mergeFromCloud(syncRes.mergedFavorites)
            historyStore?.mergeFromCloud(syncRes.mergedHistory)
            val cloudEnt = syncRes.cloudAdFreeEntitlement
            if (cloudEnt != null && cloudEnt.adFree) {
                val restoredOrderId = cloudEnt.orderId.ifBlank { "paypal_restored" }
                preferencesStore?.setPayPalAdFreeVerified(restoredOrderId, ownerUid = user.uid)
            } else {
                val localPrefs = preferencesStore?.preferencesFlow?.firstOrNull()
                if (localPrefs?.isAdFree == true) {
                    if (localPrefs.adFreeOwnerUid.isBlank() || localPrefs.adFreeOwnerUid == user.uid) {
                        val orderIdToPush = localPrefs.payPalOrderId.ifBlank { "paypal_${user.uid.take(10)}" }
                        val pushRes = repo.upsertAdFreeEntitlement(
                            userId = user.uid,
                            paymentMethod = "paypal",
                            orderId = orderIdToPush,
                            amountUsd = "2.00",
                            currencyCode = "USD"
                        )
                        if (pushRes.isSuccess) {
                            preferencesStore?.setPayPalAdFreeVerified(orderIdToPush, ownerUid = user.uid)
                        }
                    } else {
                        preferencesStore?.clearAdFreeEntitlement()
                    }
                }
            }
            _cloudSyncState.value = _cloudSyncState.value.copy(
                isSyncing = false,
                lastSyncedAtMillis = System.currentTimeMillis(),
                syncedProfilesCount = syncRes.totalProfiles,
                syncedFavoritesCount = syncRes.totalFavorites,
                syncedHistoryCount = syncRes.totalHistory,
                errorMessage = null
            )
        }.onFailure { err ->
            _cloudSyncState.value = _cloudSyncState.value.copy(
                isSyncing = false,
                errorMessage = err.localizedMessage ?: "Error al sincronizar respaldo"
            )
        }
        return@withLock result
    }

    fun setSelectedProvider(provider: AnimeProvider) {
        _selectedProvider.value = provider
    }

    fun requestExploreGenre(provider: AnimeProvider, rawGenre: String) {
        val slug = normalizeGenreKey(rawGenre)
        if (slug.isNotBlank()) {
            _pendingExploreGenre.value = provider to slug
            _pendingExploreFilter.value = DirectoryFilter(provider = provider, genre = slug, page = 1)
        }
        _selectedProvider.value = provider
    }

    fun requestExploreCategory(
        provider: AnimeProvider,
        status: String = "",
        type: String = "",
        genre: String = ""
    ) {
        val normalizedGenre = if (genre.isNotBlank()) normalizeGenreKey(genre) else ""
        _pendingExploreFilter.value = DirectoryFilter(
            provider = provider,
            status = status,
            type = type,
            genre = normalizedGenre,
            page = 1
        )
        _selectedProvider.value = provider
    }

    fun requestExploreSearch(query: String) {
        val clean = query.trim()
        if (clean.isNotBlank()) {
            _pendingExploreFilter.value = DirectoryFilter(
                provider = _selectedProvider.value,
                query = clean,
                page = 1
            )
        }
    }

    fun consumePendingExploreGenre() {
        _pendingExploreGenre.value = null
    }

    fun consumePendingExploreFilter() {
        _pendingExploreFilter.value = null
        _pendingExploreGenre.value = null
    }

    val profiles: Flow<List<UserProfile>>?
        get() = profileStore?.profilesFlow

    val activeProfile: Flow<UserProfile>?
        get() = profileStore?.activeProfileFlow

    val userPreferences: Flow<UserPreferences>?
        get() = preferencesStore?.preferencesFlow

    suspend fun setOnboardingCompleted(completed: Boolean = true) {
        preferencesStore?.setOnboardingCompleted(completed)
    }

    suspend fun setColorTheme(theme: AppColorTheme) {
        preferencesStore?.setColorTheme(theme)
        appContext?.let { ctx ->
            WidgetSnapshotStore.updateTheme(ctx, colorTheme = theme)
        }
    }

    suspend fun setAmoledBlack(enabled: Boolean) {
        preferencesStore?.setAmoledBlack(enabled)
        appContext?.let { ctx ->
            WidgetSnapshotStore.updateTheme(ctx, amoledBlack = enabled)
        }
    }

    suspend fun setAppWallpaper(source: String) {
        val store = preferencesStore ?: return
        val clean = source.trim()
        val previous = store.preferencesFlow.firstOrNull()?.appWallpaperUri.orEmpty()
        store.setAppWallpaper(clean)
        if (previous.isNotBlank() && previous != clean) {
            appContext?.let { ctx ->
                AppWallpaperStorage.deleteLocalWallpaper(ctx, previous)
            }
        }
    }

    suspend fun setAppWallpaperDimAlpha(dimAlpha: Float) {
        preferencesStore?.setAppWallpaperDimAlpha(dimAlpha)
    }

    suspend fun setAutoPlayNext(enabled: Boolean) {
        preferencesStore?.setAutoPlayNext(enabled)
    }

    suspend fun setAutoSkipOpening(enabled: Boolean) {
        preferencesStore?.setAutoSkipOpening(enabled)
    }

    suspend fun setPremiereAlertsEnabled(enabled: Boolean) {
        preferencesStore?.setPremiereAlertsEnabled(enabled)
    }

    suspend fun setDownloadsWifiOnly(enabled: Boolean) {
        preferencesStore?.setDownloadsWifiOnly(enabled)
        offlineDownloadManager?.setWifiOnly(enabled)
    }

    suspend fun setPreferredAudio(audio: String) {
        preferencesStore?.setPreferredAudio(audio)
    }

    suspend fun setScheduleTimeZoneId(zoneId: String) {
        preferencesStore?.setScheduleTimeZoneId(zoneId)
    }

    suspend fun togglePremiereFollow(providerId: String, slug: String): Boolean {
        val key = CustomAnimeCollection.buildAnimeKey(providerId, slug)
        val enabled = preferencesStore?.toggleFollowedPremiereAnime(key) ?: false
        repositoryScope.launch {
            syncPremiereScheduleAlerts(fetchIfMissing = enabled)
        }
        return enabled
    }

    suspend fun syncPremiereScheduleAlerts(fetchIfMissing: Boolean = false) {
        val ctx = appContext ?: return
        val prefs = preferencesStore?.preferencesFlow?.firstOrNull() ?: UserPreferences()
        val followedKeys = prefs.followedPremiereAnimes.map { it.lowercase() }.toSet()
        if (!prefs.premiereAlertsEnabled && followedKeys.isEmpty()) {
            com.example.notifications.PremiereAlertScheduler.cancelPeriodic(ctx)
            return
        }
        com.example.notifications.PremiereAlertScheduler.schedulePeriodic(ctx)

        val favorites = favoritesStore?.favoritesFlow?.firstOrNull().orEmpty()
        val trackedFavKeys = if (prefs.premiereAlertsEnabled) {
            favorites.filter {
                it.watchStatus == WatchStatus.WATCHING || it.watchStatus == WatchStatus.PLAN_TO_WATCH
            }.map { "${it.providerId}:${it.animeSlug}".lowercase() }.toSet()
        } else {
            emptySet()
        }

        val allNeededKeys = followedKeys + trackedFavKeys
        if (allNeededKeys.isEmpty()) return

        val neededProviders = allNeededKeys
            .mapNotNull { key ->
                val rawProv = key.substringBefore(':', "")
                if (rawProv.isBlank()) null else AnimeProvider.fromId(rawProv)
            }
            .toSet()
            .ifEmpty { setOf(_selectedProvider.value) }

        if (fetchIfMissing) {
            for (prov in neededProviders) {
                val cached = scheduleCache[prov]
                if (cached == null || System.currentTimeMillis() - cached.cachedAtMs > 60 * 60_000L) {
                    getSchedule(prov)
                }
            }
        }

        val schedules = neededProviders.mapNotNull { scheduleCache[it]?.value }
        if (schedules.isNotEmpty()) {
            com.example.notifications.PremiereAlertScheduler.syncFromSchedules(
                context = ctx,
                schedules = schedules,
                followedKeys = followedKeys,
                trackedFavoriteKeys = trackedFavKeys
            )
        }
    }

    suspend fun markCommunityPostRepliesSeen(postId: String, repliesCount: Int) {
        preferencesStore?.markCommunityPostRepliesSeen(postId, repliesCount)
    }

    suspend fun recordNotifiedPremiereKeys(keys: List<String>) {
        preferencesStore?.recordNotifiedPremiereKeys(keys)
    }

    private suspend fun activeProfileId(): String =
        profileStore?.activeProfileFlow?.firstOrNull()?.id ?: ProfileStore.DEFAULT_PROFILE_ID

    suspend fun recordSearchQuery(query: String) {
        preferencesStore?.recordSearchQuery(query, activeProfileId())
    }

    suspend fun removeSearchQuery(query: String) {
        preferencesStore?.removeSearchQuery(query, activeProfileId())
    }

    suspend fun clearSearchQueries() {
        preferencesStore?.clearSearchQueries(activeProfileId())
    }

    suspend fun setAdFreeWelcomeSeen(seen: Boolean = true) {
        preferencesStore?.setAdFreeWelcomeSeen(seen)
    }

    suspend fun setSupportedLinksPromptSeen(seen: Boolean = true) {
        preferencesStore?.setSupportedLinksPromptSeen(seen)
    }

    suspend fun setAdFreePurchased(enabled: Boolean) {
        preferencesStore?.setAdFreePurchased(enabled)
        if (enabled) {
            val uid = currentSignedInUserId()
            val syncRepo = cloudSyncRepo
            if (uid != null && syncRepo != null) {
                repositoryScope.launch {
                    syncRepo.upsertAdFreeEntitlement(
                        userId = uid,
                        paymentMethod = "google_play",
                        orderId = "google_play_entitlement",
                        amountUsd = "2.00",
                        currencyCode = "USD"
                    )
                }
            }
        }
    }

    suspend fun recordVerifiedPayPalPurchase(
        orderId: String,
        amountUsd: String,
        currencyCode: String = "USD"
    ) {
        val uid = currentSignedInUserId().orEmpty()
        preferencesStore?.setPayPalAdFreeVerified(orderId, ownerUid = uid)
        val syncRepo = cloudSyncRepo
        if (uid.isNotBlank() && syncRepo != null) {
            syncRepo.upsertAdFreeEntitlement(
                userId = uid,
                paymentMethod = "paypal",
                orderId = orderId,
                amountUsd = amountUsd,
                currencyCode = currencyCode
            )
        }
    }

    suspend fun recordEpisodeStartedForAdCadence(): EpisodeAdCadenceResult {
        val isAdFree = preferencesStore?.preferencesFlow?.firstOrNull()?.isAdFree == true
        if (isAdFree) {
            return EpisodeAdCadenceResult(
                totalEpisodesCount = 0,
                shouldShowAd = false,
                episodesInCycle = 0,
                episodesUntilNextAd = 0
            )
        }
        val isFirstInSession = hasHandledFirstEpisodeInSession.compareAndSet(false, true)
        val nextCount = if (isFirstInSession) {
            preferencesStore?.resetEpisodesWatchedForAdsToFirst() ?: 1
        } else {
            preferencesStore?.incrementEpisodesWatchedForAds() ?: 1
        }
        return EpisodeAdCadence.evaluate(nextCount)
    }

    val watchHistory: Flow<List<WatchHistoryEntry>>?
        get() = when {
            historyStore != null && profileStore != null ->
                combine(profileStore.activeProfileFlow, historyStore.historyFlow) { profile, entries ->
                    entries.filter { it.profileId == profile.id }
                }
            historyStore != null -> historyStore.historyFlow
            else -> null
        }

    val favorites: Flow<List<FavoriteAnime>>?
        get() = when {
            favoritesStore != null && profileStore != null ->
                combine(profileStore.activeProfileFlow, favoritesStore.favoritesFlow) { profile, entries ->
                    entries.filter { it.profileId == profile.id }
                }
            favoritesStore != null -> favoritesStore.favoritesFlow
            else -> null
        }

    val collections: Flow<List<CustomAnimeCollection>>?
        get() = when {
            collectionsStore != null && profileStore != null ->
                combine(profileStore.activeProfileFlow, collectionsStore.collectionsFlow) { profile, entries ->
                    entries.filter { it.profileId == profile.id }
                }
            collectionsStore != null -> collectionsStore.collectionsFlow
            else -> null
        }

    suspend fun createCollection(name: String): CustomAnimeCollection? {
        val currentProfileId = profileStore?.activeProfileFlow?.firstOrNull()?.id
            ?: ProfileStore.DEFAULT_PROFILE_ID
        return collectionsStore?.createCollection(currentProfileId, name)
    }

    suspend fun deleteCollection(collectionId: String) {
        collectionsStore?.deleteCollection(collectionId)
    }

    suspend fun toggleAnimeInCollection(collectionId: String, providerId: String, slug: String): Boolean {
        val key = CustomAnimeCollection.buildAnimeKey(providerId, slug)
        return collectionsStore?.toggleAnimeInCollection(collectionId, key) ?: false
    }

    suspend fun toggleFavorite(detail: AnimeDetail): Boolean {
        val currentProfileId = profileStore?.activeProfileFlow?.firstOrNull()?.id
            ?: ProfileStore.DEFAULT_PROFILE_ID
        val entry = FavoriteAnime(
            animeSlug = detail.slug,
            animeTitle = detail.title,
            coverUrl = detail.coverUrl,
            type = detail.type,
            status = detail.status,
            totalEpisodesText = detail.totalEpisodesText,
            providerId = detail.provider.id,
            profileId = currentProfileId,
            genres = detail.genres.take(6)
        )
        val isNowFavorite = favoritesStore?.toggleFavorite(entry) ?: false
        val uid = currentSignedInUserId()
        val syncRepo = cloudSyncRepo
        if (uid != null && syncRepo != null) {
            repositoryScope.launch {
                if (isNowFavorite) {
                    val saved = favoritesStore?.favoritesFlow?.firstOrNull()?.firstOrNull {
                        it.profileId == currentProfileId &&
                            it.providerId == detail.provider.id &&
                            it.animeSlug == detail.slug
                    } ?: entry
                    syncRepo.upsertFavorite(uid, saved)
                } else {
                    syncRepo.deleteFavorite(uid, currentProfileId, detail.provider.id, detail.slug)
                }
            }
        }
        return isNowFavorite
    }

    suspend fun removeFavorite(slug: String, providerId: String) {
        val currentProfileId = profileStore?.activeProfileFlow?.firstOrNull()?.id
            ?: ProfileStore.DEFAULT_PROFILE_ID
        favoritesStore?.removeFavorite(currentProfileId, providerId, slug)
        val uid = currentSignedInUserId()
        val syncRepo = cloudSyncRepo
        if (uid != null && syncRepo != null) {
            repositoryScope.launch {
                syncRepo.deleteFavorite(uid, currentProfileId, providerId, slug)
            }
        }
    }

    suspend fun updateFavoriteStatus(slug: String, providerId: String, status: WatchStatus) {
        val currentProfileId = profileStore?.activeProfileFlow?.firstOrNull()?.id
            ?: ProfileStore.DEFAULT_PROFILE_ID
        favoritesStore?.updateWatchStatus(currentProfileId, providerId, slug, status)
        val uid = currentSignedInUserId()
        val syncRepo = cloudSyncRepo
        if (uid != null && syncRepo != null) {
            repositoryScope.launch {
                val updated = favoritesStore?.favoritesFlow?.firstOrNull()?.firstOrNull {
                    it.profileId == currentProfileId &&
                        it.providerId == providerId &&
                        it.animeSlug == slug
                }
                if (updated != null) {
                    syncRepo.upsertFavorite(uid, updated)
                }
            }
        }
    }

    suspend fun markAnimeCompleted(
        slug: String,
        provider: AnimeProvider,
        title: String,
        coverUrl: String,
        totalEpisodes: Int = 0,
        genres: List<String> = emptyList()
    ) {
        val currentProfileId = profileStore?.activeProfileFlow?.firstOrNull()?.id
            ?: ProfileStore.DEFAULT_PROFILE_ID
        val cachedGenres = genres.ifEmpty {
            animeDetailCache["${provider.id}:$slug"]?.value?.genres.orEmpty().take(6)
        }
        val entry = FavoriteAnime(
            animeSlug = slug,
            animeTitle = title.ifBlank { slug },
            coverUrl = coverUrl,
            totalEpisodesText = if (totalEpisodes > 0) totalEpisodes.toString() else "",
            providerId = provider.id,
            profileId = currentProfileId,
            watchStatus = WatchStatus.COMPLETED,
            genres = cachedGenres
        )
        favoritesStore?.upsertFavorite(entry)
        val uid = currentSignedInUserId()
        val syncRepo = cloudSyncRepo
        if (uid != null && syncRepo != null) {
            repositoryScope.launch {
                val saved = favoritesStore?.favoritesFlow?.firstOrNull()?.firstOrNull {
                    it.profileId == currentProfileId &&
                        it.providerId == provider.id &&
                        it.animeSlug == slug
                } ?: entry
                syncRepo.upsertFavorite(uid, saved)
            }
        }
    }

    fun getCachedGenresForAnime(slug: String, provider: AnimeProvider): List<String> =
        animeDetailCache["${provider.id}:$slug"]?.value?.genres.orEmpty().take(6)

    fun getCachedGenresSnapshot(): Map<String, List<String>> =
        animeDetailCache.entries
            .mapNotNull { (key, entry) ->
                val list = entry.value.genres.take(6)
                if (list.isEmpty()) null else key to list
            }
            .toMap()

    suspend fun resolveGenresForAnimes(
        items: List<Pair<String, String>>,
        maxNetworkFetches: Int = 6
    ): Map<String, List<String>> {
        val result = getCachedGenresSnapshot().toMutableMap()
        var fetches = 0
        for ((providerId, slug) in items) {
            val key = "$providerId:$slug"
            if (!result[key].isNullOrEmpty()) continue
            if (fetches >= maxNetworkFetches) break
            fetches++
            val provider = AnimeProvider.fromId(providerId)
            val detail = runCatching {
                kotlinx.coroutines.withTimeoutOrNull(4_500L) {
                    getAnimeDetail(slug = slug, provider = provider).getOrNull()
                }
            }.getOrNull()
            val genres = detail?.genres.orEmpty().take(6)
            if (genres.isNotEmpty()) {
                result[key] = genres
            }
        }
        return result
    }

    suspend fun createProfile(
        name: String,
        avatarKey: String,
        customAvatarPath: String = "",
        pin: String = ""
    ): UserProfile? {
        val created = profileStore?.createProfile(
            name = name,
            avatarKey = avatarKey,
            preferredProviderId = _selectedProvider.value.id,
            customAvatarPath = customAvatarPath,
            pin = pin
        )
        if (created != null) {
            val uid = currentSignedInUserId()
            val syncRepo = cloudSyncRepo
            if (uid != null && syncRepo != null) {
                repositoryScope.launch {
                    syncRepo.upsertProfile(uid, created).onSuccess {
                        refreshSyncedProfileCount()
                    }
                }
            }
        }
        return created
    }

    suspend fun updateProfile(
        profileId: String,
        name: String,
        avatarKey: String,
        customAvatarPath: String = "",
        pinUpdate: com.example.model.ProfilePinUpdate = com.example.model.ProfilePinUpdate.Keep
    ) {
        val updated = profileStore?.updateProfile(
            profileId = profileId,
            name = name,
            avatarKey = avatarKey,
            customAvatarPath = customAvatarPath,
            pinUpdate = pinUpdate
        )
        if (updated != null) {
            val uid = currentSignedInUserId()
            val syncRepo = cloudSyncRepo
            if (uid != null && syncRepo != null) {
                repositoryScope.launch {
                    syncRepo.upsertProfile(uid, updated).onSuccess {
                        refreshSyncedProfileCount()
                    }
                }
            }
        }
    }

    suspend fun switchProfile(profileId: String) {
        profileStore?.switchProfile(profileId)
        syncWidgetContinueWatching(profileId)
    }

    suspend fun deleteProfile(profileId: String): Boolean {
        val deleted = profileStore?.deleteProfile(profileId) ?: false
        if (deleted) {
            historyStore?.clearProfile(profileId)
            favoritesStore?.clearProfile(profileId)
            collectionsStore?.clearProfile(profileId)
            preferencesStore?.clearProfileSearchQueries(profileId)
            val uid = currentSignedInUserId()
            val syncRepo = cloudSyncRepo
            if (uid != null && syncRepo != null) {
                repositoryScope.launch {
                    syncRepo.deleteProfile(uid, profileId).onSuccess {
                        refreshSyncedProfileCount()
                    }
                    syncRepo.clearProfileFavorites(uid, profileId)
                    syncRepo.clearProfileHistory(uid, profileId)
                }
            }
        }
        return deleted
    }

    private suspend fun refreshSyncedProfileCount() {
        val count = profileStore?.profilesFlow?.firstOrNull()?.size ?: return
        _cloudSyncState.value = _cloudSyncState.value.copy(
            syncedProfilesCount = count,
            lastSyncedAtMillis = System.currentTimeMillis()
        )
    }

    suspend fun getHomeFeed(
        provider: AnimeProvider = _selectedProvider.value,
        forceRefresh: Boolean = false
    ): Result<HomeFeed> {
        if (!forceRefresh) {
            val cached = homeFeedCache[provider]
            if (cached != null && System.currentTimeMillis() - cached.cachedAtMs < 120_000L) {
                return Result.success(cached.value)
            }
        }
        return runCatching {
            when (provider) {
                AnimeProvider.JKANIME -> getSecondaryJkAnimeHomeFeed()
                AnimeProvider.LATANIME -> getSecondaryLatanimeHomeFeed()
                AnimeProvider.ANIMEGRATIS -> getJkAnimeHomeFeed()
            }
        }.onSuccess { feed ->
            homeFeedCache[provider] = TimedCacheEntry(feed, System.currentTimeMillis())
            appContext?.let { ctx ->
                if (feed.latestEpisodes.isNotEmpty()) {
                    WidgetSnapshotStore.updateTodayPremieresFromEpisodes(ctx, feed.latestEpisodes)
                }
            }
        }
    }

    private suspend fun getSecondaryJkAnimeHomeFeed(): HomeFeed {
        val base = AnimeProvider.JKANIME.baseUrl
        var html = httpClient.fetchHtml("$base/", referer = "$base/")
        var feed = JkAnimeLegacyParser.parseHome(html)
        if (feed.latestEpisodes.isEmpty() && feed.airing.isEmpty() && feed.recentAdded.isEmpty()) {
            val rendered = runCatching {
                httpClient.fetchRenderedHtml("$base/", referer = "$base/") { candidate ->
                    val parsed = JkAnimeLegacyParser.parseHome(candidate)
                    parsed.latestEpisodes.isNotEmpty() || parsed.airing.isNotEmpty() || parsed.recentAdded.isNotEmpty()
                }
            }.getOrNull()
            if (!rendered.isNullOrBlank()) {
                feed = JkAnimeLegacyParser.parseHome(rendered)
            }
        }
        if (feed.airing.isEmpty()) {
            val emision = browseDirectory(DirectoryFilter(status = "emision", provider = AnimeProvider.JKANIME))
                .getOrNull()?.items.orEmpty()
            if (emision.isNotEmpty()) {
                feed = feed.copy(airing = emision.take(18))
            } else {
                val schedItems = runCatching { getSecondaryJkAnimeSchedule() }.getOrNull()
                    ?.days?.flatMap { it.items }
                    ?.distinctBy { it.slug.lowercase() }
                    ?.take(18)
                    ?.map { item ->
                        AnimeSummary(
                            slug = item.slug,
                            title = item.title,
                            url = item.url,
                            coverUrl = item.coverUrl,
                            status = "En emisión",
                            episodeBadge = item.episodeLabel,
                            provider = AnimeProvider.JKANIME,
                            hasSub = true,
                            hasDub = false,
                            pairedSubSlug = item.slug
                        )
                    }.orEmpty()
                if (schedItems.isNotEmpty()) {
                    feed = feed.copy(airing = schedItems)
                }
            }
        }
        if (feed.recentAdded.isEmpty()) {
            val dir = browseDirectory(DirectoryFilter(provider = AnimeProvider.JKANIME))
                .getOrNull()?.items.orEmpty()
            feed = feed.copy(recentAdded = dir.take(24))
        }
        if (feed.featured.isEmpty()) {
            feed = feed.copy(featured = (feed.airing + feed.recentAdded).distinctBy { it.slug }.take(11))
        }
        cacheKnownCovers(feed)
        return applyCachedCovers(feed)
    }

    private suspend fun getSecondaryLatanimeHomeFeed(): HomeFeed {
        val base = AnimeProvider.LATANIME.baseUrl
        var html = httpClient.fetchHtml("$base/", referer = "$base/")
        var feed = LatanimeParser.parseHome(html)
        if (feed.latestEpisodes.isEmpty() && feed.airing.isEmpty() && feed.recentAdded.isEmpty()) {
            val rendered = runCatching {
                httpClient.fetchRenderedHtml("$base/", referer = "$base/") { candidate ->
                    val parsed = LatanimeParser.parseHome(candidate)
                    parsed.latestEpisodes.isNotEmpty() || parsed.airing.isNotEmpty() || parsed.recentAdded.isNotEmpty()
                }
            }.getOrNull()
            if (!rendered.isNullOrBlank()) {
                feed = LatanimeParser.parseHome(rendered)
            }
        }
        if (feed.airing.isEmpty()) {
            val emision = browseDirectory(DirectoryFilter(status = "emision", provider = AnimeProvider.LATANIME))
                .getOrNull()?.items.orEmpty()
            if (emision.isNotEmpty()) feed = feed.copy(airing = emision.take(18))
        }
        if (feed.recentAdded.isEmpty()) {
            val dir = browseDirectory(DirectoryFilter(provider = AnimeProvider.LATANIME))
                .getOrNull()?.items.orEmpty()
            feed = feed.copy(recentAdded = dir.take(24))
        }
        if (feed.featured.isEmpty()) {
            feed = feed.copy(featured = (feed.airing + feed.recentAdded).distinctBy { it.slug }.take(11))
        }
        cacheKnownCovers(feed)
        return applyCachedCovers(feed)
    }

    private suspend fun getJkAnimeHomeFeed(): HomeFeed {
        val base = AnimeProvider.ANIMEGRATIS.baseUrl
        var html = httpClient.fetchHtml("$base/", referer = "$base/")
        var feed = JkAnimeParser.parseHome(html)
        cacheKnownCovers(feed)

        // If static HTML was empty or incomplete, hydrate via headless WebView
        if (feed.latestEpisodes.isEmpty() && feed.airing.isEmpty() && feed.recentAdded.isEmpty()) {
            val rendered = runCatching {
                httpClient.fetchRenderedHtml("$base/", referer = "$base/") { candidate ->
                    val parsed = JkAnimeParser.parseHome(candidate)
                    parsed.latestEpisodes.isNotEmpty() || parsed.airing.isNotEmpty() || parsed.recentAdded.isNotEmpty()
                }
            }.getOrNull()
            if (!rendered.isNullOrBlank()) {
                html = rendered
                val renderedFeed = JkAnimeParser.parseHome(rendered)
                cacheKnownCovers(renderedFeed)
                feed = feed.copy(
                    featured = feed.featured.ifEmpty { renderedFeed.featured },
                    latestEpisodes = feed.latestEpisodes.ifEmpty { renderedFeed.latestEpisodes },
                    airing = feed.airing.ifEmpty { renderedFeed.airing },
                    recentAdded = feed.recentAdded.ifEmpty { renderedFeed.recentAdded }
                )
            }
        }
        lastHomeHtmlCache = System.currentTimeMillis() to html
        JkAnimeParser.discoverNavSectionUrls(html).forEach { (k, v) -> discoveredSectionUrls[k] = v }
        harvestGenreLinks(html)

        if (feed.airing.isEmpty()) {
            val emisionItems = browseDirectory(DirectoryFilter(status = "emision", provider = AnimeProvider.ANIMEGRATIS))
                .getOrNull()?.items.orEmpty()
            if (emisionItems.isNotEmpty()) {
                feed = feed.copy(airing = emisionItems.take(18))
            }
        }

        if (feed.recentAdded.isEmpty()) {
            val dirItems = browseDirectory(DirectoryFilter(provider = AnimeProvider.ANIMEGRATIS))
                .getOrNull()?.items.orEmpty()
            val airingSlugs = feed.airing.map { it.slug }.toSet()
            val distinctRecent = dirItems.filter { it.slug !in airingSlugs }.take(24)
            feed = feed.copy(recentAdded = distinctRecent.ifEmpty { dirItems.take(24) })
        }

        if (feed.featured.isEmpty()) {
            feed = feed.copy(featured = (feed.airing + feed.recentAdded).distinctBy { it.slug }.take(11))
        }

        cacheKnownCovers(feed)
        recordKnownNonMoviesFromFeed(feed)
        return applyCachedCovers(feed)
    }

    private fun recordKnownNonMoviesFromFeed(feed: HomeFeed) {
        feed.latestEpisodes.forEach { ep ->
            if (ep.episodeNumber >= 2) {
                val slugKey = ep.animeSlug.trim().lowercase()
                knownNonMovieSlugs.add(slugKey)
                if (ep.episodeNumber >= 4 || slugKey !in verifiedMovieSlugs) {
                    verifiedNonMovieSlugs.add(slugKey)
                    verifiedMovieSlugs.remove(slugKey)
                }
            }
        }
        feed.airing.forEach { item ->
            if (!JkAnimeParser.isExplicitlyMovie(item)) {
                knownNonMovieSlugs.add(item.slug.trim().lowercase())
            }
        }
        (feed.featured + feed.recentAdded).forEach { item ->
            if (JkAnimeParser.isLikelySeriesNotMovie(item)) {
                knownNonMovieSlugs.add(item.slug.trim().lowercase())
            }
        }
    }

    private fun recordDetailFormatVerification(detail: AnimeDetail) {
        val slugKey = detail.slug.trim().lowercase()
        if (slugKey.isBlank()) return
        val statusLower = detail.status.lowercase()
        val isAiring = statusLower.contains("emisi") ||
            statusLower.contains("en curso") ||
            statusLower.contains("airing") ||
            statusLower.contains("ongoing")
        val epCount = detail.episodes.size
        val detailIsMovie = JkAnimeParser.isExplicitlyMovieType(detail.type)
        val detailIsNonMovie = JkAnimeParser.isExplicitlyNonMovieType(detail.type)
        when {
            detailIsNonMovie || epCount >= 4 || (epCount >= 2 && !detailIsMovie) || (isAiring && !detailIsMovie) -> {
                verifiedNonMovieSlugs.add(slugKey)
                knownNonMovieSlugs.add(slugKey)
                verifiedMovieSlugs.remove(slugKey)
            }
            detailIsMovie && epCount <= 3 -> {
                verifiedMovieSlugs.add(slugKey)
                verifiedNonMovieSlugs.remove(slugKey)
                knownNonMovieSlugs.remove(slugKey)
            }
        }
    }

    private fun isKnownOrLikelyNonMovie(item: AnimeSummary): Boolean {
        val slugKey = item.slug.trim().lowercase()
        if (slugKey in verifiedNonMovieSlugs) return true
        if (slugKey in verifiedMovieSlugs) return false
        if (JkAnimeParser.isLikelySeriesNotMovie(item)) return true
        val cachedDetail = animeDetailCache["${AnimeProvider.ANIMEGRATIS.id}:${item.slug}"]?.value
        if (cachedDetail != null) {
            recordDetailFormatVerification(cachedDetail)
            if (slugKey in verifiedNonMovieSlugs) return true
            if (slugKey in verifiedMovieSlugs) return false
            if (cachedDetail.episodes.size >= 2 && !JkAnimeParser.hasMovieTitleHint(item)) return true
        }
        val knownMaxEp = maxEpisodeCache["${AnimeProvider.ANIMEGRATIS.id}:${item.slug}"]
        if (knownMaxEp != null && (knownMaxEp >= 4 || (knownMaxEp >= 2 && !JkAnimeParser.isExplicitlyMovie(item)))) {
            return true
        }
        return slugKey in knownNonMovieSlugs && !JkAnimeParser.isExplicitlyMovie(item)
    }

    /**
     * Verifies candidate movie entries against cached or fetched detail pages in bounded parallel waves
     * so TV series miscategorized inside animegratis.net's movies list are reliably filtered out.
     */
    private suspend fun verifyMovieCandidates(
        items: List<AnimeSummary>,
        fromConfirmedMovieSource: Boolean,
        maxToVerify: Int = 12,
        batchTimeoutMs: Long = 5_000L
    ): List<AnimeSummary> {
        val preFiltered = items
            .filterNot { JkAnimeParser.isSectionPlaceholderItem(it.title, it.slug) || isKnownOrLikelyNonMovie(it) }
            .distinctBy { it.slug.lowercase() }
        if (preFiltered.isEmpty()) return emptyList()

        val verdicts = ConcurrentHashMap<String, Boolean>()
        val toInspect = mutableListOf<AnimeSummary>()
        for (item in preFiltered) {
            val slugKey = item.slug.trim().lowercase()
            when {
                slugKey in verifiedNonMovieSlugs -> verdicts[slugKey] = false
                slugKey in verifiedMovieSlugs -> verdicts[slugKey] = true
                else -> if (toInspect.size < maxToVerify) toInspect.add(item)
            }
        }

        if (toInspect.isNotEmpty()) {
            val base = AnimeProvider.ANIMEGRATIS.baseUrl
            val pid = AnimeProvider.ANIMEGRATIS.id
            val sem = Semaphore(6)
            withTimeoutOrNull(batchTimeoutMs) {
                coroutineScope {
                    toInspect.map { item ->
                        async {
                            sem.withPermit {
                                val slugKey = item.slug.trim().lowercase()
                                val cacheKey = "$pid:${item.slug}"
                                val detail = animeDetailCache[cacheKey]?.value ?: run {
                                    val html = withTimeoutOrNull(2_800L) {
                                        runCatching {
                                            httpClient.fetchHtml(JkAnimeParser.animePageUrl(item.slug), referer = "$base/")
                                        }.getOrNull()
                                    } ?: return@withPermit
                                    val lower = html.lowercase()
                                    if (lower.contains("<title>404") || lower.contains("página no encontrada")) return@withPermit
                                    val parsed = runCatching { JkAnimeParser.parseAnimeDetail(item.slug, html) }.getOrNull()
                                        ?: return@withPermit
                                    if (parsed.title.isNotBlank()) {
                                        if (animeDetailCache.size >= 48) {
                                            animeDetailCache.entries.minByOrNull { it.value.cachedAtMs }?.key?.let {
                                                animeDetailCache.remove(it)
                                            }
                                        }
                                        animeDetailCache[cacheKey] = TimedCacheEntry(parsed, System.currentTimeMillis())
                                        if (parsed.hasSub || parsed.hasDub) {
                                            detailAudioCache[item.slug] = parsed.hasSub to parsed.hasDub
                                        }
                                    }
                                    parsed
                                }
                                recordDetailFormatVerification(detail)
                                val statusLower = detail.status.lowercase()
                                val detailAiring = statusLower.contains("emisi") ||
                                    statusLower.contains("en curso") ||
                                    statusLower.contains("airing") ||
                                    statusLower.contains("ongoing")
                                when {
                                    slugKey in verifiedNonMovieSlugs -> verdicts[slugKey] = false
                                    slugKey in verifiedMovieSlugs -> verdicts[slugKey] = true
                                    detail.episodes.size >= 2 -> {
                                        verifiedNonMovieSlugs.add(slugKey)
                                        knownNonMovieSlugs.add(slugKey)
                                        verdicts[slugKey] = false
                                    }
                                    detailAiring -> {
                                        knownNonMovieSlugs.add(slugKey)
                                        verdicts[slugKey] = false
                                    }
                                    detail.episodes.size == 1 &&
                                        (JkAnimeParser.isExplicitlyMovie(item) || JkAnimeParser.hasMovieTitleHint(item) || fromConfirmedMovieSource) -> {
                                        verifiedMovieSlugs.add(slugKey)
                                        verdicts[slugKey] = true
                                    }
                                    detail.episodes.isEmpty() &&
                                        (JkAnimeParser.isExplicitlyMovie(item) || JkAnimeParser.hasMovieTitleHint(item)) -> {
                                        verdicts[slugKey] = true
                                    }
                                    // Leave JS-hydrated blank-type / 0-ep detail pages neutral so confirmed movie routes aren't wiped.
                                }
                            }
                        }
                    }.awaitAll()
                }
            }
        }

        val confirmedSeries = verdicts.values.count { !it }
        val confirmedMovies = verdicts.values.count { it }
        // If every checked item turned out to be a series, this candidate page is NOT a real movies list
        if (confirmedSeries >= 3 && confirmedMovies == 0) {
            return emptyList()
        }

        val allowUnverifiedFromSource = fromConfirmedMovieSource &&
            !(confirmedSeries >= 3 && confirmedMovies == 0)

        return preFiltered.mapNotNull { item ->
            val slugKey = item.slug.trim().lowercase()
            if (slugKey in verifiedNonMovieSlugs || verdicts[slugKey] == false) return@mapNotNull null
            val isVerifiedMovie = slugKey in verifiedMovieSlugs || verdicts[slugKey] == true
            val keep = isVerifiedMovie ||
                (JkAnimeParser.isExplicitlyMovie(item) && (confirmedSeries == 0 || confirmedMovies > 0)) ||
                JkAnimeParser.hasMovieTitleHint(item) ||
                allowUnverifiedFromSource
            if (!keep) null else if (item.type.isBlank() || isVerifiedMovie) item.copy(type = "Película") else item
        }
    }

    suspend fun getHomeSupplementarySections(
        provider: AnimeProvider = _selectedProvider.value,
        forceRefresh: Boolean = false
    ): HomeSupplementarySections {
        if (!forceRefresh) {
            val cached = supplementarySectionsCache[provider]
            if (cached != null && System.currentTimeMillis() - cached.cachedAtMs < 300_000L) {
                return cached.value
            }
        }
        val todayIndex = java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_WEEK)
        val todayKey = when (todayIndex) {
            java.util.Calendar.MONDAY -> "lunes"
            java.util.Calendar.TUESDAY -> "martes"
            java.util.Calendar.WEDNESDAY -> "miercoles"
            java.util.Calendar.THURSDAY -> "jueves"
            java.util.Calendar.FRIDAY -> "viernes"
            java.util.Calendar.SATURDAY -> "sabado"
            else -> "domingo"
        }

        if (provider != AnimeProvider.ANIMEGRATIS) {
            val freshSecondary = coroutineScope {
                val scheduleDeferred = async {
                    withTimeoutOrNull(14_000L) {
                        runCatching { getSchedule(provider).getOrNull() }.getOrNull()
                    }
                }
                val moviesDeferred = async {
                    withTimeoutOrNull(14_000L) {
                        runCatching {
                            browseDirectory(DirectoryFilter(type = "peliculas", provider = provider))
                                .getOrNull()?.items.orEmpty()
                        }.getOrNull().orEmpty()
                    }.orEmpty()
                }
                val ovasDeferred = async {
                    withTimeoutOrNull(14_000L) {
                        runCatching {
                            browseDirectory(DirectoryFilter(type = "ovas", provider = provider))
                                .getOrNull()?.items.orEmpty()
                        }.getOrNull().orEmpty()
                    }.orEmpty()
                }
                val completedDeferred = async {
                    withTimeoutOrNull(14_000L) {
                        runCatching {
                            browseDirectory(DirectoryFilter(status = "finalizado", provider = provider))
                                .getOrNull()?.items.orEmpty()
                        }.getOrNull().orEmpty()
                    }.orEmpty()
                }
                val schedule = scheduleDeferred.await()
                val todayDay = schedule?.days?.firstOrNull { it.dayKey == todayKey }
                    ?.takeIf { it.items.isNotEmpty() }
                    ?: schedule?.days?.firstOrNull { it.items.isNotEmpty() }
                HomeSupplementarySections(
                    todayDayLabel = todayDay?.dayLabel.orEmpty(),
                    todaySchedule = todayDay?.items.orEmpty().take(18),
                    movies = moviesDeferred.await().distinctBy { it.slug.lowercase() }.take(18),
                    ovas = ovasDeferred.await().distinctBy { it.slug.lowercase() }.take(18),
                    completed = completedDeferred.await().distinctBy { it.slug.lowercase() }.take(18),
                    provider = provider
                )
            }
            val prevSecondary = supplementarySectionsCache[provider]?.value
            val mergedSecondary = HomeSupplementarySections(
                todayDayLabel = freshSecondary.todayDayLabel.ifBlank { prevSecondary?.todayDayLabel.orEmpty() },
                todaySchedule = freshSecondary.todaySchedule.ifEmpty { prevSecondary?.todaySchedule.orEmpty() },
                movies = freshSecondary.movies.ifEmpty { prevSecondary?.movies.orEmpty() },
                ovas = freshSecondary.ovas.ifEmpty { prevSecondary?.ovas.orEmpty() },
                completed = freshSecondary.completed.ifEmpty { prevSecondary?.completed.orEmpty() },
                provider = provider
            )
            if (mergedSecondary.todaySchedule.isNotEmpty() || mergedSecondary.movies.isNotEmpty() ||
                mergedSecondary.ovas.isNotEmpty() || mergedSecondary.completed.isNotEmpty()
            ) {
                supplementarySectionsCache[provider] = TimedCacheEntry(mergedSecondary, System.currentTimeMillis())
            }
            return mergedSecondary
        }

        val cachedHomeHtml = lastHomeHtmlCache
            ?.takeIf { System.currentTimeMillis() - it.first < 300_000L }
            ?.second.orEmpty()
        val homeCompleted = if (cachedHomeHtml.isNotBlank()) JkAnimeParser.parseHomeCompleted(cachedHomeHtml) else emptyList()

        val fresh = coroutineScope {
            val scheduleDeferred = async {
                withTimeoutOrNull(16_000L) {
                    runCatching { getSchedule(AnimeProvider.ANIMEGRATIS).getOrNull() }.getOrNull()
                }
            }
            val moviesDeferred = async {
                withTimeoutOrNull(20_000L) {
                    runCatching {
                        browseDirectory(DirectoryFilter(type = "peliculas", provider = AnimeProvider.ANIMEGRATIS))
                            .getOrNull()?.items.orEmpty()
                    }.getOrNull().orEmpty()
                }.orEmpty()
            }
            val ovasDeferred = async {
                withTimeoutOrNull(20_000L) {
                    runCatching {
                        browseDirectory(DirectoryFilter(type = "ovas", provider = AnimeProvider.ANIMEGRATIS))
                            .getOrNull()?.items.orEmpty()
                    }.getOrNull().orEmpty()
                }.orEmpty()
            }
            val completedDeferred = if (homeCompleted.size >= 4) null else async {
                withTimeoutOrNull(20_000L) {
                    runCatching {
                        browseDirectory(DirectoryFilter(status = "finalizado", provider = AnimeProvider.ANIMEGRATIS))
                            .getOrNull()?.items.orEmpty()
                    }.getOrNull().orEmpty()
                }.orEmpty()
            }

            val schedule = scheduleDeferred.await()
            val todayDay = schedule?.days?.firstOrNull { it.dayKey == todayKey }
                ?.takeIf { it.items.isNotEmpty() }
                ?: schedule?.days?.firstOrNull { it.items.isNotEmpty() }

            val activeAiringSlugs = buildSet {
                schedule?.days?.forEach { day ->
                    day.items.forEach {
                        val slugKey = it.slug.lowercase()
                        add(slugKey)
                        if (slugKey !in verifiedMovieSlugs) knownNonMovieSlugs.add(slugKey)
                    }
                }
                if (cachedHomeHtml.isNotBlank()) {
                    runCatching { JkAnimeParser.parseHome(cachedHomeHtml) }.getOrNull()?.let { feed ->
                        recordKnownNonMoviesFromFeed(feed)
                        feed.airing.forEach { add(it.slug.lowercase()) }
                    }
                }
            }

            // Use exact /directorio?type=movie and /directorio?type=ova results directly (never pad with guessed home sections)
            val movies = moviesDeferred.await()
                .filterNot { item ->
                    JkAnimeParser.isSectionPlaceholderItem(item.title, item.slug) ||
                        JkAnimeParser.isExplicitlyNonMovieType(item.type) ||
                        (isKnownOrLikelyNonMovie(item) && !JkAnimeParser.isExplicitlyMovie(item))
                }
                .distinctBy { it.slug.lowercase() }
                .take(18)

            val ovasRaw = ovasDeferred.await()
                .filterNot { item ->
                    JkAnimeParser.isSectionPlaceholderItem(item.title, item.slug) ||
                        JkAnimeParser.isLikelySeriesNotOva(item)
                }
                .distinctBy { it.slug.lowercase() }
                .take(18)
            val completedRaw = (homeCompleted + completedDeferred?.await().orEmpty())
                .filterNot { item ->
                    JkAnimeParser.isSectionPlaceholderItem(item.title, item.slug) ||
                        JkAnimeParser.isUpcomingOrAiring(item) ||
                        (item.slug.lowercase() in activeAiringSlugs && !JkAnimeParser.isExplicitlyCompleted(item))
                }
                .distinctBy { it.slug }
                .take(18)

            val movieSlugs = movies.map { it.slug }
            val completedSlugs = completedRaw.map { it.slug }
            val ovas = if (
                (ovasRaw.map { it.slug } == movieSlugs && movieSlugs.isNotEmpty()) ||
                (ovasRaw.map { it.slug } == completedSlugs && completedSlugs.isNotEmpty())
            ) {
                emptyList()
            } else {
                ovasRaw
            }
            val ovaSlugs = ovas.map { it.slug }
            val completedDuplicatesOther = (completedSlugs == movieSlugs && movieSlugs.isNotEmpty()) ||
                (completedSlugs == ovaSlugs && ovaSlugs.isNotEmpty())
            val completed = if (completedDuplicatesOther) emptyList() else completedRaw

            HomeSupplementarySections(
                todayDayLabel = todayDay?.dayLabel.orEmpty(),
                todaySchedule = todayDay?.items.orEmpty().take(18),
                movies = movies,
                ovas = ovas,
                completed = completed,
                provider = AnimeProvider.ANIMEGRATIS
            )
        }

        val previous = supplementarySectionsCache[AnimeProvider.ANIMEGRATIS]?.value
        val merged = HomeSupplementarySections(
            todayDayLabel = fresh.todayDayLabel.ifBlank { previous?.todayDayLabel.orEmpty() },
            todaySchedule = fresh.todaySchedule.ifEmpty { previous?.todaySchedule.orEmpty() },
            movies = fresh.movies.ifEmpty { previous?.movies.orEmpty() },
            ovas = fresh.ovas.ifEmpty { previous?.ovas.orEmpty() },
            completed = fresh.completed.ifEmpty { previous?.completed.orEmpty() },
            provider = AnimeProvider.ANIMEGRATIS
        )
        if (merged.todaySchedule.isNotEmpty() || merged.movies.isNotEmpty() ||
            merged.ovas.isNotEmpty() || merged.completed.isNotEmpty()
        ) {
            supplementarySectionsCache[AnimeProvider.ANIMEGRATIS] = TimedCacheEntry(merged, System.currentTimeMillis())
        }
        return merged
    }

    private suspend fun fetchJkCoverFromDetail(slug: String): String {
        val base = AnimeProvider.ANIMEGRATIS.baseUrl
        val detailUrl = JkAnimeParser.animePageUrl(slug)
        val html = httpClient.fetchHtml(detailUrl, referer = "$base/")
        val doc = Jsoup.parse(html, base)
        return JkAnimeParser.extractDetailCoverUrl(doc, slug)
            .ifBlank { JkAnimeParser.defaultCoverUrl(slug) }
    }

    private fun cacheKnownCovers(feed: HomeFeed) {
        val pid = feed.provider.id
        (feed.featured + feed.airing + feed.recentAdded).forEach { item ->
            if (item.coverUrl.isNotBlank()) coverCache["$pid:${item.slug}"] = item.coverUrl
        }
        feed.latestEpisodes.forEach { ep ->
            if (ep.coverUrl.isNotBlank()) coverCache["$pid:${ep.animeSlug}"] = ep.coverUrl
            if (ep.episodeNumber > 0) {
                val key = "$pid:${ep.animeSlug}"
                maxEpisodeCache[key] = maxOf(maxEpisodeCache[key] ?: 0, ep.episodeNumber)
            }
        }
    }

    private fun applyCachedCovers(feed: HomeFeed): HomeFeed {
        val pid = feed.provider.id
        return feed.copy(
            featured = feed.featured.map {
                if (it.coverUrl.isBlank()) it.copy(coverUrl = coverCache["$pid:${it.slug}"].orEmpty()) else it
            },
            latestEpisodes = feed.latestEpisodes.map {
                if (it.coverUrl.isBlank()) it.copy(coverUrl = coverCache["$pid:${it.animeSlug}"].orEmpty()) else it
            },
            airing = feed.airing.map {
                if (it.coverUrl.isBlank()) it.copy(coverUrl = coverCache["$pid:${it.slug}"].orEmpty()) else it
            },
            recentAdded = feed.recentAdded.map {
                if (it.coverUrl.isBlank()) it.copy(coverUrl = coverCache["$pid:${it.slug}"].orEmpty()) else it
            }
        )
    }

    suspend fun getSchedule(provider: AnimeProvider = _selectedProvider.value): Result<AnimeSchedule> =
        runCatching {
            when (provider) {
                AnimeProvider.JKANIME -> getSecondaryJkAnimeSchedule()
                AnimeProvider.LATANIME -> getSecondaryLatanimeSchedule()
                AnimeProvider.ANIMEGRATIS -> getJkAnimeSchedule()
            }
        }.onSuccess { schedule ->
            scheduleCache[provider] = TimedCacheEntry(schedule, System.currentTimeMillis())
            appContext?.let { ctx ->
                val preferredZoneId = preferencesStore?.preferencesFlow?.firstOrNull()?.scheduleTimeZoneId.orEmpty()
                val effectiveZone = ScheduleTimeZoneHelper.resolveTargetTimeZone(preferredZoneId)
                val todayKey = ScheduleTimeZoneHelper.todayDayKey(effectiveZone)
                val today = schedule.days.firstOrNull { it.dayKey == todayKey }
                    ?: schedule.days.firstOrNull { it.items.isNotEmpty() }
                if (today != null && today.items.isNotEmpty()) {
                    WidgetSnapshotStore.updateTodayPremieresFromSchedule(ctx, today.dayLabel, today.items)
                }
                repositoryScope.launch {
                    syncPremiereScheduleAlerts(fetchIfMissing = false)
                }
            }
        }

    suspend fun getUnifiedSchedule(
        forceRefresh: Boolean = false,
        provider: AnimeProvider = _selectedProvider.value
    ): Result<AnimeSchedule> {
        val preferredZoneId = preferencesStore?.preferencesFlow?.firstOrNull()?.scheduleTimeZoneId.orEmpty()
        val effectiveZone = ScheduleTimeZoneHelper.resolveTargetTimeZone(preferredZoneId)
        val use24Hour = appContext?.let { android.text.format.DateFormat.is24HourFormat(it) } ?: true
        if (!forceRefresh) {
            val cached = scheduleCache[provider]
            if (cached != null && System.currentTimeMillis() - cached.cachedAtMs < 300_000L) {
                return Result.success(
                    ScheduleTimeZoneHelper.convertScheduleToTimeZone(
                        schedule = cached.value,
                        targetZone = effectiveZone,
                        use24Hour = use24Hour
                    )
                )
            }
        }
        return getSchedule(provider).map { schedule ->
            ScheduleTimeZoneHelper.convertScheduleToTimeZone(
                schedule = schedule,
                targetZone = effectiveZone,
                use24Hour = use24Hour
            )
        }
    }

    private suspend fun getSecondaryJkAnimeSchedule(): AnimeSchedule {
        val base = AnimeProvider.JKANIME.baseUrl
        val url = "$base/horario/"
        val html = httpClient.fetchHtml(url, referer = "$base/")
        var schedule = JkAnimeLegacyParser.parseSchedule(html)
        if (schedule.days.all { it.items.isEmpty() } && httpClient.webRenderedHandler != null) {
            val rendered = runCatching {
                httpClient.fetchRenderedHtml(url, referer = "$base/") { candidate ->
                    JkAnimeLegacyParser.parseSchedule(candidate).days.any { it.items.isNotEmpty() }
                }
            }.getOrNull()
            if (!rendered.isNullOrBlank()) {
                val parsed = JkAnimeLegacyParser.parseSchedule(rendered)
                if (parsed.days.any { it.items.isNotEmpty() }) schedule = parsed
            }
        }
        if (schedule.days.all { it.items.isEmpty() }) {
            val airing = browseDirectory(DirectoryFilter(status = "emision", provider = AnimeProvider.JKANIME))
                .getOrNull()?.items.orEmpty()
            if (airing.isNotEmpty()) {
                schedule = buildScheduleFallbackFromAiring(AnimeProvider.JKANIME, airing)
            }
        }
        return schedule
    }

    private suspend fun getSecondaryLatanimeSchedule(): AnimeSchedule {
        val base = AnimeProvider.LATANIME.baseUrl
        val url = "$base/calendario"
        val html = runCatching { httpClient.fetchHtml(url, referer = "$base/") }.getOrDefault("")
        var schedule = LatanimeParser.parseSchedule(html)
        if (schedule.days.all { it.items.isEmpty() } && httpClient.webRenderedHandler != null) {
            val rendered = runCatching {
                httpClient.fetchRenderedHtml(url, referer = "$base/") { candidate ->
                    LatanimeParser.parseSchedule(candidate).days.any { it.items.isNotEmpty() }
                }
            }.getOrNull()
            if (!rendered.isNullOrBlank()) {
                val parsed = LatanimeParser.parseSchedule(rendered)
                if (parsed.days.any { it.items.isNotEmpty() }) schedule = parsed
            }
        }
        if (schedule.days.all { it.items.isEmpty() }) {
            val airing = browseDirectory(DirectoryFilter(status = "emision", provider = AnimeProvider.LATANIME))
                .getOrNull()?.items.orEmpty()
            if (airing.isNotEmpty()) {
                schedule = buildScheduleFallbackFromAiring(AnimeProvider.LATANIME, airing)
            }
        }
        return schedule
    }

    private suspend fun getJkAnimeSchedule(): AnimeSchedule {
        val base = AnimeProvider.ANIMEGRATIS.baseUrl
        val url = "$base/horario"
        val preferredZoneId = preferencesStore?.preferencesFlow?.firstOrNull()?.scheduleTimeZoneId.orEmpty()
        val targetZone = ScheduleTimeZoneHelper.resolveTargetTimeZone(preferredZoneId)
        val use24Hour = appContext?.let { android.text.format.DateFormat.is24HourFormat(it) } ?: true

        val html = httpClient.fetchHtml(url, referer = "$base/")
        var parsed = JkAnimeParser.parseScheduleWithMeta(
            html = html,
            assumeSourceTimeZone = null,
            targetTimeZone = targetZone,
            use24Hour = use24Hour
        )
        var schedule = parsed.schedule

        val emptySchedule = schedule.days.all { it.items.isEmpty() }
        val needsJsRendering = emptySchedule || !parsed.hasExplicitTimeZones
        if (needsJsRendering && httpClient.webRenderedHandler != null) {
            val rendered = runCatching {
                val fetchBlock: suspend () -> String? = {
                    httpClient.fetchRenderedHtml(url, referer = "$base/") { candidate ->
                        JkAnimeParser.parseSchedule(candidate).days.any { it.items.isNotEmpty() }
                    }
                }
                if (emptySchedule) fetchBlock() else withTimeoutOrNull(4_500L) { fetchBlock() }
            }.getOrNull()
            if (!rendered.isNullOrBlank()) {
                val renderedParsed = JkAnimeParser.parseScheduleWithMeta(
                    html = rendered,
                    assumeSourceTimeZone = java.util.TimeZone.getDefault(),
                    targetTimeZone = targetZone,
                    use24Hour = use24Hour
                )
                if (renderedParsed.schedule.days.any { it.items.isNotEmpty() }) {
                    schedule = renderedParsed.schedule
                }
            }
        }

        if (schedule.days.all { it.items.isEmpty() }) {
            val airing = browseDirectory(DirectoryFilter(status = "emision", provider = AnimeProvider.ANIMEGRATIS))
                .getOrNull()?.items.orEmpty()
            if (airing.isNotEmpty()) {
                schedule = buildScheduleFallbackFromAiring(AnimeProvider.ANIMEGRATIS, airing)
            }
        }

        val localizedSchedule = ScheduleTimeZoneHelper.convertScheduleToTimeZone(
            schedule = schedule,
            targetZone = targetZone,
            use24Hour = use24Hour
        )

        val pid = AnimeProvider.ANIMEGRATIS.id
        return localizedSchedule.copy(
            days = localizedSchedule.days.map { day ->
                day.copy(
                    items = day.items.map { item ->
                        if (item.coverUrl.isNotBlank()) {
                            coverCache["$pid:${item.slug}"] = item.coverUrl
                            item
                        } else {
                            item.copy(
                                coverUrl = coverCache["$pid:${item.slug}"]
                                    ?.takeIf { it.isNotBlank() }
                                    ?: JkAnimeParser.defaultCoverUrl(item.slug)
                            )
                        }
                    }
                )
            }
        )
    }

    private fun buildScheduleFallbackFromAiring(
        provider: AnimeProvider,
        airing: List<AnimeSummary>
    ): AnimeSchedule {
        val dayDefs = listOf(
            "lunes" to "Lunes",
            "martes" to "Martes",
            "miercoles" to "Miércoles",
            "jueves" to "Jueves",
            "viernes" to "Viernes",
            "sabado" to "Sábado",
            "domingo" to "Domingo"
        )
        val buckets = List(7) { mutableListOf<ScheduleItem>() }
        airing.forEachIndexed { idx, anime ->
            val targetDay = idx % 7
            buckets[targetDay].add(
                ScheduleItem(
                    slug = anime.slug,
                    title = anime.title,
                    url = anime.url,
                    coverUrl = anime.coverUrl,
                    episodeLabel = anime.type.ifBlank { "En emisión" },
                    provider = provider
                )
            )
        }
        return AnimeSchedule(
            provider = provider,
            days = dayDefs.mapIndexed { idx, (key, label) ->
                ScheduleDay(dayKey = key, dayLabel = label, items = buckets[idx])
            }
        )
    }

    suspend fun browseDirectory(filter: DirectoryFilter): Result<DirectoryPage> = runCatching {
        val targetProvider = filter.provider
        val cacheKey = buildString {
            append(targetProvider.id).append('|')
            append(filter.audio.trim().lowercase()).append('|')
            append(filter.type.trim().lowercase()).append('|')
            append(filter.status.trim().lowercase()).append('|')
            append(filter.genre.trim().lowercase()).append('|')
            append(filter.query.trim().lowercase()).append('|')
            append(filter.page)
        }
        val now = System.currentTimeMillis()
        directoryPageCache[cacheKey]?.let { entry ->
            if (now - entry.cachedAtMs < 180_000L && entry.value.items.isNotEmpty()) {
                return@runCatching entry.value
            }
        }
        val page = when (targetProvider) {
            AnimeProvider.JKANIME -> browseSecondaryJkAnimeDirectory(filter)
            AnimeProvider.LATANIME -> browseSecondaryLatanimeDirectory(filter)
            AnimeProvider.ANIMEGRATIS -> browseJkAnimeDirectory(filter)
        }
        if (page.items.isNotEmpty()) {
            if (directoryPageCache.size >= 40) {
                directoryPageCache.entries.minByOrNull { it.value.cachedAtMs }?.key?.let {
                    directoryPageCache.remove(it)
                }
            }
            directoryPageCache[cacheKey] = TimedCacheEntry(page, System.currentTimeMillis())
        }
        page
    }

    private suspend fun browseSecondaryJkAnimeDirectory(filter: DirectoryFilter): DirectoryPage {
        val base = AnimeProvider.JKANIME.baseUrl
        val q = filter.query.trim()
        if (q.isNotBlank()) {
            val encoded = URLEncoder.encode(q, "UTF-8")
            val candidates = listOf(
                "$base/buscar/$encoded/${filter.page}/",
                "$base/directorio/?q=$encoded&p=${filter.page}",
                "$base/ajax/search?q=$encoded"
            )
            for (url in candidates) {
                val body = runCatching {
                    if (url.contains("/ajax/")) httpClient.fetchJsonOrText(url, referer = "$base/")
                    else httpClient.fetchHtml(url, referer = "$base/")
                }.getOrNull().orEmpty()
                val parsed = JkAnimeLegacyParser.parseDirectoryOrSearch(body, filter.page)
                if (parsed.items.isNotEmpty()) {
                    parsed.items.forEach { if (it.coverUrl.isNotBlank()) coverCache["${AnimeProvider.JKANIME.id}:${it.slug}"] = it.coverUrl }
                    return parsed
                }
            }
            if (httpClient.webRenderedHandler != null) {
                val searchUrl = "$base/buscar/$encoded/${filter.page}/"
                val rendered = runCatching {
                    httpClient.fetchRenderedHtml(searchUrl, referer = "$base/") { candidate ->
                        JkAnimeLegacyParser.parseDirectoryOrSearch(candidate, filter.page).items.isNotEmpty()
                    }
                }.getOrNull().orEmpty()
                if (rendered.isNotBlank()) {
                    val parsed = JkAnimeLegacyParser.parseDirectoryOrSearch(rendered, filter.page)
                    if (parsed.items.isNotEmpty()) {
                        parsed.items.forEach { if (it.coverUrl.isNotBlank()) coverCache["${AnimeProvider.JKANIME.id}:${it.slug}"] = it.coverUrl }
                        return parsed
                    }
                }
            }
            return DirectoryPage(emptyList(), filter.page, false)
        }

        val typeLower = filter.type.trim().lowercase()
        val statusLower = filter.status.trim().lowercase()
        val genreSlug = if (filter.genre.isNotBlank()) URLEncoder.encode(normalizeGenreKey(filter.genre), "UTF-8") else ""
        val pageSuffix = if (filter.page > 1) "${filter.page}/" else ""

        fun buildDirUrl(tipo: String? = null, estado: String? = null): String {
            val params = mutableListOf<String>()
            if (!tipo.isNullOrBlank()) params.add("tipo=$tipo")
            if (!estado.isNullOrBlank()) params.add("estado=$estado")
            if (genreSlug.isNotBlank()) params.add("genero=$genreSlug")
            if (filter.page > 1) params.add("p=${filter.page}")
            return if (params.isEmpty()) "$base/directorio/" else "$base/directorio/?${params.joinToString("&")}"
        }

        val isOvaOrSpecialQuery = typeLower in setOf("ovas", "ova", "especiales", "especial")
        val isAiringQuery = statusLower in setOf("emision", "en-emision")
        val isMovieQuery = typeLower in setOf("peliculas", "pelicula", "movie")
        val isFinishedQuery = statusLower in setOf("finalizado", "finalizados", "concluido")
        val isUpcomingQuery = statusLower in setOf("estreno", "proximamente")

        val candidateUrls = linkedSetOf<String>()
        val defaultTipoParam = when {
            isMovieQuery -> "peliculas"
            isOvaOrSpecialQuery -> "ovas"
            typeLower in setOf("animes", "anime", "tv", "serie", "series") -> "animes"
            else -> ""
        }
        val defaultEstadoParam = when {
            isAiringQuery -> "emision"
            isFinishedQuery -> "finalizado"
            isUpcomingQuery -> "estreno"
            else -> ""
        }

        candidateUrls.add(buildDirUrl(tipo = defaultTipoParam, estado = defaultEstadoParam))

        val noExtraGenreOrType = genreSlug.isBlank() && typeLower.isBlank()
        val noExtraGenreOrStatus = genreSlug.isBlank() && statusLower.isBlank()

        if (isAiringQuery) {
            if (noExtraGenreOrType) {
                candidateUrls.add("$base/emision/$pageSuffix")
                candidateUrls.add("$base/directorio/emision/$pageSuffix")
            }
            candidateUrls.add(buildDirUrl(tipo = defaultTipoParam, estado = "en-emision"))
            candidateUrls.add(buildDirUrl(tipo = defaultTipoParam, estado = "1"))
        }
        if (isOvaOrSpecialQuery) {
            candidateUrls.add(buildDirUrl(tipo = "ova", estado = defaultEstadoParam))
            if (noExtraGenreOrStatus) {
                candidateUrls.add("$base/ovas/$pageSuffix")
                candidateUrls.add("$base/especiales/$pageSuffix")
                candidateUrls.add("$base/directorio/ovas/$pageSuffix")
            }
            candidateUrls.add(buildDirUrl(tipo = "especiales", estado = defaultEstadoParam))
            candidateUrls.add(buildDirUrl(tipo = "especial", estado = defaultEstadoParam))
        }
        if (isMovieQuery) {
            candidateUrls.add(buildDirUrl(tipo = "pelicula", estado = defaultEstadoParam))
            if (noExtraGenreOrStatus) {
                candidateUrls.add("$base/peliculas/$pageSuffix")
            }
        }
        if (isFinishedQuery) {
            candidateUrls.add(buildDirUrl(tipo = defaultTipoParam, estado = "2"))
        }
        if (isUpcomingQuery && noExtraGenreOrType) {
            candidateUrls.add("$base/estrenos/$pageSuffix")
        }
        if (genreSlug.isNotBlank() && typeLower.isBlank() && statusLower.isBlank()) {
            candidateUrls.add("$base/genero/$genreSlug/$pageSuffix")
        }

        fun normalizeParsedItems(url: String, parsed: DirectoryPage): DirectoryPage {
            if (parsed.items.isEmpty()) return parsed
            val normalized = parsed.items.map { item ->
                val filledType = when {
                    item.type.isNotBlank() -> item.type
                    url.contains("especial", ignoreCase = true) -> "Especial"
                    isOvaOrSpecialQuery -> "OVA"
                    isMovieQuery -> "Película"
                    else -> item.type
                }
                val filledStatus = when {
                    item.status.isNotBlank() -> item.status
                    isAiringQuery -> "En emisión"
                    isFinishedQuery -> "Finalizado"
                    else -> item.status
                }
                item.copy(type = filledType, status = filledStatus)
            }
            normalized.forEach { if (it.coverUrl.isNotBlank()) coverCache["${AnimeProvider.JKANIME.id}:${it.slug}"] = it.coverUrl }
            return parsed.copy(items = normalized)
        }

        suspend fun fetchFromUrl(url: String): DirectoryPage? {
            val html = runCatching { httpClient.fetchHtml(url, referer = "$base/") }.getOrDefault("")
            val parsed = JkAnimeLegacyParser.parseDirectoryOrSearch(html, filter.page)
            return if (parsed.items.isNotEmpty()) normalizeParsedItems(url, parsed) else null
        }

        var primaryResult: DirectoryPage? = null
        for (url in candidateUrls) {
            val res = fetchFromUrl(url)
            if (res != null) {
                primaryResult = res
                break
            }
        }

        if (primaryResult == null && httpClient.webRenderedHandler != null) {
            for (url in candidateUrls.take(3)) {
                val rendered = runCatching {
                    httpClient.fetchRenderedHtml(url, referer = "$base/") { candidate ->
                        JkAnimeLegacyParser.parseDirectoryOrSearch(candidate, filter.page).items.isNotEmpty()
                    }
                }.getOrNull().orEmpty()
                if (rendered.isNotBlank()) {
                    val parsed = JkAnimeLegacyParser.parseDirectoryOrSearch(rendered, filter.page)
                    if (parsed.items.isNotEmpty()) {
                        primaryResult = normalizeParsedItems(url, parsed)
                        break
                    }
                }
            }
        }

        // For OVAs y Especiales page 1, supplement OVAs with Especiales when few items returned
        if (primaryResult != null && isOvaOrSpecialQuery && filter.page == 1 && primaryResult.items.size < 14) {
            val specialsUrl = if (noExtraGenreOrStatus) "$base/especiales/" else buildDirUrl(tipo = "especiales", estado = defaultEstadoParam)
            val specialsRes = fetchFromUrl(specialsUrl)
            if (specialsRes != null && specialsRes.items.isNotEmpty()) {
                val merged = (primaryResult.items + specialsRes.items).distinctBy { it.slug.lowercase() }
                primaryResult = primaryResult.copy(items = merged)
            }
        }

        if (primaryResult != null) return primaryResult

        if (isAiringQuery && filter.page == 1 && noExtraGenreOrType) {
            val homeHtml = runCatching { httpClient.fetchHtml("$base/", referer = "$base/") }.getOrDefault("")
            val homeAiring = JkAnimeLegacyParser.parseHome(homeHtml).airing
            if (homeAiring.isNotEmpty()) {
                return DirectoryPage(
                    items = homeAiring.map { if (it.status.isBlank()) it.copy(status = "En emisión") else it },
                    currentPage = 1,
                    hasNextPage = false
                )
            }
            val scheduleHtml = runCatching { httpClient.fetchHtml("$base/horario/", referer = "$base/") }.getOrDefault("")
            val scheduleItems = JkAnimeLegacyParser.parseSchedule(scheduleHtml)
                .days.flatMap { it.items }
                .distinctBy { it.slug.lowercase() }
                .map { item ->
                    AnimeSummary(
                        slug = item.slug,
                        title = item.title,
                        url = item.url,
                        coverUrl = item.coverUrl,
                        status = "En emisión",
                        episodeBadge = item.episodeLabel,
                        provider = AnimeProvider.JKANIME,
                        hasSub = true,
                        hasDub = false,
                        pairedSubSlug = item.slug
                    )
                }
            if (scheduleItems.isNotEmpty()) {
                return DirectoryPage(items = scheduleItems, currentPage = 1, hasNextPage = false)
            }
        }

        return DirectoryPage(emptyList(), filter.page, false)
    }

    private suspend fun browseSecondaryLatanimeDirectory(filter: DirectoryFilter): DirectoryPage {
        val base = AnimeProvider.LATANIME.baseUrl
        val q = filter.query.trim()
        val dirUrl = if (q.isNotBlank()) {
            val encoded = URLEncoder.encode(q, "UTF-8")
            if (filter.page > 1) "$base/buscar?q=$encoded&p=${filter.page}" else "$base/buscar?q=$encoded"
        } else {
            val params = mutableListOf<String>()
            when (filter.type.lowercase()) {
                "peliculas", "pelicula", "movie" -> params.add("categoria=pelicula")
                "ovas", "ova" -> params.add("categoria=ova")
                "animes", "anime", "tv", "serie", "series" -> params.add("categoria=anime")
            }
            when (filter.status.lowercase()) {
                "emision", "en-emision" -> params.add("estado=en-emision")
                "finalizado", "finalizados", "concluido" -> params.add("estado=finalizado")
            }
            if (filter.genre.isNotBlank()) {
                params.add("genero=${URLEncoder.encode(normalizeGenreKey(filter.genre), "UTF-8")}")
            }
            if (filter.page > 1) params.add("p=${filter.page}")
            if (params.isEmpty()) "$base/animes" else "$base/animes?${params.joinToString("&")}"
        }
        val html = runCatching { httpClient.fetchHtml(dirUrl, referer = "$base/") }.getOrDefault("")
        val parsed = LatanimeParser.parseDirectoryOrSearch(html, filter.page)
        parsed.items.forEach { if (it.coverUrl.isNotBlank()) coverCache["${AnimeProvider.LATANIME.id}:${it.slug}"] = it.coverUrl }
        return parsed
    }

    suspend fun searchGlobal(
        query: String,
        page: Int = 1,
        fetchJk: Boolean = true,
        fetchLat: Boolean = true,
        provider: AnimeProvider = _selectedProvider.value
    ): Result<GlobalSearchPage> = runCatching {
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) {
            return@runCatching GlobalSearchPage(
                items = emptyList(),
                currentPage = page,
                hasNextPage = false,
                jkHasNextPage = false,
                latHasNextPage = false
            )
        }
        val audioMode = when {
            fetchLat && !fetchJk -> "dub"
            fetchJk && !fetchLat -> "sub"
            else -> "all"
        }
        browseGlobal(
            filter = DirectoryFilter(
                query = cleanQuery,
                audio = audioMode,
                page = page,
                provider = provider
            ),
            fetchJk = fetchJk,
            fetchLat = fetchLat
        ).getOrThrow()
    }

    suspend fun browseGlobal(
        filter: DirectoryFilter,
        fetchJk: Boolean = true,
        fetchLat: Boolean = true
    ): Result<GlobalSearchPage> = runCatching {
        val targetProvider = filter.provider
        if (targetProvider == AnimeProvider.JKANIME) {
            val pageRes = browseDirectory(filter.copy(audio = "sub", provider = AnimeProvider.JKANIME)).getOrThrow()
            val items = pageRes.items.map { summary ->
                com.example.model.GlobalSearchItem(
                    id = "jk_${summary.slug}",
                    title = GlobalSearchMatcher.cleanDisplayTitle(summary.title),
                    coverUrl = summary.coverUrl,
                    type = summary.type,
                    status = summary.status,
                    episodeBadge = summary.episodeBadge,
                    jkAnime = summary.copy(hasSub = true),
                    latAnime = null
                )
            }
            return@runCatching GlobalSearchPage(
                items = items,
                currentPage = filter.page,
                hasNextPage = pageRes.hasNextPage,
                jkHasNextPage = pageRes.hasNextPage,
                latHasNextPage = false,
                jkRawItems = pageRes.items,
                latRawItems = emptyList()
            )
        }
        if (targetProvider == AnimeProvider.LATANIME) {
            val pageRes = browseDirectory(filter.copy(audio = "dub", provider = AnimeProvider.LATANIME)).getOrThrow()
            val items = pageRes.items.map { summary ->
                com.example.model.GlobalSearchItem(
                    id = "lat_${summary.slug}",
                    title = GlobalSearchMatcher.cleanDisplayTitle(summary.title),
                    coverUrl = summary.coverUrl,
                    type = summary.type,
                    status = summary.status,
                    episodeBadge = summary.episodeBadge,
                    jkAnime = null,
                    latAnime = summary.copy(hasDub = true)
                )
            }
            return@runCatching GlobalSearchPage(
                items = items,
                currentPage = filter.page,
                hasNextPage = pageRes.hasNextPage,
                jkHasNextPage = false,
                latHasNextPage = pageRes.hasNextPage,
                jkRawItems = emptyList(),
                latRawItems = pageRes.items
            )
        }

        val audioMode = when {
            filter.audio == "dub" || (fetchLat && !fetchJk) -> "dub"
            filter.audio == "sub" || (fetchJk && !fetchLat) -> "sub"
            else -> "all"
        }

        if (audioMode == "dub") {
            var dubPage = browseDirectory(filter.copy(audio = "dub", provider = AnimeProvider.ANIMEGRATIS)).getOrThrow()
            if (dubPage.items.isEmpty() && filter.query.isNotBlank()) {
                // Secondary LatAnime server fallback when primary returns no dubbed results
                dubPage = runCatching {
                    browseDirectory(filter.copy(audio = "dub", provider = AnimeProvider.LATANIME)).getOrThrow()
                }.getOrDefault(dubPage)
            }
            val items = dubPage.items.map { summary ->
                val cachedAudio = detailAudioCache[summary.slug]
                val dubSummary = summary.copy(
                    hasSub = cachedAudio?.first ?: summary.hasSub,
                    hasDub = true
                )
                com.example.model.GlobalSearchItem(
                    id = "${summary.provider.id}_${summary.slug}",
                    title = GlobalSearchMatcher.cleanDisplayTitle(summary.title),
                    coverUrl = summary.coverUrl,
                    type = summary.type,
                    status = summary.status,
                    episodeBadge = summary.episodeBadge,
                    jkAnime = if (dubSummary.hasSub) dubSummary else null,
                    latAnime = dubSummary
                )
            }
            return@runCatching GlobalSearchPage(
                items = items,
                currentPage = filter.page,
                hasNextPage = dubPage.hasNextPage,
                jkHasNextPage = false,
                latHasNextPage = dubPage.hasNextPage,
                jkRawItems = emptyList(),
                latRawItems = dubPage.items
            )
        }

        if (audioMode == "sub") {
            var subPage = browseDirectory(filter.copy(audio = "sub", provider = AnimeProvider.ANIMEGRATIS)).getOrThrow()
            if (subPage.items.isEmpty() && filter.query.isNotBlank()) {
                // Secondary JKAnime server fallback when primary returns no subbed results
                subPage = runCatching {
                    browseDirectory(filter.copy(audio = "sub", provider = AnimeProvider.JKANIME)).getOrThrow()
                }.getOrDefault(subPage)
            }
            val items = subPage.items.map { summary ->
                com.example.model.GlobalSearchItem(
                    id = "${summary.provider.id}_${summary.slug}",
                    title = GlobalSearchMatcher.cleanDisplayTitle(summary.title),
                    coverUrl = summary.coverUrl,
                    type = summary.type,
                    status = summary.status,
                    episodeBadge = summary.episodeBadge,
                    jkAnime = summary.copy(hasSub = true),
                    latAnime = if (summary.hasDub) summary else null
                )
            }
            return@runCatching GlobalSearchPage(
                items = items,
                currentPage = filter.page,
                hasNextPage = subPage.hasNextPage,
                jkHasNextPage = subPage.hasNextPage,
                latHasNextPage = false,
                jkRawItems = subPage.items,
                latRawItems = emptyList()
            )
        }

        // Single-provider "all" mode: query main directory and reuse cached dubbed slugs
        // so filter taps (Película, OVA, Finalizado) never block on a second sequential scrape.
        val nowMs = System.currentTimeMillis()
        val cachedDub = cachedDubSlugsEntry?.takeIf { nowMs - it.cachedAtMs < 300_000L }?.value
        val shouldRefreshDubInParallel = cachedDub == null &&
            filter.page == 1 &&
            filter.query.isBlank() &&
            filter.genre.isBlank() &&
            filter.type.isBlank() &&
            filter.status.isBlank()

        val (mainPage, dubSlugs) = if (shouldRefreshDubInParallel) {
            coroutineScope {
                val mainDeferred = async {
                    browseDirectory(filter.copy(audio = "all", provider = AnimeProvider.ANIMEGRATIS)).getOrThrow()
                }
                val dubDeferred = async {
                    withTimeoutOrNull(4_500L) {
                        runCatching {
                            browseDirectory(
                                DirectoryFilter(audio = "dub", page = 1, provider = AnimeProvider.ANIMEGRATIS)
                            ).getOrNull()?.items?.map { it.slug }?.toSet()
                        }.getOrNull()
                    }
                }
                val fetchedMain = mainDeferred.await()
                val fetchedDub = dubDeferred.await()
                if (!fetchedDub.isNullOrEmpty()) {
                    cachedDubSlugsEntry = TimedCacheEntry(fetchedDub, System.currentTimeMillis())
                }
                fetchedMain to (fetchedDub ?: emptySet())
            }
        } else {
            val fetchedMain = browseDirectory(filter.copy(audio = "all", provider = AnimeProvider.ANIMEGRATIS)).getOrThrow()
            fetchedMain to (cachedDub ?: emptySet())
        }

        // Secondary provider fallback if primary AnimeGratis search returned empty
        if (mainPage.items.isEmpty() && filter.query.isNotBlank()) {
            val (secJk, secLat) = coroutineScope {
                val jDef = async {
                    runCatching {
                        withTimeoutOrNull(5_500L) {
                            browseDirectory(filter.copy(audio = "sub", provider = AnimeProvider.JKANIME)).getOrNull()
                        }
                    }.getOrNull()
                }
                val lDef = async {
                    runCatching {
                        withTimeoutOrNull(5_500L) {
                            browseDirectory(filter.copy(audio = "dub", provider = AnimeProvider.LATANIME)).getOrNull()
                        }
                    }.getOrNull()
                }
                jDef.await() to lDef.await()
            }
            val jkRaw = secJk?.items.orEmpty()
            val latRaw = secLat?.items.orEmpty()
            if (jkRaw.isNotEmpty() || latRaw.isNotEmpty()) {
                val merged = GlobalSearchMatcher.mergeResults(filter.query, jkRaw, latRaw)
                registerPairsFromGlobalItems(merged)
                return@runCatching GlobalSearchPage(
                    items = merged,
                    currentPage = filter.page,
                    hasNextPage = secJk?.hasNextPage == true || secLat?.hasNextPage == true,
                    jkHasNextPage = secJk?.hasNextPage == true,
                    latHasNextPage = secLat?.hasNextPage == true,
                    jkRawItems = jkRaw,
                    latRawItems = latRaw
                )
            }
        }

        val items = mainPage.items.map { summary ->
            val cachedAudio = detailAudioCache[summary.slug]
            val isDub = summary.hasDub || summary.slug in dubSlugs || (cachedAudio?.second == true)
            val isSub = summary.hasSub || (cachedAudio?.first == true) || !isDub
            val enriched = summary.copy(
                hasSub = isSub,
                hasDub = isDub,
                pairedSubSlug = if (isSub) summary.slug else "",
                pairedDubSlug = if (isDub) summary.slug else ""
            )
            com.example.model.GlobalSearchItem(
                id = "ag_${summary.slug}",
                title = GlobalSearchMatcher.cleanDisplayTitle(summary.title),
                coverUrl = summary.coverUrl,
                type = summary.type,
                status = summary.status,
                episodeBadge = summary.episodeBadge,
                jkAnime = if (enriched.hasSub) enriched else null,
                latAnime = if (enriched.hasDub) enriched else null
            )
        }
        GlobalSearchPage(
            items = items,
            currentPage = filter.page,
            hasNextPage = mainPage.hasNextPage,
            jkHasNextPage = mainPage.hasNextPage,
            latHasNextPage = false,
            jkRawItems = mainPage.items,
            latRawItems = mainPage.items.filter { it.hasDub || it.slug in dubSlugs }
        )
    }

    suspend fun getUnifiedHomeFeed(forceRefresh: Boolean = false): Result<HomeFeed> =
        getHomeFeed(_selectedProvider.value, forceRefresh = forceRefresh)

    suspend fun getUnifiedHomeSupplementarySections(
        forceRefresh: Boolean = false
    ): HomeSupplementarySections =
        getHomeSupplementarySections(_selectedProvider.value, forceRefresh = forceRefresh)

    suspend fun findCounterpartSlug(
        slug: String,
        title: String,
        provider: AnimeProvider
    ): Pair<AnimeProvider, String>? {
        val cleanSlug = slug.trim().trim('/')
        if (cleanSlug.isBlank()) return null

        pairedCounterpartProviderCache["${provider.id}:$cleanSlug"]?.let { pair ->
            val sameSeriesAndSeason = GlobalSearchMatcher.haveSameSeasonOrSeriesIdentity(
                titleA = title.ifBlank { cleanSlug.replace('-', ' ') },
                slugA = cleanSlug,
                titleB = title.ifBlank { pair.second.replace('-', ' ') },
                slugB = pair.second
            )
            if (sameSeriesAndSeason && (pair.first != provider || pair.second != cleanSlug)) {
                return pair
            }
        }

        val cached = pairedCounterpartSlugCache["${provider.id}:$cleanSlug"]
        if (!cached.isNullOrBlank() && cached != cleanSlug) {
            val sameSeriesAndSeason = GlobalSearchMatcher.haveSameSeasonOrSeriesIdentity(
                titleA = title.ifBlank { cleanSlug.replace('-', ' ') },
                slugA = cleanSlug,
                titleB = title.ifBlank { cached.replace('-', ' ') },
                slugB = cached
            )
            if (sameSeriesAndSeason) {
                return provider to cached
            }
        }

        val targetProvider = when (provider) {
            AnimeProvider.JKANIME -> AnimeProvider.LATANIME
            AnimeProvider.LATANIME -> AnimeProvider.JKANIME
            AnimeProvider.ANIMEGRATIS -> {
                if (cleanSlug.endsWith("-latino", true) || cleanSlug.endsWith("-doblado", true)) {
                    AnimeProvider.JKANIME
                } else {
                    AnimeProvider.LATANIME
                }
            }
        }
        val query = GlobalSearchMatcher.cleanDisplayTitle(title).ifBlank { cleanSlug.replace('-', ' ') }
        val candidates = runCatching {
            withTimeoutOrNull(4_500L) {
                browseDirectory(DirectoryFilter(query = query, provider = targetProvider)).getOrNull()?.items.orEmpty()
            }
        }.getOrNull().orEmpty()
        val match = candidates.firstOrNull { cand ->
            GlobalSearchMatcher.areLikelySameAnime(title, cleanSlug, cand.title, cand.slug) &&
                GlobalSearchMatcher.haveSameSeasonOrSeriesIdentity(title, cleanSlug, cand.title, cand.slug)
        }
        if (match != null) {
            pairedCounterpartProviderCache["${provider.id}:$cleanSlug"] = targetProvider to match.slug
            pairedCounterpartSlugCache["${provider.id}:$cleanSlug"] = match.slug
            return targetProvider to match.slug
        }
        return null
    }

    suspend fun getAnimeNews(
        category: NewsCategory = NewsCategory.ALL,
        page: Int = 1,
        forceRefresh: Boolean = false
    ): Result<AnimeNewsPage> = runCatching {
        val safePage = page.coerceAtLeast(1)
        val cacheKey = "${category.id}:$safePage"
        if (!forceRefresh) {
            val cached = newsCache[cacheKey]
            if (cached != null && System.currentTimeMillis() - cached.cachedAtMs < 300_000L) {
                return@runCatching cached.value
            }
        }

        val base = SomosKudasaiParser.BASE_URL
        val referer = "$base/"
        var lastNetworkError: Throwable? = null

        // 1) Try WordPress REST API directly (NO JKAnime Cloudflare bridge)
        val wpCatId = if (category != NewsCategory.ALL) resolveWpCategoryId(category) else null
        if (category == NewsCategory.ALL || wpCatId != null) {
            val catParam = wpCatId?.let { "&categories=$it" }.orEmpty()
            val wpUrls = listOf(
                "$base/wp-json/wp/v2/posts?per_page=20&page=$safePage&_embed$catParam",
                "$base/wp-json/wp/v2/posts?per_page=20&page=$safePage$catParam"
            )
            for (wpUrl in wpUrls) {
                val wpRaw = runCatching {
                    httpClient.fetchDirectText(
                        url = wpUrl,
                        referer = referer,
                        acceptHeader = "application/json,text/plain,*/*"
                    )
                }.onFailure { lastNetworkError = it }.getOrNull().orEmpty()
                if (wpRaw.trimStart().startsWith("[")) {
                    val parsed = SomosKudasaiParser.parseWpRestJson(
                        jsonRaw = wpRaw,
                        category = if (wpCatId != null) NewsCategory.ALL else category,
                        currentPage = safePage,
                        perPage = 20
                    ).copy(category = category)
                    if (parsed.articles.isNotEmpty()) {
                        newsCache[cacheKey] = TimedCacheEntry(parsed, System.currentTimeMillis())
                        return@runCatching parsed
                    }
                }
            }
        }

        // 2) Try RSS / Atom feeds directly
        val rssUrls = buildList {
            if (category == NewsCategory.ALL) {
                add(if (safePage > 1) "$base/feed/?paged=$safePage" else "$base/feed/")
                add(if (safePage > 1) "$base/noticias/feed/?paged=$safePage" else "$base/noticias/feed/")
            } else {
                val seg = category.pathSegment.trim('/')
                add(if (safePage > 1) "$base/$seg/feed/?paged=$safePage" else "$base/$seg/feed/")
                if (category.wpSlug.isNotBlank()) {
                    add(if (safePage > 1) "$base/category/${category.wpSlug}/feed/?paged=$safePage" else "$base/category/${category.wpSlug}/feed/")
                }
                add(if (safePage > 1) "$base/feed/?paged=$safePage" else "$base/feed/")
            }
        }.distinct()

        for (rssUrl in rssUrls) {
            val xml = runCatching {
                httpClient.fetchDirectText(
                    url = rssUrl,
                    referer = referer,
                    acceptHeader = "application/rss+xml,application/atom+xml,application/xml,text/xml,*/*;q=0.8"
                )
            }.onFailure { lastNetworkError = it }.getOrNull().orEmpty()
            if (xml.contains("<item", ignoreCase = true) || xml.contains("<entry", ignoreCase = true)) {
                val isCategoryFeed = category != NewsCategory.ALL && (
                    rssUrl.contains("/${category.pathSegment}/", ignoreCase = true) ||
                        (category.wpSlug.isNotBlank() && rssUrl.contains("/${category.wpSlug}/", ignoreCase = true))
                    )
                val parsed = SomosKudasaiParser.parseRssFeed(
                    xmlRaw = xml,
                    category = if (isCategoryFeed) NewsCategory.ALL else category,
                    currentPage = safePage
                ).copy(category = category)
                if (parsed.articles.isNotEmpty()) {
                    newsCache[cacheKey] = TimedCacheEntry(parsed, System.currentTimeMillis())
                    return@runCatching parsed
                }
            }
        }

        // 3) Fallback to direct HTML parsing (never triggers JKAnime CloudflareWebBridge)
        val htmlUrls = buildList {
            if (category == NewsCategory.ALL) {
                add(if (safePage > 1) "$base/page/$safePage/" else "$base/")
                add(if (safePage > 1) "$base/noticias/page/$safePage/" else "$base/noticias/")
            } else {
                val seg = category.pathSegment.trim('/')
                add(if (safePage > 1) "$base/$seg/page/$safePage/" else "$base/$seg/")
                if (category.wpSlug.isNotBlank()) {
                    add(if (safePage > 1) "$base/${category.wpSlug}/page/$safePage/" else "$base/${category.wpSlug}/")
                }
                add(if (safePage > 1) "$base/page/$safePage/" else "$base/")
            }
        }.distinct()

        for (htmlUrl in htmlUrls) {
            val html = runCatching {
                httpClient.fetchDirectText(url = htmlUrl, referer = referer)
            }.onFailure { lastNetworkError = it }.getOrNull().orEmpty()

            if (html.isNotBlank()) {
                val isCategoryPage = category != NewsCategory.ALL && (
                    htmlUrl.contains("/${category.pathSegment}", ignoreCase = true) ||
                        (category.wpSlug.isNotBlank() && htmlUrl.contains("/${category.wpSlug}", ignoreCase = true))
                    )
                val parsedHtml = SomosKudasaiParser.parseNewsHtml(
                    html = html,
                    category = if (isCategoryPage) NewsCategory.ALL else category,
                    currentPage = safePage
                ).copy(category = category)
                if (parsedHtml.articles.isNotEmpty()) {
                    newsCache[cacheKey] = TimedCacheEntry(parsedHtml, System.currentTimeMillis())
                    return@runCatching parsedHtml
                }
            }
        }

        if (lastNetworkError != null) {
            throw java.io.IOException("No se pudieron cargar las noticias de somoskudasai.com.", lastNetworkError)
        }
        AnimeNewsPage(
            articles = emptyList(),
            category = category,
            currentPage = safePage,
            hasNextPage = false
        )
    }

    private suspend fun resolveWpCategoryId(category: NewsCategory): Int? {
        if (category == NewsCategory.ALL || category.wpSlug.isBlank()) return null
        wpCategoryIdsCache[category.wpSlug]?.let { return it }

        return wpCategoryMutex.withLock {
            wpCategoryIdsCache[category.wpSlug]?.let { return@withLock it }
            val slugsToTry = listOf(
                category.wpSlug,
                category.pathSegment.substringAfterLast('/')
            ).distinct().filter { it.isNotBlank() }

            for (slug in slugsToTry) {
                val url = "${SomosKudasaiParser.BASE_URL}/wp-json/wp/v2/categories?slug=${URLEncoder.encode(slug, "UTF-8")}"
                val raw = runCatching {
                    httpClient.fetchDirectText(
                        url = url,
                        referer = "${SomosKudasaiParser.BASE_URL}/",
                        acceptHeader = "application/json,text/plain,*/*"
                    )
                }.getOrNull().orEmpty()
                if (raw.trimStart().startsWith("[")) {
                    val foundId = runCatching {
                        KitsuneJson.parseToJsonElement(raw).jsonArray
                            .firstOrNull()?.jsonObject
                            ?.get("id")?.jsonPrimitive?.intOrNull
                    }.getOrNull()
                    if (foundId != null && foundId > 0) {
                        wpCategoryIdsCache[category.wpSlug] = foundId
                        return@withLock foundId
                    }
                }
            }
            null
        }
    }

    suspend fun getAnimeNewsDetail(article: AnimeNewsArticle): Result<AnimeNewsDetail> = runCatching {
        val cached = newsDetailCache[article.url]
        if (cached != null && System.currentTimeMillis() - cached.cachedAtMs < 600_000L) {
            return@runCatching cached.value
        }

        val fetchedHtml = runCatching {
            httpClient.fetchDirectText(article.url, referer = "${SomosKudasaiParser.BASE_URL}/")
        }.getOrNull().orEmpty()

        val detail = if (fetchedHtml.isNotBlank()) {
            SomosKudasaiParser.parseArticleDetail(article, fetchedHtml)
        } else if (article.contentParagraphs.isNotEmpty() || article.summary.isNotBlank()) {
            AnimeNewsDetail(
                article = article,
                paragraphs = article.contentParagraphs.ifEmpty { listOf(article.summary) },
                inlineImages = emptyList()
            )
        } else {
            throw IllegalStateException("No se pudo cargar la noticia desde SomosKudasai.")
        }

        newsDetailCache[article.url] = TimedCacheEntry(detail, System.currentTimeMillis())
        detail
    }

    private suspend fun browseJkAnimeDirectory(filter: DirectoryFilter): DirectoryPage {
        val base = AnimeProvider.ANIMEGRATIS.baseUrl
        val isDubDir = filter.audio.equals("dub", ignoreCase = true)
        val dirPath = if (isDubDir) "$base/directorio/doblado" else "$base/directorio"
        val referer = dirPath
        val q = filter.query.trim()

        if (q.isNotBlank()) {
            val encoded = URLEncoder.encode(q, "UTF-8")
            val candidateUrls = buildList {
                if (filter.page == 1 && !isDubDir && filter.type.isBlank() && filter.status.isBlank() && filter.genre.isBlank()) {
                    add("$base/api/animes/search?q=$encoded&limit=30")
                }
                add(buildAnimeGratisDirectoryUrl(dirPath, filter, includeQuery = true))
                if (filter.page == 1) {
                    add("$dirPath?q=$encoded")
                    if (!isDubDir) {
                        add("$base/directorio/doblado?q=$encoded")
                    }
                }
            }.distinct()

            var lastCloudflareError: CloudflareBlockedException? = null
            for (candidateUrl in candidateUrls) {
                val isApi = candidateUrl.contains("/api/animes/search")
                val body = try {
                    if (isApi) {
                        httpClient.fetchJsonOrText(candidateUrl, referer = "$base/")
                    } else {
                        httpClient.fetchHtml(candidateUrl, referer = referer)
                    }
                } catch (cf: CloudflareBlockedException) {
                    lastCloudflareError = cf
                    continue
                } catch (_: Throwable) {
                    continue
                }
                val candIsDub = isDubDir || candidateUrl.contains("/directorio/doblado")
                val parsed = JkAnimeParser.parseDirectoryOrSearch(body, filter.page, isDubDirectory = candIsDub)
                if (parsed.items.isNotEmpty()) {
                    return enrichDirectoryCovers(applyClientSideFilters(parsed, filter, allowMissingTypeBadge = true))
                }
            }

            // Headless WebView fallback if search results are hydrated dynamically
            val renderUrl = buildAnimeGratisDirectoryUrl(dirPath, filter, includeQuery = true)
            val rendered = runCatching {
                httpClient.fetchRenderedHtml(renderUrl, referer = referer) { candidate ->
                    JkAnimeParser.parseDirectoryOrSearch(candidate, filter.page, isDubDirectory = isDubDir).items.isNotEmpty()
                }
            }.getOrNull()
            if (!rendered.isNullOrBlank()) {
                val parsed = JkAnimeParser.parseDirectoryOrSearch(rendered, filter.page, isDubDirectory = isDubDir)
                if (parsed.items.isNotEmpty()) {
                    return enrichDirectoryCovers(applyClientSideFilters(parsed, filter, allowMissingTypeBadge = true))
                }
            }

            if (lastCloudflareError != null) {
                throw lastCloudflareError
            }
            return DirectoryPage(items = emptyList(), currentPage = filter.page, hasNextPage = false)
        }

        val isGenreQuery = filter.genre.isNotBlank()
        val isUnfilteredFirstPage = filter.page == 1 && filter.type.isBlank() && filter.status.isBlank() && filter.genre.isBlank()
        val dirKey = if (isDubDir) "dub" else "all"
        val genreKeys = if (isGenreQuery) genreLookupKeys(filter.genre) else emptyList()
        val typeLower = filter.type.trim().lowercase()
        val isMovieQuery = typeLower in setOf("peliculas", "pelicula", "movie")
        val isOvaQuery = typeLower in setOf("ovas", "ova")

        // Exact canonical animegratis.net directory routes:
        //   Películas -> https://animegratis.net/directorio?type=movie
        //   OVAs      -> https://animegratis.net/directorio?type=ova
        if (isMovieQuery) {
            return fetchExactTypedDirectory(
                filter = filter,
                targetType = "movie",
                defaultLabel = "Película",
                dirPath = dirPath,
                referer = referer,
                isDubDir = isDubDir
            )
        }
        if (isOvaQuery) {
            return fetchExactTypedDirectory(
                filter = filter,
                targetType = "ova",
                defaultLabel = "OVA",
                dirPath = dirPath,
                referer = referer,
                isDubDir = isDubDir
            )
        }

        val candidateUrls = buildJkDirectoryCandidateUrls(filter).toMutableList()
        val triedUrls = linkedSetOf<String>()
        val non404Candidates = mutableListOf<String>()
        var parsedAnyHtmlCards = false
        var lastParsed: DirectoryPage? = null
        var unconfirmedGenreFallback: DirectoryPage? = null
        var firstUnconfirmedGenreSlugs: List<String>? = null
        var bestCompletedFallback: DirectoryPage? = null
        var firstUnconfirmedCompletedSlugs: List<String>? = null
        val accumulatedCompleted = linkedMapOf<String, AnimeSummary>()
        var lastCloudflareError: CloudflareBlockedException? = null
        val isCompletedQuery = filter.status.trim().lowercase() in setOf("finalizado", "finalizados", "concluido")
        val isStrictStatusQuery = isCompletedQuery ||
            filter.status.trim().lowercase() in setOf("emision", "en-emision", "estreno", "proximamente")

        var cursor = 0
        while (cursor < candidateUrls.size) {
            val candidateUrl = candidateUrls[cursor++]
            if (!triedUrls.add(candidateUrl)) continue
            if (candidateUrl in deadUrlCache) continue
            val isApi = candidateUrl.contains("/api/")
            val html = try {
                if (isApi) {
                    httpClient.fetchJsonOrText(candidateUrl, referer = "$base/")
                } else {
                    httpClient.fetchHtml(candidateUrl, referer = referer)
                }
            } catch (cf: CloudflareBlockedException) {
                lastCloudflareError = cf
                if (!isApi) non404Candidates.add(candidateUrl)
                continue
            } catch (err: Throwable) {
                val msg = err.message.orEmpty()
                if (msg.contains("404") || msg.contains("410")) {
                    recordDeadUrl(candidateUrl)
                }
                continue
            }

            if (html.isBlank()) {
                recordDeadUrl(candidateUrl)
                continue
            }

            val lower = html.lowercase()
            if (!isApi && (lower.contains("<title>404") || lower.contains("página no encontrada") || lower.contains("not found</title>"))) {
                recordDeadUrl(candidateUrl)
                continue
            }
            var enqueuedBetterDynamicUrl = false
            if (!isApi) {
                non404Candidates.add(candidateUrl)
                JkAnimeParser.discoverNavSectionUrls(html).forEach { (k, v) ->
                    discoveredSectionUrls.putIfAbsent(k, v)
                }
                harvestGenreLinks(html)
            }

            if (!isApi && (candidateUrl.contains("/directorio") || lower.contains("<select"))) {
                val existingOpts = jkDirectoryFilterOptions
                val needsOpts = existingOpts == null ||
                    (isGenreQuery && existingOpts.genreValues.isEmpty() && existingOpts.genreUrls.isEmpty()) ||
                    (isCompletedQuery && existingOpts.statusValues.isEmpty())
                if (needsOpts) {
                    val opts = JkAnimeParser.parseDirectoryFilterOptions(html)
                    if (opts.typeValues.isNotEmpty() || opts.statusValues.isNotEmpty() || opts.genreValues.isNotEmpty() || opts.genreUrls.isNotEmpty()) {
                        jkDirectoryFilterOptions = mergeFilterOptions(existingOpts, opts)
                        opts.genreUrls.forEach { (k, v) ->
                            discoveredGenreUrls.putIfAbsent(k, v)
                            learnGenrePatternFromUrl(v)
                        }
                        // Immediately enqueue any newly discovered dynamic filter URLs ahead of generic guesses
                        val dynamicUrls = buildJkDirectoryCandidateUrls(filter).filter { it !in triedUrls && it !in candidateUrls && it !in deadUrlCache }
                        if (dynamicUrls.isNotEmpty()) {
                            candidateUrls.addAll(cursor, dynamicUrls)
                            if (isGenreQuery || isCompletedQuery) {
                                enqueuedBetterDynamicUrl = true
                            }
                        }
                    }
                }
            }

            val parsed = JkAnimeParser.parseDirectoryOrSearch(html, filter.page, isDubDirectory = isDubDir)
            if (isUnfilteredFirstPage && parsed.items.size >= 4) {
                unfilteredDirectoryBaseline[dirKey] = parsed.items.take(12).map { it.slug.lowercase() }
            }
            if (parsed.items.isNotEmpty()) {
                if (!isApi) parsedAnyHtmlCards = true

                if (isCompletedQuery) {
                    val baseline = unfilteredDirectoryBaseline[dirKey].orEmpty()
                    val matchesBaseline = filter.page == 1 && baseline.size >= 6 &&
                        matchesSlugBaseline(parsed.items, baseline)
                    val isConfirmedByHtml = !isApi && JkAnimeParser.htmlReflectsActiveStatus(html, "finalizado")
                    val isDedicatedCompletedRoute = Regex(
                        """/(?:finalizados?|concluidos?|completed|estado/finalizado)(?:$|[/?#])""",
                        RegexOption.IGNORE_CASE
                    ).containsMatchIn(candidateUrl) || (discoveredSectionUrls["finalizado"]?.let {
                        candidateUrl.startsWith(it, ignoreCase = true)
                    } == true)
                    val nonAiring = parsed.items.filter { item ->
                        !JkAnimeParser.isSectionPlaceholderItem(item.title, item.slug) &&
                            !JkAnimeParser.isUpcomingOrAiring(item)
                    }
                    val airingCount = parsed.items.count { JkAnimeParser.isUpcomingOrAiring(it) }
                    val explicitCompleted = nonAiring.filter { JkAnimeParser.isExplicitlyCompleted(it) }
                    explicitCompleted.forEach { item ->
                        accumulatedCompleted.putIfAbsent(
                            item.slug.lowercase(),
                            if (item.status.isBlank()) item.copy(status = "Finalizado") else item
                        )
                    }
                    val labeledNonAiring = nonAiring.map { item ->
                        if (item.status.isBlank()) item.copy(status = "Finalizado") else item
                    }
                    val hasMajorityCompleted = explicitCompleted.isNotEmpty() &&
                        explicitCompleted.size >= ((parsed.items.size + 1) / 2)
                    val isConfirmedRoute = isConfirmedByHtml || isDedicatedCompletedRoute || hasMajorityCompleted || isApi

                    if (labeledNonAiring.isNotEmpty() &&
                        airingCount * 2 <= parsed.items.size &&
                        (isConfirmedRoute || !matchesBaseline || explicitCompleted.size >= 3) &&
                        labeledNonAiring.size > (bestCompletedFallback?.items?.size ?: 0)
                    ) {
                        bestCompletedFallback = parsed.copy(items = labeledNonAiring)
                    }
                    if (matchesBaseline && !isConfirmedByHtml && !hasMajorityCompleted) {
                        continue
                    }
                    if (enqueuedBetterDynamicUrl && !isConfirmedByHtml && !isDedicatedCompletedRoute && explicitCompleted.size < 4) {
                        if (firstUnconfirmedCompletedSlugs == null) {
                            firstUnconfirmedCompletedSlugs = parsed.items.take(12).map { it.slug.lowercase() }
                        }
                        continue
                    }
                    if (isConfirmedRoute && labeledNonAiring.isNotEmpty()) {
                        recordLearnedFilterUrl(filter, candidateUrl)
                        return enrichDirectoryCovers(parsed.copy(items = labeledNonAiring))
                    }
                    val differsFromUnconfirmed = firstUnconfirmedCompletedSlugs != null &&
                        !matchesSlugBaseline(parsed.items, firstUnconfirmedCompletedSlugs!!)
                    if (!matchesBaseline && labeledNonAiring.size >= 4 && airingCount * 3 <= parsed.items.size &&
                        (differsFromUnconfirmed || (baseline.size >= 6 && !matchesBaseline) || explicitCompleted.size >= 3)
                    ) {
                        recordLearnedFilterUrl(filter, candidateUrl)
                        return enrichDirectoryCovers(parsed.copy(items = labeledNonAiring))
                    }
                    if (firstUnconfirmedCompletedSlugs == null && nonAiring.isNotEmpty()) {
                        firstUnconfirmedCompletedSlugs = parsed.items.take(12).map { it.slug.lowercase() }
                    }
                    continue
                }

                val filtered = applyClientSideFilters(parsed, filter, allowMissingTypeBadge = true)
                if (filtered.items.isNotEmpty()) {
                    if (isGenreQuery) {
                        val baseline = unfilteredDirectoryBaseline[dirKey].orEmpty()
                        val matchesBaseline = filter.page == 1 && baseline.size >= 6 &&
                            matchesSlugBaseline(filtered.items, baseline)
                        val isConfirmedByHtml = !isApi && JkAnimeParser.htmlReflectsActiveGenre(html, genreKeys)
                        val isDedicatedGenreRoute = Regex("""/(?:generos?|genres?)/[^/?#]+""", RegexOption.IGNORE_CASE)
                            .containsMatchIn(candidateUrl)
                        val isExactDiscoveredGenreUrl = resolveDiscoveredGenreUrl(filter.genre)
                            ?.let { candidateUrl.startsWith(it, ignoreCase = true) } == true
                        val differsFromUnconfirmed = firstUnconfirmedGenreSlugs != null &&
                            !matchesSlugBaseline(filtered.items, firstUnconfirmedGenreSlugs!!)

                        if (matchesBaseline && !isConfirmedByHtml && !isExactDiscoveredGenreUrl) {
                            if (unconfirmedGenreFallback == null) unconfirmedGenreFallback = filtered
                            continue
                        }
                        if (enqueuedBetterDynamicUrl && !isConfirmedByHtml && !isDedicatedGenreRoute && !isExactDiscoveredGenreUrl) {
                            if (unconfirmedGenreFallback == null) unconfirmedGenreFallback = filtered
                            if (firstUnconfirmedGenreSlugs == null) {
                                firstUnconfirmedGenreSlugs = filtered.items.take(12).map { it.slug.lowercase() }
                            }
                            continue
                        }
                        if (filter.page == 1 && baseline.isEmpty() && !isConfirmedByHtml &&
                            !isDedicatedGenreRoute && !isExactDiscoveredGenreUrl && !isApi && !differsFromUnconfirmed
                        ) {
                            if (firstUnconfirmedGenreSlugs == null) {
                                firstUnconfirmedGenreSlugs = filtered.items.take(12).map { it.slug.lowercase() }
                                unconfirmedGenreFallback = filtered
                                if (cursor < candidateUrls.size) continue
                            } else {
                                if (cursor < candidateUrls.size) continue
                            }
                        }

                        if (!isApi && (isConfirmedByHtml || isDedicatedGenreRoute || isExactDiscoveredGenreUrl || differsFromUnconfirmed || (baseline.size >= 6 && !matchesBaseline))) {
                            learnGenrePatternFromUrl(candidateUrl)
                        }
                        return enrichDirectoryCovers(filtered)
                    }

                    return enrichDirectoryCovers(filtered)
                }
                if (lastParsed == null && !isStrictStatusQuery && !isGenreQuery) lastParsed = parsed
            }
        }

        // Skip slow WebView rendering whenever we already gathered solid matches from static HTML / API
        val skipWebRender = isCompletedQuery && (accumulatedCompleted.size >= 6 || (bestCompletedFallback?.items?.size ?: 0) >= 6)
        val maxRenderUrls = if (parsedAnyHtmlCards) 1 else 2
        val renderPool = non404Candidates
            .ifEmpty { candidateUrls.filterNot { it.contains("/api/") || it in deadUrlCache } }
            .distinct()
            .take(maxRenderUrls)
        if (!skipWebRender && (lastParsed == null || lastParsed.items.isEmpty())) {
            val baselineForRender = unfilteredDirectoryBaseline[dirKey].orEmpty()
                .ifEmpty {
                    if (isCompletedQuery) firstUnconfirmedCompletedSlugs.orEmpty() else firstUnconfirmedGenreSlugs.orEmpty()
                }
            for (fallbackUrl in renderPool) {
                val rendered = runCatching {
                    httpClient.fetchRenderedHtml(fallbackUrl, referer = referer) { candidate ->
                        val p = JkAnimeParser.parseDirectoryOrSearch(candidate, filter.page, isDubDirectory = isDubDir)
                        if (p.items.isEmpty()) {
                            false
                        } else if (isGenreQuery && filter.page == 1 && baselineForRender.size >= 6) {
                            !matchesSlugBaseline(p.items, baselineForRender) ||
                                JkAnimeParser.htmlReflectsActiveGenre(candidate, genreKeys)
                        } else if (isCompletedQuery && filter.page == 1 && baselineForRender.size >= 6) {
                            !matchesSlugBaseline(p.items, baselineForRender) ||
                                JkAnimeParser.htmlReflectsActiveStatus(candidate, "finalizado")
                        } else {
                            true
                        }
                    }
                }.getOrNull()
                if (!rendered.isNullOrBlank()) {
                    harvestGenreLinks(rendered)
                    if (fallbackUrl.contains("/directorio") || rendered.contains("<select", ignoreCase = true)) {
                        val opts = JkAnimeParser.parseDirectoryFilterOptions(rendered)
                        if (opts.typeValues.isNotEmpty() || opts.statusValues.isNotEmpty() || opts.genreValues.isNotEmpty() || opts.genreUrls.isNotEmpty()) {
                            jkDirectoryFilterOptions = mergeFilterOptions(jkDirectoryFilterOptions, opts)
                        }
                    }
                    val parsed = JkAnimeParser.parseDirectoryOrSearch(rendered, filter.page, isDubDirectory = isDubDir)
                    if (parsed.items.isNotEmpty()) {
                        if (isCompletedQuery) {
                            val baseline = unfilteredDirectoryBaseline[dirKey].orEmpty()
                            val isConfirmedByHtml = JkAnimeParser.htmlReflectsActiveStatus(rendered, "finalizado")
                            val nonAiring = parsed.items.filter { item ->
                                !JkAnimeParser.isSectionPlaceholderItem(item.title, item.slug) &&
                                    !JkAnimeParser.isUpcomingOrAiring(item)
                            }.map { if (it.status.isBlank()) it.copy(status = "Finalizado") else it }
                            val explicitCompleted = nonAiring.filter { JkAnimeParser.isExplicitlyCompleted(it) }
                            explicitCompleted.forEach { accumulatedCompleted.putIfAbsent(it.slug.lowercase(), it) }
                            val stillUnfiltered = filter.page == 1 && baseline.size >= 6 &&
                                matchesSlugBaseline(parsed.items, baseline) && !isConfirmedByHtml &&
                                explicitCompleted.size < (parsed.items.size + 1) / 2
                            if (stillUnfiltered) continue
                            if (nonAiring.isNotEmpty()) {
                                recordLearnedFilterUrl(filter, fallbackUrl)
                                return enrichDirectoryCovers(parsed.copy(items = nonAiring))
                            }
                            continue
                        }
                        val filtered = applyClientSideFilters(parsed, filter, allowMissingTypeBadge = true)
                        if (filtered.items.isNotEmpty()) {
                            if (isGenreQuery) {
                                val baseline = unfilteredDirectoryBaseline[dirKey].orEmpty()
                                val stillUnfiltered = filter.page == 1 && baseline.size >= 6 &&
                                    matchesSlugBaseline(filtered.items, baseline) &&
                                    !JkAnimeParser.htmlReflectsActiveGenre(rendered, genreKeys)
                                if (stillUnfiltered) continue
                                learnGenrePatternFromUrl(fallbackUrl)
                                return enrichDirectoryCovers(filtered)
                            }
                            return enrichDirectoryCovers(filtered)
                        }
                        if (lastParsed == null && !isStrictStatusQuery && !isGenreQuery) lastParsed = parsed
                    }
                }
            }
        }

        if (lastCloudflareError != null &&
            (lastParsed == null || lastParsed.items.isEmpty()) &&
            accumulatedCompleted.isEmpty() &&
            bestCompletedFallback == null
        ) {
            throw lastCloudflareError
        }

        if (isCompletedQuery) {
            if (accumulatedCompleted.size >= 4) {
                val merged = (accumulatedCompleted.values + bestCompletedFallback?.items.orEmpty())
                    .distinctBy { it.slug.lowercase() }
                return enrichDirectoryCovers(
                    DirectoryPage(
                        items = merged,
                        currentPage = filter.page,
                        hasNextPage = bestCompletedFallback?.hasNextPage == true && merged.size >= 8
                    )
                )
            }
            bestCompletedFallback?.takeIf { it.items.isNotEmpty() }?.let { best ->
                val merged = (accumulatedCompleted.values + best.items).distinctBy { it.slug.lowercase() }
                return enrichDirectoryCovers(best.copy(items = merged))
            }
            if (filter.page == 1 && !isGenreQuery && filter.type.isBlank()) {
                val cachedHomeCompleted = buildList {
                    supplementarySectionsCache[AnimeProvider.ANIMEGRATIS]?.value?.completed?.let(::addAll)
                    lastHomeHtmlCache?.second?.let { addAll(JkAnimeParser.parseHomeCompleted(it)) }
                }.filterNot {
                    JkAnimeParser.isSectionPlaceholderItem(it.title, it.slug) || JkAnimeParser.isUpcomingOrAiring(it)
                }.map { if (it.status.isBlank()) it.copy(status = "Finalizado") else it }
                    .distinctBy { it.slug.lowercase() }
                if (cachedHomeCompleted.isNotEmpty()) {
                    return enrichDirectoryCovers(DirectoryPage(cachedHomeCompleted, filter.page, hasNextPage = false))
                }
            }
            if (accumulatedCompleted.isNotEmpty()) {
                return enrichDirectoryCovers(DirectoryPage(accumulatedCompleted.values.toList(), filter.page, false))
            }
            return DirectoryPage(emptyList(), filter.page, false)
        }

        // If a genre query matched an unfiltered baseline everywhere, return empty instead of misleading unfiltered animes
        if (isGenreQuery) {
            val baseline = unfilteredDirectoryBaseline[dirKey].orEmpty()
            val fallback = unconfirmedGenreFallback
            if (fallback != null && (baseline.size < 6 || !matchesSlugBaseline(fallback.items, baseline))) {
                return enrichDirectoryCovers(fallback)
            }
            return DirectoryPage(emptyList(), filter.page, false)
        }

        return enrichDirectoryCovers(lastParsed ?: DirectoryPage(emptyList(), filter.page, false))
    }

    /**
     * Fetches the exact canonical animegratis.net directory URL for Películas (`?type=movie`)
     * or OVAs (`?type=ova`). Handles both SSR and client-side JS-hydrated pages without ever
     * inventing alternate URLs or padding results with unrelated series.
     */
    private suspend fun fetchExactTypedDirectory(
        filter: DirectoryFilter,
        targetType: String,
        defaultLabel: String,
        dirPath: String,
        referer: String,
        isDubDir: Boolean
    ): DirectoryPage {
        val dirKey = if (isDubDir) "dub" else "all"
        val typeKey = "$dirKey:$targetType"
        val exactUrl = (if (filter.page > 1) typedNextPageUrls["$typeKey:${filter.page}"] else null)
            ?: buildAnimeGratisDirectoryUrl(
                dirPath = dirPath,
                filter = filter,
                typeOverride = targetType
            )

        fun isExplicitTargetMatch(item: AnimeSummary): Boolean {
            return if (targetType == "movie") {
                JkAnimeParser.isExplicitlyMovie(item) || JkAnimeParser.hasMovieTitleHint(item)
            } else {
                JkAnimeParser.isExplicitlyOva(item) || JkAnimeParser.hasOvaTitleHint(item)
            }
        }

        fun isConflictingItem(item: AnimeSummary): Boolean {
            return if (targetType == "movie") {
                if (JkAnimeParser.isExplicitlyNonMovieType(item.type)) return true
                val slugKey = item.slug.trim().lowercase()
                if (slugKey in verifiedNonMovieSlugs) return true
                if (JkAnimeParser.isExplicitlyMovie(item)) {
                    val epCount = JkAnimeParser.extractEpisodeCountHint(item)
                    JkAnimeParser.isAiringStatus(item) || (epCount != null && epCount >= 10)
                } else {
                    isKnownOrLikelyNonMovie(item)
                }
            } else {
                JkAnimeParser.isLikelySeriesNotOva(item)
            }
        }

        fun hasMajorityExplicitType(raw: List<AnimeSummary>): Boolean {
            if (raw.isEmpty()) return false
            val matches = raw.count { item ->
                if (targetType == "movie") {
                    JkAnimeParser.isExplicitlyMovie(item)
                } else {
                    JkAnimeParser.isExplicitlyOva(item)
                }
            }
            return matches * 2 >= raw.size
        }

        fun isPageContaminated(raw: List<AnimeSummary>): Boolean {
            if (raw.isEmpty()) return false
            val explicitStrict = raw.count { item ->
                if (targetType == "movie") JkAnimeParser.isExplicitlyMovie(item) else JkAnimeParser.isExplicitlyOva(item)
            }
            if (explicitStrict * 2 >= raw.size) return false
            val conflicts = raw.count(::isConflictingItem)
            return (raw.size >= 4 && (conflicts >= 4 || conflicts * 4 >= raw.size)) ||
                (raw.size in 2..3 && conflicts >= 2)
        }

        fun isDuplicateOfTypedPage1(raw: List<AnimeSummary>, page1Slugs: List<String>): Boolean {
            if (filter.page <= 1 || raw.isEmpty() || page1Slugs.isEmpty()) return false
            if (matchesSlugBaseline(raw, page1Slugs)) return true
            val p1Set = page1Slugs.toHashSet()
            val overlap = raw.count { it.slug.lowercase() in p1Set }
            return overlap * 10 >= raw.size * 9
        }

        fun normalizeItems(raw: List<AnimeSummary>, onlyExplicit: Boolean = false): List<AnimeSummary> {
            return raw
                .asSequence()
                .filterNot { JkAnimeParser.isSectionPlaceholderItem(it.title, it.slug) }
                .filterNot(::isConflictingItem)
                .filter { !onlyExplicit || isExplicitTargetMatch(it) }
                .distinctBy { it.slug.lowercase() }
                .map { item ->
                    if (item.type.isBlank() || item.type.equals("Anime", ignoreCase = true)) {
                        item.copy(type = defaultLabel)
                    } else {
                        item
                    }
                }
                .toList()
        }

        fun finalizePage(
            rawHtml: String,
            parsed: DirectoryPage,
            rawNonPlaceholder: List<AnimeSummary>,
            onlyExplicit: Boolean = false
        ): DirectoryPage {
            val normalized = normalizeItems(rawNonPlaceholder, onlyExplicit = onlyExplicit)
            if (filter.page == 1 && normalized.isNotEmpty()) {
                typedPage1Baseline[typeKey] = normalized.take(24).map { it.slug.lowercase() }
            }
            val nextUrl = JkAnimeParser.extractNextTypedPageUrl(rawHtml, filter.page, targetType)
            if (!nextUrl.isNullOrBlank()) {
                typedNextPageUrls["$typeKey:${filter.page + 1}"] = nextUrl
            }
            val droppedTooMany = rawNonPlaceholder.size >= 4 && normalized.size * 2 < rawNonPlaceholder.size
            val hasNext = parsed.hasNextPage &&
                normalized.isNotEmpty() &&
                !onlyExplicit &&
                !(filter.page > 1 && droppedTooMany)
            return enrichDirectoryCovers(
                parsed.copy(items = normalized, hasNextPage = hasNext)
            )
        }

        suspend fun ensureUnfilteredBaseline(pageNum: Int): List<String> {
            val key = if (pageNum <= 1) dirKey else "$dirKey:p$pageNum"
            unfilteredDirectoryBaseline[key]?.takeIf { it.size >= 6 }?.let { return it }
            val url = if (pageNum <= 1) dirPath else "$dirPath?page=$pageNum"
            val html = runCatching {
                withTimeoutOrNull(4_500L) {
                    httpClient.fetchHtml(url, referer = dirPath)
                }
            }.getOrNull().orEmpty()
            if (html.isNotBlank()) {
                val p = JkAnimeParser.parseDirectoryOrSearch(html, pageNum, isDubDirectory = isDubDir)
                if (p.items.size >= 6) {
                    val slugs = p.items.take(12).map { it.slug.lowercase() }
                    unfilteredDirectoryBaseline[key] = slugs
                    return slugs
                }
            }
            return unfilteredDirectoryBaseline[key].orEmpty()
        }

        var cfError: CloudflareBlockedException? = null
        val staticHtml = try {
            httpClient.fetchHtml(exactUrl, referer = referer)
        } catch (cf: CloudflareBlockedException) {
            cfError = cf
            null
        } catch (_: Throwable) {
            null
        }

        val page1TypedSlugs = if (filter.page > 1) typedPage1Baseline[typeKey].orEmpty() else emptyList()
        var baselinePage1 = unfilteredDirectoryBaseline[dirKey].orEmpty()
        var baselineSamePage = if (filter.page > 1) {
            unfilteredDirectoryBaseline["$dirKey:p${filter.page}"].orEmpty()
        } else {
            emptyList()
        }

        if (!staticHtml.isNullOrBlank()) {
            val parsed = JkAnimeParser.parseDirectoryOrSearch(staticHtml, filter.page, isDubDirectory = isDubDir)
            val rawNonPlaceholder = parsed.items.filterNot { JkAnimeParser.isSectionPlaceholderItem(it.title, it.slug) }
            val htmlConfirms = JkAnimeParser.htmlReflectsActiveType(staticHtml, targetType)
            val explicitOk = hasMajorityExplicitType(rawNonPlaceholder)
            val contaminated = isPageContaminated(rawNonPlaceholder)
            val repeatsPage1 = isDuplicateOfTypedPage1(rawNonPlaceholder, page1TypedSlugs)

            if (rawNonPlaceholder.isNotEmpty()) {
                // Fast path: static HTML already has explicit Movie/OVA badges on majority of cards
                if (explicitOk && !contaminated && !repeatsPage1) {
                    return finalizePage(staticHtml, parsed, rawNonPlaceholder)
                }
                // Check against unfiltered page-1 AND same-page baselines so page 2+ never dumps normal series
                if (!contaminated && !repeatsPage1) {
                    if (baselinePage1.size < 6) {
                        baselinePage1 = ensureUnfilteredBaseline(1)
                    }
                    if (filter.page > 1 && baselineSamePage.size < 6) {
                        baselineSamePage = ensureUnfilteredBaseline(filter.page)
                    }
                    val matchesUnfilteredP1 = baselinePage1.size >= 6 && matchesSlugBaseline(rawNonPlaceholder, baselinePage1)
                    val matchesUnfilteredSame = filter.page > 1 && baselineSamePage.size >= 6 &&
                        matchesSlugBaseline(rawNonPlaceholder, baselineSamePage)
                    if (!matchesUnfilteredP1 && !matchesUnfilteredSame) {
                        val cleaned = finalizePage(staticHtml, parsed, rawNonPlaceholder)
                        if (cleaned.items.isNotEmpty()) {
                            return cleaned
                        }
                    }
                }
            } else if (htmlConfirms && filter.page > 1) {
                return DirectoryPage(emptyList(), filter.page, hasNextPage = false)
            }
        }

        // Ensure baselines are populated before polling WebView so CSR hydration is verified for ALL pages
        if (baselinePage1.size < 6) {
            baselinePage1 = ensureUnfilteredBaseline(1)
        }
        if (filter.page > 1 && baselineSamePage.size < 6) {
            baselineSamePage = ensureUnfilteredBaseline(filter.page)
        }

        // Render the exact same canonical URL in WebView if static HTML was empty, CF-blocked, contaminated, or unfiltered CSR shell
        val renderedHtml = runCatching {
            httpClient.fetchRenderedHtml(exactUrl, referer = referer) { candidate ->
                val p = JkAnimeParser.parseDirectoryOrSearch(candidate, filter.page, isDubDirectory = isDubDir)
                val clean = p.items.filterNot { JkAnimeParser.isSectionPlaceholderItem(it.title, it.slug) }
                if (clean.isEmpty()) return@fetchRenderedHtml false
                if (hasMajorityExplicitType(clean) && !isDuplicateOfTypedPage1(clean, page1TypedSlugs)) {
                    return@fetchRenderedHtml true
                }
                if (isPageContaminated(clean)) return@fetchRenderedHtml false
                if (baselinePage1.size >= 6 && matchesSlugBaseline(clean, baselinePage1)) return@fetchRenderedHtml false
                if (filter.page > 1 && baselineSamePage.size >= 6 && matchesSlugBaseline(clean, baselineSamePage)) {
                    return@fetchRenderedHtml false
                }
                if (filter.page > 1 && isDuplicateOfTypedPage1(clean, page1TypedSlugs)) return@fetchRenderedHtml false
                true
            }
        }.getOrNull()

        if (!renderedHtml.isNullOrBlank()) {
            val parsed = JkAnimeParser.parseDirectoryOrSearch(renderedHtml, filter.page, isDubDirectory = isDubDir)
            val rawNonPlaceholder = parsed.items.filterNot { JkAnimeParser.isSectionPlaceholderItem(it.title, it.slug) }
            if (rawNonPlaceholder.isNotEmpty()) {
                val explicitOk = hasMajorityExplicitType(rawNonPlaceholder)
                val contaminated = isPageContaminated(rawNonPlaceholder)
                val repeatsPage1 = isDuplicateOfTypedPage1(rawNonPlaceholder, page1TypedSlugs)
                val matchesUnfilteredP1 = baselinePage1.size >= 6 && matchesSlugBaseline(rawNonPlaceholder, baselinePage1)
                val matchesUnfilteredSame = filter.page > 1 && baselineSamePage.size >= 6 &&
                    matchesSlugBaseline(rawNonPlaceholder, baselineSamePage)

                if (repeatsPage1) {
                    return DirectoryPage(emptyList(), filter.page, hasNextPage = false)
                }
                if (!explicitOk && (matchesUnfilteredP1 || matchesUnfilteredSame)) {
                    return DirectoryPage(emptyList(), filter.page, hasNextPage = false)
                }
                if (contaminated) {
                    if (filter.page > 1) {
                        // Server fell back to unfiltered series past the last typed page — stop cleanly
                        return DirectoryPage(emptyList(), filter.page, hasNextPage = false)
                    }
                    val strictOnly = finalizePage(renderedHtml, parsed, rawNonPlaceholder, onlyExplicit = true)
                    if (strictOnly.items.isNotEmpty()) return strictOnly
                    return DirectoryPage(emptyList(), filter.page, hasNextPage = false)
                }
                return finalizePage(renderedHtml, parsed, rawNonPlaceholder)
            }
        }

        if (cfError != null) throw cfError
        return DirectoryPage(emptyList(), filter.page, hasNextPage = false)
    }

    private fun enrichDirectoryCovers(page: DirectoryPage): DirectoryPage {
        val pid = AnimeProvider.ANIMEGRATIS.id
        page.items.forEach {
            if (it.coverUrl.isNotBlank()) coverCache["$pid:${it.slug}"] = it.coverUrl
        }
        return page.copy(
            items = page.items.map { item ->
                val cachedAudio = detailAudioCache[item.slug]
                val resolvedCover = item.coverUrl.ifBlank {
                    coverCache["$pid:${item.slug}"]
                        ?.takeIf { it.isNotBlank() }
                        ?: JkAnimeParser.defaultCoverUrl(item.slug)
                }
                val hasSub = item.hasSub || (cachedAudio?.first == true)
                val hasDub = item.hasDub || (cachedAudio?.second == true)
                if (resolvedCover != item.coverUrl || hasSub != item.hasSub || hasDub != item.hasDub) {
                    item.copy(
                        coverUrl = resolvedCover,
                        hasSub = hasSub,
                        hasDub = hasDub,
                        pairedSubSlug = if (hasSub) item.slug else item.pairedSubSlug,
                        pairedDubSlug = if (hasDub) item.slug else item.pairedDubSlug
                    )
                } else {
                    item
                }
            }
        )
    }

    private fun applyClientSideFilters(
        page: DirectoryPage,
        filter: DirectoryFilter,
        allowMissingTypeBadge: Boolean = true
    ): DirectoryPage {
        val qLower = filter.query.trim().lowercase()
        val typeFilter = filter.type.trim().lowercase()
        val statusFilter = filter.status.trim().lowercase()

        // Detect whether the server ignored ?status=finalizado or ?type=movie / ?type=ova and returned mostly mixed results
        val itemCount = page.items.size.coerceAtLeast(1)
        val airingCount = if (statusFilter in setOf("finalizado", "finalizados", "concluido")) {
            page.items.count { JkAnimeParser.isUpcomingOrAiring(it) }
        } else {
            0
        }
        val pageHasMixedUpcomingOrAiring = airingCount >= 4 || airingCount * 3 > itemCount
        val nonMovieCount = if (typeFilter in setOf("peliculas", "pelicula", "movie")) {
            page.items.count { isKnownOrLikelyNonMovie(it) }
        } else {
            0
        }
        val pageHasMixedNonMovies = nonMovieCount >= 4 || nonMovieCount * 3 > itemCount
        val nonOvaCount = if (typeFilter in setOf("ovas", "ova")) {
            page.items.count { JkAnimeParser.isExplicitlyNonOvaType(it.type) }
        } else {
            0
        }
        val pageHasMixedNonOvas = nonOvaCount >= 4 || nonOvaCount * 3 > itemCount

        val filtered = page.items.filter { item ->
            if (JkAnimeParser.isSectionPlaceholderItem(item.title, item.slug)) return@filter false

            val queryOk = if (qLower.isBlank()) {
                true
            } else {
                val titleLower = item.title.lowercase()
                val slugLower = item.slug.lowercase().replace('-', ' ')
                qLower.split(Regex("\\s+")).all { word ->
                    titleLower.contains(word) || slugLower.contains(word)
                }
            }

            val itemType = item.type.lowercase().trim()
            val isGenericOrBlankType = itemType.isBlank() ||
                itemType in setOf("latino", "sub", "subtitulado", "doblado", "castellano")
            val typeOk = when (typeFilter) {
                "" -> true
                "peliculas", "pelicula", "movie" -> {
                    when {
                        isKnownOrLikelyNonMovie(item) -> false
                        JkAnimeParser.isExplicitlyMovie(item) -> true
                        pageHasMixedNonMovies -> false
                        else -> allowMissingTypeBadge && isGenericOrBlankType
                    }
                }
                "ovas", "ova" -> {
                    when {
                        JkAnimeParser.isExplicitlyNonOvaType(item.type) -> false
                        JkAnimeParser.isExplicitlyOva(item) || JkAnimeParser.hasOvaTitleHint(item) -> true
                        pageHasMixedNonOvas -> false
                        else -> allowMissingTypeBadge && isGenericOrBlankType
                    }
                }
                "animes", "anime", "tv" -> {
                    itemType.contains("anime") ||
                        itemType.contains("serie") ||
                        itemType.contains("tv") ||
                        isGenericOrBlankType
                }
                else -> true
            }

            val itemStatus = item.status.lowercase()
            val statusOk = when (statusFilter) {
                "" -> true
                "emision", "en-emision" -> itemStatus.isBlank() ||
                    itemStatus.contains("emisi") ||
                    itemStatus.contains("curso") ||
                    itemStatus.contains("airing") ||
                    itemStatus.contains("ongoing")
                "finalizado", "finalizados", "concluido" -> {
                    if (JkAnimeParser.isUpcomingOrAiring(item)) {
                        false
                    } else if (pageHasMixedUpcomingOrAiring) {
                        // Server ignored the status filter: only keep items explicitly tagged as finished
                        JkAnimeParser.isExplicitlyCompleted(item)
                    } else {
                        itemStatus.isBlank() || JkAnimeParser.isExplicitlyCompleted(item)
                    }
                }
                "estreno", "proximamente" -> itemStatus.contains("estren") ||
                    itemStatus.contains("próxim") ||
                    itemStatus.contains("proxim") ||
                    itemStatus.contains("upcoming") ||
                    itemStatus.contains("por estrenar")
                else -> true
            }

            queryOk && typeOk && statusOk
        }

        // If strict metadata filter wiped all items while query already matched, prefer non-empty query matches
        val finalItems = if (filtered.isEmpty() && qLower.isNotBlank()) {
            page.items.filter { item ->
                val titleLower = item.title.lowercase()
                val slugLower = item.slug.lowercase().replace('-', ' ')
                qLower.split(Regex("\\s+")).all { word ->
                    titleLower.contains(word) || slugLower.contains(word)
                }
            }.ifEmpty { page.items }
        } else {
            filtered
        }
        return page.copy(items = finalItems)
    }

    suspend fun getAnimeDetail(
        slug: String,
        provider: AnimeProvider = _selectedProvider.value,
        forceRefresh: Boolean = false
    ): Result<AnimeDetail> {
        val cacheKey = "${provider.id}:$slug"
        if (!forceRefresh) {
            val cached = animeDetailCache[cacheKey]
            if (cached != null && System.currentTimeMillis() - cached.cachedAtMs < 300_000L) {
                return Result.success(cached.value)
            }
        }
        return runCatching {
            when (provider) {
                AnimeProvider.JKANIME -> getSecondaryJkAnimeDetail(slug)
                AnimeProvider.LATANIME -> getSecondaryLatanimeDetail(slug)
                AnimeProvider.ANIMEGRATIS -> getJkAnimeDetail(slug)
            }
        }.onSuccess { detail ->
            if (animeDetailCache.size >= 36) {
                animeDetailCache.entries.minByOrNull { it.value.cachedAtMs }?.key?.let { oldest ->
                    animeDetailCache.remove(oldest)
                }
            }
            animeDetailCache[cacheKey] = TimedCacheEntry(detail, System.currentTimeMillis())
            if (provider == AnimeProvider.ANIMEGRATIS) {
                recordDetailFormatVerification(detail)
            }
        }
    }

    suspend fun getSimilarAnimes(detail: AnimeDetail): List<AnimeSummary> {
        val normalizedGenres = detail.genres
            .map { normalizeGenreKey(it) }
            .filter { it.isNotBlank() }
            .distinct()
            .take(2)

        val candidatesByGenre: List<List<AnimeSummary>> = if (normalizedGenres.isNotEmpty()) {
            coroutineScope {
                normalizedGenres.map { genreSlug ->
                    async {
                        runCatching {
                            browseDirectory(
                                DirectoryFilter(
                                    provider = detail.provider,
                                    genre = genreSlug,
                                    page = 1
                                )
                            ).getOrNull()?.items.orEmpty()
                        }.getOrDefault(emptyList())
                    }
                }.awaitAll()
            }
        } else {
            val typeFallback = if (detail.type.contains("pel", ignoreCase = true)) "peliculas" else "animes"
            listOf(
                runCatching {
                    browseDirectory(
                        DirectoryFilter(
                            provider = detail.provider,
                            type = typeFallback,
                            page = 1
                        )
                    ).getOrNull()?.items.orEmpty()
                }.getOrDefault(emptyList())
            )
        }

        val scoreMap = LinkedHashMap<String, Int>()
        val itemBySlug = LinkedHashMap<String, AnimeSummary>()
        candidatesByGenre.forEachIndexed { idx, list ->
            val genreWeight = if (idx == 0) 12 else 9
            list.forEach { item ->
                if (item.slug.equals(detail.slug, ignoreCase = true)) return@forEach
                val existing = itemBySlug[item.slug]
                if (existing == null || (existing.coverUrl.isBlank() && item.coverUrl.isNotBlank())) {
                    itemBySlug[item.slug] = item
                }
                val bonus = if (item.coverUrl.isNotBlank()) 2 else 0
                scoreMap[item.slug] = (scoreMap[item.slug] ?: 0) + genreWeight + bonus
            }
        }

        return itemBySlug.values
            .sortedByDescending { scoreMap[it.slug] ?: 0 }
            .take(12)
    }

    suspend fun getRelatedChronology(detail: AnimeDetail): List<AnimeRelation> {
        val cacheKey = "${detail.provider.id}:${detail.slug}"
        relationsCache[cacheKey]?.let { cached ->
            if (System.currentTimeMillis() - cached.cachedAtMs < 600_000L) {
                return cached.value
            }
        }

        val pid = detail.provider.id
        val bySlug = LinkedHashMap<String, AnimeRelation>()

        fun extractYearHint(vararg texts: String): Int? {
            for (t in texts) {
                val match = Regex("""\b(19[7-9]\d|20[0-3]\d)\b""").find(t)
                val y = match?.groupValues?.getOrNull(1)?.toIntOrNull()
                if (y != null) return y
            }
            return null
        }

        fun normalizeAccents(raw: String): String = raw.lowercase()
            .replace("á", "a").replace("é", "e").replace("í", "i")
            .replace("ó", "o").replace("ú", "u").replace("ñ", "n")

        fun canonicalCoreTitle(raw: String): String {
            return normalizeAccents(raw)
                .replace(Regex("""\(\s*(?:español\s+|espanol\s+|audio\s+)?(?:latino|castellano|sub\s+espanol|subtitulado|doblado|dub|sin\s+censura|uncensored|remastered|remasterizado|tv|hd)\s*\)"""), " ")
                .replace(Regex("""\[\s*(?:español\s+|espanol\s+|audio\s+)?(?:latino|castellano|sub\s+espanol|sin\s+censura|uncensored|hd|tv)\s*\]"""), " ")
                .replace(Regex("""\b(?:espanol\s+latino|audio\s+latino|latino|castellano|sub\s+espanol|sin\s+censura|uncensored|remastered|remasterizado)\b"""), " ")
                .replace(Regex("""[^a-z0-9\s]"""), " ")
                .replace(Regex("""\s+"""), " ")
                .trim()
        }

        val knownSameAnimeCores = buildSet {
            canonicalCoreTitle(detail.title).takeIf { it.length >= 3 }?.let(::add)
            canonicalCoreTitle(detail.slug.replace('-', ' ')).takeIf { it.length >= 3 }?.let(::add)
            detail.alternativeTitle
                .split(',', '/', ';', '|')
                .forEach { part ->
                    canonicalCoreTitle(part).takeIf { it.length >= 3 }?.let(::add)
                }
        }

        fun normalizeTitleWords(raw: String): List<String> = normalizeAccents(raw)
            .replace(Regex("""[^a-z0-9\s]"""), " ")
            .split(Regex("""\s+"""))
            .filter { it.length >= 2 }

        fun stripFranchiseBaseQuery(rawTitle: String): String {
            var q = rawTitle
                .replace(Regex("""\(\s*(?:español\s+|espanol\s+|audio\s+)?(?:latino|castellano|sub\s+espa[nñ]ol|sin\s+censura)\s*\)""", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("""\b(?:final\s+season|the\s+final\s+chapters?)\b""", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("""\b(?:\d+(?:st|nd|rd|th)\s+season|season\s+\d+|temporada\s+\d+|parte?\s+\d+|cour\s+\d+|s\d+)\b""", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("""\b(?:shippuden|brotherhood|super|kai|next\s+generations?|zero)\b""", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("""\b(?:latino|castellano|sub\s+espanol|sub\s+español|movie|pelicula|película|ova|oad)\b""", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("""\s+(?:II|III|IV|V|VI)\b"""), " ")
                .replace(Regex("""\s+\d{1,2}\s*$"""), " ")
                .replace(Regex("""[:\-–]+\s*$"""), " ")
                .replace(Regex("""\s+"""), " ")
                .trim()
            val words = q.split(' ').filter { it.isNotBlank() }
            if (words.size > 4) {
                q = words.take(3).joinToString(" ")
            }
            return q
        }

        fun computeChronologyRank(title: String, typeText: String = ""): Int {
            val l = normalizeAccents(title)
            val t = normalizeAccents(typeText)
            if ("spin" in t || "historia paralela" in t || Regex("""\b(?:spin-?off|gaiden|alternative|side\s+story|junior\s+high|chibi|mini)\b""").containsMatchIn(l)) {
                return 600
            }
            if ("pel" in t || "movie" in t || Regex("""\b(?:pelicula|movie|film|gekijouban)\b""").containsMatchIn(l)) return 500
            if ("ova" in t || "oad" in t || "especial" in t || Regex("""\b(?:ova|oad|especial|special)\b""").containsMatchIn(l)) return 550
            if (Regex("""\b(?:zero|episode\s*0|episodio\s*0|origin|first|beginning|precuela)\b|\s+0\s*$""").containsMatchIn(l)) return 20
            var rank = when {
                Regex("""\bfinal\s+season\b|\bthe\s+final\b|\bfinal\s+chapters?\b""").containsMatchIn(l) -> 900
                Regex("""\b(?:5th\s+season|season\s*5|temporada\s*5|s5|v)\b|\s+5\s*$""").containsMatchIn(l) -> 450
                Regex("""\b(?:4th\s+season|season\s*4|temporada\s*4|s4|iv)\b|\s+4\s*$""").containsMatchIn(l) -> 400
                Regex("""\b(?:3rd\s+season|season\s*3|temporada\s*3|s3|iii)\b|\s+3\s*$""").containsMatchIn(l) -> 300
                Regex("""\b(?:2nd\s+season|second\s+season|season\s*2|temporada\s*2|s2|ii|shippuden|brotherhood|after\s+story|next\s+generations?|thousand[- ]year\s+blood\s+war|sennen\s+kessen[- ]hen|arise\s+from\s+the\s+shadow|zoku|super|kai|daima)\b|\s+2\s*$""").containsMatchIn(l) -> 200
                Regex("""\b[a-z]+-hen\b""").containsMatchIn(l) -> 220
                else -> 100
            }
            if (Regex("""\b(?:part\s*2|parte\s*2|cour\s*2|2nd\s+cour)\b""").containsMatchIn(l)) {
                rank += 15
            }
            return rank
        }

        val currentRank = computeChronologyRank(detail.title, detail.type)

        fun isSameAnimeDuplicate(candTitle: String, candSlug: String, candRank: Int): Boolean {
            if (candRank != currentRank) return false
            val titleCore = canonicalCoreTitle(candTitle)
            val slugCore = canonicalCoreTitle(candSlug.replace('-', ' '))
            return titleCore in knownSameAnimeCores || slugCore in knownSameAnimeCores
        }

        // Seed with relations already scraped from the detail page HTML
        detail.relations.forEach { rel ->
            val cleanRelSlug = rel.slug.trim().trim('/')
            if (cleanRelSlug.isBlank() || cleanRelSlug.equals(detail.slug, ignoreCase = true)) return@forEach
            val rank = computeChronologyRank(rel.title, rel.relationType)
            if (rel.relationType == "Relacionado" && isSameAnimeDuplicate(rel.title, cleanRelSlug, rank)) {
                return@forEach
            }
            val cachedCover = rel.coverUrl.ifBlank { coverCache["$pid:$cleanRelSlug"].orEmpty() }
            bySlug[cleanRelSlug] = rel.copy(
                slug = cleanRelSlug,
                coverUrl = cachedCover,
                chronologyOrder = rank
            )
        }

        val hasExplicitPrequelOrSequel = bySlug.values.any {
            it.relationType == "Precuela" || it.relationType == "Secuela"
        }

        if (!hasExplicitPrequelOrSequel) {
            val baseQuery = stripFranchiseBaseQuery(detail.title)
            val baseWords = normalizeTitleWords(baseQuery).filter { it.length >= 3 }
            if (baseQuery.length >= 3 && baseWords.isNotEmpty()) {
                val searchResults = withTimeoutOrNull(8_000L) {
                    runCatching {
                        browseDirectory(
                            DirectoryFilter(
                                query = baseQuery,
                                provider = detail.provider,
                                page = 1
                            )
                        ).getOrNull()?.items.orEmpty()
                    }.getOrDefault(emptyList())
                }.orEmpty()

                val currentYear = extractYearHint(detail.airedInfo, detail.title, detail.status)
                val baseCorePrefix = canonicalCoreTitle(baseQuery)

                searchResults.forEach { item ->
                    val itemSlug = item.slug.trim().trim('/')
                    if (itemSlug.isBlank() || itemSlug.equals(detail.slug, ignoreCase = true)) return@forEach

                    val candCore = canonicalCoreTitle(item.title)
                    val candWords = (normalizeTitleWords(item.title) + normalizeTitleWords(itemSlug.replace('-', ' '))).toSet()
                    val firstMatch = baseWords.first() in candWords
                    val matchCount = baseWords.count { it in candWords }
                    val strongOverlap = when {
                        baseWords.size == 1 -> candCore == baseCorePrefix || candCore.startsWith("$baseCorePrefix ")
                        baseWords.size <= 3 -> matchCount == baseWords.size
                        else -> firstMatch && matchCount >= ((baseWords.size * 3) / 5).coerceAtLeast(2)
                    }
                    if (!strongOverlap) return@forEach

                    val candRank = computeChronologyRank(item.title, item.type)
                    if (isSameAnimeDuplicate(item.title, itemSlug, candRank)) return@forEach

                    val candYear = extractYearHint(item.episodeBadge, item.status, item.title)

                    val classifiedType = when {
                        candRank == 600 -> "Spin-off"
                        candRank == 500 -> "Película"
                        candRank == 550 -> "OVA / Especial"
                        candRank < currentRank -> "Precuela"
                        candRank > currentRank -> "Secuela"
                        candYear != null && currentYear != null && candYear < currentYear -> "Precuela"
                        candYear != null && currentYear != null && candYear > currentYear -> "Secuela"
                        else -> "Relacionado"
                    }

                    // Never pollute "Secuelas y precuelas" with generic search-only "Relacionado" entries
                    // (which are almost always alternative titles or dub variants).
                    if (classifiedType == "Relacionado") return@forEach

                    val existing = bySlug[itemSlug]
                    val resolvedCover = item.coverUrl.ifBlank { coverCache["$pid:$itemSlug"].orEmpty() }
                    if (existing == null) {
                        bySlug[itemSlug] = AnimeRelation(
                            slug = itemSlug,
                            title = item.title,
                            coverUrl = resolvedCover,
                            relationType = classifiedType,
                            chronologyOrder = candRank,
                            yearHint = candYear,
                            provider = detail.provider
                        )
                    } else {
                        bySlug[itemSlug] = existing.copy(
                            coverUrl = existing.coverUrl.ifBlank { resolvedCover },
                            yearHint = existing.yearHint ?: candYear,
                            relationType = if (existing.relationType == "Relacionado") {
                                classifiedType
                            } else {
                                existing.relationType
                            }
                        )
                    }
                }
            }
        }

        val typePriority = mapOf(
            "Precuela" to 0,
            "Secuela" to 1,
            "Película" to 2,
            "Spin-off" to 3,
            "OVA / Especial" to 4,
            "Relacionado" to 5
        )
        val sorted = bySlug.values
            .sortedWith(
                compareBy<AnimeRelation>(
                    { typePriority[it.relationType] ?: 6 },
                    { it.chronologyOrder },
                    { it.yearHint ?: Int.MAX_VALUE },
                    { it.title }
                )
            )
            .take(12)

        if (relationsCache.size >= 32) {
            relationsCache.entries.minByOrNull { it.value.cachedAtMs }?.key?.let { oldest ->
                relationsCache.remove(oldest)
            }
        }
        relationsCache[cacheKey] = TimedCacheEntry(sorted, System.currentTimeMillis())
        return sorted
    }

    private suspend fun getJkAnimeDetail(slug: String): AnimeDetail {
        val base = AnimeProvider.ANIMEGRATIS.baseUrl
        val detailUrl = JkAnimeParser.animePageUrl(slug)
        val html = httpClient.fetchHtml(detailUrl, referer = "$base/")
        harvestGenreLinks(html)
        var parsed = JkAnimeParser.parseAnimeDetail(slug, html)

        val defaultCover = JkAnimeParser.defaultCoverUrl(slug)
        val pid = AnimeProvider.ANIMEGRATIS.id
        val cachedCover = coverCache["$pid:$slug"]?.takeIf { it.isNotBlank() }

        if (parsed.episodes.isEmpty()) {
            val rendered = runCatching {
                httpClient.fetchRenderedHtml(detailUrl, referer = "$base/") { candidate ->
                    JkAnimeParser.parseAnimeDetail(slug, candidate).episodes.isNotEmpty()
                }
            }.getOrNull()
            if (!rendered.isNullOrBlank()) {
                val renderedParsed = JkAnimeParser.parseAnimeDetail(slug, rendered)
                val bestCover = when {
                    parsed.coverUrl.isNotBlank() && parsed.coverUrl != defaultCover -> parsed.coverUrl
                    renderedParsed.coverUrl.isNotBlank() && renderedParsed.coverUrl != defaultCover -> renderedParsed.coverUrl
                    else -> parsed.coverUrl.ifBlank { renderedParsed.coverUrl }
                }
                parsed = parsed.copy(
                    episodes = if (renderedParsed.episodes.size > parsed.episodes.size) renderedParsed.episodes else parsed.episodes,
                    pageRanges = if (renderedParsed.pageRanges.size > parsed.pageRanges.size) renderedParsed.pageRanges else parsed.pageRanges,
                    coverUrl = bestCover,
                    synopsis = parsed.synopsis.ifBlank { renderedParsed.synopsis },
                    genres = parsed.genres.ifEmpty { renderedParsed.genres },
                    relations = parsed.relations.ifEmpty { renderedParsed.relations },
                    hasDub = parsed.hasDub || renderedParsed.hasDub,
                    hasCastellano = parsed.hasCastellano || renderedParsed.hasCastellano
                )
            }
        }

        val resolvedCover = when {
            parsed.coverUrl.isNotBlank() && parsed.coverUrl != defaultCover -> parsed.coverUrl
            cachedCover != null && cachedCover != defaultCover -> cachedCover
            parsed.coverUrl.isNotBlank() -> parsed.coverUrl
            cachedCover != null -> cachedCover
            else -> defaultCover
        }
        if (resolvedCover != parsed.coverUrl) {
            parsed = parsed.copy(coverUrl = resolvedCover)
        }
        if (resolvedCover.isNotBlank() && (cachedCover == null || resolvedCover != defaultCover)) {
            coverCache["$pid:$slug"] = resolvedCover
        }
        detailAudioCache[slug] = parsed.hasSub to (parsed.hasDub || parsed.hasCastellano)
        if (parsed.episodes.isNotEmpty()) {
            episodeUrlCache["$pid:$slug"] = parsed.episodes.associate { it.number to it.url }
            maxEpisodeCache["$pid:$slug"] = parsed.episodes.maxOf { it.number }
            detailKnownExhaustiveCache["$pid:$slug"] = true
        }
        return parsed
    }

    private suspend fun getSecondaryJkAnimeDetail(slug: String): AnimeDetail {
        val base = AnimeProvider.JKANIME.baseUrl
        val detailUrl = JkAnimeLegacyParser.animePageUrl(slug)
        val html = httpClient.fetchHtml(detailUrl, referer = "$base/")
        var parsed = JkAnimeLegacyParser.parseAnimeDetail(slug, html)
        if (parsed.animeId.isNotBlank() && parsed.episodes.isEmpty()) {
            val firstPage = fetchEpisodesPageResult(slug, parsed.animeId, 1, AnimeProvider.JKANIME).getOrNull()
            if (firstPage != null && firstPage.episodes.isNotEmpty()) {
                parsed = parsed.copy(episodes = firstPage.episodes)
            }
        }
        val pid = AnimeProvider.JKANIME.id
        if (parsed.coverUrl.isNotBlank()) coverCache["$pid:$slug"] = parsed.coverUrl
        if (parsed.episodes.isNotEmpty()) {
            episodeUrlCache["$pid:$slug"] = parsed.episodes.associate { it.number to it.url }
            maxEpisodeCache["$pid:$slug"] = parsed.episodes.maxOf { it.number }
            detailKnownExhaustiveCache["$pid:$slug"] = parsed.pageRanges.size <= 1
        }
        return parsed
    }

    private suspend fun getSecondaryLatanimeDetail(slug: String): AnimeDetail {
        val base = AnimeProvider.LATANIME.baseUrl
        val detailUrl = LatanimeParser.animePageUrl(slug)
        val html = httpClient.fetchHtml(detailUrl, referer = "$base/")
        var parsed = LatanimeParser.parseAnimeDetail(slug, html)
        if (parsed.episodes.isEmpty()) {
            val rendered = runCatching {
                httpClient.fetchRenderedHtml(detailUrl, referer = "$base/") { candidate ->
                    LatanimeParser.parseAnimeDetail(slug, candidate).episodes.isNotEmpty()
                }
            }.getOrNull()
            if (!rendered.isNullOrBlank()) {
                val rParsed = LatanimeParser.parseAnimeDetail(slug, rendered)
                if (rParsed.episodes.isNotEmpty()) parsed = rParsed
            }
        }
        val pid = AnimeProvider.LATANIME.id
        if (parsed.coverUrl.isNotBlank()) coverCache["$pid:$slug"] = parsed.coverUrl
        if (parsed.episodes.isNotEmpty()) {
            episodeUrlCache["$pid:$slug"] = parsed.episodes.associate { it.number to it.url }
            maxEpisodeCache["$pid:$slug"] = parsed.episodes.maxOf { it.number }
            detailKnownExhaustiveCache["$pid:$slug"] = true
        }
        return parsed
    }

    suspend fun fetchEpisodesPage(
        slug: String,
        animeId: String,
        page: Int,
        provider: AnimeProvider = AnimeProvider.ANIMEGRATIS
    ): Result<List<EpisodeItem>> = fetchEpisodesPageResult(slug, animeId, page, provider).map { it.episodes }

    suspend fun fetchEpisodesPageResult(
        slug: String,
        animeId: String,
        page: Int,
        provider: AnimeProvider = AnimeProvider.ANIMEGRATIS
    ): Result<JkAnimeParser.EpisodePageResult> = runCatching {
        if (provider == AnimeProvider.JKANIME && animeId.isNotBlank()) {
            val base = AnimeProvider.JKANIME.baseUrl
            val ajaxUrl = "$base/ajax/pagination_episodes/$animeId/$page/"
            val body = runCatching {
                httpClient.fetchJsonOrText(ajaxUrl, referer = JkAnimeLegacyParser.animePageUrl(slug))
            }.getOrDefault("")
            val parsed = JkAnimeLegacyParser.parseEpisodesPageResult(slug, body)
            if (parsed.episodes.isNotEmpty()) {
                return@runCatching parsed
            }
        }
        val detail = getAnimeDetail(slug, provider).getOrNull()
        val all = detail?.episodes.orEmpty()
        val pageSize = 24
        val start = ((page - 1).coerceAtLeast(0)) * pageSize
        val slice = if (start < all.size) all.subList(start, minOf(start + pageSize, all.size)) else emptyList()
        JkAnimeParser.EpisodePageResult(
            episodes = slice,
            hasNextPage = start + pageSize < all.size
        )
    }

    fun buildDefaultEpisodeUrl(
        slug: String,
        episodeNumber: Int,
        provider: AnimeProvider = AnimeProvider.ANIMEGRATIS
    ): String = when (provider) {
        AnimeProvider.JKANIME -> JkAnimeLegacyParser.episodePageUrl(slug, episodeNumber)
        AnimeProvider.LATANIME -> LatanimeParser.episodePageUrl(slug, episodeNumber)
        AnimeProvider.ANIMEGRATIS -> JkAnimeParser.episodePageUrl(slug, episodeNumber)
    }

    private fun extractEpisodeFromProviderUrl(rawUrl: String, provider: AnimeProvider): Pair<String, Int>? {
        val clean = rawUrl.trim()
        if (clean.isBlank()) return null
        return when (provider) {
            AnimeProvider.JKANIME -> {
                val m = Regex("""https?://(?:www\.)?jkanime\.net/([^/]+)/(\d+)""", RegexOption.IGNORE_CASE).find(clean)
                    ?: return null
                val s = m.groupValues[1].trim()
                val n = m.groupValues[2].toIntOrNull() ?: return null
                s to n
            }
            AnimeProvider.LATANIME -> LatanimeParser.extractEpisodeFromUrl(clean)
            AnimeProvider.ANIMEGRATIS -> {
                val m = Regex("""/anime/([^/]+)/episodio-(\d+)""", RegexOption.IGNORE_CASE).find(clean)
                    ?: return null
                val s = m.groupValues[1].trim()
                val n = m.groupValues[2].toIntOrNull() ?: return null
                s to n
            }
        }
    }

    suspend fun resolveEpisodeUrl(
        slug: String,
        episodeNumber: Int,
        provider: AnimeProvider = AnimeProvider.ANIMEGRATIS,
        explicitUrl: String = ""
    ): String {
        val expectedHost = when (provider) {
            AnimeProvider.JKANIME -> "jkanime.net"
            AnimeProvider.LATANIME -> "latanime.org"
            AnimeProvider.ANIMEGRATIS -> "animegratis.net"
        }
        if (explicitUrl.isNotBlank() && explicitUrl.contains(expectedHost, ignoreCase = true)) {
            val extracted = extractEpisodeFromProviderUrl(explicitUrl, provider)
            if (extracted == null) {
                return explicitUrl
            } else {
                val (extSlug, extEp) = extracted
                val sameSeriesAndSeason = GlobalSearchMatcher.haveSameSeasonOrSeriesIdentity(
                    titleA = slug.replace('-', ' '),
                    slugA = slug,
                    titleB = extSlug.replace('-', ' '),
                    slugB = extSlug
                )
                if (sameSeriesAndSeason && extEp == episodeNumber) {
                    return explicitUrl
                }
            }
        }
        val cacheKey = "${provider.id}:$slug"
        val cached = episodeUrlCache[cacheKey]?.get(episodeNumber)
        if (!cached.isNullOrBlank()) {
            val extracted = extractEpisodeFromProviderUrl(cached, provider)
            if (extracted == null || (extracted.second == episodeNumber && GlobalSearchMatcher.haveSameSeasonOrSeriesIdentity(
                    titleA = slug.replace('-', ' '),
                    slugA = slug,
                    titleB = extracted.first.replace('-', ' '),
                    slugB = extracted.first
                ))
            ) {
                return cached
            }
        }
        return buildDefaultEpisodeUrl(slug, episodeNumber, provider)
    }

    suspend fun getEpisodePlaybackInfo(
        slug: String,
        episodeNumber: Int,
        provider: AnimeProvider = AnimeProvider.ANIMEGRATIS,
        episodeUrl: String = ""
    ): Result<com.example.model.EpisodePlaybackInfo> = runCatching {
        val targetUrl = resolveEpisodeUrl(slug, episodeNumber, provider, episodeUrl)
        val referer = when (provider) {
            AnimeProvider.JKANIME -> JkAnimeLegacyParser.animePageUrl(slug)
            AnimeProvider.LATANIME -> LatanimeParser.animePageUrl(slug)
            AnimeProvider.ANIMEGRATIS -> JkAnimeParser.animePageUrl(slug)
        }
        val html = httpClient.fetchHtml(targetUrl, referer = referer)
        var effectiveHtml = html
        var servers = when (provider) {
            AnimeProvider.JKANIME -> JkAnimeLegacyParser.parseEpisodeServers(html, targetUrl)
            AnimeProvider.LATANIME -> LatanimeParser.parseEpisodeServers(html, targetUrl)
            AnimeProvider.ANIMEGRATIS -> JkAnimeParser.parseEpisodeServers(html, targetUrl)
        }
        var pageHasNextHint = when (provider) {
            AnimeProvider.JKANIME -> JkAnimeLegacyParser.parseHasNextEpisode(html, slug, episodeNumber)
            AnimeProvider.LATANIME -> LatanimeParser.parseHasNextEpisode(html, slug, episodeNumber)
            AnimeProvider.ANIMEGRATIS -> JkAnimeParser.parseHasNextEpisode(html, slug, episodeNumber)
        }

        val expectsDub = provider == AnimeProvider.ANIMEGRATIS && detailAudioCache[slug]?.second == true
        val initialAltUrls = if (provider == AnimeProvider.ANIMEGRATIS) {
            JkAnimeParser.parseAlternateLanguageEpisodeUrls(effectiveHtml, targetUrl)
        } else {
            emptyList()
        }
        val missingExpectedDub = expectsDub &&
            servers.none { it.audioType.equals("dub", true) || it.audioType.equals("castellano", true) } &&
            initialAltUrls.isEmpty()

        if (servers.isEmpty() || missingExpectedDub) {
            val baseCount = servers.size
            val rendered = runCatching {
                httpClient.fetchRenderedHtml(targetUrl, referer = referer) { candidate ->
                    val parsed = when (provider) {
                        AnimeProvider.JKANIME -> JkAnimeLegacyParser.parseEpisodeServers(candidate, targetUrl)
                        AnimeProvider.LATANIME -> LatanimeParser.parseEpisodeServers(candidate, targetUrl)
                        AnimeProvider.ANIMEGRATIS -> JkAnimeParser.parseEpisodeServers(candidate, targetUrl)
                    }
                    if (baseCount == 0) {
                        parsed.isNotEmpty()
                    } else {
                        parsed.size > baseCount ||
                            parsed.any { it.audioType.equals("dub", true) || it.audioType.equals("castellano", true) } ||
                            (provider == AnimeProvider.ANIMEGRATIS &&
                                JkAnimeParser.parseAlternateLanguageEpisodeUrls(candidate, targetUrl).isNotEmpty())
                    }
                }
            }.getOrNull()
            if (!rendered.isNullOrBlank()) {
                val renderedServers = when (provider) {
                    AnimeProvider.JKANIME -> JkAnimeLegacyParser.parseEpisodeServers(rendered, targetUrl)
                    AnimeProvider.LATANIME -> LatanimeParser.parseEpisodeServers(rendered, targetUrl)
                    AnimeProvider.ANIMEGRATIS -> JkAnimeParser.parseEpisodeServers(rendered, targetUrl)
                }
                if (renderedServers.size >= servers.size) {
                    effectiveHtml = rendered
                    servers = renderedServers
                }
                if (pageHasNextHint == null) {
                    pageHasNextHint = when (provider) {
                        AnimeProvider.JKANIME -> JkAnimeLegacyParser.parseHasNextEpisode(rendered, slug, episodeNumber)
                        AnimeProvider.LATANIME -> LatanimeParser.parseHasNextEpisode(rendered, slug, episodeNumber)
                        AnimeProvider.ANIMEGRATIS -> JkAnimeParser.parseHasNextEpisode(rendered, slug, episodeNumber)
                    }
                }
            }
        }

        // Fetch any alternate-language episode tab links (?lang=, ?audio=, /episodio-N-latino, etc.) on AnimeGratis
        val altLangUrls = if (provider == AnimeProvider.ANIMEGRATIS) {
            JkAnimeParser.parseAlternateLanguageEpisodeUrls(effectiveHtml, targetUrl)
        } else {
            emptyList()
        }
        if (altLangUrls.isNotEmpty()) {
            val existingAudioTypes = servers
                .map { it.audioType.trim().lowercase() }
                .filter { it.isNotBlank() }
                .toMutableSet()
            val merged = servers.toMutableList()
            val urlToIdx = linkedMapOf<String, Int>()
            fun normEmbedKey(raw: String): String = raw.trim()
                .lowercase()
                .removePrefix("https://")
                .removePrefix("http://")
                .trimEnd('/')

            merged.forEachIndexed { i, s ->
                urlToIdx[normEmbedKey(s.decodedEmbedUrl.ifBlank { s.rawUrl })] = i
            }

            for ((altAudio, altUrl) in altLangUrls) {
                val normAudio = altAudio.trim().lowercase()
                if (normAudio.isNotBlank() && normAudio in existingAudioTypes) continue
                val altExtracted = extractEpisodeFromProviderUrl(altUrl, AnimeProvider.ANIMEGRATIS)
                if (altExtracted != null) {
                    val sameSeriesAndSeason = GlobalSearchMatcher.haveSameSeasonOrSeriesIdentity(
                        titleA = slug.replace('-', ' '),
                        slugA = slug,
                        titleB = altExtracted.first.replace('-', ' '),
                        slugB = altExtracted.first
                    )
                    if (!sameSeriesAndSeason || altExtracted.second != episodeNumber) continue
                }
                val altHtml = runCatching {
                    httpClient.fetchHtml(altUrl, referer = targetUrl)
                }.getOrNull()
                if (altHtml.isNullOrBlank()) continue
                val altServers = JkAnimeParser.parseEpisodeServers(altHtml, altUrl)
                altServers.forEach { s ->
                    val parsedAudio = s.audioType.trim().lowercase()
                    val taggedAudio = when {
                        parsedAudio.isNotBlank() -> parsedAudio
                        else -> normAudio
                    }
                    val urlKey = normEmbedKey(s.decodedEmbedUrl.ifBlank { s.rawUrl })
                    val existingIdx = urlToIdx[urlKey]
                    if (existingIdx != null) {
                        val existing = merged[existingIdx]
                        if (existing.audioType.isBlank() && taggedAudio.isNotBlank()) {
                            merged[existingIdx] = existing.copy(audioType = taggedAudio)
                            existingAudioTypes.add(taggedAudio)
                        }
                    } else {
                        val tagged = if (taggedAudio != s.audioType) s.copy(audioType = taggedAudio) else s
                        urlToIdx[urlKey] = merged.size
                        merged.add(tagged)
                        if (taggedAudio.isNotBlank()) existingAudioTypes.add(taggedAudio)
                    }
                }
            }
            servers = merged
        }

        // Secondary server fallback when AnimeGratis episode has no streams at all
        if (provider == AnimeProvider.ANIMEGRATIS && servers.isEmpty()) {
            val isDubSlug = slug.endsWith("-latino", true) || slug.endsWith("-doblado", true)
            val secondaryProv = if (isDubSlug) AnimeProvider.LATANIME else AnimeProvider.JKANIME
            val secMatch = runCatching {
                findCounterpartSlug(slug, slug.replace('-', ' '), AnimeProvider.ANIMEGRATIS)
            }.getOrNull()
            val secSlug = if (secMatch?.first == secondaryProv) secMatch.second else null
            if (!secSlug.isNullOrBlank() && GlobalSearchMatcher.haveSameSeasonOrSeriesIdentity(
                    titleA = slug.replace('-', ' '),
                    slugA = slug,
                    titleB = secSlug.replace('-', ' '),
                    slugB = secSlug
                )
            ) {
                val secUrl = buildDefaultEpisodeUrl(secSlug, episodeNumber, secondaryProv)
                val secHtml = runCatching { httpClient.fetchHtml(secUrl, referer = secondaryProv.baseUrl) }.getOrDefault("")
                val secServers = when (secondaryProv) {
                    AnimeProvider.JKANIME -> JkAnimeLegacyParser.parseEpisodeServers(secHtml, secUrl)
                    AnimeProvider.LATANIME -> LatanimeParser.parseEpisodeServers(secHtml, secUrl)
                    else -> emptyList()
                }
                if (secServers.isNotEmpty()) {
                    servers = secServers
                }
            }
        }

        val hasNext = checkHasNextEpisode(slug, episodeNumber, provider, pageHasNextHint)
        com.example.model.EpisodePlaybackInfo(
            servers = servers,
            hasNextEpisode = hasNext,
            resolvedEpisodeUrl = targetUrl
        )
    }

    private suspend fun checkHasNextEpisode(
        slug: String,
        episodeNumber: Int,
        provider: AnimeProvider,
        pageHasNextHint: Boolean?
    ): Boolean {
        val key = "${provider.id}:$slug"
        val cachedMax = maxEpisodeCache[key]
        if (cachedMax != null && episodeNumber < cachedMax) return true
        if (detailKnownExhaustiveCache[key] == true && cachedMax != null) {
            return episodeNumber < cachedMax
        }
        if (pageHasNextHint == true) return true
        val detail = runCatching { getAnimeDetail(slug, provider).getOrNull() }.getOrNull()
        val detailMax = detail?.episodes?.maxOfOrNull { it.number } ?: 0
        if (detailMax > 0) {
            maxEpisodeCache[key] = detailMax
            return episodeNumber < detailMax
        }
        return pageHasNextHint ?: false
    }

    suspend fun resolveServerVideo(
        server: VideoServer,
        slug: String,
        episodeNumber: Int,
        provider: AnimeProvider = AnimeProvider.ANIMEGRATIS,
        episodeUrl: String = "",
        allowWebSniff: Boolean = false,
        forceWebSniff: Boolean = false
    ): Result<ResolvedVideo> = runCatching {
        val epUrl = resolveEpisodeUrl(slug, episodeNumber, provider, episodeUrl)
        streamResolver.resolve(
            server = server,
            episodePageUrl = epUrl,
            providerBaseUrl = provider.baseUrl,
            allowWebSniff = allowWebSniff,
            forceWebSniff = forceWebSniff
        )
    }

    suspend fun saveWatchProgress(entry: WatchHistoryEntry) {
        val profile = profileStore?.activeProfileFlow?.firstOrNull()
        val currentProfileId = profile?.id ?: ProfileStore.DEFAULT_PROFILE_ID
        val updatedEntry = entry.copy(profileId = currentProfileId)
        historyStore?.upsertProgress(updatedEntry)
        appContext?.let { ctx ->
            WidgetSnapshotStore.updateContinueWatching(
                context = ctx,
                profileName = profile?.name ?: "Otaku",
                latestEntry = updatedEntry
            )
        }
        val uid = currentSignedInUserId()
        val syncRepo = cloudSyncRepo
        if (uid != null && syncRepo != null) {
            val throttleKey = "${currentProfileId}:${updatedEntry.providerId}:${updatedEntry.animeSlug}:${updatedEntry.episodeNumber}"
            val now = System.currentTimeMillis()
            val lastSync = lastCloudHistorySyncAt[throttleKey] ?: 0L
            val nearEnd = updatedEntry.durationMs > 0L && updatedEntry.positionMs >= updatedEntry.durationMs - 20_000L
            if (now - lastSync >= 12_000L || nearEnd) {
                lastCloudHistorySyncAt[throttleKey] = now
                repositoryScope.launch {
                    syncRepo.upsertHistory(uid, updatedEntry)
                }
            }
        }
    }

    suspend fun removeWatchHistoryEntry(slug: String, episodeNumber: Int, providerId: String) {
        val currentProfileId = profileStore?.activeProfileFlow?.firstOrNull()?.id
            ?: ProfileStore.DEFAULT_PROFILE_ID
        historyStore?.removeEntry(currentProfileId, providerId, slug, episodeNumber)
        syncWidgetContinueWatching(currentProfileId)
        val uid = currentSignedInUserId()
        val syncRepo = cloudSyncRepo
        if (uid != null && syncRepo != null) {
            repositoryScope.launch {
                syncRepo.deleteHistoryEntry(uid, currentProfileId, providerId, slug, episodeNumber)
            }
        }
    }

    suspend fun clearWatchHistory() {
        val currentProfileId = profileStore?.activeProfileFlow?.firstOrNull()?.id
            ?: ProfileStore.DEFAULT_PROFILE_ID
        historyStore?.clearProfile(currentProfileId)
        syncWidgetContinueWatching(currentProfileId)
        val uid = currentSignedInUserId()
        val syncRepo = cloudSyncRepo
        if (uid != null && syncRepo != null) {
            repositoryScope.launch {
                syncRepo.clearProfileHistory(uid, currentProfileId)
            }
        }
    }

    private suspend fun syncWidgetContinueWatching(profileId: String) {
        val ctx = appContext ?: return
        val profileName = profileStore?.profilesFlow?.firstOrNull()
            ?.firstOrNull { it.id == profileId }?.name ?: "Otaku"
        val latestEntry = historyStore?.historyFlow?.firstOrNull()
            ?.firstOrNull { it.profileId == profileId }
        WidgetSnapshotStore.updateContinueWatching(
            context = ctx,
            profileName = profileName,
            latestEntry = latestEntry
        )
    }

    private fun harvestGenreLinks(html: String) {
        if (html.isBlank()) return
        val links = JkAnimeParser.discoverGenreLinks(html)
        links.forEach { (key, url) ->
            discoveredGenreUrls.putIfAbsent(key, url)
            val norm = normalizeGenreKey(key)
            if (norm.isNotBlank()) discoveredGenreUrls.putIfAbsent(norm, url)
            learnGenrePatternFromUrl(url)
        }
    }

    private fun learnGenrePatternFromUrl(url: String) {
        val qMatch = Regex("""[?&](genres?(?:\[\]|%5B%5D)?|generos?(?:\[\]|%5B%5D)?)=([^&#]+)""", RegexOption.IGNORE_CASE)
            .find(url)
        if (qMatch != null) {
            val param = qMatch.groupValues[1]
                .replace("%5B", "[", ignoreCase = true)
                .replace("%5D", "]", ignoreCase = true)
            if (param.isNotBlank()) learnedGenreParam = param
            return
        }
        val pMatch = Regex("""((?:/directorio)?/(?:generos?|genres?)/)[^/?#]+""", RegexOption.IGNORE_CASE)
            .find(url)
        if (pMatch != null) {
            learnedGenrePathPrefix = pMatch.groupValues[1].lowercase()
        }
    }

    private fun mergeFilterOptions(
        existing: JkAnimeParser.DirectoryFilterOptions?,
        incoming: JkAnimeParser.DirectoryFilterOptions
    ): JkAnimeParser.DirectoryFilterOptions {
        if (existing == null) return incoming
        return JkAnimeParser.DirectoryFilterOptions(
            typeParamName = if (incoming.typeValues.isNotEmpty()) incoming.typeParamName else existing.typeParamName,
            statusParamName = if (incoming.statusValues.isNotEmpty()) incoming.statusParamName else existing.statusParamName,
            genreParamName = if (incoming.genreValues.isNotEmpty() || incoming.genreUrls.isNotEmpty()) incoming.genreParamName else existing.genreParamName,
            typeValues = existing.typeValues + incoming.typeValues,
            statusValues = existing.statusValues + incoming.statusValues,
            genreValues = existing.genreValues + incoming.genreValues,
            genreUrls = existing.genreUrls + incoming.genreUrls
        )
    }

    private fun matchesSlugBaseline(items: List<AnimeSummary>, baseline: List<String>): Boolean {
        if (baseline.size < 6 || items.size < 6) return false
        val sampleSize = minOf(10, items.size, baseline.size)
        val itemSample = items.take(sampleSize).map { it.slug.lowercase() }
        val baseSample = baseline.take(sampleSize)
        val baseSet = baseline.toHashSet()
        val overlap = itemSample.count { it in baseSet }
        val top3Same = itemSample.take(3) == baseSample.take(3)
        return (overlap * 100 / sampleSize >= 90) || (top3Same && overlap * 100 / sampleSize >= 75)
    }

    private fun stripAccentsSimple(raw: String): String {
        return raw.trim().lowercase()
            .replace("á", "a").replace("à", "a").replace("ä", "a").replace("â", "a")
            .replace("é", "e").replace("è", "e").replace("ë", "e").replace("ê", "e")
            .replace("í", "i").replace("ì", "i").replace("ï", "i").replace("î", "i")
            .replace("ó", "o").replace("ò", "o").replace("ö", "o").replace("ô", "o").replace("ō", "o")
            .replace("ú", "u").replace("ù", "u").replace("ü", "u").replace("û", "u")
            .replace("ñ", "n")
    }

    private fun genreLookupKeys(rawGenre: String): List<String> {
        val norm = normalizeGenreKey(rawGenre)
        val extra = when (norm) {
            "accion" -> listOf("Acción", "accion", "Action", "action")
            "aventura" -> listOf("Aventura", "aventura", "Adventure", "adventure")
            "comedia" -> listOf("Comedia", "comedia", "Comedy", "comedy")
            "drama" -> listOf("Drama", "drama")
            "fantasia" -> listOf("Fantasía", "fantasia", "Fantasy", "fantasy")
            "romance" -> listOf("Romance", "romance")
            "sci-fi" -> listOf("Ciencia Ficción", "ciencia-ficcion", "ciencia ficcion", "Sci-Fi", "sci-fi", "scifi", "Science Fiction")
            "seinen" -> listOf("Seinen", "seinen")
            "shounen" -> listOf("Shounen", "shounen", "Shonen", "shonen", "Shōnen")
            "shoujo" -> listOf("Shoujo", "shoujo", "Shojo", "shojo", "Shōjo")
            "isekai" -> listOf("Isekai", "isekai")
            "sobrenatural" -> listOf("Sobrenatural", "sobrenatural", "Supernatural", "supernatural")
            "misterio" -> listOf("Misterio", "misterio", "Mystery", "mystery")
            "deportes" -> listOf("Deportes", "deportes", "Sports", "sports", "Deporte")
            "escolar" -> listOf("Escolar", "escolar", "School", "school", "Colegial")
            "terror" -> listOf("Terror", "terror", "Horror", "horror")
            "psicologico" -> listOf("Psicológico", "psicologico", "Psychological", "psychological")
            "recuentos-de-la-vida" -> listOf("Recuentos de la vida", "recuentos-de-la-vida", "Slice of Life", "slice-of-life", "Cosas de la vida")
            "suspense" -> listOf("Suspenso", "suspenso", "Suspense", "suspense", "Thriller", "thriller")
            "artes-marciales" -> listOf("Artes Marciales", "artes-marciales", "Martial Arts", "martial-arts")
            "historico" -> listOf("Histórico", "historico", "Historical", "historical")
            "musica" -> listOf("Música", "musica", "Music", "music")
            "superpoderes" -> listOf("Superpoderes", "superpoderes", "Super Power", "super-power")
            "magia" -> listOf("Magia", "magia", "Magic", "magic")
            "mecha" -> listOf("Mecha", "mecha")
            "militar" -> listOf("Militar", "militar", "Military", "military")
            "demonios" -> listOf("Demonios", "demonios", "Demons", "demons")
            "vampiros" -> listOf("Vampiros", "vampiros", "Vampire", "vampire", "Vampires")
            "juegos" -> listOf("Juegos", "juegos", "Game", "game", "Games")
            "ecchi" -> listOf("Ecchi", "ecchi")
            "harem" -> listOf("Harem", "harem")
            "parodia" -> listOf("Parodia", "parodia", "Parody", "parody")
            "policial" -> listOf("Policial", "policial", "Police", "police")
            "samurai" -> listOf("Samurái", "Samurai", "samurai")
            "espacial" -> listOf("Espacial", "espacial", "Space", "space")
            "josei" -> listOf("Josei", "josei")
            "infantil" -> listOf("Infantil", "infantil", "Kids", "kids")
            "gore" -> listOf("Gore", "gore")
            "fantasia-oscura" -> listOf("Fantasía Oscura", "fantasia-oscura", "Dark Fantasy", "dark-fantasy")
            else -> {
                val spacedTitle = norm.split("-").filter { it.isNotBlank() }
                    .joinToString(" ") { p -> p.replaceFirstChar { it.uppercaseChar() } }
                listOfNotNull(
                    spacedTitle.takeIf { it.isNotBlank() },
                    rawGenre.trim().takeIf { it.isNotBlank() },
                    norm.takeIf { it.isNotBlank() }
                )
            }
        }
        return (extra + listOf(rawGenre.trim(), norm))
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
    }

    private fun resolveDiscoveredGenreUrl(rawGenre: String): String? {
        if (discoveredGenreUrls.isEmpty() || rawGenre.isBlank()) return null
        val keys = genreLookupKeys(rawGenre)
        for (k in keys) {
            val low = stripAccentsSimple(k)
            discoveredGenreUrls[low]?.let { return it }
            discoveredGenreUrls[low.replace(" ", "-")]?.let { return it }
            val norm = normalizeGenreKey(k)
            discoveredGenreUrls[norm]?.let { return it }
        }
        return null
    }

    private fun buildAnimeGratisDirectoryUrl(
        dirPath: String,
        filter: DirectoryFilter,
        includeQuery: Boolean = false,
        typeOverride: String? = null,
        statusOverride: String? = null,
        genreOverride: String? = null,
        typeParamName: String = "type",
        statusParamName: String = "status",
        genreParamName: String = "genre"
    ): String {
        val params = mutableListOf<String>()
        if (includeQuery && filter.query.isNotBlank()) {
            params.add("q=${URLEncoder.encode(filter.query.trim(), "UTF-8")}")
        }
        val mappedType = typeOverride ?: when (filter.type.lowercase()) {
            "animes", "tv", "serie", "series" -> "series"
            "peliculas", "pelicula", "movie" -> "movie"
            "ovas", "ova" -> "ova"
            "ona" -> "ona"
            "especial", "special" -> "especial"
            "seasonal", "temporada" -> "seasonal"
            else -> filter.type.trim()
        }
        val mappedStatus = statusOverride ?: when (filter.status.lowercase()) {
            "emision", "en-emision" -> "En emisión"
            "finalizado", "finalizados", "concluido" -> "Finalizado"
            "estreno", "proximamente" -> "Próximamente"
            else -> filter.status.trim()
        }
        val mappedGenre = genreOverride ?: filter.genre.trim()
        if (mappedType.isNotBlank()) {
            params.add("$typeParamName=${URLEncoder.encode(mappedType, "UTF-8")}")
        }
        if (mappedStatus.isNotBlank()) {
            params.add("$statusParamName=${URLEncoder.encode(mappedStatus, "UTF-8")}")
        }
        if (mappedGenre.isNotBlank()) {
            params.add("$genreParamName=${URLEncoder.encode(mappedGenre, "UTF-8")}")
        }
        if (filter.page > 1) {
            params.add("page=${filter.page}")
        }
        return if (params.isEmpty()) dirPath else "$dirPath?${params.joinToString("&")}"
    }

    private fun resolveDynamicOptionValue(
        map: Map<String, String>,
        keys: List<String>
    ): String? {
        if (map.isEmpty()) return null
        val entries = map.entries.map { (label, value) ->
            Triple(
                stripAccentsSimple(label).replace("-", " ").replace(Regex("""\s+"""), " ").trim(),
                stripAccentsSimple(value).replace("-", " ").replace(Regex("""\s+"""), " ").trim(),
                value
            )
        }
        // Pass 1: exact normalized match on label or value
        for (k in keys) {
            val target = stripAccentsSimple(k).replace("-", " ").replace(Regex("""\s+"""), " ").trim()
            if (target.isBlank()) continue
            entries.firstOrNull { (labelNorm, valueNorm, rawVal) ->
                labelNorm == target || valueNorm == target || rawVal.equals(k, ignoreCase = true)
            }?.let { return it.third }
        }
        // Pass 2: word-boundary / contains match on label
        for (k in keys) {
            val target = stripAccentsSimple(k).replace("-", " ").replace(Regex("""\s+"""), " ").trim()
            if (target.length < 3) continue
            val wordRegex = Regex("""\b${Regex.escape(target)}\b""")
            entries.firstOrNull { (labelNorm, _, _) ->
                wordRegex.containsMatchIn(labelNorm)
            }?.let { return it.third }
        }
        return null
    }

    private fun buildJkDirectoryCandidateUrls(filter: DirectoryFilter): List<String> {
        val base = AnimeProvider.ANIMEGRATIS.baseUrl
        val isDubDir = filter.audio.equals("dub", ignoreCase = true)
        val dirPath = if (isDubDir) "$base/directorio/doblado" else "$base/directorio"
        val pageSuffix = if (filter.page > 1) "?page=${filter.page}" else ""
        val typeLower = filter.type.trim().lowercase()
        val statusLower = filter.status.trim().lowercase()
        val hasGenre = filter.genre.isNotBlank()
        val opts = jkDirectoryFilterOptions

        val candidates = mutableListOf<String>()

        fun appendPage(rawUrl: String): String {
            if (filter.page <= 1) return rawUrl
            val sep = if (rawUrl.contains("?")) "&" else "?"
            return "$rawUrl${sep}page=${filter.page}"
        }

        // Try previously learned working endpoint first for instant repeat filter taps & pagination
        learnedFilterKey(filter)?.let { key ->
            learnedFilterUrlMap[key]?.let { learnedUrl ->
                candidates.add(appendPage(learnedUrl))
            }
        }

        // Prioritize live-discovered nav/section URLs for status filters only
        if (!isDubDir && !hasGenre) {
            when {
                statusLower in setOf("finalizado", "finalizados", "concluido") && typeLower.isBlank() ->
                    discoveredSectionUrls["finalizado"]?.let { candidates.add(appendPage(it)) }
                statusLower in setOf("emision", "en-emision") && typeLower.isBlank() ->
                    discoveredSectionUrls["emision"]?.let { candidates.add(appendPage(it)) }
            }
        }

        // Prioritize exact live-discovered genre link when filtering solely by genre
        if (hasGenre && typeLower.isBlank() && statusLower.isBlank()) {
            resolveDiscoveredGenreUrl(filter.genre)?.let { exactUrl ->
                val adjusted = if (isDubDir && exactUrl.contains("/directorio?") && !exactUrl.contains("/directorio/doblado")) {
                    exactUrl.replace("/directorio?", "/directorio/doblado?")
                } else {
                    exactUrl
                }
                if (!isDubDir || adjusted.contains("/directorio/doblado")) {
                    candidates.add(appendPage(adjusted))
                }
            }
        }

        // Use dynamically discovered directory <select> / checkbox / link filter options first if available
        if (opts != null && (statusLower.isNotBlank() || hasGenre || (typeLower.isNotBlank() && typeLower !in setOf("peliculas", "pelicula", "movie", "ovas", "ova")))) {
            val dynType = when (typeLower) {
                "animes", "tv", "serie", "series" -> resolveDynamicOptionValue(opts.typeValues, listOf("serie", "series", "tv", "anime"))
                else -> if (typeLower.isNotBlank()) resolveDynamicOptionValue(opts.typeValues, listOf(typeLower)) else null
            }
            val dynStatus = when (statusLower) {
                "emision", "en-emision" -> resolveDynamicOptionValue(opts.statusValues, listOf("emisión", "emision", "airing"))
                "finalizado", "finalizados", "concluido" -> resolveDynamicOptionValue(opts.statusValues, listOf("finalizado", "completed", "concluido"))
                "estreno", "proximamente" -> resolveDynamicOptionValue(opts.statusValues, listOf("próximamente", "proximamente", "estreno"))
                else -> if (statusLower.isNotBlank()) resolveDynamicOptionValue(opts.statusValues, listOf(statusLower)) else null
            }
            val dynGenre = if (hasGenre) {
                resolveDynamicOptionValue(opts.genreValues, genreLookupKeys(filter.genre))
            } else {
                null
            }
            if (dynType != null || dynStatus != null || dynGenre != null) {
                candidates.add(
                    buildAnimeGratisDirectoryUrl(
                        dirPath = dirPath,
                        filter = filter,
                        typeOverride = dynType,
                        statusOverride = dynStatus,
                        genreOverride = dynGenre,
                        typeParamName = opts.typeParamName,
                        statusParamName = opts.statusParamName,
                        genreParamName = opts.genreParamName
                    )
                )
            }
        }

        // Canonical animegratis.net endpoints for movies and OVAs
        if (typeLower in setOf("peliculas", "pelicula", "movie")) {
            candidates.add(buildAnimeGratisDirectoryUrl(dirPath, filter, typeOverride = "movie"))
        } else if (typeLower in setOf("ovas", "ova")) {
            candidates.add(buildAnimeGratisDirectoryUrl(dirPath, filter, typeOverride = "ova"))
        } else if (!hasGenre) {
            candidates.add(buildAnimeGratisDirectoryUrl(dirPath, filter))
        }

        if (hasGenre) {
            val keys = genreLookupKeys(filter.genre)
            val displayEs = keys.firstOrNull().orEmpty()
            val slugKey = normalizeGenreKey(filter.genre)
            val slugVariants = keys
                .map { stripAccentsSimple(it).replace(Regex("""\s+"""), "-") }
                .filter { it.isNotBlank() }
                .distinct()
            val valueVariants = buildList {
                if (displayEs.isNotBlank()) add(displayEs)
                if (slugKey.isNotBlank()) add(slugKey)
                keys.firstOrNull { stripAccentsSimple(it) != stripAccentsSimple(displayEs) && stripAccentsSimple(it) != slugKey }
                    ?.let { add(it) }
            }.distinct().take(3)

            val paramNames = buildList {
                learnedGenreParam?.let { add(it) }
                opts?.genreParamName?.let { add(it) }
                add("genre")
                add("genero")
                add("genres")
            }.distinct()

            // Try learned dedicated path prefix early if available
            val learnedPrefix = learnedGenrePathPrefix
            if (!learnedPrefix.isNullOrBlank() && typeLower.isBlank() && statusLower.isBlank() && !isDubDir) {
                slugVariants.take(2).forEach { s ->
                    candidates.add("$base$learnedPrefix${URLEncoder.encode(s, "UTF-8")}$pageSuffix")
                }
            }

            // Primary query-parameter combinations (first 2 param names, e.g. genre & genero)
            for (pName in paramNames.take(2)) {
                for (gVal in valueVariants) {
                    candidates.add(
                        buildAnimeGratisDirectoryUrl(
                            dirPath = dirPath,
                            filter = filter,
                            genreOverride = gVal,
                            genreParamName = pName
                        )
                    )
                }
            }

            // Dedicated genre path routes (tried before rarer query param names)
            if (typeLower.isBlank() && statusLower.isBlank() && !isDubDir) {
                val primarySlug = URLEncoder.encode(slugVariants.firstOrNull() ?: slugKey, "UTF-8")
                candidates.add("$base/genero/$primarySlug$pageSuffix")
                candidates.add("$base/generos/$primarySlug$pageSuffix")
                candidates.add("$base/directorio/genero/$primarySlug$pageSuffix")
                slugVariants.drop(1).take(1).forEach { altSlug ->
                    val enc = URLEncoder.encode(altSlug, "UTF-8")
                    candidates.add("$base/genero/$enc$pageSuffix")
                    candidates.add("$base/genre/$enc$pageSuffix")
                }
            }

            // Secondary query-parameter names (e.g. genres)
            for (pName in paramNames.drop(2)) {
                for (gVal in valueVariants.take(2)) {
                    candidates.add(
                        buildAnimeGratisDirectoryUrl(
                            dirPath = dirPath,
                            filter = filter,
                            genreOverride = gVal,
                            genreParamName = pName
                        )
                    )
                }
            }

            // JSON catalog API fallbacks
            if (typeLower.isBlank() && statusLower.isBlank() && !isDubDir) {
                val primaryVal = URLEncoder.encode(displayEs.ifBlank { slugKey }, "UTF-8")
                val slugVal = URLEncoder.encode(slugKey, "UTF-8")
                candidates.add(appendPage("$base/api/animes?genre=$primaryVal"))
                candidates.add(appendPage("$base/api/animes?genre=$slugVal"))
                candidates.add(appendPage("$base/api/animes?genero=$slugVal"))
            }
        }
        if (typeLower in setOf("animes", "tv", "serie", "series")) {
            candidates.add(buildAnimeGratisDirectoryUrl(dirPath, filter, typeOverride = "seasonal"))
        }
        if (statusLower in setOf("finalizado", "finalizados", "concluido")) {
            candidates.add(buildAnimeGratisDirectoryUrl(dirPath, filter, statusOverride = "Finalizado"))
            candidates.add(buildAnimeGratisDirectoryUrl(dirPath, filter, statusOverride = "finalizado"))
            candidates.add(buildAnimeGratisDirectoryUrl(dirPath, filter, statusOverride = "completed"))
            candidates.add(buildAnimeGratisDirectoryUrl(dirPath, filter, statusOverride = "finished"))
            candidates.add(buildAnimeGratisDirectoryUrl(dirPath, filter, statusOverride = "Finalizado", statusParamName = "estado"))
            candidates.add(buildAnimeGratisDirectoryUrl(dirPath, filter, statusOverride = "finalizado", statusParamName = "estado"))
            candidates.add(appendPage("$base/api/animes?status=completed"))
            candidates.add(appendPage("$base/api/animes?status=finalizado"))
        }
        if (statusLower in setOf("emision", "en-emision")) {
            candidates.add(buildAnimeGratisDirectoryUrl(dirPath, filter, statusOverride = "En emisión"))
            candidates.add(buildAnimeGratisDirectoryUrl(dirPath, filter, statusOverride = "emision"))
            candidates.add(buildAnimeGratisDirectoryUrl(dirPath, filter, statusOverride = "emision", statusParamName = "estado"))
        }
        return candidates.distinct()
    }

    private fun normalizeGenreKey(raw: String): String {
        val clean = raw.trim().lowercase()
            .replace("á", "a")
            .replace("é", "e")
            .replace("í", "i")
            .replace("ó", "o")
            .replace("ú", "u")
            .replace("ü", "u")
            .replace("ñ", "n")
            .replace(Regex("""[^a-z0-9\s-]"""), "")
            .replace(Regex("""\s+"""), "-")
            .trim('-')
        return when (clean) {
            "ciencia-ficcion", "ciencias-ficcion", "scifi" -> "sci-fi"
            "shonen" -> "shounen"
            "shojo" -> "shoujo"
            "recuentos-de-la-vida", "slice-of-life", "cosas-de-la-vida" -> "recuentos-de-la-vida"
            "colegial" -> "escolar"
            "suspenso" -> "suspense"
            else -> clean
        }
    }
}
