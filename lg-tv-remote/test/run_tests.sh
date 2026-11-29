#!/usr/bin/env bash
# Проверка протокола против имитации телевизора.
#   JSON_JAR=json.jar PYTHON=python3 ./test/run_tests.sh
# Нужны: JDK, org.json (json.jar), Python с aiohttp, openssl.
set -euo pipefail
cd "$(dirname "$0")/.."
: "${JSON_JAR:?Укажите путь к org.json: JSON_JAR=/path/json.jar}"
PY="${PYTHON:-python3}"
T=$(mktemp -d)
trap 'kill $(jobs -p) 2>/dev/null || true; rm -rf "$T"' EXIT

openssl req -x509 -newkey rsa:2048 -nodes -keyout "$T/tv.key" -out "$T/tv.crt" -days 2 \
    -subj "/CN=LG TV mock" 2>/dev/null
mkdir -p "$T/classes"
javac -encoding UTF-8 -cp "$JSON_JAR" -d "$T/classes" \
    src/kz/tvpult/{Ws,LgTv,TvException,Commands,VoiceParser,Wol}.java test/DesktopTest.java
CP="$T/classes:$JSON_JAR"

wait_ready() { for _ in $(seq 50); do grep -q ready "$1" 2>/dev/null && return; sleep 0.1; done; cat "$1"; exit 1; }

echo "### 1. wss:// + новая прошивка (отвергает подписанный манифест)"
"$PY" test/mock_tv.py --cert "$T/tv.crt" --key "$T/tv.key" --log "$T/log1.txt" --reject-signed > "$T/out1" 2>&1 &
wait_ready "$T/out1"
java -Dstdout.encoding=UTF-8 -cp "$CP" kz.tvpult.DesktopTest full
kill %1; wait %1 2>/dev/null || true

echo "### Лог имитации ТВ"
cat "$T/log1.txt"
check_log() { grep -qF -- "$1" "$T/log1.txt" && echo "  OK   лог: $1" || { echo "  FAIL лог: нет «$1»"; exit 1; }; }
check_log "connect wss"
check_log "register signed=False key=None"
check_log "request system/turnOff {}"
[ "$(grep -c 'request audio/volumeUp' "$T/log1.txt")" = 3 ] && echo "  OK   громче = 3 шага" || { echo "  FAIL шаг громкости"; exit 1; }
[ "$(grep -c 'request audio/volumeDown' "$T/log1.txt")" = 2 ] && echo "  OK   тише = 2 шага" || { echo "  FAIL шаг громкости"; exit 1; }
check_log 'request tv/openChannel {"channelId": "ch-5"}'
check_log 'request tv/openChannel {"channelId": "ch-khabar"}'
check_log 'request system.launcher/launch {"id": "youtube.leanback.v4"}'
check_log 'request audio/setMute {"mute": true}'
check_log "button type:button|name:9||"
check_log "button type:button|name:ENTER||"

echo "### 2. Старый телевизор: только ws://"
"$PY" test/mock_tv.py --log "$T/log2.txt" --no-wss > "$T/out2" 2>&1 &
wait_ready "$T/out2"
java -Dstdout.encoding=UTF-8 -cp "$CP" kz.tvpult.DesktopTest fallback
grep -q "connect ws$" "$T/log2.txt" && echo "  OK   переход на ws://" || { echo "  FAIL ws://"; exit 1; }
grep -q "register signed=True" "$T/log2.txt" && echo "  OK   подписанный манифест принят" || { echo "  FAIL signed"; exit 1; }
echo "### ГОТОВО"
