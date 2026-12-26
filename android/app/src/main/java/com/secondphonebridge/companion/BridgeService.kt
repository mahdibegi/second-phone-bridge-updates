package com.secondphonebridge.companion

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.telecom.TelecomManager
import android.telephony.SmsManager
import org.json.JSONObject
import java.util.ArrayDeque
import java.util.UUID

class BridgeService : Service() {
    lateinit var bridge: BridgePeripheral
        private set
    // internal: the endpoint type is internal to this module, so it cannot appear in the
    // public surface of this service.
    internal lateinit var wifi: WifiPeerEndpoint
        private set
    @Volatile private var foregroundRestriction: String? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        promoteToForeground(buildNotification("Waiting for iPhone connection"))
        try {
            bridge = BridgePeripheral(this)
            wifi = WifiPeerEndpoint(this, BridgeProtocol.loadOrCreateIdentity(applicationContext))
        } catch (error: Exception) {
            // A locked or broken KeyStore must not take the whole app down.
            updateStatus(error.localizedMessage ?: "The secure pairing key could not be opened")
            stopSelf()
            return
        }
        current = this
        bridge.start()
        updateWifiStatus("Ready for a fresh secure Wi-Fi pairing QR", false)
        foregroundRestriction?.let { reason ->
            updateWifiStatus("Android kept the bridge off the foreground list: $reason", false)
        }
    }

    /**
     * Android 14 refuses a `connectedDevice` foreground service unless a Bluetooth permission is
     * granted, and a refusal here used to crash the app on launch for anyone who only wanted the
     * Wi-Fi pairing. The service therefore asks for the weakest type it is allowed to use.
     */
    private fun promoteToForeground(notification: Notification) {
        val type = when {
            canUseConnectedDevice() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ->
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            else -> 0
        }
        try {
            if (type != 0) startForeground(NOTIFICATION_ID, notification, type)
            else startForeground(NOTIFICATION_ID, notification)
        } catch (error: Exception) {
            foregroundRestriction = error.localizedMessage ?: "foreground service type not permitted"
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification)
        }
    }

    private fun canUseConnectedDevice(): Boolean = Build.VERSION.SDK_INT < 31 ||
        checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_WIFI_START_PAIRING -> try { wifi.startPairing() } catch (error: Exception) {
                updateWifiStatus(error.localizedMessage ?: "Could not start secure Wi-Fi pairing", false)
            }
            ACTION_WIFI_CANCEL_PAIRING -> wifi.cancelPairing()
            ACTION_WIFI_DISCONNECT -> wifi.disconnect()
            ACTION_WIFI_FORGET -> wifi.forgetClient()
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Swiping the launcher task away must not take the bridge down silently: bring the
        // foreground service straight back so the BLE link and the queues keep working.
        try {
            val restart = Intent(applicationContext, BridgeService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                applicationContext.startForegroundService(restart)
            } else {
                @Suppress("DEPRECATION")
                applicationContext.startService(restart)
            }
        } catch (_: Exception) {
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        if (::wifi.isInitialized) wifi.stop()
        if (::bridge.isInitialized) bridge.stop()
        if (current === this) current = null
        super.onDestroy()
    }

    fun updateWifiStatus(message: String, connected: Boolean, qrPayload: String? = null) {
        val preferences = getSharedPreferences("bridge.wifi.ui", MODE_PRIVATE)
        preferences.edit().putString("message", message).putBoolean("connected", connected).apply()
        val broadcast = Intent(ACTION_WIFI_STATUS).setPackage(packageName)
            .putExtra("message", message)
            .putExtra("connected", connected)
        if (qrPayload != null) broadcast.putExtra("qrPayload", qrPayload)
        sendBroadcast(broadcast)
    }

    fun updateStatus(message: String) {
        val preferences = getSharedPreferences("bridge.ui", MODE_PRIVATE)
        val lower = message.lowercase()
        val connected = when {
            lower.contains("secure connection established") || lower.contains("secure link ready") -> true
            lower.contains("disconnected") || lower.contains("ready to pair") ||
                lower.contains("waiting for iphone") || lower.contains("advertising for reconnection") ||
                lower.contains("bluetooth is off") || lower.contains("bluetooth is unavailable") ||
                lower.contains("could not open bluetooth") || lower.contains("advertising failed") -> false
            else -> preferences.getBoolean("connected", false)
        }
        preferences.edit().putString("message", message).putBoolean("connected", connected).apply()
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification(message))
        sendBroadcast(Intent(ACTION_STATUS).setPackage(packageName)
            .putExtra("message", message)
            .putExtra("connected", connected))
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "Phone bridge connection", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(message: String): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("Second Phone Bridge")
                .setContentText(message)
                .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                .setContentIntent(open)
                .setOngoing(true)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setContentTitle("Second Phone Bridge")
                .setContentText(message)
                .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                .setContentIntent(open)
                .setOngoing(true)
                .build()
        }
    }

    companion object {
        const val ACTION_STATUS = "com.secondphonebridge.companion.STATUS"
        const val ACTION_WIFI_STATUS = "com.secondphonebridge.companion.WIFI_STATUS"
        const val ACTION_WIFI_START_PAIRING = "com.secondphonebridge.companion.WIFI_START_PAIRING"
        const val ACTION_WIFI_CANCEL_PAIRING = "com.secondphonebridge.companion.WIFI_CANCEL_PAIRING"
        const val ACTION_WIFI_DISCONNECT = "com.secondphonebridge.companion.WIFI_DISCONNECT"
        const val ACTION_WIFI_FORGET = "com.secondphonebridge.companion.WIFI_FORGET"
        private const val CHANNEL_ID = "bridge_connection"
        private const val NOTIFICATION_ID = 7821
        @Volatile var current: BridgeService? = null
            private set
    }
}

