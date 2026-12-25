"use strict";

const http = require("node:http");
const fs = require("node:fs");
const path = require("node:path");
const crypto = require("node:crypto");
const { URL } = require("node:url");

const ROOT = __dirname;
const API_PREFIX = "/api/v1";
const ROOM_TTL_SECONDS = 150;
const MAX_BODY_BYTES = 120 * 1024;
const MAX_SDP_BYTES = 48 * 1024;
const PROTOCOL = "PhoneBridge.WebRTC.v1";
const MIME_TYPES = {
  ".css": "text/css; charset=utf-8",
  ".html": "text/html; charset=utf-8",
  ".ico": "image/x-icon",
  ".js": "text/javascript; charset=utf-8",
  ".json": "application/json; charset=utf-8",
  ".manifest": "application/manifest+json; charset=utf-8",
  ".png": "image/png",
  ".svg": "image/svg+xml",
  ".txt": "text/plain; charset=utf-8",
  ".webmanifest": "application/manifest+json; charset=utf-8"
};

function jsonResponse(response, status, payload) {
  response.writeHead(status, {
    "Cache-Control": "no-store",
    "Content-Type": "application/json; charset=utf-8",
    "X-Content-Type-Options": "nosniff"
  });
  response.end(JSON.stringify(payload));
}

function fail(status, message) {
  const error = new Error(message);
  error.status = status;
  return error;
}

function base64url(bytes) {
  return Buffer.from(bytes).toString("base64url");
}

function decodeBase64url(value, expectedLength) {
  if (typeof value !== "string" || !/^[A-Za-z0-9_-]+$/.test(value)) throw fail(400, "Invalid base64url data");
  const bytes = Buffer.from(value, "base64url");
  if (bytes.toString("base64url") !== value || (expectedLength && bytes.length !== expectedLength)) throw fail(400, "Invalid encoded key or token");
  return bytes;
}

function sha256(value) {
  return crypto.createHash("sha256").update(value).digest();
}

function publicKeyFromRaw(value) {
  const raw = decodeBase64url(value, 65);
  if (raw[0] !== 4) throw fail(400, "Invalid P-256 public key");
  return crypto.createPublicKey({
    key: { kty: "EC", crv: "P-256", x: base64url(raw.subarray(1, 33)), y: base64url(raw.subarray(33, 65)) },
    format: "jwk"
  });
}

function pairingSignatureInput(pairing) {
  return [PROTOCOL, "pair", pairing.pairingId, pairing.token, pairing.androidKey, String(pairing.expiresAt), pairing.deviceName, pairing.signalUrl].join("|");
}

function signalSignatureInput(kind, signal) {
  const sdpHash = base64url(sha256(signal.sdp));
  return [PROTOCOL, kind, signal.pairingId, signal.token, signal.androidKey, signal.clientKey, signal.clientAgreeKey, String(signal.expiresAt), signal.clientName, sdpHash].join("|");
}

function verifySignature(publicKey, message, signature) {
  try {
    const raw = decodeBase64url(signature, 64);
    return crypto.verify("sha256", Buffer.from(message, "utf8"), { key: publicKey, dsaEncoding: "ieee-p1363" }, raw);
  } catch (_) {
    return false;
  }
}

