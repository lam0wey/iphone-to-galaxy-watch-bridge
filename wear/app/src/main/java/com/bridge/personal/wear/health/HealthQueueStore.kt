package com.bridge.personal.wear.health

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject

data class HealthSampleEntity(
    val syncId: String,
    val metric: String, // "steps", "calories", "distance", "heart_rate", "spo2", "hrv", "skin_temp", "sleep"
    val value: Double,
    val startMs: Long,
    val endMs: Long
)

/**
 * Persistent SQLite queue for interval health buckets (1-5 min) and workouts.
 * Ensures zero data loss when iPhone is out of Bluetooth range.
 */
class HealthQueueStore(context: Context) :
    SQLiteOpenHelper(context, "bridge_health.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS health_queue (
                sync_id TEXT PRIMARY KEY,
                metric TEXT NOT NULL,
                value REAL NOT NULL,
                start_ms INTEGER NOT NULL,
                end_ms INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun enqueue(sample: HealthSampleEntity) {
        val cv = ContentValues().apply {
            put("sync_id", sample.syncId)
            put("metric", sample.metric)
            put("value", sample.value)
            put("start_ms", sample.startMs)
            put("end_ms", sample.endMs)
        }
        writableDatabase.insertWithOnConflict("health_queue", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun peekBatch(limit: Int = 50): List<HealthSampleEntity> {
        val list = mutableListOf<HealthSampleEntity>()
        readableDatabase.rawQuery(
            "SELECT sync_id, metric, value, start_ms, end_ms FROM health_queue ORDER BY start_ms ASC LIMIT ?",
            arrayOf(limit.toString())
        ).use { cursor ->
            while (cursor.moveToNext()) {
                list.add(
                    HealthSampleEntity(
                        syncId = cursor.getString(0),
                        metric = cursor.getString(1),
                        value = cursor.getDouble(2),
                        startMs = cursor.getLong(3),
                        endMs = cursor.getLong(4)
                    )
                )
            }
        }
        return list
    }

    fun markAcked(syncIds: List<String>) {
        if (syncIds.isEmpty()) return
        writableDatabase.beginTransaction()
        try {
            for (id in syncIds) {
                writableDatabase.delete("health_queue", "sync_id = ?", arrayOf(id))
            }
            writableDatabase.setTransactionSuccessful()
        } finally {
            writableDatabase.endTransaction()
        }
    }

    fun toBatchJson(samples: List<HealthSampleEntity>): ByteArray {
        val arr = JSONArray()
        for (s in samples) {
            arr.put(
                JSONObject().apply {
                    put("syncId", s.syncId)
                    put("metric", s.metric)
                    put("value", s.value)
                    put("startMs", s.startMs)
                    put("endMs", s.endMs)
                }
            )
        }
        return JSONObject().put("samples", arr).toString().toByteArray(Charsets.UTF_8)
    }
}
