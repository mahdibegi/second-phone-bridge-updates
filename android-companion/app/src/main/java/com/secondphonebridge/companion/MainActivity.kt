package com.secondphonebridge.companion

import android.Manifest
import android.app.Activity
import android.app.role.RoleManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter

class MainActivity : Activity() {
    private lateinit var identity: BridgeProtocol.Identity
    private lateinit var statusText: TextView
    private lateinit var qrImage: ImageView
    private lateinit var roleButton: Button
    private lateinit var filesText: TextView
    private val smsRoleRequest = 108
    private val permissionsRequest = 109

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        identity = try {
            BridgeProtocol.loadOrCreateIdentity(this)
        } catch (error: Exception) {
            val fallback = android.widget.TextView(this).apply {
                text = "This phone could not create the pairing key: ${error.localizedMessage ?: "unknown error"}"
                setPadding(dp(24), dp(48), dp(24), dp(24))
            }
            setContentView(fallback)
            return
        }
        buildScreen()
        refreshRoleButton()
        if (!hasBasePermissions()) requestBasePermissions() else startBridgeService()
    }

    private fun buildScreen() {
        val background = Color.rgb(245, 247, 250)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(28), dp(24), dp(24))
            setBackgroundColor(background)
        }
        val scroll = ScrollView(this).apply { addView(root) }

        val title = TextView(this).apply {
            text = "Second Phone Bridge"
            textSize = 25f
            setTextColor(Color.rgb(25, 38, 56))
            typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
        }
        root.addView(title, matchWrap())

        val subtitle = TextView(this).apply {
            text = "Keep this Android phone nearby. Scan the code from the iPhone app to connect directly over encrypted Bluetooth."
            textSize = 15f
            setTextColor(Color.rgb(93, 106, 123))
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, dp(12))
        }
        root.addView(subtitle, matchWrap())

        statusText = TextView(this).apply {
            text = "Preparing secure pairing…"
            textSize = 14f
            setTextColor(Color.rgb(37, 110, 88))
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(12), dp(14), dp(12))
            setBackgroundColor(Color.rgb(227, 242, 236))
        }
        root.addView(statusText, matchWrap())

        qrImage = ImageView(this).apply {
            setBackgroundColor(Color.WHITE)
            contentDescription = "Secure phone pairing QR code"
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        root.addView(qrImage, LinearLayout.LayoutParams(dp(264), dp(264)).apply { topMargin = dp(18); bottomMargin = dp(10) })
        renderQr(identity.qrText())

        val code = TextView(this).apply {
            text = "Pairing ID  ${identity.pairingId.uppercase()}"
            textSize = 12f
            setTextColor(Color.rgb(105, 117, 132))
            gravity = Gravity.CENTER
            setTextIsSelectable(true)
        }
        code.setOnLongClickListener {
            copyToClipboard("pairing-id", identity.pairingId)
            Toast.makeText(this@MainActivity, "Pairing ID copied — paste it on the iPhone", Toast.LENGTH_SHORT).show()
            true
        }
        root.addView(code, matchWrap())

        val shareCodeButton = Button(this).apply {
            text = "Copy pairing link"
            setOnClickListener {
                copyToClipboard("pairing-link", identity.qrText())
                Toast.makeText(this@MainActivity, "Pairing link copied — paste it on the iPhone", Toast.LENGTH_LONG).show()
            }
        }
        root.addView(shareCodeButton, matchWrap())

        val refreshButton = Button(this).apply {
            text = "Create a new pairing code"
            setOnClickListener {
                identity = BridgeProtocol.loadOrCreateIdentity(this@MainActivity, replace = true)
                renderQr(identity.qrText())
                Toast.makeText(this@MainActivity, "Show this new code to the iPhone", Toast.LENGTH_SHORT).show()
            }
        }
        root.addView(refreshButton, matchWrap())

        roleButton = Button(this).apply {
            setOnClickListener { requestSmsRole() }
        }
        root.addView(roleButton, matchWrap())

        val privacy = TextView(this).apply {
            text = "Messages, contacts and call history sync only after approval on the iPhone. Data moves directly between your phones and is encrypted in transit. No account or relay server is used."
            textSize = 13f
            setTextColor(Color.rgb(93, 106, 123))
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(18), dp(8), dp(12))
        }
        root.addView(privacy, matchWrap())

        val limitation = TextView(this).apply {
            text = "Call audio is relayed to the iPhone over the same encrypted link. Most phones let you hear the caller on the iPhone; putting your voice into the call depends on the phone — the app checks this and tells you which one it can do."
            textSize = 12f
            setTextColor(Color.rgb(145, 85, 26))
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setBackgroundColor(Color.rgb(255, 243, 224))
        }
        root.addView(limitation, matchWrap())

        val filesTitle = TextView(this).apply {
            text = "Received files"
            textSize = 17f
            setTextColor(Color.rgb(25, 38, 56))
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            setPadding(0, dp(20), 0, dp(6))
        }
        root.addView(filesTitle, matchWrap())

        filesText = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.rgb(93, 106, 123))
            setPadding(0, 0, 0, dp(8))
        }
        root.addView(filesText, matchWrap())
        setContentView(scroll)
    }

    private fun copyToClipboard(label: String, value: String) {
        val clipboard = getSystemService(android.content.ClipboardManager::class.java)
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText(label, value))
    }

    private fun refreshReceivedFiles() {
        val dir = getExternalFilesDir("Received") ?: filesDir
        val files = dir.listFiles()?.sortedByDescending { it.lastModified() } ?: emptyList()
        filesText.text = if (files.isEmpty()) "No files received yet" else files.joinToString("\n") { "${it.name}  (${it.length() / 1024 + 1} KB)" }
    }

    override fun onResume() {
        super.onResume()
        if (::filesText.isInitialized) refreshReceivedFiles()
    }

    private fun renderQr(value: String) {
        try {
            val matrix = QRCodeWriter().encode(value, BarcodeFormat.QR_CODE, 640, 640)
            val pixels = IntArray(matrix.width * matrix.height)
            for (y in 0 until matrix.height) for (x in 0 until matrix.width) {
                pixels[y * matrix.width + x] = if (matrix[x, y]) Color.BLACK else Color.WHITE
            }
            qrImage.setImageBitmap(Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.RGB_565))
        } catch (_: Exception) {
            statusText.text = "Could not create pairing QR code"
        }
    }

    private fun refreshRoleButton() {
        val isDefault = android.provider.Telephony.Sms.getDefaultSmsPackage(this) == packageName
        roleButton.text = if (isDefault) "SMS sync enabled" else "Enable SMS sync on this phone"
        roleButton.isEnabled = !isDefault
    }

    private fun requestSmsRole() {
        val manager = getSystemService(RoleManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && manager.isRoleAvailable(RoleManager.ROLE_SMS)) {
            startActivityForResult(manager.createRequestRoleIntent(RoleManager.ROLE_SMS), smsRoleRequest)
        } else {
            Toast.makeText(this, "SMS roles are not available on this Android version", Toast.LENGTH_LONG).show()
        }
    }

    private fun hasBasePermissions(): Boolean = requiredBasePermissions().all {
        checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
    }

    private fun requiredBasePermissions(): Array<String> {
        val values = mutableListOf(
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.READ_CALL_LOG,
            Manifest.permission.READ_PHONE_STATE,
            Manifest.permission.CALL_PHONE,
            Manifest.permission.ANSWER_PHONE_CALLS,
            Manifest.permission.RECORD_AUDIO
        )
        if (Build.VERSION.SDK_INT >= 31) {
            values.add(Manifest.permission.BLUETOOTH_SCAN)
            values.add(Manifest.permission.BLUETOOTH_CONNECT)
            values.add(Manifest.permission.BLUETOOTH_ADVERTISE)
        }
        if (Build.VERSION.SDK_INT >= 33) values.add(Manifest.permission.POST_NOTIFICATIONS)
        return values.toTypedArray()
    }

    private fun requestBasePermissions() {
        requestPermissions(requiredBasePermissions(), permissionsRequest)
    }

    private fun requestSmsPermissions() {
        val values = arrayOf(Manifest.permission.READ_SMS, Manifest.permission.SEND_SMS, Manifest.permission.RECEIVE_SMS)
        requestPermissions(values, permissionsRequest)
    }

    private fun startBridgeService() {
        if (!hasBasePermissions()) return
        val intent = Intent(this, BridgeService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
    }

    @Deprecated("Deprecated in Android; retained for system role result compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == smsRoleRequest) {
            refreshRoleButton()
            if (android.provider.Telephony.Sms.getDefaultSmsPackage(this) == packageName) requestSmsPermissions()
        }
    }

    @Deprecated("Deprecated in Android; retained for runtime permission result compatibility")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == permissionsRequest) {
            if (hasBasePermissions()) startBridgeService()
            else statusText.text = "Bluetooth and phone permissions are needed for the bridge."
            refreshRoleButton()
        }
    }

    private fun matchWrap() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
