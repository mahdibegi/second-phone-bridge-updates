package com.secondphonebridge.companion

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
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
    private enum class Tab { HOME, SETTINGS }

    private var identity: BridgeProtocol.Identity? = null
    private var identityError: String? = null
    private var selectedTab = Tab.HOME
    private var receiverRegistered = false
    private lateinit var content: LinearLayout
    private lateinit var homeButton: TextView
    private lateinit var settingsButton: TextView
    private lateinit var smsRoleButton: Button
    private lateinit var connectionMessage: String
    private var securelyConnected = false
    private var wifiMessage = ""
    private var wifiConnected = false
    private var wifiFlowActive = false
    private var lastWifiQr: String? = null
    private var wifiQrDialog: AlertDialog? = null
    private var updateState = "idle"
    private var updateMessage = ""
    private var pendingUpdate: UpdateChecker.Candidate? = null
    private var awaitingInstallPermission = false

    private val uiPreferences by lazy { getSharedPreferences("bridge.ui", Context.MODE_PRIVATE) }
    private val wifiPreferences by lazy { getSharedPreferences("bridge.wifi.ui", Context.MODE_PRIVATE) }
    private val statusReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                BridgeService.ACTION_STATUS -> {
                    connectionMessage = intent.getStringExtra("message") ?: getString(R.string.waiting_for_iphone)
                    securelyConnected = intent.getBooleanExtra("connected", false)
                }
                BridgeService.ACTION_WIFI_STATUS -> {
                    wifiMessage = intent.getStringExtra("message") ?: ""
                    wifiConnected = intent.getBooleanExtra("connected", false)
                    val qr = intent.getStringExtra("qrPayload")
                    if (wifiConnected) {
                        wifiFlowActive = false
                        wifiQrDialog?.dismiss()
                        wifiQrDialog = null
                    } else if (wifiFlowActive && !qr.isNullOrBlank()) {
                        showWifiPairingDialog(qr)
                    } else if (wifiFlowActive && listOf("expired", "timed out", "failed", "cancelled", "could not", "invalid", "lost", "closed", "rejected", "not configured", "signaling service").any { wifiMessage.contains(it, ignoreCase = true) }) {
                        wifiFlowActive = false
                        wifiQrDialog?.dismiss()
                        wifiQrDialog = null
                    }
                }
                else -> return
            }
            if (::content.isInitialized) renderContent()
        }
    }

    private val permissionsRequest = 109

    private val darkMode: Boolean
        get() = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES

    private val pageColor get() = if (darkMode) Color.rgb(17, 19, 29) else Color.rgb(246, 247, 251)
    private val surfaceColor get() = if (darkMode) Color.rgb(29, 32, 45) else Color.WHITE
    private val textColor get() = if (darkMode) Color.rgb(245, 246, 250) else Color.rgb(27, 32, 45)
    private val mutedColor get() = if (darkMode) Color.rgb(169, 174, 190) else Color.rgb(105, 112, 128)
    private val lineColor get() = if (darkMode) Color.rgb(55, 59, 75) else Color.rgb(230, 232, 239)
    private val accentColor get() = Color.rgb(105, 78, 235)
    private val successColor get() = if (darkMode) Color.rgb(117, 218, 169) else Color.rgb(28, 144, 101)

    // Guided call-audio setup state: returning from Developer options, and a pending mic grant.
    private var audioSetupResuming = false
    private var audioSetupWaitingPermission = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        updateMessage = getString(R.string.update_idle)
        connectionMessage = uiPreferences.getString("message", getString(R.string.waiting_for_iphone)) ?: getString(R.string.waiting_for_iphone)
        securelyConnected = uiPreferences.getBoolean("connected", false)
        wifiMessage = wifiPreferences.getString("message", getString(R.string.wifi_ready)) ?: getString(R.string.wifi_ready)
        wifiConnected = BridgeService.current?.wifi?.isConnected() == true
        configureSystemBars()
        try {
            identity = BridgeProtocol.loadOrCreateIdentity(this)
        } catch (error: Exception) {
            identityError = error.localizedMessage ?: error.javaClass.simpleName
        }
        buildScreen()
        refreshRoleButton()
        startBridgeService()
        checkForUpdate()
    }

    override fun onStart() {
        super.onStart()
        if (!receiverRegistered) {
            val filter = IntentFilter(BridgeService.ACTION_STATUS).apply { addAction(BridgeService.ACTION_WIFI_STATUS) }
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(statusReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                registerReceiver(statusReceiver, filter)
            }
            receiverRegistered = true
        }
        connectionMessage = uiPreferences.getString("message", connectionMessage) ?: connectionMessage
        securelyConnected = uiPreferences.getBoolean("connected", securelyConnected)
        wifiMessage = wifiPreferences.getString("message", wifiMessage) ?: wifiMessage
        wifiConnected = BridgeService.current?.wifi?.isConnected() == true
        renderContent()
    }

    override fun onStop() {
        if (receiverRegistered) {
            unregisterReceiver(statusReceiver)
            receiverRegistered = false
        }
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        if (::smsRoleButton.isInitialized) refreshRoleButton()
        // Returning from Developer options: continue the guided audio setup where it left off.
        if (audioSetupResuming) {
            audioSetupResuming = false
            if (wirelessDebuggingEnabled()) {
                window.decorView.post { if (hasMicrophoneAccess()) showAudioSetupStep3() else showAudioSetupStep2() }
            }
        }
        // Returning from the "Install unknown apps" screen: continue the update the user asked for.
        if (awaitingInstallPermission) {
            if (UpdateChecker.requestInstallPermission(this)) {
                awaitingInstallPermission = false
                installPendingUpdate()
            }
        }
        if (::content.isInitialized) renderContent()
    }

    private fun configureSystemBars() {
        window.statusBarColor = pageColor
        window.navigationBarColor = pageColor
        window.decorView.systemUiVisibility = if (darkMode) 0 else
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
    }

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(pageColor)
        }
        root.addView(buildHeader(), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val scroll = ScrollView(this).apply {
            clipToPadding = false
            isFillViewport = true
        }
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(20))
        }
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(buildBottomBar(), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setContentView(root)
        renderContent()
    }

    private fun buildHeader(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(12))
        }
        val mark = TextView(this).apply {
            text = "⌁"
            textSize = 28f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = rounded(accentColor, dp(18))
        }
        row.addView(mark, LinearLayout.LayoutParams(dp(48), dp(48)))
        val titles = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
        }
        titles.addView(label(getString(R.string.app_name), 18f, textColor, true))
        titles.addView(label(getString(R.string.app_subtitle), 12f, mutedColor))
        row.addView(titles, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val help = TextView(this).apply {
            text = "?"
            textSize = 18f
            gravity = Gravity.CENTER
            setTextColor(accentColor)
            background = rounded(surfaceColor, dp(24), lineColor)
            contentDescription = getString(R.string.help)
            setOnClickListener { showHelp() }
        }
        row.addView(help, LinearLayout.LayoutParams(dp(42), dp(42)))
        return row
    }

    private fun buildBottomBar(): View {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(16))
            background = rounded(surfaceColor, dp(28), lineColor)
        }
        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(if (darkMode) Color.rgb(23, 25, 36) else Color.rgb(243, 243, 249), dp(24))
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        homeButton = navItem(R.string.home, "⌂") { selectedTab = Tab.HOME; renderContent() }
        settingsButton = navItem(R.string.settings, "⚙") { selectedTab = Tab.SETTINGS; renderContent() }
        nav.addView(homeButton, LinearLayout.LayoutParams(0, dp(48), 1f))
        nav.addView(settingsButton, LinearLayout.LayoutParams(0, dp(48), 1f))
        bar.addView(nav, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val qr = TextView(this).apply {
            text = "▦"
            textSize = 24f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = rounded(accentColor, dp(30))
            contentDescription = getString(R.string.wifi_show_qr)
            setOnClickListener { showWifiPairing() }
        }
        val qrParams = LinearLayout.LayoutParams(dp(54), dp(54)).apply { marginStart = dp(12) }
        bar.addView(qr, qrParams)
        return bar
    }

    private fun navItem(title: Int, glyph: String, action: () -> Unit) = TextView(this).apply {
        text = "$glyph  ${getString(title)}"
        textSize = 13f
        gravity = Gravity.CENTER
        setTypeface(null, Typeface.BOLD)
        setTextColor(mutedColor)
        setOnClickListener { action() }
    }

    private fun renderContent() {
        if (!::content.isInitialized) return
        content.removeAllViews()
        if (selectedTab == Tab.HOME) renderHome() else renderSettings()
        val selectedColor = if (darkMode) Color.rgb(223, 216, 255) else accentColor
        val idleColor = mutedColor
        homeButton.setTextColor(if (selectedTab == Tab.HOME) selectedColor else idleColor)
        settingsButton.setTextColor(if (selectedTab == Tab.SETTINGS) selectedColor else idleColor)
        homeButton.background = if (selectedTab == Tab.HOME) rounded(if (darkMode) Color.rgb(62, 53, 105) else Color.rgb(231, 226, 255), dp(20)) else null
        settingsButton.background = if (selectedTab == Tab.SETTINGS) rounded(if (darkMode) Color.rgb(62, 53, 105) else Color.rgb(231, 226, 255), dp(20)) else null
    }

    private fun renderHome() {
        content.addView(wifiConnectionCard())
        addGap(content, 12)
        content.addView(connectionCard())
        addGap(content, 16)
        val tiles = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        tiles.addView(featureTile(
            getString(R.string.calls),
            if (hasPermission(Manifest.permission.READ_CALL_LOG)) getString(R.string.active) else getString(R.string.setup_needed),
            "↗",
            hasPermission(Manifest.permission.READ_CALL_LOG)
        ) { selectedTab = Tab.SETTINGS; renderContent() }, LinearLayout.LayoutParams(0, dp(118), 1f))
        tiles.addView(View(this), LinearLayout.LayoutParams(dp(12), 1))
        tiles.addView(featureTile(
            getString(R.string.text_messages),
            if (isSmsReady()) getString(R.string.active) else getString(R.string.setup_needed),
            "▤",
            isSmsReady()
        ) { selectedTab = Tab.SETTINGS; renderContent() }, LinearLayout.LayoutParams(0, dp(118), 1f))
        content.addView(tiles)
        addGap(content, 12)
        content.addView(callAudioCard())
        content.addView(uplinkTestCard())
        content.addView(audioSetupCard())
        addGap(content, 14)
        content.addView(privacyCard())
        val recentFiles = receivedFiles().take(4)
        if (recentFiles.isNotEmpty()) {
            addGap(content, 14)
            content.addView(receivedFilesCard(recentFiles))
        }
    }

    private fun connectionCard(): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(18))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(92, 66, 220), Color.rgb(126, 91, 245))
            ).apply { cornerRadius = dp(26).toFloat() }
        }
        card.addView(label(getString(R.string.legacy_bluetooth_title), 12f, Color.rgb(226, 220, 255), true))
        addGap(card, 10)
        val devices = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        devices.addView(whitePill(getString(R.string.android_this_phone)))
        val link = label("  ··· ᛒ ···  ", 14f, Color.rgb(226, 220, 255), true).apply { gravity = Gravity.CENTER }
        devices.addView(link, LinearLayout.LayoutParams(0, dp(38), 1f))
        devices.addView(whitePill(getString(R.string.iphone)))
        card.addView(devices)
        addGap(card, 18)

        val heading = when {
            securelyConnected -> getString(R.string.connected_to_iphone)
            connectionMessage.contains("securing", ignoreCase = true) || connectionMessage.contains("connected", ignoreCase = true) && !connectionMessage.contains("disconnected", ignoreCase = true) -> getString(R.string.securing_connection)
            identityError != null -> getString(R.string.pairing_unavailable)
            !hasBasePermissions() -> getString(R.string.setup_required_title)
            connectionMessage.contains("failed", ignoreCase = true) || connectionMessage.contains("unavailable", ignoreCase = true) || connectionMessage.contains("could not", ignoreCase = true) -> getString(R.string.not_connected)
            else -> getString(R.string.ready_to_pair)
        }
        card.addView(label(heading, 22f, Color.WHITE, true))
        addGap(card, 6)
        val body = when {
            securelyConnected -> getString(R.string.connected_description)
            identityError != null -> getString(R.string.key_error_detail, identityError)
            !hasBasePermissions() -> getString(R.string.permissions_needed)
            connectionMessage.contains("failed", ignoreCase = true) || connectionMessage.contains("unavailable", ignoreCase = true) || connectionMessage.contains("could not", ignoreCase = true) || connectionMessage.contains("disconnected", ignoreCase = true) -> connectionMessage
            else -> getString(R.string.ready_description)
        }
        card.addView(label(body, 14f, Color.rgb(238, 235, 255)))
        addGap(card, 14)
        val badgeText = when {
            securelyConnected -> "▣  ${getString(R.string.encrypted)}"
            hasBasePermissions() -> "ᛒ  ${getString(R.string.bluetooth_ready)}"
            else -> getString(R.string.permissions_needed)
        }
        val badge = TextView(this).apply {
            text = badgeText
            textSize = 12f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(13), dp(8), dp(13), dp(8))
            background = rounded(Color.argb(42, 255, 255, 255), dp(20))
        }
        card.addView(badge, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addGap(card, 14)
        val button = Button(this).apply {
            text = when {
                identityError != null -> getString(R.string.retry)
                !hasBasePermissions() -> getString(R.string.continue_setup)
                securelyConnected -> getString(R.string.show_pairing_qr)
                else -> getString(R.string.pair_iphone)
            }
            textSize = 14f
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = rounded(Color.argb(45, 255, 255, 255), dp(18))
            setOnClickListener {
                when {
                    identity == null -> retryIdentity()
                    !hasBasePermissions() -> requestBasePermissions()
                    else -> showPairingDialog()
                }
            }
        }
        card.addView(button, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))
        return card
    }

    private fun wifiConnectionCard(): View {
        val paired = getSharedPreferences("bridge.wifi", Context.MODE_PRIVATE).getString("clientKey", null) != null
        val clientName = getSharedPreferences("bridge.wifi", Context.MODE_PRIVATE).getString("clientName", null).orEmpty()
        val card = sectionCard(
            getString(R.string.wifi_title),
            getString(R.string.wifi_description)
        )
        card.addView(label(
            if (wifiConnected) getString(R.string.wifi_connected) else wifiMessage.ifBlank { getString(R.string.wifi_ready) },
            13f,
            if (wifiConnected) successColor else mutedColor,
            true
        ))
        if (paired && !wifiConnected) {
            addGap(card, 4)
            card.addView(label(getString(R.string.wifi_paired_device, clientName.ifBlank { getString(R.string.iphone) }), 12f, mutedColor))
        }
        addGap(card, 10)
        card.addView(actionButton(
            if (wifiConnected) getString(R.string.wifi_disconnect) else getString(R.string.wifi_show_qr),
            primary = !wifiConnected
        ) {
            if (wifiConnected) disconnectWifi() else showWifiPairing()
        })
        addGap(card, 7)
        val pairingPending = BridgeService.current?.wifi?.hasPendingPairing() == true
        if (pairingPending) {
            addGap(card, 7)
            card.addView(actionButton(getString(R.string.wifi_show_qr_again), primary = false) {
                val current = lastWifiQr
                if (current.isNullOrBlank()) showWifiPairing() else {
                    wifiFlowActive = true
                    showWifiPairingDialog(current)
                }
            })
        }
        if (paired) {
            addGap(card, 7)
            card.addView(actionButton(getString(R.string.wifi_forget), primary = false) { confirmForgetWifiClient() })
        }
        return card
    }

    private fun showWifiPairing() {
        if (identity == null) {
            AlertDialog.Builder(this)
                .setTitle(R.string.pairing_unavailable)
                .setMessage(getString(R.string.key_error_detail, identityError ?: getString(R.string.unknown_error)))
                .setPositiveButton(R.string.retry) { _, _ -> retryIdentity() }
                .setNegativeButton(R.string.cancel, null)
                .show()
            return
        }
        wifiFlowActive = true
        try {
            val intent = Intent(this, BridgeService::class.java).setAction(BridgeService.ACTION_WIFI_START_PAIRING)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
        } catch (error: Exception) {
            wifiFlowActive = false
            Toast.makeText(this, error.localizedMessage ?: getString(R.string.wifi_pairing_failed), Toast.LENGTH_LONG).show()
        }
    }

    private fun showWifiPairingDialog(qr: String) {
        lastWifiQr = qr
        val bitmap = createQr(qr, 840)
        if (bitmap == null) {
            wifiFlowActive = false
            Toast.makeText(this, R.string.wifi_qr_failed, Toast.LENGTH_LONG).show()
            return
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(16), dp(8), dp(16), dp(4))
        }
        panel.addView(label(getString(R.string.wifi_pairing_instructions), 13f, mutedColor).apply { gravity = Gravity.CENTER })
        addGap(panel, 12)
        panel.addView(ImageView(this).apply {
            contentDescription = getString(R.string.secure_pairing_qr)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = rounded(Color.WHITE, dp(18))
            setImageBitmap(bitmap)
        }, LinearLayout.LayoutParams(dp(260), dp(260)))
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.wifi_pairing_qr_title)
            .setView(panel)
            .setPositiveButton(R.string.done, null)
            .setNegativeButton(R.string.wifi_cancel_pairing) { _, _ -> cancelWifiPairing() }
            .create()
        dialog.setOnCancelListener { cancelWifiPairing() }
        dialog.setOnDismissListener { if (wifiQrDialog === dialog) wifiQrDialog = null }
        wifiQrDialog?.dismiss()
        wifiQrDialog = dialog
        dialog.show()
    }

    private fun cancelWifiPairing() {
        wifiFlowActive = false
        wifiQrDialog?.dismiss()
        wifiQrDialog = null
        try {
            startService(Intent(this, BridgeService::class.java).setAction(BridgeService.ACTION_WIFI_CANCEL_PAIRING))
        } catch (_: Exception) { }
    }

    private fun disconnectWifi() {
        wifiFlowActive = false
        wifiQrDialog?.dismiss()
        wifiQrDialog = null
        startService(Intent(this, BridgeService::class.java).setAction(BridgeService.ACTION_WIFI_DISCONNECT))
    }

    private fun confirmForgetWifiClient() {
        AlertDialog.Builder(this)
            .setTitle(R.string.wifi_forget_title)
            .setMessage(R.string.wifi_forget_body)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.wifi_forget) { _, _ ->
                wifiFlowActive = false
                wifiQrDialog?.dismiss()
                wifiQrDialog = null
                startService(Intent(this, BridgeService::class.java).setAction(BridgeService.ACTION_WIFI_FORGET))
            }
            .show()
    }

    private fun whitePill(text: String) = TextView(this).apply {
        this.text = text
        textSize = 11f
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        setPadding(dp(10), dp(7), dp(10), dp(7))
        background = rounded(Color.argb(35, 255, 255, 255), dp(20))
    }

    private fun featureTile(title: String, state: String, glyph: String, active: Boolean, action: () -> Unit): View {
        val tile = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = rounded(surfaceColor, dp(22), lineColor)
            setOnClickListener { action() }
        }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val icon = TextView(this).apply {
            text = glyph
            textSize = 19f
            gravity = Gravity.CENTER
            setTextColor(if (active) accentColor else mutedColor)
            background = rounded(if (active) if (darkMode) Color.rgb(57, 48, 91) else Color.rgb(240, 236, 255) else if (darkMode) Color.rgb(47, 49, 59) else Color.rgb(241, 242, 246), dp(20))
        }
        row.addView(icon, LinearLayout.LayoutParams(dp(40), dp(40)))
        val dot = label("●", 10f, if (active) successColor else mutedColor, true).apply { gravity = Gravity.CENTER }
        val statusRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        statusRow.addView(dot)
        statusRow.addView(label("  $state", 11f, if (active) successColor else mutedColor))
        tile.addView(row)
        addGap(tile, 8)
        tile.addView(label(title, 15f, textColor, true))
        addGap(tile, 2)
        tile.addView(statusRow)
        return tile
    }

    private fun callAudioCard(): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = rounded(surfaceColor, dp(22), lineColor)
            setOnClickListener { checkCallAudio() }
        }
        val icon = TextView(this).apply {
            text = "ᛒ"
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(accentColor)
            background = rounded(if (darkMode) Color.rgb(57, 48, 91) else Color.rgb(240, 236, 255), dp(24))
        }
        card.addView(icon, LinearLayout.LayoutParams(dp(48), dp(48)))
        val labels = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0) }
        labels.addView(label(getString(R.string.call_audio), 15f, textColor, true))
        val summary = uiPreferences.getString("audioSummary", getString(R.string.tap_to_check_audio)) ?: getString(R.string.tap_to_check_audio)
        labels.addView(label(summary, 12f, mutedColor))
        card.addView(labels, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(label("›", 24f, mutedColor))
        return card
    }

    private fun privacyCard(): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = rounded(if (darkMode) Color.rgb(25, 30, 39) else Color.rgb(239, 244, 250), dp(20))
        }
        card.addView(label("▣", 20f, accentColor, true))
        val copy = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0) }
        copy.addView(label(getString(R.string.direct_encrypted), 14f, textColor, true))
        copy.addView(label(getString(R.string.privacy_summary), 12f, mutedColor))
        card.addView(copy)
        return card
    }

    private fun receivedFilesCard(files: List<java.io.File>): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(15), dp(16), dp(12))
            background = rounded(surfaceColor, dp(22), lineColor)
        }
        card.addView(label(getString(R.string.received_files), 15f, textColor, true))
        addGap(card, 8)
        files.forEachIndexed { index, file ->
            card.addView(label("▣  ${file.name}  ·  ${getString(R.string.file_kb, (file.length() / 1024).coerceAtLeast(1))}", 12f, mutedColor))
            if (index != files.lastIndex) addGap(card, 5)
        }
        return card
    }

    private fun checkForUpdate() {
        updateState = "checking"
        updateMessage = getString(R.string.update_checking)
        renderContent()
        UpdateChecker.check(this) { result ->
            runOnUiThread {
                when (result) {
                    is UpdateChecker.Result.UpToDate -> {
                        updateState = "idle"
                        updateMessage = getString(R.string.update_up_to_date)
                        pendingUpdate = null
                    }
                    is UpdateChecker.Result.UpdateAvailable -> {
                        updateState = "available"
                        updateMessage = getString(R.string.update_available)
                        pendingUpdate = result.candidate
                    }
                    is UpdateChecker.Result.Failed -> {
                        updateState = "error"
                        updateMessage = "${getString(R.string.update_failed)}: ${result.detail}"
                        pendingUpdate = null
                    }
                    else -> Unit
                }
                renderContent()
            }
        }
    }

    private fun installPendingUpdate() {
        val candidate = pendingUpdate ?: run {
            checkForUpdate()
            return
        }
        if (!UpdateChecker.requestInstallPermission(this)) {
            awaitingInstallPermission = true
            UpdateChecker.openInstallPermissionSettings(this)
            return
        }
        awaitingInstallPermission = false
        updateState = "downloading"
        updateMessage = getString(R.string.update_downloading)
        renderContent()
        UpdateChecker.downloadAndInstall(this, candidate, onProgress = { progress ->
            runOnUiThread {
                updateMessage = getString(R.string.update_downloading_percent, progress)
                renderContent()
            }
        }, onResult = { result ->
            runOnUiThread {
                when (result) {
                    is UpdateChecker.Result.Downloaded -> {
                        updateState = "ready"
                        updateMessage = getString(R.string.update_downloaded)
                        UpdateChecker.rememberSeen(this@MainActivity, candidate)
                    }
                    is UpdateChecker.Result.Failed -> {
                        updateState = "error"
                        updateMessage = "${getString(R.string.update_failed)}: ${result.detail}"
                    }
                    else -> {
                        updateState = "idle"
                        updateMessage = getString(R.string.update_up_to_date)
                        UpdateChecker.rememberSeen(this@MainActivity, candidate)
                    }
                }
                pendingUpdate = null
                renderContent()
            }
        })
    }

    private fun renderSettings() {
        content.addView(label(getString(R.string.settings), 24f, textColor, true))
        addGap(content, 14)
        val permissions = sectionCard(getString(R.string.permissions_title), getString(R.string.permissions_body))
        val permissionState = if (hasBasePermissions()) getString(R.string.all_permissions_granted) else getString(R.string.permissions_needed)
        permissions.addView(label(permissionState, 13f, if (hasBasePermissions()) successColor else accentColor, true))
        addGap(permissions, 10)
        permissions.addView(actionButton(
            if (hasBasePermissions()) getString(R.string.review_permissions) else getString(R.string.continue_setup),
            primary = true
        ) {
            if (hasBasePermissions()) {
                startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = android.net.Uri.parse("package:$packageName")
                })
            } else {
                requestBasePermissions()
            }
        })
        content.addView(permissions)
        addGap(content, 12)

        val calls = sectionCard(getString(R.string.call_controls_title), getString(R.string.call_controls_body))
        val callAccess = hasCallControlPermissions()
        calls.addView(label(
            if (callAccess) getString(R.string.call_controls_enabled) else getString(R.string.call_controls_optional),
            13f,
            if (callAccess) successColor else mutedColor,
            true
        ))
        addGap(calls, 10)
        calls.addView(actionButton(
            if (callAccess) getString(R.string.call_controls_enabled) else getString(R.string.enable_call_controls),
            primary = !callAccess
        ) { requestCallControlPermissions() })
        calls.getChildAt(calls.childCount - 1).isEnabled = !callAccess
        content.addView(calls)
        addGap(content, 12)

        val sms = sectionCard(getString(R.string.sms_setup_title), getString(R.string.sms_setup_body))
        smsRoleButton = actionButton(
            if (isSmsReady()) getString(R.string.sms_enabled) else getString(R.string.enable_sms),
            primary = !isSmsReady()
        ) { requestSmsPermissions() }
        smsRoleButton.isEnabled = !isSmsReady()
        sms.addView(smsRoleButton)
        content.addView(sms)
        addGap(content, 12)

        val pairing = sectionCard(getString(R.string.pairing_and_device), getString(R.string.pairing_settings_body))
        pairing.addView(actionButton(getString(R.string.show_pairing_qr)) { showPairingDialog() })
        addGap(pairing, 8)
        pairing.addView(actionButton(getString(R.string.create_new_pairing_code)) { confirmNewPairingCode() })
        content.addView(pairing)
        addGap(content, 12)

        renderSyncSettings()
        addGap(content, 12)

        val received = receivedFiles()
        val filesCard = sectionCard(getString(R.string.received_files), if (received.isEmpty()) getString(R.string.no_received_files) else getString(R.string.received_files_saved_here))
        if (received.isNotEmpty()) {
            received.take(20).forEach { file ->
                filesCard.addView(label("▣  ${file.name}  ·  ${getString(R.string.file_kb, (file.length() / 1024).coerceAtLeast(1))}", 13f, textColor))
                addGap(filesCard, 7)
            }
        }
        content.addView(filesCard)
        addGap(content, 12)

        content.addView(updateCard())
        addGap(content, 12)

        val about = sectionCard(getString(R.string.about_bridge), getString(R.string.about_bridge_body))
        about.addView(actionButton(getString(R.string.help)) { showHelp() })
        content.addView(about)
    }

    /** The mirror section: default SIM for replies, event toggles, and silent contacts. */
    private fun renderSyncSettings() {
        val card = sectionCard(getString(R.string.sync_section_title), getString(R.string.sync_section_body))

        val defaultSim = SyncSettings.defaultSim(this)
        card.addView(actionButton(
            if (defaultSim.isBlank()) getString(R.string.sync_default_sim_none)
            else {
                val name = activeSimName(defaultSim)
                getString(R.string.sync_default_sim_chosen, name ?: ("SIM $defaultSim"))
            }
        ) { chooseDefaultSim() })
        addGap(card, 10)

        listOf(
            R.string.sync_toggle_sms to { enabled: Boolean -> SyncSettings.setSyncSms(this, enabled) },
            R.string.sync_toggle_calls to { enabled: Boolean -> SyncSettings.setSyncCalls(this, enabled) },
            R.string.sync_toggle_contacts to { enabled: Boolean -> SyncSettings.setSyncContacts(this, enabled) }
        ).forEach { (titleRes, setter) ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(4), 0, dp(4))
            }
            row.addView(label(getString(titleRes), 14f, textColor), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val toggle = android.widget.Switch(this).apply {
                isChecked = when (titleRes) {
                    R.string.sync_toggle_sms -> SyncSettings.syncSms(this@MainActivity)
                    R.string.sync_toggle_calls -> SyncSettings.syncCalls(this@MainActivity)
                    else -> SyncSettings.syncContacts(this@MainActivity)
                }
                setOnCheckedChangeListener { _, checked -> setter(checked); renderContent() }
            }
            row.addView(toggle)
            card.addView(row)
        }
        addGap(card, 10)

        val silent = SyncSettings.silentContacts(this)
        card.addView(label(
            getString(R.string.sync_silent_title) + "  ·  " + silent.size,
            13f, textColor, true
        ))
        addGap(card, 4)
        card.addView(label(
            if (silent.isEmpty()) getString(R.string.sync_silent_empty) else silent.joinToString("، "),
            12f, mutedColor
        ))
        addGap(card, 8)
        card.addView(actionButton(getString(R.string.sync_silent_manage)) { manageSilentContacts() })
        content.addView(card)
    }

    private fun activeSimName(subscriptionId: String): String? = try {
        val manager = getSystemService(android.telephony.SubscriptionManager::class.java) ?: return null
        if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) null
        else manager.activeSubscriptionInfoList.orEmpty()
            .firstOrNull { it.subscriptionId.toString() == subscriptionId }
            ?.displayName?.toString()?.takeIf { it.isNotBlank() }
    } catch (_: Exception) {
        null
    }

    private fun chooseDefaultSim() {
        val subscriptions = try {
            val manager = getSystemService(android.telephony.SubscriptionManager::class.java)
            if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) emptyList()
            else manager?.activeSubscriptionInfoList.orEmpty()
        } catch (_: Exception) {
            emptyList()
        }
        val options = mutableListOf(getString(R.string.sync_default_sim_none))
        val ids = mutableListOf("")
        subscriptions.forEach { info ->
            options.add(info.displayName?.toString()?.takeIf { it.isNotBlank() } ?: ("SIM ${info.simSlotIndex + 1}"))
            ids.add(info.subscriptionId.toString())
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.sync_default_sim)
            .setItems(options.toTypedArray()) { _, which ->
                SyncSettings.setDefaultSim(this, ids[which])
                renderContent()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun manageSilentContacts() {
        val silent = SyncSettings.silentContacts(this).toList()
        val options = mutableListOf(getString(R.string.sync_silent_add))
        silent.forEach { options.add(it) }
        AlertDialog.Builder(this)
            .setTitle(R.string.sync_silent_title)
            .setItems(options.toTypedArray()) { _, which ->
                if (which == 0) {
                    addSilentContactDialog()
                } else {
                    SyncSettings.setSilent(this, silent[which - 1], silent = false)
                    renderContent()
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun addSilentContactDialog() {
        val input = android.widget.EditText(this).apply {
            hint = getString(R.string.sync_silent_input_hint)
            inputType = android.text.InputType.TYPE_CLASS_PHONE
            setSingleLine(true)
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.sync_silent_add)
            .setView(input)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.sync_silent_add) { _, _ ->
                SyncSettings.setSilent(this, input.text.toString(), silent = true)
                renderContent()
            }
            .show()
    }

    private fun updateCard(): LinearLayout {        val card = sectionCard(
            getString(R.string.update_title),
            getString(R.string.update_summary)
        )
        card.addView(label(updateMessage, 13f, when {
            updateState == "available" || updateState == "ready" -> successColor
            updateState == "error" -> accentColor
            else -> mutedColor
        }, true))
        addGap(card, 10)
        val button = actionButton(
            when {
                updateState == "available" -> getString(R.string.update_download)
                updateState == "downloading" || updateState == "checking" -> getString(R.string.update_checking)
                else -> getString(R.string.update_check)
            },
            primary = updateState == "available"
        ) {
            when (updateState) {
                "available" -> installPendingUpdate()
                else -> checkForUpdate()
            }
        }
        button.isEnabled = updateState != "downloading" && updateState != "checking"
        card.addView(button)
        if (updateState == "available" && !UpdateChecker.requestInstallPermission(this)) {
            addGap(card, 8)
            card.addView(actionButton(getString(R.string.update_permission), primary = false) {
                UpdateChecker.openInstallPermissionSettings(this)
            })
        }
        return card
    }

    private fun sectionCard(title: String, body: String): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = rounded(surfaceColor, dp(22), lineColor)
        }
        card.addView(label(title, 15f, textColor, true))
        addGap(card, 5)
        card.addView(label(body, 12f, mutedColor))
        addGap(card, 12)
        return card
    }

    /** Card that runs the device-level uplink tone test; no root or privileged install needed. */
    private fun uplinkTestCard(): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = rounded(surfaceColor, dp(22), lineColor)
            setOnClickListener { startUplinkTest() }
        }
        val icon = TextView(this).apply {
            text = "🎙"
            textSize = 20f
            gravity = Gravity.CENTER
            setTextColor(accentColor)
            background = rounded(if (darkMode) Color.rgb(57, 48, 91) else Color.rgb(240, 236, 255), dp(24))
        }
        card.addView(icon, LinearLayout.LayoutParams(dp(48), dp(48)))
        val labels = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0) }
        labels.addView(label(getString(R.string.audio_uplink_title), 15f, textColor, true))
        val service = BridgeService.current
        val summary = service?.bridge?.audioSummary() ?: getString(R.string.audio_uplink_unverified)
        labels.addView(label(summary, 12f, mutedColor))
        card.addView(labels, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(label("›", 24f, mutedColor))
        return card
    }

    private fun startUplinkTest() {
        val service = BridgeService.current
        if (service == null) {
            AlertDialog.Builder(this)
                .setTitle(R.string.audio_uplink_title)
                .setMessage(R.string.audio_check_needs_bridge)
                .setPositiveButton(R.string.ok, null)
                .show()
            return
        }
        Toast.makeText(this, R.string.audio_uplink_testing, Toast.LENGTH_SHORT).show()
        service.bridge.startUplinkTest { played ->
            runOnUiThread {
                if (!played) {
                    AlertDialog.Builder(this)
                        .setTitle(R.string.audio_uplink_title)
                        .setMessage(R.string.audio_uplink_needs_call)
                        .setPositiveButton(R.string.ok, null)
                        .show()
                    return@runOnUiThread
                }
                AlertDialog.Builder(this)
                    .setTitle(R.string.audio_uplink_title)
                    .setMessage(R.string.audio_uplink_question)
                    .setPositiveButton(R.string.audio_uplink_heard) { _, _ -> recordUplinkResult(confirmed = true) }
                    .setNegativeButton(R.string.audio_uplink_not_heard) { _, _ -> recordUplinkResult(confirmed = false) }
                    .setCancelable(false)
                    .show()
            }
        }
    }

    private fun recordUplinkResult(confirmed: Boolean) {
        val service = BridgeService.current ?: return
        service.bridge.recordUplinkResult(confirmed)
        uiPreferences.edit().putString("audioSummary", service.bridge.audioSummary()).apply()
        renderContent()
        Toast.makeText(
            this,
            if (confirmed) R.string.audio_uplink_confirmed else R.string.audio_uplink_rejected,
            Toast.LENGTH_LONG
        ).show()
    }

    /** Card that starts the guided call-audio setup: wireless debugging, mic, path test. */
    private fun audioSetupCard(): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = rounded(surfaceColor, dp(22), lineColor)
            setOnClickListener { startAudioSetup() }
        }
        val icon = TextView(this).apply {
            text = "🧭"
            textSize = 20f
            gravity = Gravity.CENTER
            setTextColor(accentColor)
            background = rounded(if (darkMode) Color.rgb(57, 48, 91) else Color.rgb(240, 236, 255), dp(24))
        }
        card.addView(icon, LinearLayout.LayoutParams(dp(48), dp(48)))
        val labels = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0) }
        labels.addView(label(getString(R.string.audio_setup_title), 15f, textColor, true))
        labels.addView(label(audioSetupStatus(), 12f, mutedColor))
        card.addView(labels, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(label("›", 24f, mutedColor))
        return card
    }

    private fun startAudioSetup() {
        when {
            !wirelessDebuggingEnabled() -> showAudioSetupStep1()
            !hasMicrophoneAccess() -> showAudioSetupStep2()
            else -> showAudioSetupStep3()
        }
    }

    private fun audioSetupStatus(): String = when {
        !hasMicrophoneAccess() -> getString(R.string.audio_setup_step2_title)
        !wirelessDebuggingEnabled() -> getString(R.string.audio_setup_step1_title)
        else -> getString(R.string.audio_setup_step3_title)
    }

    private fun wirelessDebuggingEnabled(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        return try {
            android.provider.Settings.Global.getInt(contentResolver, "adb_wifi_enabled", 0) == 1
        } catch (_: Exception) {
            false
        }
    }

    private fun hasMicrophoneAccess(): Boolean =
        checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun showAudioSetupStep1() {
        val state = if (wirelessDebuggingEnabled()) R.string.audio_setup_step1_on else R.string.audio_setup_step1_off
        val address = CallAudioWifiServer.wifiAddress()?.hostAddress
        val message = getString(state) +
            (address?.let { "\n\n" + getString(R.string.audio_setup_address, it) } ?: "")
        AlertDialog.Builder(this)
            .setTitle(R.string.audio_setup_step1_title)
            .setMessage(message)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(
                if (wirelessDebuggingEnabled()) R.string.continue_button else R.string.audio_setup_open_dev
            ) { _, _ ->
                if (wirelessDebuggingEnabled()) {
                    showAudioSetupStep2()
                } else {
                    audioSetupResuming = true
                    try {
                        startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
                    } catch (_: Exception) {
                        audioSetupResuming = false
                    }
                }
            }
            .show()
    }

    private fun showAudioSetupStep2() {
        if (hasMicrophoneAccess()) {
            showAudioSetupStep3()
            return
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.audio_setup_step2_title)
            .setMessage(R.string.audio_setup_step2_body)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.continue_button) { _, _ ->
                audioSetupWaitingPermission = true
                requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), permissionsRequest)
            }
            .show()
    }

    private fun showAudioSetupStep3() {
        val service = BridgeService.current
        if (service == null) {
            AlertDialog.Builder(this)
                .setTitle(R.string.audio_setup_step3_title)
                .setMessage(R.string.audio_check_needs_bridge)
                .setPositiveButton(R.string.ok, null)
                .show()
            return
        }
        Toast.makeText(this, R.string.checking_audio, Toast.LENGTH_SHORT).show()
        service.bridge.checkCallAudio { summary ->
            runOnUiThread {
                uiPreferences.edit().putString("audioSummary", summary).apply()
                renderContent()
                AlertDialog.Builder(this)
                    .setTitle(R.string.audio_setup_step3_title)
                    .setMessage(
                        summary + "\n\n" + if (service.bridge.callerAudioAvailable()) {
                            getString(R.string.audio_setup_success)
                        } else {
                            getString(R.string.audio_setup_privileged)
                        }
                    )
                    .setPositiveButton(R.string.ok, null)
                    .show()
            }
        }
    }

    private fun checkCallAudio() {
        val service = BridgeService.current
        if (service == null) {
            AlertDialog.Builder(this)
                .setTitle(R.string.call_audio)
                .setMessage(R.string.audio_check_needs_bridge)
                .setPositiveButton(R.string.ok, null)
                .show()
            return
        }
        if (!service.bridge.hasActiveCall()) {
            AlertDialog.Builder(this)
                .setTitle(R.string.call_audio)
                .setMessage(R.string.audio_check_needs_call)
                .setPositiveButton(R.string.ok, null)
                .show()
            return
        }
        Toast.makeText(this, R.string.checking_audio, Toast.LENGTH_SHORT).show()
        service.bridge.checkCallAudio { summary ->
            runOnUiThread {
                uiPreferences.edit().putString("audioSummary", summary).apply()
                renderContent()
                AlertDialog.Builder(this)
                    .setTitle(R.string.call_audio)
                    .setMessage(summary)
                    .setPositiveButton(R.string.ok, null)
                    .show()
            }
        }
    }

    private fun showPairingDialog() {
        val current = identity
        if (current == null) {
            AlertDialog.Builder(this)
                .setTitle(R.string.pairing_unavailable)
                .setMessage(getString(R.string.key_error_detail, identityError ?: getString(R.string.unknown_error)))
                .setPositiveButton(R.string.retry) { _, _ -> retryIdentity() }
                .setNegativeButton(R.string.cancel, null)
                .show()
            return
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(12), dp(20), dp(4))
        }
        panel.addView(label(getString(R.string.pairing_dialog_body), 13f, mutedColor).apply { gravity = Gravity.CENTER })
        addGap(panel, 10)
        val qrView = ImageView(this).apply {
            contentDescription = getString(R.string.secure_pairing_qr)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = rounded(Color.WHITE, dp(18))
            setImageBitmap(createQr(current.qrText(), 640))
        }
        panel.addView(qrView, LinearLayout.LayoutParams(dp(240), dp(240)))
        addGap(panel, 10)
        val pairingId = label(getString(R.string.pairing_id, current.pairingId.uppercase()), 12f, mutedColor).apply {
            gravity = Gravity.CENTER
            setTextIsSelectable(true)
            setOnLongClickListener {
                copyToClipboard("pairing-id", current.pairingId)
                Toast.makeText(this@MainActivity, R.string.pairing_id_copied, Toast.LENGTH_SHORT).show()
                true
            }
        }
        panel.addView(pairingId)
        addGap(panel, 8)
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.pair_your_iphone)
            .setView(panel)
            .setPositiveButton(R.string.copy_pairing_link, null)
            .setNegativeButton(R.string.done, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                copyToClipboard("pairing-link", current.qrText())
                Toast.makeText(this, R.string.pairing_link_copied, Toast.LENGTH_LONG).show()
            }
        }
        dialog.show()
    }

    private fun confirmNewPairingCode() {
        AlertDialog.Builder(this)
            .setTitle(R.string.new_pairing_code_title)
            .setMessage(R.string.new_pairing_code_body)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.create_new_pairing_code) { _, _ ->
                try {
                    identity = BridgeProtocol.loadOrCreateIdentity(this, replace = true)
                    identityError = null
                    stopService(Intent(this, BridgeService::class.java))
                    startBridgeService()
                    renderContent()
                    showPairingDialog()
                } catch (error: Exception) {
                    identityError = error.localizedMessage ?: error.javaClass.simpleName
                    renderContent()
                    Toast.makeText(this, R.string.pairing_key_failed, Toast.LENGTH_LONG).show()
                }
            }
            .show()
    }

    private fun retryIdentity() {
        try {
            identity = BridgeProtocol.loadOrCreateIdentity(this)
            identityError = null
            startBridgeService()
            renderContent()
        } catch (error: Exception) {
            identityError = error.localizedMessage ?: error.javaClass.simpleName
            renderContent()
        }
    }

    private fun showHelp() {
        AlertDialog.Builder(this)
            .setTitle(R.string.help_title)
            .setMessage(R.string.help_body)
            .setPositiveButton(R.string.ok, null)
            .show()
    }

    private fun requestBasePermissions() {
        AlertDialog.Builder(this)
            .setTitle(R.string.permissions_dialog_title)
            .setMessage(R.string.permissions_dialog_body)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.continue_button) { _, _ -> requestPermissions(requiredBasePermissions(), permissionsRequest) }
            .show()
    }

    private fun requestSmsPermissions() {
        AlertDialog.Builder(this)
            .setTitle(R.string.sms_role_dialog_title)
            .setMessage(R.string.sms_role_dialog_body)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.continue_button) { _, _ ->
                requestPermissions(
                    arrayOf(
                        Manifest.permission.READ_SMS,
                        Manifest.permission.RECEIVE_SMS,
                        Manifest.permission.SEND_SMS
                    ),
                    permissionsRequest
                )
            }
            .show()
    }

    private fun requestCallControlPermissions() {
        AlertDialog.Builder(this)
            .setTitle(R.string.call_controls_dialog_title)
            .setMessage(R.string.call_controls_dialog_body)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.continue_button) { _, _ -> requestPermissions(callControlPermissions(), permissionsRequest) }
            .show()
    }

    private fun callControlPermissions(): Array<String> = arrayOf(
        Manifest.permission.CALL_PHONE,
        Manifest.permission.ANSWER_PHONE_CALLS,
        Manifest.permission.RECORD_AUDIO
    )

    private fun requiredBasePermissions(): Array<String> {
        val values = mutableListOf(
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.READ_CALL_LOG,
            Manifest.permission.READ_PHONE_STATE
        )
        if (Build.VERSION.SDK_INT >= 31) {
            values.add(Manifest.permission.BLUETOOTH_CONNECT)
            values.add(Manifest.permission.BLUETOOTH_ADVERTISE)
        }
        return values.toTypedArray()
    }

    private fun hasBasePermissions(): Boolean = requiredBasePermissions().all(::hasPermission)

    private fun hasCallControlPermissions(): Boolean = callControlPermissions().all(::hasPermission)

    private fun hasPermission(permission: String): Boolean = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun isSmsReady(): Boolean =
        hasPermission(Manifest.permission.READ_SMS) &&
            hasPermission(Manifest.permission.RECEIVE_SMS) &&
            hasPermission(Manifest.permission.SEND_SMS)

    private fun refreshRoleButton() {
        if (::smsRoleButton.isInitialized) {
            smsRoleButton.text = if (isSmsReady()) getString(R.string.sms_enabled) else getString(R.string.enable_sms)
            smsRoleButton.isEnabled = !isSmsReady()
        }
    }

    private fun startBridgeService() {
        // The Wi-Fi pairing path needs no Bluetooth, contact or call permission, so the service is
        // started whenever an identity exists and reports whatever is missing itself.
        if (identity == null) return
        val intent = Intent(this, BridgeService::class.java)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
        } catch (error: Exception) {
            connectionMessage = error.localizedMessage ?: getString(R.string.starting_bridge)
            renderContent()
        }
    }

    private fun receivedFiles(): List<java.io.File> {
        val dir = getExternalFilesDir("Received") ?: filesDir
        return dir.listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() }.orEmpty()
    }

    private fun copyToClipboard(label: String, value: String) {
        val clipboard = getSystemService(ClipboardManager::class.java)
        clipboard.setPrimaryClip(ClipData.newPlainText(label, value))
    }

    private fun createQr(value: String, size: Int): Bitmap? = try {
        val matrix = QRCodeWriter().encode(value, BarcodeFormat.QR_CODE, size, size)
        val pixels = IntArray(matrix.width * matrix.height)
        for (y in 0 until matrix.height) for (x in 0 until matrix.width) {
            pixels[y * matrix.width + x] = if (matrix[x, y]) Color.BLACK else Color.WHITE
        }
        Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.RGB_565)
    } catch (_: Exception) {
        null
    }

    @Deprecated("Deprecated in Android; retained for runtime permission result compatibility")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == permissionsRequest) {
            if (audioSetupWaitingPermission) {
                audioSetupWaitingPermission = false
                if (hasMicrophoneAccess()) {
                    showAudioSetupStep3()
                } else {
                    AlertDialog.Builder(this)
                        .setTitle(R.string.audio_setup_step2_title)
                        .setMessage(R.string.audio_setup_step2_denied)
                        .setPositiveButton(R.string.ok, null)
                        .show()
                }
            }
            if (hasBasePermissions() && identity != null) startBridgeService()
            refreshRoleButton()
            renderContent()
        }
    }

    private fun addDivider(parent: LinearLayout) {
        parent.addView(View(this).apply { setBackgroundColor(lineColor) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))
    }

    private fun addGap(parent: LinearLayout, height: Int) {
        parent.addView(View(this), LinearLayout.LayoutParams(1, dp(height)))
    }

    private fun label(text: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        setTextColor(color)
        if (bold) setTypeface(null, Typeface.BOLD)
        gravity = Gravity.START
        includeFontPadding = true
    }

    private fun actionButton(text: String, primary: Boolean = false, action: () -> Unit) = Button(this).apply {
        this.text = text
        textSize = 13f
        isAllCaps = false
        setTextColor(if (primary) Color.WHITE else accentColor)
        background = rounded(if (primary) accentColor else if (darkMode) Color.rgb(47, 43, 67) else Color.rgb(241, 238, 255), dp(16))
        minimumHeight = dp(44)
        setPadding(dp(14), dp(8), dp(14), dp(8))
        setOnClickListener { action() }
    }

    private fun rounded(color: Int, radius: Int, stroke: Int? = null) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius.toFloat()
        if (stroke != null) setStroke(dp(1), stroke)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}