#!/bin/bash
# 构建 topmask（原「上隐」多窗口挡板）
# 优先使用本机 Windows 上的 Android SDK；若 /root/sdk 存在（平板 Termux 原环境）则沿用原路径。
set -e
cd "$(dirname "$0")"

if [ -d /root/sdk/bt/android-14 ]; then
  # 平板 / Termux 原环境
  BT=/root/sdk/bt/android-14
  PF=/root/sdk/pf/android-34/android.jar
  JAVAC=javac
  KEYTOOL=keytool
  D8="$BT/d8"
  APKSIGNER="$BT/apksigner"
else
  # 本机 Windows（Git Bash）：JDK17 + SDK build-tools 34.0.0
  BT=/d/Program/Android/Sdk/build-tools/34.0.0
  PF=/d/Program/Android/Sdk/platforms/android-34/android.jar
  JDK=/d/Program/Android/jdk-17/bin
  JAVAC="$JDK/javac.exe"
  KEYTOOL="$JDK/keytool.exe"
  D8="java -cp $BT/lib/d8.jar com.android.tools.r8.D8"
  APKSIGNER="java -jar $BT/lib/apksigner.jar"
fi

rm -rf build gen
mkdir -p build gen build/classes build/dex

echo "[1/6] aapt2 compile"
"$BT/aapt2" compile --dir res -o build/res.zip

echo "[2/6] aapt2 link"
"$BT/aapt2" link -o build/base.apk -I "$PF" \
  --manifest AndroidManifest.xml -R build/res.zip --java gen \
  --auto-add-overlay --no-version-vectors --min-sdk-version 24 --target-sdk-version 33

echo "[3/6] javac"
"$JAVAC" -source 8 -target 8 -encoding UTF-8 -cp "$PF" \
  -d build/classes $(find src gen -name '*.java') 2>&1 | grep -v "bootstrap class path" || true
JSTAT=${PIPESTATUS[0]}
if [ "$JSTAT" -ne 0 ]; then echo "JAVAC FAILED ($JSTAT)"; exit 1; fi

echo "[4/6] d8"
$D8 --release --min-api 24 --lib "$PF" --output build/dex $(find build/classes -name '*.class')

echo "[5/6] package + zipalign"
cp build/base.apk build/unsigned.apk
# Git Bash 本机没有 zip，用 Python 把 classes.dex 追加进 apk（平板 Termux 上 zip 可用也统一走这里）
python -c "import zipfile,sys; z=zipfile.ZipFile(sys.argv[1],'a'); z.write(sys.argv[2],'classes.dex'); z.close()" \
  build/unsigned.apk build/dex/classes.dex
"$BT/zipalign" -f -p 4 build/unsigned.apk build/aligned.apk

echo "[6/6] sign"
if [ ! -f sy.jks ]; then
  "$KEYTOOL" -genkeypair -keystore sy.jks -alias sy -keyalg RSA -keysize 2048 \
    -validity 10000 -storepass shangyin -keypass shangyin \
    -dname "CN=ShangYin, OU=Local, O=Local, L=NA, ST=NA, C=CN" 2>/dev/null
fi
$APKSIGNER sign --ks sy.jks --ks-pass pass:shangyin --key-pass pass:shangyin \
  --v1-signing-enabled true --v2-signing-enabled true \
  --out topmask.apk build/aligned.apk

$APKSIGNER verify --print-certs topmask.apk | head -6
ls -lh topmask.apk
echo BUILD_OK
