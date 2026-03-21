package com.tecopeco.pedidoruta.security

import android.content.Context

class SessionManager(context: Context) {

    private val prefs = context.getSharedPreferences("pedidoruta_session", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_COMMERCIAL_INI = "commercial_ini"
        private const val KEY_COMMERCIAL_NAME = "commercial_name"
    }

    fun saveCommercial(ini: String, name: String) {
        prefs.edit()
            .putString(KEY_COMMERCIAL_INI, ini.trim())
            .putString(KEY_COMMERCIAL_NAME, name.trim())
            .apply()
    }

    fun getCommercialIni(): String? = prefs.getString(KEY_COMMERCIAL_INI, null)

    fun getCommercialName(): String? = prefs.getString(KEY_COMMERCIAL_NAME, null)

    fun clear() {
        prefs.edit().clear().apply()
    }
}