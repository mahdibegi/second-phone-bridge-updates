"use strict";

(function () {
  const DATA = window.PhoneBridgeData;
  const STORAGE_KEY = "phonebridge.pwa.workflows.v1";
  const LIVE_QUEUE_KEY = "phonebridge.pwa.live.queue.v1";
  const LANGUAGES = DATA.languages;
  const strings = DATA.strings;
  const wifiCopy = window.PhoneBridgeWifiCopy || {};
  const shellCopy = window.PhoneBridgeShellCopy || {};
  const SHELL_VERSION = "1.8.7";
  const wifiApi = window.PhoneBridgeWifi;
  const appView = document.getElementById("app-view");
  const tabbar = document.getElementById("tabbar");
  const toast = document.getElementById("toast");
  const mainTabs = ["home", "calls", "messages", "contacts", "settings"];
  const tabIcons = {
    home: '<path d="m3 10 9-7 9 7v10a1 1 0 0 1-1 1h-5v-6H9v6H4a1 1 0 0 1-1-1z"></path>',
    calls: '<path d="M5 4h4l2 5-2.5 1.6a12 12 0 0 0 5 5L16 13l4 2v4a2 2 0 0 1-2.2 2A16.5 16.5 0 0 1 3 6.2 2 2 0 0 1 5 4z"></path>',
    messages: '<path d="M4 5.5h16v11H9l-5 4v-4H4z"></path>',
    contacts: '<circle cx="12" cy="8" r="3.5"></circle><path d="M4.5 20c.4-3.4 3.2-5.5 7.5-5.5s7.1 2.1 7.5 5.5"></path>',
    settings: '<circle cx="12" cy="12" r="3"></circle><path d="M12 2.8v2M12 19.2v2M2.8 12h2M19.2 12h2M5.5 5.5l1.4 1.4m10.2 10.2 1.4 1.4m0-13-1.4 1.4M6.9 17.1l-1.4 1.4"></path>',
    search: '<circle cx="10.8" cy="10.8" r="6.7"></circle><path d="m16 16 4.7 4.7"></path>',
    list: '<rect x="4" y="3" width="16" height="18" rx="2"></rect><path d="M8 8h8M8 12h8M8 16h5"></path>',
    back: '<path d="m15 18-6-6 6-6"></path>',
    call: '<path d="M5 4h4l2 5-2.5 1.6a12 12 0 0 0 5 5L16 13l4 2v4a2 2 0 0 1-2.2 2A16.5 16.5 0 0 1 3 6.2 2 2 0 0 1 5 4z"></path>',
    message: '<path d="M4 5.5h16v11H9l-5 4v-4H4z"></path>',
    send: '<path d="m3 11 18-8-8 18-2-7z"></path><path d="M11 14 21 3"></path>',
    clock: '<circle cx="12" cy="12" r="9"></circle><path d="M12 7v5l3 2"></path>',
    shield: '<path d="M12 3 19 6v5c0 5-3.2 8.4-7 10-3.8-1.6-7-5-7-10V6z"></path><path d="m9 12 2 2 4-4"></path>',
    phone: '<rect x="6.5" y="2.5" width="11" height="19" rx="2.3"></rect><path d="M10 18h4"></path>',
    trash: '<path d="M4 7h16M10 11v6m4-6v6M6 7l1 14h10l1-14M9 7V4h6v3"></path>',
    chevron: '<path d="m9 18 6-6-6-6"></path>',
    export: '<path d="M12 15V3m-4 4 4-4 4 4"></path><path d="M5 13v7h14v-7"></path>',
    sun: '<circle cx="12" cy="12" r="4"></circle><path d="M12 2v2m0 16v2M4.9 4.9l1.4 1.4m11.4 11.4 1.4 1.4M2 12h2m16 0h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4"></path>',
    moon: '<path d="M20.5 14A8.5 8.5 0 0 1 10 3.5 8.5 8.5 0 1 0 20.5 14z"></path>',
    info: '<circle cx="12" cy="12" r="9"></circle><path d="M12 11v5m0-8h.01"></path>'
  };

  function icon(name, size) {
    const path = tabIcons[name] || tabIcons.info;
    const dimension = size || 20;
    return '<svg viewBox="0 0 24 24" width="' + dimension + '" height="' + dimension + '" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">' + path + '</svg>';
  }

  function esc(value) {
    return String(value == null ? "" : value).replace(/[&<>"']/g, function (character) {
      return { "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[character];
    });
  }

  function detectLanguage() {
    const preferred = (navigator.languages && navigator.languages[0]) || navigator.language || "en";
    const code = preferred.toLowerCase();
    if (code.startsWith("fa")) return "fa";
    if (code.startsWith("ar")) return "ar";
    if (code.startsWith("id")) return "id";
    if (code.startsWith("zh")) return "zh-Hans";
    if (code.startsWith("tr")) return "tr";
    if (code.startsWith("ur")) return "ur";
    return "en";
  }

  function seedDemo() {
    const now = Date.now();
    const sample = JSON.parse(JSON.stringify(DATA.sample));
    sample.conversations.forEach(function (conversation) {
      conversation.messages.forEach(function (message) {
        message.date = now - message.minutesAgo * 60 * 1000;
        delete message.minutesAgo;
      });
    });
    sample.calls.forEach(function (call) {
      call.date = now - call.minutesAgo * 60 * 1000;
      delete call.minutesAgo;
    });
    return sample;
  }

  function validDemo(value) {
    return value && Array.isArray(value.contacts) && Array.isArray(value.conversations) && Array.isArray(value.calls) &&
      value.contacts.every(function (item) { return item && typeof item.name === "string" && typeof item.phone === "string"; }) &&
      value.conversations.every(function (item) { return item && Array.isArray(item.messages); }) &&
      value.calls.every(function (item) { return item && typeof item.date === "number"; });
  }

  function readPreferences() {
    let saved = {};
    try {
      saved = JSON.parse(localStorage.getItem(STORAGE_KEY) || "{}");
    } catch (_) {
      saved = {};
    }
    const language = LANGUAGES.some(function (item) { return item.code === saved.language; }) ? saved.language : detectLanguage();
    const theme = ["system", "light", "dark"].includes(saved.theme) ? saved.theme : "system";
    return {
      language: language,
      theme: theme,
      quiet: validQuietHours(saved.quietHours),
      sampleMode: saved.sampleMode === true,
      demo: validDemo(saved.demo) ? saved.demo : seedDemo(),
      recentSearches: Array.isArray(saved.recentSearches) ? saved.recentSearches.filter(function (value) { return typeof value === "string"; }).slice(0, 6) : [],
      routes: [{ name: "home", data: {} }],
      wifi: { phase: "disconnected", connected: false, paired: false, deviceName: "", detail: "" },
      live: createLiveState()
    };
  }

  function createLiveState() {
    return {
      contacts: [],
      conversations: [],
      calls: [],
      sims: [],
      device: null,
      contactsAccess: null,
      smsAccess: null,
      callAccess: null,
      lastSync: 0,
      syncing: false,
      fileTransfer: null,
      fileBuffer: null,
      callState: "",
      activeCall: null,
      callControlPending: ""
    };
  }

  function stableFallbackMessageId(phone, date, text) {
    let hash = 0x811c9dc5;
    const input = phoneDigits(phone) + "|" + date + "|" + text;
    for (let index = 0; index < input.length; index += 1) {
      hash ^= input.charCodeAt(index);
      hash = Math.imul(hash, 0x01000193) >>> 0;
    }
    return "rx-" + (hash >>> 0).toString(16);
  }

  // One message per stable id, oldest first; equal timestamps keep their id order so a
  // resync never shuffles a conversation.
  function sortLiveMessages(conversation) {
    if (!conversation || !Array.isArray(conversation.messages)) return;
    const seen = new Set();
    conversation.messages = conversation.messages.filter(function (message) {
      if (!message || !message.id) return false;
      const key = String(message.id);
      if (seen.has(key)) return false;
      seen.add(key);
      return true;
    }).sort(function (a, b) {
      if (a.date !== b.date) return a.date - b.date;
      return String(a.id) < String(b.id) ? -1 : String(a.id) > String(b.id) ? 1 : 0;
    });
  }

  function readLiveQueue() {
    try {
      const parsed = JSON.parse(localStorage.getItem(LIVE_QUEUE_KEY) || "[]");
      return Array.isArray(parsed) ? parsed.filter(function (entry) {
        return entry && entry.message && entry.phone;
      }) : [];
    } catch (_) {
      return [];
    }
  }

  function saveLiveQueue(queue) {
    try { localStorage.setItem(LIVE_QUEUE_KEY, JSON.stringify(queue.slice(-100))); }
    catch (_) { /* The live message stays in memory; the next sync can still rebuild it. */ }
  }

  function upsertLiveQueue(entry) {
    const queue = readLiveQueue();
    const index = queue.findIndex(function (item) { return item.message.id === entry.message.id; });
    if (index >= 0) queue[index] = entry; else queue.push(entry);
    saveLiveQueue(queue);
  }

  function removeLiveQueueEntry(id) {
    saveLiveQueue(readLiveQueue().filter(function (entry) { return entry.message.id !== id; }));
  }

  function clearLiveQueue() {
    saveLiveQueue([]);
  }

  function queueEntryFor(conversation, message) {
    return {
      phone: conversation.phone,
      contactId: conversation.contactId,
      contactName: conversation.contactName,
      conversationId: conversation.id,
      simID: conversation.simID,
      message: message
    };
  }

  function restoreLiveQueueFromStorage(live) {
    restoreLiveQueue(live, readLiveQueue());
  }

  function validQuietTime(value) {
    return /^([01]\d|2[0-3]):[0-5]\d$/.test(String(value || "")) ? String(value) : null;
  }

  function validQuietHours(value) {
    if (!value || typeof value !== "object") return { enabled: false, start: "22:00", end: "07:00" };
    return {
      enabled: value.enabled === true,
      start: validQuietTime(value.start) || "22:00",
      end: validQuietTime(value.end) || "07:00"
    };
  }

  const state = readPreferences();
  const wifiTransport = wifiApi && wifiApi.WifiTransport ? new wifiApi.WifiTransport(function (snapshot) {
    const wasConnected = !!(state.wifi && state.wifi.connected);
    state.wifi = snapshot;
    if (!snapshot.connected && wasConnected) {
      if (state.live.fileTransfer && ["sending", "saving"].includes(state.live.fileTransfer.state)) {
        state.live.fileTransfer.state = "failed";
        state.live.fileTransfer.detail = t("fileDisconnected");
      }
      state.live.conversations.forEach(function (conversation) {
        conversation.messages.forEach(function (message) {
          if (message.out && message.deliveryState === "waiting") {
            message.deliveryState = "failed";
            upsertLiveQueue(queueEntryFor(conversation, message));
          }
        });
      });
      state.live.activeCall = null;
      state.live.callState = "";
      state.live.callControlPending = "";
    }
    render();
    if (snapshot.connected && !wasConnected) {
      showToast(t("wifiConnected"));
      requestLiveSync();
    }
  }, function (message) {
    handleLiveMessage(message);
  }) : null;
  const wifiRestore = wifiTransport ? wifiTransport.restore() : Promise.resolve(null);
  restoreLiveQueueFromStorage(state.live);
  let toastTimer = 0;
  let installPrompt = null;
  // Truthful shell state. Every field here is read from the platform, never assumed.
  const shell = {
    online: navigator.onLine !== false,
    standalone: (window.matchMedia && window.matchMedia("(display-mode: standalone)").matches) || navigator.standalone === true,
    secure: window.isSecureContext === true,
    supported: "serviceWorker" in navigator,
    cached: false,
    updateReady: false,
    updating: false
  };
  let swRegistration = null;
  let reloadingForUpdate = false;
  let lastFocusedKey = null;
  let lastSelection = null;

  function save() {
    try {
      localStorage.setItem(STORAGE_KEY, JSON.stringify({
        language: state.language,
        theme: state.theme,
        quiet: state.quiet,
        sampleMode: state.sampleMode,
        demo: state.demo,
        recentSearches: state.recentSearches
      }));
    } catch (_) {
      showToast(t("storageLimit"));
    }
  }

  function t(key) {
    const language = strings[state.language] || strings.en;
    const localizedWifi = wifiCopy[state.language] || {};
    const localizedShell = shellCopy[state.language] || {};
    return localizedShell[key] || localizedWifi[key] || language[key] || (shellCopy.en || {})[key] || (wifiCopy.en || {})[key] || strings.en[key] || key;
  }

  function locale() {
    const found = LANGUAGES.find(function (item) { return item.code === state.language; });
    return found ? found.locale : "en-US";
  }

  function setDocumentPreferences() {
    const rtl = ["fa", "ar", "ur"].includes(state.language);
    const systemDark = window.matchMedia && window.matchMedia("(prefers-color-scheme: dark)").matches;
    const dark = state.theme === "dark" || (state.theme === "system" && systemDark);
    document.documentElement.lang = state.language === "zh-Hans" ? "zh-Hans" : state.language;
    document.documentElement.dir = rtl ? "rtl" : "ltr";
    document.documentElement.dataset.theme = state.theme === "system" ? "" : state.theme;
    document.querySelector('meta[name="theme-color"]').content = dark ? "#0d1219" : "#f4f6fa";
    document.title = t("appName");
    document.getElementById("brand-caption").textContent = t("tagline");
    document.getElementById("header-search").setAttribute("aria-label", t("search"));
    document.getElementById("header-search").title = t("search");
    document.getElementById("mode-badge").textContent = state.sampleMode ? t("sampleMode") : "PWA";
    document.getElementById("mode-badge").classList.toggle("is-sample", state.sampleMode);
  }

  function currentRoute() {
    return state.routes[state.routes.length - 1];
  }

  function pushRoute(name, data) {
    state.routes.push({ name: name, data: data || {} });
    render();
    appView.focus({ preventScroll: true });
  }

  function goBack() {
    if (state.routes.length > 1) {
      state.routes.pop();
      render();
    } else {
      goTab("home");
    }
  }

  function goTab(name) {
    if (!mainTabs.includes(name)) return;
    state.routes = [{ name: name, data: {} }];
    render();
    appView.focus({ preventScroll: true });
  }

  function openGlobalSearch(query) {
    pushRoute("search", { query: query || "" });
    requestAnimationFrame(function () {
      const field = appView.querySelector('[data-focus-key="global-search"]');
      if (field) field.focus({ preventScroll: true });
    });
  }

  function showToast(message) {
    toast.textContent = message;
    toast.hidden = false;
    window.clearTimeout(toastTimer);
    toastTimer = window.setTimeout(function () { toast.hidden = true; }, 3600);
  }

  const LIVE_TONES = ["blue", "violet", "orange", "teal"];

  function phoneDigits(value) {
    return String(value || "").replace(/[^0-9]/g, "");
  }

  function toneFor(value) {
    const text = String(value || "PhoneBridge");
    let total = 0;
    for (let index = 0; index < text.length; index += 1) total = (total * 31 + text.charCodeAt(index)) >>> 0;
    return LIVE_TONES[total % LIVE_TONES.length];
  }

  function initialsText(name) {
    return String(name || "").trim().split(/\s+/).filter(Boolean).slice(0, 2)
      .map(function (part) { return part[0]; }).join("").toUpperCase() || "?";
  }

  function androidDate(value) {
    if (typeof value === "number" && Number.isFinite(value)) {
      return value > 1e12 ? value : (value + 978307200) * 1000;
    }
    const parsed = Date.parse(value);
    return Number.isFinite(parsed) ? parsed : Date.now();
  }

  function sampleData() {
    return state.sampleMode ? state.demo : state.live;
  }

  function dataSource() {
    return sampleData();
  }

  function contactFor(id) {
    return sampleData().contacts.find(function (contact) { return String(contact.id) === String(id); }) || null;
  }

  function conversationFor(id) {
    return sampleData().conversations.find(function (conversation) { return String(conversation.id) === String(id); }) || null;
  }

  function callFor(id) {
    return sampleData().calls.find(function (call) { return String(call.id) === String(id); }) || null;
  }

  function contactForCall(call) {
    return call.contactId ? contactFor(call.contactId) : null;
  }

  function displayContactForConversation(conversation) {
    const contact = conversation.contactId ? contactFor(conversation.contactId) : null;
    if (contact) return contact;
    const name = conversation.contactName || conversation.phone || t("unknownCaller");
    return {
      id: conversation.contactId || conversation.id,
      name: name,
      phone: conversation.phone || "",
      initials: initialsText(name),
      color: toneFor(conversation.phone || name),
      rule: "ring"
    };
  }

  function conversationSimLabel(conversation) {
    if (state.sampleMode) return conversation.sim || "";
    const sim = (state.live.sims || []).find(function (item) { return String(item.id) === String(conversation.simID); });
    return sim ? sim.name : "";
  }

  function personName(item) {
    const contact = item.contactId ? contactFor(item.contactId) : null;
    return contact ? contact.name : (item.contactName || item.name || t("unknownCaller"));
  }

  function personPhone(item) {
    const contact = item.contactId ? contactFor(item.contactId) : null;
    return contact ? contact.phone : (item.phone || "");
  }

  function callPhoneText(call) {
    const phone = personPhone(call);
    if (phone) return phone;
    if (call.numberPresentation === "private") return t("privateNumber");
    if (call.numberPresentation === "payphone") return t("payphoneNumber");
    return t("unknownNumber");
  }

  function callSimLabel(call) {
    if (!call) return "";
    const name = call.sim || "";
    const number = call.simNumber || "";
    if (name && number) return name + " · " + number;
    return name || number;
  }

  function initialsFor(item) {
    const contact = item.contactId ? contactFor(item.contactId) : item;
    if (contact && contact.initials) return contact.initials;
    return initialsText(personName(item));
  }

  function colorFor(item) {
    const contact = item.contactId ? contactFor(item.contactId) : item;
    return (contact && contact.color) || toneFor(personPhone(item) || personName(item));
  }

  function avatar(item, size) {
    return '<span class="avatar tone-' + esc(colorFor(item)) + '" style="--avatar-size:' + (size || 44) + 'px" aria-hidden="true">' + esc(initialsFor(item)) + '</span>';
  }

  function escapeQuery(value) {
    return String(value || "").trim().toLocaleLowerCase(locale());
  }

  function matches(value, query) {
    return String(value || "").toLocaleLowerCase(locale()).includes(escapeQuery(query));
  }

  function dateText(value, includeTime) {
    const options = includeTime ? { dateStyle: "medium", timeStyle: "short" } : { dateStyle: "medium" };
    try { return new Intl.DateTimeFormat(locale(), options).format(new Date(value)); } catch (_) { return new Date(value).toLocaleString(); }
  }

  function timeText(value) {
    try { return new Intl.DateTimeFormat(locale(), { hour: "numeric", minute: "2-digit" }).format(new Date(value)); } catch (_) { return new Date(value).toLocaleTimeString(); }
  }

  function durationText(seconds) {
    if (!seconds) return "—";
    const minutes = Math.floor(seconds / 60);
    const remainder = String(seconds % 60).padStart(2, "0");
    return minutes + ":" + remainder;
  }

  const LIVE_FILE_CHUNK = 16 * 1024;
  const LIVE_FILE_MAX = 12 * 1024 * 1024;

  function bytesToBase64(bytes) {
    let binary = "";
    const step = 0x8000;
    for (let offset = 0; offset < bytes.length; offset += step) {
      binary += String.fromCharCode.apply(null, bytes.subarray(offset, Math.min(bytes.length, offset + step)));
    }
    return btoa(binary);
  }

  function digestHex(bytes) {
    return Array.from(new Uint8Array(bytes), function (value) { return value.toString(16).padStart(2, "0"); }).join("");
  }

  function transferPercent(transfer) {
    if (!transfer || !transfer.chunkCount) return 0;
    return Math.min(100, Math.round((transfer.sentChunks / transfer.chunkCount) * 100));
  }

  function matchLiveContact(contacts, phone) {
    const digits = phoneDigits(phone);
    if (!digits) return null;
    let found = contacts.find(function (contact) { return phoneDigits(contact.phone) === digits; });
    if (found) return found;
    const tail = digits.length >= 9 ? digits.slice(-9) : digits;
    return contacts.find(function (contact) {
      const other = phoneDigits(contact.phone);
      return other.length >= 7 && (digits.endsWith(other) || other.endsWith(digits) || (tail.length >= 7 && other.endsWith(tail)));
    }) || null;
  }

  // Individually deleted call-log entries are remembered on this phone so the next Android
  // sync does not bring them back: the original log stays on the Android phone untouched.
  const DELETED_CALLS_KEY = "phonebridge.pwa.deletedCalls.v1";
  function deletedCallIds() {
    try { return new Set(JSON.parse(localStorage.getItem(DELETED_CALLS_KEY) || "[]")); }
    catch (_) { return new Set(); }
  }
  function rememberDeletedCall(id) {
    const ids = deletedCallIds();
    ids.add(String(id));
    try { localStorage.setItem(DELETED_CALLS_KEY, JSON.stringify(Array.from(ids).slice(-500))); } catch (_) { }
  }

  function normalizeLiveCallItem(item, index, matchContact, simById) {
    if (!item || typeof item !== "object") return null;
    const contact = matchContact(item.phone);
    const simID = item.simID != null && String(item.simID) !== "" ? String(item.simID) : "";
    const knownSim = simID && simById ? simById.get(simID) : null;
    const presentation = ["private", "unknown", "payphone"].includes(item.numberPresentation) ? item.numberPresentation : "";
    const phone = String(item.phone || "");
    const call = {
      id: String(item.id != null ? item.id : ("call-" + index)),
      contactId: contact ? contact.id : null,
      name: String(item.contactName || phone || ""),
      phone: phone,
      date: androidDate(item.date),
      direction: ["incoming", "outgoing", "missed"].includes(item.direction) ? item.direction : "incoming",
      duration: Math.max(0, Number(item.duration) || 0),
      simID: simID,
      sim: knownSim ? knownSim.name : String(item.simName || ""),
      simNumber: knownSim && knownSim.number ? String(knownSim.number) : "",
      usedSpeaker: null
    };
    if (presentation) call.numberPresentation = presentation;
    return call;
  }

  function normalizeLiveSync(packet) {
    const contacts = [];
    const contactById = new Map();
    (Array.isArray(packet.contacts) ? packet.contacts : []).forEach(function (item, index) {
      if (!item || typeof item.name !== "string" || typeof item.phone !== "string") return;
      const id = String(item.id || ("android-contact-" + index));
      if (contactById.has(id)) return;
      const contact = {
        id: id,
        name: item.name,
        phone: item.phone,
        initials: item.initials || initialsText(item.name),
        color: LIVE_TONES[index % LIVE_TONES.length],
        rule: "ring"
      };
      contactById.set(id, contact);
      contacts.push(contact);
    });

    const sims = (Array.isArray(packet.sims) ? packet.sims : []).map(function (item, index) {
      return {
        id: String(item && item.id != null ? item.id : index),
        name: item && item.name ? String(item.name) : t("sim") + " " + (index + 1),
        number: item && item.number ? String(item.number) : ""
      };
    });
    const simById = new Map();
    sims.forEach(function (sim) { simById.set(String(sim.id), sim); });

    function matchContact(phone) {
      return matchLiveContact(contacts, phone);
    }

    const conversations = (Array.isArray(packet.conversations) ? packet.conversations : []).map(function (item, index) {
      const contact = matchContact(item.phone) || (item.contactID ? contactById.get(String(item.contactID)) : null) || null;
      const conversation = {
        id: String(item.id != null ? item.id : (String(item.phone || "") || ("conversation-" + index))),
        contactId: contact ? contact.id : null,
        contactName: contact ? contact.name : String(item.contactName || item.phone || t("unknownCaller")),
        phone: String(item.phone || (contact && contact.phone) || ""),
        messages: (Array.isArray(item.messages) ? item.messages : []).map(function (message, messageIndex) {
          const normalized = {
            id: String(message && message.id != null ? message.id : ("m-" + index + "-" + messageIndex)),
            text: String(message && message.text || ""),
            date: androidDate(message && message.date),
            out: !!(message && message.isOutgoing)
          };
          // Read state and delivery reports are kept only when Android actually sent them.
          if (message && typeof message.read === "boolean") normalized.read = message.read;
          if (message && ["complete", "pending", "failed"].includes(message.delivery)) normalized.delivery = message.delivery;
          return normalized;
        }),
        simID: item.simID != null && String(item.simID) !== "" ? String(item.simID) : ""
      };
      sortLiveMessages(conversation);
      return conversation;
    });

    const deletedCalls = deletedCallIds();
    const calls = (Array.isArray(packet.calls) ? packet.calls : []).map(function (item, index) {
      return normalizeLiveCallItem(item, index, matchContact, simById);
    }).filter(Boolean).filter(function (call) {
      return !deletedCalls.has(String(call.id));
    });

    const contactsAccess = packet.contactsAccess && typeof packet.contactsAccess === "object" ? {
      readContacts: packet.contactsAccess.readContacts === true
    } : null;

    const device = packet.device && typeof packet.device === "object" ? {
      batteryLevel: Number.isFinite(Number(packet.device.batteryLevel)) ? Math.max(0, Math.min(100, Number(packet.device.batteryLevel))) : null,
      charging: packet.device.charging === true
    } : null;

    const smsAccess = packet.smsAccess && typeof packet.smsAccess === "object" ? {
      read: packet.smsAccess.read === true,
      receive: packet.smsAccess.receive === true,
      send: packet.smsAccess.send === true,
      capable: packet.smsAccess.capable !== false
    } : null;

    const callAccess = packet.callAccess && typeof packet.callAccess === "object" ? {
      readCallLog: packet.callAccess.readCallLog === true,
      phoneState: packet.callAccess.phoneState === true,
      callPhone: packet.callAccess.callPhone === true,
      answerCalls: packet.callAccess.answerCalls === true
    } : null;

    return { contacts: contacts, contactsAccess: contactsAccess, conversations: conversations, calls: calls, sims: sims, device: device, smsAccess: smsAccess, callAccess: callAccess };
  }

  // An incremental sync carries only new messages; fold them into what is already known
  // instead of dropping the older conversation history.
  function mergeLiveSync(incoming) {
    const current = state.live;
    if (incoming.contacts.length) current.contacts = incoming.contacts;
    if (incoming.sims.length) current.sims = incoming.sims;
    if (incoming.device) current.device = incoming.device;
    current.calls = incoming.calls;
    if (incoming.contactsAccess) current.contactsAccess = incoming.contactsAccess;
    if (incoming.smsAccess) current.smsAccess = incoming.smsAccess;
    if (incoming.callAccess) current.callAccess = incoming.callAccess;
    incoming.conversations.forEach(function (conversation) {
      let target = current.conversations.find(function (item) { return String(item.id) === String(conversation.id); });
      if (!target) {
        target = current.conversations.find(function (item) {
          return phoneDigits(item.phone) && phoneDigits(item.phone) === phoneDigits(conversation.phone);
        });
      }
      if (!target) {
        current.conversations.push(conversation);
        return;
      }
      target.contactId = conversation.contactId || target.contactId;
      target.contactName = conversation.contactName || target.contactName;
      target.phone = conversation.phone || target.phone;
      if (conversation.simID) target.simID = conversation.simID;
      conversation.messages.forEach(function (message) {
        const existing = target.messages.find(function (item) { return item.id === message.id; });
        if (!existing) {
          // Android's sent-SMS row has its own provider id; merge it into the provisional PWA
          // bubble instead of showing the same reply twice.
          const provisional = message.out ? target.messages.find(function (item) {
            return item.out && String(item.id).indexOf("pwa-") === 0 && item.text === message.text &&
              Math.abs(item.date - message.date) < 120000;
          }) : null;
          if (provisional) {
            const previousId = provisional.id;
            Object.assign(provisional, message);
            provisional.deliveryState = null;
            provisional.deliveryDetail = "";
            removeLiveQueueEntry(previousId);
          } else {
            target.messages.push(message);
          }
          return;
        }
        existing.text = message.text;
        existing.date = message.date;
        existing.out = message.out;
        if (typeof message.read === "boolean") existing.read = message.read;
        if (message.delivery) existing.delivery = message.delivery;
      });
      sortLiveMessages(target);
    });
  }

  function normalizeLiveCallFromEvent(item) {
    const simById = new Map();
    state.live.sims.forEach(function (sim) { simById.set(String(sim.id), sim); });
    const contacts = state.live.contacts;
    return normalizeLiveCallItem(item, 0, function (phone) { return matchLiveContact(contacts, phone); }, simById);
  }

  function mergeLiveCall(call) {
    if (!call || deletedCallIds().has(String(call.id))) return;
    const index = state.live.calls.findIndex(function (item) { return String(item.id) === String(call.id); });
    if (index >= 0) state.live.calls[index] = Object.assign({}, state.live.calls[index], call);
    else state.live.calls.unshift(call);
    state.live.calls.sort(function (a, b) { return b.date - a.date; });
    state.live.lastSync = Date.now();
  }

  function restoreLiveQueue(live, queued) {
    queued.forEach(function (entry) {
      const message = entry.message;
      let conversation = live.conversations.find(function (item) {
        return phoneDigits(item.phone) && phoneDigits(item.phone) === phoneDigits(entry.phone);
      });
      if (!conversation) {
        conversation = {
          id: entry.conversationId || ("queued-" + Date.now().toString(36)),
          contactId: entry.contactId || null,
          contactName: entry.contactName || entry.phone || t("unknownCaller"),
          phone: entry.phone || "",
          messages: [],
          simID: message.simID || entry.simID || ""
        };
        live.conversations.unshift(conversation);
      }
      const alreadySynced = message.out && conversation.messages.some(function (item) {
        return item.out && String(item.id).indexOf("pwa-") !== 0 && item.text === message.text &&
          Math.abs(item.date - message.date) < 120000;
      });
      if (alreadySynced) {
        removeLiveQueueEntry(message.id);
      } else if (!conversation.messages.some(function (item) { return item.id === message.id; })) {
        conversation.messages.push(message);
      }
      sortLiveMessages(conversation);
    });
  }

  async function requestLiveSync() {
    if (!wifiTransport || !state.wifi.connected) return;
    state.live.syncing = true;
    render();
    try {
      const request = { v: 1, type: "sync.request" };
      let newest = 0;
      state.live.conversations.forEach(function (conversation) {
        conversation.messages.forEach(function (message) {
          if (message.date > newest) newest = message.date;
        });
      });
      if (newest > 0 && state.live.lastSync > 0) request.sinceMillis = Math.max(0, Math.floor(newest) - 120000);
      await wifiTransport.sendAppMessage(request);
    } catch (error) {
      state.live.syncing = false;
      showToast(error && error.message ? error.message : t("liveSendFailed"));
      render();
    }
  }

  function findLiveMessage(id) {
    for (const conversation of state.live.conversations) {
      const message = conversation.messages.find(function (item) { return item.id === id; });
      if (message) return { conversation: conversation, message: message };
    }
    return null;
  }

  // Applies Android's acknowledged SMS state to the provisional PWA bubble. Returns true when
  // the message list changed, so callers can avoid an unnecessary re-render.
  function applySmsResult(message, silent) {
    const id = String(message.messageID || "");
    const status = String(message.status || "");
    const found = id ? findLiveMessage(id) : null;
    if (status === "queued") {
      if (!found) return false;
      found.message.deliveryState = "queued";
      found.message.deliveryDetail = "";
      if (message.simID) found.message.sentSimID = String(message.simID);
      upsertLiveQueue(queueEntryFor(found.conversation, found.message));
      if (!silent) render();
      return true;
    }
    if (status === "sent") {
      if (found) {
        found.message.deliveryState = null;
        found.message.deliveryDetail = "";
        if (message.simID) found.message.sentSimID = String(message.simID);
        if (message.date) found.message.date = androidDate(message.date);
        removeLiveQueueEntry(found.message.id);
        state.live.lastSync = Date.now();
        if (!silent) {
          render();
          showToast(t("smsSentToast"));
        }
        return true;
      }
      if (!silent && message.phone && message.text) {
        appendLiveIncoming(message, true);
        showToast(t("smsSentToast"));
        return true;
      }
      return false;
    }
    if (status === "failed" || status === "rejected") {
      if (!found) return false;
      found.message.deliveryState = status;
      found.message.deliveryDetail = String(message.detail || "");
      upsertLiveQueue(queueEntryFor(found.conversation, found.message));
      if (!silent) {
        render();
        showToast(message.detail || t(status === "rejected" ? "smsRejected" : "liveSendFailed"));
      }
      return true;
    }
    return false;
  }

  function handleLiveMessage(message) {
    if (!message || message.v !== 1) return;
    if (message.type === "sync.result") {
      if (message.incremental === true && state.live.conversations.length) {
        mergeLiveSync(normalizeLiveSync(message));
        state.live.lastSync = Date.now();
        state.live.syncing = false;
        render();
        return;
      }
      const queued = [];
      state.live.conversations.forEach(function (conversation) {
        conversation.messages.forEach(function (item) {
          if (item.out && item.deliveryState) {
            queued.push({
              phone: conversation.phone,
              contactId: conversation.contactId,
              contactName: conversation.contactName,
              conversationId: conversation.id,
              simID: conversation.simID,
              message: item
            });
          }
        });
      });
      const live = normalizeLiveSync(message);
      restoreLiveQueue(live, queued);
      restoreLiveQueue(live, readLiveQueue());
      live.lastSync = Date.now();
      live.syncing = false;
      live.fileTransfer = state.live.fileTransfer;
      live.fileBuffer = state.live.fileBuffer;
      live.callState = state.live.callState;
      live.activeCall = state.live.activeCall;
      live.callControlPending = state.live.callControlPending;
      state.live = live;
      render();
      return;
    }
    if (message.type === "sms.sent") {
      if (message.messageID && applySmsResult(Object.assign({}, message, { status: "sent" }), false)) return;
      appendLiveIncoming(message, true);
      showToast(t("smsSentToast"));
      return;
    }
    if (message.type === "sms.result") {
      applySmsResult(message, false);
      return;
    }
    if (message.type === "sms.statuses") {
      const statuses = Array.isArray(message.statuses) ? message.statuses : [];
      let changed = false;
      statuses.forEach(function (entry) {
        if (entry && applySmsResult(entry, true)) changed = true;
      });
      if (changed) render();
      return;
    }
    if (message.type === "sms.received") {
      appendLiveIncoming(message, false);
      const digits = phoneDigits(message.phone);
      const contact = state.live.contacts.find(function (item) {
        const other = phoneDigits(item.phone);
        return other && (other === digits || other.endsWith(digits) || digits.endsWith(other));
      });
      if (!quietSuppressed(contact)) showToast(t("newSmsToast"));
      return;
    }
    if (message.type === "call.started") {
      const requestID = String(message.requestID || "");
      const current = state.live.activeCall;
      if (current && (!requestID || String(current.requestID || "") === requestID)) {
        current.state = "starting";
      } else {
        state.live.activeCall = {
          requestID: requestID,
          phone: String(message.phone || ""),
          contactName: String(message.contactName || message.phone || ""),
          simID: String(message.simID || ""),
          date: androidDate(message.date),
          state: "starting"
        };
      }
      state.live.callState = "starting";
      render();
      showToast(t("callRequested"));
      return;
    }
    if (message.type === "call.incoming") {
      const caller = String(message.contactName || message.phone || t("unknownCaller"));
      state.live.callState = "ringing";
      state.live.activeCall = {
        phone: String(message.phone || ""),
        contactName: caller,
        simID: String(message.simID || ""),
        date: androidDate(message.date),
        state: "ringing"
      };
      state.live.callControlPending = "";
      render();
      showToast(t("incomingCallToast").replace("{name}", caller));
      return;
    }
    if (message.type === "call.state") {
      const detail = message.detail || "";
      state.live.callState = detail;
      state.live.callControlPending = "";
      if (detail === "idle") {
        state.live.activeCall = null;
        render();
        // Android writes the finished call to its call log just after the call ends.
        window.setTimeout(function () {
          if (state.wifi.connected) requestLiveSync();
        }, 1500);
        return;
      }
      if (detail === "ringing" || detail === "active") {
        if (!state.live.activeCall) {
          state.live.activeCall = { phone: "", contactName: "", simID: "", date: Date.now(), state: detail };
        } else {
          state.live.activeCall.state = detail;
        }
      }
      render();
      return;
    }
    if (message.type === "call.logged") {
      const call = normalizeLiveCallFromEvent(message);
      if (call) {
        mergeLiveCall(call);
        render();
        if (call.direction === "missed") showToast(t("missed") + " · " + personName(call));
      }
      return;
    }
    if (message.type === "call.result") {
      state.live.callControlPending = "";
      if (message.ok === false) {
        if (state.live.activeCall && message.action === "answer") state.live.activeCall.state = "ringing";
        showToast(message.detail || t("liveSendFailed"));
      }
      render();
      return;
    }
    if (message.type === "error") {
      if (message.messageID) {
        const found = findLiveMessage(String(message.messageID));
        if (found) {
          found.message.deliveryState = message.rejected === true ? "rejected" : "failed";
          found.message.deliveryDetail = String(message.detail || "");
          upsertLiveQueue(queueEntryFor(found.conversation, found.message));
        }
      }
      if (message.requestID && state.live.activeCall && String(state.live.activeCall.requestID || "") === String(message.requestID)) {
        state.live.activeCall = null;
        state.live.callState = "";
        state.live.callControlPending = "";
      } else if (message.action === "call.answer" || message.action === "call.end") {
        state.live.callControlPending = "";
      }
      showToast(message.detail || t("liveSendFailed"));
      render();
      return;
    }
    if (message.type === "file.ack") {
      const transfer = state.live.fileTransfer;
      if (!transfer || transfer.id !== message.fileID || Number(message.fileIndex) !== transfer.sentChunks) return;
      transfer.sentChunks += 1;
      if (transfer.sentChunks >= transfer.chunkCount) {
        transfer.state = "saving";
        transfer.detail = "";
        render();
        return;
      }
      render();
      sendLiveFileChunk(transfer, transfer.sentChunks).catch(function (error) {
        failLiveFile(error && error.message ? error.message : t("fileFailed").replace("{detail}", ""));
      });
      return;
    }
    if (message.type === "file.received") {
      const transfer = state.live.fileTransfer;
      if (!transfer || transfer.id !== message.fileID) return;
      transfer.state = "sent";
      transfer.detail = message.fileName || transfer.name;
      transfer.sentChunks = transfer.chunkCount;
      state.live.fileBuffer = null;
      render();
      showToast(t("fileSent").replace("{name}", transfer.name));
      return;
    }
    if (message.type === "file.error") {
      const transfer = state.live.fileTransfer;
      if (!transfer || transfer.id !== message.fileID) return;
      failLiveFile(message.detail || t("fileSending").replace("{name}", transfer.name).replace("{percent}", transferPercent(transfer)));
      return;
    }
  }

  function appendLiveIncoming(packet, outgoing) {
    const phone = String(packet.phone || "");
    const body = String(packet.text || "");
    if (!phone || !body) return;
    const date = androidDate(packet.date);
    const digits = phoneDigits(phone);
    const id = String(packet.messageID || stableFallbackMessageId(phone, date, body));
    let conversation = state.live.conversations.find(function (item) {
      return phoneDigits(item.phone) === digits;
    });
    if (!conversation) {
      const contact = state.live.contacts.find(function (item) {
        const other = phoneDigits(item.phone);
        return other && (other === digits || other.endsWith(digits) || digits.endsWith(other));
      });
      conversation = {
        id: String(packet.id || ("live-" + digits)),
        contactId: contact ? contact.id : null,
        contactName: contact ? contact.name : String(packet.contactName || phone),
        phone: phone,
        messages: [],
        simID: String(packet.simID || "")
      };
      state.live.conversations.unshift(conversation);
    }
    const existing = conversation.messages.find(function (item) { return item.id === id; });
    if (existing) {
      existing.text = body;
      existing.out = !!outgoing;
      existing.date = date;
      if (typeof packet.read === "boolean") existing.read = packet.read;
      if (["complete", "pending", "failed"].includes(packet.delivery)) existing.delivery = packet.delivery;
    } else {
      const duplicate = conversation.messages.some(function (item) {
        return item.text === body && !!item.out === !!outgoing && Math.abs(item.date - date) < 8000;
      });
      if (!duplicate) {
        const message = { id: id, text: body, date: date, out: !!outgoing };
        if (typeof packet.read === "boolean") message.read = packet.read;
        if (["complete", "pending", "failed"].includes(packet.delivery)) message.delivery = packet.delivery;
        conversation.messages.push(message);
      }
    }
    sortLiveMessages(conversation);
    state.live.lastSync = Date.now();
    render();
  }

  function ensureConversationForContact(contact) {
    const data = dataSource();
    let conversation = data.conversations.find(function (item) {
      return (item.contactId && String(item.contactId) === String(contact.id)) ||
        (phoneDigits(item.phone) && phoneDigits(item.phone) === phoneDigits(contact.phone));
    });
    if (conversation) return conversation;
    if (state.sampleMode) {
      conversation = { id: "m-" + Date.now().toString(36), contactId: contact.id, sim: "Personal", messages: [] };
      state.demo.conversations.push(conversation);
      return conversation;
    }
    conversation = {
      id: "live-" + Date.now().toString(36),
      contactId: contact.id,
      contactName: contact.name,
      phone: contact.phone,
      messages: [],
      simID: state.live.sims[0] ? state.live.sims[0].id : ""
    };
    state.live.conversations.unshift(conversation);
    return conversation;
  }

  function sendLiveMessagePacket(conversation, message) {
    return wifiTransport.sendAppMessage({
      v: 1,
      type: "sms.send",
      phone: conversation.phone,
      text: message.text,
      messageID: message.id,
      simID: conversation.simID || ""
    }).catch(function () {
      message.deliveryState = "failed";
      upsertLiveQueue(queueEntryFor(conversation, message));
      showToast(t("liveSendFailed"));
      render();
    });
  }

  function sendLiveMessage(conversation, text) {
    if (!state.wifi.connected) {
      showToast(t("connectToSend"));
      return false;
    }
    const access = state.live.smsAccess;
    if (access && access.capable === false) {
      showToast(t("smsUnsupported"));
      return false;
    }
    if (access && access.send === false) {
      showToast(t("smsSendMissing"));
      return false;
    }
    const messageID = "pwa-" + Date.now().toString(36) + "-" + Math.random().toString(36).slice(2, 8);
    const message = { id: messageID, text: text, out: true, date: Date.now(), deliveryState: "waiting", deliveryDetail: "" };
    conversation.messages.push(message);
    upsertLiveQueue(queueEntryFor(conversation, message));
    render();
    sendLiveMessagePacket(conversation, message);
    return true;
  }

  function retryLiveMessage(id) {
    const found = findLiveMessage(id);
    if (!found || state.sampleMode) return;
    if (!state.wifi.connected) {
      showToast(t("connectToSend"));
      return;
    }
    const access = state.live.smsAccess;
    if (access && access.capable === false) {
      showToast(t("smsUnsupported"));
      return;
    }
    if (access && access.send === false) {
      showToast(t("smsSendMissing"));
      return;
    }
    found.message.deliveryState = "waiting";
    found.message.deliveryDetail = "";
    found.message.date = Date.now();
    upsertLiveQueue(queueEntryFor(found.conversation, found.message));
    render();
    sendLiveMessagePacket(found.conversation, found.message);
  }

  function newCallRequestId() {
    return "call-" + Date.now().toString(36) + "-" + Math.random().toString(36).slice(2, 8);
  }

  function sendLiveCall(phone, name, simID) {
    const number = String(phone || "").trim();
    if (!number) return;
    if (!state.wifi.connected) {
      showToast(t("connectToSend"));
      return;
    }
    const access = state.live.callAccess;
    if (access && access.callPhone === false) {
      showToast(t("callPhoneMissing"));
      return;
    }
    const requestID = newCallRequestId();
    // An empty SIM means Android's default SIM. Subscription IDs from the sync do not always
    // equal the Telecom phone-account IDs on every ROM, so guessing the first synced SIM can
    // make Android reject the call; only a SIM the caller explicitly chose is sent.
    const chosen = String(simID || "").trim();
    state.live.activeCall = {
      requestID: requestID,
      phone: number,
      contactName: String(name || number),
      simID: chosen,
      date: Date.now(),
      state: "requesting"
    };
    state.live.callState = "requesting";
    render();
    // If Android never answers, clear the request so the dialer does not stay disabled forever.
    window.setTimeout(function () {
      const active = state.live.activeCall;
      if (active && active.requestID === requestID && active.state === "requesting") {
        state.live.activeCall = null;
        state.live.callState = "";
        render();
        showToast(t("callRequestTimeout"));
      }
    }, 20000);
    wifiTransport.sendAppMessage({
      v: 1,
      type: "call.request",
      requestID: requestID,
      contactName: String(name || number),
      phone: number,
      simID: chosen
    }).catch(function () {
      const active = state.live.activeCall;
      if (active && active.requestID === requestID) {
        state.live.activeCall = null;
        state.live.callState = "";
      }
      render();
      showToast(t("liveSendFailed"));
    });
  }

  function deleteLiveCall(id) {
    const call = callFor(id);
    if (!call) return;
    if (!window.confirm(t("deleteCallConfirm").replace("{name}", personName(call)))) return;
    rememberDeletedCall(id);
    const source = state.sampleMode ? state.demo : state.live;
    source.calls = source.calls.filter(function (item) { return String(item.id) !== String(id); });
    render();
    showToast(t("deleteCallDone"));
  }

  // Long-press on a call-log row opens the delete confirmation for that single entry.
  let deletePressTimer = 0;
  let deletePressStart = null;
  document.addEventListener("touchstart", function (event) {
    const row = event.target.closest('[data-action="open-call"]');
    if (!row || currentRoute().name !== "call-log") return;
    const touch = event.touches[0];
    deletePressStart = { x: touch.clientX, y: touch.clientY };
    window.clearTimeout(deletePressTimer);
    deletePressTimer = window.setTimeout(function () {
      deletePressTimer = 0;
      deletePressStart = null;
      deleteLiveCall(row.dataset.id);
    }, 550);
  }, { passive: true });
  document.addEventListener("touchmove", function (event) {
    if (!deletePressTimer || !deletePressStart) return;
    const touch = event.touches[0];
    if (Math.abs(touch.clientX - deletePressStart.x) > 12 || Math.abs(touch.clientY - deletePressStart.y) > 12) {
      window.clearTimeout(deletePressTimer);
      deletePressTimer = 0;
    }
  }, { passive: true });
  ["touchend", "touchcancel"].forEach(function (kind) {
    document.addEventListener(kind, function () {
      window.clearTimeout(deletePressTimer);
      deletePressTimer = 0;
    }, { passive: true });
  });

  function setDialNumber(number) {
    const route = currentRoute();
    route.data.dialNumber = number;
    render();
    const field = appView.querySelector('[data-focus-key="dial-number"]');
    if (field) {
      field.focus({ preventScroll: true });
      try { field.setSelectionRange(number.length, number.length); } catch (_) { }
    }
  }

  function sendLiveCallControl(kind) {
    if (!state.wifi.connected) {
      showToast(t("connectToSend"));
      return;
    }
    const access = state.live.callAccess;
    if (access && access.answerCalls === false) {
      showToast(t("callControlPermissionMissing"));
      return;
    }
    if (state.live.callControlPending) return;
    state.live.callControlPending = kind;
    render();
    wifiTransport.sendAppMessage({
      v: 1,
      type: kind,
      requestID: newCallRequestId()
    }).catch(function () {
      state.live.callControlPending = "";
      render();
      showToast(t("liveSendFailed"));
    });
  }

  function failLiveFile(detail) {
    const transfer = state.live.fileTransfer;
    if (!transfer) return;
    transfer.state = "failed";
    transfer.detail = detail || "";
    render();
    showToast(t("fileFailed").replace("{detail}", detail || t("fileSending").replace("{name}", transfer.name).replace("{percent}", transferPercent(transfer))));
  }

  async function sendLiveFileChunk(transfer, index) {
    const buffer = state.live.fileBuffer;
    if (!buffer || !wifiTransport) throw new Error(t("connectToSend"));
    const start = index * LIVE_FILE_CHUNK;
    const end = Math.min(buffer.byteLength, start + LIVE_FILE_CHUNK);
    const bytes = new Uint8Array(buffer, start, end - start);
    await wifiTransport.sendAppMessage({
      v: 1,
      type: "file.chunk",
      fileID: transfer.id,
      fileIndex: index,
      fileChunk: bytesToBase64(bytes)
    });
  }

  async function startLiveFileTransfer(transfer) {
    const buffer = state.live.fileBuffer;
    if (!buffer) throw new Error(t("fileTooLarge"));
    const digest = await crypto.subtle.digest("SHA-256", buffer);
    transfer.hash = digestHex(digest);
    await wifiTransport.sendAppMessage({
      v: 1,
      type: "file.start",
      fileID: transfer.id,
      fileName: transfer.name,
      fileMime: transfer.mime,
      fileSize: transfer.size,
      fileChunkCount: transfer.chunkCount,
      fileHash: transfer.hash
    });
    await sendLiveFileChunk(transfer, 0);
  }

  async function chooseLiveFile(file) {
    if (!file) return;
    if (state.sampleMode || !state.wifi.connected) {
      showToast(t("connectToSend"));
      return;
    }
    if (!file.size || file.size > LIVE_FILE_MAX) {
      showToast(t("fileTooLarge"));
      return;
    }
    const active = state.live.fileTransfer;
    if (active && ["sending", "saving"].includes(active.state)) {
      showToast(t("fileSending").replace("{name}", active.name).replace("{percent}", transferPercent(active)));
      return;
    }
    try {
      if (!window.crypto || !window.crypto.subtle) throw new Error(t("wifiUnsupported"));
      const buffer = await file.arrayBuffer();
      const chunkCount = Math.ceil(buffer.byteLength / LIVE_FILE_CHUNK);
      const transfer = {
        id: "file-" + Date.now().toString(36) + "-" + Math.random().toString(36).slice(2, 8),
        name: file.name || "file",
        mime: file.type || "application/octet-stream",
        size: buffer.byteLength,
        chunkCount: chunkCount,
        sentChunks: 0,
        state: "sending",
        detail: ""
      };
      state.live.fileBuffer = buffer;
      state.live.fileTransfer = transfer;
      render();
      await startLiveFileTransfer(transfer);
      render();
    } catch (error) {
      if (state.live.fileTransfer) {
        failLiveFile(error && error.message ? error.message : "");
      } else {
        showToast(error && error.message ? error.message : t("liveSendFailed"));
      }
    }
  }

  async function retryLiveFile() {
    const transfer = state.live.fileTransfer;
    if (!transfer || transfer.state !== "failed" || !state.live.fileBuffer) return;
    if (!state.wifi.connected) {
      showToast(t("connectToSend"));
      return;
    }
    transfer.sentChunks = 0;
    transfer.state = "sending";
    transfer.detail = "";
    render();
    try {
      await startLiveFileTransfer(transfer);
      render();
    } catch (error) {
      failLiveFile(error && error.message ? error.message : "");
    }
  }

  function cancelLiveFile() {
    const transfer = state.live.fileTransfer;
    if (!transfer) return;
    if (wifiTransport && state.wifi.connected && ["sending", "saving"].includes(transfer.state)) {
      wifiTransport.sendAppMessage({ v: 1, type: "file.cancel", fileID: transfer.id }).catch(function () {});
    }
    state.live.fileTransfer = null;
    state.live.fileBuffer = null;
    render();
    showToast(t("fileCancel"));
  }

  function latestMessage(conversation) {
    return conversation.messages.slice().sort(function (a, b) { return b.date - a.date; })[0] || null;
  }

  function notificationLabel(rule) {
    return t(rule === "silent" ? "silent" : rule === "muted" ? "muted" : "ring");
  }

  function quietMinutes(value) {
    const parts = String(value || "").split(":");
    const hours = Number(parts[0]);
    const minutes = Number(parts[1]);
    if (!Number.isInteger(hours) || !Number.isInteger(minutes) || hours < 0 || hours > 23 || minutes < 0 || minutes > 59) return null;
    return hours * 60 + minutes;
  }

  // The daily window may wrap past midnight (22:00–07:00); equal start and end
  // means the whole day is quiet.
  function isQuietHoursActive(now) {
    if (!state.quiet || !state.quiet.enabled) return false;
    const start = quietMinutes(state.quiet.start);
    const end = quietMinutes(state.quiet.end);
    if (start == null || end == null) return false;
    const moment = now || new Date();
    const current = moment.getHours() * 60 + moment.getMinutes();
    if (start === end) return true;
    if (start < end) return current >= start && current < end;
    return current >= start || current < end;
  }

  function quietSuppressed(contact) {
    return isQuietHoursActive() && !((contact || {}).quietOverride === true);
  }

  function effectiveRule(rule, contact) {
    return quietSuppressed(contact) ? "muted" : (rule || "ring");
  }

  function ruleChipHtml(contact) {
    const base = contact.rule || "ring";
    const effective = effectiveRule(base, contact);
    if (effective !== base) return '<span class="rule-chip rule-muted">' + esc(t("quietNow")) + '</span>';
    return '<span class="rule-chip rule-' + esc(effective) + '">' + esc(notificationLabel(effective)) + '</span>';
  }

  function modeNotice() {
    if (!state.sampleMode) return "";
    return '<aside class="sample-banner"><span class="sample-banner-mark">' + icon("info", 18) + '</span><div><strong>' + esc(t("sampleOnly")) + '</strong><p>' + esc(t("sampleCopy")) + '</p></div></aside>';
  }

  function pageHeading(title, subtitle, action) {
    return '<div class="page-heading"><div><p class="eyebrow">' + esc(t("appName")) + '</p><h1>' + esc(title) + '</h1>' + (subtitle ? '<p class="page-subtitle">' + esc(subtitle) + '</p>' : '') + '</div>' + (action || '') + '</div>';
  }

  function emptyState(message, extra) {
    return '<section class="empty-state"><span class="empty-icon">' + icon("phone", 24) + '</span><h2>' + esc(message) + '</h2>' + (extra ? '<p>' + esc(extra) + '</p>' : '') + '</section>';
  }

  function emptyListState(query, emptyKey) {
    if (state.sampleMode) return emptyState(query ? t("noResults") : t(emptyKey), "");
    return emptyState(state.wifi.connected ? t("liveEmptyHint") : t("noRealData"), state.wifi.connected ? "" : t("pairingUnavailable"));
  }

  function listSubtitle() {
    if (state.sampleMode) return t("localBadge");
    if (state.wifi.connected) return state.live.syncing ? t("liveSyncing") : (state.live.lastSync ? t("liveBadge") : t("liveUnavailable"));
    return t("liveUnavailable");
  }

  function connectionCard() {
    const wifi = state.wifi || { phase: "disconnected", connected: false, paired: false, deviceName: "", detail: "" };
    const busy = ["scanning", "negotiating", "offerReady", "authenticating"].includes(wifi.phase);
    const statusText = wifi.connected ? t("wifiConnected") :
      wifi.phase === "scanning" ? t("wifiScanning") :
      wifi.phase === "negotiating" ? t("wifiCreatingOffer") :
      wifi.phase === "offerReady" ? t("wifiWaiting") :
      wifi.phase === "authenticating" ? t("wifiAuthenticating") :
      wifi.phase === "error" ? t("wifiError") : t("wifiReady");
    const liveNote = state.live.syncing ? t("liveSyncing") :
      state.live.lastSync ? t("liveLastSync").replace("{time}", timeText(state.live.lastSync)) : t("wifiStatusConnected");
    const note = wifi.detail || (wifi.connected ? liveNote : t("wifiSameNetwork"));
    const device = wifi.connected && state.live.device && Number.isFinite(state.live.device.batteryLevel) ? state.live.device : null;
    const batteryNote = device
      ? (device.charging ? t("charging") : t("notCharging")).replace("{level}", device.batteryLevel)
      : "";
    const controls = wifi.connected
      ? '<button class="button button-secondary" type="button" data-action="wifi-disconnect">' + esc(t("wifiDisconnect")) + '</button>'
      : '<button class="button button-primary" type="button" data-action="wifi-pair"' + (busy ? ' disabled' : '') + '>' + esc(t("wifiPair")) + '</button>';
    return '<section class="connection-card" aria-labelledby="connection-title">' +
      '<div class="connection-symbol" aria-hidden="true">' + icon("phone", 23) + '</div>' +
      '<div class="connection-copy"><p class="card-kicker">' + esc(t("connection")) + '</p><h2 id="connection-title">' + esc(statusText) + '</h2>' +
      '<p>' + esc(wifi.paired ? t("wifiPairedDevice").replace("{device}", wifi.deviceName || "Android") : t("wifiDescription")) + '</p></div>' +
      '<span class="status-pill ' + (wifi.connected ? 'connected' : 'disconnected') + '"><span class="status-dot" aria-hidden="true"></span>' + esc(wifi.connected ? t("wifiConnected") : t("wifiDisconnected")) + '</span>' +
      '<p class="connection-note">' + esc(note) + '</p>' +
      (batteryNote ? '<p class="connection-note">' + esc(batteryNote) + '</p>' : '') +
      '<div class="wifi-actions">' + controls +
      (wifi.paired ? '<button class="button button-danger" type="button" data-action="wifi-forget">' + esc(t("wifiForget")) + '</button>' : '') +
      '</div></section>';
  }

  function liveFileCard() {
    if (state.sampleMode || !state.wifi.connected) return "";
    const transfer = state.live.fileTransfer;
    let status = "";
    if (transfer) {
      const percent = transferPercent(transfer);
      let text = t("fileSending").replace("{name}", transfer.name).replace("{percent}", percent);
      if (transfer.state === "saving") text = t("fileSaving");
      else if (transfer.state === "sent") text = t("fileSent").replace("{name}", transfer.name);
      else if (transfer.state === "failed") text = t("fileFailed").replace("{detail}", transfer.detail || "");
      let actions = "";
      if (transfer.state === "failed") {
        actions = '<button class="button button-primary" type="button" data-action="live-file-retry">' + esc(t("fileRetry")) + '</button>' +
          '<button class="button button-secondary" type="button" data-action="live-file-cancel">' + esc(t("fileCancel")) + '</button>';
      } else if (transfer.state !== "sent") {
        actions = '<button class="button button-secondary" type="button" data-action="live-file-cancel">' + esc(t("fileCancel")) + '</button>';
      }
      status = '<div class="muted-note"><p role="status">' + esc(text) + '</p>' +
        (["sending", "saving"].includes(transfer.state) ? '<progress max="100" value="' + percent + '">' + percent + '%</progress>' : '') +
        (actions ? '<div class="wifi-actions">' + actions + '</div>' : '') + '</div>';
    }
    return '<section class="section-block"><div class="section-heading"><h2>' + esc(t("fileShareTitle")) + '</h2></div>' +
      '<div class="settings-card"><p class="muted-note">' + esc(t("fileShareHint")) + '</p>' +
      '<label class="button button-secondary button-wide">' + icon("export", 17) + '<span>' + esc(t("fileChoose")) + '</span>' +
      '<input type="file" hidden data-change="live-file"></label>' + status + '</div></section>';
  }

  function liveCallCard() {
    if (state.sampleMode || !state.wifi.connected) return "";
    const call = state.live.activeCall;
    const callState = state.live.callState;
    if (!call && !["requesting", "starting", "ringing", "active"].includes(callState)) return "";
    const visualState = call && call.state ? call.state : callState;
    const status = visualState === "ringing" ? t("callRinging") :
      visualState === "active" ? t("callActiveAndroid") : t("callStarting");
    const name = call && (call.contactName || call.phone) ? (call.contactName || call.phone) : t("unknownCaller");
    const phone = call && call.phone ? call.phone : "";
    const access = state.live.callAccess || null;
    const pending = !!state.live.callControlPending;
    let actions = "";
    if (access && access.answerCalls) {
      if (visualState === "ringing") {
        actions += '<button class="button button-primary" type="button" data-action="live-call-answer"' + (pending ? " disabled" : "") + '>' + icon("call", 16) + '<span>' + esc(t("callAnswer")) + '</span></button>';
      }
      if (visualState === "ringing" || visualState === "active") {
        actions += '<button class="button button-secondary" type="button" data-action="live-call-end"' + (pending ? " disabled" : "") + '>' + esc(t("callEnd")) + '</button>';
      }
    }
    const permissionNote = access && access.answerCalls === false
      ? '<p class="muted-note">' + esc(t("callControlPermissionMissing")) + '</p>' : "";
    return '<section class="section-block" aria-label="' + esc(t("liveCallTitle")) + '"><div class="section-heading"><h2>' + esc(t("liveCallTitle")) + '</h2></div>' +
      '<div class="settings-card"><p><strong>' + esc(name) + '</strong>' + (phone && phone !== name ? ' · <span dir="ltr">' + esc(phone) + '</span>' : '') + '</p>' +
      '<p role="status">' + esc(status) + '</p><p class="muted-note">' + esc(t("audioLimit")) + '</p>' +
      (actions ? '<div class="wifi-actions">' + actions + '</div>' : "") + permissionNote + '</div></section>';
  }

  function callPermissionNotice() {
    if (state.sampleMode) return "";
    const access = state.live.callAccess;
    if (!access) return "";
    const parts = [];
    if (access.readCallLog === false) parts.push(t("callLogMissing"));
    if (access.callPhone === false) parts.push(t("callPhoneMissing"));
    if (!parts.length) return "";
    // The snapshot comes from the last sync; a permission granted on Android afterwards is only
    // visible after a fresh sync, so offer an explicit check instead of a dead-end notice.
    const refresh = state.wifi.connected
      ? '<button type="button" class="text-button" data-action="refresh-call-access">' + esc(t("callAccessRefresh")) + '</button>'
      : "";
    return '<aside class="notice-card" role="status"><span aria-hidden="true">!</span><p>' + esc(parts.join(" ")) + '</p>' + refresh + '</aside>';
  }

  function offlineBanner() {
    if (shell.online) return "";
    return '<aside class="notice-card" role="status"><span aria-hidden="true">!</span><p>' + esc(t("shellOfflineNote")) + '</p></aside>';
  }

  function shellCard() {
    const rows = [];
    rows.push('<div class="shell-line"><span class="status-pill ' + (shell.online ? "connected" : "disconnected") + '"><span class="status-dot" aria-hidden="true"></span>' + esc(shell.online ? t("shellOnline") : t("shellOffline")) + '</span><span class="shell-line-copy">' + esc(t("shellChecked")) + '</span></div>');
    rows.push('<div class="shell-line"><span class="status-pill ' + (shell.standalone ? "connected" : "") + '"><span class="status-dot" aria-hidden="true"></span>' + esc(shell.standalone ? t("shellStandalone") : t("shellBrowser")) + '</span></div>');
    if (!shell.secure) {
      rows.push('<p class="shell-warning">' + esc(t("shellInsecure")) + '</p>');
    } else if (!shell.supported) {
      rows.push('<p class="shell-warning">' + esc(t("shellUnsupported")) + '</p>');
    } else {
      rows.push('<p class="muted-note">' + esc(shell.cached ? t("shellCached") : t("shellNotCached")) + '</p>');
    }
    rows.push(updateBlock());
    if (!shell.updateReady && shell.supported && shell.secure) {
      rows.push('<p class="muted-note">' + esc(t("shellUpToDate")) + ' · ' + esc(t("shellVersion").replace("{version}", SHELL_VERSION)) + '</p>');
    }
    return '<div class="settings-card shell-card">' + rows.join("") + '</div>';
  }

  // The same user-controlled update block is used on Home and in Settings: a waiting
  // worker is only mentioned when one really is waiting, and nothing swaps until the tap.
  function updateBlock() {
    if (!shell.updateReady) return "";
    return '<div class="shell-update"><strong>' + esc(t("shellUpdateReady")) + '</strong><p>' + esc(t("shellUpdateCopy")) + '</p><button type="button" class="button button-primary" data-action="shell-update"' + (shell.updating ? " disabled" : "") + '>' + esc(shell.updating ? t("shellUpdating") : t("shellUpdateNow")) + '</button></div>';
  }

  function installCard() {
    const standalone = window.matchMedia("(display-mode: standalone)").matches || navigator.standalone === true;
    if (standalone) return "";
    return '<details class="install-card"><summary><span class="install-icon">' + icon("phone", 22) + '</span><span class="install-summary"><strong>' + esc(t("installTitle")) + '</strong><small>' + esc(t("installSteps")) + '</small></span>' + icon("chevron", 17) + '</summary><p>' + esc(t("installCopy")) + '</p>' + (installPrompt ? '<button type="button" class="button button-secondary" data-action="install">' + esc(t("installAction")) + '</button>' : '') + '</details>';
  }

  // The shell is only claimed as cached for offline use when every file the app needs is
  // really in the cache; the checkable set excludes the separate demo page.
  const SHELL_CACHE_URLS = ["./index.html", "./app.css", "./app.js", "./app-data.js", "./shell-copy.js", "./wifi-copy.js", "./wifi-transport.js", "./vendor/jsQR.js", "./manifest.webmanifest", "./icons/phone-bridge-1024.png"];
  function shellCached() {
    if (!window.caches) return Promise.resolve(false);
    return caches.keys().then(function (names) {
      if (!names.some(function (name) { return name.indexOf("phonebridge-pwa-shell-") === 0; })) return false;
      return Promise.all(SHELL_CACHE_URLS.map(function (url) {
        return caches.match(url).then(function (hit) { return !!hit; });
      })).then(function (hits) {
        return hits.every(Boolean);
      });
    }).catch(function () { return false; });
  }

  function recordRowButton(item, kind, title, subtitle, trailing) {
    return '<button type="button" class="record-row" data-action="' + kind + '" data-id="' + esc(item.id) + '" aria-label="' + esc(title + (subtitle ? ", " + subtitle : "")) + '">' +
      avatar(item, 46) + '<span class="record-copy"><strong>' + esc(title) + '</strong><small>' + esc(subtitle || "") + '</small></span>' +
      (trailing || icon("chevron", 16)) + '</button>';
  }

  // The weekly summary is computed on the phone from the synced data alone: nothing is
  // fetched, sent or stored anywhere else. In sample mode it describes only the demo data.
  function weeklyActivity() {
    const data = sampleData();
    const now = new Date();
    const startMs = new Date(now.getFullYear(), now.getMonth(), now.getDate() - 6).getTime();
    const dayLength = 24 * 60 * 60 * 1000;
    const dayLabels = {};
    const days = [];
    for (let index = 0; index < 7; index += 1) {
      const day = new Date(startMs + index * dayLength);
      const key = day.toDateString();
      if (!(key in dayLabels)) {
        try { dayLabels[key] = new Intl.DateTimeFormat(locale(), { weekday: "narrow" }).format(day); }
        catch (_) { dayLabels[key] = ""; }
      }
      days.push({ label: dayLabels[key], calls: 0, messages: 0 });
    }
    const contacts = {};
    let calls = 0;
    let messages = 0;
    (data.calls || []).forEach(function (call) {
      const time = new Date(call.date).getTime();
      if (!Number.isFinite(time) || time < startMs || time >= startMs + 7 * dayLength) return;
      const index = Math.floor((time - startMs) / dayLength);
      days[index].calls += 1;
      calls += 1;
      const key = phoneDigits(personPhone(call)) || personName(call);
      if (!key) return;
      const entry = contacts[key] || (contacts[key] = { name: personName(call), count: 0 });
      entry.count += 1;
    });
    (data.conversations || []).forEach(function (conversation) {
      (conversation.messages || []).forEach(function (message) {
        const time = new Date(message.date).getTime();
        if (!Number.isFinite(time) || time < startMs || time >= startMs + 7 * dayLength) return;
        const index = Math.floor((time - startMs) / dayLength);
        days[index].messages += 1;
        messages += 1;
        const contact = displayContactForConversation(conversation);
        const key = phoneDigits(contact.phone) || contact.name;
        if (!key) return;
        const entry = contacts[key] || (contacts[key] = { name: contact.name, count: 0 });
        entry.count += 1;
      });
    });
    const busiest = Object.keys(contacts).map(function (key) { return contacts[key]; })
      .sort(function (a, b) { return b.count - a.count; }).slice(0, 3);
    let max = 1;
    days.forEach(function (day) { if (day.calls + day.messages > max) max = day.calls + day.messages; });
    return { days: days, calls: calls, messages: messages, busiest: busiest, max: max };
  }

  function weeklySummaryCard() {
    const summary = weeklyActivity();
    if (!summary.calls && !summary.messages) {
      return '<section class="section-block"><div class="section-heading"><h2>' + esc(t("weeklyTitle")) + '</h2></div>' +
        '<div class="settings-card week-card"><p class="muted-note week-empty">' + esc(t("weeklyEmpty")) + '</p></div></section>';
    }
    const bars = summary.days.map(function (day) {
      const messageHeight = Math.round(day.messages / summary.max * 100);
      const callHeight = Math.round(day.calls / summary.max * 100);
      return '<div class="week-bar"><div class="week-bar-track" role="img" aria-label="' +
        esc(t("callsCount") + " " + day.calls + " · " + t("messagesCount") + " " + day.messages) + '">' +
        '<div class="week-bar-messages" style="height:' + messageHeight + '%"></div>' +
        '<div class="week-bar-calls" style="height:' + callHeight + '%"></div></div>' +
        '<span class="week-bar-label">' + esc(day.label) + '</span></div>';
    }).join("");
    const busiest = summary.busiest.map(function (entry) {
      return '<span class="week-contact">' + esc(entry.name) + ' · ' + entry.count + '</span>';
    }).join("");
    return '<section class="section-block"><div class="section-heading"><h2>' + esc(t("weeklyTitle")) + '</h2></div>' +
      '<div class="settings-card week-card">' +
      '<div class="week-chart">' + bars + '</div>' +
      '<div class="week-totals"><span>' + esc(t("callsCount")) + ' · ' + summary.calls + '</span><span>' + esc(t("messagesCount")) + ' · ' + summary.messages + '</span></div>' +
      (busiest ? '<div class="week-busiest"><strong>' + esc(t("busiest")) + '</strong>' + busiest + '</div>' : "") +
      '</div></section>';
  }

  function renderHome() {
    const data = sampleData();
    const calls = data.calls.slice().sort(function (a, b) { return b.date - a.date; });
    const conversations = data.conversations.slice().sort(function (a, b) { return (latestMessage(b) || {}).date - (latestMessage(a) || {}).date; });
    const recentCalls = calls.length
      ? calls.slice(0, 2).map(function (call) { return recordRowButton(call, "open-call", personName(call), t(call.direction) + " · " + dateText(call.date, true)); }).join("")
      : emptyListState("", "emptyCalls");
    const recentMessages = conversations.length
      ? conversations.slice(0, 2).map(function (conversation) {
        const message = latestMessage(conversation);
        const contact = displayContactForConversation(conversation);
        return recordRowButton({ id: conversation.id, contactId: conversation.contactId, name: contact.name, phone: contact.phone }, "open-thread", contact.name, message ? message.text + " · " + timeText(message.date) : "");
      }).join("")
      : emptyListState("", "emptyMessages");
    const hasStats = state.sampleMode || data.calls.length || data.conversations.length || data.contacts.length;

    return '<section class="home-hero"><p class="eyebrow">' + esc(state.sampleMode ? t("sampleMode") : t("appName")) + '</p><h1>' + esc(t("greeting")) + '</h1><p class="hero-copy">' + esc(t("greetingSub")) + '</p></section>' +
      offlineBanner() + connectionCard() + liveCallCard() + modeNotice() + liveFileCard() +
      (hasStats ? '<section class="stats-grid" aria-label="' + esc(state.sampleMode ? t("sampleOnly") : t("liveBadge")) + '"><article class="stat-card"><span>' + esc(t("callsCount")) + '</span><strong>' + data.calls.length + '</strong></article><article class="stat-card"><span>' + esc(t("messagesCount")) + '</span><strong>' + data.conversations.length + '</strong></article><article class="stat-card"><span>' + esc(t("contactsCount")) + '</span><strong>' + data.contacts.length + '</strong></article></section>' : '') +
      weeklySummaryCard() +
      '<section class="section-block"><div class="section-heading"><h2>' + esc(t("quickSearch")) + '</h2></div><div class="quick-actions"><button class="quick-action" type="button" data-action="go-search">' + icon("search", 20) + '<span>' + esc(t("search")) + '</span></button><button class="quick-action" type="button" data-action="go-call-log">' + icon("list", 20) + '<span>' + esc(t("callLog")) + '</span></button></div></section>' +
      '<section class="section-block"><div class="section-heading"><h2>' + esc(t("recentCalls")) + '</h2><button class="text-button" type="button" data-action="go-tab" data-tab="calls">' + esc(t("seeAll")) + '</button></div>' + recentCalls + '</section>' +
      '<section class="section-block"><div class="section-heading"><h2>' + esc(t("recentMessages")) + '</h2><button class="text-button" type="button" data-action="go-tab" data-tab="messages">' + esc(t("seeAll")) + '</button></div>' + recentMessages + '</section>' +
      (!state.sampleMode ? '<section class="sample-cta"><div class="sample-cta-icon">' + icon("info", 19) + '</div><div class="sample-cta-copy"><strong>' + esc(t("sampleMode")) + '</strong><p>' + esc(t("sampleCopy")) + '</p></div><button class="button button-primary" type="button" data-action="enter-sample">' + esc(t("trySample")) + '</button></section>' : '') +
      updateBlock() +
      installCard();
  }

  function listSearch(value, focusKey, placeholder, searchAll) {
    return '<div class="search-field-wrap"><label class="search-field"><span class="visually-hidden">' + esc(placeholder) + '</span>' + icon("search", 18) + '<input type="search" autocomplete="off" data-focus-key="' + esc(focusKey) + '" data-input="list-search" value="' + esc(value || "") + '" placeholder="' + esc(placeholder) + '"></label>' +
      (searchAll && value ? '<button type="button" class="text-button" data-action="search-all" data-query="' + esc(value) + '">' + esc(t("searchAll")) + '</button>' : '') + '</div>';
  }

  function dialerCard(route) {
    if (state.sampleMode) return "";
    const number = route.data.dialNumber || "";
    const unavailable = !state.wifi.connected || (state.live.callAccess && state.live.callAccess.callPhone === false) || !!state.live.activeCall;
    const digits = ["1", "2", "3", "4", "5", "6", "7", "8", "9", "*", "0", "#"];
    const keys = digits.map(function (digit) {
      return '<button type="button" class="dial-key" data-action="dial-digit" data-digit="' + digit + '">' + digit + '</button>';
    }).join("");
    return '<section class="section-block dialer-section" aria-label="' + esc(t("dialerTitle")) + '"><div class="section-heading"><h2>' + esc(t("dialerTitle")) + '</h2></div>' +
      '<div class="settings-card dialer-card"><p class="muted-note dialer-note">' + esc(t("dialerHint")) + '</p>' +
      '<div class="dial-number-line"><input type="tel" inputmode="tel" autocomplete="tel" data-input="dial-number" data-focus-key="dial-number" aria-label="' + esc(t("dialerPlaceholder")) + '" placeholder="' + esc(t("dialerPlaceholder")) + '" value="' + esc(number) + '">' +
      '<button type="button" class="dial-icon-button" data-action="dial-delete" aria-label="' + esc(t("dialerDelete")) + '" title="' + esc(t("dialerDelete")) + '">⌫</button>' +
      '<button type="button" class="text-button dial-clear" data-action="dial-clear">' + esc(t("dialerClear")) + '</button></div>' +
      '<div class="dialpad-grid" role="group" aria-label="' + esc(t("dialerTitle")) + '">' + keys + '</div>' +
      '<button type="button" class="button button-primary button-wide dial-call-button" data-action="dial-call"' + (number.trim() && !unavailable ? "" : " disabled") + '>' + icon("call", 16) + '<span>' + esc(t("dialerCall")) + '</span></button></div></section>';
  }

  function renderCalls(route) {
    const query = route.data.query || "";
    const data = sampleData();
    const calls = data.calls.slice().sort(function (a, b) { return b.date - a.date; }).filter(function (call) {
      return !query || matches(personName(call), query) || matches(personPhone(call), query);
    });
    const action = '<button type="button" class="button button-secondary heading-action" data-action="go-call-log">' + icon("list", 17) + '<span>' + esc(t("callLog")) + '</span></button>';
    let body = "";
    if (calls.length) body = '<div class="record-list">' + calls.map(function (call) {
      return recordRowButton(call, "open-call", personName(call), t(call.direction) + " · " + dateText(call.date, true), '<span class="row-end">' + (call.direction === "missed" ? '<span class="missed-dot" aria-label="' + esc(t("missed")) + '"></span>' : icon("chevron", 16)) + '</span>');
    }).join("") + '</div>';
    else body = emptyListState(query, "emptyCalls");
    return pageHeading(t("calls"), listSubtitle(), action) + liveCallCard() + dialerCard(route) + modeNotice() + callPermissionNotice() + listSearch(query, "calls-search", t("searchPlaceholder"), true) + body;
  }

  function smsPermissionNotice() {
    if (state.sampleMode) return "";
    const access = state.live.smsAccess;
    if (!access) return "";
    const parts = [];
    if (access.capable === false) {
      parts.push(t("smsUnsupported"));
    } else {
      if (access.read === false) parts.push(t("smsReadMissing"));
      if (access.receive === false) parts.push(t("smsReceiveMissing"));
      if (access.send === false) parts.push(t("smsSendMissing"));
    }
    if (!parts.length) return "";
    return '<aside class="notice-card" role="status"><span aria-hidden="true">!</span><p>' + esc(parts.join(" ")) + '</p></aside>';
  }

  function renderMessages(route) {
    const query = route.data.query || "";
    const conversations = sampleData().conversations.slice().sort(function (a, b) { return (latestMessage(b) || {}).date - (latestMessage(a) || {}).date; }).filter(function (conversation) {
      const contact = displayContactForConversation(conversation);
      return !query || matches(contact.name, query) || matches(contact.phone, query) || conversation.messages.some(function (message) { return matches(message.text, query); });
    });
    const action = '<button type="button" class="button button-primary heading-action" data-action="new-message">' + icon("message", 17) + '<span>' + esc(t("compose")) + '</span></button>';
    let body = "";
    if (conversations.length) body = '<div class="record-list">' + conversations.map(function (conversation) {
      const contact = displayContactForConversation(conversation);
      const last = latestMessage(conversation) || {};
      const simLabel = conversationSimLabel(conversation);
      const meta = '<span>' + esc(simLabel) + '</span>' + (state.sampleMode ? ruleChipHtml(contact) : '');
      return '<button type="button" class="record-row" data-action="open-thread" data-id="' + esc(conversation.id) + '">' + avatar(contact, 46) +
        '<span class="record-copy"><span class="record-top"><strong>' + esc(contact.name) + '</strong><time>' + esc(timeText(last.date)) + '</time></span><small class="ellipsis">' + esc(last.text || "") + '</small><span class="record-meta">' + meta + '</span></span>' + icon("chevron", 16) + '</button>';
    }).join("") + '</div>';
    else body = emptyListState(query, "emptyMessages");
    return pageHeading(t("messages"), listSubtitle(), action) + modeNotice() + smsPermissionNotice() + listSearch(query, "messages-search", t("searchPlaceholder"), true) + body;
  }

  // Honest status for a denied or revoked Android contact permission: the mirrored list is
  // empty because Android sent nothing, not because the phone has no contacts.
  function contactsPermissionNotice() {
    if (state.sampleMode) return "";
    const access = state.live.contactsAccess;
    if (!access) return "";
    if (access.readContacts !== false) return "";
    return '<aside class="notice-card" role="status"><span aria-hidden="true">!</span><p>' + esc(t("contactsAccessDenied")) + '</p></aside>';
  }

  function renderContacts(route) {
    const query = route.data.query || "";
    const contacts = sampleData().contacts.slice().sort(function (a, b) { return a.name.localeCompare(b.name, locale()); }).filter(function (contact) {
      return !query || matches(contact.name, query) || matches(contact.phone, query);
    });
    const body = contacts.length
      ? '<div class="record-list">' + contacts.map(function (contact) {
        return recordRowButton(contact, "open-contact", contact.name, contact.phone, '<span class="record-trailing">' + (state.sampleMode ? ruleChipHtml(contact) : '') + icon("chevron", 16) + '</span>');
      }).join("") + '</div>'
      : emptyListState(query, "emptyContacts");
    return pageHeading(t("contacts"), listSubtitle()) + modeNotice() + contactsPermissionNotice() + listSearch(query, "contacts-search", t("searchPlaceholder"), true) + body;
  }

  function renderThread(route) {
    const conversation = conversationFor(route.data.id);
    if (!conversation) return '<button type="button" class="back-button" data-action="back">' + icon("back", 18) + esc(t("back")) + '</button>' + pageHeading(t("messages"), listSubtitle()) + emptyListState("", "emptyMessages");
    const contact = displayContactForConversation(conversation);
    const messages = conversation.messages.slice().sort(function (a, b) { return a.date - b.date; });
    let simControl = "";
    if (state.sampleMode) {
      simControl = '<div class="thread-sim"><label for="thread-sim">' + esc(t("sim")) + '</label><select id="thread-sim" data-change="sim" data-id="' + esc(conversation.id) + '"><option' + (conversation.sim === "Personal" ? ' selected' : '') + '>Personal</option><option' + (conversation.sim === "Travel" ? ' selected' : '') + '>Travel</option></select><label for="thread-rule">' + esc(t("notificationRules")) + '</label><select id="thread-rule" data-change="rule" data-id="' + esc(contact.id) + '"><option value="ring"' + (contact.rule === "ring" ? ' selected' : '') + '>' + esc(t("ring")) + '</option><option value="silent"' + (contact.rule === "silent" ? ' selected' : '') + '>' + esc(t("silent")) + '</option><option value="muted"' + (contact.rule === "muted" ? ' selected' : '') + '>' + esc(t("muted")) + '</option></select><label for="thread-quiet-override">' + esc(t("quietOverride")) + '</label><input id="thread-quiet-override" type="checkbox" data-change="quiet-override" data-id="' + esc(contact.id) + '"' + (contact.quietOverride ? ' checked' : '') + '><span>' + esc(t("sampleOnly")) + '</span></div>';
    } else if ((state.live.sims || []).length) {
      simControl = '<div class="thread-sim"><label for="thread-sim">' + esc(t("sim")) + '</label><select id="thread-sim" data-change="sim" data-id="' + esc(conversation.id) + '">' + state.live.sims.map(function (sim) {
        return '<option value="' + esc(sim.id) + '"' + (String(conversation.simID || "") === String(sim.id) ? ' selected' : '') + '>' + esc(sim.name) + '</option>';
      }).join("") + '</select></div>';
    }
    return '<button type="button" class="back-button" data-action="back">' + icon("back", 18) + esc(t("back")) + '</button>' +
      '<section class="thread-heading">' + avatar(contact, 48) + '<div class="record-copy"><h1>' + esc(contact.name) + '</h1><small>' + esc(contact.phone) + '</small></div>' + (state.sampleMode ? ruleChipHtml(contact) : '') + '</section>' +
      modeNotice() + simControl +
      '<section class="thread-messages" aria-label="' + esc(t("messages")) + '">' + messages.map(function (message) {
        let status = "";
        if (message.out) {
          if (state.sampleMode) status = '<small>' + esc(t("sampleOnly")) + '</small>';
          else if (["waiting", "queued", "rejected", "failed"].includes(message.deliveryState)) {
            const label = message.deliveryState === "waiting" ? t("waitingToSend") :
              message.deliveryState === "queued" ? t("smsSending") :
              message.deliveryState === "rejected" ? t("smsRejected") : t("smsStatusFailed");
            const detail = message.deliveryDetail ? " — " + message.deliveryDetail : "";
            status = '<small>' + esc(label + detail) + ' <button type="button" class="text-button" data-action="retry-message" data-id="' + esc(message.id) + '">' + esc(t("retry")) + '</button></small>';
          }
          else if (message.delivery === "complete") status = '<small>' + esc(t("smsStatusDelivered")) + '</small>';
          else if (message.delivery === "pending") status = '<small>' + esc(t("smsStatusPending")) + '</small>';
          else if (message.delivery === "failed") status = '<small>' + esc(t("smsStatusFailed")) + '</small>';
        } else if (!state.sampleMode) {
          if (message.read === true) status = '<small>' + esc(t("smsStatusRead")) + '</small>';
          else if (message.read === false) status = '<small>' + esc(t("smsStatusUnread")) + '</small>';
        }
        return '<article class="message-bubble ' + (message.out ? "outgoing" : "incoming") + '"><p>' + esc(message.text) + '</p><time>' + esc(dateText(message.date, true)) + '</time>' + status + '</article>';
      }).join("") + '</section>' +
      '<form class="composer" data-form="send-message"><label class="visually-hidden" for="message-draft">' + esc(state.sampleMode ? t("messagePlaceholder") : t("liveMessagePlaceholder")) + '</label><textarea id="message-draft" rows="1" data-focus-key="message-draft" data-input="draft" placeholder="' + esc(state.sampleMode ? t("messagePlaceholder") : t("liveMessagePlaceholder")) + '"' + (route.data.draft ? ' value="' + esc(route.data.draft) + '"' : '') + '>' + esc(route.data.draft || "") + '</textarea><button class="send-button" type="submit" aria-label="' + esc(t("send")) + '">' + icon("send", 19) + '</button></form>' +
      (state.sampleMode ? '<p class="form-footnote">' + esc(t("sampleCopy")) + '</p>' : '');
  }

  function renderContactDetail(route) {
    const contact = contactFor(route.data.id);
    if (!contact) return '<button type="button" class="back-button" data-action="back">' + icon("back", 18) + esc(t("back")) + '</button>' + pageHeading(t("contacts"), listSubtitle()) + emptyListState("", "emptyContacts");
    const ruleCard = state.sampleMode
      ? '<section class="settings-card"><div class="setting-line"><div><strong>' + esc(t("notificationRules")) + '</strong><small>' + esc(t("sampleOnly")) + '</small></div><select aria-label="' + esc(t("notificationRules")) + '" data-change="rule" data-id="' + esc(contact.id) + '"><option value="ring"' + (contact.rule === "ring" ? ' selected' : '') + '>' + esc(t("ring")) + '</option><option value="silent"' + (contact.rule === "silent" ? ' selected' : '') + '>' + esc(t("silent")) + '</option><option value="muted"' + (contact.rule === "muted" ? ' selected' : '') + '>' + esc(t("muted")) + '</option></select></div><label class="setting-line" for="contact-quiet-override"><span><strong>' + esc(t("quietOverride")) + '</strong><small>' + esc(t("quietOverrideHint")) + '</small></span><input id="contact-quiet-override" type="checkbox" data-change="quiet-override" data-id="' + esc(contact.id) + '"' + (contact.quietOverride ? ' checked' : '') + '></label></section>'
      : '';
    return '<button type="button" class="back-button" data-action="back">' + icon("back", 18) + esc(t("back")) + '</button>' + modeNotice() +
      '<section class="contact-profile"><div class="profile-avatar">' + avatar(contact, 82) + '</div><h1>' + esc(contact.name) + '</h1><p class="phone-number">' + esc(contact.phone) + '</p><div class="profile-actions"><button class="button button-secondary" type="button" data-action="demo-call" data-phone="' + esc(contact.phone) + '" data-name="' + esc(contact.name) + '">' + icon("call", 17) + '<span>' + esc(t("call")) + '</span></button><button class="button button-primary" type="button" data-action="message-contact" data-id="' + esc(contact.id) + '">' + icon("message", 17) + '<span>' + esc(t("message")) + '</span></button></div></section>' +
      ruleCard +
      '<aside class="notice-card"><span>' + icon("info", 18) + '</span><p>' + esc(state.sampleMode ? t("demoCall") : (state.wifi.connected && state.live.callAccess && state.live.callAccess.callPhone === false ? t("callPhoneMissing") : t("callLimit"))) + '</p></aside>';
  }

  function renderCompose(route) {
    const contacts = sampleData().contacts;
    const selected = route.data.contactId || "";
    if (!contacts.length) {
      return '<button type="button" class="back-button" data-action="back">' + icon("back", 18) + esc(t("back")) + '</button>' + pageHeading(t("newMessage"), listSubtitle()) + modeNotice() +
        emptyListState("", "emptyContacts") + (state.wifi.connected ? '' : '<button class="button button-primary" type="button" data-action="enter-sample">' + esc(t("trySample")) + '</button>');
    }
    return '<button type="button" class="back-button" data-action="back">' + icon("back", 18) + esc(t("back")) + '</button>' + pageHeading(t("newMessage"), state.sampleMode ? t("sampleCopy") : listSubtitle()) + modeNotice() +
      '<form class="compose-form" data-form="compose-message"><label for="compose-contact">' + esc(t("chooseContact")) + '</label><select id="compose-contact" required data-change="compose-contact"><option value="">' + esc(t("selectContact")) + '</option>' + contacts.map(function (contact) { return '<option value="' + esc(contact.id) + '"' + (selected === contact.id ? ' selected' : '') + '>' + esc(contact.name) + ' · ' + esc(contact.phone) + '</option>'; }).join("") + '</select><label for="compose-text">' + esc(t("message")) + '</label><textarea id="compose-text" rows="5" required data-focus-key="compose-text" data-input="compose-draft" placeholder="' + esc(state.sampleMode ? t("messagePlaceholder") : t("liveMessagePlaceholder")) + '">' + esc(route.data.text || "") + '</textarea>' + (state.sampleMode ? '<p class="form-footnote">' + esc(t("localSent")) + '</p>' : '') + '<button class="button button-primary button-wide" type="submit">' + icon("send", 17) + '<span>' + esc(t("send")) + '</span></button></form>';
  }

  function pushRecentSearch(query) {
    const value = String(query || "").trim();
    if (value.length < 2) return;
    state.recentSearches = state.recentSearches.filter(function (item) { return item.toLocaleLowerCase(locale()) !== value.toLocaleLowerCase(locale()); });
    state.recentSearches.unshift(value);
    state.recentSearches = state.recentSearches.slice(0, 6);
    save();
  }

  function searchGroups(query) {
    const data = sampleData();
    if (!query) return { messages: [], calls: [], contacts: [] };
    const messages = [];
    data.conversations.forEach(function (conversation) {
      const contact = displayContactForConversation(conversation);
      conversation.messages.forEach(function (message) {
        if (matches(message.text, query)) messages.push({ conversation: conversation, message: message, contact: contact });
      });
    });
    messages.sort(function (a, b) { return b.message.date - a.message.date; });
    return {
      messages: messages.slice(0, 20),
      calls: data.calls.filter(function (call) { return matches(personName(call), query) || matches(personPhone(call), query); }),
      contacts: data.contacts.filter(function (contact) { return matches(contact.name, query) || matches(contact.phone, query); })
    };
  }

  function searchResult(action, id, title, subtitle, iconName) {
    return '<button type="button" class="search-result" data-action="' + action + '" data-id="' + esc(id) + '"><span class="search-result-icon">' + icon(iconName, 17) + '</span><span class="record-copy"><strong>' + esc(title) + '</strong><small>' + esc(subtitle || "") + '</small></span>' + icon("chevron", 15) + '</button>';
  }

  function renderSearch(route) {
    const query = route.data.query || "";
    const groups = searchGroups(query);
    const hasResults = groups.messages.length || groups.calls.length || groups.contacts.length;
    let content = '';
    if (!query.trim()) {
      content = state.recentSearches.length
        ? '<div class="section-heading"><h2>' + esc(t("recentSearches")) + '</h2><button class="text-button" type="button" data-action="clear-searches">' + esc(t("clear")) + '</button></div><div class="recent-searches">' + state.recentSearches.map(function (term) { return '<button type="button" class="recent-search" data-action="use-recent" data-query="' + esc(term) + '">' + icon("clock", 15) + '<span>' + esc(term) + '</span></button>'; }).join("") + '</div>'
        : emptyState(t("searchAll"), state.sampleMode ? t("sampleCopy") : (state.wifi.connected ? "" : t("pairingUnavailable")));
    } else if (!hasResults) {
      content = emptyState(t("noResults"), state.sampleMode ? "" : (state.wifi.connected ? "" : t("pairingUnavailable")));
    } else {
      if (groups.messages.length) content += '<section class="search-group"><h2>' + esc(t("messages")) + '</h2>' + groups.messages.map(function (result) { return searchResult("search-thread", result.conversation.id, result.contact.name, result.message.text, "message"); }).join("") + '</section>';
      if (groups.calls.length) content += '<section class="search-group"><h2>' + esc(t("calls")) + '</h2>' + groups.calls.map(function (call) { return searchResult("search-call", call.id, personName(call), t(call.direction) + " · " + dateText(call.date, true), "call"); }).join("") + '</section>';
      if (groups.contacts.length) content += '<section class="search-group"><h2>' + esc(t("contacts")) + '</h2>' + groups.contacts.map(function (contact) { return searchResult("search-contact", contact.id, contact.name, contact.phone, "contacts"); }).join("") + '</section>';
    }
    return '<button type="button" class="back-button" data-action="back">' + icon("back", 18) + esc(t("back")) + '</button>' + pageHeading(t("search"), t("searchAll")) + modeNotice() +
      '<form class="global-search-form" data-form="global-search"><label class="search-field"><span class="visually-hidden">' + esc(t("searchPlaceholder")) + '</span>' + icon("search", 19) + '<input type="search" autocomplete="off" data-focus-key="global-search" data-input="global-query" value="' + esc(query) + '" placeholder="' + esc(t("searchPlaceholder")) + '"></label></form>' + content;
  }

  function callLogResults(route) {
    let calls = sampleData().calls.slice();
    const query = route.data.query || "";
    const range = route.data.range || "all";
    const now = Date.now();
    calls = calls.filter(function (call) {
      if (query && !matches(personName(call), query) && !matches(personPhone(call), query)) return false;
      if (range === "week" && call.date < now - 7 * 86400000) return false;
      if (range === "month" && call.date < now - 30 * 86400000) return false;
      if (range === "custom") {
        const from = route.data.from ? new Date(route.data.from + "T00:00:00").getTime() : -Infinity;
        const to = route.data.to ? new Date(route.data.to + "T23:59:59.999").getTime() : Infinity;
        if (call.date < from || call.date > to) return false;
      }
      return true;
    });
    return calls.sort(function (a, b) { return b.date - a.date; });
  }

  function renderCallLog(route) {
    const range = route.data.range || "all";
    const calls = callLogResults(route);
    const options = [["all", "allDates"], ["week", "last7Days"], ["month", "last30Days"], ["custom", "customRange"]];
    return '<button type="button" class="back-button" data-action="back">' + icon("back", 18) + esc(t("back")) + '</button>' +
      pageHeading(t("callLog"), listSubtitle(), '<button type="button" class="button button-secondary heading-action" data-action="export-log"' + (!calls.length ? ' disabled' : '') + '>' + icon("export", 17) + '<span>' + esc(t("export")) + '</span></button>') + modeNotice() +
      '<div class="call-log-tools"><label class="field-label" for="call-range">' + esc(t("dateRange")) + '</label><select id="call-range" data-change="call-range">' + options.map(function (option) { return '<option value="' + option[0] + '"' + (range === option[0] ? ' selected' : '') + '>' + esc(t(option[1])) + '</option>'; }).join("") + '</select>' +
      (range === "custom" ? '<div class="date-range-fields"><label>' + esc(t("from")) + '<input type="date" data-change="call-from" value="' + esc(route.data.from || "") + '"></label><label>' + esc(t("to")) + '<input type="date" data-change="call-to" value="' + esc(route.data.to || "") + '"></label></div>' : '') +
      '<label class="field-label" for="call-log-search">' + esc(t("search")) + '</label><input id="call-log-search" class="plain-input" type="search" data-focus-key="call-log-search" data-input="call-log-query" value="' + esc(route.data.query || "") + '" placeholder="' + esc(t("searchPlaceholder")) + '"></div>' +
      (calls.length ? '<div class="record-list">' + calls.map(function (call) { return recordRowButton(call, "open-call", personName(call), t(call.direction) + " · " + dateText(call.date, true) + (call.duration ? " · " + durationText(call.duration) : ""), '<span class="record-call-meta">' + esc(callSimLabel(call)) + (call.usedSpeaker ? ' · ' + esc(t("speakerUsed")) : "") + '</span>'); }).join("") + '</div>' : emptyListState(route.data.query, "noCallsRange"));
  }

  function renderCallDetail(route) {
    const call = callFor(route.data.id);
    if (!call) return '<button type="button" class="back-button" data-action="back">' + icon("back", 18) + esc(t("back")) + '</button>' + pageHeading(t("callDetails"), listSubtitle()) + emptyListState("", "emptyCalls");
    const phone = personPhone(call);
    const name = personName(call);
    const sim = callSimLabel(call);
    return '<button type="button" class="back-button" data-action="back">' + icon("back", 18) + esc(t("back")) + '</button>' + modeNotice() +
      '<section class="detail-card"><div class="detail-avatar">' + avatar(call, 76) + '</div><h1>' + esc(name) + '</h1><p class="phone-number">' + esc(callPhoneText(call)) + '</p><span class="direction-chip ' + (call.direction === "missed" ? "is-missed" : "") + '">' + icon("call", 15) + esc(t(call.direction)) + '</span>' +
      '<p class="phone-number call-detail-date">' + esc(dateText(call.date, true)) + '</p><dl class="detail-list"><div><dt>' + esc(t("duration")) + '</dt><dd>' + esc(durationText(call.duration)) + '</dd></div><div><dt>' + esc(t("sim")) + '</dt><dd>' + esc(sim || "—") + '</dd></div>' + (call.usedSpeaker === true ? '<div><dt>' + esc(t("speakerUsed")) + '</dt><dd>✓</dd></div>' : '') + '</dl>' +
      (phone ? '<button class="button button-secondary button-wide" type="button" data-action="demo-call" data-phone="' + esc(phone) + '" data-name="' + esc(name) + '">' + icon("call", 17) + '<span>' + esc(t("call")) + '</span></button>' : '') + '</section>';
  }

  function renderSettings() {
    const languageOptions = LANGUAGES.map(function (item) { return '<option value="' + esc(item.code) + '"' + (item.code === state.language ? ' selected' : '') + '>' + esc(item.name) + '</option>'; }).join("");
    const themes = [["system", "system"], ["light", "light"], ["dark", "dark"]].map(function (item) { return '<option value="' + item[0] + '"' + (state.theme === item[0] ? ' selected' : '') + '>' + esc(t(item[1])) + '</option>'; }).join("");
    const modeButton = state.sampleMode
      ? '<button class="button button-secondary button-wide" type="button" data-action="leave-sample">' + esc(t("leaveSample")) + '</button>'
      : '<button class="button button-primary button-wide" type="button" data-action="enter-sample">' + esc(t("trySample")) + '</button>';
    const dataControl = state.sampleMode
      ? '<button class="button button-danger button-wide" type="button" data-action="clear-sample">' + icon("trash", 17) + '<span>' + esc(t("clearDemoData")) + '</span></button>'
      : (state.recentSearches.length
        ? '<p class="muted-note">' + esc(t("noCopiedData")) + '</p><p class="muted-note">' + esc(t("liveStorageNote")) + '</p><button class="button button-secondary button-wide" type="button" data-action="clear-searches">' + esc(t("recentSearches")) + ' · ' + esc(t("clear")) + '</button>'
        : '<p class="muted-note">' + esc(t("noCopiedData")) + '</p><p class="muted-note">' + esc(t("liveStorageNote")) + '</p>');
    return pageHeading(t("settings"), t("tagline")) + modeNotice() + offlineBanner() +
      '<section class="settings-section"><h2>' + esc(t("connection")) + '</h2>' + connectionCard() + '</section>' +
      '<section class="settings-section"><h2>' + esc(t("shellStatus")) + '</h2>' + shellCard() + '</section>' +
      '<section class="settings-section"><h2>' + esc(t("language")) + '</h2><div class="settings-card"><label class="setting-line" for="language-select"><span>' + icon("info", 18) + '<strong>' + esc(t("language")) + '</strong></span><select id="language-select" data-change="language">' + languageOptions + '</select></label></div></section>' +
      '<section class="settings-section"><h2>' + esc(t("appearance")) + '</h2><div class="settings-card"><label class="setting-line" for="theme-select"><span>' + icon(state.theme === "dark" ? "moon" : "sun", 18) + '<strong>' + esc(t("appearance")) + '</strong></span><select id="theme-select" data-change="theme">' + themes + '</select></label></div></section>' +
      '<section class="settings-section"><h2>' + esc(t("quietHours")) + '</h2><div class="settings-card"><p>' + esc(t("quietHoursCopy")) + '</p><label class="setting-line" for="quiet-enable"><span>' + icon("moon", 18) + '<strong>' + esc(t("quietEnable")) + '</strong></span><input id="quiet-enable" type="checkbox" data-change="quiet-enabled"' + (state.quiet.enabled ? ' checked' : '') + '></label><div class="setting-line"><label for="quiet-start"><strong>' + esc(t("quietStart")) + '</strong></label><input id="quiet-start" type="time" data-change="quiet-start" value="' + esc(state.quiet.start) + '"></div><div class="setting-line"><label for="quiet-end"><strong>' + esc(t("quietEnd")) + '</strong></label><input id="quiet-end" type="time" data-change="quiet-end" value="' + esc(state.quiet.end) + '"></div>' + (isQuietHoursActive() ? '<p class="quiet-active">' + esc(t("quietActiveNow")) + '</p>' : '') + '</div></section>' +
      '<section class="settings-section"><h2>' + esc(t("localData")) + '</h2><div class="settings-card"><p>' + esc(t("localDataCopy")) + '</p>' + dataControl + modeButton + '</div></section>' +
      '<section class="settings-section"><h2>' + esc(t("privacy")) + '</h2><div class="settings-card"><p>' + esc(t("privacyCopy")) + '</p></div></section>' +
      '<section class="settings-section"><h2>' + esc(t("platformLimits")) + '</h2><div class="settings-card limit-list"><p>' + esc(t("pairingLimit")) + '</p><p>' + esc(t("smsLimit")) + '</p><p>' + esc(t("callLimit")) + '</p><p>' + esc(t("notifyLimit")) + '</p><p>' + esc(t("filesLimit")) + '</p><p>' + esc(t("audioLimit")) + '</p><p>' + esc(t("storageLimit")) + '</p></div></section>' +
      '<footer class="settings-footer"><span>' + esc(t("about")) + '</span><span>' + esc(t("shellVersion").replace("{version}", SHELL_VERSION)) + '</span></footer>' + installCard();
  }

  function activeTabFor(name) {
    if (name === "thread" || name === "compose") return "messages";
    if (name === "contact-detail") return "contacts";
    if (name === "call-log" || name === "call-detail") return "calls";
    if (name === "search") return "home";
    return mainTabs.includes(name) ? name : "home";
  }

  function renderTabs() {
    const active = activeTabFor(currentRoute().name);
    tabbar.setAttribute("aria-label", t("appName"));
    tabbar.innerHTML = mainTabs.map(function (tab) {
      const selected = active === tab;
      return '<button type="button" class="nav-item' + (selected ? ' is-active' : '') + '" data-action="go-tab" data-tab="' + tab + '" aria-current="' + (selected ? "page" : "false") + '">' + icon(tab, 21) + '<span>' + esc(t(tab)) + '</span></button>';
    }).join("");
  }

  function currentFocus() {
    const active = document.activeElement;
    if (!active || !active.dataset || !active.dataset.focusKey) return null;
    let selection = null;
    try { selection = [active.selectionStart, active.selectionEnd]; } catch (_) { selection = null; }
    return { key: active.dataset.focusKey, selection: selection };
  }

  function render(preserveFocus) {
    const focus = preserveFocus ? currentFocus() : null;
    const route = currentRoute();
    setDocumentPreferences();
    let content;
    switch (route.name) {
      case "calls": content = renderCalls(route); break;
      case "messages": content = renderMessages(route); break;
      case "contacts": content = renderContacts(route); break;
      case "settings": content = renderSettings(); break;
      case "thread": content = renderThread(route); break;
      case "contact-detail": content = renderContactDetail(route); break;
      case "compose": content = renderCompose(route); break;
      case "search": content = renderSearch(route); break;
      case "call-log": content = renderCallLog(route); break;
      case "call-detail": content = renderCallDetail(route); break;
      default: content = renderHome(); break;
    }
    appView.innerHTML = content;
    renderTabs();
    if (focus) {
      const next = Array.from(appView.querySelectorAll("[data-focus-key]")).find(function (element) { return element.dataset.focusKey === focus.key; });
      if (next) {
        next.focus({ preventScroll: true });
        if (focus.selection && typeof next.setSelectionRange === "function") {
          try { next.setSelectionRange(focus.selection[0], focus.selection[1]); } catch (_) { /* Some input types do not support selection. */ }
        }
      }
    }
  }

  function enterSample() {
    if (!state.sampleMode) {
      state.sampleMode = true;
      if (!validDemo(state.demo)) state.demo = seedDemo();
      save();
    }
    state.routes = [{ name: "home", data: {} }];
    render();
  }

  function leaveSample() {
    state.sampleMode = false;
    state.routes = [{ name: "home", data: {} }];
    save();
    render();
  }

  function openThread(id) {
    if (!conversationFor(id)) {
      showToast(t("sampleUnavailable"));
      return;
    }
    pushRoute("thread", { id: id, draft: "" });
  }

  function openContact(id) {
    if (!contactFor(id)) return;
    pushRoute("contact-detail", { id: id });
  }

  function openCall(id) {
    if (!callFor(id)) return;
    pushRoute("call-detail", { id: id });
  }

  function createOrFindConversation(contact) {
    return ensureConversationForContact(contact);
  }

  function sendSampleMessage(conversation, text) {
    conversation.messages.push({ id: "msg-" + Date.now().toString(36) + Math.random().toString(36).slice(2, 6), text: text, out: true, date: Date.now(), sample: true });
    save();
  }

  function exportCallLog() {
    const route = currentRoute();
    const calls = callLogResults(route);
    if (!calls.length) return;
    const lines = [t("callLog"), t(route.data.range === "week" ? "last7Days" : route.data.range === "month" ? "last30Days" : route.data.range === "custom" ? "customRange" : "allDates"), ""];
    calls.forEach(function (call) {
      const parts = [dateText(call.date, true), personName(call) + " (" + callPhoneText(call) + ")", t(call.direction)];
      if (call.duration) parts.push(durationText(call.duration));
      if (callSimLabel(call)) parts.push(callSimLabel(call));
      if (call.usedSpeaker) parts.push(t("speakerUsed"));
      if (state.sampleMode) parts.push(t("sampleOnly"));
      lines.push(parts.join(" | "));
    });
    const blob = new Blob([lines.join("\n")], { type: "text/plain;charset=utf-8" });
    const url = URL.createObjectURL(blob);
    const link = document.createElement("a");
    link.href = url;
    link.download = state.sampleMode ? "phonebridge-sample-call-log.txt" : "phonebridge-call-log.txt";
    document.body.appendChild(link);
    link.click();
    link.remove();
    window.setTimeout(function () { URL.revokeObjectURL(url); }, 30000);
    showToast(t("shareFallback"));
  }

  function scanWifiQr(title, description) {
    return new Promise(function (resolve, reject) {
      if (!window.isSecureContext || !navigator.mediaDevices || !navigator.mediaDevices.getUserMedia) {
        reject(new Error(t("wifiUnsupported")));
        return;
      }
      if (typeof window.jsQR !== "function") {
        reject(new Error("The bundled QR scanner did not load"));
        return;
      }
      const dialog = document.createElement("dialog");
      dialog.className = "wifi-dialog wifi-scan-dialog";
      dialog.setAttribute("aria-labelledby", "wifi-scan-title");
      dialog.innerHTML = '<form method="dialog" class="wifi-dialog-card"><div class="wifi-dialog-head"><div><p class="eyebrow">PhoneBridge · Wi-Fi</p><h2 id="wifi-scan-title"></h2></div><button class="wifi-close" type="submit" value="cancel" aria-label="Cancel">×</button></div><p class="wifi-dialog-copy"></p><div class="wifi-camera-frame"><video playsinline muted></video><div class="wifi-scan-guide" aria-hidden="true"></div></div><p class="wifi-dialog-status" role="status" aria-live="polite"></p><div class="wifi-dialog-actions"><button type="button" class="button button-secondary" data-scan-cancel></button></div></form>';
      dialog.querySelector("h2").textContent = title;
      dialog.querySelector(".wifi-dialog-copy").textContent = description;
      dialog.querySelector("[data-scan-cancel]").textContent = t("wifiCancel");
      const video = dialog.querySelector("video");
      const canvas = document.createElement("canvas");
      const context = canvas.getContext("2d", { willReadFrequently: true });
      const status = dialog.querySelector(".wifi-dialog-status");
      let stream = null;
      let frame = 0;
      let settled = false;
      const cleanup = function () {
        if (frame) cancelAnimationFrame(frame);
        if (stream) stream.getTracks().forEach(function (track) { track.stop(); });
        video.srcObject = null;
        if (dialog.open) dialog.close();
        dialog.remove();
      };
      const finish = function (error, value) {
        if (settled) return;
        settled = true;
        cleanup();
        if (error) reject(error); else resolve(value);
      };
      dialog.querySelector("[data-scan-cancel]").addEventListener("click", function () {
        const error = new Error(t("wifiCancelled"));
        error.name = "AbortError";
        finish(error);
      });
      dialog.querySelector(".wifi-close").addEventListener("click", function () {
        const error = new Error(t("wifiCancelled"));
        error.name = "AbortError";
        finish(error);
      });
      dialog.addEventListener("cancel", function (event) {
        event.preventDefault();
        const error = new Error(t("wifiCancelled"));
        error.name = "AbortError";
        finish(error);
      });
      dialog.addEventListener("close", function () {
        if (!settled) {
          const error = new Error(t("wifiCancelled"));
          error.name = "AbortError";
          settled = true;
          cleanup();
          reject(error);
        }
      }, { once: true });
      // A modal dialog must be in the document before showModal(), otherwise WebKit throws
      // "Element is not connected" and the camera never opens.
      document.body.appendChild(dialog);
      dialog.showModal();
      navigator.mediaDevices.getUserMedia({ audio: false, video: { facingMode: { ideal: "environment" }, width: { ideal: 1280 }, height: { ideal: 720 } } })
        .then(function (media) {
          stream = media;
          video.srcObject = media;
          return video.play();
        })
        .then(function () {
          const scan = function () {
            if (settled) return;
            if (video.readyState >= 2 && video.videoWidth && context) {
              canvas.width = video.videoWidth;
              canvas.height = video.videoHeight;
              context.drawImage(video, 0, 0, canvas.width, canvas.height);
              const image = context.getImageData(0, 0, canvas.width, canvas.height);
              const result = window.jsQR(image.data, image.width, image.height, { inversionAttempts: "dontInvert" });
              if (result && result.data) {
                finish(null, result.data);
                return;
              }
            }
            frame = requestAnimationFrame(scan);
          };
          status.textContent = description;
          scan();
        })
        .catch(function (error) {
          finish(new Error(error && (error.name === "NotAllowedError" || error.name === "PermissionDeniedError") ? t("wifiCameraDenied") : (error.message || t("wifiCameraDenied"))));
        });
    });
  }

  async function startWifiPairing() {
    if (!wifiTransport) {
      showToast(t("wifiUnsupported"));
      return;
    }
    wifiTransport.setPhase("scanning");
    try {
      const pairingQr = await scanWifiQr(t("wifiScanTitle"), t("wifiScanHelp"));
      await wifiRestore;
      if (wifiApi.protocol.classifyPairingQr(pairingQr) !== "wifi") throw new Error(t("wifiWrongCode"));
      const pairing = await wifiTransport.verifyPairingQr(pairingQr);
      if (!window.confirm(t("wifiConfirmDevice").replace("{device}", pairing.deviceName).replace("{fingerprint}", pairing.fingerprint))) {
        wifiTransport.disconnect();
        showToast(t("wifiCancelled"));
        return;
      }
      await wifiTransport.createOffer(pairingQr, true);
    } catch (error) {
      if (error && error.name === "AbortError") {
        wifiTransport.disconnect();
        return;
      }
      wifiTransport.fail(error && error.message ? error.message : t("wifiError"));
      showToast(t("wifiError") + (error && error.message ? ": " + error.message : ""));
      if (error && error.recoverUrl) {
        const mismatch = t("wifiSiteMismatch").replace("{qr}", error.qrOrigin).replace("{page}", error.pageOrigin);
        if (window.confirm(mismatch)) window.location.assign(error.recoverUrl);
      }
    }
  }

  async function forgetWifiPairing() {
    if (!wifiTransport || !window.confirm(t("wifiForgetConfirm"))) return;
    try {
      const result = await wifiTransport.forget();
      state.live = createLiveState();
      clearLiveQueue();
      render();
      showToast(t(result.remoteRevoked ? "wifiRemoteRevoked" : "wifiLocalForgotten"));
    } catch (error) {
      showToast(t("wifiError") + (error.message ? ": " + error.message : ""));
    }
  }

  document.addEventListener("visibilitychange", function () {
    if (document.visibilityState === "visible" && wifiTransport && wifiTransport.session && wifiTransport.session.authenticated && Date.now() - wifiTransport.session.lastPacket > 30_000) {
      wifiTransport.fail("Wi-Fi heartbeat timed out while the PWA was inactive; reconnect with a fresh Android QR");
    }
  });

  // Quiet hours cross their boundary while the page is open: refresh the Settings
  // status and the rule chips when the active state changes.
  let quietWasActive = isQuietHoursActive();
  window.setInterval(function () {
    const active = isQuietHoursActive();
    if (active !== quietWasActive) {
      quietWasActive = active;
      render();
    }
  }, 30_000);

  document.addEventListener("click", function (event) {
    const button = event.target.closest("[data-action]");
    if (!button || button.disabled) return;
    const action = button.dataset.action;
    const id = button.dataset.id;
    if (action === "wifi-pair") startWifiPairing();
    else if (action === "wifi-disconnect") {
      wifiTransport.disconnect();
      showToast(t("wifiDisconnected"));
    }
    else if (action === "wifi-forget") forgetWifiPairing();
    else if (action === "go-tab") { event.preventDefault(); goTab(button.dataset.tab); }
    else if (action === "go-search") openGlobalSearch("");
    else if (action === "go-call-log") pushRoute("call-log", { range: "all", query: "" });
    else if (action === "back") goBack();
    else if (action === "enter-sample") enterSample();
    else if (action === "leave-sample") leaveSample();
    else if (action === "open-thread") openThread(id);
    else if (action === "open-contact") openContact(id);
    else if (action === "open-call" || action === "search-call") { if (action === "search-call") pushRecentSearch(currentRoute().data.query); openCall(id); }
    else if (action === "search-thread") { pushRecentSearch(currentRoute().data.query); openThread(id); }
    else if (action === "search-contact") { pushRecentSearch(currentRoute().data.query); openContact(id); }
    else if (action === "search-all") openGlobalSearch(button.dataset.query || "");
    else if (action === "new-message") pushRoute("compose", { contactId: "", text: "" });
    else if (action === "message-contact") {
      const contact = contactFor(id);
      if (!contact) return;
      const conversation = sampleData().conversations.find(function (item) {
        return (item.contactId && String(item.contactId) === String(id)) ||
          (phoneDigits(item.phone) && phoneDigits(item.phone) === phoneDigits(contact.phone));
      });
      if (conversation) openThread(conversation.id); else pushRoute("compose", { contactId: id, text: "" });
    }
    else if (action === "demo-call") {
      if (state.sampleMode) {
        showToast(t("demoCall"));
      } else {
        const phone = button.dataset.phone || "";
        const name = button.dataset.name || phone;
        const matching = sampleData().conversations.find(function (conversation) { return phoneDigits(conversation.phone) === phoneDigits(phone); });
        sendLiveCall(phone, name, matching ? matching.simID : "");
      }
    }
    else if (action === "dial-digit") setDialNumber(String(currentRoute().data.dialNumber || "") + String(button.dataset.digit || ""));
    else if (action === "dial-delete") setDialNumber(String(currentRoute().data.dialNumber || "").slice(0, -1));
    else if (action === "dial-clear") setDialNumber("");
    else if (action === "dial-call") {
      const number = String(currentRoute().data.dialNumber || "").trim();
      if (number) sendLiveCall(number, number, "");
    }
    else if (action === "retry-message") retryLiveMessage(id);
    else if (action === "live-call-answer") sendLiveCallControl("call.answer");
    else if (action === "live-call-end") sendLiveCallControl("call.end");
    else if (action === "refresh-call-access") requestLiveSync();
    else if (action === "live-file-retry") retryLiveFile();
    else if (action === "live-file-cancel") cancelLiveFile();
    else if (action === "use-recent") {
      const route = currentRoute();
      route.data.query = button.dataset.query || "";
      pushRecentSearch(route.data.query);
      render();
      const field = appView.querySelector('[data-focus-key="global-search"]');
      if (field) field.focus({ preventScroll: true });
    }
    else if (action === "clear-searches") {
      state.recentSearches = [];
      save();
      render();
    }
    else if (action === "export-log") exportCallLog();
    else if (action === "clear-sample") {
      if (window.confirm(t("clearDemoConfirm"))) {
        state.demo = seedDemo();
        state.recentSearches = [];
        save();
        state.routes = [{ name: "settings", data: {} }];
        render();
        showToast(t("clearDemoDone"));
      }
    }
    else if (action === "shell-update") {
      if (!shell.updateReady || !swRegistration || !swRegistration.waiting) {
        showToast(t("shellUpToDate"));
      } else {
        shell.updating = true;
        render();
        swRegistration.waiting.postMessage({ type: "SKIP_WAITING" });
      }
    }
    else if (action === "install") {
      if (installPrompt) {
        installPrompt.prompt();
        installPrompt.userChoice.finally(function () { installPrompt = null; render(); });
      } else showToast(t("installCopy"));
    }
  });

  document.addEventListener("input", function (event) {
    const field = event.target;
    if (!field.dataset.input) return;
    const route = currentRoute();
    if (field.dataset.input === "list-search") route.data.query = field.value;
    else if (field.dataset.input === "global-query") route.data.query = field.value;
    else if (field.dataset.input === "dial-number") route.data.dialNumber = field.value;
    else if (field.dataset.input === "call-log-query") route.data.query = field.value;
    else if (field.dataset.input === "draft") route.data.draft = field.value;
    else if (field.dataset.input === "compose-draft") route.data.text = field.value;
    render(true);
  });

  document.addEventListener("change", function (event) {
    const control = event.target;
    const change = control.dataset.change;
    if (!change) return;
    if (change === "live-file") {
      const file = control.files && control.files[0];
      control.value = "";
      if (file) chooseLiveFile(file);
      return;
    }
    const route = currentRoute();
    if (change === "language") state.language = control.value;
    else if (change === "theme") state.theme = control.value;
    else if (change === "quiet-enabled") state.quiet.enabled = control.checked;
    else if (change === "quiet-start") state.quiet.start = validQuietTime(control.value) || state.quiet.start;
    else if (change === "quiet-end") state.quiet.end = validQuietTime(control.value) || state.quiet.end;
    else if (change === "quiet-override" && state.sampleMode) {
      const contact = state.demo.contacts.find(function (item) { return item.id === control.dataset.id; });
      if (contact) contact.quietOverride = control.checked;
    } else if (change === "rule" && state.sampleMode) {
      const contact = state.demo.contacts.find(function (item) { return item.id === control.dataset.id; });
      if (contact) contact.rule = control.value;
    } else if (change === "sim") {
      if (state.sampleMode) {
        const conversation = state.demo.conversations.find(function (item) { return item.id === control.dataset.id; });
        if (conversation) conversation.sim = control.value;
      } else {
        const conversation = state.live.conversations.find(function (item) { return item.id === control.dataset.id; });
        if (conversation) conversation.simID = control.value;
      }
    } else if (change === "compose-contact") route.data.contactId = control.value;
    else if (change === "call-range") route.data.range = control.value;
    else if (change === "call-from") route.data.from = control.value;
    else if (change === "call-to") route.data.to = control.value;
    save();
    render();
  });

  document.addEventListener("submit", function (event) {
    const form = event.target;
    const type = form.dataset.form;
    if (!type) return;
    event.preventDefault();
    const route = currentRoute();
    if (type === "global-search") {
      pushRecentSearch(route.data.query);
      render();
    } else if (type === "send-message") {
      const text = String(route.data.draft || "").trim();
      const conversation = conversationFor(route.data.id);
      if (!text || !conversation) return;
      if (state.sampleMode) {
        sendSampleMessage(conversation, text);
        route.data.draft = "";
        render();
        showToast(t("localSent"));
      } else {
        if (!sendLiveMessage(conversation, text)) return;
        route.data.draft = "";
        render();
      }
      appView.scrollTop = appView.scrollHeight;
    } else if (type === "compose-message") {
      const contact = contactFor(route.data.contactId);
      const text = String(route.data.text || "").trim();
      if (!contact || !text) return;
      const conversation = createOrFindConversation(contact);
      if (state.sampleMode) {
        sendSampleMessage(conversation, text);
      } else if (!sendLiveMessage(conversation, text)) {
        return;
      }
      state.routes.pop();
      state.routes.push({ name: "thread", data: { id: conversation.id, draft: "" } });
      render();
      if (state.sampleMode) showToast(t("localSent"));
    }
  });

  document.addEventListener("keydown", function (event) {
    if (event.key === "Escape" && state.routes.length > 1) goBack();
  });

  window.addEventListener("beforeinstallprompt", function (event) {
    event.preventDefault();
    installPrompt = event;
    if (currentRoute().name === "home" || currentRoute().name === "settings") render();
  });
  window.addEventListener("appinstalled", function () { installPrompt = null; render(); });

  window.addEventListener("storage", function (event) {
    if (event.key !== STORAGE_KEY) return;
    const updated = readPreferences();
    state.language = updated.language;
    state.theme = updated.theme;
    state.sampleMode = updated.sampleMode;
    state.demo = updated.demo;
    state.recentSearches = updated.recentSearches;
    render();
  });

  if ("serviceWorker" in navigator && window.isSecureContext) {
    navigator.serviceWorker.register("./sw.js", { scope: "./" }).then(function (registration) {
      swRegistration = registration;
      // A worker that already finished installing while the page was closed is waiting here.
      if (registration.waiting) {
        shell.updateReady = true;
        render();
      }
      registration.addEventListener("updatefound", function () {
        const installing = registration.installing;
        if (!installing) return;
        installing.addEventListener("statechange", function () {
          if (installing.state !== "installed") return;
          // Only an update of an already-controlled shell is an update the user can choose.
          if (navigator.serviceWorker.controller) {
            shell.updateReady = true;
            render();
          } else {
            // The first install just finished caching the shell: say so only now.
            refreshShellCached();
          }
        });
      });
      if ("serviceWorker" in navigator) navigator.serviceWorker.ready.then(refreshShellCached).catch(function () {});
      return registration.update().catch(function () {});
    }).catch(function () {});
    // The page reloads only after the user asked for the update and the new worker took over.
    navigator.serviceWorker.addEventListener("controllerchange", function () {
      if (reloadingForUpdate || !shell.updating) return;
      reloadingForUpdate = true;
      window.location.reload();
    });
    refreshShellCached();
  }

  function refreshShellCached() {
    shellCached().then(function (cached) {
      if (cached === shell.cached) return;
      shell.cached = cached;
      render();
    }).catch(function () {});
  }

  window.addEventListener("online", function () { shell.online = true; render(); });
  window.addEventListener("offline", function () { shell.online = false; render(); });
  const standaloneQuery = window.matchMedia ? window.matchMedia("(display-mode: standalone)") : null;
  if (standaloneQuery) {
    const syncStandalone = function () {
      const next = standaloneQuery.matches || navigator.standalone === true;
      if (next !== shell.standalone) { shell.standalone = next; render(); }
    };
    if (standaloneQuery.addEventListener) standaloneQuery.addEventListener("change", syncStandalone);
    else if (standaloneQuery.addListener) standaloneQuery.addListener(syncStandalone);
  }
  document.addEventListener("visibilitychange", function () {
    if (document.visibilityState !== "visible" || !swRegistration) return;
    swRegistration.update().catch(function () {});
  });

  render();
})();
