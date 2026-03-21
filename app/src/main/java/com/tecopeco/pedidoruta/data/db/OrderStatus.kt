package com.tecopeco.pedidoruta.data.db

enum class OrderStatus {
    DRAFT,
    SENT,
    SENT_WAREHOUSE,
    SENT_OFFICE,
    SENT_CLIENT_TEXT,
    SENT_CLIENT_PDF,
    CLOSED
}
