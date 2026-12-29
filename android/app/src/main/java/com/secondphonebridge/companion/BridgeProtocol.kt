package com.secondphonebridge.companion

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import java.security.spec.PKCS8EncodedKeySpec
import java.util.UUID
import java.math.BigInteger
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties

/**
 * The wire base64 codec, written against java.util.Base64 instead of android.util.Base64 so the
 * JVM unit tests exercise the real implementation (the android.jar stub throws there) while the
 * app behaves identically on device. Decoding is lenient about alphabet and padding, matching
 * what the phones have always sent each other; encoding stays byte-for-byte the same output.
 */
internal object WireBase64 {
    fun encode(bytes: ByteArray): String = java.util.Base64.getEncoder().encodeToString(bytes)

    fun decode(text: String): ByteArray {
        val clean = text.filterNot { it.isWhitespace() }.replace('-', '+').replace('_', '/')
        val padded = clean + "=".repeat((4 - clean.length % 4) % 4)
        return java.util.Base64.getDecoder().decode(padded)
    }

    fun encodeUrl(bytes: ByteArray): String = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    fun decodeUrl(text: String): ByteArray {
        val clean = text.filterNot { it.isWhitespace() }.replace('+', '-').replace('/', '_')
        val padded = clean + "=".repeat((4 - clean.length % 4) % 4)
        return java.util.Base64.getUrlDecoder().decode(padded)
    }
}

internal object BridgeProtocol {
    val serviceUuid: UUID = UUID.fromString("A18D3C80-5F6B-4CC9-91CB-2D7B4A490001")
    val phoneToAppUuid: UUID = UUID.fromString("A18D3C80-5F6B-4CC9-91CB-2D7B4A490002")
    val appToPhoneUuid: UUID = UUID.fromString("A18D3C80-5F6B-4CC9-91CB-2D7B4A490003")
    val cccdUuid: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    private const val prefsName = "bridge.pairing"
    private const val refDateSeconds = 978307200.0

    data class Identity(val pairingId: String, val displayName: String, val keyPair: KeyPair) {
        /// Uncompressed P-256 point (0x04 || X || Y), the form CryptoKit exchanges.
        val publicKeyBase64: String
            get() = WireBase64.encode(rawPublicKey(keyPair.public))

        fun qrText(): String {
            val json = JSONObject()
                .put("version", 2)
                .put("pairingID", pairingId)
                .put("displayName", displayName)
                .put("publicKey", publicKeyBase64)
                .toString()
            val payload = WireBase64.encodeUrl(json.toByteArray(Charsets.UTF_8))
            return "spb://pair?payload=$payload"
        }
    }

    /**
     * P-256 ECDH rather than X25519: Android only learned X25519 in version 13, and the companion
     * has to install and start on Android 10 and newer. iOS uses the matching CryptoKit curve.
     */
    fun loadOrCreateIdentity(context: Context, replace: Boolean = false): Identity {
        val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        if (!replace) {
            val id = prefs.getString("pairingId", null)
            val encryptedPrivate = prefs.getString("encryptedPrivateKey", null)?.let { WireBase64.decode(it) }
            val publicBytes = prefs.getString("publicKey", null)?.let { WireBase64.decode(it) }
            if (id != null && encryptedPrivate != null && publicBytes != null && encryptedPrivate.size > 12) {
                try {
                    val keyFactory = KeyFactory.getInstance("EC")
                    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                    cipher.init(Cipher.DECRYPT_MODE, pairingStorageKey(), GCMParameterSpec(128, encryptedPrivate.copyOfRange(0, 12)))
                    val privateBytes = cipher.doFinal(encryptedPrivate.copyOfRange(12, encryptedPrivate.size))
                    val privateKey = keyFactory.generatePrivate(PKCS8EncodedKeySpec(privateBytes))
                    val publicKey = publicKeyFromRaw(publicBytes)
                    return Identity(id, "Android phone", KeyPair(publicKey, privateKey))
                } catch (_: Exception) { }
            }
        }
        val generator = KeyPairGenerator.getInstance("EC")
        generator.initialize(ECGenParameterSpec("secp256r1"))
        val keyPair = generator.generateKeyPair()
        val id = ByteArray(8).also { java.security.SecureRandom().nextBytes(it) }
            .joinToString("") { "%02x".format(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, pairingStorageKey())
        val encryptedPrivate = cipher.iv + cipher.doFinal(keyPair.private.encoded)
        prefs.edit()
            .putString("pairingId", id)
            .putString("encryptedPrivateKey", WireBase64.encode(encryptedPrivate))
            .remove("privateKey")
            .putString("publicKey", WireBase64.encode(rawPublicKey(keyPair.public)))
            .remove("keyScheme")
            .apply()
        return Identity(id, "Android phone", keyPair)
    }

    internal fun rawPublicKey(publicKey: PublicKey): ByteArray {
        val encoded = publicKey.encoded
        // SubjectPublicKeyInfo for P-256 ends with the 65-byte uncompressed point.
        return encoded.copyOfRange(encoded.size - 65, encoded.size)
    }

    internal fun publicKeyFromRaw(raw: ByteArray): PublicKey {
        require(raw.size == 65 && raw[0] == 0x04.toByte()) { "Unsupported public key" }
        val parameters = AlgorithmParameters.getInstance("EC").apply { init(ECGenParameterSpec("secp256r1")) }
        val spec = parameters.getParameterSpec(ECParameterSpec::class.java)
        val x = BigInteger(1, raw.copyOfRange(1, 33))
        val y = BigInteger(1, raw.copyOfRange(33, 65))
        return KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(ECPoint(x, y), spec))
    }

