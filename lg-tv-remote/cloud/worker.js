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
const KEEPALIVE_MS = 50 * 1000;
const YOUTUBE = "youtube.leanback.v4";
// Иконка 144×144 для Google Home Developer Console (cloud/icon-144.png).
const ICON_PNG = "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";

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    try {
      switch (url.pathname) {
        case "/":
          return new Response("Мой пульт: облачный посредник работает", textHeaders());
        case "/icon.png":
          return new Response(Uint8Array.from(atob(ICON_PNG), (c) => c.charCodeAt(0)), {
            headers: { "content-type": "image/png", "content-disposition": 'inline; filename="tvpult-icon.png"' },
          });
        case "/auth/authorize":
          return await authorize(request, env, url);
        case "/auth/token":
          return await token(request, env);
        case "/fulfillment":
          return await fulfillment(request, env);
        case "/phone":
          return hub(env).fetch(request);
        case "/logs": // последние запросы Google — для диагностики, по ключу телефона
          if (!safeEqual(url.searchParams.get("key"), env.PHONE_KEY)) return new Response("Forbidden", { status: 403 });
          return hub(env).fetch("https://hub/logs");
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

async function log(h, line) {
  try {
    await h.fetch("https://hub/log", { method: "POST", body: String(line).slice(0, 1500) });
  } catch {}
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
  const h0 = hub(env);
  if (input.intent === "action.devices.EXECUTE") {
    const cmds = ((input.payload && input.payload.commands) || []).flatMap((g) => g.execution || []);
    await log(h0, "Google EXECUTE " + JSON.stringify(cmds));
  } else {
    await log(h0, "Google " + String(input.intent || "?").replace("action.devices.", ""));
  }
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

// ---------- каналы как «приложения» ----------
// Gemini пока не понимает команды каналов (trait Channel) для телевизоров, но умеет
// открывать приложения. Поэтому каналы дополнительно отдаём как приложения
// «Канал 5», «Пятый канал»: «Окей Google, открой пятый канал на телевизоре».

const UNITS_ORD = ["", "первый", "второй", "третий", "четвёртый", "пятый", "шестой", "седьмой", "восьмой", "девятый"];
const TEENS_ORD = ["десятый", "одиннадцатый", "двенадцатый", "тринадцатый", "четырнадцатый", "пятнадцатый",
  "шестнадцатый", "семнадцатый", "восемнадцатый", "девятнадцатый"];
const TENS = ["", "", "двадцать", "тридцать", "сорок", "пятьдесят", "шестьдесят", "семьдесят", "восемьдесят", "девяносто"];
const TENS_ORD = ["", "", "двадцатый", "тридцатый", "сороковой", "пятидесятый", "шестидесятый", "семидесятый",
  "восьмидесятый", "девяностый"];
const UNITS = ["", "один", "два", "три", "четыре", "пять", "шесть", "семь", "восемь", "девять"];
const TEENS = ["десять", "одиннадцать", "двенадцать", "тринадцать", "четырнадцать", "пятнадцать", "шестнадцать",
  "семнадцать", "восемнадцать", "девятнадцать"];

function ordinalRu(n) {
  if (n < 1 || n > 99) return null;
  if (n < 10) return UNITS_ORD[n];
  if (n < 20) return TEENS_ORD[n - 10];
  const t = Math.floor(n / 10), u = n % 10;
  return u ? TENS[t] + " " + UNITS_ORD[u] : TENS_ORD[t];
}

function cardinalRu(n) {
  if (n < 1 || n > 99) return null;
  if (n < 10) return UNITS[n];
  if (n < 20) return TEENS[n - 10];
  const t = Math.floor(n / 10), u = n % 10;
  return u ? TENS[t] + " " + UNITS[u] : TENS[t];
}

// «пятый канал», «канал двадцать пять», «канал 12» → 5, 25, 12
function channelNumberFromText(text) {
  const t = String(text || "").toLowerCase().replace(/ё/g, "е");
  const d = t.match(/\d{1,4}/);
  if (d) return parseInt(d[0], 10);
  for (let n = 99; n >= 1; n--) {
    for (const w of [ordinalRu(n), cardinalRu(n)]) {
      if (w && new RegExp("(^|\\s)" + w.replace(/ё/g, "е") + "(\\s|$)").test(t)) return n;
    }
  }
  return null;
}

function isMeaningfulChannelName(name) {
  const n = String(name || "").trim();
  return n.length > 1 && !/^[A-Za-zА-Яа-я]{0,2}\s*\d+$/.test(n);
}

function normName(s) {
  return String(s || "").toLowerCase().replace(/ё/g, "е").replace(/[^a-zа-я0-9]/g, "");
}

// Каждый канал — «приложение» с его настоящим названием и номером: «открой Мужское кино»,
// «открой канал 119». Порядковые синонимы («пятый канал») не добавляем, если так
// называется настоящий канал (у вас «Пятый канал» — это 24-й).
function channelApps(channels) {
  const realNames = new Set(channels.filter((c) => isMeaningfulChannelName(c.name)).map((c) => normName(c.name)));
  const namesByNum = new Map();
  for (const c of channels) {
    const num = parseInt(c.number, 10);
    if (!num) continue;
    if (!namesByNum.has(num)) namesByNum.set(num, []);
    if (isMeaningfulChannelName(c.name)) namesByNum.get(num).push(String(c.name));
  }
  const out = [];
  for (const [num, names] of namesByNum) {
    const ru = [...names];
    ru.push(`Канал ${num}`, `${num} канал`);
    if (num <= 99) {
      const ord = `${ordinalRu(num)} канал`;
      if (!realNames.has(normName(ord))) ru.push(ord);
      ru.push(`канал ${cardinalRu(num)}`);
    }
    out.push({ key: "ch:" + num, names: [{ name_synonym: [...new Set(ru)], lang: "ru" }, { name_synonym: [`Channel ${num}`], lang: "en" }] });
    if (out.length >= 200) break;
  }
  return out;
}

const DEFAULT_INPUTS = [1, 2, 3, 4].map((n) => ({ id: "HDMI_" + n, label: "HDMI " + n }));

function inputsOf(info) {
  const list = (info.inputs || []).filter((i) => i && i.id);
  return list.length ? list.slice(0, 10) : DEFAULT_INPUTS;
}

function inputSynonyms(i) {
  const label = String(i.label || i.id);
  const m = String(i.id).match(/HDMI_?(\d+)/i);
  const syn = new Set([label]);
  if (m) ["HDMI " + m[1], "HDMI" + m[1], "вход HDMI " + m[1], "порт HDMI " + m[1]].forEach((x) => syn.add(x));
  return [...syn];
}

function extraApps(info) {
  const apps = inputsOf(info).map((i) => ({
    key: "input:" + i.id,
    names: [{ name_synonym: inputSynonyms(i), lang: "ru" }, { name_synonym: inputSynonyms(i), lang: "en" }],
  }));
  apps.push({
    key: "yt:музыка",
    names: [
      { name_synonym: ["Музыка на YouTube", "YouTube Музыка", "Музыка в YouTube", "Ютуб музыка", "Музыка в ютубе", "Музыку на ютубе"], lang: "ru" },
      { name_synonym: ["YouTube Music"], lang: "en" },
    ],
  });
  return apps;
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
  apps.push(...extraApps(info));
  apps.push(...channelApps(info.channels || []));
  const inputs = inputsOf(info).map((i) => ({
    key: String(i.id),
    names: [{ name_synonym: inputSynonyms(i), lang: "ru" }, { name_synonym: inputSynonyms(i), lang: "en" }],
  }));
  const attributes = {
    availableInputs: inputs,
    orderedInputs: false,
    commandOnlyInputSelector: true,
    transportControlSupportedCommands: ["PAUSE", "RESUME", "STOP", "SEEK_RELATIVE"],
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
      "action.devices.traits.InputSelector",
      "action.devices.traits.TransportControl",
    ],
    name: { name: "Телевизор", defaultNames: ["LG TV"], nicknames: ["Телевизор", "ТВ", "Телик"] },
    willReportState: false,
    attributes,
    deviceInfo: { manufacturer: "LG", model: "webOS TV", swVersion: "1.6" },
  };
}

// ---------- поиск канала / приложения / входа по названию от Gemini ----------
// Gemini присылает «мужское кино», «muzhskoe_kino», «музское кино» вместо ключа.

const TRANSLIT = {
  а: "a", б: "b", в: "v", г: "g", д: "d", е: "e", ё: "e", ж: "zh", з: "z", и: "i", й: "i", к: "k", л: "l",
  м: "m", н: "n", о: "o", п: "p", р: "r", с: "s", т: "t", у: "u", ф: "f", х: "h", ц: "c", ч: "ch", ш: "sh",
  щ: "sh", ъ: "", ы: "i", ь: "", э: "e", ю: "u", я: "ia", ә: "a", ғ: "g", қ: "k", ң: "n", ө: "o", ұ: "u",
  ү: "u", һ: "h", і: "i",
};

// «первый канал евразия» → «1 канал евразия», «двадцать пятый» → «25»
function numberWordsToDigits(s) {
  let t = String(s || "").toLowerCase().replace(/ё/g, "е");
  for (let n = 99; n >= 1; n--) {
    for (const w of [ordinalRu(n), cardinalRu(n)]) {
      if (!w) continue;
      t = t.replace(new RegExp("(^|[^а-я])" + w.replace(/ё/g, "е") + "(?=$|[^а-я])", "g"), "$1" + n);
    }
  }
  return t;
}

// те же слова без учёта порядка: «habar_24» ≈ «24 Хабар»
function sortedKey(s) {
  return numberWordsToDigits(s).replace(/[_\-–—:,.]+/g, " ").split(/\s+/).map(matchKey).filter(Boolean).sort().join("");
}

function matchKey(s) {
  let t = numberWordsToDigits(s);
  t = [...t].map((ch) => (ch in TRANSLIT ? TRANSLIT[ch] : ch)).join("");
  t = t.replace(/kh/g, "h").replace(/ts/g, "c").replace(/q/g, "k").replace(/y/g, "i").replace(/w/g, "v")
    .replace(/ya/g, "ia").replace(/yu/g, "u").replace(/x/g, "ks").replace(/j/g, "zh");
  return t.replace(/[^a-z0-9]/g, "");
}

function levenshtein(a, b) {
  const prev = Array.from({ length: b.length + 1 }, (_, i) => i);
  for (let i = 1; i <= a.length; i++) {
    let diag = prev[0];
    prev[0] = i;
    for (let j = 1; j <= b.length; j++) {
      const tmp = prev[j];
      prev[j] = Math.min(prev[j] + 1, prev[j - 1] + 1, diag + (a[i - 1] === b[j - 1] ? 0 : 1));
      diag = tmp;
    }
  }
  return prev[b.length];
}

function similarity(a, b) {
  if (!a || !b) return 0;
  if (a === b) return 1;
  // числа должны совпадать точно: «25 канал» ≠ «5 канал»
  const da = (a.match(/\d+/g) || []).join(",");
  const db = (b.match(/\d+/g) || []).join(",");
  if (da && db && da !== db) return 0;
  const short = a.length < b.length ? a : b;
  const long = a.length < b.length ? b : a;
  if (short.length >= 4 && long.includes(short)) return 0.9 * (short.length / long.length) + 0.1;
  return 1 - levenshtein(a, b) / Math.max(a.length, b.length);
}

function resolveApp(info, raw) {
  const text = String(raw || "").trim();
  const apps = [{ id: YOUTUBE, title: "YouTube" }, ...(info.apps || [])];
  if (apps.some((a) => a.id === text)) return { phone: "app:" + text, states: { currentApplication: text } };
  const low = text.toLowerCase().replace(/ё/g, "е").replace(/_/g, " ");
  if (/hdmi|хдми/.test(low)) {
    const d = low.match(/\d+/);
    return { phone: "input:HDMI_" + (d ? d[0] : "1"), states: {} };
  }
  if (/youtube|ютуб/.test(low) && /музык|music/.test(low)) return { phone: "yt:музыка", states: {} };
  // «канал 5», «channel 5», «5» — явно номер, а не название «Пятый канал»
  const explicit = low.trim().match(/^(?:канал|channel|kanal)?\s*(?:номер\s*)?(\d{1,4})$/);
  if (explicit) return { phone: "ch:" + parseInt(explicit[1], 10), states: {} };
  const num = /канал|channel|kanal/.test(low) ? channelNumberFromText(low) : null;
  const q = matchKey(text);
  const qs = sortedKey(text);
  const qHasDigits = /\d/.test(q);
  let best = null;
  let bestScore = 0;
  const consider = (name, cmd) => {
    // «Okko: кино, сериалы, спорт, ТВ» — сравниваем и с началом названия («Okko»)
    const variants = [name, String(name || "").split(/[:,(–—|-]/)[0]];
    for (const v of variants) {
      const k = matchKey(v);
      let sc = Math.max(similarity(q, k), similarity(qs, sortedKey(v)));
      if (qHasDigits && !/\d/.test(k)) sc *= 0.8; // в запросе есть число, а в названии нет
      if (sc > bestScore) {
        bestScore = sc;
        best = cmd;
      }
    }
  };
  for (const a of apps) consider(a.title, { phone: "app:" + a.id, states: { currentApplication: a.id } });
  for (const c of info.channels || []) {
    if (c && c.id && isMeaningfulChannelName(c.name)) consider(c.name, { phone: "chid:" + c.id, states: {} });
  }
  for (const i of inputsOf(info)) consider(i.label || i.id, { phone: "input:" + i.id, states: {} });
  if (best && bestScore >= 0.75) return best; // «Пятый канал» по названию важнее номера 5
  if (num) return { phone: "ch:" + num, states: {} };
  if (best && bestScore >= 0.6) return best;
  return { phone: "appname:" + text, states: {} };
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
    case "action.devices.commands.appSelect": {
      const key = String(p.newApplication || "");
      // каналы, входы и поиск YouTube, которые мы сами отдали Gemini как «приложения»
      if (key.startsWith("ch:") || key.startsWith("input:") || key.startsWith("yt:")) return { phone: key, states: {} };
      const text = key || String(p.newApplicationName || "");
      return text ? { resolve: text } : null; // Gemini часто присылает своё написание названия
    }
    case "action.devices.commands.SetInput":
      return p.newInput ? { phone: "input:" + p.newInput, states: { currentInput: p.newInput } } : null;
    case "action.devices.commands.mediaPause":
      return { phone: "media:pause", states: {} };
    case "action.devices.commands.mediaResume":
      return { phone: "media:play", states: {} };
    case "action.devices.commands.mediaStop":
      return { phone: "media:stop", states: {} };
    case "action.devices.commands.mediaSeekRelative":
      return { phone: (p.relativePositionMs || 0) < 0 ? "media:rewind" : "media:ff", states: {} };
    default:
      return null;
  }
}

async function execute(h, payload) {
  const results = [];
  let info = null;
  for (const group of (payload && payload.commands) || []) {
    const ids = (group.devices || []).map((d) => d.id);
    if (!ids.includes(DEVICE_ID)) {
      results.push({ ids, status: "ERROR", errorCode: "deviceNotFound" });
      continue;
    }
    const mapped = [];
    for (const e of group.execution || []) {
      let m = toPhoneCommand(e);
      if (m && m.resolve) {
        if (!info) info = await (await h.fetch("https://hub/info")).json();
        m = resolveApp(info, m.resolve);
      }
      mapped.push(m);
    }
    if (!mapped.length || mapped.some((m) => !m)) {
      await log(h, "не поддерживается");
      results.push({ ids, status: "ERROR", errorCode: "functionNotSupported" });
      continue;
    }
    const res = await (await h.fetch("https://hub/exec", {
      method: "POST",
      body: JSON.stringify({ cmds: mapped.map((m) => m.phone), states: Object.assign({}, ...mapped.map((m) => m.states)) }),
    })).json();
    await log(h, "телефон " + JSON.stringify(mapped.map((m) => m.phone)) + " → " + JSON.stringify(res));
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
    if (url.pathname === "/phone") return await this.acceptPhone(request, url);
    if (url.pathname === "/info") return json(await this.info());
    if (url.pathname === "/log") {
      await this.addLog(await request.text());
      return new Response("ok");
    }
    if (url.pathname === "/logs") {
      return new Response(((await this.state.storage.get("logs")) || []).join("\n"), textHeaders());
    }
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

  async acceptPhone(request, url) {
    if ((request.headers.get("upgrade") || "").toLowerCase() !== "websocket") {
      return new Response("Expected WebSocket", { status: 426 });
    }
    if (!safeEqual(url.searchParams.get("key"), this.env.PHONE_KEY)) return new Response("Forbidden", { status: 403 });
    for (const old of this.state.getWebSockets()) {
      try { old.close(4000, "replaced"); } catch {}
    }
    const pair = new WebSocketPair();
    this.state.acceptWebSocket(pair[1]);
    await this.addLog("телефон подключился");
    await this.state.storage.setAlarm(Date.now() + KEEPALIVE_MS);
    return new Response(null, { status: 101, webSocket: pair[0] });
  }

  async addLog(line) {
    const logs = (await this.state.storage.get("logs")) || [];
    logs.push(new Date().toISOString().slice(5, 19).replace("T", " ") + "  " + line);
    await this.state.storage.put("logs", logs.slice(-50));
  }

  // Раз в 50 с шлём телефону «ping»: соединение не засыпает в роутере, а телефон
  // получает признак жизни облака даже когда сам спит.
  async alarm() {
    const sockets = this.state.getWebSockets();
    for (const ws of sockets) {
      try { ws.send("ping"); } catch {}
    }
    if (sockets.length) await this.state.storage.setAlarm(Date.now() + KEEPALIVE_MS);
  }

  async info() {
    const s = this.state.storage;
    return {
      connected: this.state.getWebSockets().length > 0,
      channels: (await s.get("channels")) || [],
      apps: (await s.get("apps")) || [],
      inputs: (await s.get("inputs")) || [],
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
    } else if (m.type === "inputs" && Array.isArray(m.list)) {
      await s.put("inputs", m.list.slice(0, 20));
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
    await this.addLog("телефон отключился (" + code + (reason ? " " + reason : "") + ")");
  }

  async webSocketError() {}

  async exec(cmds) {
    const deadline = Date.now() + 9000;
    let sockets = this.state.getWebSockets();
    // Телефон мог уснуть и сейчас переподключается — ждём до 6,5 секунды.
    while (!sockets.length && Date.now() < deadline - 2500) {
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
