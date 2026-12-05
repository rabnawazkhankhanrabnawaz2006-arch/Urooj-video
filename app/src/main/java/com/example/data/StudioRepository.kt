package com.example.data

import android.content.Context
import com.example.R
import com.example.update.AppReleaseManifest
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class StudioRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    suspend fun ensureUserProfile(
        user: FirebaseUser,
        preferredLanguage: String = "en",
        darkThemeEnabled: Boolean = true
    ): Result<Unit> {
        val path = "users/${user.uid}"
        return try {
            val uid = requireUserId()
            check(uid == user.uid) { "Authenticated user mismatch." }
            val docRef = db.collection("users").document(uid)
            val existing = docRef.get().await()
            val safeName = (user.displayName ?: user.email?.substringBefore("@") ?: "Studio Creator")
                .trim().take(80).ifEmpty { "Studio Creator" }
            val safeEmail = (user.email ?: "").trim().take(120)
            val safePhoto = (user.photoUrl?.toString() ?: "").trim().take(500)

            if (!existing.exists()) {
                val payload = mapOf(
                    "userId" to uid,
                    "displayName" to safeName,
                    "email" to safeEmail,
                    "photoUrl" to safePhoto,
                    "preferredLanguage" to preferredLanguage.take(20).ifBlank { "en" },
                    "darkThemeEnabled" to darkThemeEnabled,
                    "storageUsedBytes" to 0L,
                    "storageQuotaBytes" to 2_147_483_648L,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(payload).await()
            } else {
                docRef.update(
                    mapOf(
                        "displayName" to safeName,
                        "email" to safeEmail,
                        "photoUrl" to safePhoto,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    fun observeUserProfile(userId: String): Flow<UserProfile?> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Cross-user profile observation denied." }
        val path = "users/$uid"
        emitAll(
            db.collection("users").document(uid)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObject(
                        UserProfile::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    fun observeProjects(userId: String): Flow<List<VideoProject>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Cross-user project observation denied." }
        val path = "users/$uid/projects"
        emitAll(
            db.collection("users").document(uid).collection("projects")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        VideoProject::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeScenes(userId: String, projectId: String): Flow<List<VideoScene>> = flow {
        val uid = requireUserId()
        check(uid == userId && projectId.isNotBlank()) { "Invalid project scene observation parameters." }
        val path = "users/$uid/projects/$projectId/scenes"
        emitAll(
            db.collection("users").document(uid)
                .collection("projects").document(projectId)
                .collection("scenes")
                .orderBy("orderIndex", Query.Direction.ASCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        VideoScene::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeHistory(userId: String): Flow<List<GenerationHistory>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Cross-user history observation denied." }
        val path = "users/$uid/history"
        emitAll(
            db.collection("users").document(uid).collection("history")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(50)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        GenerationHistory::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun createProject(project: VideoProject): Result<String> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/projects"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid).collection("projects").document()
            docPath = docRef.path
            val safeTitle = project.title.trim().take(120).ifEmpty { "Untitled Studio Project" }
            val payload = mapOf(
                "userId" to uid,
                "title" to safeTitle,
                "projectType" to ProjectType.fromRaw(project.projectType).name,
                "status" to ProjectStatus.fromRaw(project.status).name,
                "prompt" to project.prompt.take(4000),
                "visualStyle" to project.visualStyle.trim().take(60).ifEmpty { VisualStyle.CINEMATIC.label },
                "aspectRatio" to AspectRatioOption.fromRatio(project.aspectRatio).ratio,
                "platformPreset" to PlatformPreset.fromLabel(project.platformPreset).label,
                "resolution" to ExportResolution.fromLabel(project.resolution).label,
                "targetDurationSec" to project.targetDurationSec.coerceIn(1L, 3600L),
                "renderedDurationSec" to project.renderedDurationSec.coerceIn(0L, 3600L),
                "characterBible" to project.characterBible.take(2000),
                "scriptText" to project.scriptText.take(30000),
                "voiceLanguage" to project.voiceLanguage.take(20),
                "voiceGender" to project.voiceGender.take(20),
                "subtitleEnabled" to project.subtitleEnabled,
                "filterName" to project.filterName.take(40),
                "sceneCount" to project.sceneCount.coerceIn(0L, 200L),
                "completedScenes" to project.completedScenes.coerceIn(0L, 200L),
                "progressPercent" to project.progressPercent.coerceIn(0L, 100L),
                "localVideoPath" to project.localVideoPath.take(600),
                "localAudioPath" to project.localAudioPath.take(600),
                "localThumbnailPath" to project.localThumbnailPath.take(600),
                "errorMessage" to project.errorMessage.take(500),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun renameProject(projectId: String, newTitle: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/projects/$projectId"
        return try {
            val uid = requireUserId()
            require(projectId.isNotBlank()) { "Project ID is required." }
            val trimmed = newTitle.trim().take(120)
            require(trimmed.isNotEmpty()) { "Project title cannot be empty." }
            val docRef = db.collection("users").document(uid).collection("projects").document(projectId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "title" to trimmed,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateProjectFields(projectId: String, updates: Map<String, Any>): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/projects/$projectId"
        return try {
            val uid = requireUserId()
            require(projectId.isNotBlank()) { "Project ID is required." }
            val docRef = db.collection("users").document(uid).collection("projects").document(projectId)
            docPath = docRef.path
            val sanitized = updates.toMutableMap().apply {
                remove("id")
                remove("userId")
                remove("projectType")
                remove("createdAt")
                put("updatedAt", FieldValue.serverTimestamp())
            }
            docRef.update(sanitized).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteProject(projectId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/projects/$projectId"
        return try {
            val uid = requireUserId()
            require(projectId.isNotBlank()) { "Project ID is required." }
            val projRef = db.collection("users").document(uid).collection("projects").document(projectId)
            docPath = projRef.path
            val scenes = projRef.collection("scenes").get().await()
            if (!scenes.isEmpty) {
                val batch = db.batch()
                scenes.documents.forEach { batch.delete(it.reference) }
                batch.commit().await()
            }
            projRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun replaceScenes(projectId: String, scenes: List<VideoScene>): Result<List<String>> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/projects/$projectId/scenes"
        return try {
            val uid = requireUserId()
            require(projectId.isNotBlank()) { "Project ID is required." }
            val scenesCol = db.collection("users").document(uid)
                .collection("projects").document(projectId)
                .collection("scenes")
            path = scenesCol.path

            val existing = scenesCol.get().await()
            if (!existing.isEmpty) {
                val deleteBatch = db.batch()
                existing.documents.forEach { deleteBatch.delete(it.reference) }
                deleteBatch.commit().await()
            }

            val createdIds = mutableListOf<String>()
            scenes.chunked(200).forEach { chunk ->
                val batch = db.batch()
                chunk.forEachIndexed { idx, scene ->
                    val ref = if (scene.id.isNotBlank()) scenesCol.document(scene.id) else scenesCol.document()
                    createdIds.add(ref.id)
                    val payload = mapOf(
                        "userId" to uid,
                        "projectId" to projectId,
                        "orderIndex" to scene.orderIndex.coerceIn(0L, 500L),
                        "title" to scene.title.trim().take(120).ifEmpty { "Scene ${idx + 1}" },
                        "visualPrompt" to scene.visualPrompt.take(2000),
                        "narrationText" to scene.narrationText.take(4000),
                        "subtitleText" to scene.subtitleText.take(1000),
                        "cameraMotion" to CameraMotion.fromRaw(scene.cameraMotion).name,
                        "transitionType" to TransitionType.fromRaw(scene.transitionType).name,
                        "durationSec" to scene.durationSec.coerceIn(1L, 120L),
                        "status" to SceneStatus.fromRaw(scene.status).name,
                        "localImagePath" to scene.localImagePath.take(600),
                        "localAudioPath" to scene.localAudioPath.take(600),
                        "errorMessage" to scene.errorMessage.take(500),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    batch.set(ref, payload)
                }
                batch.commit().await()
            }
            Result.success(createdIds)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun updateSceneFields(
        projectId: String,
        sceneId: String,
        updates: Map<String, Any>
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/projects/$projectId/scenes/$sceneId"
        return try {
            val uid = requireUserId()
            require(projectId.isNotBlank() && sceneId.isNotBlank()) { "Project & Scene IDs required." }
            val docRef = db.collection("users").document(uid)
                .collection("projects").document(projectId)
                .collection("scenes").document(sceneId)
            docPath = docRef.path
            val sanitized = updates.toMutableMap().apply {
                remove("id")
                remove("userId")
                remove("projectId")
                remove("createdAt")
                put("updatedAt", FieldValue.serverTimestamp())
            }
            docRef.update(sanitized).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun recordHistory(entry: GenerationHistory): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/history"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid).collection("history").document()
            docPath = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "projectId" to entry.projectId.take(128),
                "actionType" to entry.actionType.take(40),
                "title" to entry.title.trim().take(160).ifEmpty { "Studio Job" },
                "detail" to entry.detail.take(500),
                "status" to entry.status.take(20),
                "outputFormat" to entry.outputFormat.take(20),
                "durationSec" to entry.durationSec.coerceIn(0L, 7200L),
                "fileSizeBytes" to entry.fileSizeBytes.coerceIn(0L, 10_737_418_240L),
                "localOutputPath" to entry.localOutputPath.take(600),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateUserPreferences(
        preferredLanguage: String,
        darkThemeEnabled: Boolean
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "preferredLanguage" to preferredLanguage.take(20).ifBlank { "en" },
                    "darkThemeEnabled" to darkThemeEnabled,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateStorageUsage(bytesUsed: Long): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "storageUsedBytes" to bytesUsed.coerceAtLeast(0L),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    fun observeActiveReleaseManifest(): Flow<AppReleaseManifest?> = flow {
        requireUserId()
        val path = "app_config/release_manifest"
        emitAll(
            db.collection("app_config").document("release_manifest")
                .snapshots()
                .map { snapshot ->
                    if (!snapshot.exists()) null
                    else snapshot.toObject(
                        AppReleaseManifest::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser != null) {
                        handleFirestoreError(toLog, OperationType.GET, path)
                    }
                    emit(null)
                }
        )
    }

    fun observeReleaseHistory(): Flow<List<AppReleaseManifest>> = flow {
        requireUserId()
        val path = "app_releases"
        emitAll(
            db.collection("app_releases")
                .orderBy("versionCode", Query.Direction.DESCENDING)
                .limit(20)
                .snapshots()
                .map { snap ->
                    snap.documents.mapNotNull { doc ->
                        doc.toObject(
                            AppReleaseManifest::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser != null) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    emit(emptyList())
                }
        )
    }

    suspend fun publishReleaseManifest(manifest: AppReleaseManifest): Result<Unit> {
        var docPath = "app_config/release_manifest"
        return try {
            requireUserId()
            val payload = mapOf(
                "versionCode" to manifest.versionCode.coerceIn(1L, 9_999_999L),
                "versionName" to manifest.versionName.trim().take(40).ifEmpty { "1.0" },
                "minSupportedVersionCode" to manifest.minSupportedVersionCode.coerceIn(1L, manifest.versionCode),
                "mandatory" to manifest.mandatory,
                "releaseNotes" to manifest.releaseNotes.trim().take(4000).ifEmpty { "Bug fixes and improvements." },
                "apkUrl" to manifest.apkUrl.trim().take(1000),
                "sha256" to manifest.sha256.trim().lowercase(),
                "fileSizeBytes" to manifest.fileSizeBytes.coerceIn(1024L, 2_147_483_648L),
                "githubOwnerRepo" to manifest.githubOwnerRepo.trim().take(200),
                "publishedByEmail" to (auth.currentUser?.email ?: manifest.publishedByEmail).trim().take(120),
                "publishedAtEpochMs" to System.currentTimeMillis(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            val batch = db.batch()
            val activeRef = db.collection("app_config").document("release_manifest")
            val archiveRef = db.collection("app_releases").document("v${manifest.versionCode}")
            docPath = activeRef.path
            batch.set(activeRef, payload)
            batch.set(archiveRef, payload)
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }
}
