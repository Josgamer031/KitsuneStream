package com.example.data

import android.content.Context
import androidx.annotation.Keep
import com.example.R
import com.example.model.AnimeProvider
import com.example.model.AppColorTheme
import com.example.model.CustomAnimeCollection
import com.example.model.DeviceLinkBundle
import com.example.model.DeviceLinkCodeHelper
import com.example.model.DeviceLinkCreated
import com.example.model.FavoriteAnime
import com.example.model.UserProfile
import com.example.model.WatchHistoryEntry
import com.example.model.WatchStatus
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await

@Keep
@IgnoreExtraProperties
data class CloudFavoriteDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val animeSlug: String = "",
    val animeTitle: String = "",
    val coverUrl: String = "",
    val type: String = "",
    val status: String = "",
    val totalEpisodesText: String = "",
    val providerId: String = AnimeProvider.ANIMEGRATIS.id,
    val profileId: String = "default",
    val watchStatus: String = WatchStatus.WATCHING.name,
    val addedAtMillis: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toDomain(): FavoriteAnime? {
        if (animeSlug.isBlank() || animeTitle.isBlank()) return null
        val parsedStatus = WatchStatus.entries.firstOrNull { it.name == watchStatus }
            ?: WatchStatus.WATCHING
        return FavoriteAnime(
            animeSlug = animeSlug,
            animeTitle = animeTitle,
            coverUrl = coverUrl,
            type = type,
            status = status,
            totalEpisodesText = totalEpisodesText,
            providerId = providerId.ifBlank { AnimeProvider.ANIMEGRATIS.id },
            profileId = profileId.ifBlank { "default" },
            addedAtMillis = addedAtMillis,
            watchStatus = parsedStatus
        )
    }
}

@Keep
@IgnoreExtraProperties
data class CloudHistoryDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val animeSlug: String = "",
    val animeTitle: String = "",
    val coverUrl: String = "",
    val episodeNumber: Int = 1,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val updatedAtMillis: Long = 0L,
    val providerId: String = AnimeProvider.ANIMEGRATIS.id,
    val episodeUrl: String = "",
    val profileId: String = "default",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toDomain(): WatchHistoryEntry? {
        if (animeSlug.isBlank() || animeTitle.isBlank() || episodeNumber < 1) return null
        return WatchHistoryEntry(
            animeSlug = animeSlug,
            animeTitle = animeTitle,
            coverUrl = coverUrl,
            episodeNumber = episodeNumber,
            positionMs = positionMs.coerceAtLeast(0L),
            durationMs = durationMs.coerceAtLeast(0L),
            updatedAtMillis = updatedAtMillis.coerceAtLeast(0L),
            providerId = providerId.ifBlank { AnimeProvider.ANIMEGRATIS.id },
            episodeUrl = episodeUrl,
            profileId = profileId.ifBlank { "default" }
        )
    }
}

@Keep
@IgnoreExtraProperties
data class CloudProfileDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val profileId: String = "",
    val name: String = "",
    val avatarKey: String = "kitsune",
    val pinHash: String = "",
    val customAvatarData: String = "",
    val preferredProviderId: String = AnimeProvider.ANIMEGRATIS.id,
    val createdAtMillis: Long = 0L,
    val updatedAtMillis: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toDomain(): UserProfile? {
        val resolvedId = profileId.ifBlank { id }.trim()
        if (resolvedId.isBlank() || name.isBlank()) return null
        val safeCreated = createdAtMillis.coerceAtLeast(0L)
        val safeUpdated = updatedAtMillis.coerceAtLeast(safeCreated)
        val safePinHash = pinHash.trim().take(128)
            .takeIf { ProfilePinHelper.isValidPinHash(it) }
            .orEmpty()
        val safeCustomAvatarData = customAvatarData.trim()
            .takeIf { ProfileAvatarStorage.isValidCloudAvatarData(it) }
            .orEmpty()
        return UserProfile(
            id = resolvedId.take(64),
            name = name.trim().take(24),
            avatarKey = avatarKey.trim().ifBlank { "kitsune" }.take(32),
            preferredProviderId = AnimeProvider.fromId(preferredProviderId).id,
            createdAtMillis = safeCreated,
            updatedAtMillis = safeUpdated,
            pinHash = safePinHash,
            customAvatarData = safeCustomAvatarData
        )
    }
}

@Keep
@IgnoreExtraProperties
data class CloudEntitlementDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val entitlementId: String = "ad_free",
    val adFree: Boolean = false,
    val paymentMethod: String = "",
    val orderId: String = "",
    val amountUsd: String = "",
    val currencyCode: String = "USD",
    val verifiedAtMillis: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