function validatePairing(pairing, requestOrigin) {
  if (!pairing || pairing.v !== 1 || pairing.kind !== "spb-wifi-pair") throw fail(400, "This is not a PhoneBridge pairing QR");
  if (typeof pairing.pairingId !== "string" || !/^[a-f0-9]{16}$/i.test(pairing.pairingId)) throw fail(400, "Invalid pairing id");
  if (typeof pairing.deviceName !== "string" || !pairing.deviceName.trim() || pairing.deviceName.length > 64) throw fail(400, "Invalid Android device name");
  if (!Number.isSafeInteger(pairing.expiresAt)) throw fail(400, "Invalid pairing expiry");
  decodeBase64url(pairing.token, 32);
  const key = publicKeyFromRaw(pairing.androidKey);
  let signalUrl;
  try { signalUrl = new URL(pairing.signalUrl); } catch (_) { throw fail(400, "Invalid signaling service address"); }
  if (signalUrl.protocol !== "https:" || signalUrl.username || signalUrl.password || signalUrl.search || signalUrl.hash || signalUrl.pathname.replace(/\/$/, "") !== API_PREFIX) {
    throw fail(400, "The pairing QR has an unsafe signaling service address");
  }
  const allowedOrigins = Array.isArray(requestOrigin) ? requestOrigin : [requestOrigin].filter(Boolean);
  if (allowedOrigins.length && !allowedOrigins.includes(signalUrl.origin)) throw fail(400, "The QR belongs to a different signaling service");
  if (!verifySignature(key, pairingSignatureInput(pairing), pairing.signature)) throw fail(400, "The Android pairing QR signature is invalid");
  return { key, signalUrl };
}

// A reverse proxy may rewrite the Host header, so the site's own origin is taken from
// X-Forwarded-Host/X-Forwarded-Proto when present, with the received Host as a fallback.
function requestOrigins(headers) {
  const candidates = [];
  const first = (name) => String(headers[name] || "").split(",")[0].trim();
  const forwardedProto = first("x-forwarded-proto") || "https";
  const forwardedHost = first("x-forwarded-host");
  if (forwardedHost) candidates.push(forwardedProto + "://" + forwardedHost);
  const host = first("host");
  if (host && !candidates.includes("https://" + host)) candidates.push("https://" + host);
  return candidates;
}

function validateSignal(signal, expectedKind, pairing, androidKey, expectedClient) {
  if (!signal || signal.v !== 1 || signal.kind !== "spb-wifi-" + expectedKind) throw fail(400, "Invalid WebRTC signaling payload");
  if (signal.pairingId !== pairing.pairingId || signal.token !== pairing.token || signal.androidKey !== pairing.androidKey) throw fail(400, "Signaling payload does not match the Android pairing QR");
  if (!Number.isSafeInteger(signal.expiresAt) || typeof signal.sdp !== "string" || !signal.sdp || Buffer.byteLength(signal.sdp, "utf8") > MAX_SDP_BYTES || /\btyp relay\b/i.test(signal.sdp)) {
    throw fail(400, "The direct WebRTC signal is missing, too large or contains a relay candidate");
  }
  if (typeof signal.clientKey !== "string" || typeof signal.clientAgreeKey !== "string" || typeof signal.clientName !== "string" || signal.clientName.length > 64) throw fail(400, "Invalid iPhone identity in signaling payload");
  decodeBase64url(signal.clientKey, 65);
  decodeBase64url(signal.clientAgreeKey, 65);
  const signer = expectedKind === "offer" ? publicKeyFromRaw(signal.clientKey) : androidKey;
  if (expectedKind === "answer" && expectedClient && (signal.clientKey !== expectedClient.clientKey || signal.clientAgreeKey !== expectedClient.clientAgreeKey || signal.clientName !== expectedClient.clientName)) {
    throw fail(400, "Android answer does not match the signed iPhone offer");
  }
  if (!verifySignature(signer, signalSignatureInput(expectedKind, signal), signal.signature)) throw fail(400, "The WebRTC signaling signature is invalid");
}

function roomKey(pairingId, tokenHash) {
  return "spb:wifi:v1:" + pairingId + ":" + tokenHash;
}

class RedisRest {
  constructor(url, token, fetchImpl = fetch) {
    this.url = new URL(url);
    if (this.url.protocol !== "https:" || this.url.username || this.url.password) throw new Error("UPSTASH_REDIS_REST_URL must be an HTTPS URL");
    this.base = this.url.toString().replace(/\/$/, "");
    this.token = token;
    this.fetch = fetchImpl;
  }

