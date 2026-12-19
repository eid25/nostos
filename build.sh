#!/bin/bash
set -e
export PATH=/workspace/sdk/jdk/bin:$PATH
SDK=/workspace/sdk/android-sdk
BT=$SDK/build-tools/android-14
PLAT=$SDK/platforms/android-34/android.jar
ROOT=/workspace/nostos
cd "$ROOT"
rm -rf build/classes build/gen build/dex build/res.zip build/base.apk build/aligned.apk build/withdex.apk
mkdir -p build/classes build/gen build/dex

"$BT/aapt2" compile --dir app/res -o build/res.zip
"$BT/aapt2" link -o build/base.apk -I "$PLAT" --manifest app/AndroidManifest.xml \
    -R build/res.zip --java build/gen --auto-add-overlay

find app/src build/gen -name '*.java' > build/sources.txt
if ! javac -encoding UTF-8 -source 8 -target 8 -nowarn -bootclasspath "$PLAT" -d build/classes @build/sources.txt 2> build/javac.log; then
  grep -v 'bootstrap class path' build/javac.log | head -40
  exit 1
fi
jar cf build/classes.jar -C build/classes .
"$BT/d8" --min-api 29 --lib "$PLAT" --output build/dex build/classes.jar

python3 - <<'PY'
import zipfile, shutil
src='/workspace/nostos/build/base.apk'
dst='/workspace/nostos/build/withdex.apk'
shutil.copy(src,dst)
with zipfile.ZipFile(dst,'a',zipfile.ZIP_DEFLATED) as z:
    z.write('/workspace/nostos/build/dex/classes.dex','classes.dex')
print("dex added")
PY

"$BT/zipalign" -f 4 build/withdex.apk build/aligned.apk

KS_FILE="${KS_FILE:-$ROOT/keystore.jks}"
if [ -z "${KS_PASS:-}" ]; then
  echo "KS_PASS is not set. Export it from khazana-keystore.properties (Drive: signing keys folder)."
  exit 1
fi
if [ ! -f "$KS_FILE" ]; then
  echo "keystore not found: $KS_FILE (set KS_FILE or restore khazana-release.jks)"
  exit 1
fi
"$BT/apksigner" sign --ks "$KS_FILE" --ks-key-alias khazana \
  --ks-pass "pass:$KS_PASS" --key-pass "pass:$KS_PASS" \
  --out build/nostos.apk build/aligned.apk
"$BT/apksigner" verify --print-certs build/nostos.apk | head -4
ls -la build/nostos.apk
