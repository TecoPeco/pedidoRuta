package com.tecopeco.pedidoruta.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "orders")
data class OrderEntity(
    @PrimaryKey val orderNo: String,
    val createdAt: Long,
    val updatedAt: Long,

    // ✅ v7: fecha real de envío (solo se fija la primera vez que pasa a SENT)
    val sentAt: Long? = null,

    val clientName: String,
    val routeName: String,
    val commercialIni: String,
    val status: OrderStatus,
    val observations: String,
    val msgPlain: String,
    val msgWhatsapp: String
)