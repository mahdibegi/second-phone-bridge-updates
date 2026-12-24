"use strict";

const assert = require("node:assert/strict");
const crypto = require("node:crypto");
const test = require("node:test");
const signaling = require("../server.js");

function base64url(value) {
  return Buffer.from(value).toString("base64url");
}

function identity() {
  const pair = crypto.generateKeyPairSync("ec", { namedCurve: "prime256v1" });
  const jwk = pair.publicKey.export({ format: "jwk" });
  const raw = Buffer.concat([Buffer.from([4]), Buffer.from(jwk.x, "base64url"), Buffer.from(jwk.y, "base64url")]);
  return { pair, raw: base64url(raw) };
}

function signature(pair, value) {
  return crypto.sign("sha256", Buffer.from(value), { key: pair.privateKey, dsaEncoding: "ieee-p1363" }).toString("base64url");
}

function makePairing(android, signalUrl = "https://bridge.example/api/v1") {
  const pairing = {
    v: 1,
    kind: "spb-wifi-pair",
    pairingId: "a1b2c3d4e5f60718",
    deviceName: "Android phone",
    androidKey: android.raw,
    token: base64url(crypto.randomBytes(32)),
    expiresAt: Date.now() + 120000,
    signalUrl: signalUrl
  };
  pairing.signature = signature(android.pair, signaling.pairingSignatureInput(pairing));
  return pairing;
}

function makeSignal(kind, signer, pairing, client) {
  const signal = {
    v: 1,
    kind: "spb-wifi-" + kind,
    pairingId: pairing.pairingId,
    token: pairing.token,
    androidKey: pairing.androidKey,
    clientKey: client.signer.raw,
    clientAgreeKey: client.agreement.raw,
    clientName: "PhoneBridge PWA",
    expiresAt: Date.now() + 90000,
    sdp: "v=0\r\na=candidate:local 1 udp 2122260223 192.168.1.9 54545 typ host\r\n"
  };
  signal.signature = signature(signer.pair, signaling.signalSignatureInput(kind, signal));
  return signal;
}

test("validates signed Android QR and rejects a modified identity or service URL", () => {
  const android = identity();
  const pairing = makePairing(android);
  assert.equal(signaling.validatePairing(pairing, "https://bridge.example").signalUrl.pathname, "/api/v1");
  assert.throws(() => signaling.validatePairing({ ...pairing, deviceName: "Other phone" }, "https://bridge.example"), /signature/i);
  assert.throws(() => signaling.validatePairing(pairing, "https://other.example"), /different signaling service/i);
});

test("validates signed offer and answer, and rejects relay candidates and changed SDPs", () => {
  const android = identity();
  const clientSigner = identity();
  const clientAgreement = identity();
  const pairing = makePairing(android);
  const client = { signer: clientSigner, agreement: clientAgreement };
  const offer = makeSignal("offer", clientSigner, pairing, client);
  signaling.validateSignal(offer, "offer", pairing, signaling.publicKeyFromRaw(pairing.androidKey));
  const answer = makeSignal("answer", android, pairing, client);
  signaling.validateSignal(answer, "answer", pairing, signaling.publicKeyFromRaw(pairing.androidKey), offer);
  assert.throws(() => signaling.validateSignal({ ...offer, sdp: offer.sdp + "a=candidate:relay typ relay" }, "offer", pairing, signaling.publicKeyFromRaw(pairing.androidKey)), /signature|relay/i);
  assert.throws(() => signaling.validateSignal({ ...answer, clientKey: clientAgreement.raw }, "answer", pairing, signaling.publicKeyFromRaw(pairing.androidKey), offer), /match|signature/i);
});

test("derives distinct opaque Redis room keys for each one-time token", () => {
  const id = "a1b2c3d4e5f60718";
  assert.notEqual(signaling.roomKey(id, "first"), signaling.roomKey(id, "second"));
  assert.equal(signaling.ROOM_TTL_SECONDS, 150);
});



class MemoryRedis {
  constructor() {
    this.values = new Map();
  }

