package com.tecopeco.pedidoruta.data.db

import androidx.room.TypeConverter

class Converters {

    @TypeConverter
    fun fromOrderStatus(value: OrderStatus?): String? = value?.name

    @TypeConverter
    fun toOrderStatus(value: String?): OrderStatus =
        try {
            if (value.isNullOrBlank()) OrderStatus.DRAFT else OrderStatus.valueOf(value)
        } catch (_: Exception) {
            OrderStatus.DRAFT
        }
}
