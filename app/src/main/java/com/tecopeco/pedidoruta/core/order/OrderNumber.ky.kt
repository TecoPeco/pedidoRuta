package com.tecopeco.pedidoruta.core.order

import android.content.Context

object OrderNumber {

    private const val PREFS = "pedido_ruta_prefs"
    private const val KEY_PREFIX = "order_seq_" // + INI

    /**
     * Genera el siguiente número de pedido para un comercial (INI) y lo guarda.
     * Ej: PR-ELM-0001, PR-ELM-0002...
     */
    fun next(context: Context, commercialIni: String): String {
        val ini = commercialIni.trim().uppercase().ifEmpty { "INI" }

        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = KEY_PREFIX + ini

        val last = prefs.getInt(key, 0)
        val next = last + 1

        prefs.edit().putInt(key, next).apply()

        return "PR-$ini-${next.toString().padStart(4, '0')}"
    }

    /**
     * Solo lectura (por si luego quieres mostrar "siguiente pedido").
     */
    fun peekNext(context: Context, commercialIni: String): String {
        val ini = commercialIni.trim().uppercase().ifEmpty { "INI" }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = KEY_PREFIX + ini
        val last = prefs.getInt(key, 0)
        val next = last + 1
        return "PR-$ini-${next.toString().padStart(4, '0')}"
    }
}
