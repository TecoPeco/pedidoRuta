package com.tecopeco.pedidoruta.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface OrdersDao {

    // ----- CABECERA -----

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOrder(order: OrderEntity)

    @Query("SELECT * FROM orders WHERE orderNo = :orderNo LIMIT 1")
    suspend fun getOrder(orderNo: String): OrderEntity?

    @Query("UPDATE orders SET status = :status, updatedAt = :updatedAt WHERE orderNo = :orderNo")
    suspend fun updateStatus(orderNo: String, status: OrderStatus, updatedAt: Long)

    @Query("UPDATE orders SET observations = :observations, updatedAt = :updatedAt WHERE orderNo = :orderNo")
    suspend fun updateObservations(orderNo: String, observations: String, updatedAt: Long)

    @Query("UPDATE orders SET updatedAt = :updatedAt WHERE orderNo = :orderNo")
    suspend fun touch(orderNo: String, updatedAt: Long)

    @Query("SELECT * FROM orders ORDER BY updatedAt DESC, createdAt DESC LIMIT 200")
    suspend fun lastOrders(): List<OrderEntity>

    @Query("SELECT * FROM orders ORDER BY updatedAt DESC, createdAt DESC LIMIT 200")
    fun lastOrdersFlow(): Flow<List<OrderEntity>>

    @Query("SELECT * FROM orders ORDER BY updatedAt DESC, createdAt DESC")
    suspend fun allOrders(): List<OrderEntity>

    @Query("DELETE FROM orders WHERE orderNo = :orderNo")
    suspend fun deleteOrder(orderNo: String)

    @Query("DELETE FROM orders")
    suspend fun deleteAllOrders()

    // ----- LÍNEAS -----

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLines(lines: List<OrderLineEntity>)

    @Query("SELECT * FROM order_lines WHERE orderNo = :orderNo")
    suspend fun linesFor(orderNo: String): List<OrderLineEntity>

    @Query("SELECT * FROM order_lines")
    suspend fun allLines(): List<OrderLineEntity>

    @Query("DELETE FROM order_lines WHERE orderNo = :orderNo")
    suspend fun deleteLines(orderNo: String)

    @Query("DELETE FROM order_lines")
    suspend fun deleteAllLines()

    // ----- RESUMEN IMPORTES -----

    data class AmountRow(
        val cents: Long,
        val orders: Int,
        val unpricedLines: Int
    )

    @Query(
        """
        SELECT
          COALESCE(SUM(COALESCE(l.lineTotalCents, 0)), 0) AS cents,
          COUNT(DISTINCT o.orderNo) AS orders,
          COALESCE(SUM(CASE WHEN (l.lineTotalCents IS NULL OR l.lineTotalCents = 0) THEN 1 ELSE 0 END), 0) AS unpricedLines
        FROM orders o
        LEFT JOIN order_lines l ON l.orderNo = o.orderNo
        WHERE o.status = 'SENT'
          AND o.commercialIni = :commercialIni
          AND COALESCE(o.sentAt, o.createdAt) >= :fromMs
          AND COALESCE(o.sentAt, o.createdAt) < :toMs
        """
    )
    suspend fun amountStats(
        commercialIni: String,
        fromMs: Long,
        toMs: Long
    ): AmountRow

    // ----- “CHIVATO” DE HABITUALES -----

    @Query(
        """
        SELECT 
          l.ref AS ref,
          l.name AS name,
          COUNT(DISTINCT o.orderNo) AS times,
          MAX(o.createdAt) AS lastAt
        FROM order_lines l
        JOIN orders o ON o.orderNo = l.orderNo
        WHERE o.clientName = :clientName
          AND o.status = 'SENT'
          AND o.createdAt >= :sinceMs
          AND (l.isFreeLine = 0 OR l.isFreeLine IS NULL)
          AND l.ref NOT IN (:excludeRefs)
        GROUP BY l.ref, l.name
        HAVING times >= :minTimes
        ORDER BY lastAt DESC, times DESC
        LIMIT :limit
        """
    )
    suspend fun habitualProductsForClient(
        clientName: String,
        sinceMs: Long,
        excludeRefs: List<String>,
        minTimes: Int,
        limit: Int
    ): List<HabitualProductRow>

    // ----- TRANSACCIONES -----

    @Transaction
    suspend fun saveOrderWithLines(order: OrderEntity, lines: List<OrderLineEntity>) {
        upsertOrder(order)
        deleteLines(order.orderNo)
        if (lines.isNotEmpty()) upsertLines(lines)
    }

    @Transaction
    suspend fun deleteOrderWithLines(orderNo: String) {
        deleteLines(orderNo)
        deleteOrder(orderNo)
    }

    @Transaction
    suspend fun replaceAllOrders(orders: List<OrderEntity>, lines: List<OrderLineEntity>) {
        deleteAllLines()
        deleteAllOrders()

        if (orders.isNotEmpty()) {
            for (o in orders) upsertOrder(o)
        }

        if (lines.isNotEmpty()) upsertLines(lines)
    }
}