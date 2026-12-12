package com.barlog.android.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Holds the JWT and the signed-in user. The user is cached as JSON so the app opens straight
 * to Home after a restart; /auth/me refreshes it in the background.
 */
class SessionStore(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("barlog_prefs", Context.MODE_PRIVATE)

    private val _user = MutableStateFlow(loadCachedUser())
    val user: StateFlow<User?> = _user.asStateFlow()

    /** "KG" or "LB", the backend's PreferredUnit. */
    private val _unit = MutableStateFlow(normalize(prefs.getString(KEY_UNIT, null)))
    val unit: StateFlow<String> = _unit.asStateFlow()

    fun getToken(): String? = prefs.getString(KEY_TOKEN, null)

    fun saveAuth(token: String, user: User) {
        prefs.edit().putString(KEY_TOKEN, token).apply()
        setUser(user)
    }

    fun setUser(user: User?) {
        _user.value = user
        if (user == null) {
            prefs.edit().remove(KEY_USER).apply()
        } else {
            prefs.edit().putString(KEY_USER, barLogJson.encodeToString(User.serializer(), user)).apply()
            user.preferredUnit?.let { setUnit(it) }
        }
    }

    fun setUnit(unit: String) {
        val normalized = normalize(unit)
        prefs.edit().putString(KEY_UNIT, normalized).apply()
        _unit.value = normalized
    }

    fun clear() {
        prefs.edit().remove(KEY_TOKEN).remove(KEY_USER).apply()
        _user.value = null
    }

    private fun loadCachedUser(): User? {
        if (prefs.getString(KEY_TOKEN, null).isNullOrBlank()) return null
        val raw = prefs.getString(KEY_USER, null) ?: return null
        return runCatching { barLogJson.decodeFromString(User.serializer(), raw) }.getOrNull()
    }

    companion object {
        private const val KEY_TOKEN = "jwt_token"
        private const val KEY_USER = "user_json"
        private const val KEY_UNIT = "preferred_unit"

        fun normalize(unit: String?): String = if (unit.equals("LB", ignoreCase = true)) "LB" else "KG"
    }
}
