#!/bin/bash
set -e
cd "$(dirname "$0")"
BT=/root/sdk/bt/android-14
PF=/root/sdk/pf/android-34/android.jar

rm -rf build gen
mkdir -p build gen build/classes build/dex

echo "[1/6] aapt2 compile"
$BT/aapt2 compile --dir res -o build/res.zip

echo "[2/6] aapt2 link"
$BT/aapt2 link -o build/base.apk -I "$PF" \
  --manifest AndroidManifest.xml -R build/res.zip --java gen \
  --auto-add-overlay --no-version-vectors --min-sdk-version 24 --target-sdk-version 33

echo "[3/6] javac"
# 移除不存在的 import 兜底
sed -i '/import android.text.Editing;/d; /import android.database.Cursor;/d' src/com/local/shangyin/MainActivity.java
javac -source 8 -target 8 -encoding UTF-8 -cp "$PF" \
  -d build/classes $(find src gen -name '*.java') 2>&1 | grep -v "bootstrap class path"
# 用 PIPESTATUS 检查 javac 真实退出码，编译失败立即中止（避免打出残缺 APK）
JSTAT=${PIPESTATUS[0]}
if [ "$JSTAT" -ne 0 ]; then echo "JAVAC FAILED ($JSTAT)"; exit 1; fi

echo "[4/6] d8"
$BT/d8 --release --min-api 24 --lib "$PF" --output build/dex $(find build/classes -name '*.class')

echo "[5/6] package + zipalign"
cp build/base.apk build/unsigned.apk
(cd build/dex && zip -q ../unsigned.apk classes.dex)
$BT/zipalign -f -p 4 build/unsigned.apk build/aligned.apk

echo "[6/6] sign"
if [ ! -f sy.jks ]; then
  keytool -genkeypair -keystore sy.jks -alias sy -keyalg RSA -keysize 2048 \
    -validity 10000 -storepass shangyin -keypass shangyin \
    -dname "CN=ShangYin, OU=Local, O=Local, L=NA, ST=NA, C=CN" 2>/dev/null
fi
$BT/apksigner sign --ks sy.jks --ks-pass pass:shangyin --key-pass pass:shangyin \
  --v1-signing-enabled true --v2-signing-enabled true \
  --out shangyin.apk build/aligned.apk

$BT/apksigner verify --print-certs shangyin.apk | head -6
ls -lh shangyin.apk
echo BUILD_OK