  async command(...args) {
    const response = await this.fetch(this.base, {
      method: "POST",
      headers: { Authorization: "Bearer " + this.token, "Content-Type": "application/json" },
      body: JSON.stringify(args),
      signal: AbortSignal.timeout(5000)
    });
    if (!response.ok) throw new Error("Signaling storage returned HTTP " + response.status);
    const result = await response.json();
    if (result.error) throw new Error("Signaling storage command failed");
    return result.result;
  }
}

class MemoryRedis {
  constructor(now = () => Date.now()) {
    this.rooms = new Map();
    this.now = now;
  }

  prune() {
    const current = this.now();
    for (const [key, room] of this.rooms) {
      if (room.expiresAt <= current) this.rooms.delete(key);
    }
  }

  async command(...args) {
    this.prune();
    if (args[0] === "GET") {
      const room = this.rooms.get(args[1]);
      return room ? room.raw : null;
    }
    if (args[0] !== "EVAL") throw new Error("Unsupported in-memory signaling command");
    const script = args[1];
    const key = args[3];
    const values = args.slice(4);
    const existing = this.rooms.get(key);
    const raw = existing ? existing.raw : null;

    if (script === STORE_OFFER) {
      if (raw) return 0;
      this.rooms.set(key, { raw: values[0], expiresAt: this.now() + Number(values[1]) * 1000 });
      return 1;
    }
    if (script === READ_OFFER) {
      if (!raw) return "MISSING";
      const room = JSON.parse(raw);
      if (room.tokenHash !== values[0]) return "DENIED";
      if (!room.offer) return "WAIT";
      if (room.offerFetched) return "USED";
      room.offerFetched = true;
      existing.raw = JSON.stringify(room);
      return room.offer;
    }
    if (script === STORE_ANSWER) {
      if (!raw) return "MISSING";
      const room = JSON.parse(raw);
      if (room.tokenHash !== values[0]) return "DENIED";
      if (!room.offerFetched) return "NOT_READY";
      if (room.answer) return "USED";
      room.answer = values[1];
      existing.raw = JSON.stringify(room);
      return "OK";
    }
    if (script === READ_ANSWER) {
      if (!raw) return "MISSING";
      const room = JSON.parse(raw);
      if (room.tokenHash !== values[0]) return "DENIED";
      if (!room.answer) return "WAIT";
      if (room.answerFetched) return "USED";
      room.answerFetched = true;
      existing.raw = JSON.stringify(room);
      return room.answer;
    }
    if (script === DELETE_ROOM) {
      if (!raw) return 0;
      const room = JSON.parse(raw);
      if (room.tokenHash !== values[0]) return 0;
      this.rooms.delete(key);
      return 1;
    }
    throw new Error("Unexpected in-memory signaling script");
  }
}

const memoryRedis = new MemoryRedis();

// An invalid Redis configuration must not take pairing down: the server falls back to
// single-instance in-memory signaling and logs the problem. Runtime Redis failures after a
// successful configuration still fail loudly, because silently switching stores mid-pairing
// would break the one-time room semantics.
function makeRedis() {
  const url = (process.env.UPSTASH_REDIS_REST_URL || "").trim();
  const token = (process.env.UPSTASH_REDIS_REST_TOKEN || "").trim();
  if (!url && !token) return memoryRedis;
  if (!url || !token) {
    console.error("UPSTASH_REDIS_REST_URL and UPSTASH_REDIS_REST_TOKEN must both be set; using single-instance in-memory signaling.");
    return memoryRedis;
  }
  try {
    return new RedisRest(url, token);
  } catch (error) {
    console.error("The Upstash Redis configuration is invalid; using single-instance in-memory signaling instead.");
    return memoryRedis;
  }
}

async function readJson(request) {
  const chunks = [];
  let length = 0;
  for await (const chunk of request) {
    length += chunk.length;
    if (length > MAX_BODY_BYTES) throw fail(413, "Signaling payload is too large");
    chunks.push(chunk);
  }
  try { return JSON.parse(Buffer.concat(chunks).toString("utf8")); }
  catch (_) { throw fail(400, "Expected a JSON signaling payload"); }
}