  async command(...args) {
    if (args[0] === "GET") return this.values.get(args[1]) || null;
    assert.equal(args[0], "EVAL");
    const script = args[1];
    const key = args[3];
    const values = args.slice(4);
    const raw = this.values.get(key);

    if (script.includes("if raw then return 0 end")) {
      if (raw) return 0;
      this.values.set(key, values[0]);
      return 1;
    }
    if (script.includes("if not room.offer then return 'WAIT' end")) {
      if (!raw) return "MISSING";
      const room = JSON.parse(raw);
      if (room.tokenHash !== values[0]) return "DENIED";
      if (!room.offer) return "WAIT";
      if (room.offerFetched) return "USED";
      room.offerFetched = true;
      this.values.set(key, JSON.stringify(room));
      return room.offer;
    }
    if (script.includes("room.answer = ARGV[2]")) {
      if (!raw) return "MISSING";
      const room = JSON.parse(raw);
      if (room.tokenHash !== values[0]) return "DENIED";
      if (!room.offerFetched) return "NOT_READY";
      if (room.answer) return "USED";
      room.answer = values[1];
      this.values.set(key, JSON.stringify(room));
      return "OK";
    }
    if (script.includes("if not room.answer then return 'WAIT' end")) {
      if (!raw) return "MISSING";
      const room = JSON.parse(raw);
      if (room.tokenHash !== values[0]) return "DENIED";
      if (!room.answer) return "WAIT";
      if (room.answerFetched) return "USED";
      room.answerFetched = true;
      this.values.set(key, JSON.stringify(room));
      return room.answer;
    }
    if (script.includes("return redis.call('DEL', KEYS[1])")) {
      if (!raw) return 0;
      const room = JSON.parse(raw);
      if (room.tokenHash !== values[0]) return 0;
      this.values.delete(key);
      return 1;
    }
    throw new Error("Unexpected Redis script");
  }
}

async function startSignalingServer(t, redis) {
  const server = signaling.createAppServer({ redisFactory: () => redis });
  await new Promise((resolve) => server.listen(0, "127.0.0.1", resolve));
  const port = server.address().port;
  t.after(() => new Promise((resolve, reject) => {
    server.closeAllConnections();
    server.close((error) => error ? reject(error) : resolve());
  }));
  return {
    requestBase: `http://127.0.0.1:${port}`,
    publicOrigin: `https://127.0.0.1:${port}`
  };
}

test("Android polling for the offer before the iPhone posts one waits instead of failing", async (t) => {
  const redis = new MemoryRedis();
  const { requestBase, publicOrigin } = await startSignalingServer(t, redis);
  const android = identity();
  const pairing = makePairing(android, publicOrigin + "/api/v1");
  const response = await fetch(`${requestBase}/api/v1/rooms/${pairing.pairingId}/offer`, {
    headers: {
      Origin: publicOrigin,
      Authorization: "Bearer " + pairing.token
    }
  });
  assert.equal(response.status, 204);
  assert.equal(redis.values.size, 0);
});

test("one-time signaling room carries a signed offer and answer, then rejects repeat reads", async (t) => {
  const redis = new MemoryRedis();
  const { requestBase, publicOrigin } = await startSignalingServer(t, redis);
  const android = identity();
  const pairing = makePairing(android, publicOrigin + "/api/v1");
  const client = { signer: identity(), agreement: identity() };
  const offer = makeSignal("offer", client.signer, pairing, client);
  const roomUrl = `${requestBase}/api/v1/rooms/${pairing.pairingId}`;
  const headers = {
    Origin: publicOrigin,
    Authorization: "Bearer " + pairing.token,
    "Content-Type": "application/json"
  };

  let response = await fetch(roomUrl + "/offer", {
    method: "POST",
    headers,
    body: JSON.stringify({ pairing, offer })
  });
  assert.equal(response.status, 201);

  response = await fetch(roomUrl + "/offer", { headers });
  assert.equal(response.status, 200);
  assert.equal((await response.json()).offer.signature, offer.signature);
  response = await fetch(roomUrl + "/offer", { headers });
  assert.equal(response.status, 410);

  const answer = makeSignal("answer", android, pairing, client);
  response = await fetch(roomUrl + "/answer", {
    method: "POST",
    headers,
    body: JSON.stringify({ answer })
  });
  assert.equal(response.status, 201);

  response = await fetch(roomUrl + "/answer", { headers });
  assert.equal(response.status, 200);
  assert.equal((await response.json()).answer.signature, answer.signature);
  response = await fetch(roomUrl + "/answer", { headers });
  assert.equal(response.status, 410);

  response = await fetch(roomUrl + "/offer", { method: "DELETE", headers });
  assert.equal(response.status, 200);
  assert.equal((await response.json()).cancelled, true);
});

