package com.example.data.remote

import android.content.Context
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class FirestoreRepository(
    private val db: FirebaseFirestore?,
    private val auth: FirebaseAuth?
) {
    constructor(context: Context) : this(
        db = if (runCatching { FirebaseApp.getApps(context.applicationContext).isNotEmpty() }.getOrDefault(false)) {
            runCatching {
                val ctx = context.applicationContext
                val resId = ctx.resources.getIdentifier("firestore_database_id", "string", ctx.packageName)
                val dbId = if (resId != 0) ctx.getString(resId) else "ai-studio-android-harshai-1ebe8846-b2e8-48b7-8ef3-d5bdf79e6fde"
                FirebaseFirestore.getInstance(dbId)
            }.getOrNull()
        } else null,
        auth = if (runCatching { FirebaseApp.getApps(context.applicationContext).isNotEmpty() }.getOrDefault(false)) {
            runCatching { Firebase.auth }.getOrNull()
        } else null
    )

    private fun requireDb(): FirebaseFirestore =
        db ?: throw IllegalStateException("Cloud Firestore is inactive in local direct-open mode.")

    private fun requireUserId(): String =
        auth?.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")

    // --- Memories ---
    fun observeMemories(userId: String): Flow<List<CloudMemoryItem>> {
        val firestore = db ?: return emptyFlow()
        if (auth?.currentUser?.uid != userId || userId.isBlank()) return emptyFlow()
        return flow {
            val path = "users/$userId/memories"
            emitAll(
                firestore.collection("users").document(userId).collection("memories")
                    .snapshots()
                    .map { snapshot ->
                        snapshot.toObjects(
                            CloudMemoryItem::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        ).sortedByDescending { it.updatedAt?.seconds ?: 0L }
                    }
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        val exceptionToLog = firestoreError ?: (error as? Exception)
                        if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                            handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                        }
                        throw error
                    }
            )
        }
    }

    suspend fun addMemory(
        title: String,
        content: String,
        category: MemoryCategory,
        pinned: Boolean = false,
        customId: String? = null
    ): Result<String> {
        if (db == null || auth?.currentUser == null) {
            return Result.failure(IllegalStateException("Local mode active (cloud sync optional)."))
        }
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/memories"
        return try {
            val firestore = requireDb()
            val uid = requireUserId()
            val cleanTitle = title.trim().take(120)
            val cleanContent = content.trim().take(2000)
            require(cleanTitle.isNotEmpty()) { "Memory title cannot be empty" }
            require(cleanContent.isNotEmpty()) { "Memory content cannot be empty" }

            val col = firestore.collection("users").document(uid).collection("memories")
            val docRef = if (customId != null && ID_REGEX.matches(customId)) col.document(customId) else col.document()
            docPath = docRef.path

            val payload = mapOf(
                "userId" to uid,
                "title" to cleanTitle,
                "content" to cleanContent,
                "category" to category.name,
                "pinned" to pinned,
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

    suspend fun updateMemory(
        memoryId: String,
        title: String,
        content: String,
        category: MemoryCategory,
        pinned: Boolean
    ): Result<Unit> {
        if (db == null || auth?.currentUser == null) {
            return Result.failure(IllegalStateException("Local mode active (cloud sync optional)."))
        }
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/memories/$memoryId"
        return try {
            val firestore = requireDb()
            val uid = requireUserId()
            require(ID_REGEX.matches(memoryId)) { "Invalid memory ID" }
            val cleanTitle = title.trim().take(120)
            val cleanContent = content.trim().take(2000)
            require(cleanTitle.isNotEmpty()) { "Memory title cannot be empty" }
            require(cleanContent.isNotEmpty()) { "Memory content cannot be empty" }

            val docRef = firestore.collection("users").document(uid).collection("memories").document(memoryId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "title" to cleanTitle,
                    "content" to cleanContent,
                    "category" to category.name,
                    "pinned" to pinned,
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

    suspend fun toggleMemoryPin(memoryId: String, pinned: Boolean): Result<Unit> {
        if (db == null || auth?.currentUser == null) {
            return Result.failure(IllegalStateException("Local mode active (cloud sync optional)."))
        }
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/memories/$memoryId"
        return try {
            val firestore = requireDb()
            val uid = requireUserId()
            require(ID_REGEX.matches(memoryId)) { "Invalid memory ID" }
            val docRef = firestore.collection("users").document(uid).collection("memories").document(memoryId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "pinned" to pinned,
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

    suspend fun deleteMemory(memoryId: String): Result<Unit> {
        if (db == null || auth?.currentUser == null) {
            return Result.failure(IllegalStateException("Local mode active (cloud sync optional)."))
        }
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/memories/$memoryId"
        return try {
            val firestore = requireDb()
            val uid = requireUserId()
            require(ID_REGEX.matches(memoryId)) { "Invalid memory ID" }
            val docRef = firestore.collection("users").document(uid).collection("memories").document(memoryId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    // --- Conversations ---
    suspend fun syncConversation(
        conversationId: String,
        title: String,
        lastMessagePreview: String,
        provider: String,
        messageCount: Int,
        isNew: Boolean
    ): Result<Unit> {
        if (db == null || auth?.currentUser == null) {
            return Result.failure(IllegalStateException("Local mode active (cloud sync optional)."))
        }
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/conversations/$conversationId"
        return try {
            val firestore = requireDb()
            val uid = requireUserId()
            require(ID_REGEX.matches(conversationId)) { "Invalid conversation ID" }
            val docRef = firestore.collection("users").document(uid).collection("conversations").document(conversationId)
            docPath = docRef.path
            val safeTitle = title.trim().ifEmpty { "Harsh AI Chat" }.take(120)
            val safePreview = lastMessagePreview.trim().take(300)
            val safeProvider = provider.trim().ifEmpty { "Gemini 4 Hydrogen" }.take(60)
            val safeCount = messageCount.coerceIn(0, 10000)

            if (isNew) {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "title" to safeTitle,
                        "lastMessagePreview" to safePreview,
                        "provider" to safeProvider,
                        "messageCount" to safeCount,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.update(
                    mapOf(
                        "title" to safeTitle,
                        "lastMessagePreview" to safePreview,
                        "provider" to safeProvider,
                        "messageCount" to safeCount,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, if (isNew) OperationType.CREATE else OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    // --- Autonomous Agent Tasks ---
    fun observeAgentTasks(userId: String): Flow<List<CloudAgentTaskRecord>> {
        val firestore = db ?: return emptyFlow()
        if (auth?.currentUser?.uid != userId || userId.isBlank()) return emptyFlow()
        return flow {
            val path = "users/$userId/tasks"
            emitAll(
                firestore.collection("users").document(userId).collection("tasks")
                    .snapshots()
                    .map { snapshot ->
                        snapshot.toObjects(
                            CloudAgentTaskRecord::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        ).sortedByDescending { it.updatedAt?.seconds ?: 0L }
                    }
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        val exceptionToLog = firestoreError ?: (error as? Exception)
                        if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                            handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                        }
                        throw error
                    }
            )
        }
    }

    suspend fun createAgentTask(
        taskId: String,
        command: String,
        status: AgentTaskStatus,
        planSummary: String,
        outputSummary: String,
        stepCount: Int,
        completedSteps: Int
    ): Result<Unit> {
        if (db == null || auth?.currentUser == null) {
            return Result.failure(IllegalStateException("Local mode active (cloud sync optional)."))
        }
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/tasks/$taskId"
        return try {
            val firestore = requireDb()
            val uid = requireUserId()
            require(ID_REGEX.matches(taskId)) { "Invalid task ID" }
            val docRef = firestore.collection("users").document(uid).collection("tasks").document(taskId)
            docPath = docRef.path
            val safeSteps = stepCount.coerceIn(0, 50)
            val safeCompleted = completedSteps.coerceIn(0, safeSteps)
            docRef.set(
                mapOf(
                    "userId" to uid,
                    "command" to command.trim().ifEmpty { "Task" }.take(1000),
                    "status" to status.name,
                    "planSummary" to planSummary.take(2000),
                    "outputSummary" to outputSummary.take(4000),
                    "stepCount" to safeSteps,
                    "completedSteps" to safeCompleted,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateAgentTask(
        taskId: String,
        status: AgentTaskStatus,
        planSummary: String,
        outputSummary: String,
        stepCount: Int,
        completedSteps: Int
    ): Result<Unit> {
        if (db == null || auth?.currentUser == null) {
            return Result.failure(IllegalStateException("Local mode active (cloud sync optional)."))
        }
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/tasks/$taskId"
        return try {
            val firestore = requireDb()
            val uid = requireUserId()
            require(ID_REGEX.matches(taskId)) { "Invalid task ID" }
            val docRef = firestore.collection("users").document(uid).collection("tasks").document(taskId)
            docPath = docRef.path
            val safeSteps = stepCount.coerceIn(0, 50)
            val safeCompleted = completedSteps.coerceIn(0, safeSteps)
            docRef.update(
                mapOf(
                    "status" to status.name,
                    "planSummary" to planSummary.take(2000),
                    "outputSummary" to outputSummary.take(4000),
                    "stepCount" to safeSteps,
                    "completedSteps" to safeCompleted,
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

    suspend fun deleteAgentTask(taskId: String): Result<Unit> {
        if (db == null || auth?.currentUser == null) {
            return Result.failure(IllegalStateException("Local mode active (cloud sync optional)."))
        }
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/tasks/$taskId"
        return try {
            val firestore = requireDb()
            val uid = requireUserId()
            require(ID_REGEX.matches(taskId)) { "Invalid task ID" }
            val docRef = firestore.collection("users").document(uid).collection("tasks").document(taskId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    companion object {
        private val ID_REGEX = Regex("^[a-zA-Z0-9_\\-]{1,128}$")
    }
}