class BridgePeripheral(private val service: BridgeService) {
    private val context: Context = service.applicationContext
    private val identity = BridgeProtocol.loadOrCreateIdentity(context)
    private val bluetoothManager = context.getSystemService(BluetoothManager::class.java)
    private val adapter: BluetoothAdapter? get() = bluetoothManager?.adapter
    private var gattServer: BluetoothGattServer? = null
    private var advertised = false
    private var connectedDevice: BluetoothDevice? = null
    private var sessionKey: ByteArray? = null
    private var remotePublicKey: String? = null
    private val writeBuffer = ArrayList<Byte>()
    private val notificationQueue = ArrayDeque<ByteArray>()
    private var notificationPending = false
    private var mtu = 23
    private lateinit var phoneToApp: BluetoothGattCharacteristic
    private lateinit var appToPhone: BluetoothGattCharacteristic
    // The direct Wi-Fi audio channel: opened while paired, announced to the iPhone over this
    // encrypted Bluetooth link, sealed with the same pairing session key. Audio prefers it.
    private val audioLink = CallAudioWifiServer(
        onPacket = { packet -> handleAudioLinkPacket(packet) },
        onClientChange = { connected ->
            service.updateStatus(
                if (connected) "Call audio now travels over the direct Wi-Fi channel"
                else "Call audio is back on the Bluetooth link"
            )
        }
    )
    private val callAudio = CallAudioBridge(context) { packet -> routeCallAudio(packet) }
    // Packets the iPhone should not miss while it is away — incoming SMS, call events.
    // They are held in order, persisted across restarts, sealed with the current session
    // key at delivery time, and delivered oldest-first after the next handshake.
    private val offlineQueue = ArrayDeque<JSONObject>()
    private val maxOfflineQueue = 100
    @Volatile private var activeCallNumber: String? = null

    init {
        restoreOfflineQueue()
    }

    private fun saveOfflineQueue() {
        val array = org.json.JSONArray()
        synchronized(offlineQueue) { for (packet in offlineQueue) array.put(packet.toString()) }
        context.getSharedPreferences("bridge.offline", Context.MODE_PRIVATE)
            .edit().putString("packets", array.toString()).apply()
    }

    private fun restoreOfflineQueue() {
        val stored = try {
            context.getSharedPreferences("bridge.offline", Context.MODE_PRIVATE).getString("packets", null)
        } catch (_: Exception) {
            null
        } ?: return
        try {
            val array = org.json.JSONArray(stored)
            synchronized(offlineQueue) {
                offlineQueue.clear()
                for (index in 0 until array.length()) {
                    try { offlineQueue.addLast(JSONObject(array.getString(index))) } catch (_: Exception) { }
                }
            }
        } catch (_: Exception) {
        }
    }

    /** Delivers the packets queued while the iPhone was away, oldest first, now that it is back. */
    private fun flushOfflineQueue() {
        val packets = synchronized(offlineQueue) {
            val drained = offlineQueue.toList()
            offlineQueue.clear()
            drained
        }
        saveOfflineQueue()
        for (packet in packets) sendSecure(packet)
    }
    private val maxRealtimeChunks = 40
    private val sendLock = Any()

