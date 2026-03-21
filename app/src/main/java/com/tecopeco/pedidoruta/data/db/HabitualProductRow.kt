package com.tecopeco.pedidoruta.data.db

/**
 * Fila para sugerencias de "habituales" en OrderBuilderActivity.
 */
data class HabitualProductRow(
    val ref: String,
    val name: String,
    val times: Int,
    val lastAt: Long
)