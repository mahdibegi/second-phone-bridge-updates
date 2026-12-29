"use strict";

const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const test = require("node:test");

const root = path.resolve(__dirname, "..");
const read = (name) => fs.readFileSync(path.join(root, name), "utf8");
const data = require("../app-data.js");
const wifiCopy = require("../wifi-copy.js");
const wifiProtocol = require("../wifi-transport.js").protocol;

test("manifest declares a standalone app and a real PNG icon", () => {
  const manifest = JSON.parse(read("manifest.webmanifest"));
  assert.equal(manifest.display, "standalone");
  assert.equal(manifest.start_url, "./");
  assert.ok(manifest.name);
  assert.ok(manifest.icons.length > 0);
  for (const icon of manifest.icons) {
    const bytes = fs.readFileSync(path.join(root, icon.src.replace(/^\.\//, "")));
    assert.equal(icon.type, "image/png");
    assert.deepEqual([...bytes.subarray(0, 8)], [137, 80, 78, 71, 13, 10, 26, 10]);
  }
});

test("HTML links the PWA assets and provides accessible app navigation roots", () => {
  const html = read("index.html");
  assert.match(html, /rel="manifest" href="\.\/manifest\.webmanifest"/);
  assert.match(html, /rel="apple-touch-icon"/);
  assert.match(html, /viewport-fit=cover/);
  assert.match(html, /apple-mobile-web-app-capable/);
  assert.match(html, /src="\.\/vendor\/jsQR\.js"/);
  assert.match(html, /src="\.\/wifi-copy\.js"/);
  assert.match(html, /src="\.\/shell-copy\.js"/);
  assert.match(html, /src="\.\/wifi-transport\.js"/);
  assert.match(html, /src="\.\/app-data\.js"/);
  assert.match(html, /src="\.\/app\.js"/);
  assert.match(html, /id="app-view"/);
  assert.match(html, /id="tabbar"/);
  assert.match(html, /aria-live="polite"/);
});

test("every supported language describes the shell status", () => {
  const shellCopy = require("../shell-copy.js");
  assert.deepEqual(Object.keys(shellCopy).sort(), data.languages.map((item) => item.code).sort());
  const keys = Object.keys(shellCopy.en).sort();
  for (const key of ["shellOnline", "shellOffline", "shellStandalone", "shellBrowser", "shellOfflineNote", "shellUpdateReady", "shellUpdateNow", "shellInsecure"]) {
    assert.ok(keys.includes(key), `shell copy is missing ${key}`);
  }
  for (const language of data.languages) {
    assert.deepEqual(Object.keys(shellCopy[language.code]).sort(), keys, `${language.code} shell copy is incomplete`);
  }
});

test("release signing secrets are explicit and are not cached with a default password", () => {
  const gradle = read(path.join("android", "app", "build.gradle.kts"));
  const workflow = read(path.join(".github", "workflows", "android-companion.yml"));
  const script = read(path.join("android", "scripts", "make-release-keystore.sh"));
  assert.match(gradle, /System\.getenv\("SPB_KEYSTORE_PASSWORD"\)/);
  assert.doesNotMatch(gradle, /storePassword\s*=\s*System\.getenv\([^\n]+\)\s*\?:\s*"secondphonebridge"/);
  assert.match(workflow, /SPB_KEYSTORE_BASE64/);
  assert.doesNotMatch(workflow, /actions\/cache/);
  assert.match(script, /SPB_KEYSTORE_PASSWORD:\?/);
});

test("Bluetooth file transfer protocol requires ordered chunks and a final hash", () => {
  const swift = read(path.join("ios", "Second Phone Bridge", "BridgeModels.swift"));
  const fileSupport = read(path.join("ios", "Second Phone Bridge", "FileTransfers.swift"));
  const android = read(path.join("android", "app", "src", "main", "java", "com", "secondphonebridge", "companion", "BridgeService.kt"));
  const receiver = read(path.join("android", "app", "src", "main", "java", "com", "secondphonebridge", "companion", "IncomingFileTransfer.kt"));
  assert.match(swift, /fileHash: FileTransferSupport\.sha256Hex\(payload\)/);
  assert.match(fileSupport, /static func sha256Hex/);
  assert.match(android, /packet\.optString\("fileHash"\)/);
  assert.match(android, /incomingFiles\.size >= 1/);
  assert.match(receiver, /index != chunks\.size/);
  assert.match(receiver, /MessageDigest\.isEqual/);
  assert.match(receiver, /StandardCopyOption\.ATOMIC_MOVE/);
  assert.match(receiver, /uniqueDestination/);
});

test("Android SMS works with its own permissions instead of the default-SMS role", () => {
  const protocol = read(path.join("android", "app", "src", "main", "java", "com", "secondphonebridge", "companion", "BridgeProtocol.kt"));
  const service = read(path.join("android", "app", "src", "main", "java", "com", "secondphonebridge", "companion", "BridgeService.kt"));
  const activity = read(path.join("android", "app", "src", "main", "java", "com", "secondphonebridge", "companion", "MainActivity.kt"));
  const manifest = read(path.join("android", "app", "src", "main", "AndroidManifest.xml"));
  assert.doesNotMatch(protocol, /getDefaultSmsPackage/);
  assert.doesNotMatch(service, /getDefaultSmsPackage/);
  assert.doesNotMatch(activity, /RoleManager|ROLE_SMS/);
  assert.match(activity, /requestSmsPermissions\(\)/);
  assert.match(activity, /Manifest\.permission\.RECEIVE_SMS/);
  assert.match(manifest, /android\.provider\.Telephony\.SMS_RECEIVED/);
  assert.doesNotMatch(manifest, /SMS_DELIVER|WAP_PUSH_DELIVER|RESPOND_VIA_MESSAGE/);
});

test("Android sync deduplicates contacts and uses stable contact IDs for photos", () => {
  const protocol = read(path.join("android", "app", "src", "main", "java", "com", "secondphonebridge", "companion", "BridgeProtocol.kt"));
  assert.match(protocol, /CONTACT_ID/);
  assert.match(protocol, /picks\[row\.id\]/);
  assert.match(protocol, /contactLookup\(/);
  assert.match(protocol, /normalizeNumber\(row\.phone\)/);
  assert.match(protocol, /ThreadGroup\(rawPhone, mutableListOf\(\)\)/);
});

test("The authenticated Wi-Fi channel carries real phone data and files", () => {
  const transport = read("wifi-transport.js");
  const app = read("app.js");
  const endpoint = read(path.join("android", "app", "src", "main", "java", "com", "secondphonebridge", "companion", "WifiPeerEndpoint.kt"));
  assert.match(transport, /async sendAppMessage/);
  assert.match(transport, /"bridge\.fragment"/);
  assert.match(app, /type: "sync\.request"/);
  assert.match(app, /type: "sms\.send"/);
  assert.match(app, /type: "call\.request"/);
  assert.match(app, /type: "file\.start"/);
  assert.match(app, /fileHash: transfer\.hash/);
  assert.match(endpoint, /"sync\.request" -> \{/);
  assert.match(endpoint, /sendAppMessage\(versioned\(BridgeProtocol\.syncPacket\(context, sinceMillis\)\)\)/);
  assert.match(endpoint, /private fun sendSmsFromPwa/);
  assert.match(endpoint, /private fun placeCallFromPwa/);
  assert.match(endpoint, /private fun handleIncomingWifiFileChunk/);
  assert.match(endpoint, /APP_FRAGMENT_BYTES = 12_000/);
});

test("PWA keeps queued live messages across a page reload", () => {
  const app = read("app.js");
  assert.match(app, /LIVE_QUEUE_KEY = "phonebridge\.pwa\.live\.queue\.v1"/);
  assert.match(app, /restoreLiveQueueFromStorage\(state\.live\)/);
  assert.match(app, /upsertLiveQueue\(queueEntryFor\(conversation, message\)\)/);
  assert.match(app, /removeLiveQueueEntry\(found\.message\.id\)/);
});

test("the shell reports connectivity, install mode and updates truthfully", () => {
  const app = read("app.js");
  // Online/offline comes from the platform events, never from the pairing state.
  assert.match(app, /addEventListener\("online"/);
  assert.match(app, /addEventListener\("offline"/);
  assert.match(app, /navigator\.onLine !== false/);
  // Installed versus browser tab is read from display-mode and the iOS standalone flag.
  assert.match(app, /display-mode: standalone/);
  assert.match(app, /navigator\.standalone === true/);
  // A waiting worker is surfaced and only swapped when the user reloads.
  assert.match(app, /registration\.waiting/);
  assert.match(app, /type: "SKIP_WAITING"/);
  assert.match(app, /addEventListener\("controllerchange"/);
  assert.ok(app.indexOf("shell.updateReady = true") < app.indexOf('addEventListener("controllerchange"'), "an update is offered before it is applied");
});

test("the microphone uplink needs a device-level confirmation, never a permission flag", () => {
  const companion = path.join("android", "app", "src", "main", "java", "com", "secondphonebridge", "companion");
  const bridge = read(path.join(companion, "CallAudioBridge.kt"));
  // CAPTURE_AUDIO_OUTPUT and a locally playing AudioTrack are not proof of uplink injection:
  // the permission is never checked and no privileged state is ever used as a capability.
  assert.doesNotMatch(bridge, /checkSelfPermission\("android\.permission\.CAPTURE_AUDIO_OUTPUT"\)/);
  assert.doesNotMatch(bridge, /TWO_WAY/);
  // The uplink gate reads the stored, device-verified result, and the test is a real tone
  // played into an active call with the user confirming what the other side heard.
  assert.match(bridge, /currentUplinkCapability\(\) != UplinkCapability\.CONFIRMED/);
  assert.match(bridge, /fun runUplinkToneTest/);
  assert.match(bridge, /fun recordUplinkResult/);
  assert.match(bridge, /USAGE_VOICE_COMMUNICATION/);
  // The status reports both directions separately on the wire.
  assert.match(bridge, /put\("uplinkCapability"/);
  const service = read(path.join(companion, "BridgeService.kt"));
  assert.match(service, /fun startUplinkTest/);
  const activity = read(path.join(companion, "MainActivity.kt"));
  assert.match(activity, /R\.string\.audio_uplink_question/);
  const models = read("ios/Second Phone Bridge/BridgeModels.swift");
  assert.match(models, /callAudioCapability == \.twoWay \|\| callAudioUplink\.verified/);
  const engine = read("ios/Second Phone Bridge/CallAudioEngine.swift");
  assert.match(engine, /microphoneUplinkEnabled/);
  assert.match(engine, /func stopMicrophone/);
});

test("the Android companion runs fully without a privileged install", () => {
  const docs = read("android/PRIVILEGED-AUDIO.md");
  assert.match(docs, /optional/i);
  assert.match(docs, /without a rooted|unrooted|no longer required|not required/i);
  const activity = read(path.join("android", "app", "src", "main", "java", "com", "secondphonebridge", "companion", "MainActivity.kt"));
  // The uplink tone test must not require root or a privileged build to run.
  assert.match(activity, /startUplinkTest/);
  assert.doesNotMatch(activity, /"su"|Runtime\.getRuntime\(\)\.exec/);
});

test("the weekly summary is computed on the phone from synced data alone", () => {
  const app = read("app.js");
  assert.match(app, /function weeklyActivity\(\)/);
  assert.match(app, /function weeklySummaryCard\(\)/);
  assert.match(app, /weeklySummaryCard\(\) \+/, "the summary card renders on Home");
  // The summary must never leave the phone: no fetch, sockets or uploads in its code.
  const start = app.indexOf("function weeklyActivity()");
  const end = app.indexOf("function renderHome()");
  const summary = app.slice(start, end);
  assert.ok(summary.length > 0, "the weekly summary code was located");
  assert.doesNotMatch(summary, /fetch\(|XMLHttpRequest|WebSocket|sendBeacon/);
  for (const language of data.languages) {
    for (const key of ["weeklyTitle", "weeklyEmpty", "busiest"]) {
      assert.equal(typeof data.strings[language.code][key], "string", `${language.code} is missing ${key}`);
      assert.ok(data.strings[language.code][key].length > 0, `${language.code}.${key} is empty`);
    }
  }
});

test("the companion survives reboot and holds packets while the iPhone is away", () => {
  const manifest = read(path.join("android", "app", "src", "main", "AndroidManifest.xml"));
  assert.match(manifest, /android\.permission\.RECEIVE_BOOT_COMPLETED/);
  assert.match(manifest, /android\.intent\.action\.BOOT_COMPLETED/);
  assert.match(manifest, /android\.intent\.action\.MY_PACKAGE_REPLACED/);
  const service = read(path.join("android", "app", "src", "main", "java", "com", "secondphonebridge", "companion", "BridgeService.kt"));
  // The foreground service comes back after a swipe-away, and packets written while the
  // iPhone is away are queued in order, persisted, and delivered oldest-first on reconnect.
  assert.match(service, /fun onTaskRemoved/);
  assert.match(service, /offlineQueue/);
  assert.match(service, /fun flushOfflineQueue/);
  assert.match(service, /fun saveOfflineQueue/);
  assert.match(service, /flushOfflineQueue\(\)/);
  const receiver = read(path.join("android", "app", "src", "main", "java", "com", "secondphonebridge", "companion", "BootReceiver.kt"));
  assert.match(receiver, /startForegroundService/);
  assert.match(receiver, /ACTION_MY_PACKAGE_REPLACED/);
});

test("the companion's Settings tab controls mirroring, default SIM and silent contacts", () => {
  const activity = read(path.join("android", "app", "src", "main", "java", "com", "secondphonebridge", "companion", "MainActivity.kt"));
  assert.match(activity, /renderSyncSettings\(\)/);
  assert.match(activity, /chooseDefaultSim/);
  assert.match(activity, /manageSilentContacts/);
  const settings = read(path.join("android", "app", "src", "main", "java", "com", "secondphonebridge", "companion", "SyncSettings.kt"));
  for (const key of ["defaultSim", "syncSms", "syncCalls", "syncContacts", "silentContacts"]) {
    assert.ok(settings.includes(key), `SyncSettings is missing ${key}`);
  }
  // The sync packet itself must honor the toggles and drop silent threads.
  const protocol = read(path.join("android", "app", "src", "main", "java", "com", "secondphonebridge", "companion", "BridgeProtocol.kt"));
  assert.match(protocol, /SyncSettings\.syncContacts\(context\)/);
  assert.match(protocol, /SyncSettings\.syncSms\(context\)/);
  assert.match(protocol, /SyncSettings\.syncCalls\(context\)/);
  assert.match(protocol, /SyncSettings\.silentContacts\(context\)/);
  // The live receivers honor them too.
  const receivers = read(path.join("android", "app", "src", "main", "java", "com", "secondphonebridge", "companion", "BridgeReceivers.kt"));
  assert.match(receivers, /SyncSettings\.syncSms\(context\)/);
  assert.match(receivers, /SyncSettings\.isSilent\(context, phone\)/);
  assert.match(receivers, /SyncSettings\.syncCalls\(context\)/);
  // Both reply paths use the default SIM when the packet names none.
  assert.match(read(path.join("android", "app", "src", "main", "java", "com", "secondphonebridge", "companion", "BridgeService.kt")), /SyncSettings\.defaultSim\(context\)/);
  assert.match(read(path.join("android", "app", "src", "main", "java", "com", "secondphonebridge", "companion", "WifiPeerEndpoint.kt")), /SyncSettings\.defaultSim\(context\)/);
});

test("a call-log entry can be deleted alone with a long-press and stays deleted across syncs", () => {
  const app = read("app.js");
  assert.match(app, /function deleteLiveCall\(id\)/);
  assert.match(app, /DELETED_CALLS_KEY = "phonebridge\.pwa\.deletedCalls\.v1"/);
  assert.match(app, /currentRoute\(\)\.name !== "call-log"/);
  // The removal only touches this phone's mirrored copy: the sync filter keeps deleted
  // entries out after every Android sync, while the original log stays on Android.
  assert.match(app, /!deletedCalls\.has\(String\(call\.id\)\)/);
  assert.match(app, /deletedCallIds\(\)\.has\(String\(call\.id\)\)/);
  for (const language of data.languages) {
    for (const key of ["deleteCallConfirm", "deleteCallDone"]) {
      assert.equal(typeof data.strings[language.code][key], "string", `${language.code} is missing ${key}`);
      assert.ok(data.strings[language.code][key].length > 0, `${language.code}.${key} is empty`);
    }
  }
});

test("the acoustic gateway is proven by a closed-loop in-call probe and streams over UDP", () => {
  const companion = path.join("android", "app", "src", "main", "java", "com", "secondphonebridge", "companion");
  const bridge = read(path.join(companion, "CallAudioBridge.kt"));
  // The three honest modes, proven during a real call — never assumed from permissions.
  for (const mode of ["DIGITAL_TWO_WAY", "LISTEN_ONLY", "ACOUSTIC", "NONE"]) {
    assert.ok(bridge.includes(mode), `CallAudioBridge is missing gateway mode ${mode}`);
  }
  // The acoustic bridge is only believed when the phone hears its own tone through the air.
  assert.match(bridge, /fun probeGateway/);
  assert.match(bridge, /fun acousticLoopWorks/);
  assert.match(bridge, /fun goertzel/);
  assert.match(bridge, /enableAcousticSpeaker/);
  assert.match(bridge, /MediaRecorder\.AudioSource\.MIC/);
  assert.match(bridge, /"gatewayMode"/);
  // UDP carries the audio frames on Wi-Fi, with the ping-health failover to Bluetooth.
  const server = read(path.join(companion, "CallAudioWifiServer.kt"));
  assert.match(server, /DatagramSocket/);
  assert.match(server, /call\.audio_ping/);
  assert.match(server, /udpHealthLoop/);
  const link = read("ios/Second Phone Bridge/CallAudioWifiLink.swift");
  assert.match(link, /receiveMessage/);
  assert.match(link, /call\.audio_ping/);
  const models = read("ios/Second Phone Bridge/BridgeModels.swift");
  assert.match(models, /callAudioGateway/);
});

test("contact permission reality and device status are reported, never fabricated", () => {
  const protocol = read(path.join("android", "app", "src", "main", "java", "com", "secondphonebridge", "companion", "BridgeProtocol.kt"));
  // The sync packet carries the real contact permission state alongside the data.
  assert.match(protocol, /fun contactsAccessJson\(context: Context\)/);
  assert.match(protocol, /put\("contactsAccess", contactsAccessJson\(context\)\)/);
  const app = read("app.js");
  assert.match(app, /contactsAccess: contactsAccess/);
  assert.match(app, /function contactsPermissionNotice/);
  assert.match(app, /t\("contactsAccessDenied"\)/);
  for (const language of data.languages) {
    assert.equal(typeof wifiCopy[language.code].contactsAccessDenied, "string", `${language.code} is missing contactsAccessDenied`);
    assert.ok(wifiCopy[language.code].contactsAccessDenied.length > 0, `${language.code}.contactsAccessDenied is empty`);
  }
  // The native iPhone app surfaces the device status and the last-sync time too.
  const models = read("ios/Second Phone Bridge/BridgeModels.swift");
  assert.match(models, /struct DeviceStatus: Codable/);
  assert.match(models, /androidBattery/);
  assert.match(models, /androidLastSync = Date\(\)/);
  const view = read("ios/Second Phone Bridge/ContentView.swift");
  assert.match(view, /androidDevice/);
  assert.match(view, /androidLastSync/);
});

test("the offline shell waits for the user before replacing the running version", () => {
  const worker = read("sw.js");
  const install = worker.slice(worker.indexOf('addEventListener("install"'), worker.indexOf('addEventListener("activate"'));
  assert.ok(install.length > 0, "expected an install handler");
  assert.doesNotMatch(install, /skipWaiting\(\)/, "a new shell must not take over during install");
  assert.match(worker, /event\.data\.type === "SKIP_WAITING"/);
  assert.ok(read("sw.js").includes("./shell-copy.js"), "the shell copy must be precached");
});

test("an insecure origin is reported instead of pretending the app is installable", () => {
  const app = read("app.js");
  assert.match(app, /window\.isSecureContext === true/);
  assert.match(app, /t\("shellInsecure"\)/);
  const worker = read("sw.js");
  assert.match(worker, /url\.origin !== self\.location\.origin/);
});

test("the installable shell has a maskable icon, iOS meta tags and an offline fallback page", () => {
  const manifest = JSON.parse(read("manifest.webmanifest"));
  assert.ok(manifest.icons.some((icon) => icon.purpose === "any"), "a regular icon is listed");
  assert.ok(manifest.icons.some((icon) => icon.purpose === "maskable"), "a maskable icon is listed");
  assert.equal(manifest.display, "standalone");
  assert.equal(manifest.start_url, "./");
  const html = read("index.html");
  assert.match(html, /name="apple-mobile-web-app-capable" content="yes"/);
  assert.match(html, /name="mobile-web-app-capable" content="yes"/);
  assert.match(html, /rel="apple-touch-icon"/);
  assert.match(html, /viewport-fit=cover/);
  const worker = read("sw.js");
  // The page and the worker must agree on which shell version they are running.
  const shellVersion = read("app.js").match(/const SHELL_VERSION = "([^"]+)"/);
  assert.ok(shellVersion, "the shell declares its version");
  assert.ok(worker.includes("v" + shellVersion[1]), "the worker cache name carries the same shell version");
  // Each shell file is cached on its own, so one missing asset cannot lose the whole shell.
  assert.match(worker, /SHELL_URLS\.map/);
  assert.match(worker, /cache\.add\(new Request\(/);
  assert.match(worker, /OFFLINE_FALLBACK/);
  assert.match(worker, /response\.type === "basic"/);
  const app = read("app.js");
  assert.match(app, /SHELL_CACHE_URLS/);
  assert.match(app, /function shellCached\(\)/);
  assert.match(app, /function refreshShellCached\(\)/);
  assert.match(app, /navigator\.serviceWorker\.ready/);
});

test("the old sample page stays separate and is labelled demo-only", () => {
  const sample = read("sample-preview.html");
  assert.match(sample, /class="demo-only-bar"/);
  assert.match(sample, /Demo only/);
  assert.match(sample, /sample-only web preview/);
  const html = read("index.html");
  assert.doesNotMatch(html, /sample-preview\.html/, "the installable app does not embed the old sample page");
});

test("every supported language has the same complete workflow copy", () => {
  const keys = Object.keys(data.strings.en).sort();
  assert.deepEqual(data.languages.map((item) => item.code), ["en", "fa", "ar", "id", "zh-Hans", "tr", "ur"]);
  for (const language of data.languages) {
    assert.deepEqual(Object.keys(data.strings[language.code]).sort(), keys, `${language.code} translation is incomplete`);
  }
});

test("every language has complete secure Wi-Fi pairing copy", () => {
  assert.deepEqual(Object.keys(wifiCopy).sort(), data.languages.map((item) => item.code).sort());
  const keys = Object.keys(wifiCopy.en).sort();
  for (const language of data.languages) {
    assert.deepEqual(Object.keys(wifiCopy[language.code]).sort(), keys, `${language.code} Wi-Fi copy is incomplete`);
  }
});

test("PWA has the requested routes and explicitly separated sample-only actions", () => {
  const app = read("app.js");
  for (const route of ["home", "calls", "messages", "contacts", "settings", "search", "call-log"]) {
    assert.ok(app.includes(`name: "${route}"`) || app.includes(`case "${route}"`), `Missing ${route} route`);
  }
  assert.match(app, /state\.sampleMode \? state\.demo/);
  assert.match(app, /state\.sampleMode = true/);
  assert.match(app, /state\.sampleMode = false/);
  assert.match(app, /showToast\(t\("localSent"\)\)/);
  assert.match(app, /showToast\(t\("demoCall"\)\)/);
  assert.match(app, /phonebridge-sample-call-log\.txt/);
});

test("direct Wi-Fi transport authenticates before reporting connected and configures no relay", () => {
  const transport = read("wifi-transport.js");
  assert.match(transport, /iceServers:\s*\[\]/);
  assert.match(transport, /auth\.ready/);
  assert.match(transport, /async handleAuthReady/);
  const authReady = transport.indexOf("async handleAuthReady");
  const connected = transport.indexOf('this.setPhase("connected")');
  assert.ok(authReady >= 0 && connected > authReady, "connected is reached only after the authenticated ready proof");
  assert.match(transport, /AES-GCM/);
  assert.match(transport, /ECDH/);
  assert.match(transport, /iceTransportPolicy: "all"/);
  assert.match(transport, /base\.pathname\.replace/);
  assert.match(transport, /verifyPairingQr/);
  assert.match(transport, /deleteRoom/);
});

test("direct Wi-Fi setup times out with peer diagnostics instead of staying on authenticating forever", () => {
  const transport = read("wifi-transport.js");
  assert.match(transport, /LINK_SETUP_TIMEOUT_MS = 60_000/);
  assert.match(transport, /this\.startLinkSetupTimeout\(\);[\s\S]*?setRemoteDescription/);
  assert.match(transport, /WebRTC .*connectionState[\s\S]*ICE .*iceConnectionState[\s\S]*data channel/);
  assert.match(transport, /did not finish within 60 seconds/);
  assert.match(transport, /mutual authentication did not finish within 60 seconds/);
  assert.match(transport, /clearLinkSetupTimeout\(\)/);
});

test("signaling server stores only short-lived signed handshakes and serves the static app", () => {
  const server = read("server.js");
  assert.match(server, /ROOM_TTL_SECONDS = 150/);
  assert.match(server, /offerFetched/);
  assert.match(server, /answerFetched/);
  assert.match(server, /KEEPTTL/);
  assert.match(server, /validatePairing/);
  assert.match(server, /validateSignal/);
  assert.match(server, /tokenHash/);
  assert.match(server, /UPSTASH_REDIS_REST_URL/);
  assert.match(server, /UPSTASH_REDIS_REST_TOKEN/);
  assert.match(server, /0\.0\.0\.0/);
});

test("QR scanner diagnoses legacy Bluetooth codes and accepts only the Android Wi-Fi bootstrap QR", () => {
  const legacyUri = "spb://pair?payload=eyJ2ZXJzaW9uIjoyLCJwYWlyaW5nSUQiOiJhYmNkZWYwMTIzNDU2Nzg5In0";
  const legacyJson = JSON.stringify({ version: 2, pairingID: "abcdef0123456789", publicKey: "key" });
  const currentWifi = JSON.stringify({ v: 1, kind: "spb-wifi-pair", pairingId: "abcdef0123456789", deviceName: "Android", androidKey: "key", token: "token", expiresAt: 123, signalUrl: "https://example.test/api/v1", signature: "signature" });
  assert.equal(wifiProtocol.classifyPairingQr(legacyUri), "legacy-bluetooth");
  assert.equal(wifiProtocol.classifyPairingQr(legacyJson), "legacy-bluetooth");
  assert.equal(wifiProtocol.classifyPairingQr(currentWifi), "wifi");
  assert.equal(wifiProtocol.classifyPairingQr(JSON.stringify({ v: 1, kind: "spb-wifi-pair", pairingId: "short" })), "invalid");
  assert.equal(wifiProtocol.classifyPairingQr("not a pairing QR"), "invalid");
  for (const language of data.languages) {
    assert.match(wifiCopy[language.code].wifiWrongCode, /Show one-time Wi-Fi QR|Wi-Fi|Wi-Fi QR|Wi‑Fi/i);
  }
});

test("QR signaling compression round-trips the one-time offer payload", async () => {
  const offer = { v: 1, kind: "spb-wifi-offer", pairingId: "pair", sdp: "candidate:1 1 udp 2122260223 192.168.1.2 54545 typ host\\r\\n".repeat(30) };
  const qr = await wifiProtocol.encodeSignal(offer, "spb-wifi-offer-z");
  assert.ok(qr.length < 2900);
  assert.deepEqual(await wifiProtocol.decodeSignal(qr), offer);
  assert.equal(wifiProtocol.fromBase64url(wifiProtocol.base64url(new Uint8Array([0, 1, 254, 255]))).join(","), "0,1,254,255");
});

test("pairing expiry is judged by Android's clock and the service uses server-side TTL", () => {
  const transport = read("wifi-transport.js");
  assert.match(transport, /verifyPairingQr/);
  assert.doesNotMatch(transport, /android\.expiresAt\s*<=\s*Date\.now\(\)/, "the iPhone clock must not reject the Android QR");
  const endpoint = read(path.join("android", "app", "src", "main", "java", "com", "secondphonebridge", "companion", "WifiPeerEndpoint.kt"));
  assert.match(endpoint, /PAIRING_TTL_MS = 120_000L/);
  assert.doesNotMatch(endpoint, /offer\.optLong\("expiresAt"\)\s+in/, "Android must not compare the iPhone timestamp with its own clock");
});

test("every modal dialog is attached before it is shown", () => {
  // WebKit throws "Element is not connected" for showModal() on a detached <dialog>, which left
  // the PWA camera scan unable to ever open.
  const sources = [read("app.js")];
  for (const source of sources) {
    const showIndex = source.indexOf(".showModal()");
    assert.ok(showIndex > 0, "expected a modal dialog");
    const before = source.slice(0, showIndex);
    const createIndex = before.lastIndexOf('createElement("dialog")');
    assert.ok(createIndex >= 0, "every modal dialog should be created with createElement");
    const appended = before.lastIndexOf("appendChild(dialog)", showIndex);
    assert.ok(appended > createIndex, "a dialog must be appended to the document before showModal()");
  }
});

test("offline shell caches every workflow asset and excludes API paths", () => {
  const worker = read("sw.js");
  for (const pathName of ["./index.html", "./app.css", "./app.js", "./app-data.js", "./wifi-copy.js", "./wifi-transport.js", "./vendor/jsQR.js", "./manifest.webmanifest", "./icons/phone-bridge-1024.png"]) {
    assert.ok(worker.includes(pathName), `Missing precached shell path ${pathName}`);
  }
  assert.match(worker, /url\.pathname\.includes\("\/api\/"\)/);
  assert.ok(fs.existsSync(path.join(root, "sample-preview.html")));
});

test("styles account for iPhone safe areas, RTL, accessibility and small screens", () => {
  const css = read("app.css");
  assert.match(css, /env\(safe-area-inset-top/);
  assert.match(css, /env\(safe-area-inset-bottom/);
  assert.match(css, /prefers-reduced-motion/);
  assert.match(css, /focus-visible/);
  assert.match(css, /dir="rtl"/);
  assert.match(css, /max-width: 360px/);
});



test("Wi-Fi pairing scans one Android QR on iPhone and removes the Android scanner flow", () => {
  const app = read("app.js");
  assert.match(app, /const pairingQr = await scanWifiQr/);
  assert.match(app, /window\.confirm\(t\("wifiConfirmDevice"\)/);
  assert.match(app, /createOffer\(pairingQr, true\)/);
  assert.doesNotMatch(app, /scanWifiQr\(t\("wifiAnswerTitle"/);
  assert.equal("wifiOfferReady" in wifiCopy.en, false);
  assert.equal("wifiConsent" in wifiCopy.en, false);

  const endpoint = read(path.join("android", "app", "src", "main", "java", "com", "secondphonebridge", "companion", "WifiPeerEndpoint.kt"));
  assert.match(endpoint, /private const val PROTOCOL = "PhoneBridge\.WebRTC\.v1"/);
  assert.match(endpoint, /PAIRING_TTL_MS = 120_000L/);
  assert.match(endpoint, /signalRequest\(pairing, "offer", "GET"\)/);
  assert.match(endpoint, /signalRequest\(pairing, "answer", "POST"/);
  assert.match(endpoint, /PeerConnection\.RTCConfiguration\(emptyList\(\)\)/);
  assert.doesNotMatch(endpoint, /publishAnswerQr|IntentIntegrator|approvalForCurrentOffer/);

  const androidBuild = read(path.join("android", "app", "build.gradle.kts"));
  assert.match(androidBuild, /https:\/\/second-phone-bridge-oanz\.freemilk\.app\/api\/v1/);
  assert.match(androidBuild, /buildConfigField\("String", "SIGNALING_BASE_URL"/);

  const manifest = read(path.join("android", "app", "src", "main", "AndroidManifest.xml"));
  assert.doesNotMatch(manifest, /android\.permission\.CAMERA|WifiQrScannerActivity/);
  const androidCopy = read(path.join("android", "app", "src", "main", "res", "values", "strings.xml"));
  assert.match(androidCopy, /scan this QR once\. Check the Android name and key fingerprint on the iPhone, then approve there/);
  assert.match(androidCopy, /Show one-time Wi-Fi QR/);
  const androidUi = read(path.join("android", "app", "src", "main", "java", "com", "secondphonebridge", "companion", "MainActivity.kt"));
  assert.match(androidUi, /R\.string\.wifi_show_qr/);
  assert.match(androidUi, /showWifiPairingDialog\(current\)/);
  assert.doesNotMatch(androidCopy, /scan the offer shown by the iPhone|answer QR/i);
});

test("ICE failure names the addresses Android offered and the hotspot limitation", () => {
  const transport = read("wifi-transport.js");
  assert.match(transport, /function hostCandidateAddresses/);
  assert.match(transport, /this\.androidAddresses = hostCandidateAddresses\(answer\.sdp\)/);
  assert.match(transport, /Personal Hotspot/);
  assert.deepEqual(
    wifiProtocol.hostCandidateAddresses("v=0\r\na=candidate:1 1 udp 2122260223 192.168.43.1 54400 typ host generation 0\r\na=candidate:2 1 udp 1686052607 203.0.113.5 3478 typ srflx raddr 192.168.43.1 rport 54400"),
    ["192.168.43.1"]
  );
  assert.deepEqual(wifiProtocol.hostCandidateAddresses(""), []);

  const endpoint = read(path.join("android", "app", "src", "main", "java", "com", "secondphonebridge", "companion", "WifiPeerEndpoint.kt"));
  assert.match(endpoint, /setNetworkChangeDetectorFactory/);
  assert.match(endpoint, /HotspotNetworkDetector/);
  assert.match(endpoint, /hostCandidateAddresses\(sdp\)/);
  const detector = read(path.join("android", "app", "src", "main", "java", "com", "secondphonebridge", "companion", "HotspotNetworkDetector.kt"));
  assert.match(detector, /NetworkMonitorAutoDetect/);
  assert.match(detector, /CONNECTION_WIFI/);
  assert.match(detector, /getActiveNetworkList/);
});

test("live message sync keeps stable ids, merges incremental updates and reports honest status", () => {
  const app = read("app.js");
  assert.match(app, /request\.sinceMillis/);
  assert.match(app, /function mergeLiveSync/);
  assert.match(app, /message\.incremental === true/);
  assert.match(app, /function sortLiveMessages/);
  assert.match(app, /function stableFallbackMessageId/);
  assert.match(app, /packet\.messageID \|\| stableFallbackMessageId/);
  assert.match(app, /smsAccess/);
  assert.match(app, /function smsPermissionNotice/);
  assert.match(app, /smsStatusDelivered/);
  assert.match(app, /smsReadMissing/);

  const companion = path.join("android", "app", "src", "main", "java", "com", "secondphonebridge", "companion");
  const protocol = read(path.join(companion, "BridgeProtocol.kt"));
  assert.match(protocol, /fun conversationsJson\(context: Context, newerThanMillis: Long\? = null\)/);
  assert.match(protocol, /fun smsAccessJson/);
  assert.match(protocol, /fun resolveIncomingSms/);
  assert.match(protocol, /fun deliveryState\(status: Int\)/);
  assert.match(protocol, /put\("delivery"/);
  assert.match(protocol, /put\("read"/);
  assert.match(protocol, /put\("incremental", true\)/);
  const endpoint = read(path.join(companion, "WifiPeerEndpoint.kt"));
  assert.match(endpoint, /sinceMillis/);
  assert.match(endpoint, /sendIncomingSms\(phone: String, text: String, messageID: String\? = null, dateMillis: Long = System\.currentTimeMillis\(\), read: Boolean\? = null\)/);
  const receivers = read(path.join(companion, "BridgeReceivers.kt"));
  assert.match(receivers, /resolveIncomingSms\(context, phone, body, timestamp\)/);
  assert.match(receivers, /timestampMillis/);

  for (const language of data.languages) {
    for (const key of ["smsStatusDelivered", "smsStatusPending", "smsStatusFailed", "smsStatusRead", "smsStatusUnread", "smsReadMissing", "smsReceiveMissing"]) {
      assert.equal(typeof wifiCopy[language.code][key], "string", `${language.code} is missing ${key}`);
      assert.ok(wifiCopy[language.code][key].length > 0, `${language.code}.${key} is empty`);
    }
  }
});

test("call sync includes SIM and presentation details and only offers supported call controls", () => {
  const app = read("app.js");
  const companion = path.join("android", "app", "src", "main", "java", "com", "secondphonebridge", "companion");
  const protocol = read(path.join(companion, "BridgeProtocol.kt"));
  const endpoint = read(path.join(companion, "WifiPeerEndpoint.kt"));
  const receivers = read(path.join(companion, "BridgeReceivers.kt"));

  assert.match(protocol, /fun callDirection\(type: Int\)/);
  assert.match(protocol, /fun callNumberPresentation\(presentation: Int\)/);
  assert.match(protocol, /fun callAccessJson\(context: Context\)/);
  assert.match(protocol, /put\("callAccess", callAccessJson\(context\)\)/);
  assert.match(protocol, /phone_account_id/);
  assert.match(protocol, /fun latestCallJson\(context: Context, sinceMillis: Long\)/);
  assert.match(protocol, /fun findContact\(context: Context, phone: String\)/);

  assert.match(endpoint, /fun sendCallIncoming\(/);
  assert.match(endpoint, /fun sendCallState\(/);
  assert.match(endpoint, /fun sendCallLogged\(/);
  assert.match(endpoint, /"call\.answer" -> answerCallFromPwa\(message\)/);
  assert.match(endpoint, /private fun answerCallFromPwa\(packet: JSONObject\)/);
  assert.match(endpoint, /private fun endCallFromPwa\(packet: JSONObject\)/);
  assert.match(endpoint, /telephonyCallState\(\)/);
  assert.match(endpoint, /CALL_STATE_RINGING/);
  assert.match(endpoint, /val ended = telecom\.endCall\(\)/);
  assert.match(endpoint, /put\("type", "call\.result"\)/);
  assert.match(receivers, /wifi\.sendCallIncoming\(/);
  assert.match(receivers, /wifi\.sendCallState\("active"\)/);
  assert.match(receivers, /wifi\.sendCallLogged\(entry\)/);

  assert.match(app, /function normalizeLiveCallItem/);
  assert.match(app, /callAccess: callAccess/);
  assert.match(app, /access && access\.callPhone === false/);
  assert.match(app, /access && access\.answerCalls === false/);
  assert.match(app, /message\.type === "call\.incoming"/);
  assert.match(app, /message\.type === "call\.logged"/);
  assert.match(app, /message\.type === "call\.result"/);
  assert.match(app, /function liveCallCard/);
  assert.match(app, /data-action="live-call-answer"/);
  assert.match(app, /data-action="live-call-end"/);
  assert.match(app, /callSimLabel\(/);
  assert.match(app, /privateNumber/);

  for (const language of data.languages) {
    for (const key of ["liveCallTitle", "callStarting", "callRinging", "callActiveAndroid", "callAnswer", "callEnd", "callLogMissing", "callPhoneMissing", "callControlPermissionMissing", "incomingCallToast", "privateNumber", "unknownNumber", "payphoneNumber"]) {
      assert.equal(typeof wifiCopy[language.code][key], "string", `${language.code} is missing ${key}`);
      assert.ok(wifiCopy[language.code][key].length > 0, `${language.code}.${key} is empty`);
    }
  }
});

test("PWA dialpad sends entered numbers to Android and clearly discloses audio limits", () => {
  const app = read("app.js");
  assert.match(app, /function dialerCard\(route\)/);
  assert.match(app, /type="tel" inputmode="tel"/);
  assert.match(app, /data-action="dial-digit"/);
  assert.match(app, /data-action="dial-call"/);
  assert.match(app, /sendLiveCall\(number, number, ""\)/);
  assert.match(app, /dialerCard\(route\)/);
  assert.match(wifiCopy.en.dialerHint, /Android/);
  assert.match(wifiCopy.en.dialerHint, /cannot transfer call audio/i);
  for (const language of data.languages) {
    for (const key of ["dialerTitle", "dialerPlaceholder", "dialerCall", "dialerClear", "dialerDelete", "dialerHint"]) {
      assert.equal(typeof wifiCopy[language.code][key], "string", `${language.code} is missing ${key}`);
      assert.ok(wifiCopy[language.code][key].length > 0, `${language.code}.${key} is empty`);
    }
  }
});

test("call requests use Android's default SIM unless a SIM was chosen, and a silent request cannot lock the dialer", () => {
  const app = read("app.js");
  // An empty SIM stays empty: subscription IDs from the sync are not always Telecom
  // phone-account IDs, so the PWA must not guess the first synced SIM for the dialer.
  assert.match(app, /const chosen = String\(simID \|\| ""\)\.trim\(\);/);
  // A request Android never answers is cleared instead of disabling the call button forever.
  assert.match(app, /active\.state === "requesting"/);
  assert.match(app, /showToast\(t\("callRequestTimeout"\)\)/);
  for (const language of data.languages) {
    for (const key of ["callRequestTimeout", "callAccessRefresh"]) {
      assert.equal(typeof wifiCopy[language.code][key], "string", `${language.code} is missing ${key}`);
      assert.ok(wifiCopy[language.code][key].length > 0, `${language.code}.${key} is empty`);
    }
  }
});

test("a stale call permission snapshot can be re-checked from the PWA and Android tolerates subscription-ID mismatch", () => {
  const app = read("app.js");
  const endpoint = read(path.join("android", "app", "src", "main", "java", "com", "secondphonebridge", "companion", "WifiPeerEndpoint.kt"));
  // The notice offers an explicit re-check because callAccess only changes on a sync.
  assert.match(app, /data-action="refresh-call-access"/);
  assert.match(app, /action === "refresh-call-access"\) requestLiveSync\(\)/);
  // Android honors a subscription ID when exactly one call-capable account exists, because
  // the sync's subscription IDs do not always equal the Telecom phone-account ID.
  assert.match(endpoint, /accounts\.size == 1/);
  assert.match(endpoint, /simId in subscriptionIds/);
  assert.match(endpoint, /activeSubscriptionInfoList/);
});

test("incoming Wi-Fi packets are decrypted one at a time so fragment bursts keep sequence order", () => {
  const transport = read("wifi-transport.js");
  assert.match(transport, /this\.receiveQueue = this\.receiveQueue\.then\(run, run\)\.catch/);
  assert.match(transport, /if \(this\.channel !== channel\) return undefined;/);
  assert.match(transport, /this\.receiveQueue = Promise\.resolve\(\);/);
});

test("SMS replies are validated, acknowledged, queued across interruption and retried without duplicates", () => {
  const app = read("app.js");
  const companion = path.join("android", "app", "src", "main", "java", "com", "secondphonebridge", "companion");
  const protocol = read(path.join(companion, "BridgeProtocol.kt"));
  const endpoint = read(path.join(companion, "WifiPeerEndpoint.kt"));
  const receivers = read(path.join(companion, "BridgeReceivers.kt"));
  const store = read(path.join(companion, "SmsRequestStore.kt"));

  assert.match(protocol, /FEATURE_TELEPHONY/);
  assert.match(endpoint, /SEND_SMS/);
  assert.match(endpoint, /FEATURE_TELEPHONY/);
  assert.match(endpoint, /activeSubscriptionInfoList/);
  assert.match(endpoint, /createForSubscriptionId/);
  assert.match(endpoint, /private fun sendSmsResult/);
  assert.match(endpoint, /put\("messageID", messageID\)\.put\("status", status\)|put\("status", status\)/);
  assert.match(endpoint, /SmsRequestStore\.find\(context, messageID\)/);
  assert.match(endpoint, /SmsRequestStore\.recent\(context\)/);
  assert.match(endpoint, /put\("type", "sms\.statuses"\)/);
  assert.match(endpoint, /reject\("SMS permission is not granted on Android"\)/);
  assert.match(endpoint, /reject\("The selected SIM is not active on Android"\)/);
  assert.match(store, /object SmsRequestStore/);
  assert.match(store, /fun update\(/);
  assert.match(receivers, /SmsRequestStore\.update\(/);
  assert.match(receivers, /getStringExtra\("simID"\)/);
  assert.match(receivers, /completeSms\(phone, text, success, error, messageID, simID\)/);

  assert.match(app, /capable: packet\.smsAccess\.capable !== false/);
  assert.match(app, /access && access\.send === false/);
  assert.match(app, /smsSendMissing/);
  assert.match(app, /message\.type === "sms\.result"/);
  assert.match(app, /message\.type === "sms\.statuses"/);
  assert.match(app, /function applySmsResult/);
  assert.match(app, /deliveryState = status/);
  assert.match(app, /removeLiveQueueEntry\(found\.message\.id\)/);
  assert.match(app, /deliveryState === "queued"/);
  assert.match(app, /deliveryState === "rejected"/);
  assert.match(app, /data-action="retry-message"/);
  assert.match(app, /String\(item\.id\)\.indexOf\("pwa-"\) === 0/);
  assert.match(app, /removeLiveQueueEntry\(previousId\)/);

  for (const language of data.languages) {
    for (const key of ["smsSendMissing", "smsUnsupported", "smsSending", "smsRejected"]) {
      assert.equal(typeof wifiCopy[language.code][key], "string", `${language.code} is missing ${key}`);
      assert.ok(wifiCopy[language.code][key].length > 0, `${language.code}.${key} is empty`);
    }
  }
});
