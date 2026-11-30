#!/usr/bin/env python3
"""Имитация Google Home: привязка аккаунта и команды к облачному посреднику."""
import json
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

BASE, CLIENT_ID, CLIENT_SECRET, PIN = sys.argv[1:5]
REDIRECT = "https://oauth-redirect.googleusercontent.com/r/test-project"
fails = 0


def check(ok, what):
    global fails
    print(("  OK   " if ok else "  FAIL ") + what)
    if not ok:
        fails += 1


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *a, **k):
        return None


opener = urllib.request.build_opener(NoRedirect)


def http(method, path, data=None, headers=None, js=None):
    body = None
    if js is not None:
        body = json.dumps(js).encode()
        headers = {"content-type": "application/json", **(headers or {})}
    elif data is not None:
        body = urllib.parse.urlencode(data).encode()
        headers = {"content-type": "application/x-www-form-urlencoded", **(headers or {})}
    req = urllib.request.Request(BASE + path, data=body, method=method, headers=headers or {})
    try:
        r = opener.open(req, timeout=30)
        return r.status, dict(r.headers), r.read().decode()
    except urllib.error.HTTPError as e:
        return e.code, dict(e.headers), e.read().decode()


q = urllib.parse.urlencode({"client_id": CLIENT_ID, "redirect_uri": REDIRECT, "state": "st8", "response_type": "code"})
st, _, html = http("GET", "/auth/authorize?" + q)
check(st == 200 and "PIN" in html, "страница привязки")
st, _, _ = http("GET", "/auth/authorize?" + q.replace("oauth-redirect.googleusercontent.com", "evil.example.com"))
check(st == 400, "чужой redirect_uri отклонён")
form = {"client_id": CLIENT_ID, "redirect_uri": REDIRECT, "state": "st8"}
st, _, _ = http("POST", "/auth/authorize", {**form, "pin": "000000"})
check(st == 401, "неверный PIN отклонён")
st, hdr, _ = http("POST", "/auth/authorize", {**form, "pin": PIN})
loc = hdr.get("Location") or hdr.get("location") or ""
check(st == 302 and loc.startswith(REDIRECT) and "state=st8" in loc, "верный PIN → редирект в Google")
code = urllib.parse.parse_qs(urllib.parse.urlparse(loc).query).get("code", [""])[0]

st, _, body = http("POST", "/auth/token", {"grant_type": "authorization_code", "code": code,
                                           "client_id": CLIENT_ID, "client_secret": "wrong"})
check(st == 401, "неверный client_secret отклонён")
st, _, body = http("POST", "/auth/token", {"grant_type": "authorization_code", "code": code,
                                           "client_id": CLIENT_ID, "client_secret": CLIENT_SECRET})
tok = json.loads(body)
check(st == 200 and tok.get("access_token") and tok.get("refresh_token"), "код обменян на токены")
st, _, body = http("POST", "/auth/token", {"grant_type": "refresh_token", "refresh_token": tok["refresh_token"],
                                           "client_id": CLIENT_ID, "client_secret": CLIENT_SECRET})
check(st == 200 and json.loads(body).get("access_token"), "обновление токена")
auth = {"authorization": "Bearer " + tok["access_token"]}

st, _, _ = http("POST", "/fulfillment", None, {"authorization": "Bearer bad"},
                js={"requestId": "x", "inputs": [{"intent": "action.devices.SYNC"}]})
check(st == 401, "без токена команды не принимаются")


def intent(name, payload=None):
    st, _, body = http("POST", "/fulfillment", None, auth,
                       js={"requestId": "r1", "inputs": [{"intent": name, "payload": payload or {}}]})
    try:
        return st, json.loads(body or "{}")
    except ValueError:
        print(f"  FAIL {name}: HTTP {st}: {body[:500]}")
        sys.exit(1)


