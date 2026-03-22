package com.tecopeco.pedidoruta.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.tecopeco.pedidoruta.data.db.daos.BackupDao
import com.tecopeco.pedidoruta.data.db.daos.ClientsDao
import com.tecopeco.pedidoruta.data.db.daos.ProductsDao
import com.tecopeco.pedidoruta.data.db.entities.ClientEntity
import com.tecopeco.pedidoruta.data.db.entities.ProductEntity

@TypeConverters(Converters::class)
@Database(
    entities = [
        ClientEntity::class,
        ProductEntity::class,
        OrderEntity::class,
        OrderLineEntity::class // ✅ ahora sí la ve (es del mismo package data.db)
    ],
    version = 8,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun clientsDao(): ClientsDao
    abstract fun productsDao(): ProductsDao
    abstract fun ordersDao(): OrdersDao
    abstract fun backupDao(): BackupDao
}
