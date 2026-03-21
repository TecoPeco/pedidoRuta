package com.tecopeco.pedidoruta.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

@Entity(
    tableName = "order_lines",
    primaryKeys = ["orderNo", "ref", "name"],
    foreignKeys = [
        ForeignKey(
            entity = OrderEntity::class,
            parentColumns = ["orderNo"],
            childColumns = ["orderNo"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("orderNo")]
)
data class OrderLineEntity(
    val orderNo: String,
    val ref: String,
    val name: String,
    val qty: Int,
    val isFreeLine: Boolean,

    // precios congelados (para histórico / resumen)
    val unitPriceCentsUsed: Int? = null,
    val lineTotalCents: Int? = null
)