    fun start() {
        if (!hasBluetoothPermissions()) {
            service.updateStatus("Allow nearby-device access to connect")
            return
        }
        try {
            val bluetoothAdapter = adapter ?: run {
                service.updateStatus("Bluetooth is unavailable")
                return
            }
            bluetoothAdapter.name = "SPB-${identity.pairingId.take(8).uppercase()}"
            val server = bluetoothManager.openGattServer(context, callback)
            if (server == null) {
                service.updateStatus("Could not open Bluetooth service")
                return
            }
            gattServer = server
            phoneToApp = BluetoothGattCharacteristic(
                BridgeProtocol.phoneToAppUuid,
                BluetoothGattCharacteristic.PROPERTY_NOTIFY or BluetoothGattCharacteristic.PROPERTY_READ,
                BluetoothGattCharacteristic.PERMISSION_READ
            ).apply {
                addDescriptor(BluetoothGattDescriptor(BridgeProtocol.cccdUuid, BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE))
            }
            appToPhone = BluetoothGattCharacteristic(
                BridgeProtocol.appToPhoneUuid,
                BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE,
                BluetoothGattCharacteristic.PERMISSION_WRITE
            )
            val bridgeService = BluetoothGattService(BridgeProtocol.serviceUuid, BluetoothGattService.SERVICE_TYPE_PRIMARY)
            bridgeService.addCharacteristic(phoneToApp)
            bridgeService.addCharacteristic(appToPhone)
            server.addService(bridgeService)
            startAdvertising(bluetoothAdapter)
        } catch (_: SecurityException) {
            service.updateStatus("Allow nearby-device access in Android Settings")
        } catch (error: Exception) {
            service.updateStatus(error.localizedMessage ?: "Bluetooth could not start")
        }
    }

    fun stop() {
        callAudio.stop()
        audioLink.stop()
        try {
            adapter?.bluetoothLeAdvertiser?.stopAdvertising(advertiseCallback)
            advertised = false
            gattServer?.close()
            gattServer = null
        } catch (_: SecurityException) { }
    }

    fun sendIncomingSms(phone: String, text: String, messageID: String? = null, dateMillis: Long = System.currentTimeMillis(), read: Boolean? = null) {
        val packet = JSONObject()
            .put("type", "sms.received")
            .put("phone", phone)
            .put("text", text)
            .put("date", BridgeProtocol.dateSinceReference(dateMillis))
        if (!messageID.isNullOrBlank()) packet.put("messageID", messageID)
        if (read != null) packet.put("read", read)
        sendSecure(packet)
    }

    fun checkCallAudio(onComplete: (String) -> Unit) {
        // The gateway probe needs a live call: it measures the real audio path, not assumptions.
        callAudio.probeGateway(callActive = { activeCallNumber != null }) { _ ->
            val summary = audioSummary()
            context.getSharedPreferences("bridge.ui", Context.MODE_PRIVATE)
                .edit().putString("audioSummary", summary).apply()
            service.updateStatus(context.getString(R.string.audio_check_complete))
            onComplete(summary)
        }
    }

    /** Whether a cellular call is currently live on this phone (the probe needs one). */
    fun hasActiveCall(): Boolean = activeCallNumber != null

    /** Direction-specific summary: what this phone can hear, and what was proven for the voice. */
    fun audioSummary(): String {
        val downlink = when (callAudio.currentCapability()) {
            CallAudioBridge.Capability.DOWNLINK_ONLY -> context.getString(R.string.audio_downlink)
            CallAudioBridge.Capability.UNSUPPORTED -> context.getString(R.string.audio_unsupported)
            CallAudioBridge.Capability.UNKNOWN -> context.getString(R.string.audio_unknown)
        }
        return downlink + " " + when (callAudio.currentUplinkCapability()) {
            CallAudioBridge.UplinkCapability.CONFIRMED -> context.getString(R.string.audio_uplink_confirmed)
            CallAudioBridge.UplinkCapability.UNVERIFIED -> context.getString(R.string.audio_uplink_unverified)
            CallAudioBridge.UplinkCapability.REJECTED -> context.getString(R.string.audio_uplink_rejected)
        }
    }

    /** Whether the caller's voice can currently be captured on this phone. */
    fun callerAudioAvailable(): Boolean = callAudio.currentCapability() == CallAudioBridge.Capability.DOWNLINK_ONLY

