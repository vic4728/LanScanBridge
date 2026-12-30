package com.lanscan.bridge.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ScanDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(record: ScanRecordEntity): Long

    @Query("UPDATE scan_records SET deliveryStatus = :status, ackMessage = :message WHERE scanId = :scanId")
    suspend fun updateDelivery(scanId: String, status: String, message: String?)

    @Query(
        "UPDATE scan_records SET deliveryStatus = 'unsent', ackMessage = '连接已断开，未收到电脑确认' " +
            "WHERE deliveryStatus = 'pending'"
    )
    suspend fun markPendingUnsent(): Int

    @Query("SELECT * FROM scan_records ORDER BY createdAt DESC, id DESC LIMIT :limit")
    fun observeRecent(limit: Int = 300): Flow<List<ScanRecordEntity>>

    @Query("SELECT COUNT(*) FROM scan_records")
    suspend fun count(): Int

 @Query("DELETE FROM scan_records")
    suspend fun clear()
}

@Dao
interface KnownHostDao {
    @Query("SELECT * FROM known_hosts ORDER BY lastConnectedAt DESC")
    fun observeAll(): Flow<List<KnownHostEntity>>

    @Query("SELECT * FROM known_hosts WHERE instanceId = :instanceId LIMIT 1")
    suspend fun find(instanceId: String): KnownHostEntity?

    @Query("SELECT * FROM known_hosts ORDER BY lastConnectedAt DESC LIMIT 1")
    suspend fun mostRecent(): KnownHostEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(host: KnownHostEntity)

    @Query("DELETE FROM known_hosts WHERE instanceId = :instanceId")
    suspend fun delete(instanceId: String)
}