function bearerToken(request) {
  const value = request.headers.authorization || "";
  const match = /^Bearer ([A-Za-z0-9_-]{43})$/.exec(value);
  if (!match) throw fail(401, "A valid one-time pairing token is required");
  decodeBase64url(match[1], 32);
  return match[1];
}

function withToken(signal, token) {
  return Object.assign({}, signal, { token });
}

function withoutToken(signal) {
  const copy = Object.assign({}, signal);
  delete copy.token;
  return copy;
}

async function redisEval(redis, script, key, ...args) {
  return redis.command("EVAL", script, "1", key, ...args);
}

const STORE_OFFER = [
  "local raw = redis.call('GET', KEYS[1])",
  "if raw then return 0 end",
  "redis.call('SET', KEYS[1], ARGV[1], 'EX', ARGV[2], 'NX')",
  "return 1"
].join("\n");

const READ_OFFER = [
  "local raw = redis.call('GET', KEYS[1])",
  "if not raw then return 'MISSING' end",
  "local room = cjson.decode(raw)",
  "if room.tokenHash ~= ARGV[1] then return 'DENIED' end",
  "if not room.offer then return 'WAIT' end",
  "if room.offerFetched then return 'USED' end",
  "room.offerFetched = true",
  "redis.call('SET', KEYS[1], cjson.encode(room), 'XX', 'KEEPTTL')",
  "return room.offer"
].join("\n");

const STORE_ANSWER = [
  "local raw = redis.call('GET', KEYS[1])",
  "if not raw then return 'MISSING' end",
  "local room = cjson.decode(raw)",
  "if room.tokenHash ~= ARGV[1] then return 'DENIED' end",
  "if not room.offerFetched then return 'NOT_READY' end",
  "if room.answer then return 'USED' end",
  "room.answer = ARGV[2]",
  "redis.call('SET', KEYS[1], cjson.encode(room), 'XX', 'KEEPTTL')",
  "return 'OK'"
].join("\n");

const READ_ANSWER = [
  "local raw = redis.call('GET', KEYS[1])",
  "if not raw then return 'MISSING' end",
  "local room = cjson.decode(raw)",
  "if room.tokenHash ~= ARGV[1] then return 'DENIED' end",
  "if not room.answer then return 'WAIT' end",
  "if room.answerFetched then return 'USED' end",
  "room.answerFetched = true",
  "redis.call('SET', KEYS[1], cjson.encode(room), 'XX', 'KEEPTTL')",
  "return room.answer"
].join("\n");

const DELETE_ROOM = [
  "local raw = redis.call('GET', KEYS[1])",
  "if not raw then return 0 end",
  "local room = cjson.decode(raw)",
  "if room.tokenHash ~= ARGV[1] then return 0 end",
  "return redis.call('DEL', KEYS[1])"
].join("\n");

