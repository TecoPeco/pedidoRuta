package com.tecopeco.pedidoruta.data.db.daos

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.tecopeco.pedidoruta.data.db.entities.ClientEntity

@Dao
interface ClientsDao {

    @Query("SELECT * FROM clients ORDER BY name")
    suspend fun getAll(): List<ClientEntity>

    // ✅ Resuelve nombre real por IID (tolerante a espacios)
    @Query("SELECT name FROM clients WHERE TRIM(iid) = TRIM(:iid) LIMIT 1")
    suspend fun nameByIid(iid: String): String?

    @Query("SELECT DISTINCT route FROM clients WHERE route IS NOT NULL AND TRIM(route) <> '' ORDER BY route")
    suspend fun getDistinctRoutes(): List<String>

    @Query(
        """
        SELECT * FROM clients
        WHERE (:route = 'Todas' OR TRIM(route) = TRIM(:route))
          AND (
              name LIKE '%' || :q || '%'
              OR COALESCE(fiscalName, '') LIKE '%' || :q || '%'
              OR iid LIKE '%' || :q || '%'
          )
        ORDER BY name
        """
    )
    suspend fun search(q: String, route: String): List<ClientEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<ClientEntity>)

    @Query("DELETE FROM clients")
    suspend fun deleteAll()
}
