package com.openhear.app.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.openhear.protocol.BatteryEstimator

data class BatterySampleRow(
    val timestampMs: Long,
    val side: String,
    val address: String,
    val percent: Int,
    val coarse: Int?,
    val charging: Boolean,
    val inCharger: Boolean,
)

data class ConnectionEventRow(
    val id: Long,
    val timestampMs: Long,
    val side: String,
    val address: String,
    val event: String, // CONNECTED | DISCONNECTED | TAKEN_OVER | AUTH_ERROR | RECOVERY
    val gattStatus: Int,
    val detail: String,
)

data class ProgramUsageRow(
    val programIndex: Int,
    val programName: String,
    val totalMinutes: Long,
)

data class LastSeenRecord(
    val address: String,
    val side: String,
    val timestampMs: Long,
    val latitude: Double?,
    val longitude: Double?,
    val accuracyM: Float?,
    val batteryPercent: Int?,
    val model: String?,
    val firmware: String?,
    val protocolLabel: String?,
)

/**
 * Local SQLite telemetry store tracking battery drain curves, wear hours,
 * program time breakdown, BLE disconnect/drop history, and last-seen GPS pins.
 */
class TelemetryDb(context: Context) : SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE battery_samples (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                ts INTEGER NOT NULL,
                side TEXT NOT NULL,
                address TEXT NOT NULL,
                percent INTEGER NOT NULL,
                coarse INTEGER,
                charging INTEGER NOT NULL,
                in_charger INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX idx_bat_ts ON battery_samples(ts)")

        db.execSQL(
            """
            CREATE TABLE connection_events (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                ts INTEGER NOT NULL,
                side TEXT NOT NULL,
                address TEXT NOT NULL,
                event TEXT NOT NULL,
                gatt_status INTEGER NOT NULL,
                detail TEXT NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX idx_conn_ts ON connection_events(ts)")

        db.execSQL(
            """
            CREATE TABLE program_usage (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                start_ts INTEGER NOT NULL,
                end_ts INTEGER NOT NULL,
                program_index INTEGER NOT NULL,
                program_name TEXT NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX idx_prog_ts ON program_usage(start_ts)")

        db.execSQL(
            """
            CREATE TABLE last_seen (
                address TEXT PRIMARY KEY,
                side TEXT NOT NULL,
                ts INTEGER NOT NULL,
                lat REAL,
                lng REAL,
                accuracy REAL,
                battery_percent INTEGER,
                model TEXT,
                firmware TEXT,
                protocol TEXT
            )
            """.trimIndent(),
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    @Synchronized
    fun recordBattery(
        address: String,
        side: String,
        percent: Int,
        coarse: Int?,
        charging: Boolean,
        inCharger: Boolean,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        // Deduplicate noisy identical reads within 3 minutes
        readableDatabase.rawQuery(
            "SELECT ts, percent, charging FROM battery_samples WHERE address=? ORDER BY ts DESC LIMIT 1",
            arrayOf(address.uppercase()),
        ).use { c ->
            if (c.moveToFirst()) {
                val lastTs = c.getLong(0)
                val lastPct = c.getInt(1)
                val lastChg = c.getInt(2) == 1
                if (nowMs - lastTs < 180_000L && lastPct == percent && lastChg == charging) return
            }
        }
        writableDatabase.insert(
            "battery_samples",
            null,
            ContentValues().apply {
                put("ts", nowMs)
                put("side", side)
                put("address", address.uppercase())
                put("percent", percent)
                if (coarse != null) put("coarse", coarse) else putNull("coarse")
                put("charging", if (charging) 1 else 0)
                put("in_charger", if (inCharger) 1 else 0)
            },
        )
        pruneOld(nowMs)
    }

    @Synchronized
    fun batterySamplesSince(sinceMs: Long): List<BatterySampleRow> {
        val out = mutableListOf<BatterySampleRow>()
        readableDatabase.rawQuery(
            "SELECT ts, side, address, percent, coarse, charging, in_charger FROM battery_samples WHERE ts >= ? ORDER BY ts ASC",
            arrayOf(sinceMs.toString()),
        ).use { c ->
            while (c.moveToNext()) {
                out += BatterySampleRow(
                    timestampMs = c.getLong(0),
                    side = c.getString(1),
                    address = c.getString(2),
                    percent = c.getInt(3),
                    coarse = if (c.isNull(4)) null else c.getInt(4),
                    charging = c.getInt(5) == 1,
                    inCharger = c.getInt(6) == 1,
                )
            }
        }
        return out
    }

    @Synchronized
    fun estimateHoursRemaining(address: String, currentPercent: Int?): Float? {
        if (currentPercent == null) return null
        val since = System.currentTimeMillis() - 16 * 3_600_000L
        val points = mutableListOf<BatteryEstimator.Point>()
        readableDatabase.rawQuery(
            "SELECT ts, percent, charging FROM battery_samples WHERE address=? AND ts >= ? ORDER BY ts ASC",
            arrayOf(address.uppercase(), since.toString()),
        ).use { c ->
            while (c.moveToNext()) {
                points += BatteryEstimator.Point(c.getLong(0), c.getInt(1), c.getInt(2) == 1)
            }
        }
        return BatteryEstimator.estimateRemainingHours(points, currentPercent)
    }

    @Synchronized
    fun recordConnectionEvent(
        address: String,
        side: String,
        event: String,
        gattStatus: Int = 0,
        detail: String = "",
        nowMs: Long = System.currentTimeMillis(),
    ) {
        writableDatabase.insert(
            "connection_events",
            null,
            ContentValues().apply {
                put("ts", nowMs)
                put("side", side)
                put("address", address.uppercase())
                put("event", event)
                put("gatt_status", gattStatus)
                put("detail", detail)
            },
        )
    }

    @Synchronized
    fun recentConnectionEvents(limit: Int = 60): List<ConnectionEventRow> {
        val out = mutableListOf<ConnectionEventRow>()
        readableDatabase.rawQuery(
            "SELECT id, ts, side, address, event, gatt_status, detail FROM connection_events ORDER BY ts DESC LIMIT ?",
            arrayOf(limit.toString()),
        ).use { c ->
            while (c.moveToNext()) {
                out += ConnectionEventRow(
                    id = c.getLong(0),
                    timestampMs = c.getLong(1),
                    side = c.getString(2),
                    address = c.getString(3),
                    event = c.getString(4),
                    gattStatus = c.getInt(5),
                    detail = c.getString(6),
                )
            }
        }
        return out
    }

    @Synchronized
    fun dropCountSince(
        sinceMs: Long,
        side: String? = null,
        unexpectedOnly: Boolean = true,
        collapseWindowMs: Long = DEFAULT_DROP_COLLAPSE_MS,
    ): Int = collapsedDropsSince(sinceMs, side, unexpectedOnly, collapseWindowMs).size

    @Synchronized
    fun dropStatusCountsSince(
        sinceMs: Long,
        side: String,
        collapseWindowMs: Long = DEFAULT_DROP_COLLAPSE_MS,
    ): Map<Int, Int> {
        val counts = linkedMapOf<Int, Int>()
        for ((_, status) in collapsedDropsSince(sinceMs, side, unexpectedOnly = true, collapseWindowMs)) {
            counts[status] = (counts[status] ?: 0) + 1
        }
        return counts.entries
            .sortedByDescending { it.value }
            .associateTo(linkedMapOf()) { it.key to it.value }
    }

    private fun collapsedDropsSince(
        sinceMs: Long,
        side: String?,
        unexpectedOnly: Boolean,
        collapseWindowMs: Long,
    ): List<Pair<Long, Int>> {
        val statusFilter = if (unexpectedOnly) " AND gatt_status NOT IN (0, 19)" else ""
        val sql = if (side == null) {
            "SELECT ts, gatt_status FROM connection_events WHERE event='DISCONNECTED'$statusFilter AND ts >= ? ORDER BY ts ASC"
        } else {
            "SELECT ts, gatt_status FROM connection_events WHERE event='DISCONNECTED'$statusFilter AND side=? AND ts >= ? ORDER BY ts ASC"
        }
        val args = if (side == null) arrayOf(sinceMs.toString()) else arrayOf(side, sinceMs.toString())
        val raw = mutableListOf<Pair<Long, Int>>()
        readableDatabase.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) {
                raw += c.getLong(0) to c.getInt(1)
            }
        }
        return collapseDropIncidents(raw, collapseWindowMs)
    }

    @Synchronized
    fun recordProgramSpan(startMs: Long, endMs: Long, programIndex: Int, programName: String) {
        if (endMs - startMs < 15_000L) return
        writableDatabase.insert(
            "program_usage",
            null,
            ContentValues().apply {
                put("start_ts", startMs)
                put("end_ts", endMs)
                put("program_index", programIndex)
                put("program_name", programName)
            },
        )
    }

    @Synchronized
    fun programUsageSince(sinceMs: Long): List<ProgramUsageRow> {
        val out = mutableListOf<ProgramUsageRow>()
        readableDatabase.rawQuery(
            """
            SELECT program_index, program_name, SUM(end_ts - start_ts) AS dur
            FROM program_usage
            WHERE end_ts >= ?
            GROUP BY program_index, program_name
            ORDER BY dur DESC
            """.trimIndent(),
            arrayOf(sinceMs.toString()),
        ).use { c ->
            while (c.moveToNext()) {
                out += ProgramUsageRow(
                    programIndex = c.getInt(0),
                    programName = c.getString(1),
                    totalMinutes = (c.getLong(2) / 60_000L).coerceAtLeast(1L),
                )
            }
        }
        return out
    }

    @Synchronized
    fun wearMinutesSince(sinceMs: Long): Long {
        val total = programUsageSince(sinceMs).sumOf { it.totalMinutes }
        if (total > 0) return total
        // Fallback: count connected battery sample intervals
        val samples = batterySamplesSince(sinceMs).filter { !it.inCharger }
        if (samples.size < 2) return 0L
        val distinctAddresses = samples.map { it.address }.distinct()
        val lead = samples.filter { it.address == distinctAddresses.first() }
        var ms = 0L
        for (i in 1 until lead.size) {
            val gap = lead[i].timestampMs - lead[i - 1].timestampMs
            if (gap in 1L..2_400_000L) ms += gap
        }
        return ms / 60_000L
    }

    @Synchronized
    fun upsertLastSeen(record: LastSeenRecord) {
        writableDatabase.insertWithOnConflict(
            "last_seen",
            null,
            ContentValues().apply {
                put("address", record.address.uppercase())
                put("side", record.side)
                put("ts", record.timestampMs)
                if (record.latitude != null) put("lat", record.latitude) else putNull("lat")
                if (record.longitude != null) put("lng", record.longitude) else putNull("lng")
                if (record.accuracyM != null) put("accuracy", record.accuracyM) else putNull("accuracy")
                if (record.batteryPercent != null) put("battery_percent", record.batteryPercent) else putNull("battery_percent")
                if (record.model != null) put("model", record.model) else putNull("model")
                if (record.firmware != null) put("firmware", record.firmware) else putNull("firmware")
                if (record.protocolLabel != null) put("protocol", record.protocolLabel) else putNull("protocol")
            },
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    @Synchronized
    fun allLastSeen(): Map<String, LastSeenRecord> {
        val out = LinkedHashMap<String, LastSeenRecord>()
        readableDatabase.rawQuery(
            "SELECT address, side, ts, lat, lng, accuracy, battery_percent, model, firmware, protocol FROM last_seen",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                val rec = LastSeenRecord(
                    address = c.getString(0),
                    side = c.getString(1),
                    timestampMs = c.getLong(2),
                    latitude = if (c.isNull(3)) null else c.getDouble(3),
                    longitude = if (c.isNull(4)) null else c.getDouble(4),
                    accuracyM = if (c.isNull(5)) null else c.getFloat(5),
                    batteryPercent = if (c.isNull(6)) null else c.getInt(6),
                    model = if (c.isNull(7)) null else c.getString(7),
                    firmware = if (c.isNull(8)) null else c.getString(8),
                    protocolLabel = if (c.isNull(9)) null else c.getString(9),
                )
                out[rec.address] = rec
            }
        }
        return out
    }

    private fun pruneOld(nowMs: Long) {
        val cutoff = nowMs - 30L * 86_400_000L
        writableDatabase.delete("battery_samples", "ts < ?", arrayOf(cutoff.toString()))
        writableDatabase.delete("connection_events", "ts < ?", arrayOf(cutoff.toString()))
        writableDatabase.delete("program_usage", "end_ts < ?", arrayOf(cutoff.toString()))
    }

    @Synchronized
    fun clearAll() {
        writableDatabase.delete("battery_samples", null, null)
        writableDatabase.delete("connection_events", null, null)
        writableDatabase.delete("program_usage", null, null)
    }

    companion object {
        private const val DB_NAME = "openhear_telemetry.db"
        private const val DB_VERSION = 1
        const val DEFAULT_DROP_COLLAPSE_MS = 60_000L

        /**
         * Collapses consecutive disconnect events separated by less than [windowMs]
         * into a single incident, preserving the first event's timestamp and root-cause status.
         */
        internal fun collapseDropIncidents(
            events: List<Pair<Long, Int>>,
            windowMs: Long = DEFAULT_DROP_COLLAPSE_MS,
        ): List<Pair<Long, Int>> {
            if (events.isEmpty() || windowMs <= 0L) return events
            val sorted = events.sortedBy { it.first }
            val out = ArrayList<Pair<Long, Int>>(sorted.size)
            var lastTs: Long? = null
            for (ev in sorted) {
                val prev = lastTs
                if (prev == null || ev.first - prev >= windowMs) {
                    out += ev
                }
                lastTs = ev.first
            }
            return out
        }

        @Volatile private var instance: TelemetryDb? = null
        fun get(context: Context): TelemetryDb = instance ?: synchronized(this) {
            instance ?: TelemetryDb(context.applicationContext).also { instance = it }
        }
    }
}