function createAppServer(options = {}) {
  const staticRoot = options.staticRoot || ROOT;
  const redisFactory = options.redisFactory || makeRedis;
  const rateBuckets = new Map();
  const server = http.createServer(async (request, response) => {
    const origin = request.headers.origin;
    const publicOrigins = requestOrigins(request.headers);
    if (origin && !publicOrigins.includes(String(origin).trim())) {
      jsonResponse(response, 403, { error: "Cross-origin signaling is not allowed", expected: publicOrigins });
      return;
    }
    response.setHeader("X-Content-Type-Options", "nosniff");
    response.setHeader("Referrer-Policy", "no-referrer");
    response.setHeader("X-Frame-Options", "DENY");
    response.setHeader("Permissions-Policy", "camera=(self), microphone=(), geolocation=()");
    // The site is only reachable over HTTPS behind its proxy, so pin that for the shell.
    response.setHeader("Strict-Transport-Security", "max-age=31536000; includeSubDomains");
    const url = new URL(request.url, "http://localhost");

    if (url.pathname === "/healthz" && request.method === "GET") {
      jsonResponse(response, 200, { ok: true });
      return;
    }

    if (url.pathname.startsWith(API_PREFIX + "/")) {
      const address = String(request.headers["x-forwarded-for"] || request.socket.remoteAddress || "unknown").split(",")[0].trim();
      const now = Date.now();
      const bucket = rateBuckets.get(address) || { start: now, count: 0 };
      if (now - bucket.start >= 60_000) { bucket.start = now; bucket.count = 0; }
      bucket.count += 1;
      rateBuckets.set(address, bucket);
      if (bucket.count > 180) { jsonResponse(response, 429, { error: "Too many signaling requests. Wait briefly and retry." }); return; }
      if (rateBuckets.size > 5000) {
        for (const [key, value] of rateBuckets) if (now - value.start > 120_000) rateBuckets.delete(key);
      }
      try {
        if (request.method !== "GET" && request.method !== "POST" && request.method !== "DELETE") throw fail(405, "Method not allowed");
        const match = /^\/api\/v1\/rooms\/([a-f0-9]{16})\/(offer|answer)$/.exec(url.pathname);
        if (!match) throw fail(404, "Signaling endpoint not found");
        const pairingId = match[1];
        const stage = match[2];
        const token = bearerToken(request);
        const tokenHash = sha256(token).toString("hex");
        const key = roomKey(pairingId, tokenHash);
        const redis = redisFactory();

        if (request.method === "DELETE") {
          await redisEval(redis, DELETE_ROOM, key, tokenHash);
          jsonResponse(response, 200, { cancelled: true });
          return;
        }

        if (stage === "offer" && request.method === "POST") {
          const body = await readJson(request);
          const pairing = body && body.pairing;
          const offer = body && body.offer;
          const { key: androidKey, signalUrl } = validatePairing(pairing, publicOrigins);
          if (pairing.pairingId !== pairingId || pairing.token !== token || !publicOrigins.includes(signalUrl.origin)) throw fail(400, "Pairing authorization does not match this request");
          validateSignal(offer, "offer", pairing, androidKey);
          const room = {
            tokenHash,
            androidKey: pairing.androidKey,
            clientKey: offer.clientKey,
            clientAgreeKey: offer.clientAgreeKey,
            clientName: offer.clientName,
            offer: JSON.stringify(withoutToken(offer)),
            answer: null,
            offerFetched: false,
            answerFetched: false
          };
          const result = await redisEval(redis, STORE_OFFER, key, JSON.stringify(room), String(ROOM_TTL_SECONDS));
          if (Number(result) !== 1) throw fail(409, "This one-time pairing room already exists. Create a fresh Android QR.");
          jsonResponse(response, 201, { accepted: true, expiresIn: ROOM_TTL_SECONDS });
          return;
        }

        if (stage === "offer" && request.method === "GET") {
          const result = await redisEval(redis, READ_OFFER, key, tokenHash);
          if (result === "USED") throw fail(410, "This one-time offer was already used or expired");
          if (result === "DENIED") throw fail(401, "The pairing token is invalid");
          // MISSING means the iPhone has not posted its offer yet: Android polls this
          // endpoint while its QR is on screen, so an absent room must wait, not fail.
          if (result === "MISSING" || result === "WAIT") { response.writeHead(204, { "Cache-Control": "no-store" }); response.end(); return; }
          let offer;
          try { offer = JSON.parse(result); } catch (_) { throw fail(503, "The stored signaling data is invalid"); }
          jsonResponse(response, 200, { offer: withToken(offer, token) });
          return;
        }

        if (stage === "answer" && request.method === "POST") {
          const body = await readJson(request);
          const currentRaw = await redis.command("GET", key);
          if (!currentRaw) throw fail(410, "The one-time pairing room expired");
          let room;
          try { room = JSON.parse(currentRaw); } catch (_) { throw fail(503, "The stored signaling room is invalid"); }
          if (room.tokenHash !== tokenHash) throw fail(401, "The pairing token is invalid");
          if (!room.offerFetched) throw fail(409, "The iPhone offer has not been accepted by Android yet");
          const pairing = { pairingId, token, androidKey: room.androidKey };
          const answer = body && body.answer;
          validateSignal(answer, "answer", pairing, publicKeyFromRaw(room.androidKey), room);
          const result = await redisEval(redis, STORE_ANSWER, key, tokenHash, JSON.stringify(withoutToken(answer)));
          if (result === "MISSING") throw fail(410, "The one-time pairing room expired");
          if (result === "DENIED") throw fail(401, "The pairing token is invalid");
          if (result === "NOT_READY") throw fail(409, "Android has not accepted the offer yet");
          if (result !== "OK") throw fail(409, "The one-time answer was already submitted");
          jsonResponse(response, 201, { accepted: true });
          return;
        }

        if (stage === "answer" && request.method === "GET") {
          const result = await redisEval(redis, READ_ANSWER, key, tokenHash);
          if (result === "MISSING" || result === "USED") throw fail(410, "This one-time answer was already used or expired");
          if (result === "DENIED") throw fail(401, "The pairing token is invalid");
          if (result === "WAIT") { response.writeHead(204, { "Cache-Control": "no-store" }); response.end(); return; }
          let answer;
          try { answer = JSON.parse(result); } catch (_) { throw fail(503, "The stored signaling data is invalid"); }
          jsonResponse(response, 200, { answer: withToken(answer, token) });
          return;
        }
        throw fail(405, "Method not allowed");
      } catch (error) {
        const status = Number.isInteger(error.status) ? error.status : 503;
        if (status >= 500 && status !== 503) console.error("Signaling request failed");
        jsonResponse(response, status, { error: status === 503 && !error.status ? "Signaling storage is unavailable. Check the server configuration and retry." : (error.message || "Signaling request failed") });
      }
      return;
    }

    if (request.method !== "GET" && request.method !== "HEAD") {
      jsonResponse(response, 405, { error: "Method not allowed" });
      return;
    }
    let pathname;
    try { pathname = decodeURIComponent(url.pathname); }
    catch (_) { jsonResponse(response, 400, { error: "Invalid path" }); return; }
    const requested = pathname === "/" ? "/index.html" : pathname;
    const publicFiles = new Set([
      "/index.html", "/sample-preview.html", "/app.css", "/app.js", "/app-data.js",
      "/shell-copy.js", "/wifi-copy.js", "/wifi-transport.js", "/sw.js", "/manifest.webmanifest",
      "/vendor/jsQR.js"
    ]);
    const publicAsset = publicFiles.has(requested) || /^\/icons\/[A-Za-z0-9._-]+\.png$/.test(requested);
    const file = path.resolve(staticRoot, "." + requested);
    if (!publicAsset || !file.startsWith(path.resolve(staticRoot) + path.sep) || requested.includes("/.") || requested.includes("\\")) {
      jsonResponse(response, 404, { error: "Not found" });
      return;
    }
    fs.stat(file, (error, stat) => {
      if (error || !stat.isFile()) { jsonResponse(response, 404, { error: "Not found" }); return; }
      const headers = {
        "Cache-Control": requested === "/sw.js" ? "no-cache" : "public, max-age=300",
        "Content-Type": MIME_TYPES[path.extname(file).toLowerCase()] || "application/octet-stream",
        "Content-Length": stat.size
      };
      response.writeHead(200, headers);
      if (request.method === "HEAD") response.end(); else fs.createReadStream(file).pipe(response);
    });
  });
  return server;
}

if (require.main === module) {
  const port = Number(process.env.PORT || 8080);
  createAppServer().listen(port, "0.0.0.0", () => console.log("PhoneBridge server listening on " + port));
}

module.exports = {
  API_PREFIX,
  ROOM_TTL_SECONDS,
  MemoryRedis,
  RedisRest,
  createAppServer,
  pairingSignatureInput,
  publicKeyFromRaw,
  roomKey,
  signalSignatureInput,
  validatePairing,
  validateSignal
};
