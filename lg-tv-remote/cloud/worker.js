// Облачный посредник «Мой пульт»: Google Home ⇄ этот Worker ⇄ телефон ⇄ телевизор LG.
//
// /auth/authorize, /auth/token — привязка аккаунта (OAuth 2.0) для Google Home
// /fulfillment                 — команды Google Home (SYNC, QUERY, EXECUTE, DISCONNECT)
// /phone                       — WebSocket, который держит приложение на телефоне
//
// Секреты (wrangler secret): CLIENT_SECRET, LINK_PIN, PHONE_KEY, TOKEN_SECRET; переменная CLIENT_ID.

const DEVICE_ID = "tv";
const REDIRECT_PREFIXES = [
  "https://oauth-redirect.googleusercontent.com/r/",
  "https://oauth-redirect-sandbox.googleusercontent.com/r/",
];
const ACCESS_TTL = 30 * 24 * 3600;
const YOUTUBE = "youtube.leanback.v4";

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    try {
      switch (url.pathname) {
        case "/":
          return new Response("Мой пульт: облачный посредник работает", textHeaders());
        case "/auth/authorize":
          return await authorize(request, env, url);
        case "/auth/token":
          return await token(request, env);
        case "/fulfillment":
          return await fulfillment(request, env);
        case "/phone":
          return hub(env).fetch(request);
        default:
          return new Response("Not found", { status: 404 });
      }
    } catch (e) {
      return new Response("Error: " + (e && e.message), { status: 500 });
    }
  },
};

function hub(env) {
  return env.HUB.get(env.HUB.idFromName("hub"));
}

function textHeaders(type = "text/plain") {
  return { headers: { "content-type": type + "; charset=utf-8", "cache-control": "no-store" } };
}

function json(obj, status = 200) {
  return new Response(JSON.stringify(obj), { status, ...textHeaders("application/json") });
}

// ---------- подписи и токены ----------

const enc = new TextEncoder();

