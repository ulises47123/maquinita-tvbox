#!/usr/bin/env bash
# Compila el launcher Maquinita sin Gradle: aapt2 + javac + d8 + apksigner.
set -e
cd "$(dirname "$0")"
# Rutas: se pueden cambiar con variables de entorno o en ../rutas.local.sh (no se sube al repo)
[ -f ../rutas.local.sh ] && . ../rutas.local.sh
SDK="${ANDROID_HOME:-$HOME/Android/sdk}"; BT="$SDK/build-tools/${BUILD_TOOLS:-35.0.0}"; JAR="$SDK/platforms/android-34/android.jar"
JDK="${JDK:-${JAVA_HOME:+$JAVA_HOME/bin}}"; JDK="${JDK:-$(dirname "$(command -v javac)")}"; export JAVA_HOME="${JDK%/bin}"
rm -rf build && mkdir -p build/gen build/clases build/res
"$BT/aapt2" compile --dir res -o build/res/res.zip
"$BT/aapt2" link -I "$JAR" --manifest AndroidManifest.xml -A assets -0 jpg -o build/base.apk --java build/gen build/res/res.zip --min-sdk-version 21 --target-sdk-version 22
"$JDK/javac" -encoding UTF-8 -nowarn -source 8 -target 8 -bootclasspath "$JAR" -d build/clases $(find src build/gen -name '*.java') 2>&1 | grep -v "warning" || true
(cd build/clases && "$JDK/jar" cf ../clases.jar .)
"$BT/d8.bat" --release --min-api 21 --lib "$JAR" --output build build/clases.jar >/dev/null
(cd build && python -c "import zipfile;z=zipfile.ZipFile('base.apk','a');z.write('classes.dex');z.close()")
"$BT/zipalign" -f 4 build/base.apk build/alineado.apk
[ -f firma.jks ] || "$JDK/keytool" -genkeypair -keystore firma.jks -storepass maquinita -keypass maquinita -alias m -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Maquinita" >/dev/null 2>&1
"$BT/apksigner.bat" sign --ks firma.jks --ks-pass pass:maquinita --out Maquinita.apk build/alineado.apk
ls -la Maquinita.apk
