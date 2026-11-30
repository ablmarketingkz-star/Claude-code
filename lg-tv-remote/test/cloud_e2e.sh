#!/usr/bin/env bash
# Полная цепочка на компьютере: имитация Google → облако (wrangler dev) → «телефон» (CloudLink) → имитация ТВ.
#   JSON_JAR=json.jar PYTHON=python3 WRANGLER=/path/node_modules/.bin/wrangler ./test/cloud_e2e.sh
set -euo pipefail
cd "$(dirname "$0")/.."
: "${JSON_JAR:?}" "${WRANGLER:?}"
PY="${PYTHON:-python3}"
T=$(mktemp -d)
cleanup() { kill $(jobs -p) 2>/dev/null || true; pkill -f "workerd serve" 2>/dev/null || true; rm -rf "$T"; }
trap cleanup EXIT

openssl req -x509 -newkey rsa:2048 -nodes -keyout "$T/tv.key" -out "$T/tv.crt" -days 2 -subj "/CN=mock" 2>/dev/null
mkdir -p "$T/classes"
javac -encoding UTF-8 -cp "$JSON_JAR" -d "$T/classes" \
    src/kz/tvpult/{Ws,LgTv,TvException,Commands,VoiceParser,Wol,CloudLink}.java test/CloudTest.java
cp cloud/worker.js cloud/wrangler.toml "$T/"
cat > "$T/.dev.vars" <<VARS
CLIENT_SECRET=test-secret
LINK_PIN=123456
PHONE_KEY=phone-key-1
TOKEN_SECRET=token-secret-1
VARS

"$PY" test/mock_tv.py --cert "$T/tv.crt" --key "$T/tv.key" --log "$T/tv.log" > "$T/tv.out" 2>&1 &
(cd "$T" && WRANGLER_SEND_METRICS=false "$WRANGLER" dev --port 8787 --ip 127.0.0.1 > "$T/wr.out" 2>&1) &
for _ in $(seq 120); do curl -s -o /dev/null http://127.0.0.1:8787/ && break; sleep 0.5; done
curl -s http://127.0.0.1:8787/; echo

java -Dstdout.encoding=UTF-8 -cp "$T/classes:$JSON_JAR" kz.tvpult.CloudTest "http://127.0.0.1:8787#phone-key-1" 90 &
PHONE=$!
sleep 6
RC=0
"$PY" test/google_sim.py http://127.0.0.1:8787 tvpult-google test-secret 123456 || RC=$?
echo "### Лог имитации ТВ (команды)"; grep -E "request (system|audio|tv/open|tv/channel|tv/switch|media)|button" "$T/tv.log" || true
grep -q 'openChannel {"channelId": "ch-khabar24"}' "$T/tv.log" && echo "  OK   «Хабар 24» → свой канал" || { echo "  FAIL Хабар 24"; RC=1; }
[ "$(grep -c 'openChannel {"channelId": "ch-5"}' "$T/tv.log")" -ge 2 ] && echo "  OK   «открой канал 5» как приложение → канал 5" || { echo "  FAIL канал-приложение"; RC=1; }
grep -q 'openChannel {"channelId": "ch-25"}' "$T/tv.log" && echo "  OK   «Двадцать пятый канал» → канал 25" || { echo "  FAIL 25"; RC=1; }
[ "$(grep -c 'openChannel {"channelId": "ch-khabar24"}' "$T/tv.log")" -ge 2 ] && echo "  OK   «habar_24» от Gemini → Хабар 24" || { echo "  FAIL habar_24"; RC=1; }
[ "$(grep -c 'launch {"id": "netflix"}' "$T/tv.log")" -ge 2 ] && echo "  OK   «нетфликс» → Netflix" || { echo "  FAIL нетфликс"; RC=1; }
for want in 'switchInput {"inputId": "HDMI_2"}' 'switchInput {"inputId": "HDMI_3"}' 'switchInput {"inputId": "HDMI_1"}' \
            'media.controls/pause' 'media.controls/play' 'media.controls/rewind' 'search?q=%D0%BC%D1%83%D0%B7%D1%8B%D0%BA%D0%B0'; do
  grep -qF "$want" "$T/tv.log" && echo "  OK   ТВ получил: $want" || { echo "  FAIL ТВ не получил: $want"; RC=1; }
done
kill $PHONE 2>/dev/null || true
exit $RC
