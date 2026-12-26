package com.secondphonebridge.companion

import android.app.Activity
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.provider.Telephony
import android.telephony.SmsManager
import android.telephony.SmsMessage
import android.telephony.TelephonyManager
import android.widget.Toast

class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION && action != Telephony.Sms.Intents.SMS_DELIVER_ACTION) return
        if (context.checkSelfPermission(android.Manifest.permission.RECEIVE_SMS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return
        val messages = try { Telephony.Sms.Intents.getMessagesFromIntent(intent).orEmpty() } catch (_: Exception) { emptyArray() }
        if (messages.isEmpty()) return
        val phone = messages.firstOrNull()?.originatingAddress ?: return
        val body = messages.joinToString(separator = "") { it.messageBody.orEmpty() }
        val timestamp = messages.firstOrNull()?.timestampMillis?.takeIf { it > 0 } ?: System.currentTimeMillis()
        val incoming = BridgeProtocol.resolveIncomingSms(context, phone, body, timestamp)
        val service = BridgeService.current ?: return
        // The Settings tab decides what is mirrored: the whole SMS section, or this sender.
        if (!SyncSettings.syncSms(context) || SyncSettings.isSilent(context, phone)) return
        service.bridge.sendIncomingSms(phone, body, incoming.messageID, incoming.dateMillis, incoming.read)
        service.wifi.sendIncomingSms(phone, body, incoming.messageID, incoming.dateMillis, incoming.read)
    }
}

class CallStateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
        if (context.checkSelfPermission(android.Manifest.permission.READ_PHONE_STATE) != android.content.pm.PackageManager.PERMISSION_GRANTED) return
        val state = intent.getStringExtra(TelephonyManager.EXTRA_STATE) ?: return
        val service = BridgeService.current ?: return
        val bridge = service.bridge
        val wifi = service.wifi
        when (state) {
            TelephonyManager.EXTRA_STATE_RINGING -> {
                if (lastState != state) {
                    // The Settings tab decides whether calls are mirrored at all.
                    if (!SyncSettings.syncCalls(context)) return
                    val number = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER)?.takeIf { it.isNotBlank() } ?: "Unknown"
                    val subscription = intent.getIntExtra("subscription", -1)
                    callStartedAt = System.currentTimeMillis()
                    bridge.sendIncomingCall(number)
                    bridge.sendCallState("ringing")
                    val lookupContext = context.applicationContext
                    Thread {
                        val contactName = BridgeProtocol.findContact(lookupContext, number)?.name
                        wifi.sendCallIncoming(number, contactName, if (subscription >= 0) subscription.toString() else null)
                    }.start()
                }
            }
            TelephonyManager.EXTRA_STATE_OFFHOOK -> {
                if (callStartedAt == 0L) callStartedAt = System.currentTimeMillis()
                if (lastState != state) {
                    if (SyncSettings.syncCalls(context)) {
                        bridge.sendCallState("active")
                        wifi.sendCallState("active")
                    }
                }
            }
            TelephonyManager.EXTRA_STATE_IDLE -> {
                if (lastState != state) {
                    if (SyncSettings.syncCalls(context)) {
                        bridge.sendCallState("idle")
                        wifi.sendCallState("idle")
                    }
                    // Android writes the finished call to the call log shortly after the state
                    // returns to idle; deliver that real row so a missed call appears live.
                    val since = if (callStartedAt > 0) callStartedAt - 2_000 else System.currentTimeMillis() - 30_000
                    if (SyncSettings.syncCalls(context)) {
                        val lookupContext = context.applicationContext
                        Thread {
                            for (attempt in 0 until 3) {
                                if (attempt > 0) Thread.sleep(1_200)
                                val entry = BridgeProtocol.latestCallJson(lookupContext, since)
                                if (entry != null) {
                                    wifi.sendCallLogged(entry)
                                    break
                                }
                            }
                        }.start()
                    }
                }
                callStartedAt = 0
            }
        }
        lastState = state
    }

    companion object {
        @Volatile private var lastState: String? = null
        @Volatile private var callStartedAt: Long = 0L
    }
}

class SmsSentReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_SENT) return
        val phone = intent.getStringExtra("phone") ?: return
        val text = intent.getStringExtra("text") ?: return
        val messageID = intent.getStringExtra("messageID")
        val simID = intent.getStringExtra("simID")
        val success = resultCode == Activity.RESULT_OK
        val error = when (resultCode) {
            SmsManager.RESULT_ERROR_GENERIC_FAILURE -> "The carrier could not send the SMS"
            SmsManager.RESULT_ERROR_NO_SERVICE -> "No mobile service is available"
            SmsManager.RESULT_ERROR_RADIO_OFF -> "The mobile radio is off"
            SmsManager.RESULT_ERROR_NULL_PDU -> "The carrier rejected the SMS content"
            else -> "SMS sending failed"
        }
        if (!messageID.isNullOrBlank()) {
            SmsRequestStore.update(
                context,
                messageID,
                if (success) "sent" else "failed",
                simID,
                System.currentTimeMillis(),
                if (success) null else error
            )
        }
        val service = BridgeService.current
        service?.bridge?.completeSms(phone, text, success, error, messageID)
        service?.wifi?.completeSms(phone, text, success, error, messageID, simID)
    }

    companion object {
        const val ACTION_SENT = "com.secondphonebridge.companion.SMS_SENT"
    }
}

class SmsRespondService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val phone = intent?.data?.schemeSpecificPart?.substringBefore("?")
        val text = intent?.getStringExtra(Intent.EXTRA_TEXT)
        if (!phone.isNullOrBlank() && !text.isNullOrBlank() &&
            checkSelfPermission(android.Manifest.permission.SEND_SMS) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            try {
                val manager = if (android.os.Build.VERSION.SDK_INT >= 31) {
                    getSystemService(SmsManager::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    SmsManager.getDefault()
                }
                manager.sendTextMessage(phone, null, text, null, null)
            } catch (_: Exception) {
                Toast.makeText(this, "Could not send message", Toast.LENGTH_SHORT).show()
            }
        }
        stopSelf(startId)
        return START_NOT_STICKY
    }
}

class MmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // MMS is intentionally not handled; the bridge syncs SMS only.
    }
}