data class CloudSyncResult(
    val mergedProfiles: List<UserProfile>,
    val mergedFavorites: List<FavoriteAnime>,
    val mergedHistory: List<WatchHistoryEntry>,
    val totalProfiles: Int,
    val totalFavorites: Int,
    val totalHistory: Int,
    val cloudAdFreeEntitlement: CloudEntitlementDoc? = null
)

class CloudSyncRepository(context: Context) {

    private val db: FirebaseFirestore =
        FirebaseFirestore.getInstance(context.getString(R.string.firestore_database_id))

    private fun profilesCol(userId: String) =
        db.collection("users").document(userId).collection("profiles")

    private fun favoritesCol(userId: String) =
        db.collection("users").document(userId).collection("favorites")

    private fun historyCol(userId: String) =
        db.collection("users").document(userId).collection("history")

    private fun entitlementsCol(userId: String) =
        db.collection("users").document(userId).collection("entitlements")

    private fun deviceLinksCol() =
        db.collection("device_links")

    private fun sanitizeId(raw: String): String =
        raw.trim().replace(Regex("""[^a-zA-Z0-9_-]"""), "_").ifBlank { "item" }.take(128)

    private fun buildProfileDocId(profileId: String): String =
        sanitizeId(profileId).take(64)

    private fun buildFavoriteDocId(profileId: String, providerId: String, slug: String): String =
        sanitizeId("${profileId}__${providerId}__${slug}")

    private fun buildHistoryDocId(profileId: String, providerId: String, slug: String, episodeNumber: Int): String =
        sanitizeId("${profileId}__${providerId}__${slug}__${episodeNumber.coerceIn(1, 5000)}")

