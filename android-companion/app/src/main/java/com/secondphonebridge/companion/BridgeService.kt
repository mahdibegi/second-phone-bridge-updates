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
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.telecom.TelecomManager
import android.telephony.SmsManager
import android.util.Base64
import org.json.JSONObject
import java.util.ArrayDeque
import java.util.UUID

class BridgeService : Service() {
    lateinit var bridge: BridgePeripheral
        private set

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification("Waiting for iPhone connection"))
        bridge = BridgePeripheral(this)
        current = this
        bridge.start()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        bridge.stop()
        if (current === this) current = null
        super.onDestroy()
    }

    fun updateStatus(message: String) {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification(message))
        sendBroadcast(Intent(ACTION_STATUS).setPackage(packageName).putExtra("message", message))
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
    private val callAudio = CallAudioBridge(context) { packet -> sendSecure(packet) }
    @Volatile private var activeCallNumber: String? = null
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
        try {
            adapter?.bluetoothLeAdvertiser?.stopAdvertising(advertiseCallback)
            advertised = false
            gattServer?.close()
            gattServer = null
        } catch (_: SecurityException) { }
    }

    fun sendIncomingSms(phone: String, text: String) {
        sendSecure(JSONObject().put("type", "sms.received").put("phone", phone).put("text", text))
    }

    fun sendIncomingCall(phone: String) {
        activeCallNumber = phone
        sendSecure(JSONObject()
            .put("type", "call.incoming")
            .put("phone", phone)
            .put("contactName", phone)
            .put("audioCapability", callAudio.currentCapability().wire))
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

    fun completeSms(phone: String, text: String, success: Boolean, error: String? = null) {
        if (success) {
            sendSecure(JSONObject().put("type", "sms.sent").put("phone", phone).put("text", text))
        } else {
            sendSecure(JSONObject().put("type", "error").put("detail", error ?: "SMS sending failed"))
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
                writeBuffer.clear()
                notificationQueue.clear()
                service.updateStatus("iPhone connected — securing the link")
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                if (connectedDevice?.address == device.address) {
                    connectedDevice = null
                    sessionKey = null
                    writeBuffer.clear()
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
            val remoteRaw = Base64.decode(remoteKey, Base64.NO_WRAP)
            sessionKey = BridgeProtocol.deriveSessionKey(identity, remoteRaw)
            remotePublicKey = remoteKey
            sendPlain(JSONObject().put("type", "hello.ack").put("pairingID", identity.pairingId))
            sendSecure(JSONObject().put("type", "secure.ready"))
            callAudio.probe()
            service.updateStatus("Secure connection established")
            return
        }
        val key = sessionKey ?: return
        val decrypted = try { BridgeProtocol.decryptEnvelope(packet, key) } catch (_: Exception) {
            service.updateStatus("Encrypted message rejected")
            return
        }
        when (decrypted.optString("type")) {
            "sync.request" -> sendSecure(BridgeProtocol.syncPacket(context))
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
        }
    }

    private fun sendSms(packet: JSONObject) {
        val phone = packet.optString("phone")
        val text = packet.optString("text")
        if (phone.isBlank() || text.isBlank()) {
            sendSecure(JSONObject().put("type", "error").put("detail", "Message text or recipient is missing"))
            return
        }
        if (android.provider.Telephony.Sms.getDefaultSmsPackage(context) != context.packageName) {
            sendSecure(JSONObject().put("type", "error").put("detail", "Set Second Phone Bridge as the default SMS app on Android to send and sync SMS"))
            return
        }
        if (context.checkSelfPermission(android.Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            sendSecure(JSONObject().put("type", "error").put("detail", "SMS permission is not granted on Android"))
            return
        }
        try {
            val simId = packet.optString("simID")
            val defaultManager = context.getSystemService(SmsManager::class.java)
            val manager = if (simId.isNotBlank()) defaultManager.createForSubscriptionId(simId.toInt()) else defaultManager
            val callbackIntent = Intent(context, SmsSentReceiver::class.java)
                .setAction(SmsSentReceiver.ACTION_SENT)
                .putExtra("phone", phone)
                .putExtra("text", text)
            val callback = PendingIntent.getBroadcast(
                context,
                (System.nanoTime() and 0x7fffffff).toInt(),
                callbackIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            manager.sendTextMessage(phone, null, text, callback, null)
        } catch (error: Exception) {
            sendSecure(JSONObject().put("type", "error").put("detail", error.localizedMessage ?: "Could not send SMS"))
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
                }
                if (handle != null) extras.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, handle)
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
                .put("detail", when (capability) {
                    CallAudioBridge.Capability.UNSUPPORTED -> "Call started on Android; this phone cannot share call audio"
                    else -> "Call started on Android; call audio is relayed to the iPhone"
                }))
        } catch (error: Exception) {
            sendSecure(JSONObject().put("type", "error").put("detail", error.localizedMessage ?: "Could not place call"))
        }
    }

    private fun sendPlain(packet: JSONObject) {
        enqueueNotification(BridgeProtocol.frame(packet))
    }

    private fun sendSecure(packet: JSONObject) {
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
