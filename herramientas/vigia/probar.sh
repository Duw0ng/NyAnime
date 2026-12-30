#!/usr/bin/env bash
# Compila las extensiones junto con Vigia.kt y las prueba contra sus webs. Uso: probar.sh resultado.json
# Necesita java, kotlinc y curl (en GitHub Actions ya vienen).
set -euo pipefail
RESULTADO="$(realpath -m "${1:?Falta el archivo de resultado}")"
cd "$(dirname "$0")/../.."
TRABAJO="$(mktemp -d)"
MAVEN=https://repo.maven.apache.org/maven2

bajar() { # ruta sha1 (el que publica Maven)
  local destino="$TRABAJO/$(basename "$1")"
  curl -fsSL --retry 3 -o "$destino" "$MAVEN/$1"
  echo "$2  $destino" | sha1sum -c --quiet
}
bajar org/jsoup/jsoup/1.15.3/jsoup-1.15.3.jar f6e1d8a8819f854b681c8eaa57fd59a42329e10c
bajar org/json/json/20240303/json-20240303.jar 0ebb88e8fb5122b7506d5cf1d69f1ccdb790d22a
LIBRERIAS="$TRABAJO/jsoup-1.15.3.jar:$TRABAJO/json-20240303.jar"

# Marcador.kt es solo para Android. Las que no están publicadas no se prueban (ver Vigia.kt)
mapfile -t FUENTES < <(find fuente-api/src/main/java escritorio/compat-android/src extension-*/src/main/java herramientas/vigia -name '*.kt' \
  ! -name Marcador.kt ! -path 'extension-plantilla/*' ! -path 'extension-tioanime/*')
kotlinc -nowarn -include-runtime -cp "$LIBRERIAS" -d "$TRABAJO/vigia.jar" "${FUENTES[@]}"
java -Dfile.encoding=UTF-8 -cp "$TRABAJO/vigia.jar:$LIBRERIAS" com.duwongsoftware.nyanime.vigia.VigiaKt . "$RESULTADO"
