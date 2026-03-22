package com.tecopeco.pedidoruta.data.db

import android.content.Context
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

object DbProvider {

    @Volatile private var INSTANCE: AppDatabase? = null

    private val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            if (tableExists(db, "orders") && !columnExists(db, "orders", "updatedAt")) {
                db.execSQL("ALTER TABLE orders ADD COLUMN updatedAt INTEGER NOT NULL DEFAULT 0")
            }
            if (tableExists(db, "orders")) {
                db.execSQL("UPDATE orders SET updatedAt = createdAt WHERE updatedAt = 0")
            }
            if (tableExists(db, "order_lines")) {
                db.execSQL("CREATE INDEX IF NOT EXISTS index_order_lines_orderNo ON order_lines(orderNo)")
            }
        }
    }

    private val MIGRATION_3_4 = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS order_lines_new (
                    orderNo TEXT NOT NULL,
                    ref TEXT NOT NULL,
                    name TEXT NOT NULL,
                    qty INTEGER NOT NULL,
                    isFreeLine INTEGER NOT NULL,
                    PRIMARY KEY (orderNo, ref, name),
                    FOREIGN KEY(orderNo) REFERENCES orders(orderNo) ON DELETE CASCADE
                )
                """.trimIndent()
            )

            if (tableExists(db, "order_lines")) {
                val hasIsFree = columnExists(db, "order_lines", "isFreeLine")

                if (hasIsFree) {
                    db.execSQL(
                        """
                        INSERT OR REPLACE INTO order_lines_new(orderNo, ref, name, qty, isFreeLine)
                        SELECT orderNo, ref, name, qty,
                               CASE WHEN isFreeLine IS NULL THEN 0 ELSE isFreeLine END
                        FROM order_lines
                        """.trimIndent()
                    )
                } else {
                    db.execSQL(
                        """
                        INSERT OR REPLACE INTO order_lines_new(orderNo, ref, name, qty, 0)
                        SELECT orderNo, ref, name, qty, 0
                        FROM order_lines
                        """.trimIndent()
                    )
                }
            }

            db.execSQL("DROP TABLE IF EXISTS order_lines")
            db.execSQL("ALTER TABLE order_lines_new RENAME TO order_lines")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_order_lines_orderNo ON order_lines(orderNo)")
        }
    }

    // 4 -> 5: añade columnas nuevas a products
    private val MIGRATION_4_5 = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            if (!tableExists(db, "products")) return

            addColumnIfMissing(db, "products", "pvpCents", "INTEGER")
            addColumnIfMissing(db, "products", "priceUnitCents", "INTEGER")
            addColumnIfMissing(db, "products", "priceKgCents", "INTEGER")
            addColumnIfMissing(db, "products", "unitsPerBox", "INTEGER")

            addColumnIfMissing(db, "products", "unitType", "TEXT")
            addColumnIfMissing(db, "products", "notes", "TEXT")

            addColumnIfMissing(db, "products", "weightKg", "REAL")
        }
    }

    // 5 -> 6: añade columnas nuevas a order_lines
    private val MIGRATION_5_6 = object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
            if (!tableExists(db, "order_lines")) return
            addColumnIfMissing(db, "order_lines", "unitPriceCentsUsed", "INTEGER")
            addColumnIfMissing(db, "order_lines", "lineTotalCents", "INTEGER")
        }
    }

    // ✅ 6 -> 7: añade sentAt a orders (fecha real de envío)
    private val MIGRATION_6_7 = object : Migration(6, 7) {
        override fun migrate(db: SupportSQLiteDatabase) {
            if (!tableExists(db, "orders")) return
            addColumnIfMissing(db, "orders", "sentAt", "INTEGER")

            // Para pedidos ya enviados en versiones anteriores:
            // usa updatedAt como aproximación a "enviado"
            db.execSQL(
                """
                UPDATE orders
                SET sentAt = CASE 
                    WHEN status = 'SENT' AND (sentAt IS NULL OR sentAt = 0) THEN updatedAt
                    ELSE sentAt
                END
                """.trimIndent()
            )
        }
    }

    // 7 -> 8: añade nombre fiscal opcional a clients para búsqueda ampliada
    private val MIGRATION_7_8 = object : Migration(7, 8) {
        override fun migrate(db: SupportSQLiteDatabase) {
            if (!tableExists(db, "clients")) return
            addColumnIfMissing(db, "clients", "fiscalName", "TEXT")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_clients_fiscalName ON clients(fiscalName)")
        }
    }

    fun get(context: Context): AppDatabase {
        return INSTANCE ?: synchronized(this) {
            INSTANCE ?: Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                "pedidoruta.db"
            )
                .addMigrations(
                    MIGRATION_2_3,
                    MIGRATION_3_4,
                    MIGRATION_4_5,
                    MIGRATION_5_6,
                    MIGRATION_6_7,
                    MIGRATION_7_8
                )
                .build()
                .also { INSTANCE = it }
        }
    }

    private fun addColumnIfMissing(db: SupportSQLiteDatabase, table: String, column: String, type: String) {
        if (!columnExists(db, table, column)) {
            db.execSQL("ALTER TABLE $table ADD COLUMN $column $type")
        }
    }

    private fun columnExists(db: SupportSQLiteDatabase, table: String, column: String): Boolean {
        val c = db.query("PRAGMA table_info($table)")
        c.use {
            val idx = it.getColumnIndex("name")
            while (it.moveToNext()) {
                if (it.getString(idx).equals(column, ignoreCase = true)) return true
            }
        }
        return false
    }

    private fun tableExists(db: SupportSQLiteDatabase, table: String): Boolean {
        val c = db.query(
            "SELECT name FROM sqlite_master WHERE type='table' AND name=?",
            arrayOf(table)
        )
        c.use { return it.moveToFirst() }
    }
}