test("one-time signaling works without Redis credentials", async (t) => {
  const previousUrl = process.env.UPSTASH_REDIS_REST_URL;
  const previousToken = process.env.UPSTASH_REDIS_REST_TOKEN;
  delete process.env.UPSTASH_REDIS_REST_URL;
  delete process.env.UPSTASH_REDIS_REST_TOKEN;
  const { requestBase, publicOrigin } = await startSignalingServer(t, new signaling.MemoryRedis());
  t.after(() => {
    if (previousUrl !== undefined) process.env.UPSTASH_REDIS_REST_URL = previousUrl;
    if (previousToken !== undefined) process.env.UPSTASH_REDIS_REST_TOKEN = previousToken;
  });
  const android = identity();
  const pairing = makePairing(android, publicOrigin + "/api/v1");
  const client = { signer: identity(), agreement: identity() };
  const offer = makeSignal("offer", client.signer, pairing, client);
  const roomUrl = `${requestBase}/api/v1/rooms/${pairing.pairingId}`;
  const headers = {
    Origin: publicOrigin,
    Authorization: "Bearer " + pairing.token,
    "Content-Type": "application/json"
  };
  let response = await fetch(roomUrl + "/offer", {
    method: "POST",
    headers,
    body: JSON.stringify({ pairing, offer })
  });
  assert.equal(response.status, 201);
  response = await fetch(roomUrl + "/offer", { headers });
  assert.equal(response.status, 200);
  response = await fetch(roomUrl + "/offer", { headers });
  assert.equal(response.status, 410);
  response = await fetch(roomUrl + "/offer", { method: "DELETE", headers });
  assert.equal(response.status, 200);
});

test("an invalid Redis configuration falls back to in-memory signaling instead of failing", async (t) => {
  const previousUrl = process.env.UPSTASH_REDIS_REST_URL;
  const previousToken = process.env.UPSTASH_REDIS_REST_TOKEN;
  process.env.UPSTASH_REDIS_REST_URL = "not a valid https url";
  process.env.UPSTASH_REDIS_REST_TOKEN = "some-token";
  const { requestBase, publicOrigin } = await startSignalingServer(t, new signaling.MemoryRedis());
  t.after(() => {
    if (previousUrl !== undefined) process.env.UPSTASH_REDIS_REST_URL = previousUrl;
    else delete process.env.UPSTASH_REDIS_REST_URL;
    if (previousToken !== undefined) process.env.UPSTASH_REDIS_REST_TOKEN = previousToken;
    else delete process.env.UPSTASH_REDIS_REST_TOKEN;
  });
  const android = identity();
  const pairing = makePairing(android, publicOrigin + "/api/v1");
  const client = { signer: identity(), agreement: identity() };
  const offer = makeSignal("offer", client.signer, pairing, client);
  const headers = {
    Origin: publicOrigin,
    Authorization: "Bearer " + pairing.token,
    "Content-Type": "application/json"
  };
  let response = await fetch(`${requestBase}/api/v1/rooms/${pairing.pairingId}/offer`, {
    method: "POST",
    headers,
    body: JSON.stringify({ pairing, offer })
  });
  assert.equal(response.status, 201);
  response = await fetch(`${requestBase}/api/v1/rooms/${pairing.pairingId}/offer`, { headers });
  assert.equal(response.status, 200);
});

test("signaling rejects cross-origin browser requests before touching storage", async (t) => {
  const redis = new MemoryRedis();
  const { requestBase } = await startSignalingServer(t, redis);
  const response = await fetch(requestBase + "/api/v1/rooms/a1b2c3d4e5f60718/offer", {
    headers: { Origin: "https://attacker.example" }
  });
  assert.equal(response.status, 403);
  assert.equal(redis.values.size, 0);
});

test("a reverse proxy that rewrites Host still accepts same-site signaling", async (t) => {
  const redis = new MemoryRedis();
  const { requestBase } = await startSignalingServer(t, redis);
  const port = Number(new URL(requestBase).port);
  const rawRequest = (headers, body) => new Promise((resolve, reject) => {
    const request = require("node:http").request({
      host: "127.0.0.1", port, method: "POST", path: "/api/v1/rooms/0123456789abcdef/offer", headers
    }, (response) => {
      let data = "";
      response.on("data", (chunk) => { data += chunk; });
      response.on("end", () => resolve({ status: response.statusCode, body: data }));
    });
    request.on("error", reject);
    if (body) request.write(body);
    request.end();
  });
  // The proxy rewrites Host to an internal address and forwards the public host.
  const forwarded = await rawRequest({
    Host: "phonebridge-internal.cluster.local",
    "X-Forwarded-Host": "bridge.example",
    "X-Forwarded-Proto": "https",
    Origin: "https://bridge.example",
    Authorization: "Bearer " + "A".repeat(43),
    "Content-Type": "application/json"
  }, "{ not json }");
  assert.equal(forwarded.status, 400, "same-site signaling passes the origin gate");
  const rejected = await rawRequest({
    Host: "bridge.example",
    Origin: "https://attacker.example"
  }, "{}");
  assert.equal(rejected.status, 403);
});