    suspend fun syncAll(
        userId: String,
        localProfiles: List<UserProfile>,
        localFavorites: List<FavoriteAnime>,
        localHistory: List<WatchHistoryEntry>
    ): Result<CloudSyncResult> {
        val profilesPath = "users/$userId/profiles"
        val favPath = "users/$userId/favorites"
        val histPath = "users/$userId/history"
        var currentPath = profilesPath
        var currentOp = OperationType.LIST
        return try {
            val cloudProfilesSnap = profilesCol(userId).get().await()
            currentPath = favPath
            val cloudFavSnap = favoritesCol(userId).get().await()
            currentPath = histPath
            val cloudHistSnap = historyCol(userId).get().await()
            currentPath = "users/$userId/entitlements/ad_free"
            currentOp = OperationType.GET
            val cloudEntitlement = entitlementsCol(userId).document("ad_free").get().await()
                .toObject(CloudEntitlementDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?.takeIf { it.adFree && it.orderId.isNotBlank() }

            val cloudProfilesByDocId = LinkedHashMap<String, CloudProfileDoc>()
            cloudProfilesSnap.documents.forEach { doc ->
                doc.toObject(CloudProfileDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    ?.let { cloudProfilesByDocId[doc.id] = it }
            }

            val cloudFavByDocId = LinkedHashMap<String, CloudFavoriteDoc>()
            cloudFavSnap.documents.forEach { doc ->
                doc.toObject(CloudFavoriteDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    ?.let { cloudFavByDocId[doc.id] = it }
            }

            val cloudHistByDocId = LinkedHashMap<String, CloudHistoryDoc>()
            cloudHistSnap.documents.forEach { doc ->
                doc.toObject(CloudHistoryDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    ?.let { cloudHistByDocId[doc.id] = it }
            }

            // Merge profiles (cloud <-> local) and push missing/newer local profiles
            val mergedProfilesMap = LinkedHashMap<String, UserProfile>()
            cloudProfilesByDocId.values.mapNotNull { it.toDomain() }.forEach { profile ->
                mergedProfilesMap[buildProfileDocId(profile.id)] = profile
            }
            val profilesToPush = mutableListOf<Pair<String, UserProfile>>()
            localProfiles.forEach { local ->
                val docId = buildProfileDocId(local.id)
                val cloud = mergedProfilesMap[docId]
                if (cloud == null || local.updatedAtMillis > cloud.updatedAtMillis) {
                    val normalizedLocal = if (local.id == docId) local else local.copy(id = docId)
                    mergedProfilesMap[docId] = normalizedLocal
                    profilesToPush += docId to normalizedLocal
                } else if (local.customAvatarData.isNotBlank() && cloud.customAvatarData.isBlank() && cloud.avatarKey == local.avatarKey) {
                    val enriched = cloud.copy(
                        customAvatarPath = local.customAvatarPath,
                        customAvatarData = local.customAvatarData
                    )
                    mergedProfilesMap[docId] = enriched
                    profilesToPush += docId to enriched
                } else if (
                    local.customAvatarPath.isNotBlank() &&
                    cloud.avatarKey == local.avatarKey &&
                    (cloud.customAvatarData.isBlank() || cloud.customAvatarData == local.customAvatarData)
                ) {
                    mergedProfilesMap[docId] = cloud.copy(customAvatarPath = local.customAvatarPath)
                }
            }

            profilesToPush.forEach { (docId, profile) ->
                val exists = cloudProfilesByDocId.containsKey(docId)
                currentPath = "$profilesPath/$docId"
                currentOp = if (exists) OperationType.UPDATE else OperationType.CREATE
                writeProfileInternal(userId, docId, profile, exists)
            }

            // Merge favorites (cloud <-> local) and push missing/newer local items
            val mergedFavMap = LinkedHashMap<String, FavoriteAnime>()
            cloudFavByDocId.values.mapNotNull { it.toDomain() }.forEach { fav ->
                mergedFavMap[buildFavoriteDocId(fav.profileId, fav.providerId, fav.animeSlug)] = fav
            }
            val favToPush = mutableListOf<Pair<String, FavoriteAnime>>()
            localFavorites.forEach { local ->
                val docId = buildFavoriteDocId(local.profileId, local.providerId, local.animeSlug)
                val cloud = mergedFavMap[docId]
                if (cloud == null || local.addedAtMillis > cloud.addedAtMillis ||
                    (local.addedAtMillis == cloud.addedAtMillis && local.watchStatus != cloud.watchStatus)
                ) {
                    mergedFavMap[docId] = local
                    favToPush += docId to local
                }
            }

            favToPush.forEach { (docId, item) ->
                val exists = cloudFavByDocId.containsKey(docId)
                currentPath = "$favPath/$docId"
                currentOp = if (exists) OperationType.UPDATE else OperationType.CREATE
                writeFavoriteInternal(userId, docId, item, exists)
            }

            // Merge watch history (cloud <-> local) and push newer local progress
            val mergedHistMap = LinkedHashMap<String, WatchHistoryEntry>()
            cloudHistByDocId.values.mapNotNull { it.toDomain() }.forEach { entry ->
                mergedHistMap[buildHistoryDocId(entry.profileId, entry.providerId, entry.animeSlug, entry.episodeNumber)] = entry
            }
            val histToPush = mutableListOf<Pair<String, WatchHistoryEntry>>()
            localHistory.take(150).forEach { local ->
                val docId = buildHistoryDocId(local.profileId, local.providerId, local.animeSlug, local.episodeNumber)
                val cloud = mergedHistMap[docId]
                if (cloud == null || local.updatedAtMillis > cloud.updatedAtMillis) {
                    mergedHistMap[docId] = local
                    histToPush += docId to local
                }
            }

            histToPush.forEach { (docId, entry) ->
                val exists = cloudHistByDocId.containsKey(docId)
                currentPath = "$histPath/$docId"
                currentOp = if (exists) OperationType.UPDATE else OperationType.CREATE
                writeHistoryInternal(userId, docId, entry, exists)
            }

            val sortedProfiles = mergedProfilesMap.values.sortedWith(
                compareBy<UserProfile> { it.id != ProfileStore.DEFAULT_PROFILE_ID }
                    .thenBy { it.createdAtMillis }
            )

            Result.success(
                CloudSyncResult(
                    mergedProfiles = sortedProfiles,
                    mergedFavorites = mergedFavMap.values.sortedByDescending { it.addedAtMillis },
                    mergedHistory = mergedHistMap.values.sortedByDescending { it.updatedAtMillis },
                    totalProfiles = sortedProfiles.size,
                    totalFavorites = mergedFavMap.size,
                    totalHistory = mergedHistMap.size,
                    cloudAdFreeEntitlement = cloudEntitlement
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(Exception(handleFirestoreError(e, currentOp, currentPath)))
        }
    }

    suspend fun upsertProfile(userId: String, profile: UserProfile): Result<Unit> {
        val docId = buildProfileDocId(profile.id)
        val path = "users/$userId/profiles/$docId"
        return try {
            val snap = profilesCol(userId).document(docId).get().await()
            writeProfileInternal(userId, docId, profile, snap.exists())
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(Exception(handleFirestoreError(e, OperationType.UPDATE, path)))
        }
    }

    suspend fun deleteProfile(userId: String, profileId: String): Result<Unit> {
        val docId = buildProfileDocId(profileId)
        val path = "users/$userId/profiles/$docId"
        return try {
            profilesCol(userId).document(docId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(Exception(handleFirestoreError(e, OperationType.DELETE, path)))
        }
    }

    suspend fun upsertAdFreeEntitlement(
        userId: String,
        paymentMethod: String,
        orderId: String,
        amountUsd: String,
        currencyCode: String = "USD"
    ): Result<Unit> {
        val path = "users/$userId/entitlements/ad_free"
        val cleanMethod = if (paymentMethod == "google_play") "google_play" else "paypal"
        val cleanOrderId = sanitizeId(orderId).let {
            if (it.length >= 6) it else "${it}_receipt".take(128)
        }
        val cleanAmount = amountUsd.trim().ifBlank { "2.00" }.take(16)
        val cleanCurrency = if (currencyCode.equals("USD", ignoreCase = true)) "USD" else "USD"
        val nowMillis = System.currentTimeMillis().coerceAtLeast(0L)
        return try {
            val ref = entitlementsCol(userId).document("ad_free")
            val exists = ref.get().await().exists()
            if (!exists) {
                val createMap = hashMapOf<String, Any>(
                    "userId" to userId,
                    "entitlementId" to "ad_free",
                    "adFree" to true,
                    "paymentMethod" to cleanMethod,
                    "orderId" to cleanOrderId,
                    "amountUsd" to cleanAmount,
                    "currencyCode" to cleanCurrency,
                    "verifiedAtMillis" to nowMillis,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                ref.set(createMap).await()
            } else {
                val updateMap = hashMapOf<String, Any>(
                    "adFree" to true,
                    "paymentMethod" to cleanMethod,
                    "orderId" to cleanOrderId,
                    "amountUsd" to cleanAmount,
                    "currencyCode" to cleanCurrency,
                    "verifiedAtMillis" to nowMillis,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                ref.update(updateMap).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(Exception(handleFirestoreError(e, OperationType.UPDATE, path)))
        }
    }

    suspend fun upsertFavorite(userId: String, favorite: FavoriteAnime): Result<Unit> {
        val docId = buildFavoriteDocId(favorite.profileId, favorite.providerId, favorite.animeSlug)
        val path = "users/$userId/favorites/$docId"
        return try {
            val snap = favoritesCol(userId).document(docId).get().await()
            writeFavoriteInternal(userId, docId, favorite, snap.exists())
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(Exception(handleFirestoreError(e, OperationType.UPDATE, path)))
        }
    }

    suspend fun deleteFavorite(
        userId: String,
        profileId: String,
        providerId: String,
        slug: String
    ): Result<Unit> {
        val docId = buildFavoriteDocId(profileId, providerId, slug)
        val path = "users/$userId/favorites/$docId"
        return try {
            favoritesCol(userId).document(docId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(Exception(handleFirestoreError(e, OperationType.DELETE, path)))
        }
    }

    suspend fun upsertHistory(userId: String, entry: WatchHistoryEntry): Result<Unit> {
        val docId = buildHistoryDocId(entry.profileId, entry.providerId, entry.animeSlug, entry.episodeNumber)
        val path = "users/$userId/history/$docId"
        return try {
            val snap = historyCol(userId).document(docId).get().await()
            writeHistoryInternal(userId, docId, entry, snap.exists())
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(Exception(handleFirestoreError(e, OperationType.UPDATE, path)))
        }
    }

    suspend fun deleteHistoryEntry(
        userId: String,
        profileId: String,
        providerId: String,
        slug: String,
        episodeNumber: Int
    ): Result<Unit> {
        val docId = buildHistoryDocId(profileId, providerId, slug, episodeNumber)
        val path = "users/$userId/history/$docId"
        return try {
            historyCol(userId).document(docId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(Exception(handleFirestoreError(e, OperationType.DELETE, path)))
        }
    }

    suspend fun clearProfileHistory(userId: String, profileId: String): Result<Unit> {
        val path = "users/$userId/history"
        return try {
            val docs = historyCol(userId).whereEqualTo("profileId", profileId).get().await()
            docs.documents.forEach { doc ->
                doc.reference.delete().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(Exception(handleFirestoreError(e, OperationType.DELETE, path)))
        }
    }

    suspend fun clearProfileFavorites(userId: String, profileId: String): Result<Unit> {
        val path = "users/$userId/favorites"
        return try {
            val docs = favoritesCol(userId).whereEqualTo("profileId", profileId).get().await()
            docs.documents.forEach { doc ->
                doc.reference.delete().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(Exception(handleFirestoreError(e, OperationType.DELETE, path)))
        }
    }

    private suspend fun writeProfileInternal(
        userId: String,
        docId: String,
        profile: UserProfile,
        exists: Boolean
    ) {
        val validProvider = AnimeProvider.fromId(profile.preferredProviderId).id
        val cleanName = profile.name.trim().ifBlank { "Perfil" }.take(24)
        val cleanAvatar = profile.avatarKey.trim().ifBlank { "kitsune" }.take(32)
        val cleanPinHash = profile.pinHash.trim().take(128)
            .takeIf { ProfilePinHelper.isValidPinHash(it) }
            .orEmpty()
        val cleanCustomAvatarData = profile.customAvatarData.trim()
            .takeIf { ProfileAvatarStorage.isValidCloudAvatarData(it) }
            .orEmpty()
        val safeCreatedAtMillis = profile.createdAtMillis.coerceAtLeast(0L)
        val safeUpdatedAtMillis = profile.updatedAtMillis.coerceAtLeast(safeCreatedAtMillis)
        val ref = profilesCol(userId).document(docId)
        if (!exists) {
            val createMap = hashMapOf<String, Any>(
                "userId" to userId,
                "profileId" to docId,
                "name" to cleanName,
                "avatarKey" to cleanAvatar,
                "pinHash" to cleanPinHash,
                "customAvatarData" to cleanCustomAvatarData,
                "preferredProviderId" to validProvider,
                "createdAtMillis" to safeCreatedAtMillis,
                "updatedAtMillis" to safeUpdatedAtMillis,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            ref.set(createMap).await()
        } else {
            val updateMap = hashMapOf<String, Any>(
                "name" to cleanName,
                "avatarKey" to cleanAvatar,
                "pinHash" to cleanPinHash,
                "customAvatarData" to cleanCustomAvatarData,
                "preferredProviderId" to validProvider,
                "updatedAtMillis" to safeUpdatedAtMillis,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            ref.update(updateMap).await()
        }
    }

    private suspend fun writeFavoriteInternal(
        userId: String,
        docId: String,
        favorite: FavoriteAnime,
        exists: Boolean
    ) {
        val validProvider = AnimeProvider.fromId(favorite.providerId).id
        val ref = favoritesCol(userId).document(docId)
        if (!exists) {
            val createMap = hashMapOf<String, Any>(
                "userId" to userId,
                "animeSlug" to favorite.animeSlug.trim().ifBlank { "anime" }.take(160),
                "animeTitle" to favorite.animeTitle.trim().ifBlank { "Anime" }.take(200),
                "providerId" to validProvider,
                "profileId" to favorite.profileId.trim().ifBlank { "default" }.take(64),
                "watchStatus" to favorite.watchStatus.name,
                "addedAtMillis" to favorite.addedAtMillis.coerceAtLeast(0L),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            favorite.coverUrl.trim().takeIf { it.isNotBlank() }?.let { createMap["coverUrl"] = it.take(400) }
            favorite.type.trim().takeIf { it.isNotBlank() }?.let { createMap["type"] = it.take(40) }
            favorite.status.trim().takeIf { it.isNotBlank() }?.let { createMap["status"] = it.take(40) }
            favorite.totalEpisodesText.trim().takeIf { it.isNotBlank() }?.let {
                createMap["totalEpisodesText"] = it.take(40)
            }
            ref.set(createMap).await()
        } else {
            val updateMap = hashMapOf<String, Any>(
                "animeTitle" to favorite.animeTitle.trim().ifBlank { "Anime" }.take(200),
                "watchStatus" to favorite.watchStatus.name,
                "addedAtMillis" to favorite.addedAtMillis.coerceAtLeast(0L),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            favorite.coverUrl.trim().takeIf { it.isNotBlank() }?.let { updateMap["coverUrl"] = it.take(400) }
            favorite.type.trim().takeIf { it.isNotBlank() }?.let { updateMap["type"] = it.take(40) }
            favorite.status.trim().takeIf { it.isNotBlank() }?.let { updateMap["status"] = it.take(40) }
            favorite.totalEpisodesText.trim().takeIf { it.isNotBlank() }?.let {
                updateMap["totalEpisodesText"] = it.take(40)
            }
            ref.update(updateMap).await()
        }
    }

    private suspend fun writeHistoryInternal(
        userId: String,
        docId: String,
        entry: WatchHistoryEntry,
        exists: Boolean
    ) {
        val validProvider = AnimeProvider.fromId(entry.providerId).id
        val ref = historyCol(userId).document(docId)
        if (!exists) {
            val createMap = hashMapOf<String, Any>(
                "userId" to userId,
                "animeSlug" to entry.animeSlug.trim().ifBlank { "anime" }.take(160),
                "animeTitle" to entry.animeTitle.trim().ifBlank { "Anime" }.take(200),
                "episodeNumber" to entry.episodeNumber.coerceIn(1, 5000),
                "positionMs" to entry.positionMs.coerceAtLeast(0L),
                "durationMs" to entry.durationMs.coerceAtLeast(0L),
                "updatedAtMillis" to entry.updatedAtMillis.coerceAtLeast(0L),
                "providerId" to validProvider,
                "profileId" to entry.profileId.trim().ifBlank { "default" }.take(64),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            entry.coverUrl.trim().takeIf { it.isNotBlank() }?.let { createMap["coverUrl"] = it.take(400) }
            entry.episodeUrl.trim().takeIf { it.isNotBlank() }?.let { createMap["episodeUrl"] = it.take(400) }
            ref.set(createMap).await()
        } else {
            val updateMap = hashMapOf<String, Any>(
                "animeTitle" to entry.animeTitle.trim().ifBlank { "Anime" }.take(200),
                "positionMs" to entry.positionMs.coerceAtLeast(0L),
                "durationMs" to entry.durationMs.coerceAtLeast(0L),
                "updatedAtMillis" to entry.updatedAtMillis.coerceAtLeast(0L),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            entry.coverUrl.trim().takeIf { it.isNotBlank() }?.let { updateMap["coverUrl"] = it.take(400) }
            entry.episodeUrl.trim().takeIf { it.isNotBlank() }?.let { updateMap["episodeUrl"] = it.take(400) }
            ref.update(updateMap).await()
        }
    }

    suspend fun publishDeviceLink(
        userId: String,
        bundle: DeviceLinkBundle
    ): Result<DeviceLinkCreated> {
        val code = DeviceLinkCodeHelper.normalizeCode(bundle.linkCode)
        if (!DeviceLinkCodeHelper.isValidCode(code)) {
            return Result.failure(IllegalArgumentException("Código de dispositivo inválido."))
        }
        val path = "device_links/$code"
        return try {
            val existing = deviceLinksCol().document(code).get().await()
            val cleanDeviceName = bundle.sourceDeviceName.trim().ifBlank { "Android" }.take(60)
            val safeProfiles = bundle.profiles.take(10).map { p ->
                val cleanId = sanitizeId(p.id).take(64)
                val avatarData = p.customAvatarData.trim()
                    .takeIf { it.length <= 45_000 && ProfileAvatarStorage.isValidCloudAvatarData(it) }
                    .orEmpty()
                buildMap<String, Any> {
                    put("profileId", cleanId)
                    put("name", p.name.trim().ifBlank { "Perfil" }.take(24))
                    put("avatarKey", p.avatarKey.trim().ifBlank { "kitsune" }.take(32))
                    put("preferredProviderId", AnimeProvider.fromId(p.preferredProviderId).id)
                    put("createdAtMillis", p.createdAtMillis.coerceAtLeast(0L))
                    put("updatedAtMillis", p.updatedAtMillis.coerceAtLeast(p.createdAtMillis.coerceAtLeast(0L)))
                    if (avatarData.isNotEmpty()) {
                        put("customAvatarData", avatarData)
                    }
                }
            }
            val safeFavorites = bundle.favorites
                .sortedByDescending { it.addedAtMillis }
                .take(80)
                .map { fav ->
                    buildMap<String, Any> {
                        put("animeSlug", fav.animeSlug.trim().ifBlank { "anime" }.take(160))
                        put("animeTitle", fav.animeTitle.trim().ifBlank { "Anime" }.take(200))
                        put("providerId", AnimeProvider.fromId(fav.providerId).id)
                        put("profileId", fav.profileId.trim().ifBlank { "default" }.take(64))
                        put("watchStatus", fav.watchStatus.name)
                        put("addedAtMillis", fav.addedAtMillis.coerceAtLeast(0L))
                        fav.coverUrl.trim().takeIf { it.isNotBlank() }?.let { put("coverUrl", it.take(400)) }
                        fav.type.trim().takeIf { it.isNotBlank() }?.let { put("type", it.take(40)) }
                        fav.status.trim().takeIf { it.isNotBlank() }?.let { put("status", it.take(40)) }
                        fav.totalEpisodesText.trim().takeIf { it.isNotBlank() }?.let {
                            put("totalEpisodesText", it.take(40))
                        }
                    }
                }
            val safeHistory = bundle.history
                .sortedByDescending { it.updatedAtMillis }
                .take(80)
                .map { h ->
                    buildMap<String, Any> {
                        put("animeSlug", h.animeSlug.trim().ifBlank { "anime" }.take(160))
                        put("animeTitle", h.animeTitle.trim().ifBlank { "Anime" }.take(200))
                        put("episodeNumber", h.episodeNumber.coerceIn(1, 5000))
                        put("positionMs", h.positionMs.coerceAtLeast(0L))
                        put("durationMs", h.durationMs.coerceAtLeast(0L))
                        put("updatedAtMillis", h.updatedAtMillis.coerceAtLeast(0L))
                        put("providerId", AnimeProvider.fromId(h.providerId).id)
                        put("profileId", h.profileId.trim().ifBlank { "default" }.take(64))
                        h.coverUrl.trim().takeIf { it.isNotBlank() }?.let { put("coverUrl", it.take(400)) }
                        h.episodeUrl.trim().takeIf { it.isNotBlank() }?.let { put("episodeUrl", it.take(400)) }
                    }
                }
            val safeCollections = bundle.collections
                .take(20)
                .mapNotNull { col ->
                    val cid = col.id.trim().take(64)
                    val cname = col.name.trim().take(36)
                    if (cid.isBlank() || cname.isBlank()) return@mapNotNull null
                    mapOf(
                        "id" to cid,
                        "name" to cname,
                        "profileId" to col.profileId.trim().ifBlank { "default" }.take(64),
                        "animeKeys" to col.animeKeys.map { it.trim().take(180) }.filter { it.isNotBlank() }.take(100),
                        "createdAtMillis" to col.createdAtMillis.coerceAtLeast(0L)
                    )
                }
            val safeTheme = AppColorTheme.entries.firstOrNull { it.name == bundle.preferredTheme }?.name
                ?: AppColorTheme.KITSUNE_RED.name
            val safeAudio = bundle.preferredAudio.takeIf { it in setOf("ask", "sub", "dub") } ?: "ask"
            val expiresAt = bundle.expiresAtMillis.coerceAtLeast(
                System.currentTimeMillis() + DeviceLinkCodeHelper.EXPIRATION_WINDOW_MS
            )

            val payload = hashMapOf<String, Any>(
                "linkCode" to code,
                "ownerUserId" to userId,
                "sourceDeviceName" to cleanDeviceName,
                "profiles" to safeProfiles,
                "favorites" to safeFavorites,
                "history" to safeHistory,
                "collections" to safeCollections,
                "preferredTheme" to safeTheme,
                "amoledBlack" to bundle.amoledBlack,
                "preferredAudio" to safeAudio,
                "autoPlayNext" to bundle.autoPlayNext,
                "autoSkipOpening" to bundle.autoSkipOpening,
                "scheduleTimeZoneId" to bundle.scheduleTimeZoneId.trim().take(60),
                "expiresAtMillis" to expiresAt,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (!existing.exists()) {
                payload["createdAt"] = FieldValue.serverTimestamp()
                deviceLinksCol().document(code).set(payload).await()
            } else {
                deviceLinksCol().document(code).update(payload).await()
            }
            Result.success(
                DeviceLinkCreated(
                    code = code,
                    formattedCode = DeviceLinkCodeHelper.formatCode(code),
                    expiresAtMillis = expiresAt,
                    profilesCount = safeProfiles.size,
                    favoritesCount = safeFavorites.size,
                    historyCount = safeHistory.size,
                    collectionsCount = safeCollections.size
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(Exception(handleFirestoreError(e, OperationType.WRITE, path)))
        }
    }

    suspend fun fetchDeviceLink(rawCode: String): Result<DeviceLinkBundle> {
        val code = DeviceLinkCodeHelper.normalizeCode(rawCode)
        if (!DeviceLinkCodeHelper.isValidCode(code)) {
            return Result.failure(IllegalArgumentException("Ingresa un código válido de 8 caracteres."))
        }
        val path = "device_links/$code"
        return try {
            val snap = deviceLinksCol().document(code).get().await()
            if (!snap.exists()) {
                return Result.failure(IllegalStateException("Código no encontrado o expirado. Verifica e intenta de nuevo."))
            }
            val data = snap.data ?: return Result.failure(IllegalStateException("El código está vacío o es inválido."))
            val expiresAtMillis = (data["expiresAtMillis"] as? Number)?.toLong() ?: 0L
            if (expiresAtMillis > 0L && System.currentTimeMillis() > expiresAtMillis) {
                return Result.failure(IllegalStateException("Este código venció. Genera un código nuevo desde tu otro dispositivo."))
            }

            @Suppress("UNCHECKED_CAST")
            val rawProfiles = (data["profiles"] as? List<*>)?.mapNotNull { it as? Map<*, *> }.orEmpty()
            val profiles = rawProfiles.mapNotNull { item ->
                val pid = (item["profileId"] as? String)?.trim().orEmpty()
                val pname = (item["name"] as? String)?.trim().orEmpty()
                if (pid.isBlank() || pname.isBlank()) return@mapNotNull null
                val created = ((item["createdAtMillis"] as? Number)?.toLong() ?: 0L).coerceAtLeast(0L)
                val updated = ((item["updatedAtMillis"] as? Number)?.toLong() ?: created).coerceAtLeast(created)
                val avatarData = (item["customAvatarData"] as? String)?.trim()
                    ?.takeIf { ProfileAvatarStorage.isValidCloudAvatarData(it) }
                    .orEmpty()
                UserProfile(
                    id = pid.take(64),
                    name = pname.take(24),
                    avatarKey = ((item["avatarKey"] as? String)?.trim().orEmpty()).ifBlank { "kitsune" }.take(32),
                    preferredProviderId = AnimeProvider.fromId(item["preferredProviderId"] as? String).id,
                    createdAtMillis = created,
                    updatedAtMillis = updated,
                    pinHash = "",
                    customAvatarData = avatarData
                )
            }

            val rawFavorites = (data["favorites"] as? List<*>)?.mapNotNull { it as? Map<*, *> }.orEmpty()
            val favorites = rawFavorites.mapNotNull { item ->
                val slug = (item["animeSlug"] as? String)?.trim().orEmpty()
                val title = (item["animeTitle"] as? String)?.trim().orEmpty()
                if (slug.isBlank() || title.isBlank()) return@mapNotNull null
                val watchStatusName = (item["watchStatus"] as? String).orEmpty()
                val watchStatus = WatchStatus.entries.firstOrNull { it.name == watchStatusName }
                    ?: WatchStatus.WATCHING
                FavoriteAnime(
                    animeSlug = slug,
                    animeTitle = title,
                    coverUrl = (item["coverUrl"] as? String).orEmpty(),
                    type = (item["type"] as? String).orEmpty(),
                    status = (item["status"] as? String).orEmpty(),
                    totalEpisodesText = (item["totalEpisodesText"] as? String).orEmpty(),
                    providerId = AnimeProvider.fromId(item["providerId"] as? String).id,
                    profileId = ((item["profileId"] as? String)?.trim().orEmpty()).ifBlank { "default" },
                    addedAtMillis = ((item["addedAtMillis"] as? Number)?.toLong() ?: 0L).coerceAtLeast(0L),
                    watchStatus = watchStatus
                )
            }

            val rawHistory = (data["history"] as? List<*>)?.mapNotNull { it as? Map<*, *> }.orEmpty()
            val history = rawHistory.mapNotNull { item ->
                val slug = (item["animeSlug"] as? String)?.trim().orEmpty()
                val title = (item["animeTitle"] as? String)?.trim().orEmpty()
                val epNum = ((item["episodeNumber"] as? Number)?.toInt() ?: 0)
                if (slug.isBlank() || title.isBlank() || epNum < 1) return@mapNotNull null
                WatchHistoryEntry(
                    animeSlug = slug,
                    animeTitle = title,
                    coverUrl = (item["coverUrl"] as? String).orEmpty(),
                    episodeNumber = epNum,
                    positionMs = ((item["positionMs"] as? Number)?.toLong() ?: 0L).coerceAtLeast(0L),
                    durationMs = ((item["durationMs"] as? Number)?.toLong() ?: 0L).coerceAtLeast(0L),
                    updatedAtMillis = ((item["updatedAtMillis"] as? Number)?.toLong() ?: 0L).coerceAtLeast(0L),
                    providerId = AnimeProvider.fromId(item["providerId"] as? String).id,
                    episodeUrl = (item["episodeUrl"] as? String).orEmpty(),
                    profileId = ((item["profileId"] as? String)?.trim().orEmpty()).ifBlank { "default" }
                )
            }

            val rawCollections = (data["collections"] as? List<*>)?.mapNotNull { it as? Map<*, *> }.orEmpty()
            val collections = rawCollections.mapNotNull { item ->
                val cid = (item["id"] as? String)?.trim().orEmpty()
                val cname = (item["name"] as? String)?.trim().orEmpty()
                if (cid.isBlank() || cname.isBlank()) return@mapNotNull null
                val keys = (item["animeKeys"] as? List<*>)
                    ?.mapNotNull { (it as? String)?.trim()?.takeIf { s -> s.isNotBlank() } }
                    .orEmpty()
                CustomAnimeCollection(
                    id = cid,
                    name = cname,
                    profileId = ((item["profileId"] as? String)?.trim().orEmpty()).ifBlank { "default" },
                    animeKeys = keys,
                    createdAtMillis = ((item["createdAtMillis"] as? Number)?.toLong() ?: 0L).coerceAtLeast(0L)
                )
            }

            Result.success(
                DeviceLinkBundle(
                    linkCode = code,
                    ownerUserId = (data["ownerUserId"] as? String).orEmpty(),
                    sourceDeviceName = (data["sourceDeviceName"] as? String).orEmpty().ifBlank { "Otro dispositivo" },
                    profiles = profiles,
                    favorites = favorites,
                    history = history,
                    collections = collections,
                    preferredTheme = (data["preferredTheme"] as? String).orEmpty().ifBlank { AppColorTheme.KITSUNE_RED.name },
                    amoledBlack = (data["amoledBlack"] as? Boolean) ?: false,
                    preferredAudio = (data["preferredAudio"] as? String).orEmpty().ifBlank { "ask" },
                    autoPlayNext = (data["autoPlayNext"] as? Boolean) ?: true,
                    autoSkipOpening = (data["autoSkipOpening"] as? Boolean) ?: false,
                    scheduleTimeZoneId = (data["scheduleTimeZoneId"] as? String).orEmpty(),
                    expiresAtMillis = expiresAtMillis
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(Exception(handleFirestoreError(e, OperationType.GET, path)))
        }
    }
}