    /**
     * The device-level uplink test: plays a tone into an active call. The user then confirms
     * whether the other side heard it, and only that confirmation enables the microphone uplink.
     */
    fun startUplinkTest(onResult: (Boolean) -> Unit) {
        callAudio.runUplinkToneTest(callActive = { activeCallNumber != null }, onDone = onResult)
    }

    fun recordUplinkResult(confirmed: Boolean) {
        callAudio.recordUplinkResult(confirmed)
        context.getSharedPreferences("bridge.ui", Context.MODE_PRIVATE)
            .edit().putString("audioSummary", audioSummary()).apply()
    }

    fun sendIncomingCall(phone: String) {
        activeCallNumber = phone
        sendSecure(JSONObject()
            .put("type", "call.incoming")
            .put("phone", phone)
            .put("contactName", phone)
            .put("audioCapability", callAudio.currentCapability().wire)
            .put("uplinkCapability", callAudio.currentUplinkCapability().wire))
    }

    /**
     * Registers a call that this phone is dialing on behalf of a connected device, so the
     * phone-state receiver starts the audio relay the moment the call goes active. Without
     * this, calls placed from the PWA dialer would never carry audio.
     */
    fun setActiveCall(phone: String?) {
        activeCallNumber = phone
    }

    fun sendCallState(state: String) {
        sendSecure(JSONObject().put("type", "call.state").put("detail", state))
        when (state) {
            // Capture begins once the call is actually connected, not while it is only ringing.
            "active" -> callAudio.start { activeCallNumber != null }
            "idle" -> {
                activeCallNumber = null
                callAudio.stop()
            }
        }
    }

    /** Answers the ringing call on this phone when the user picks it up on the iPhone. */
    fun answerCall() {
        if (context.checkSelfPermission(android.Manifest.permission.ANSWER_PHONE_CALLS) != PackageManager.PERMISSION_GRANTED &&
            context.checkSelfPermission(android.Manifest.permission.MODIFY_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            sendSecure(JSONObject().put("type", "error")
                .put("detail", "Answering from the iPhone needs the phone-call permission on Android"))
            return
        }
        try {
            val telecom = context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
            @Suppress("DEPRECATION")
            telecom.acceptRingingCall()
            service.updateStatus("Call answered from the iPhone")
        } catch (error: Exception) {
            sendSecure(JSONObject().put("type", "error").put("detail", error.localizedMessage ?: "Could not answer the call"))
        }
    }

    /** Hangs up the call running on this phone when the user ends it on the iPhone. */
    fun endCall() {
        if (context.checkSelfPermission(android.Manifest.permission.ANSWER_PHONE_CALLS) != PackageManager.PERMISSION_GRANTED) {
            sendSecure(JSONObject().put("type", "error")
                .put("detail", "Ending a call from the iPhone needs the phone-call permission on Android"))
            return
        }
        try {
            val telecom = context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
            @Suppress("DEPRECATION")
            telecom.endCall()
            activeCallNumber = null
            callAudio.stop()
            service.updateStatus("Call ended from the iPhone")
        } catch (error: Exception) {
            sendSecure(JSONObject().put("type", "error").put("detail", error.localizedMessage ?: "Could not end the call"))
        }
    }

    fun completeSms(phone: String, text: String, success: Boolean, error: String? = null, messageID: String? = null) {
        val date = BridgeProtocol.dateSinceReference(System.currentTimeMillis())
        if (success) {
            val packet = JSONObject().put("type", "sms.sent").put("phone", phone).put("text", text).put("date", date)
            if (!messageID.isNullOrBlank()) packet.put("messageID", messageID)
            sendSecure(packet)
        } else {
            val packet = JSONObject().put("type", "error").put("detail", error ?: "SMS sending failed")
            if (!messageID.isNullOrBlank()) packet.put("messageID", messageID)
            sendSecure(packet)
        }
    }

    private fun hasBluetoothPermissions(): Boolean = Build.VERSION.SDK_INT < 31 ||
        (context.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED &&
            context.checkSelfPermission(android.Manifest.permission.BLUETOOTH_ADVERTISE) == PackageManager.PERMISSION_GRANTED)

    private fun startAdvertising(bluetoothAdapter: BluetoothAdapter) {
        val advertiser = bluetoothAdapter.bluetoothLeAdvertiser ?: run {
            service.updateStatus("Bluetooth Low Energy advertising is unavailable")
            return
        }
        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
            .setConnectable(true)
            .setTimeout(0)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM)
            .build()
        val data = AdvertiseData.Builder()
            .addServiceUuid(android.os.ParcelUuid(BridgeProtocol.serviceUuid))
            .build()
        val scanResponse = AdvertiseData.Builder()
            .setIncludeDeviceName(true)
            .build()
        advertiser.startAdvertising(settings, data, scanResponse, advertiseCallback)
    }

