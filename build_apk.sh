#!/usr/bin/env bash
# SnowMemo 打包脚本：不依赖 Gradle，直接用 aapt2 + javac + d8 + apksigner
# 本地或 GitHub Actions 都能跑（需 JAVA_HOME 指向 JDK 17，ANDROID_HOME 指向 Android SDK）
set -e

SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
BT="$(ls -d "$SDK"/build-tools/*/ | sort -V | tail -1)"
BT="${BT%/}"
PLAT="$(ls -d "$SDK"/platforms/android-*/ | sort -V | tail -1)"
PLAT="${PLAT%/}/android.jar"

ROOT="$(cd "$(dirname "$0")" && pwd)"
OUT="$ROOT/build"
rm -rf "$OUT"; mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex"

echo ">> build-tools: $BT"
echo ">> platform   : $PLAT"

"$BT/aapt2" compile --dir "$ROOT/app/src/main/res" -o "$OUT/res.zip"
"$BT/aapt2" link -o "$OUT/base.apk" -I "$PLAT" \
  --manifest "$ROOT/app/src/main/AndroidManifest.xml" \
  --java "$OUT/gen" --min-sdk-version 21 --target-sdk-version 34 "$OUT/res.zip"

javac -source 8 -target 8 -nowarn -encoding UTF-8 -bootclasspath "$PLAT" \
  -d "$OUT/classes" $(find "$ROOT/app/src/main/java" "$OUT/gen" -name "*.java")

"$BT/d8" --lib "$PLAT" --min-api 21 --release --output "$OUT/dex" \
  $(find "$OUT/classes" -name "*.class")

cd "$OUT" && cp base.apk unsigned.apk && (cd dex && zip -q ../unsigned.apk classes.dex)

# 签名：用仓库里的 keystore.b64 还原密钥库（保证每次构建签名一致）
if [ ! -f "$ROOT/keystore.jks" ]; then
  base64 -d "$ROOT/keystore.b64" > "$ROOT/keystore.jks"
fi

"$BT/zipalign" -f -p 4 unsigned.apk aligned.apk
"$BT/apksigner" sign --ks "$ROOT/keystore.jks" --ks-key-alias snowmemo \
  --ks-pass pass:snowmemo123 --key-pass pass:snowmemo123 \
  --v1-signing-enabled true --v2-signing-enabled true \
  --out "$ROOT/SnowMemo-v1.0.apk" aligned.apk

"$BT/apksigner" verify --print-certs "$ROOT/SnowMemo-v1.0.apk" | head -4
ls -la "$ROOT/SnowMemo-v1.0.apk"
