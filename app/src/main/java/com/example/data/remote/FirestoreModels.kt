package com.example.data.remote

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class MemoryCategory(val label: String) {
    PREFERENCE("Preference"),
    FACT("Personal Fact"),
    TASK("Task Pattern"),
    CONTACT("Contact Context"),
    STYLE("Response Style"),
    GENERAL("General");

    companion object {
        fun fromRaw(raw: String): MemoryCategory =
            entries.firstOrNull { it.name == raw } ?: GENERAL
    }
}

enum class AgentTaskStatus(val label: String) {
    QUEUED("Queued"),
    PLANNING("Planning"),
    RUNNING("Running"),
    PAUSED("Paused"),
    AWAITING_CONFIRMATION("Needs Confirmation"),
    COMPLETED("Completed"),
    FAILED("Failed"),
    CANCELLED("Cancelled");

    val isTerminal: Boolean
        get() = this == COMPLETED || this == CANCELLED

    companion object {
        fun fromRaw(raw: String): AgentTaskStatus =
            entries.firstOrNull { it.name == raw } ?: QUEUED
    }
}

@Keep
@IgnoreExtraProperties
data class CloudMemoryItem(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val content: String = "",
    val category: String = MemoryCategory.GENERAL.name,
    val pinned: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudConversationSummary(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val lastMessagePreview: String = "",
    val provider: String = "Gemini 4 Hydrogen",
    val messageCount: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudAgentTaskRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val command: String = "",
    val status: String = AgentTaskStatus.QUEUED.name,
    val planSummary: String = "",
    val outputSummary: String = "",
    val stepCount: Long = 0L,
    val completedSteps: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)
