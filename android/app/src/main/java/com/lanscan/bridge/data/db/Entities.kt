package com.lanscan.bridge.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Local scan history row. SQLite-backed through Room. */
@Entity(
    tableName = "scan_records",
    indices = [
        Index(value = ["scanId"], unique = true),
        Index(value = ["createdAt"]),
    ],
)
data class ScanRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val scanId: String,
    val code: String,
    val format: String,
    val hostName: String,
    val hostId: String,
    val hostAddress: String,
    val createdAt: Long,
    val deliveryStatus: String = STATUS_PENDING,
    val ackMessage: String? = null,
) {
    companion object {
        const val STATUS_PENDING = "pending"
        const val STATUS_UNSENT = "unsent"
        const val STATUS_OK = "ok"
        const val STATUS_DUPLICATE = "duplicate"
        const val STATUS_PAUSED = "paused"
        const val STATUS_ERROR = "error"
    }
}

/** A desktop that this phone has successfully paired with; the token enables passwordless reconnects. */
@Entity(tableName = "known_hosts")
data class KnownHostEntity(
    @PrimaryKey val instanceId: String,
    val name: String,
    val address: String,
    val port: Int,
    val token: String,
    val lastConnectedAt: Long,
)
