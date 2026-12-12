package com.barlog.android.data

import com.barlog.android.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

class ApiException(
    message: String,
    val statusCode: Int = 0
) : Exception(message)

class BarLogApi(
    private val session: SessionStore,
    private val baseUrl: String = BuildConfig.API_URL
) {
    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    private suspend inline fun <reified T> request(
        method: String,
        path: String,
        bodyJson: String? = null,
        isAuthEndpoint: Boolean = false
    ): T = withContext(Dispatchers.IO) {
        val url = if (path.startsWith("http")) path else "$baseUrl$path"
        val builder = Request.Builder()
            .url(url)
            .header("Content-Type", "application/json")

        val token = session.getToken()
        if (!token.isNullOrBlank()) {
            builder.header("Authorization", "Bearer $token")
        }

        val reqBody: RequestBody? = when {
            bodyJson != null -> bodyJson.toRequestBody(jsonMedia)
            method == "POST" || method == "PATCH" || method == "PUT" ->
                ByteArray(0).toRequestBody(jsonMedia)
            else -> null
        }

        builder.method(method, reqBody)

        val response = try {
            client.newCall(builder.build()).execute()
        } catch (e: IOException) {
            throw ApiException(
                "Cannot reach the BarLog server. Check your connection and try again.",
                0
            )
        }

        response.use { resp ->
            val code = resp.code
            val raw = resp.body?.string().orEmpty()

            if (code == 401 && !isAuthEndpoint) {
                session.clear()
                throw ApiException("Session expired. Please sign in again.", 401)
            }

            if (!resp.isSuccessful) {
                val parsedErr = runCatching {
                    barLogJson.decodeFromString<ApiErrorBody>(raw)
                }.getOrNull()
                val msg = parsedErr?.message?.takeIf { it.isNotBlank() }
                    ?: "Request failed (HTTP $code)"
                throw ApiException(msg, code)
            }

            // 202 from /video/confirm still carries the clip, so only a missing body means null.
            if (raw.isBlank() || Unit is T) {
                @Suppress("UNCHECKED_CAST")
                return@withContext null as T
            }

            runCatching {
                barLogJson.decodeFromString<T>(raw)
            }.getOrElse { err ->
                throw ApiException("Unexpected response from server: ${err.message}", code)
            }
        }
    }

    // --- Auth ---
    suspend fun googleSignIn(idToken: String): AuthResponse {
        val resp: AuthResponse = request(
            "POST",
            "/auth/google",
            barLogJson.encodeToString(GoogleAuthRequest(idToken)),
            isAuthEndpoint = true
        )
        session.saveAuth(resp.token, resp.user)
        return resp
    }

    suspend fun login(email: String, password: String): AuthResponse {
        val resp: AuthResponse = request(
            "POST",
            "/auth/login",
            barLogJson.encodeToString(LoginRequest(email, password)),
            isAuthEndpoint = true
        )
        session.saveAuth(resp.token, resp.user)
        return resp
    }

    suspend fun getMe(): User {
        val user: User = request("GET", "/auth/me")
        session.setUser(user)
        return user
    }

    suspend fun updateMe(displayName: String): User {
        val user: User = request(
            "PATCH",
            "/auth/me",
            barLogJson.encodeToString(UpdateMeRequest(displayName))
        )
        session.setUser(user)
        return user
    }

    suspend fun updatePreferences(unit: String): User {
        val user: User = request(
            "PATCH",
            "/auth/me/preferences",
            barLogJson.encodeToString(UpdatePreferencesRequest(unit))
        )
        session.setUser(user)
        return user
    }

    /** Sets a first password (current = null) or changes it; returns a fresh token. */
    suspend fun changePassword(currentPassword: String?, newPassword: String): AuthResponse {
        val resp: AuthResponse = request(
            "PATCH",
            "/auth/me/password",
            barLogJson.encodeToString(ChangePasswordRequest(currentPassword, newPassword)),
            isAuthEndpoint = true   // a wrong current password is a 401 that must not sign the user out
        )
        session.saveAuth(resp.token, resp.user)
        return resp
    }

    suspend fun logout() {
        runCatching { request<Unit?>("POST", "/auth/logout", isAuthEndpoint = true) }
        session.clear()
    }

    // --- Exercises ---
    suspend fun getExercises(): List<ExerciseDto> =
        request("GET", "/exercises")

    // --- Sessions & Sets ---
    suspend fun getSessions(page: Int = 0, size: Int = 20): PagedSessions =
        request("GET", "/sessions?page=$page&size=$size")

    suspend fun getActiveSession(): WorkoutSession? =
        request("GET", "/sessions/active")

    suspend fun createSession(notes: String? = null): WorkoutSession =
        request("POST", "/sessions", barLogJson.encodeToString(CreateSessionRequest(notes)))

    suspend fun getSession(id: String): WorkoutSession =
        request("GET", "/sessions/$id")

    suspend fun updateSessionNotes(id: String, notes: String?): WorkoutSession =
        request("PATCH", "/sessions/$id", barLogJson.encodeToString(UpdateSessionRequest(notes)))

    suspend fun deleteSession(id: String) {
        request<Unit?>("DELETE", "/sessions/$id")
    }

    suspend fun finishSession(id: String): WorkoutSession =
        request("PATCH", "/sessions/$id/finish")

    suspend fun addSet(sessionId: String, body: SetRequest): WorkoutSet =
        request("POST", "/sessions/$sessionId/sets", barLogJson.encodeToString(body))

    suspend fun getSet(id: String): WorkoutSet =
        request("GET", "/sets/$id")

    suspend fun updateSet(id: String, body: SetRequest): WorkoutSet =
        request("PATCH", "/sets/$id", barLogJson.encodeToString(body))

    suspend fun deleteSet(id: String) {
        request<Unit?>("DELETE", "/sets/$id")
    }

    suspend fun getVideoSets(): List<WorkoutSet> =
        request("GET", "/sets?hasVideo=true")

    // --- Progress ---
    suspend fun getProgress(
        range: String = "30",
        exerciseId: Long? = null,
        progression: String? = null
    ): ProgressResponse {
        val params = buildList {
            add("range=$range")
            if (exerciseId != null) add("exerciseId=$exerciseId")
            if (!progression.isNullOrBlank()) add("progression=${java.net.URLEncoder.encode(progression, "UTF-8")}")
        }.joinToString("&")
        return request("GET", "/progress?$params")
    }

    // --- Journal ---
    suspend fun listJournal(): List<JournalDto> = request("GET", "/journal")

    /** null (204) until an entry has been written for the session. */
    suspend fun getJournal(sessionId: String): JournalDto? = request("GET", "/sessions/$sessionId/journal")

    suspend fun saveJournal(sessionId: String, body: JournalRequest): JournalDto =
        request("PUT", "/sessions/$sessionId/journal", barLogJson.encodeToString(body))

    suspend fun deleteJournal(sessionId: String) {
        request<Unit?>("DELETE", "/sessions/$sessionId/journal")
    }

    // --- Video ---
    suspend fun getUploadUrl(setId: String, body: UploadUrlRequest): UploadUrlResponse =
        request("POST", "/sets/$setId/video/upload-url", barLogJson.encodeToString(body))

    suspend fun confirmVideo(setId: String, body: ConfirmVideoRequest): VideoDto =
        request("POST", "/sets/$setId/video/confirm", barLogJson.encodeToString(body))

    suspend fun reanalyzeVideo(videoId: String): VideoDto? =
        request("POST", "/videos/$videoId/reanalyze")
}
