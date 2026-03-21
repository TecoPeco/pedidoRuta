package com.tecopeco.pedidoruta.data.db.daos

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.tecopeco.pedidoruta.data.db.entities.ProductEntity

@Dao
interface ProductsDao {

    // ✅ Catálogo completo
    @Query("SELECT * FROM products ORDER BY familyName, description")
    suspend fun getAll(): List<ProductEntity>

    // ✅ Alias claro para export/backup
    @Query("SELECT * FROM products ORDER BY familyName, description")
    suspend fun allProducts(): List<ProductEntity>

    // ✅ Buscar sin cargar TODO (para el buscador del catálogo)
    @Query(
        """
        SELECT * FROM products
        WHERE
            code LIKE '%' || :q || '%'
            OR description LIKE '%' || :q || '%'
            OR familyName LIKE '%' || :q || '%'
            OR familyCode LIKE '%' || :q || '%'
        ORDER BY familyName, description
        LIMIT :limit
        """
    )
    suspend fun search(q: String, limit: Int = 500): List<ProductEntity>

    // ✅ Resolver rápido por REF
    @Query("SELECT * FROM products WHERE code = :code LIMIT 1")
    suspend fun byCode(code: String): ProductEntity?

    // ✅ NUEVO: resolver muchos códigos de golpe (para calcular importes del pedido sin N queries)
    @Query("SELECT * FROM products WHERE code IN (:codes)")
    suspend fun byCodes(codes: List<String>): List<ProductEntity>

    // ✅ Opcional: filtrar por familia
    @Query("SELECT * FROM products WHERE familyCode = :familyCode ORDER BY description")
    suspend fun byFamily(familyCode: String): List<ProductEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<ProductEntity>)

    @Query("DELETE FROM products")
    suspend fun deleteAll()
}
