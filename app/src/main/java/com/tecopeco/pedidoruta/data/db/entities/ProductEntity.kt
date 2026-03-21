package com.tecopeco.pedidoruta.data.db.entities

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "products",
    indices = [
        Index(value = ["code"], unique = true),
        Index(value = ["familyCode"]),
        Index(value = ["familyName"])
    ]
)
data class ProductEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,

    val code: String,                // REF
    val description: String,         // NOMBRE PRODUCTO
    val familyCode: String,          // COD_FAMILIA
    val familyName: String,          // FAMILIA

    // --- NUEVO ---
    val pvpCents: Int? = null,       // PVP general
    val priceUnitCents: Int? = null, // Precio por unidad
    val priceKgCents: Int? = null,   // Precio por kilo

    val unitType: String? = null,    // "UD" | "KG"
    val weightKg: Double? = null,    // Peso del producto
    val unitsPerBox: Int? = null,    // Uds por caja
    val notes: String? = null        // Observaciones
)
