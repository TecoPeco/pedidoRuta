package com.tecopeco.pedidoruta.data.repositories

data class RangeStats(
    val cents: Long,
    val orders: Int,
    val unpricedLines: Int
)