    private fun pairingStorageKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val alias = "second_phone_bridge_pairing"
        if (store.containsAlias(alias)) return store.getKey(alias, null) as SecretKey
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    fun deriveSessionKey(identity: Identity, remoteRawPublic: ByteArray): ByteArray {
        val remotePublic = publicKeyFromRaw(remoteRawPublic)
        val agreement = KeyAgreement.getInstance("ECDH")
        agreement.init(identity.keyPair.private)
        agreement.doPhase(remotePublic, true)
        val sharedSecret = agreement.generateSecret()
        val salt = identity.pairingId.toByteArray(Charsets.UTF_8)
        val info = "SecondPhoneBridge.v1".toByteArray(Charsets.UTF_8)
        val prk = hmac(salt, sharedSecret)
        return hmac(prk, info + byteArrayOf(1)).copyOf(32)
    }

    fun encryptPacket(packet: JSONObject, key: ByteArray): JSONObject {
        val nonce = ByteArray(12).also { java.security.SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        val encrypted = cipher.doFinal(packet.toString().toByteArray(Charsets.UTF_8))
        val combined = nonce + encrypted
        return JSONObject().put("type", "secure").put("combined", WireBase64.encode(combined))
    }

    fun decryptEnvelope(envelope: JSONObject, key: ByteArray): JSONObject {
        val combined = WireBase64.decode(envelope.getString("combined"))
        require(combined.size > 28)
        val nonce = combined.copyOfRange(0, 12)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        return JSONObject(String(cipher.doFinal(combined.copyOfRange(12, combined.size)), Charsets.UTF_8))
    }

    fun frame(json: JSONObject): ByteArray {
        val body = json.toString().toByteArray(Charsets.UTF_8)
        require(body.size <= 1_000_000)
        val length = body.size
        return byteArrayOf(
            (length ushr 24).toByte(),
            (length ushr 16).toByte(),
            (length ushr 8).toByte(),
            length.toByte()
        ) + body
    }

    fun dateSinceReference(millis: Long): Double = millis / 1000.0 - refDateSeconds

    private data class ContactRow(
        val id: String,
        val name: String,
        val phone: String,
        val rank: Int
    )
    private data class ThreadGroup(
        val phone: String,
        val messages: MutableList<JSONObject>,
        var simID: String = ""
    )

    internal data class IncomingSms(val messageID: String, val dateMillis: Long, val read: Boolean?)
    internal data class ContactMatch(val id: String, val name: String)
    private data class SimEntry(val id: String, val name: String, val number: String?)

    private const val CALL_TYPE_INCOMING = 1
    private const val CALL_TYPE_OUTGOING = 2
    private const val CALL_TYPE_MISSED = 3
    private const val CALL_TYPE_VOICEMAIL = 4
    private const val CALL_TYPE_REJECTED = 5
    private const val CALL_TYPE_BLOCKED = 6
    private const val CALL_TYPE_ANSWERED_EXTERNALLY = 7

    /// Android call-log types that represent a call the user did not answer are all missed;
    /// anything else other than an outgoing call can only be an incoming one.
    fun callDirection(type: Int): String = when (type) {
        CALL_TYPE_OUTGOING -> "outgoing"
        CALL_TYPE_MISSED, CALL_TYPE_VOICEMAIL, CALL_TYPE_REJECTED, CALL_TYPE_BLOCKED -> "missed"
        CALL_TYPE_INCOMING, CALL_TYPE_ANSWERED_EXTERNALLY -> "incoming"
        else -> "incoming"
    }

    /// Only reports a presentation restriction when Android actually recorded one.
    fun callNumberPresentation(presentation: Int): String? = when (presentation) {
        2 -> "private"
        3 -> "unknown"
        4 -> "payphone"
        else -> null
    }

    /// Permissions Android has granted for call history and call control, so the PWA only
    /// offers requests the phone can actually carry out and explains missing history.
    fun callAccessJson(context: Context): JSONObject = JSONObject()
        .put("readCallLog", context.checkSelfPermission(android.Manifest.permission.READ_CALL_LOG) == android.content.pm.PackageManager.PERMISSION_GRANTED)
        .put("phoneState", context.checkSelfPermission(android.Manifest.permission.READ_PHONE_STATE) == android.content.pm.PackageManager.PERMISSION_GRANTED)
        .put("callPhone", context.checkSelfPermission(android.Manifest.permission.CALL_PHONE) == android.content.pm.PackageManager.PERMISSION_GRANTED)
        .put("answerCalls", context.checkSelfPermission(android.Manifest.permission.ANSWER_PHONE_CALLS) == android.content.pm.PackageManager.PERMISSION_GRANTED)

    /// Delivery state from the SMS provider's status column; null when Android has none.
    fun deliveryState(status: Int): String? = when (status) {
        0 -> "complete"
        64 -> "pending"
        128 -> "failed"
        else -> null
    }

    /// Deterministic identity for an incoming SMS that could not be matched to its inbox row.
    fun incomingFallbackId(phone: String, timestampMillis: Long, body: String): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest("${normalizeNumber(phone)}|$timestampMillis|$body".toByteArray(Charsets.UTF_8))
        return "rx-$timestampMillis-" + digest.take(8).joinToString("") { "%02x".format(it) }
    }

