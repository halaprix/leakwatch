package com.halaprix.leakwatch.p2p

import android.content.Context
import android.util.Log
import com.halaprix.leakwatch.data.AppDatabase
import com.halaprix.leakwatch.data.BatteryReading

/**
 * Phone-side ingest helper for watch battery readings.
 *
 * The previous implementation extended Google Wear OS Data Layer shapes
 * (`WearableListenerService`, `DataEvent`, `DataMapItem`) that are not present
 * in Huawei's HMS Wear Engine SDK. Keep this class compile-safe and limited to
 * database ingest until the real HMS P2P receiver is implemented.
 */
class WearEngineReceiver(context: Context) {
    private val tag = "WearEngineReceiver"
    private val db = AppDatabase.getDatabase(context)
    private val dao = db.batteryReadingDao()

    companion object {
        const val KEY_BATTERY_READINGS = "battery_readings"
        const val PATH_BATTERY_DATA = "/leakwatch/battery"
    }

    /**
     * Insert a batch of readings received from a transport implementation.
     */
    suspend fun insertReadings(readings: List<BatteryReading>) {
        if (readings.isEmpty()) {
            Log.w(tag, "Empty readings list, skipping insert")
            return
        }

        dao.insertAll(readings)
        Log.i(tag, "Inserted ${readings.size} readings from watch")
    }

    /**
     * Insert a batch of mock readings for testing.
     * Useful for populating the database with historical data.
     */
    suspend fun insertMockBatch(count: Int = 50) {
        val readings = mutableListOf<BatteryReading>()
        val now = System.currentTimeMillis()

        for (i in 0 until count) {
            val ts = now - (count - i) * 120_000L // Spread over time
            readings.add(
                BatteryReading(
                    ts = ts,
                    level = (20..100).random(),
                    pluggedType = if ((0..10).random() < 2) 2 else 0,
                    chargingStatus = if ((0..10).random() < 2) 1 else 2,
                    voltage = (3500..4200).random().toLong() * 1000,
                    temperature = (250..350).random(),
                    isPresent = true,
                    receivedAt = now
                )
            )
        }

        dao.insertAll(readings)
        Log.i(tag, "Inserted $count mock readings")
    }
}
