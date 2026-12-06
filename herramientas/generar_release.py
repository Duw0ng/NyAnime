#!/usr/bin/env python3
"""
Arma la carpeta de un release de GitHub para NyAnime: los APK con nombres claros + index.json,
que es lo que lee la app para avisar de versiones nuevas (Utiles/Actualizaciones.kt).

Uso (desde la carpeta del proyecto, después de compilar en Android Studio):
    python herramientas/generar_release.py "Novedades de esta versión"

Busca los APK en las salidas de Gradle (release, si no pruebaR8, si no debug) y deja todo en
la carpeta release/. Después: crear un release nuevo en GitHub con la etiqueta de la versión
(ej. V1.0.6) y subir TODOS los archivos de release/.

Importante: los APK tienen que estar firmados con la MISMA clave que la app instalada,
si no Android no deja actualizar (y las extensiones con otra firma quedan bloqueadas).
"""
import json
import re
import shutil
import sys
from pathlib import Path

RAIZ = Path(__file__).resolve().parent.parent
SALIDA = RAIZ / "release"


def leer(ruta: Path) -> str:
    return ruta.read_text(encoding="utf-8")


def buscar_apk(modulo: Path):
    for variante in ("release", "pruebaR8", "debug"):
        carpeta = modulo / "build" / "outputs" / "apk" / variante
        apks = sorted(carpeta.glob("*.apk")) if carpeta.exists() else []
        if apks:
            return apks[0], variante
    return None, None


def main():
    notas = sys.argv[1] if len(sys.argv) > 1 else ""
    if SALIDA.exists():
        shutil.rmtree(SALIDA)
    SALIDA.mkdir()

    gradle_app = leer(RAIZ / "app" / "build.gradle")
    codigo = int(re.search(r"versionCode\s+(\d+)", gradle_app).group(1))
    nombre = re.search(r'versionName\s+"([^"]+)"', gradle_app).group(1)
    apk, variante = buscar_apk(RAIZ / "app")
    if not apk:
        sys.exit("No encontré el APK de la app: compilala primero (Build > Assemble Project).")
    nombre_apk = f"NyAnime-{nombre}.apk"
    shutil.copy(apk, SALIDA / nombre_apk)
    print(f"App {nombre} ({codigo}) <- {apk.relative_to(RAIZ)} [{variante}]")
    indice = {"app": {"versionCode": codigo, "versionName": nombre, "apk": nombre_apk, "notas": notas}, "extensiones": []}

    for modulo in sorted(RAIZ.glob("extension-*")):
        if modulo.name == "extension-plantilla":
            continue
        g = leer(modulo / "build.gradle")
        m = re.search(r"paquete:\s*'([^']+)'\s*,\s*version:\s*(\d+)", g)
        if not m:
            continue
        paquete, version = m.group(1), int(m.group(2))
        manifiesto = leer(modulo / "src" / "main" / "AndroidManifest.xml")
        etiqueta = re.search(r'android:label="([^"]+)"', manifiesto)
        nombre_ext = etiqueta.group(1).replace("NyAnime:", "").strip() if etiqueta else modulo.name
        apk, variante = buscar_apk(modulo)
        if not apk:
            print(f"  (sin APK compilado de {modulo.name}, se saltea)")
            continue
        corto = modulo.name.replace("extension-", "")
        nombre_apk = f"NyAnime-ext-{corto}-v{version}.apk"
        shutil.copy(apk, SALIDA / nombre_apk)
        indice["extensiones"].append({"paquete": paquete, "nombre": nombre_ext, "versionCode": version, "apk": nombre_apk})
        print(f"Extensión {nombre_ext} v{version} <- {apk.relative_to(RAIZ)} [{variante}]")

    (SALIDA / "index.json").write_text(json.dumps(indice, ensure_ascii=False, indent=2), encoding="utf-8")
    print(f"\nListo: subí todo lo de {SALIDA} a un release nuevo de GitHub con la etiqueta {nombre}.")


if __name__ == "__main__":
    main()