    /// Stable identity, real timestamp and read flag for a received SMS. Prefers the SMS
    /// provider row (same _id the synced conversation carries) when READ_SMS is granted.
    fun resolveIncomingSms(context: Context, phone: String, body: String, timestampMillis: Long): IncomingSms {
        val millis = if (timestampMillis > 0) timestampMillis else System.currentTimeMillis()
        if (context.checkSelfPermission(android.Manifest.permission.READ_SMS) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            try {
                val selection = "${android.provider.Telephony.Sms.DATE} BETWEEN ? AND ?"
                val args = arrayOf((millis - 15_000).toString(), (millis + 15_000).toString())
                context.contentResolver.query(
                    android.provider.Telephony.Sms.CONTENT_URI,
                    arrayOf("_id", "address", "body", "date", "read"),
                    selection,
                    args,
                    "date DESC"
                )?.use { cursor ->
                    val idColumn = cursor.getColumnIndexOrThrow("_id")
                    val addressColumn = cursor.getColumnIndexOrThrow("address")
                    val bodyColumn = cursor.getColumnIndexOrThrow("body")
                    val dateColumn = cursor.getColumnIndexOrThrow("date")
                    val readColumn = cursor.getColumnIndex("read")
                    val wantedDigits = normalizeNumber(phone)
                    while (cursor.moveToNext()) {
                        val address = normalizeNumber(cursor.getString(addressColumn) ?: "")
                        if (address != wantedDigits || cursor.getString(bodyColumn) != body) continue
                        return IncomingSms(
                            cursor.getLong(idColumn).toString(),
                            cursor.getLong(dateColumn),
                            if (readColumn >= 0) cursor.getInt(readColumn) != 0 else null
                        )
                    }
                }
            } catch (_: Exception) { }
        }
        return IncomingSms(incomingFallbackId(phone, millis, body), millis, null)
    }

