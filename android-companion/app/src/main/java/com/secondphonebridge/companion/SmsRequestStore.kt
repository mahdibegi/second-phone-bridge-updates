package com.secondphonebridge.companion

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * A small persisted ledger of SMS requests received from the PWA. It keeps a retry with the
 * same message id idempotent (a request already handed to Android's radio is not transmitted
 * twice) and lets a reconnecting PWA learn the carrier result that arrived while it was away.
 */
internal object SmsRequestStore {
    private const val PREFS = "bridge.sms"
    private const val KEY = "requests"
    private const val LIMIT = 100
    private val lock = Any()

    private fun read(context: Context): mutableListOf<JSONObject> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "[]") ?: "[]"
        val array = try { JSONArray(raw) } catch (_: Exception) { JSONArray() }
        return (0 until array.length()).mapNotNull { array.optJSONObject(it) }.toMutableList()
    }

    private fun write(context: Context, records: List<JSONObject>) {
        val array = JSONArray()
        records.forEach { array.put(it) }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, array.toString()).commit()
    }

    fun find(context: Context, messageID: String): JSONObject? = synchronized(lock) {
        read(context).firstOrNull { it.optString("messageID") == messageID }
    }

    fun update(
        context: Context,
        messageID: String,
        status: String,
        simID: String? = null,
        dateMillis: Long? = null,
        detail: String? = null
    ) {
        if (messageID.isBlank()) return
        synchronized(lock) {
            val records = read(context)
            val existing = records.firstOrNull { it.optString("messageID") == messageID }
            val record = existing ?: JSONObject().put("messageID", messageID)
            record.put("status", status)
            if (!simID.isNullOrBlank()) record.put("simID", simID)
            if (dateMillis != null && dateMillis > 0) record.put("date", BridgeProtocol.dateSinceReference(dateMillis))
            if (detail != null) record.put("detail", detail) else record.remove("detail")
            if (existing == null) records.add(record)
            while (records.size > LIMIT) records.removeAt(0)
            write(context, records)
        }
    }

    fun recent(context: Context): JSONArray = synchronized(lock) {
        val array = JSONArray()
        read(context).forEach { array.put(it) }
        array
    }
}
