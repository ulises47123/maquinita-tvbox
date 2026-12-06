#!/usr/bin/env bash
# Compila el ayudante del control a un .jar con dex (se ejecuta con app_process en la maquinita).
set -e
cd "$(dirname "$0")"
[ -f ../rutas.local.sh ] && . ../rutas.local.sh
SDK="${ANDROID_HOME:-$HOME/Android/sdk}"; BT="$SDK/build-tools/${BUILD_TOOLS:-35.0.0}"; JAR="$SDK/platforms/android-34/android.jar"
JDK="${JDK:-${JAVA_HOME:+$JAVA_HOME/bin}}"; JDK="${JDK:-$(dirname "$(command -v javac)")}"; export JAVA_HOME="${JDK%/bin}"
rm -rf build && mkdir -p build/clases
"$JDK/javac" -encoding UTF-8 -nowarn -source 8 -target 8 -bootclasspath "$JAR" -d build/clases $(find src -name '*.java') 2>&1 | grep -v "warning" || true
(cd build/clases && "$JDK/jar" cf ../clases.jar .)
"$BT/d8.bat" --release --min-api 21 --lib "$JAR" --output build build/clases.jar
(cd build && python -c "import zipfile;z=zipfile.ZipFile('../ayudante.jar','w');z.write('classes.dex');z.close()")
ls -la ayudante.jar