    /// Reports which SMS permissions Android has actually granted, so the PWA can explain
    /// what is and is not synchronized instead of guessing.
    fun smsAccessJson(context: Context): JSONObject = JSONObject()
        .put("read", context.checkSelfPermission(android.Manifest.permission.READ_SMS) == android.content.pm.PackageManager.PERMISSION_GRANTED)
        .put("receive", context.checkSelfPermission(android.Manifest.permission.RECEIVE_SMS) == android.content.pm.PackageManager.PERMISSION_GRANTED)
        .put("send", context.checkSelfPermission(android.Manifest.permission.SEND_SMS) == android.content.pm.PackageManager.PERMISSION_GRANTED)
        .put("capable", context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_TELEPHONY))

    private fun contactsSnapshot(context: Context): List<ContactRow> {
        val result = ArrayList<ContactRow>()
        if (context.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return result
        val resolver = context.contentResolver
        val projection = arrayOf(
            android.provider.ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
            android.provider.ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER,
            android.provider.ContactsContract.CommonDataKinds.Phone.TYPE,
            android.provider.ContactsContract.CommonDataKinds.Phone.IS_PRIMARY
        )
        resolver.query(
            android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            projection,
            null,
            null,
            "${android.provider.ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} COLLATE NOCASE ASC"
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(android.provider.ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
            val nameColumn = cursor.getColumnIndexOrThrow(android.provider.ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
            val numberColumn = cursor.getColumnIndexOrThrow(android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER)
            val typeColumn = cursor.getColumnIndexOrThrow(android.provider.ContactsContract.CommonDataKinds.Phone.TYPE)
            val primaryColumn = cursor.getColumnIndexOrThrow(android.provider.ContactsContract.CommonDataKinds.Phone.IS_PRIMARY)
            while (cursor.moveToNext() && result.size < 10_000) {
                val contactId = cursor.getString(idColumn)?.takeIf { it.isNotBlank() } ?: continue
                val name = cursor.getString(nameColumn)?.trim()?.takeIf { it.isNotBlank() } ?: continue
                val phone = cursor.getString(numberColumn)?.trim()?.takeIf { it.isNotBlank() } ?: continue
                val rank = (if (cursor.getInt(primaryColumn) == 1) 2 else 0) +
                    (if (cursor.getInt(typeColumn) == android.provider.ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE) 1 else 0)
                result.add(ContactRow(contactId, name, phone, rank))
            }
        }
        return result
    }

    private fun contactLookup(context: Context): Map<String, Pair<String, String>> {
        val lookup = HashMap<String, Pair<String, String>>()
        contactsSnapshot(context).forEach { row ->
            val value = row.id to row.name
            val digits = normalizeNumber(row.phone)
            if (digits.isNotEmpty()) lookup.putIfAbsent(digits, value)
            if (digits.length >= 10) lookup.putIfAbsent(digits.takeLast(10), value)
            if (digits.length >= 7) lookup.putIfAbsent(digits.takeLast(9), value)
        }
        return lookup
    }

    private fun contactForPhone(
        lookup: Map<String, Pair<String, String>>,
        phone: String
    ): Pair<String, String>? {
        val digits = normalizeNumber(phone)
        if (digits.isEmpty()) return null
        return lookup[digits]
            ?: if (digits.length >= 10) lookup[digits.takeLast(10)] else null
            ?: if (digits.length >= 7) lookup[digits.takeLast(9)] else null
    }

    fun contactsJson(context: Context): JSONArray {
        val result = JSONArray()
        if (context.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return result
        val picks = linkedMapOf<String, ContactRow>()
        contactsSnapshot(context).forEach { row ->
            val previous = picks[row.id]
            if (previous == null || row.rank > previous.rank) picks[row.id] = row
        }
        picks.values.take(1000).forEach { row ->
            val initials = row.name.split(Regex("\\s+")).take(2).mapNotNull { it.firstOrNull()?.toString() }.joinToString("")
            result.put(JSONObject().put("id", row.id).put("name", row.name).put("phone", row.phone).put("initials", initials))
        }
        return result
    }

    fun conversationsJson(context: Context, newerThanMillis: Long? = null): JSONArray {
        val result = JSONArray()
        if (context.checkSelfPermission(android.Manifest.permission.READ_SMS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return result
        val groups = linkedMapOf<String, ThreadGroup>()
        val projection = arrayOf("_id", "address", "body", "date", "type", "sub_id", "read", "status")
        var added = 0
        context.contentResolver.query(android.provider.Telephony.Sms.CONTENT_URI, projection, null, null, "date DESC")?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow("_id")
            val addressColumn = cursor.getColumnIndexOrThrow("address")
            val bodyColumn = cursor.getColumnIndexOrThrow("body")
            val dateColumn = cursor.getColumnIndexOrThrow("date")
            val typeColumn = cursor.getColumnIndexOrThrow("type")
            val subscriptionColumn = cursor.getColumnIndex("sub_id")
            val readColumn = cursor.getColumnIndex("read")
            val statusColumn = cursor.getColumnIndex("status")
            while (cursor.moveToNext() && added < 5000) {
                val rawPhone = cursor.getString(addressColumn)?.trim().orEmpty()
                val body = cursor.getString(bodyColumn) ?: continue
                if (rawPhone.isEmpty()) continue
                val date = cursor.getLong(dateColumn)
                if (newerThanMillis != null && date <= newerThanMillis) continue
                val key = normalizeNumber(rawPhone).ifEmpty { rawPhone }
                val group = groups[key]
                if (group == null && groups.size >= 200) continue
                val target = group ?: ThreadGroup(rawPhone, mutableListOf()).also { groups[key] = it }
                if (target.messages.size >= 100) continue
                val type = cursor.getInt(typeColumn)
                val outgoing = type == android.provider.Telephony.Sms.MESSAGE_TYPE_SENT ||
                    type == android.provider.Telephony.Sms.MESSAGE_TYPE_OUTBOX
                val message = JSONObject()
                    .put("id", cursor.getLong(idColumn).toString())
                    .put("text", body)
                    .put("date", dateSinceReference(date))
                    .put("isOutgoing", outgoing)
                    .put("isDemo", false)
                // Read state and delivery reports exist only when the SMS provider has them.
                if (readColumn >= 0 && !cursor.isNull(readColumn)) message.put("read", cursor.getInt(readColumn) != 0)
                if (statusColumn >= 0 && !cursor.isNull(statusColumn)) {
                    deliveryState(cursor.getInt(statusColumn))?.let { message.put("delivery", it) }
                }
                if (target.simID.isBlank()) {
                    val subscriptionId = if (subscriptionColumn >= 0 && !cursor.isNull(subscriptionColumn)) cursor.getInt(subscriptionColumn) else -1
                    if (subscriptionId >= 0) target.simID = subscriptionId.toString()
                }
                target.messages.add(message)
                added++
            }
        }
        val lookup = contactLookup(context)
        groups.forEach { (key, group) ->
            val contact = contactForPhone(lookup, group.phone)
            val ordered = JSONArray()
            group.messages.sortedWith(
                compareBy<JSONObject> { it.optDouble("date") }.thenBy { it.optString("id").toLongOrNull() ?: 0L }
            ).forEach { ordered.put(it) }
            val conversation = JSONObject()
                .put("id", key)
                .put("contactID", contact?.first ?: group.phone)
                .put("contactName", contact?.second ?: group.phone)
                .put("phone", group.phone)
                .put("messages", ordered)
            if (group.simID.isNotBlank()) conversation.put("simID", group.simID)
            result.put(conversation)
        }
        return result
    }

    fun findContact(context: Context, phone: String): ContactMatch? {
        val match = contactForPhone(contactLookup(context), phone) ?: return null
        return ContactMatch(match.first, match.second)
    }

    private fun simEntries(context: Context): List<SimEntry> {
        if (context.checkSelfPermission(android.Manifest.permission.READ_PHONE_STATE) != android.content.pm.PackageManager.PERMISSION_GRANTED) return emptyList()
        val manager = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? android.telephony.SubscriptionManager ?: return emptyList()
        val subscriptions = try { manager.activeSubscriptionInfoList.orEmpty() } catch (_: Exception) { emptyList() }
        return subscriptions.mapIndexed { index, info ->
            val label = try {
                info.displayName?.toString()
            } catch (_: Exception) {
                null
            }?.takeIf { it.isNotBlank() } ?: "SIM ${index + 1}"
            val number = try {
                info.number?.takeIf { it.isNotBlank() }?.takeLast(4)
            } catch (_: Exception) {
                null
            }?.let { "•••• $it" }
            SimEntry(info.subscriptionId.toString(), label, number)
        }
    }

    private fun phoneAccountLabel(context: Context, accountId: String): String? {
        val telecom = context.getSystemService(Context.TELECOM_SERVICE) as? android.telecom.TelecomManager ?: return null
        return try {
            val handle = telecom.callCapablePhoneAccounts.firstOrNull { it.id == accountId } ?: return null
            telecom.getPhoneAccount(handle)?.label?.toString()?.takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    private fun resolveSim(context: Context, rawAccountId: String?, subscriptions: List<SimEntry>): Pair<String, String>? {
        val raw = rawAccountId?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val subscription = subscriptions.firstOrNull { it.id == raw }
        if (subscription != null) return subscription.id to subscription.name
        return raw to (phoneAccountLabel(context, raw) ?: "")
    }

    private fun callJsonFromCursor(
        context: Context,
        cursor: android.database.Cursor,
        lookup: Map<String, Pair<String, String>>,
        subscriptions: List<SimEntry>
    ): JSONObject {
        val idColumn = cursor.getColumnIndexOrThrow("_id")
        val phoneColumn = cursor.getColumnIndexOrThrow("number")
        val dateColumn = cursor.getColumnIndexOrThrow("date")
        val typeColumn = cursor.getColumnIndexOrThrow("type")
        val durationColumn = cursor.getColumnIndexOrThrow("duration")
        val accountColumn = cursor.getColumnIndex("phone_account_id")
        val cachedNameColumn = cursor.getColumnIndex("cached_name")
        val presentationColumn = cursor.getColumnIndex("number_presentation")

        val rawPhone = cursor.getString(phoneColumn)?.trim().orEmpty()
        val presentation = if (presentationColumn >= 0 && !cursor.isNull(presentationColumn)) {
            callNumberPresentation(cursor.getInt(presentationColumn))
        } else null
        val phone = if (presentation == "private" || presentation == "unknown") "" else rawPhone
        val contact = contactForPhone(lookup, rawPhone)
        val cachedName = if (cachedNameColumn >= 0 && !cursor.isNull(cachedNameColumn)) {
            cursor.getString(cachedNameColumn)?.trim()?.takeIf { it.isNotBlank() }
        } else null
        val contactName = contact?.second ?: cachedName ?: phone
        val accountId = if (accountColumn >= 0 && !cursor.isNull(accountColumn)) cursor.getString(accountColumn) else null
        val sim = resolveSim(context, accountId, subscriptions)
        val call = JSONObject()
            .put("id", cursor.getString(idColumn))
            .put("contactName", contactName)
            .put("phone", phone)
            .put("date", dateSinceReference(cursor.getLong(dateColumn)))
            .put("direction", callDirection(cursor.getInt(typeColumn)))
            .put("duration", cursor.getInt(durationColumn).coerceAtLeast(0))
            .put("isDemo", false)
        if (presentation != null) call.put("numberPresentation", presentation)
        if (sim != null) {
            call.put("simID", sim.first)
            if (sim.second.isNotBlank()) call.put("simName", sim.second)
        }
        return call
    }

    private fun queryCallsJson(context: Context, selection: String?, args: Array<String>?, limit: Int): JSONArray {
        val result = JSONArray()
        if (context.checkSelfPermission(android.Manifest.permission.READ_CALL_LOG) != android.content.pm.PackageManager.PERMISSION_GRANTED) return result
        val lookup = contactLookup(context)
        val subscriptions = simEntries(context)
        val projection = arrayOf("_id", "number", "date", "type", "duration", "phone_account_id", "cached_name", "number_presentation")
        try {
            context.contentResolver.query(android.provider.CallLog.Calls.CONTENT_URI, projection, selection, args, "date DESC")?.use { cursor ->
                while (cursor.moveToNext() && result.length() < limit) {
                    result.put(callJsonFromCursor(context, cursor, lookup, subscriptions))
                }
            }
        } catch (_: Exception) {
            // A vendor provider that hides a call-log column must not make synced history look empty.
        }
        return result
    }

    fun callsJson(context: Context): JSONArray = queryCallsJson(context, null, null, 500)

    /// The newest call-log row written at or after [sinceMillis], or null when Android has not
    /// written one (for example when the call-log permission is not granted).
    fun latestCallJson(context: Context, sinceMillis: Long): JSONObject? {
        val rows = queryCallsJson(context, "${android.provider.CallLog.Calls.DATE} >= ?", arrayOf(sinceMillis.toString()), 1)
        return if (rows.length() > 0) rows.optJSONObject(0) else null
    }

    fun simsJson(context: Context): JSONArray {
        val result = JSONArray()
        simEntries(context).forEach { entry ->
            val item = JSONObject().put("id", entry.id).put("name", entry.name)
            if (entry.number != null) item.put("number", entry.number)
            result.put(item)
        }
        return result
    }

    fun deviceStatusJson(context: Context): JSONObject {
        val manager = context.getSystemService(Context.BATTERY_SERVICE) as? android.os.BatteryManager
        val level = manager?.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 }
        return JSONObject()
            .put("batteryLevel", level ?: JSONObject.NULL)
            .put("charging", manager?.isCharging == true)
    }

    /** The real contact permission state, so a denied or revoked grant is reported, not guessed. */
    fun contactsAccessJson(context: Context): JSONObject = JSONObject()
        .put(
            "readContacts",
            context.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) == android.content.pm.PackageManager.PERMISSION_GRANTED
        )

    fun syncPacket(context: Context, newerThanMillis: Long? = null): JSONObject {
        val packet = JSONObject()
            .put("type", "sync.result")
            // The Settings tab decides what is mirrored at all; switched-off sections go out
            // empty so the iPhone drops its copies on the next sync instead of keeping stale
            // data the user asked not to mirror.
            .put("contactsAccess", contactsAccessJson(context))
            .put("contacts", if (SyncSettings.syncContacts(context)) contactsJson(context) else org.json.JSONArray())
            .put(
                "conversations",
                if (SyncSettings.syncSms(context)) conversationsJson(context, newerThanMillis) else org.json.JSONArray()
            )
            .put("calls", if (SyncSettings.syncCalls(context)) callsJson(context) else org.json.JSONArray())
            .put("sims", simsJson(context))
            .put("device", deviceStatusJson(context))
            .put("smsAccess", smsAccessJson(context))
            .put("callAccess", callAccessJson(context))
        if (newerThanMillis != null) packet.put("incremental", true)
        // Silent contacts are never mirrored: drop their threads from the synced copy too.
        val silent = SyncSettings.silentContacts(context)
        if (silent.isNotEmpty()) {
            val conversations = packet.optJSONArray("conversations")
            if (conversations != null) {
                val kept = org.json.JSONArray()
                for (index in 0 until conversations.length()) {
                    val thread = conversations.optJSONObject(index) ?: continue
                    if (SyncSettings.normalize(thread.optString("phone")) in silent) continue
                    kept.put(thread)
                }
                packet.put("conversations", kept)
            }
        }
        return packet
    }

    /// The stored contact photo (thumbnail) as JPEG/PNG bytes, or null when the contact has none.
    fun contactPhoto(context: Context, contactId: String): ByteArray? {
        val uri = android.net.Uri.withAppendedPath(android.provider.ContactsContract.Contacts.CONTENT_URI, contactId)
        return try {
            android.provider.ContactsContract.Contacts.openContactPhotoInputStream(context.contentResolver, uri, false)?.use { stream ->
                stream.readBytes()
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun normalizeNumber(value: String): String = value.filter { it.isDigit() }

    // G.711 µ-law, matching the iPhone's decoder: 8 kHz mono, 8 bits per sample.
    private const val mulawBias = 0x84
    private const val mulawClip = 32635

    fun mulawEncode(samples: ShortArray, count: Int): ByteArray {
        val out = ByteArray(count)
        for (i in 0 until count) {
            var value = samples[i].toInt()
            val sign = if (value < 0) 0x80 else 0
            if (value < 0) value = -value
            if (value > mulawClip) value = mulawClip
            value += mulawBias
            var exponent = 7
            var mask = 0x4000
            while (exponent > 0 && (value and mask) == 0) {
                exponent--
                mask = mask shr 1
            }
            val mantissa = (value shr (exponent + 3)) and 0x0F
            out[i] = ((sign or (exponent shl 4) or mantissa).inv() and 0xFF).toByte()
        }
        return out
    }

    fun mulawDecode(data: ByteArray): ShortArray {
        val out = ShortArray(data.size)
        for (i in data.indices) {
            val value = (data[i].toInt() and 0xFF) xor 0xFF
            var magnitude = ((value and 0x0F) shl 3) + mulawBias
            magnitude = magnitude shl ((value and 0x70) shr 4)
            val sample = magnitude - mulawBias
            out[i] = (if ((value and 0x80) != 0) -sample else sample).toShort()
        }
        return out
    }

    private fun hmac(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data)
    }
}
