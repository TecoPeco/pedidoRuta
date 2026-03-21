package com.tecopeco.pedidoruta.data.db.daos

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.tecopeco.pedidoruta.data.db.OrderEntity
import com.tecopeco.pedidoruta.data.db.OrderLineEntity
import com.tecopeco.pedidoruta.data.db.entities.ClientEntity
import com.tecopeco.pedidoruta.data.db.entities.ProductEntity

@Dao
interface BackupDao {

    // --- INSERT helpers (para poder insertar listas en una transacción) ---
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrders(items: List<OrderEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrderLines(items: List<OrderLineEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertClients(items: List<ClientEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProducts(items: List<ProductEntity>)

    // --- DELETE helpers ---
    @Query("DELETE FROM order_lines")
    suspend fun deleteAllOrderLines()

    @Query("DELETE FROM orders")
    suspend fun deleteAllOrders()

    @Query("DELETE FROM clients")
    suspend fun deleteAllClients()

    @Query("DELETE FROM products")
    suspend fun deleteAllProducts()

    /**
     * ✅ RESET TOTAL (móvil limpio) + RESTAURAR backup TODO
     * Orden: líneas -> orders -> catálogo
     */
    @Transaction
    suspend fun replaceAllEverything(
        clients: List<ClientEntity>,
        products: List<ProductEntity>,
        orders: List<OrderEntity>,
        lines: List<OrderLineEntity>
    ) {
        deleteAllOrderLines()
        deleteAllOrders()
        deleteAllClients()
        deleteAllProducts()

        if (clients.isNotEmpty()) insertClients(clients)
        if (products.isNotEmpty()) insertProducts(products)
        if (orders.isNotEmpty()) insertOrders(orders)
        if (lines.isNotEmpty()) insertOrderLines(lines)
    }

    /**
     * ✅ Solo pedidos (por si quieres “Restaurar pedidos” sin tocar catálogo)
     */
    @Transaction
    suspend fun replaceAllOrdersOnly(
        orders: List<OrderEntity>,
        lines: List<OrderLineEntity>
    ) {
        deleteAllOrderLines()
        deleteAllOrders()
        if (orders.isNotEmpty()) insertOrders(orders)
        if (lines.isNotEmpty()) insertOrderLines(lines)
    }

    /**
     * ✅ “Borrar todo” (móvil limpio sin restaurar nada)
     */
    @Transaction
    suspend fun wipeAll() {
        deleteAllOrderLines()
        deleteAllOrders()
        deleteAllClients()
        deleteAllProducts()
    }
}
