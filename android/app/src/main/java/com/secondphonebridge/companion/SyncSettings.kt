package com.secondphonebridge.companion

import android.content.Context

/**
 * What this phone mirrors to the paired iPhone, chosen on the companion's Settings tab:
 * which events sync at all, the SIM replies use when the iPhone sends none, and contacts
 * whose messages are never mirrored. Everything persists locally; the iPhone asks for
 * fresh data with its sync requests and receives exactly this configuration.
 */
internal object SyncSettings {
    private const val PREFS = "bridge.sync"
    private const val KEY_DEFAULT_SIM = "defaultSim"
    private const val KEY_SYNC_SMS = "syncSms"
    private const val KEY_SYNC_CALLS = "syncCalls"
    private const val KEY_SYNC_CONTACTS = "syncContacts"
    private const val KEY_SILENT_CONTACTS = "silentContacts"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Subscription id replies use when the packet carries none; empty means Android decides. */
    fun defaultSim(context: Context): String = prefs(context).getString(KEY_DEFAULT_SIM, "") ?: ""

    fun setDefaultSim(context: Context, subscriptionId: String) {
        prefs(context).edit().putString(KEY_DEFAULT_SIM, subscriptionId).apply()
    }

    fun syncSms(context: Context): Boolean = prefs(context).getBoolean(KEY_SYNC_SMS, true)

    fun setSyncSms(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SYNC_SMS, enabled).apply()
    }

    fun syncCalls(context: Context): Boolean = prefs(context).getBoolean(KEY_SYNC_CALLS, true)

    fun setSyncCalls(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SYNC_CALLS, enabled).apply()
    }

    fun syncContacts(context: Context): Boolean = prefs(context).getBoolean(KEY_SYNC_CONTACTS, true)

    fun setSyncContacts(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SYNC_CONTACTS, enabled).apply()
    }

    /** Normalized digits of numbers whose messages are never mirrored to the iPhone. */
    fun silentContacts(context: Context): Set<String> =
        prefs(context).getStringSet(KEY_SILENT_CONTACTS, emptySet()) ?: emptySet()

    fun isSilent(context: Context, phone: String): Boolean =
        silentContacts(context).contains(normalize(phone))

    fun setSilent(context: Context, phone: String, silent: Boolean) {
        val digits = normalize(phone)
        if (digits.isBlank()) return
        val current = silentContacts(context).toMutableSet()
        if (silent) current.add(digits) else current.remove(digits)
        prefs(context).edit().putStringSet(KEY_SILENT_CONTACTS, current).apply()
    }

    fun normalize(phone: String): String = phone.filter { it.isDigit() }
}