    private val advertiseCallback = object : AdvertiseCallback() {
        override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
            advertised = true
            service.updateStatus("Ready to pair — show the QR code to your iPhone")
        }

        override fun onStartFailure(errorCode: Int) {
            advertised = false
            service.updateStatus("Bluetooth advertising failed ($errorCode)")
        }
    }

    private val callback = object : BluetoothGattServerCallback() {
        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                connectedDevice = device
                sessionKey = null
                incomingFiles.clear()
                writeBuffer.clear()
                notificationQueue.clear()
                notificationPending = false
                service.updateStatus("iPhone connected — securing the link")
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                if (connectedDevice?.address == device.address) {
                    connectedDevice = null
                    sessionKey = null
                    // The rotated key invalidates the audio channel; a new handshake restarts it.
                    audioLink.stop()
                    // No secure link means no authenticated path for the audio: stop and flush
                    // immediately instead of capturing into a dead connection.
                    callAudio.stop()
                    incomingFiles.clear()
                    writeBuffer.clear()
                    notificationQueue.clear()
                    notificationPending = false
                    service.updateStatus("iPhone disconnected — advertising for reconnection")
                }
            }
        }

        override fun onMtuChanged(device: BluetoothDevice, mtu: Int) {
            this@BridgePeripheral.mtu = mtu.coerceAtLeast(23)
        }

        override fun onDescriptorWriteRequest(device: BluetoothDevice, requestId: Int, descriptor: BluetoothGattDescriptor, preparedWrite: Boolean, responseNeeded: Boolean, offset: Int, value: ByteArray) {
            if (descriptor.uuid == BridgeProtocol.cccdUuid) {
                if (responseNeeded) gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, value)
                if (value.contentEquals(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)) {
                    service.updateStatus("iPhone connected — secure link ready")
                }
            } else if (responseNeeded) {
                gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_FAILURE, offset, value)
            }
        }

        @Suppress("DEPRECATION")
        override fun onCharacteristicWriteRequest(device: BluetoothDevice, requestId: Int, characteristic: BluetoothGattCharacteristic, preparedWrite: Boolean, responseNeeded: Boolean, offset: Int, value: ByteArray) {
            if (characteristic.uuid == BridgeProtocol.appToPhoneUuid && offset == 0) {
                appendIncoming(value)
                if (responseNeeded) gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, value)
            } else if (responseNeeded) {
                gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_FAILURE, offset, value)
            }
        }

        override fun onNotificationSent(device: BluetoothDevice, status: Int) {
            notificationPending = false
            if (status == BluetoothGatt.GATT_SUCCESS) sendNextNotification()
        }
    }

    private fun appendIncoming(chunk: ByteArray) {
        chunk.forEach { writeBuffer.add(it) }
        while (writeBuffer.size >= 4) {
            val length = ((writeBuffer[0].toInt() and 0xff) shl 24) or
                ((writeBuffer[1].toInt() and 0xff) shl 16) or
                ((writeBuffer[2].toInt() and 0xff) shl 8) or
                (writeBuffer[3].toInt() and 0xff)
            if (length <= 0 || length > 1_000_000) {
                writeBuffer.clear()
                return
            }
            if (writeBuffer.size < length + 4) return
            val body = ByteArray(length) { writeBuffer[it + 4] }
            repeat(length + 4) { writeBuffer.removeAt(0) }
            try {
                handlePacket(JSONObject(String(body, Charsets.UTF_8)))
            } catch (_: Exception) {
                sendSecure(JSONObject().put("type", "error").put("detail", "Could not read the iPhone request"))
            }
        }
    }

    private fun handlePacket(packet: JSONObject) {
        if (packet.optString("type") == "hello") {
            if (packet.optString("pairingID") != identity.pairingId) {
                sendPlain(JSONObject().put("type", "error").put("detail", "Pairing code mismatch"))
                return
            }
            val remoteKey = packet.optString("publicKey")
            val remoteDer = try { WireBase64.decode(remoteKey) } catch (_: Exception) { null }
            if (remoteDer == null) {
                sendPlain(JSONObject().put("type", "error").put("detail", "The iPhone sent an invalid pairing key"))
                return
            }
            sessionKey = try { BridgeProtocol.deriveSessionKey(identity, remoteDer) } catch (error: Exception) {
                sendPlain(JSONObject().put("type", "error").put("detail", "Could not agree on a session key: ${error.localizedMessage ?: "unknown error"}"))
                return
            }
            remotePublicKey = remoteKey
            sendPlain(JSONObject().put("type", "hello.ack").put("pairingID", identity.pairingId).put("publicKey", identity.publicKeyBase64))
            sendSecure(JSONObject().put("type", "secure.ready"))
            // A fresh session key restarts the Wi-Fi audio channel with the new key and the
            // address is announced again, so a reconnecting iPhone always gets a live endpoint.
            sessionKey?.let { audioKey ->
                audioLink.start(audioKey)
                announceAudioChannel()
            }
            // The iPhone is authenticated and reachable again: everything it missed while it
            // was away goes out now, oldest first, ahead of the fresh sync it will request.
            flushOfflineQueue()
            // A link that returned during a live call restarts the capture that the disconnect
            // stopped, so the relayed audio resumes on its own.
            if (activeCallNumber != null) callAudio.start { activeCallNumber != null }
            callAudio.probe { _ ->
                context.getSharedPreferences("bridge.ui", Context.MODE_PRIVATE)
                    .edit().putString("audioSummary", audioSummary()).apply()
                service.updateStatus(context.getString(R.string.audio_check_complete))
            }
            service.updateStatus("Secure connection established")
            return
        }
        val key = sessionKey ?: return
        val decrypted = try { BridgeProtocol.decryptEnvelope(packet, key) } catch (_: Exception) {
            service.updateStatus("Encrypted message rejected")
            return
        }
        when (decrypted.optString("type")) {
            "sync.request" -> {
                val sync = BridgeProtocol.syncPacket(context)
                sendSecure(sync)
                sendContactPhotos(sync)
            }
            "sms.send" -> sendSms(decrypted)
            "call.request" -> placeCall(decrypted)
            "call.answer" -> {
                service.updateStatus("The iPhone answered the call")
                answerCall()
            }
            "call.end" -> {
                service.updateStatus("Call control received on Android")
                endCall()
            }
            "call.audio.uplink" -> callAudio.playUplink(decrypted.optString("audio"))
            "call.audio_feedback" -> service.updateStatus("Call audio feedback received")
            "file.start" -> startIncomingFile(decrypted)
            "file.chunk" -> handleFileChunk(decrypted)
            "file.cancel" -> cancelIncomingFile(decrypted.optString("fileID"))
        }
    }

    private fun startIncomingFile(packet: JSONObject) {
        val id = packet.optString("fileID")
        if (!id.matches(Regex("[A-Za-z0-9-]{1,64}"))) {
            reportFileError(id, "Invalid file transfer ID")
            return
        }
        if (incomingFiles.size >= 1 && id !in incomingFiles) {
            reportFileError(id, "Another file transfer is already in progress")
            return
        }
        val receiver = try {
            IncomingFileTransfer.create(
                packet.optString("fileName"),
                packet.optString("fileMime"),
                packet.optInt("fileSize", 0),
                packet.optInt("fileChunkCount", 0),
                packet.optString("fileHash")
            )
        } catch (error: Exception) {
            incomingFiles.remove(id)
            reportFileError(id, error.localizedMessage ?: "Invalid file transfer metadata")
            return
        }
        incomingFiles[id] = receiver
        service.updateStatus("Receiving ${receiver.name}…")
    }

    private fun handleFileChunk(packet: JSONObject) {
        val id = packet.optString("fileID")
        val index = packet.optInt("fileIndex", -1)
        val chunkBase64 = packet.optString("fileChunk")
        if (id.isBlank() || index < 0 || chunkBase64.isBlank()) {
            if (id.isNotBlank()) {
                incomingFiles.remove(id)
                reportFileError(id, "Invalid file chunk metadata")
            }
            return
        }
        val receiver = incomingFiles[id] ?: run {
            reportFileError(id, "Transfer was not started")
            return
        }
        val bytes = try { WireBase64.decode(chunkBase64) } catch (_: Exception) { null }
        if (bytes == null || !receiver.append(index, bytes)) {
            incomingFiles.remove(id)
            reportFileError(id, "Corrupted, duplicate, out-of-order, or incorrectly sized file chunk")
            return
        }
        sendSecure(JSONObject().put("type", "file.ack").put("fileID", id).put("fileIndex", index))
        if (receiver.isComplete()) {
            try {
                val directory = context.getExternalFilesDir("Received") ?: context.filesDir
                val saved = receiver.save(directory)
                incomingFiles.remove(id)
                sendSecure(JSONObject().put("type", "file.received").put("fileID", id).put("fileName", saved))
                service.updateStatus("File saved: $saved")
            } catch (error: Exception) {
                incomingFiles.remove(id)
                reportFileError(id, error.localizedMessage ?: "Could not safely save the received file")
            }
        }
    }

    private fun reportFileError(id: String, detail: String) {
        sendSecure(JSONObject().put("type", "file.error").put("fileID", id).put("detail", detail))
    }

    private fun cancelIncomingFile(id: String) {
        incomingFiles.remove(id)
    }

    private val incomingFiles = mutableMapOf<String, IncomingFileTransfer>()

    /// Sends each contact's photo right after the sync result, one small packet per contact.
    private fun sendContactPhotos(sync: JSONObject) {
        val contacts = sync.optJSONArray("contacts") ?: return
        var sent = 0
        for (i in 0 until contacts.length()) {
            if (sent >= 100) break
            val contact = contacts.optJSONObject(i) ?: continue
            val phone = contact.optString("phone").takeIf { it.isNotBlank() } ?: continue
            val id = contact.optString("id").takeIf { it.isNotBlank() } ?: continue
            val bytes = BridgeProtocol.contactPhoto(context, id) ?: continue
            if (bytes.isEmpty() || bytes.size > 400_000) continue
            val encoded = WireBase64.encode(bytes)
            sendSecure(JSONObject().put("type", "contact.photo").put("phone", phone).put("photo", encoded))
            sent++
        }
    }

    private fun sendSms(packet: JSONObject) {
        val phone = packet.optString("phone")
        val text = packet.optString("text")
        val messageID = packet.optString("messageID")
        fun fail(detail: String) {
            val response = JSONObject().put("type", "error").put("detail", detail)
            if (messageID.isNotBlank()) response.put("messageID", messageID)
            sendSecure(response)
        }
        if (phone.isBlank() || text.isBlank()) {
            fail("Message text or recipient is missing")
            return
        }
        if (context.checkSelfPermission(android.Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            fail("SMS permission is not granted on Android")
            return
        }
        try {
            // The Settings tab's default SIM applies when the packet names none.
            var simId = packet.optString("simID")
            if (simId.isBlank()) simId = SyncSettings.defaultSim(context)
            val manager = if (Build.VERSION.SDK_INT >= 31) {
                val defaultManager = context.getSystemService(SmsManager::class.java)
                if (simId.isNotBlank()) defaultManager.createForSubscriptionId(simId.toInt()) else defaultManager
            } else {
                @Suppress("DEPRECATION")
                val defaultManager = SmsManager.getDefault()
                if (simId.isNotBlank()) {
                    @Suppress("DEPRECATION")
                    SmsManager.getSmsManagerForSubscriptionId(simId.toInt())
                } else {
                    defaultManager
                }
            }
            val callbackIntent = Intent(context, SmsSentReceiver::class.java)
                .setAction(SmsSentReceiver.ACTION_SENT)
                .putExtra("phone", phone)
                .putExtra("text", text)
            if (messageID.isNotBlank()) callbackIntent.putExtra("messageID", messageID)
            val callback = PendingIntent.getBroadcast(
                context,
                (System.nanoTime() and 0x7fffffff).toInt(),
                callbackIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            manager.sendTextMessage(phone, null, text, callback, null)
        } catch (error: Exception) {
            fail(error.localizedMessage ?: "Could not send SMS")
        }
    }

    private fun placeCall(packet: JSONObject) {
        val phone = packet.optString("phone")
        if (phone.isBlank()) return
        if (context.checkSelfPermission(android.Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
            sendSecure(JSONObject().put("type", "error").put("detail", "Call permission is not granted on Android"))
            return
        }
        try {
            val telecom = context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
            val extras = android.os.Bundle()
            val simId = packet.optString("simID")
            if (simId.isNotBlank()) {
                val handle = telecom.callCapablePhoneAccounts.firstOrNull { candidate ->
                    try {
                        val account = telecom.getPhoneAccount(candidate)
                        candidate.id == simId || account?.accountHandle?.id == simId
                    } catch (_: SecurityException) {
                        candidate.id == simId
                    }
                } ?: run {
                    sendSecure(JSONObject().put("type", "error")
                        .put("detail", "Android could not select that SIM for the call. Choose the default SIM or dial from Android."))
                    return
                }
                extras.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, handle)
            }
            telecom.placeCall(Uri.parse("tel:${Uri.encode(phone)}"), extras)
            activeCallNumber = phone
            val capability = callAudio.currentCapability()
            callAudio.start { activeCallNumber != null }
            sendSecure(JSONObject()
                .put("type", "call.started")
                .put("phone", phone)
                .put("contactName", packet.optString("contactName", phone))
                .put("simID", packet.optString("simID"))
                .put("audioCapability", capability.wire)
                .put("uplinkCapability", callAudio.currentUplinkCapability().wire)
                .put("detail", when (capability) {
                    CallAudioBridge.Capability.UNSUPPORTED -> "Call started on Android; this phone cannot share call audio"
                    else -> "Call started on Android; caller audio is relayed to the iPhone, and your voice enters the call only if the tone test confirmed it"
                }))
        } catch (error: Exception) {
            sendSecure(JSONObject().put("type", "error").put("detail", error.localizedMessage ?: "Could not place call"))
        }
    }

    private fun sendPlain(packet: JSONObject) {
        enqueueNotification(BridgeProtocol.frame(packet))
    }

    /** Announces the direct Wi-Fi audio channel to the iPhone over the authenticated Bluetooth link. */
    private fun announceAudioChannel() {
        if (!audioLink.isRunning()) return
        val host = CallAudioWifiServer.wifiAddress()?.hostAddress ?: return
        sendSecure(JSONObject()
            .put("type", "audio.channel")
            .put("host", host)
            .put("port", audioLink.localPort()))
    }

    private fun routeCallAudio(packet: JSONObject) {
        // Audio prefers the direct Wi-Fi channel; the encrypted Bluetooth link stays the
        // fallback when the phones are not on the same Wi-Fi, and the iPhone shows which
        // path is actually live instead of guessing.
        if (audioLink.hasClient() && audioLink.sendAudio(packet)) return
        sendSecure(packet)
    }

    private fun handleAudioLinkPacket(packet: JSONObject) {
        when (packet.optString("type")) {
            "call.audio.uplink" -> callAudio.playUplink(packet.optString("audio"))
            "call.audio_feedback" -> service.updateStatus("Call audio feedback received")
        }
    }

    private fun sendSecure(packet: JSONObject) {
        // While the iPhone is away, hold the packets it should not miss and deliver them in
        // order after the next handshake. Live call-audio frames are never queued: stale
        // speech is worthless.
        if (sessionKey == null || connectedDevice == null) {
            val type = packet.optString("type")
            if (type == "call.audio" || type == "call.audio_status") return
            synchronized(offlineQueue) {
                if (offlineQueue.size >= maxOfflineQueue) offlineQueue.removeFirst()
                offlineQueue.addLast(packet)
            }
            saveOfflineQueue()
            return
        }
        val frame = synchronized(sendLock) {
            val key = sessionKey ?: return
            try {
                BridgeProtocol.frame(BridgeProtocol.encryptPacket(packet, key))
            } catch (_: Exception) {
                return
            }
        }
        enqueueNotification(frame, realtime = packet.optString("type") == "call.audio")
    }

    private fun enqueueNotification(frame: ByteArray, realtime: Boolean = false) {
        val size = (mtu - 3).coerceAtLeast(20)
        synchronized(sendLock) {
            // Live call audio must never queue up behind itself: a backlog would be heard as delay.
            if (realtime && notificationQueue.size > maxRealtimeChunks) return
            var offset = 0
            while (offset < frame.size) {
                val end = (offset + size).coerceAtMost(frame.size)
                notificationQueue.addLast(frame.copyOfRange(offset, end))
                offset = end
            }
            sendNextNotification()
        }
    }

    @Suppress("DEPRECATION")
    private fun sendNextNotification() {
        if (notificationPending || notificationQueue.isEmpty()) return
        val device = connectedDevice ?: return
        val chunk = notificationQueue.removeFirst()
        phoneToApp.value = chunk
        notificationPending = true
        val status = if (Build.VERSION.SDK_INT >= 33) {
            gattServer?.notifyCharacteristicChanged(device, phoneToApp, false, chunk) ?: BluetoothGatt.GATT_FAILURE
        } else {
            if (gattServer?.notifyCharacteristicChanged(device, phoneToApp, false) == true) BluetoothGatt.GATT_SUCCESS else BluetoothGatt.GATT_FAILURE
        }
        if (status != BluetoothGatt.GATT_SUCCESS) {
            notificationPending = false
            notificationQueue.clear()
        }
    }
}
