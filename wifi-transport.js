"use strict";

(function (root) {
  const VERSION = 1;
  const MAX_SIGNAL_BYTES = 96 * 1024;
  const MAX_QR_TEXT = 2900;
  const MAX_FILE_BYTES = 32 * 1024 * 1024;
  const FILE_CHUNK_BYTES = 16 * 1024;
  const APP_FRAGMENT_BYTES = 12_000;
  const MAX_APP_MESSAGE_BYTES = 4 * 1024 * 1024;
  const STORE_NAME = "phonebridge-wifi-v1";
  const APP_PROTOCOL = "PhoneBridge.WebRTC.v1";
  const LINK_SETUP_TIMEOUT_MS = 60_000;
  const utf8 = (value) => new TextEncoder().encode(value);
  let databasePromise = null;

  function base64url(bytes) {
    let binary = "";
    const chunkSize = 0x8000;
    for (let offset = 0; offset < bytes.length; offset += chunkSize) {
      binary += String.fromCharCode.apply(null, bytes.subarray(offset, Math.min(bytes.length, offset + chunkSize)));
    }
    return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
  }

  function fromBase64url(value) {
    if (typeof value !== "string" || !/^[A-Za-z0-9_-]*$/.test(value)) throw new Error("Invalid base64url data");
    const padded = value.replace(/-/g, "+").replace(/_/g, "/") + "===".slice((value.length + 3) % 4);
    const binary = atob(padded);
    return Uint8Array.from(binary, (character) => character.charCodeAt(0));
  }

  function randomBytes(length) {
    const bytes = new Uint8Array(length);
    root.crypto.getRandomValues(bytes);
    return bytes;
  }

  function hex(bytes) {
    return Array.from(bytes, (value) => value.toString(16).padStart(2, "0")).join("");
  }

  function openDatabase() {
    if (!root.indexedDB) return Promise.reject(new Error("IndexedDB is unavailable"));
    if (databasePromise) return databasePromise;
    databasePromise = new Promise((resolve, reject) => {
      const request = root.indexedDB.open(STORE_NAME, 1);
      request.onupgradeneeded = () => request.result.createObjectStore("records", { keyPath: "id" });
      request.onsuccess = () => resolve(request.result);
      request.onerror = () => reject(request.error || new Error("Could not open secure browser storage"));
    });
    return databasePromise;
  }

  async function readRecord(id) {
    const db = await openDatabase();
    return new Promise((resolve, reject) => {
      const request = db.transaction("records", "readonly").objectStore("records").get(id);
      request.onsuccess = () => resolve(request.result || null);
      request.onerror = () => reject(request.error || new Error("Could not read browser storage"));
    });
  }

  async function writeRecord(record) {
    const db = await openDatabase();
    return new Promise((resolve, reject) => {
      const transaction = db.transaction("records", "readwrite");
      transaction.objectStore("records").put(record);
      transaction.oncomplete = () => resolve();
      transaction.onerror = () => reject(transaction.error || new Error("Could not save browser storage"));
      transaction.onabort = () => reject(transaction.error || new Error("Browser storage write was cancelled"));
    });
  }

  async function deleteRecord(id) {
    const db = await openDatabase();
    return new Promise((resolve, reject) => {
      const transaction = db.transaction("records", "readwrite");
      transaction.objectStore("records").delete(id);
      transaction.oncomplete = () => resolve();
      transaction.onerror = () => reject(transaction.error || new Error("Could not remove browser storage"));
    });
  }

  async function transform(bytes, StreamType, limit) {
    if (typeof root[StreamType] !== "function" || typeof root.Blob !== "function") {
      throw new Error("This Safari version does not support QR signaling compression");
    }
    const stream = new root.Blob([bytes]).stream().pipeThrough(new root[StreamType]("deflate"));
    const reader = stream.getReader();
    const chunks = [];
    let length = 0;
    while (true) {
      const part = await reader.read();
      if (part.done) break;
      length += part.value.byteLength;
      if (length > limit) {
        await reader.cancel();
        throw new Error("Signaling data is larger than the supported QR limit");
      }
      chunks.push(part.value);
    }
    const output = new Uint8Array(length);
    let offset = 0;
    chunks.forEach((chunk) => { output.set(chunk, offset); offset += chunk.length; });
    return output;
  }

  async function decodeSignal(text) {
    if (typeof text !== "string" || text.length > 100_000) throw new Error("The scanned QR is invalid or too large");
    let value;
    try { value = JSON.parse(text); } catch (_) { throw new Error("The scanned QR is not a PhoneBridge signal"); }
    if (value && (value.kind === "spb-wifi-offer-z" || value.kind === "spb-wifi-answer-z")) {
      if (value.v !== VERSION || typeof value.data !== "string") throw new Error("The compressed signal version is not supported");
      const raw = await transform(fromBase64url(value.data), "DecompressionStream", MAX_SIGNAL_BYTES);
      value = JSON.parse(new TextDecoder().decode(raw));
    }
    if (!value || value.v !== VERSION) throw new Error("The PhoneBridge Wi-Fi protocol version is not supported");
    return value;
  }

  async function encodeSignal(value, kind) {
    const raw = utf8(JSON.stringify(value));
    if (raw.byteLength > MAX_SIGNAL_BYTES) throw new Error("Signaling data is too large");
    const compressed = await transform(raw, "CompressionStream", MAX_SIGNAL_BYTES);
    const wrapper = JSON.stringify({ v: VERSION, kind: kind, data: base64url(compressed) });
    const result = compressed.byteLength < raw.byteLength && wrapper.length < MAX_QR_TEXT ? wrapper : new TextDecoder().decode(raw);
    if (result.length > MAX_QR_TEXT) throw new Error("The network offer is too large for a QR code. Move both phones closer on the same Wi-Fi and retry.");
    return result;
  }

  function makeSignatureBytes(kind, pairingId, token, androidKey, clientKey, clientAgreeKey, expiresAt, clientName, sdp, digest) {
    const sdpHash = base64url(new Uint8Array(digest));
    return utf8([APP_PROTOCOL, kind, pairingId, token, androidKey, clientKey, clientAgreeKey, String(expiresAt), clientName, sdpHash].join("|"));
  }

  function makePairingSignatureBytes(pairing) {
    return utf8([APP_PROTOCOL, "pair", pairing.pairingId, pairing.token, pairing.androidKey, String(pairing.expiresAt), pairing.deviceName, pairing.signalUrl].join("|"));
  }

  async function hmac(keyBytes, message) {
    const key = await root.crypto.subtle.importKey("raw", keyBytes, { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
    return new Uint8Array(await root.crypto.subtle.sign("HMAC", key, message));
  }

  function equalBytes(first, second) {
    if (first.length !== second.length) return false;
    let different = 0;
    for (let index = 0; index < first.length; index += 1) different |= first[index] ^ second[index];
    return different === 0;
  }

  function classifyPairingQr(text) {
    const candidate = String(text || "").trim();
    if (/^spb:\/\/pair(?:[/?#]|$)/i.test(candidate)) return "legacy-bluetooth";
    let value;
    try { value = JSON.parse(candidate); } catch (_) { return "invalid"; }
    if (value && typeof value === "object" && typeof value.pairingID === "string" && Number(value.version) === 2) return "legacy-bluetooth";
    if (value && typeof value === "object" && value.v === VERSION && value.kind === "spb-wifi-pair" &&
        typeof value.pairingId === "string" && /^[a-f0-9]{16}$/i.test(value.pairingId) &&
        typeof value.deviceName === "string" && value.deviceName.length > 0 &&
        typeof value.androidKey === "string" && typeof value.token === "string" &&
        typeof value.signalUrl === "string" && typeof value.signature === "string" && Number.isSafeInteger(value.expiresAt)) return "wifi";
    return "invalid";
  }

  function hostCandidateAddresses(sdp) {
    const addresses = [];
    String(sdp || "").split(/\r?\n/).forEach((line) => {
      const match = /^a=candidate:\S+ \d+ \S+ \d+ (\S+) \d+ typ host\b/.exec(line);
      if (match && addresses.indexOf(match[1]) < 0) addresses.push(match[1]);
    });
    return addresses;
  }

  class WifiTransport {
    constructor(onChange, onMessage) {
      this.onChange = onChange || function () {};
      this.onMessage = onMessage || function () {};
      this.phase = "disconnected";
      this.detail = "";
      this.identity = null;
      this.pairedAndroid = null;
      this.androidQr = null;
      this.androidAddresses = [];
      this.pairingToken = null;
      this.pendingOffer = null;
      this.peer = null;
      this.channel = null;
      this.session = null;
      this.heartbeatTimer = 0;
      this.disconnectTimer = 0;
      this.linkSetupTimer = 0;
      this.revokeWaiter = null;
      this.startingAuth = false;
      this.signalAbort = null;
      this.cancelled = false;
      this.sendQueue = Promise.resolve();
      this.receiveQueue = Promise.resolve();
      this.fileTransfer = null;
      this.fragments = new Map();
    }

    snapshot() {
      const transfer = this.fileTransfer;
      return {
        phase: this.phase,
        connected: this.phase === "connected",
        paired: !!this.pairedAndroid,
        deviceName: this.pairedAndroid ? this.pairedAndroid.deviceName : (this.androidQr ? this.androidQr.deviceName : ""),
        detail: this.detail,
        fileTransfer: transfer ? {
          id: transfer.id,
          name: transfer.name,
          size: transfer.size,
          sentBytes: transfer.sentBytes,
          state: transfer.state,
          detail: transfer.detail,
          canRetry: !!transfer.file
        } : null
      };
    }

    notify() {
      this.onChange(this.snapshot());
    }

    setPhase(phase, detail) {
      this.phase = phase;
      this.detail = detail || "";
      this.notify();
    }

    async restore() {
      try {
        const identityRecord = await readRecord("identity");
        const pairedRecord = await readRecord("paired-android");
        this.identity = identityRecord || null;
        this.pairedAndroid = pairedRecord || null;
        this.setPhase("disconnected");
      } catch (error) {
        this.setPhase("error", error.message || "Secure browser storage is unavailable");
      }
      return this.snapshot();
    }

    assertPlatform() {
      if (!root.isSecureContext) throw new Error("HTTPS is required for camera access and secure WebRTC pairing");
      if (!root.crypto || !root.crypto.subtle || !root.RTCPeerConnection) throw new Error("This browser does not support the required WebCrypto and WebRTC APIs");
      if (!root.indexedDB) throw new Error("Persistent secure pairing storage is unavailable in this browser");
    }

    async ensureIdentity() {
      if (this.identity && this.identity.signingPrivate && this.identity.agreementPrivate) return this.identity;
      const signing = await root.crypto.subtle.generateKey({ name: "ECDSA", namedCurve: "P-256" }, false, ["sign", "verify"]);
      const agreement = await root.crypto.subtle.generateKey({ name: "ECDH", namedCurve: "P-256" }, false, ["deriveBits"]);
      const signingPublic = base64url(new Uint8Array(await root.crypto.subtle.exportKey("raw", signing.publicKey)));
      const agreementPublic = base64url(new Uint8Array(await root.crypto.subtle.exportKey("raw", agreement.publicKey)));
      this.identity = {
        clientId: base64url(randomBytes(16)),
        clientName: "PhoneBridge PWA",
        signingPrivate: signing.privateKey,
        agreementPrivate: agreement.privateKey,
        signingPublic: signingPublic,
        agreementPublic: agreementPublic
      };
      await writeRecord(Object.assign({}, this.identity, { id: "identity" }));
      return this.identity;
    }

    async verifyPairingQr(pairingQr) {
      this.assertPlatform();
      if (classifyPairingQr(pairingQr) !== "wifi") throw new Error("The scanned QR is not a PhoneBridge Wi-Fi pairing code");
      let android;
      try { android = JSON.parse(pairingQr); } catch (_) { throw new Error("The scanned QR is not a PhoneBridge Wi-Fi pairing code"); }
      if (!android || android.v !== VERSION || android.kind !== "spb-wifi-pair" || typeof android.pairingId !== "string" ||
          !/^[a-f0-9]{16}$/i.test(android.pairingId) || typeof android.deviceName !== "string" || !android.deviceName ||
          typeof android.token !== "string" || typeof android.androidKey !== "string" || typeof android.signalUrl !== "string" ||
          typeof android.signature !== "string" || !Number.isSafeInteger(android.expiresAt)) throw new Error("This is not a valid PhoneBridge Wi-Fi pairing QR");
      const tokenBytes = fromBase64url(android.token);
      const androidKeyBytes = fromBase64url(android.androidKey);
      if (tokenBytes.length !== 32 || androidKeyBytes.length !== 65 || androidKeyBytes[0] !== 4) throw new Error("The pairing QR contains invalid key material");
      let signalUrl;
      try { signalUrl = new URL(android.signalUrl); } catch (_) { throw new Error("The pairing QR has an invalid signaling address"); }
      // Verify the signature before judging the signaling address: a mismatched origin then
      // becomes a recoverable "open the pairing on that site" error instead of a dead end.
      const androidSigningKey = await root.crypto.subtle.importKey("raw", androidKeyBytes, { name: "ECDSA", namedCurve: "P-256" }, false, ["verify"]);
      const pairingBytes = makePairingSignatureBytes(android);
      const verified = await root.crypto.subtle.verify({ name: "ECDSA", hash: "SHA-256" }, androidSigningKey, fromBase64url(android.signature), pairingBytes);
      if (!verified) throw new Error("The Android pairing QR signature is invalid");
      const fingerprint = base64url(new Uint8Array(await root.crypto.subtle.digest("SHA-256", androidKeyBytes)).slice(0, 6)).toUpperCase();
      const signalBase = signalUrl.origin + "/api/v1";
      const signalShapeOk = signalUrl.protocol === "https:" && !signalUrl.username && !signalUrl.password && !signalUrl.search && !signalUrl.hash &&
        signalUrl.href.replace(/\/$/, "") === signalBase;
      if (!signalShapeOk) throw new Error("This QR does not use the signaling service for this PhoneBridge site");
      if (signalUrl.origin !== root.location.origin) {
        const error = new Error("This QR expects the PhoneBridge signaling service at " + signalUrl.origin + ", but this page is " + root.location.origin);
        error.qrOrigin = signalUrl.origin;
        error.pageOrigin = root.location.origin;
        error.recoverUrl = signalUrl.origin + "/";
        throw error;
      }
      android.fingerprint = fingerprint;
      return android;
    }

    async signalingRequest(android, stage, method, body) {
      const base = new URL(android.signalUrl);
      const url = base.origin + base.pathname.replace(/\/$/, "") + "/rooms/" + encodeURIComponent(android.pairingId) + "/" + stage;
      const response = await root.fetch(url, {
        method: method,
        cache: "no-store",
        credentials: "omit",
        redirect: "error",
        signal: this.signalAbort ? this.signalAbort.signal : undefined,
        headers: Object.assign({ Authorization: "Bearer " + android.token }, body ? { "Content-Type": "application/json" } : {}),
        body: body ? JSON.stringify(body) : undefined
      });
      if (response.status === 204) return null;
      let result = {};
      try { result = await response.json(); } catch (_) { }
      if (!response.ok) throw new Error(result.error || "The secure signaling service rejected this request");
      return result;
    }

    async pollForAnswer(android) {
      const deadline = Date.now() + 105_000;
      while (Date.now() < deadline) {
        if (this.cancelled || !this.session) throw new DOMException("Pairing was cancelled", "AbortError");
        const result = await this.signalingRequest(android, "answer", "GET");
        if (result && result.answer) return result.answer;
        await new Promise((resolve) => root.setTimeout(resolve, 900));
      }
      throw new Error("No Android answer arrived before the one-time pairing request expired. Show a fresh QR and retry.");
    }

    async createOffer(pairingQr, userApproved) {
      const android = await this.verifyPairingQr(pairingQr);
      if (userApproved !== true) throw new Error("Confirm the Android identity on the iPhone before pairing");
      this.closeConnection();
      this.cancelled = false;
      this.signalAbort = new root.AbortController();
      this.androidQr = android;
      this.pairingToken = android.token;
      this.setPhase("negotiating");
      try {
        const identity = await this.ensureIdentity();
        const androidKeyBytes = fromBase64url(android.androidKey);
        const tokenBytes = fromBase64url(android.token);
        const agreementKey = await root.crypto.subtle.importKey("raw", androidKeyBytes, { name: "ECDH", namedCurve: "P-256" }, false, []);
        const sharedSecret = new Uint8Array(await root.crypto.subtle.deriveBits({ name: "ECDH", public: agreementKey }, identity.agreementPrivate, 256));
        const prk = await hmac(tokenBytes, sharedSecret);
        const info = utf8("SecondPhoneBridge.WebRTC.v1|" + android.pairingId);
        const infoWithCounter = new Uint8Array(info.length + 1);
        infoWithCounter.set(info);
        infoWithCounter[info.length] = 1;
        const rootKey = await hmac(prk, infoWithCounter);
        const clientToAndroid = await hmac(rootKey.slice(0, 32), utf8("client-to-android"));
        const androidToClient = await hmac(rootKey.slice(0, 32), utf8("android-to-client"));
        const peer = new root.RTCPeerConnection({ iceServers: [], iceTransportPolicy: "all", bundlePolicy: "max-bundle" });
        this.peer = peer;
        peer.onconnectionstatechange = () => this.handlePeerState(peer.connectionState);
        peer.oniceconnectionstatechange = () => this.handleIceState(peer.iceConnectionState);
        const channel = peer.createDataChannel("phonebridge-secure-v1", { ordered: true });
        this.attachChannel(channel);

        const offer = await peer.createOffer();
        await peer.setLocalDescription(offer);
        await this.waitForIce(peer, 20_000);
        const sdp = peer.localDescription && peer.localDescription.sdp;
        if (!sdp || sdp.length > 48_000) throw new Error("The direct Wi-Fi offer is missing or too large");
        if (/\btyp relay\b/i.test(sdp)) throw new Error("A relay candidate was detected; relay connections are not allowed");
        const expiresAt = Date.now() + 90_000;
        const clientName = identity.clientName.slice(0, 64);
        const digest = await root.crypto.subtle.digest("SHA-256", utf8(sdp));
        const signedBytes = makeSignatureBytes("offer", android.pairingId, android.token, android.androidKey, identity.signingPublic, identity.agreementPublic, expiresAt, clientName, sdp, digest);
        const signature = base64url(new Uint8Array(await root.crypto.subtle.sign({ name: "ECDSA", hash: "SHA-256" }, identity.signingPrivate, signedBytes)));
        const payload = {
          v: VERSION,
          kind: "spb-wifi-offer",
          pairingId: android.pairingId,
          token: android.token,
          androidKey: android.androidKey,
          clientKey: identity.signingPublic,
          clientAgreeKey: identity.agreementPublic,
          clientName: clientName,
          expiresAt: expiresAt,
          sdp: sdp,
          signature: signature
        };
        this.session = {
          pairingId: android.pairingId,
          token: android.token,
          expiresAt: expiresAt,
          androidKey: android.androidKey,
          clientKey: identity.signingPublic,
          clientAgreeKey: identity.agreementPublic,
          clientName: clientName,
          clientToAndroid: clientToAndroid,
          androidToClient: androidToClient,
          sentSequence: 0,
          receivedSequence: 0,
          authenticated: false,
          clientNonce: "",
          androidNonce: "",
          lastPacket: Date.now()
        };
        await this.signalingRequest(android, "offer", "POST", { pairing: android, offer: payload });
        this.setPhase("offerReady");
        const answer = await this.pollForAnswer(android);
        await this.acceptAnswer(answer);
        return true;
      } catch (error) {
        if (!this.cancelled) this.fail(error.message || "Could not create the direct Wi-Fi offer");
        throw error;
      }
    }

    waitForIce(peer, timeoutMs) {
      if (peer.iceGatheringState === "complete") return Promise.resolve();
      return new Promise((resolve, reject) => {
        const timeout = root.setTimeout(() => finish(new Error("Direct Wi-Fi signaling timed out. Keep both phones on the same Wi-Fi and retry.")), timeoutMs);
        const changed = () => {
          if (peer.iceGatheringState === "complete") finish();
        };
        const finish = (error) => {
          root.clearTimeout(timeout);
          peer.removeEventListener("icegatheringstatechange", changed);
          if (error) reject(error); else resolve();
        };
        peer.addEventListener("icegatheringstatechange", changed);
      });
    }

    async acceptAnswer(answer) {
      if (!this.peer || !this.session || !this.androidQr || !this.identity) throw new Error("Start a fresh pairing from the Android QR first");
      const current = this.session;
      if (answer.kind !== "spb-wifi-answer" || answer.pairingId !== current.pairingId || answer.token !== current.token ||
          answer.androidKey !== current.androidKey || answer.clientKey !== current.clientKey || answer.clientAgreeKey !== current.clientAgreeKey) {
        throw new Error("The Android answer does not match this pairing attempt");
      }
      if (!Number.isSafeInteger(answer.expiresAt)) throw new Error("The Android answer has an invalid expiry");
      if (typeof answer.sdp !== "string" || !answer.sdp || answer.sdp.length > 48_000) throw new Error("The Android answer is missing or too large");
      if (/\btyp relay\b/i.test(answer.sdp)) throw new Error("A relay candidate was detected; relay connections are not allowed");
      const androidKey = await root.crypto.subtle.importKey("raw", fromBase64url(current.androidKey), { name: "ECDSA", namedCurve: "P-256" }, false, ["verify"]);
      const digest = await root.crypto.subtle.digest("SHA-256", utf8(answer.sdp));
      const signedBytes = makeSignatureBytes("answer", current.pairingId, current.token, current.androidKey, current.clientKey, current.clientAgreeKey, answer.expiresAt, current.clientName, answer.sdp, digest);
      const verified = await root.crypto.subtle.verify({ name: "ECDSA", hash: "SHA-256" }, androidKey, fromBase64url(answer.signature), signedBytes);
      if (!verified) throw new Error("The Android answer signature is invalid");
      this.androidAddresses = hostCandidateAddresses(answer.sdp);
      this.setPhase("authenticating");
      this.startLinkSetupTimeout();
      await this.peer.setRemoteDescription({ type: "answer", sdp: answer.sdp });
      return true;
    }

    startLinkSetupTimeout() {
      this.clearLinkSetupTimeout();
      this.linkSetupTimer = root.setTimeout(() => {
        this.linkSetupTimer = 0;
        const session = this.session;
        if (this.phase !== "authenticating" || !session || session.authenticated) return;
        const peer = this.peer;
        const channel = this.channel;
        const states = "WebRTC " + (peer ? peer.connectionState : "unavailable") +
          ", ICE " + (peer ? peer.iceConnectionState : "unavailable") +
          ", data channel " + (channel ? channel.readyState : "unavailable");
        if (channel && channel.readyState === "open") {
          this.fail("The secure Wi-Fi data channel opened, but mutual authentication did not finish within 60 seconds (" + states + "). Keep both apps open and retry with a fresh Android QR. If it repeats, share this status with support.");
          return;
        }
        this.fail("Direct Wi-Fi connection did not finish within 60 seconds (" + states + "). " + this.directWiFiFailure() + " Check that both phones use the same trusted Wi-Fi and that guest/client isolation is off.");
      }, LINK_SETUP_TIMEOUT_MS);
    }

    clearLinkSetupTimeout() {
      if (!this.linkSetupTimer) return;
      root.clearTimeout(this.linkSetupTimer);
      this.linkSetupTimer = 0;
    }

    attachChannel(channel) {
      this.channel = channel;
      channel.onopen = () => this.beginAuthentication();
      channel.onmessage = (event) => {
        const data = event.data;
        // WebCrypto decrypts asynchronously: queue packets so a burst of fragments is checked
        // against sequence numbers one at a time instead of racing ahead of the last decrypt.
        const run = () => {
          if (this.channel !== channel) return undefined;
          return this.handleMessage(data);
        };
        this.receiveQueue = this.receiveQueue.then(run, run).catch(function () {});
      };
      channel.onerror = () => {
        const states = this.peer ? " (connection " + this.peer.connectionState + ", ICE " + this.peer.iceConnectionState + ")" : "";
        if (this.phase === "connected") this.fail("The direct Wi-Fi data channel failed" + states);
        else this.fail(this.directWiFiFailure() + states);
      };
      channel.onclose = () => {
        if (this.phase === "connected" || this.phase === "authenticating") this.fail("The secure Wi-Fi data channel closed");
      };
      if (channel.readyState === "open") this.beginAuthentication();
    }

    directWiFiFailure() {
      const addresses = this.androidAddresses.slice(0, 4);
      const offered = addresses.length
        ? "Android offered " + addresses.join(", ") + " but this iPhone got no reply there."
        : "Android's direct answer offered no network address.";
      return "Direct Wi-Fi ICE negotiation failed. " + offered +
        " If this iPhone is connected to the Android phone's own hotspot, connect Android to the iPhone's Personal Hotspot instead, or join both phones to the same Wi-Fi router.";
    }

    async beginAuthentication() {
      const session = this.session;
      if (!session || this.startingAuth || session.authenticated || !this.channel || this.channel.readyState !== "open") return;
      this.startingAuth = true;
      try {
        session.clientNonce = base64url(randomBytes(24));
        const proof = await hmac(session.clientToAndroid, utf8("auth-init|1|" + session.pairingId + "|" + session.token + "|" + session.clientKey + "|" + session.clientAgreeKey + "|" + session.clientNonce));
        this.sendPlain({ v: VERSION, type: "auth.init", pairingId: session.pairingId, token: session.token, clientKey: session.clientKey, clientAgreeKey: session.clientAgreeKey, clientNonce: session.clientNonce, proof: base64url(proof) });
        session.lastPacket = Date.now();
        this.startHeartbeatMonitor();
      } catch (error) {
        this.fail(error.message || "Could not start peer authentication");
      } finally {
        this.startingAuth = false;
      }
    }

    async handleMessage(data) {
      let packet;
      try { packet = JSON.parse(typeof data === "string" ? data : new TextDecoder().decode(data)); }
      catch (_) { this.fail("The Wi-Fi peer sent an invalid protocol packet"); return; }
      const session = this.session;
      if (!session || !packet || packet.v !== VERSION) { this.fail("The Wi-Fi peer used an unsupported protocol version"); return; }
      try {
        if (!session.authenticated) {
          if (packet.type === "auth.ack") { await this.handleAuthAck(packet); return; }
          if (packet.type === "auth.ready") { await this.handleAuthReady(packet); return; }
          throw new Error("Authentication is required before the link can be shown as connected");
        }
        if (packet.type !== "secure" || packet.seq !== session.receivedSequence + 1) throw new Error("A replayed or out-of-order Wi-Fi packet was rejected");
        const iv = fromBase64url(packet.iv);
        if (iv.length !== 12) throw new Error("Invalid encrypted packet nonce");
        const key = await root.crypto.subtle.importKey("raw", session.androidToClient, { name: "AES-GCM" }, false, ["decrypt"]);
        const aad = utf8(APP_PROTOCOL + "|" + session.pairingId + "|android-to-client|" + packet.seq);
        const plain = await root.crypto.subtle.decrypt({ name: "AES-GCM", iv: iv, additionalData: aad, tagLength: 128 }, key, fromBase64url(packet.data));
        session.receivedSequence = packet.seq;
        session.lastPacket = Date.now();
        const message = JSON.parse(new TextDecoder().decode(plain));
        if (message.v !== VERSION) throw new Error("Unsupported encrypted protocol message");
        if (message.type === "heartbeat") this.sendSecure({ v: VERSION, type: "heartbeat.ack", nonce: message.nonce }).catch((error) => this.fail(error.message));
        else if (message.type === "heartbeat.ack") return;
        else if (message.type === "pair.revoke.ack") {
          if (this.revokeWaiter) this.revokeWaiter(true);
          this.revokeWaiter = null;
        } else if (message.type === "bridge.fragment") {
          this.handleAppFragment(message);
        } else {
          try { this.onMessage(message); } catch (_) { /* UI errors must not break the authenticated transport. */ }
        }
      } catch (error) {
        this.fail(error.message || "Could not authenticate the Wi-Fi peer");
      }
    }

    async handleAuthAck(packet) {
      const session = this.session;
      if (!session || packet.pairingId !== session.pairingId || packet.token !== session.token || packet.androidKey !== session.androidKey || packet.clientNonce !== session.clientNonce) {
        throw new Error("The Android authentication response does not match this pairing");
      }
      session.androidNonce = packet.androidNonce;
      const expected = await hmac(session.androidToClient, utf8("auth-ack|1|" + session.pairingId + "|" + session.token + "|" + session.clientKey + "|" + session.clientAgreeKey + "|" + session.clientNonce + "|" + session.androidNonce + "|" + session.androidKey));
      if (!equalBytes(expected, fromBase64url(packet.proof))) throw new Error("The Android authentication proof is invalid");
      session.lastPacket = Date.now();
      const proof = await hmac(session.clientToAndroid, utf8("auth-confirm|1|" + session.pairingId + "|" + session.token + "|" + session.clientNonce + "|" + session.androidNonce));
      this.sendPlain({ v: VERSION, type: "auth.confirm", proof: base64url(proof) });
    }

    async handleAuthReady(packet) {
      const session = this.session;
      if (!session || packet.pairingId !== session.pairingId || packet.token !== session.token || packet.androidKey !== session.androidKey) {
        throw new Error("The final Android authentication response does not match this pairing");
      }
      const expected = await hmac(session.androidToClient, utf8("auth-ready|1|" + session.pairingId + "|" + session.token + "|" + session.clientNonce + "|" + session.androidNonce + "|" + session.androidKey));
      if (!equalBytes(expected, fromBase64url(packet.proof))) throw new Error("The final Android authentication proof is invalid");
      session.authenticated = true;
      this.clearLinkSetupTimeout();
      session.lastPacket = Date.now();
      this.pairedAndroid = { id: "paired-android", pairingId: session.pairingId, androidKey: session.androidKey, deviceName: this.androidQr.deviceName, pairedAt: Date.now() };
      try { await writeRecord(this.pairedAndroid); } catch (_) { /* The live channel remains authenticated; reconnect may require pairing again. */ }
      this.setPhase("connected");
      this.deleteRoom(this.androidQr);
      this.startHeartbeatMonitor();
    }

    sendPlain(packet) {
      if (!this.channel || this.channel.readyState !== "open") throw new Error("The direct Wi-Fi channel is not open");
      this.channel.send(JSON.stringify(packet));
    }

    sendSecure(message) {
      const operation = async () => {
        const session = this.session;
        if (!session || !session.authenticated || !this.channel || this.channel.readyState !== "open") return false;
        const sequence = ++session.sentSequence;
        const iv = randomBytes(12);
        const key = await root.crypto.subtle.importKey("raw", session.clientToAndroid, { name: "AES-GCM" }, false, ["encrypt"]);
        const aad = utf8(APP_PROTOCOL + "|" + session.pairingId + "|client-to-android|" + sequence);
        const data = await root.crypto.subtle.encrypt({ name: "AES-GCM", iv: iv, additionalData: aad, tagLength: 128 }, key, utf8(JSON.stringify(message)));
        if (this.session !== session || !this.channel || this.channel.readyState !== "open") return false;
        this.sendPlain({ v: VERSION, type: "secure", seq: sequence, iv: base64url(iv), data: base64url(new Uint8Array(data)) });
        return true;
      };
      const queued = this.sendQueue.then(operation, operation);
      this.sendQueue = queued.then(() => undefined, () => undefined);
      return queued;
    }

    async sendAppMessage(message) {
      if (!this.session || !this.session.authenticated || !this.channel || this.channel.readyState !== "open") {
        throw new Error("The secure Wi-Fi connection is not open");
      }
      const bytes = utf8(JSON.stringify(message));
      if (bytes.byteLength > MAX_APP_MESSAGE_BYTES) throw new Error("The Android request is too large");
      if (bytes.byteLength <= APP_FRAGMENT_BYTES) {
        if (!await this.sendSecure(message)) throw new Error("The secure Wi-Fi connection closed during the request");
        return true;
      }
      const count = Math.ceil(bytes.byteLength / APP_FRAGMENT_BYTES);
      if (count > 4096) throw new Error("The Android request needs too many chunks");
      const id = base64url(randomBytes(12));
      for (let index = 0; index < count; index += 1) {
        const start = index * APP_FRAGMENT_BYTES;
        const end = Math.min(bytes.byteLength, start + APP_FRAGMENT_BYTES);
        const sent = await this.sendSecure({
          v: VERSION,
          type: "bridge.fragment",
          id: id,
          index: index,
          count: count,
          data: base64url(bytes.subarray(start, end))
        });
        if (!sent) throw new Error("The secure Wi-Fi connection closed during the request");
      }
      return true;
    }

    handleAppFragment(packet) {
      const id = String(packet.id || "");
      if (!/^[A-Za-z0-9_-]{8,64}$/.test(id)) throw new Error("Invalid encrypted message fragment id");
      const count = packet.count;
      const index = packet.index;
      if (!Number.isInteger(count) || count < 1 || count > 4096 || !Number.isInteger(index) || index < 0 || index >= count) {
        throw new Error("Invalid encrypted message fragment range");
      }
      const part = fromBase64url(packet.data);
      if (part.byteLength > APP_FRAGMENT_BYTES) throw new Error("Encrypted message fragment is too large");
      let entry = this.fragments.get(id);
      if (!entry) {
        if (this.fragments.size >= 16) throw new Error("Too many incomplete encrypted messages");
        entry = { count: count, parts: new Array(count), received: 0 };
        this.fragments.set(id, entry);
      }
      if (entry.count !== count || entry.parts[index] !== undefined) {
        throw new Error("Replayed or mismatched encrypted message fragment");
      }
      entry.parts[index] = part;
      entry.received += 1;
      if (entry.received !== count) return;
      this.fragments.delete(id);
      let length = 0;
      for (const item of entry.parts) {
        if (!item) throw new Error("Missing encrypted message fragment");
        length += item.byteLength;
      }
      if (length > MAX_APP_MESSAGE_BYTES) throw new Error("Encrypted Android message is too large");
      const combined = new Uint8Array(length);
      let offset = 0;
      for (const item of entry.parts) {
        combined.set(item, offset);
        offset += item.byteLength;
      }
      let message;
      try { message = JSON.parse(new TextDecoder().decode(combined)); }
      catch (_) { throw new Error("The Android companion sent an invalid encrypted message"); }
      if (!message || message.v !== VERSION) throw new Error("Unsupported encrypted Android message");
      try { this.onMessage(message); } catch (_) { /* UI errors must not break the authenticated transport. */ }
    }

    startHeartbeatMonitor() {
      if (this.heartbeatTimer) root.clearInterval(this.heartbeatTimer);
      this.heartbeatTimer = root.setInterval(() => {
        const session = this.session;
        if (!session) return;
        const age = Date.now() - session.lastPacket;
        if ((!session.authenticated && age > 90_000) || (session.authenticated && age > 30_000)) {
          this.fail(session.authenticated ? "Wi-Fi heartbeat timed out; reconnect with a fresh Android QR" : "Wi-Fi authentication timed out; scan a fresh QR and retry");
          return;
        }
        if (session.authenticated) this.sendSecure({ v: VERSION, type: "heartbeat", nonce: base64url(randomBytes(12)) }).catch((error) => this.fail(error.message));
      }, 10_000);
    }

    handlePeerState(state) {
      if (state === "failed") {
        this.fail(this.phase === "connected" ? "The direct Wi-Fi connection was lost" : this.directWiFiFailure());
      } else if (state === "closed") {
        this.fail("The direct Wi-Fi connection was lost");
      }
      if (state === "disconnected") {
        if (this.disconnectTimer) root.clearTimeout(this.disconnectTimer);
        this.disconnectTimer = root.setTimeout(() => {
          if (this.peer && this.peer.connectionState === "disconnected") this.fail("Wi-Fi dropped; reconnect with a fresh Android QR");
        }, 8_000);
      } else if (state === "connected" && this.disconnectTimer) {
        root.clearTimeout(this.disconnectTimer);
        this.disconnectTimer = 0;
      }
    }

    handleIceState(state) {
      if (state === "failed") this.fail(this.directWiFiFailure());
    }

    deleteRoom(android) {
      if (!android || !root.fetch) return Promise.resolve();
      const base = new URL(android.signalUrl);
      const url = base.origin + base.pathname.replace(/\/$/, "") + "/rooms/" + encodeURIComponent(android.pairingId) + "/offer";
      return root.fetch(url, {
        method: "DELETE",
        cache: "no-store",
        credentials: "omit",
        keepalive: true,
        headers: { Authorization: "Bearer " + android.token }
      }).catch(function () {});
    }

    closeConnection() {
      const previousAndroid = this.androidQr;
      this.cancelled = true;
      if (this.signalAbort) this.signalAbort.abort();
      this.signalAbort = null;
      if (previousAndroid) this.deleteRoom(previousAndroid);
      if (this.heartbeatTimer) root.clearInterval(this.heartbeatTimer);
      if (this.disconnectTimer) root.clearTimeout(this.disconnectTimer);
      this.heartbeatTimer = 0;
      this.disconnectTimer = 0;
      this.clearLinkSetupTimeout();
      this.startingAuth = false;
      if (this.channel) {
        this.channel.onopen = null;
        this.channel.onmessage = null;
        this.channel.onerror = null;
        this.channel.onclose = null;
        try { this.channel.close(); } catch (_) { }
      }
      this.channel = null;
      if (this.peer) {
        this.peer.onconnectionstatechange = null;
        this.peer.oniceconnectionstatechange = null;
        try { this.peer.close(); } catch (_) { }
      }
      this.peer = null;
      this.session = null;
      this.androidQr = null;
      this.androidAddresses = [];
      this.pairingToken = null;
      this.fragments.clear();
      this.receiveQueue = Promise.resolve();
    }

    fail(message) {
      this.closeConnection();
      this.setPhase("error", message);
    }

    disconnect() {
      this.closeConnection();
      this.setPhase("disconnected");
    }

    async forget() {
      let revoked = false;
      if (this.phase === "connected" && this.session && this.channel && this.channel.readyState === "open") {
        revoked = await new Promise((resolve) => {
          let settled = false;
          const finish = (result) => {
            if (settled) return;
            settled = true;
            this.revokeWaiter = null;
            root.clearTimeout(timeout);
            resolve(result);
          };
          this.revokeWaiter = finish;
          const timeout = root.setTimeout(() => finish(false), 1800);
          this.sendSecure({ v: VERSION, type: "pair.revoke", clientKey: this.session.clientKey }).catch(() => finish(false));
        });
      }
      this.closeConnection();
      await Promise.all([deleteRecord("identity"), deleteRecord("paired-android")]);
      this.identity = null;
      this.pairedAndroid = null;
      this.setPhase("disconnected");
      return { remoteRevoked: revoked };
    }
  }

  const api = {
    WifiTransport: WifiTransport,
    protocol: {
      VERSION: VERSION,
      base64url: base64url,
      fromBase64url: fromBase64url,
      decodeSignal: decodeSignal,
      encodeSignal: encodeSignal,
      classifyPairingQr: classifyPairingQr,
      hostCandidateAddresses: hostCandidateAddresses,
      makeSignatureBytes: makeSignatureBytes,
      equalBytes: equalBytes
    }
  };
  root.PhoneBridgeWifi = api;
  if (typeof module !== "undefined" && module.exports) module.exports = api;
})(typeof window !== "undefined" ? window : globalThis);
