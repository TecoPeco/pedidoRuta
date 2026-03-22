package com.tecopeco.pedidoruta.data.db.entities

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "clients",
    indices = [
        Index(value = ["iid"], unique = true),
        Index(value = ["route"]),
        Index(value = ["name"]),
        Index(value = ["fiscalName"])
    ]
)
data class ClientEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,

    val iid: String,       // IID_CLIENTE
    val name: String,      // NOMBRE_COMERCIAL
    val fiscalName: String? = null, // NOMBRE_FISCAL / RAZON_SOCIAL
    val address: String,
    val municipio: String,
    val route: String,
    val phone: String,
    val cif: String,
    val payCode: String,   // FORMA_PAGO
    val payText: String    // F.PAGO_TXT
)
