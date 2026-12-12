package com.barlog.android.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement

val barLogJson = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    isLenient = true
    encodeDefaults = true
}

@Serializable
data class ApiErrorBody(
    val message: String? = null,
    val status: Int? = null
)

@Serializable
data class User(
    val userId: String = "",
    val email: String = "",
    val displayName: String = "",
    val avatarUrl: String? = null,
    val preferredUnit: String? = "KG",
    val hasPassword: Boolean = false
)

@Serializable
data class AuthResponse(
    val token: String,
    val user: User
)

@Serializable
data class GoogleAuthRequest(val idToken: String)

@Serializable
data class LoginRequest(val email: String, val password: String)

@Serializable
data class UpdateMeRequest(val displayName: String)

@Serializable
data class UpdatePreferencesRequest(val preferredUnit: String)

@Serializable
data class ChangePasswordRequest(val currentPassword: String?, val newPassword: String)

@Serializable
data class JournalRecap(val exercises: List<String> = emptyList(), val sets: Int = 0, val reps: Int = 0)

@Serializable
data class JournalDto(
    val id: String,
    val sessionId: String,
    val sessionDate: String = "",
    val mood: String = "OKAY",
    val energy: Int? = null,
    val tags: List<String> = emptyList(),
    val body: String? = null,
    val createdAt: String? = null,
    val updatedAt: String? = null,
    val recap: JournalRecap? = null
)

@Serializable
data class JournalRequest(val mood: String, val energy: Int?, val tags: List<String>, val body: String)

@Serializable
data class ExerciseDto(
    val id: Long,
    val name: String,
    val type: String = "",
    val category: String = "",
    val analysisSupported: Boolean = false,
    val progressions: List<String> = emptyList(),
    val hold: Boolean = false
)

@Serializable
data class PagedSessions(
    val items: List<WorkoutSession> = emptyList(),
    val page: Int = 0,
    val size: Int = 20,
    val totalItems: Long = 0,
    val totalPages: Int = 0,
    val hasNext: Boolean = false
)

@Serializable
data class WorkoutSession(
    val id: String,
    val date: String = "",
    val startedAt: String = "",
    val endedAt: String? = null,
    val notes: String? = null,
    val sets: List<WorkoutSet> = emptyList(),
    val mood: String? = null
)

@Serializable
data class WorkoutSet(
    val id: String,
    val sessionId: String = "",
    val sessionDate: String = "",
    val exerciseId: Long = 0L,
    val exerciseName: String = "",
    val setNumber: Int = 1,
    val reps: Int = 0,
    val progression: String? = null,
    val weightKg: Double = 0.0,
    val rpe: Int? = null,
    val notes: String? = null,
    val createdAt: String = "",
    val video: VideoDto? = null,
    val sets: Int = 1,
    val holdSeconds: Int? = null,
    val exerciseType: String = "",
    val hold: Boolean = false,
    val perSet: List<Int>? = null
)

@Serializable
data class CreateSessionRequest(val notes: String? = null)

@Serializable
data class UpdateSessionRequest(val notes: String? = null)

@Serializable
data class SetRequest(
    val exerciseId: Long,
    val progression: String = "Standard",
    val sets: Int,
    val perSet: List<Int>,
    val weightKg: Double = 0.0,
    val rpe: Int? = null,
    val notes: String? = null
)

@Serializable
data class ProgressTotals(
    val volume: Long = 0L,
    val maxReps: Int = 0,
    val sessions: Int = 0
)

@Serializable
data class ProgressPoint(
    val date: String,
    val volume: Long = 0L,
    val maxReps: Int = 0,
    val sessions: Int = 0
)

@Serializable
data class ProgressResponse(
    val totals: ProgressTotals = ProgressTotals(),
    val points: List<ProgressPoint> = emptyList()
)

@Serializable
data class UploadUrlRequest(
    val fileName: String,
    val contentType: String,
    val sizeBytes: Long
)

@Serializable
data class UploadUrlResponse(
    val key: String,
    val uploadUrl: String,
    val headers: Map<String, String> = emptyMap(),
    val expiresAt: String? = null
)

@Serializable
data class ConfirmVideoRequest(
    val key: String,
    val fileName: String,
    val durationSeconds: Double? = null
)

@Serializable
data class VideoDto(
    val id: String,
    val url: String? = null,
    val status: String = "UPLOADED",
    val analysis: JsonObject? = null,
    val fileName: String? = null,
    val durationSeconds: Double? = null
) {
    fun parsedAnalysis(): AnalysisResult? {
        val obj = analysis ?: return null
        return runCatching {
            barLogJson.decodeFromJsonElement<AnalysisResult>(obj)
        }.getOrNull()
    }
}

@Serializable
data class FeedbackItem(
    val type: String = "POSITIVE",
    val t: String? = null,
    val text: String = ""
)

@Serializable
data class AnalysisResult(
    val status: String? = null,
    val overall: String? = null,
    val repsDetected: Int? = null,
    val partialReps: Int? = null,
    val holdSeconds: Double? = null,
    val summary: String? = null,
    val failureReason: String? = null,
    val exercise: String? = null,
    val items: List<FeedbackItem> = emptyList()
)

fun failureReasonMessage(reason: String?): String = when (reason) {
    "POOR_LIGHTING" -> "The video was too dark to read your movement."
    "OCCLUSION" -> "Part of your body was hidden from the camera."
    "DETECTION_FAILED" -> "We could not find your body in the video."
    "SERVICE_UNAVAILABLE" -> "Form analysis is offline right now. Your video is saved."
    null, "" -> "We could not analyze this video."
    else -> "Analysis could not be completed ($reason)."
}

fun formatWeight(weightKg: Double, unit: String): String {
    if (weightKg <= 0.0) return "BW"
    return if (unit.equals("LB", ignoreCase = true)) {
        val lb = weightKg * 2.20462
        if (lb % 1.0 < 0.05) "+${lb.toInt()} lb" else "+${"%.1f".format(lb)} lb"
    } else {
        if (weightKg % 1.0 == 0.0) "+${weightKg.toInt()} kg" else "+${"%.1f".format(weightKg)} kg"
    }
}
