package com.halaprix.leakwatch.p2p

import android.app.Activity
import android.content.Context
import android.util.Log
import com.halaprix.leakwatch.BuildConfig
import com.halaprix.leakwatch.data.AppDatabase
import com.halaprix.leakwatch.data.BatteryReading
import com.huawei.wearengine.HiWear
import com.huawei.wearengine.auth.AuthCallback
import com.huawei.wearengine.auth.Permission
import com.huawei.wearengine.device.Device
import com.huawei.wearengine.device.DeviceClient
import com.huawei.wearengine.p2p.Message
import com.huawei.wearengine.p2p.P2pClient
import com.huawei.wearengine.p2p.Receiver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Phone-side HMS Wear Engine receiver and ingest helper.
 *
 * This uses Huawei's real Wear Engine API shape:
 * - [HiWear.getP2pClient] / [P2pClient]
 * - [P2pClient.setPeerPkgName]
 * - [P2pClient.setPeerFingerPrint]
 * - [P2pClient.registerReceiver]
 *
 * It intentionally does not extend Google Wear OS Data Layer classes
 * (`WearableListenerService`, `DataEvent`, `DataMapItem`).
 */
class WearEngineReceiver(
    private val activity: Activity,
    private val scope: CoroutineScope
) {
    private val tag = "WearEngineReceiver"
    private val appContext: Context = activity.applicationContext
    private val db = AppDatabase.getDatabase(appContext)
    private val dao = db.batteryReadingDao()

    private val p2pClient: P2pClient = HiWear.getP2pClient(activity)
    private val deviceClient: DeviceClient = HiWear.getDeviceClient(activity)
    private var registeredDevice: Device? = null
    private val stopped = AtomicBoolean(true)

    private val receiver = object : Receiver {
        override fun onReceiveMessage(message: Message?) {
            if (message == null) {
                Log.w(tag, "Received null HMS Wear Engine message")
                return
            }

            val payload = message.data
            if (payload == null || payload.isEmpty()) {
                Log.w(tag, "Received empty HMS Wear Engine payload")
                return
            }

            scope.launch {
                ingestPayload(payload)
            }
        }
    }

    companion object {
        const val KEY_BATTERY_READINGS = "battery_readings"
        const val PATH_BATTERY_DATA = "/leakwatch/battery"
    }

    /**
     * Initialize HMS P2P receiver for the first bonded Huawei wearable.
     *
     * Runtime success still depends on Huawei Health pairing, HMS Core, AGC Wear
     * Engine approval, matching package name, and peer fingerprint configured via
     * local Gradle properties. Missing fingerprint is logged as a probe blocker
     * instead of being hard-coded or committed.
     */
    fun start() {
        stopped.set(false)
        configurePeerIdentity()
        registerAfterDeviceManagerPermission()
    }

    fun stop() {
        stopped.set(true)
        val device = registeredDevice
        if (device == null) {
            Log.d(tag, "No HMS receiver registered, stop skipped")
            return
        }

        p2pClient.unregisterReceiver(receiver)
            .addOnSuccessListener {
                Log.i(tag, "Unregistered HMS Wear Engine receiver")
            }
            .addOnFailureListener { error ->
                Log.w(tag, "Failed to unregister HMS receiver", error)
            }
        registeredDevice = null
    }

    private fun configurePeerIdentity() {
        val watchPackageName = BuildConfig.LEAKWATCH_WATCH_PACKAGE_NAME
        val peerFingerprint = BuildConfig.LEAKWATCH_WATCH_PEER_FINGERPRINT

        p2pClient.setPeerPkgName(watchPackageName)

        if (peerFingerprint.isBlank()) {
            Log.w(
                tag,
                "HMS peer fingerprint is blank. Set leakwatch.peerFingerprint in phone/local.properties " +
                    "after AGC Wear Engine approval; P2P ping/register may fail until then."
            )
        }

        p2pClient.setPeerFingerPrint(peerFingerprint)
        Log.i(tag, "Configured HMS Wear Engine peer package=$watchPackageName")
    }

    private fun registerAfterDeviceManagerPermission() {
        HiWear.getAuthClient(activity)
            .checkPermission(Permission.DEVICE_MANAGER)
            .addOnSuccessListener { granted ->
                if (stopped.get()) {
                    Log.d(tag, "Receiver stopped before HMS permission check completed")
                    return@addOnSuccessListener
                }

                if (granted == true) {
                    Log.i(tag, "HMS Wear Engine DEVICE_MANAGER permission already granted")
                    registerOnFirstBondedDevice()
                } else {
                    requestDeviceManagerPermission()
                }
            }
            .addOnFailureListener { error ->
                Log.w(
                    tag,
                    "Failed to check HMS Wear Engine DEVICE_MANAGER permission; requesting it",
                    error
                )
                requestDeviceManagerPermission()
            }
    }

    private fun requestDeviceManagerPermission() {
        val callback = object : AuthCallback {
            override fun onOk(permissions: Array<Permission>) {
                Log.i(tag, "HMS Wear Engine permission granted: ${permissions.joinToString()}")
                if (!stopped.get()) {
                    registerOnFirstBondedDevice()
                }
            }

            override fun onCancel() {
                Log.w(tag, "HMS Wear Engine permission request cancelled")
            }
        }

        HiWear.getAuthClient(activity)
            .requestPermission(callback, Permission.DEVICE_MANAGER)
            .addOnSuccessListener {
                Log.i(tag, "Submitted HMS Wear Engine DEVICE_MANAGER permission request")
            }
            .addOnFailureListener { error ->
                Log.w(tag, "Failed to request HMS Wear Engine DEVICE_MANAGER permission", error)
            }
    }

    private fun registerOnFirstBondedDevice() {
        if (stopped.get()) {
            Log.d(tag, "Receiver stopped before bonded-device query")
            return
        }

        deviceClient.getBondedDevices()
            .addOnSuccessListener { devices ->
                if (stopped.get()) {
                    Log.d(tag, "Receiver stopped before bonded-device query completed")
                    return@addOnSuccessListener
                }

                if (devices.isNullOrEmpty()) {
                    Log.w(tag, "No Huawei Health bonded devices visible to HMS Wear Engine")
                    return@addOnSuccessListener
                }

                Log.i(tag, "HMS Wear Engine bonded devices visible: ${devices.size}")
                registerReceiver(devices.first())
            }
            .addOnFailureListener { error ->
                Log.w(tag, "Failed to query HMS Wear Engine bonded devices", error)
            }
    }

    private fun registerReceiver(device: Device) {
        if (stopped.get()) {
            Log.d(tag, "Receiver stopped before HMS receiver registration")
            return
        }

        p2pClient.registerReceiver(device, receiver)
            .addOnSuccessListener {
                if (stopped.get()) {
                    Log.d(tag, "Receiver stopped after HMS registration completed; unregistering")
                    p2pClient.unregisterReceiver(receiver)
                    return@addOnSuccessListener
                }

                registeredDevice = device
                Log.i(tag, "Registered HMS Wear Engine receiver for bonded wearable")
            }
            .addOnFailureListener { error ->
                Log.w(tag, "Failed to register HMS Wear Engine receiver", error)
            }
    }

    private suspend fun ingestPayload(payload: ByteArray) {
        try {
            val readings = BatteryReadingSerializer.deserialize(payload)
            insertReadings(readings)
        } catch (error: Exception) {
            Log.w(tag, "Failed to decode HMS Wear Engine battery payload", error)
        }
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
