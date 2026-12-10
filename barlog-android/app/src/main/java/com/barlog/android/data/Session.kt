package com.barlog.android.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class SessionStore(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("barlog_prefs", Context.MODE_PRIVATE)

    private val _user = MutableStateFlow<User?>(null)
    val user: StateFlow<User?> = _user.asStateFlow()

    private val _unit = MutableStateFlow(prefs.getString(KEY_UNIT, "kg") ?: "kg")
    val unit: StateFlow<String> = _unit.asStateFlow()

    fun getToken(): String? = prefs.getString(KEY_TOKEN, null)

    fun saveAuth(token: String, user: User) {
        prefs.edit().putString(KEY_TOKEN, token).apply()
        _user.value = user
    }

    fun setUser(user: User?) {
        _user.value = user
    }

    fun setUnit(unit: String) {
        val normalized = if (unit == "lb") "lb" else "kg"
        prefs.edit().putString(KEY_UNIT, normalized).apply()
        _unit.value = normalized
    }

    fun clear() {
        prefs.edit().remove(KEY_TOKEN).apply()
        _user.value = null
    }

    companion object {
        private const val KEY_TOKEN = "jwt_token"
        private const val KEY_UNIT = "preferred_unit"
    }
}