function b64url(bytes) {
  let s = "";
  for (const b of bytes) s += String.fromCharCode(b);
  return btoa(s).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

function b64urlDecode(s) {
  s = s.replace(/-/g, "+").replace(/_/g, "/");
  while (s.length % 4) s += "=";
  const bin = atob(s);
  return new TextDecoder().decode(Uint8Array.from(bin, (c) => c.charCodeAt(0)));
}

async function hmac(secret, data) {
  const key = await crypto.subtle.importKey("raw", enc.encode(secret), { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  return b64url(new Uint8Array(await crypto.subtle.sign("HMAC", key, enc.encode(data))));
}

function safeEqual(a, b) {
  a = String(a || "");
  b = String(b || "");
  if (!a || !b || a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return diff === 0;
}

const now = () => Math.floor(Date.now() / 1000);

async function signToken(env, obj) {
  const body = b64url(enc.encode(JSON.stringify(obj)));
  return body + "." + (await hmac(env.TOKEN_SECRET, body));
}

async function verifyToken(env, tok, type) {
  const [body, sig] = String(tok || "").split(".");
  if (!body || !sig) return null;
  if (!safeEqual(sig, await hmac(env.TOKEN_SECRET, body))) return null;
  let obj;
  try {
    obj = JSON.parse(b64urlDecode(body));
  } catch {
    return null;
  }
  if (obj.t !== type || (obj.exp && obj.exp < now())) return null;
  return obj;
}

// ---------- привязка аккаунта ----------

function escapeHtml(s) {
  return String(s || "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
}

function linkPage(params, error) {
  const hidden = ["client_id", "redirect_uri", "state"]
    .map((k) => `<input type="hidden" name="${k}" value="${escapeHtml(params[k])}">`)
    .join("");
  return `<!doctype html><html lang="ru"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1"><title>Мой пульт</title>
<style>body{font-family:system-ui,sans-serif;max-width:420px;margin:40px auto;padding:0 16px}
input[type=text]{font-size:28px;letter-spacing:6px;width:100%;padding:10px;box-sizing:border-box;text-align:center}
button{font-size:20px;width:100%;padding:14px;margin-top:16px}.err{color:#c62828}</style></head>
<body><h2>Мой пульт</h2><p>Введите PIN-код привязки, чтобы подключить телевизор к Google Home.</p>
${error ? `<p class="err">${escapeHtml(error)}</p>` : ""}
<form method="post">${hidden}<input type="text" name="pin" inputmode="numeric" autocomplete="off" autofocus>
<button type="submit">Подключить</button></form></body></html>`;
}

async function authorize(request, env, url) {
  let p;
  if (request.method === "POST") {
    const f = await request.formData();
    p = Object.fromEntries(["client_id", "redirect_uri", "state", "pin"].map((k) => [k, f.get(k) || ""]));
  } else {
    p = Object.fromEntries(["client_id", "redirect_uri", "state"].map((k) => [k, url.searchParams.get(k) || ""]));
  }
  if (!safeEqual(p.client_id, env.CLIENT_ID)) return new Response("Неверный client_id", { status: 400, ...textHeaders() });
  if (!REDIRECT_PREFIXES.some((pre) => p.redirect_uri.startsWith(pre))) {
    return new Response("Неверный redirect_uri", { status: 400, ...textHeaders() });
  }
  if (request.method !== "POST") return new Response(linkPage(p), textHeaders("text/html"));
  if (!safeEqual(String(p.pin).trim(), env.LINK_PIN)) {
    await new Promise((r) => setTimeout(r, 1500)); // замедляем перебор
    return new Response(linkPage(p, "Неверный PIN"), { status: 401, ...textHeaders("text/html") });
  }
  const code = await signToken(env, { t: "code", exp: now() + 600 });
  const dest = new URL(p.redirect_uri);
  dest.searchParams.set("code", code);
  dest.searchParams.set("state", p.state);
  return Response.redirect(dest.toString(), 302);
}

async function token(request, env) {
  if (request.method !== "POST") return json({ error: "invalid_request" }, 405);
  const f = await request.formData();
  let clientId = f.get("client_id");
  let clientSecret = f.get("client_secret");
  const basic = request.headers.get("authorization") || "";
  if (basic.startsWith("Basic ")) {
    const [id, secret] = atob(basic.slice(6)).split(":");
    clientId = clientId || decodeURIComponent(id || "");
    clientSecret = clientSecret || decodeURIComponent(secret || "");
  }
  if (!safeEqual(clientId, env.CLIENT_ID) || !safeEqual(clientSecret, env.CLIENT_SECRET)) {
    return json({ error: "invalid_client" }, 401);
  }
  const grant = f.get("grant_type");
  const access = async () => signToken(env, { t: "access", exp: now() + ACCESS_TTL });
  if (grant === "authorization_code") {
    if (!(await verifyToken(env, f.get("code"), "code"))) return json({ error: "invalid_grant" }, 400);
    return json({
      token_type: "Bearer",
      access_token: await access(),
      refresh_token: await signToken(env, { t: "refresh", iat: now() }),
      expires_in: ACCESS_TTL,
    });
  }
  if (grant === "refresh_token") {
    if (!(await verifyToken(env, f.get("refresh_token"), "refresh"))) return json({ error: "invalid_grant" }, 400);
    return json({ token_type: "Bearer", access_token: await access(), expires_in: ACCESS_TTL });
  }
  return json({ error: "unsupported_grant_type" }, 400);
}

// ---------- Google Home ----------

async function fulfillment(request, env) {
  const auth = request.headers.get("authorization") || "";
  if (!auth.startsWith("Bearer ") || !(await verifyToken(env, auth.slice(7), "access"))) {
    return json({ error: "invalid_token" }, 401);
  }
  const body = await request.json();
  const input = (body.inputs || [])[0] || {};
  const requestId = body.requestId;
  const h = hub(env);
  switch (input.intent) {
    case "action.devices.SYNC": {
      const info = await (await h.fetch("https://hub/info")).json();
      return json({ requestId, payload: { agentUserId: "owner", devices: [device(info)] } });
    }
    case "action.devices.QUERY": {
      const info = await (await h.fetch("https://hub/info")).json();
      const devices = {};
      for (const d of (input.payload && input.payload.devices) || []) {
        devices[d.id] = d.id === DEVICE_ID
          ? { status: "SUCCESS", online: true, ...info.state }
          : { status: "ERROR", errorCode: "deviceNotFound" };
      }
      return json({ requestId, payload: { devices } });
    }
    case "action.devices.EXECUTE":
      return json({ requestId, payload: { commands: await execute(h, input.payload) } });
    case "action.devices.DISCONNECT":
      return json({});
    default:
      return json({ requestId, payload: { errorCode: "notSupported" } });
  }
}

function device(info) {
  const channels = (info.channels || [])
    .filter((c) => c && c.id && c.name)
    .slice(0, 200)
    .map((c) => ({ key: String(c.id), names: [String(c.name)], number: String(c.number || "") }));
  const apps = [{ key: YOUTUBE, names: [{ name_synonym: ["YouTube", "Ютуб"], lang: "ru" }, { name_synonym: ["YouTube"], lang: "en" }] }];
  for (const a of info.apps || []) {
    if (!a || !a.id || !a.title || a.id === YOUTUBE) continue;
    apps.push({ key: String(a.id), names: [{ name_synonym: [String(a.title)], lang: "ru" }, { name_synonym: [String(a.title)], lang: "en" }] });
    if (apps.length >= 40) break;
  }
  const attributes = {
    volumeMaxLevel: 100,
    volumeCanMuteAndUnmute: true,
    levelStepSize: info.volumeStep || 3,
    commandOnlyChannels: true,
    availableApplications: apps,
  };
  if (channels.length) attributes.availableChannels = channels;
  return {
    id: DEVICE_ID,
    type: "action.devices.types.TV",
    traits: [
      "action.devices.traits.OnOff",
      "action.devices.traits.Volume",
      "action.devices.traits.Channel",
      "action.devices.traits.AppSelector",
    ],
    name: { name: "Телевизор", defaultNames: ["LG TV"], nicknames: ["Телевизор", "ТВ", "Телик"] },
    willReportState: false,
    attributes,
    deviceInfo: { manufacturer: "LG", model: "webOS TV", swVersion: "1.2" },
  };
}

// Команда Google → команда приложения на телефоне.
function toPhoneCommand(cmd) {
  const p = cmd.params || {};
  switch (cmd.command) {
    case "action.devices.commands.OnOff":
      return { phone: p.on ? "on" : "off", states: { on: !!p.on } };
    case "action.devices.commands.setVolume":
      return { phone: "vol:" + Math.round(p.volumeLevel), states: { currentVolume: Math.round(p.volumeLevel), isMuted: false } };
    case "action.devices.commands.volumeRelative":
      return { phone: "volrel:" + Math.round(p.relativeSteps || 0), states: {} };
    case "action.devices.commands.mute":
      return { phone: p.mute ? "mute" : "unmute", states: { isMuted: !!p.mute } };
    case "action.devices.commands.selectChannel":
      if (p.channelCode) return { phone: "chid:" + p.channelCode, states: {} };
      if (p.channelNumber) return { phone: "ch:" + p.channelNumber, states: {} };
      if (p.channelName) return { phone: "chname:" + p.channelName, states: {} };
      return null;
    case "action.devices.commands.relativeChannel":
      return { phone: "chrel:" + Math.round(p.relativeChannelChange || 0), states: {} };
    case "action.devices.commands.appSelect":
      if (p.newApplication) return { phone: "app:" + p.newApplication, states: { currentApplication: p.newApplication } };
      if (p.newApplicationName) {
        const n = String(p.newApplicationName).toLowerCase();
        if (n.includes("youtube") || n.includes("ютуб")) return { phone: "app:" + YOUTUBE, states: {} };
        return { phone: "appname:" + p.newApplicationName, states: {} };
      }
      return null;
    default:
      return null;
  }
}

async function execute(h, payload) {
  const results = [];
  for (const group of (payload && payload.commands) || []) {
    const ids = (group.devices || []).map((d) => d.id);
    if (!ids.includes(DEVICE_ID)) {
      results.push({ ids, status: "ERROR", errorCode: "deviceNotFound" });
      continue;
    }
    const mapped = (group.execution || []).map(toPhoneCommand);
    if (!mapped.length || mapped.some((m) => !m)) {
      results.push({ ids, status: "ERROR", errorCode: "functionNotSupported" });
      continue;
    }
    const res = await (await h.fetch("https://hub/exec", {
      method: "POST",
      body: JSON.stringify({ cmds: mapped.map((m) => m.phone), states: Object.assign({}, ...mapped.map((m) => m.states)) }),
    })).json();
    if (res.ok) {
      results.push({ ids, status: "SUCCESS", states: { online: true, ...Object.assign({}, ...mapped.map((m) => m.states)) } });
    } else if (res.error === "timeout") {
      results.push({ ids, status: "PENDING" });
    } else {
      const errorCode = { offline: "deviceOffline", unreachable: "deviceTurnedOff" }[res.error] || "hardError";
      results.push({ ids, status: "ERROR", errorCode });
    }
  }
  return results;
}

// ---------- Durable Object: держит соединение с телефоном ----------

export class Hub {
  constructor(state, env) {
    this.state = state;
    this.env = env;
    this.pending = new Map();
    this.state.setWebSocketAutoResponse(new WebSocketRequestResponsePair("ping", "pong"));
  }

  async fetch(request) {
    const url = new URL(request.url);
    if (url.pathname === "/phone") return this.acceptPhone(request, url);
    if (url.pathname === "/info") return json(await this.info());
    if (url.pathname === "/exec") {
      const body = await request.json();
      const res = await this.exec(body.cmds || []);
      if (res.ok && body.states) {
        const st = (await this.state.storage.get("tvstate")) || { on: true };
        await this.state.storage.put("tvstate", { ...st, ...body.states });
      }
      return json(res);
    }
    return new Response("Not found", { status: 404 });
  }

  acceptPhone(request, url) {
    if ((request.headers.get("upgrade") || "").toLowerCase() !== "websocket") {
      return new Response("Expected WebSocket", { status: 426 });
    }
    if (!safeEqual(url.searchParams.get("key"), this.env.PHONE_KEY)) return new Response("Forbidden", { status: 403 });
    for (const old of this.state.getWebSockets()) {
      try { old.close(4000, "replaced"); } catch {}
    }
    const pair = new WebSocketPair();
    this.state.acceptWebSocket(pair[1]);
    return new Response(null, { status: 101, webSocket: pair[0] });
  }

  async info() {
    const s = this.state.storage;
    return {
      connected: this.state.getWebSockets().length > 0,
      channels: (await s.get("channels")) || [],
      apps: (await s.get("apps")) || [],
      volumeStep: (await s.get("volumeStep")) || 3,
      state: (await s.get("tvstate")) || { on: true },
    };
  }

  async webSocketMessage(ws, message) {
    if (typeof message !== "string") return;
    let m;
    try { m = JSON.parse(message); } catch { return; }
    const s = this.state.storage;
    if (m.type === "hello") {
      if (m.volumeStep) await s.put("volumeStep", Math.max(1, Math.min(10, Number(m.volumeStep) || 3)));
    } else if (m.type === "channels" && Array.isArray(m.list)) {
      await s.put("channels", m.list.slice(0, 300));
    } else if (m.type === "apps" && Array.isArray(m.list)) {
      await s.put("apps", m.list.slice(0, 60));
    } else if (m.type === "result") {
      const resolve = this.pending.get(m.id);
      if (resolve) {
        this.pending.delete(m.id);
        resolve(m);
      }
    }
  }

  async webSocketClose(ws, code, reason) {
    try { ws.close(code, reason); } catch {}
  }

  async webSocketError() {}

  async exec(cmds) {
    const deadline = Date.now() + 8000;
    let sockets = this.state.getWebSockets();
    // Телефон мог уснуть и сейчас переподключается — ждём до 5 секунд.
    while (!sockets.length && Date.now() < deadline - 3000) {
      await new Promise((r) => setTimeout(r, 250));
      sockets = this.state.getWebSockets();
    }
    if (!sockets.length) return { ok: false, error: "offline" };
    const ws = sockets[sockets.length - 1];
    const id = crypto.randomUUID();
    const result = new Promise((resolve) => {
      this.pending.set(id, resolve);
      setTimeout(() => {
        if (this.pending.delete(id)) resolve({ ok: false, error: "timeout" });
      }, Math.max(1000, deadline - Date.now()));
    });
    try {
      ws.send(JSON.stringify({ type: "exec", id, cmds }));
    } catch {
      this.pending.delete(id);
      return { ok: false, error: "offline" };
    }
    return result;
  }
}
