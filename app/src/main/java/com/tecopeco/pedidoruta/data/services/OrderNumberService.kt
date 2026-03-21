package com.tecopeco.pedidoruta.data.services

import android.content.Context

class OrderNumberService(private val context: Context) {

    fun nextOrderNo(commercialIni: String): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = "seq_$commercialIni"
        val next = (prefs.getInt(key, 0) + 1)
        prefs.edit().putInt(key, next).apply()
        return "PR-$commercialIni-${next.toString().padStart(4, '0')}"
    }

    companion object {
        private const val PREFS = "pedidoruta_prefs"
    }
}
