package com.example.chronovaultwms.core.auth

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

class SessionManager(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    companion object {
        private const val PREF_NAME = "chronovault_session"
        private const val KEY_TOKEN = "jwt_token"
        private const val KEY_USER_ID = "user_id"
        private const val KEY_USERNAME = "username"
        private const val KEY_FULL_NAME = "full_name"
        private const val KEY_ROLE = "user_role"
        private const val KEY_SESSION_ID = "session_id"
        private const val KEY_LAST_ACTIVE = "last_active_millis"
        private const val KEY_IS_LOGGED_IN = "is_logged_in"
    }

    fun saveSession(
        token: String,
        userId: String,
        fullName: String,
        role: String,
        username: String = "",
        sessionId: String = ""
    ) {
        prefs.edit {
            putString(KEY_TOKEN, token)
            putString(KEY_USER_ID, userId)
            putString(KEY_USERNAME, username)
            putString(KEY_FULL_NAME, fullName)
            putString(KEY_ROLE, role)
            if (sessionId.isNotBlank()) {
                putString(KEY_SESSION_ID, sessionId)
            }
            putLong(KEY_LAST_ACTIVE, System.currentTimeMillis())
            putBoolean(KEY_IS_LOGGED_IN, true)
        }
    }

    fun getToken(): String? = prefs.getString(KEY_TOKEN, null)
    fun getUserId(): String? = prefs.getString(KEY_USER_ID, null)
    fun getUsername(): String? = prefs.getString(KEY_USERNAME, null)
    fun getFullName(): String? = prefs.getString(KEY_FULL_NAME, null)
    fun getRole(): String? = prefs.getString(KEY_ROLE, null)
    fun getSessionId(): String? = prefs.getString(KEY_SESSION_ID, null)
    fun getLastActiveMillis(): Long = prefs.getLong(KEY_LAST_ACTIVE, 0L)
    fun touchLastActive() {
        prefs.edit { putLong(KEY_LAST_ACTIVE, System.currentTimeMillis()) }
    }
    fun isLoggedIn(): Boolean = prefs.getBoolean(KEY_IS_LOGGED_IN, false)

    fun clearSession() {
        prefs.edit { clear() }
    }
}

