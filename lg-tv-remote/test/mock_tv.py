#!/usr/bin/env python3
"""Имитация телевизора LG webOS (SSAP) для проверки клиента без настоящего ТВ.

    python mock_tv.py --cert tv.crt --key tv.key --log log.txt [--no-wss] [--reject-signed]

Слушает wss://127.0.0.1:3001 и ws://127.0.0.1:3000. Пишет все полученные
запросы в лог. Требует aiohttp.
"""
import argparse
import asyncio
import json
import ssl

from aiohttp import web

KEY = "KEY123"
CHANNELS = [
    {"channelId": f"ch-{n}", "channelNumber": str(n), "channelName": f"Канал номер {n} " + "x" * 40}
    for n in range(1, 1500)
]
CHANNELS[4]["channelName"] = "Пятый канал"
CHANNELS.insert(6, {"channelId": "ch-khabar", "channelNumber": "7", "channelName": "Хабар"})
CHANNELS.insert(30, {"channelId": "ch-khabar24", "channelNumber": "31", "channelName": "Хабар 24"})


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--cert")
    ap.add_argument("--key")
    ap.add_argument("--log", required=True)
    ap.add_argument("--no-wss", action="store_true")
    ap.add_argument("--reject-signed", action="store_true")
    args = ap.parse_args()
    log = open(args.log, "a", encoding="utf-8")

    def record(line):
        log.write(line + "\n")
        log.flush()

    async def main_ws(request):
        ws = web.WebSocketResponse()
        await ws.prepare(request)
        scheme = "wss" if request.secure else "ws"
        port = 3001 if request.secure else 3000
        record(f"connect {scheme}")
        registered = False
        async for msg in ws:
            m = json.loads(msg.data)
            t, mid = m.get("type"), m.get("id")
            if t == "hello":
                await ws.send_json({"type": "hello", "id": "hello", "payload": {"protocolVersion": 1}})
            elif t == "register":
                p = m["payload"]
                signed = "signatures" in p["manifest"]
                record(f"register signed={signed} key={p.get('client-key')}")
                if signed and args.reject_signed:
                    await ws.send_json({"type": "error", "id": mid, "error": "500 Application error", "payload": {}})
                    continue
                if p.get("client-key") == KEY:
                    registered = True
                    await ws.send_json({"type": "registered", "id": mid, "payload": {"client-key": KEY}})
                else:
                    await ws.send_json({"type": "response", "id": mid, "payload": {"pairingType": "PROMPT", "returnValue": True}})
                    await asyncio.sleep(1.0)  # «пользователь нажимает Принять»
                    registered = True
                    await ws.send_json({"type": "registered", "id": mid, "payload": {"client-key": KEY}})
            elif t == "request":
                uri = m["uri"].replace("ssap://", "")
                body = m.get("payload") or {}
                if not registered:
                    await ws.send_json({"type": "error", "id": mid, "error": "401 insufficient permissions", "payload": {}})
                    continue
                record(f"request {uri} {json.dumps(body, ensure_ascii=False, sort_keys=True)}")
                await ws.ping(b"tv")  # клиент должен ответить pong и не сбиться
                # посторонние сообщения между запросами — клиент должен их пропускать
                await ws.send_json({"type": "response", "id": "subscription-noise", "payload": {"returnValue": True}})
                if uri == "tv/getChannelList":
                    resp = {"returnValue": True, "channelList": CHANNELS}
                elif uri == "com.webos.service.networkinput/getPointerInputSocket":
                    resp = {"returnValue": True, "socketPath": f"{scheme}://127.0.0.1:{port}/resources/abc/netinput.pointer.sock"}
                elif uri == "com.webos.service.connectionmanager/getinfo":
                    resp = {"returnValue": True, "wiredInfo": {"macAddress": "AA:BB:CC:DD:EE:FF"},
                            "wifiInfo": {"macAddress": "11:22:33:44:55:66"}}
                elif uri == "tv/getExternalInputList":
                    resp = {"returnValue": True, "devices": [
                        {"id": "HDMI_1", "label": "HDMI 1", "connected": True},
                        {"id": "HDMI_2", "label": "PlayStation", "connected": True}]}
                elif uri == "com.webos.applicationManager/listLaunchPoints":
                    resp = {"returnValue": True, "launchPoints": [
                        {"id": "youtube.leanback.v4", "title": "YouTube"},
                        {"id": "netflix", "title": "Netflix"},
                        {"id": "ivi", "title": "Иви"}]}
                elif uri == "tv/openChannel" and body.get("channelId") == "ch-bad":
                    resp = {"returnValue": False, "errorText": "no such channel"}
                else:
                    resp = {"returnValue": True}
                await ws.send_json({"type": "response", "id": mid, "payload": resp})
        return ws

    async def pointer_ws(request):
        ws = web.WebSocketResponse()
        await ws.prepare(request)
        async for msg in ws:
            record("button " + msg.data.replace("\n", "|"))
        return ws

    async def run():
        app = web.Application()
        app.router.add_get("/", main_ws)
        app.router.add_get("/resources/abc/netinput.pointer.sock", pointer_ws)
        runner = web.AppRunner(app)
        await runner.setup()
        await web.TCPSite(runner, "127.0.0.1", 3000).start()
        if not args.no_wss:
            ctx = ssl.create_default_context(ssl.Purpose.CLIENT_AUTH)
            ctx.load_cert_chain(args.cert, args.key)
            await web.TCPSite(runner, "127.0.0.1", 3001, ssl_context=ctx).start()
        print("mock tv ready", flush=True)
        await asyncio.Event().wait()

    asyncio.run(run())


if __name__ == "__main__":
    main()
