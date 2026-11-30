#!/usr/bin/env bash
# Сборка APK без Gradle: aapt2 + javac + d8 + apksigner.
# Нужны: JDK 17+, Android SDK с platforms;android-35 и build-tools;35.0.0.
#   ANDROID_SDK=/path/to/sdk ./build.sh
# Ключ подписи берётся из $KEYSTORE (по умолчанию ~/.tvpult.keystore) и создаётся,
# если его нет. Обновлять установленное приложение можно только APK с тем же ключом.
set -euo pipefail

: "${ANDROID_SDK:?Укажите путь к Android SDK: ANDROID_SDK=/path/to/sdk ./build.sh}"
BT="$ANDROID_SDK/build-tools/35.0.0"
JAR="$ANDROID_SDK/platforms/android-35/android.jar"
KEYSTORE="${KEYSTORE:-$HOME/.tvpult.keystore}"
KS_PASS="${KS_PASS:-tvpult}"
VERSION_CODE="${VERSION_CODE:-5}"
VERSION_NAME="${VERSION_NAME:-1.4}"

cd "$(dirname "$0")"
rm -rf build
mkdir -p build/gen build/classes build/dex

"$BT/aapt2" compile --dir res -o build/res.zip
"$BT/aapt2" link -I "$JAR" --manifest AndroidManifest.xml -o build/base.apk \
    --java build/gen --min-sdk-version 24 --target-sdk-version 34 \
    --version-code "$VERSION_CODE" --version-name "$VERSION_NAME" build/res.zip

javac --release 8 -classpath "$JAR" -encoding UTF-8 -Xlint:-options \
    -d build/classes $(find src build/gen -name '*.java')

"$BT/d8" --release --min-api 24 --lib "$JAR" --output build/dex $(find build/classes -name '*.class')

cp build/base.apk build/unsigned.apk
(cd build/dex && zip -q ../unsigned.apk classes.dex)
"$BT/zipalign" -f -p 4 build/unsigned.apk build/aligned.apk

if [ ! -f "$KEYSTORE" ]; then
    keytool -genkeypair -keystore "$KEYSTORE" -storepass "$KS_PASS" -keypass "$KS_PASS" \
        -alias tvpult -keyalg RSA -keysize 2048 -validity 10000 \
        -dname "CN=TV Pult" >/dev/null 2>&1
fi
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-pass "pass:$KS_PASS" --ks-key-alias tvpult \
    --out build/TVPult.apk build/aligned.apk
"$BT/apksigner" verify build/TVPult.apk
echo "Готово: $(pwd)/build/TVPult.apk"