st, sync = intent("action.devices.SYNC")
dev = sync["payload"]["devices"][0]
check(dev["type"] == "action.devices.types.TV", "SYNC: устройство TV")
ch = dev["attributes"].get("availableChannels", [])
check(any(c["names"] == ["Хабар"] for c in ch), f"SYNC: каналы с телефона ({len(ch)} шт.)")
apps = [a["key"] for a in dev["attributes"]["availableApplications"]]
check("netflix" in apps and "youtube.leanback.v4" in apps, f"SYNC: приложения {[a for a in apps if not a.startswith('ch:')]}")
check("ch:5" in apps, f"SYNC: каналы как приложения ({sum(a.startswith('ch:') for a in apps)} шт.)")
syn = {a["key"]: a["names"][0]["name_synonym"] for a in dev["attributes"]["availableApplications"]}
check("Хабар" in syn.get("ch:7", []) and "Канал 7" in syn.get("ch:7", []), f"SYNC: у канала 7 настоящее название: {syn.get('ch:7')}")
check("ch:150" in syn, "SYNC: каналы старше 99 тоже есть")
check("input:HDMI_2" in apps and "yt:музыка" in apps, "SYNC: входы и музыка YouTube как приложения")
check("action.devices.traits.InputSelector" in dev["traits"] and "action.devices.traits.TransportControl" in dev["traits"], "SYNC: входы и воспроизведение")
check([i["key"] for i in dev["attributes"]["availableInputs"]] == ["HDMI_1", "HDMI_2"], "SYNC: входы с телефона")

st, qr = intent("action.devices.QUERY", {"devices": [{"id": "tv"}]})
check(qr["payload"]["devices"]["tv"]["online"] is True, "QUERY")


def execute(command, params):
    t = time.time()
    st, r = intent("action.devices.EXECUTE", {"commands": [{"devices": [{"id": "tv"}],
                                                            "execution": [{"command": "action.devices.commands." + command, "params": params}]}]})
    res = r["payload"]["commands"][0]
    check(res["status"] == "SUCCESS", f"EXECUTE {command} {params} -> {res} за {time.time() - t:.1f} с")
    return res


execute("OnOff", {"on": False})
execute("OnOff", {"on": True})
execute("setVolume", {"volumeLevel": 20})
execute("volumeRelative", {"relativeSteps": -3})
execute("mute", {"mute": True})
execute("selectChannel", {"channelNumber": "5"})
execute("selectChannel", {"channelCode": "ch-khabar"})
execute("selectChannel", {"channelName": "Хабар 24"})
execute("selectChannel", {"channelName": "хабар"})
execute("relativeChannel", {"relativeChannelChange": 2})
execute("appSelect", {"newApplication": "netflix"})
execute("appSelect", {"newApplicationName": "Иви"})
execute("appSelect", {"newApplication": "ch:5"})
execute("appSelect", {"newApplication": "habar_24"})      # как присылает Gemini: своё написание
execute("appSelect", {"newApplication": "нетфликс"})
execute("appSelect", {"newApplication": "input:HDMI_2"})
execute("appSelect", {"newApplicationName": "HDMI 3"})
execute("appSelect", {"newApplication": "yt:музыка"})
execute("SetInput", {"newInput": "HDMI_1"})
execute("mediaPause", {})
execute("mediaResume", {})
execute("mediaSeekRelative", {"relativePositionMs": -10000})
execute("appSelect", {"newApplicationName": "Двадцать пятый канал"})
st, r = intent("action.devices.EXECUTE", {"commands": [{"devices": [{"id": "tv"}],
                                                        "execution": [{"command": "action.devices.commands.Reverse", "params": {}}]}]})
check(r["payload"]["commands"][0]["errorCode"] == "functionNotSupported", "неподдерживаемая команда")
st, qr = intent("action.devices.QUERY", {"devices": [{"id": "tv"}]})
d = qr["payload"]["devices"]["tv"]
check(d.get("currentVolume") == 20 and d.get("isMuted") is True, f"QUERY после команд: {d}")
st, r = intent("action.devices.DISCONNECT")
check(st == 200, "DISCONNECT")
print("ВСЕ ПРОВЕРКИ ПРОЙДЕНЫ" if fails == 0 else f"ОШИБОК: {fails}")
sys.exit(1 if fails else 0)
