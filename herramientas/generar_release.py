#!/usr/bin/env python3
"""
Arma la carpeta de un release de GitHub para NyAnime: los APK con nombres claros, el instalador de
Windows + index.json, que es lo que leen las apps (Android y Windows) para avisar de versiones nuevas.

Uso (desde la carpeta del proyecto, después de compilar en Android Studio):
    python herramientas/generar_release.py "Novedades de esta versión"

Para incluir Windows, antes hay que armar el instalador con escritorio/instalador.bat (y haber subido
versionApp en escritorio/app/build.gradle.kts). Si no está, el release sale solo con Android.

Toma el APK más nuevo de cada módulo (release, pruebaR8 o debug, sin los "unsigned") y deja todo en
la carpeta release/. Después: crear un release nuevo en GitHub con la etiqueta de la versión
(ej. V1.0.6) y subir TODOS los archivos de release/.

Importante: los APK tienen que estar firmados con la MISMA clave que la app instalada,
si no Android no deja actualizar (y las extensiones con otra firma quedan bloqueadas).
"""
import hashlib
import json
import re
import shutil
import sys
import zipfile
from pathlib import Path

RAIZ = Path(__file__).resolve().parent.parent
# Módulos que no se publican: la plantilla y las extensiones todavía en armado
NO_PUBLICAR = {"extension-plantilla", "extension-tioanime"}
SALIDA = RAIZ / "release"


def leer(ruta: Path) -> str:
    return ruta.read_text(encoding="utf-8")


def buscar_apk(modulo: Path):
    """El APK más nuevo entre las variantes (release, pruebaR8, debug), para no subir uno viejo."""
    candidatos = []
    for variante in ("release", "pruebaR8", "debug"):
        carpeta = modulo / "build" / "outputs" / "apk" / variante
        if carpeta.exists():
            candidatos += [(apk.stat().st_mtime, apk, variante) for apk in carpeta.glob("*.apk")
                           if "unsigned" not in apk.name]
    if not candidatos:
        return None, None
    _, apk, variante = max(candidatos)
    return apk, variante


def idioma_de(modulo: Path) -> str:
    """El idioma que declara la fuente (en la API, si no dice nada es español)."""
    for kt in sorted((modulo / "src").rglob("*.kt")):
        m = re.search(r'override\s+val\s+idioma(?:\s*:\s*String)?\s*(?:get\(\)\s*)?=\s*"([^"]+)"', leer(kt))
        if m:
            return m.group(1)
    return "es"


def agregar_windows(indice, notas: str):
    """Suma el instalador de Windows de la versión actual, si está armado."""
    m = re.search(r'versionApp\s*=\s*"([^"]+)"', leer(RAIZ / "escritorio" / "app" / "build.gradle.kts"))
    if not m:
        print("  (no encontré versionApp de Windows, se saltea)")
        return
    version = m.group(1)
    exe = RAIZ / "escritorio" / "instalador" / f"NyAnime-{version}.exe"
    if not exe.exists():
        print(f"OJO: falta {exe.relative_to(RAIZ)}. Este release NO va a avisar a los usuarios de Windows"
              " (para incluirlo: escritorio/instalador.bat y volver a correr esto).")
        return
    shutil.copy(exe, SALIDA / exe.name)
    indice["windows"] = {"version": version, "instalador": exe.name, "tamano": exe.stat().st_size, "notas": notas}
    print(f"Windows {version} <- {exe.relative_to(RAIZ)}")
    agregar_extensiones_windows(indice)


def agregar_extensiones_windows(indice):
    """Las extensiones sueltas (.jar), para que Windows las actualice sin bajar todo el instalador."""
    carpeta = RAIZ / "escritorio" / "app" / "build" / "recursos-app" / "common" / "extensiones"
    lista = []
    for jar in sorted(carpeta.glob("*.jar")):
        if jar.stem in NO_PUBLICAR:
            continue
        with zipfile.ZipFile(jar) as z:
            # Los renglones largos del manifiesto se cortan y siguen con un espacio adelante
            texto = z.read("META-INF/MANIFEST.MF").decode("utf-8").replace("\r\n", "\n").replace("\n ", "")
        datos = dict(l.split(": ", 1) for l in texto.splitlines() if ": " in l)
        version = datos["NyAnime-Version"]
        nombre = f"NyAnime-ext-{jar.stem.replace('extension-', '')}-v{version.split('.')[-1]}.jar"
        shutil.copy(jar, SALIDA / nombre)
        lista.append({"paquete": datos["NyAnime-Paquete"], "nombre": datos["NyAnime-Nombre"], "version": version,
                      "api": int(datos["NyAnime-Api"]), "archivo": nombre, "sha256": hashlib.sha256(jar.read_bytes()).hexdigest(),
                      "idioma": idioma_de(RAIZ / jar.stem)})
        print(f"Extensión de Windows {datos['NyAnime-Nombre']} {version}")
    indice["windowsExtensiones"] = lista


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
        if modulo.name in NO_PUBLICAR:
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
        indice["extensiones"].append({"paquete": paquete, "nombre": nombre_ext, "versionCode": version, "apk": nombre_apk,
                                       "sha256": hashlib.sha256((SALIDA / nombre_apk).read_bytes()).hexdigest(), "idioma": idioma_de(modulo)})
        print(f"Extensión {nombre_ext} v{version} <- {apk.relative_to(RAIZ)} [{variante}]")

    agregar_windows(indice, notas)

    (SALIDA / "index.json").write_text(json.dumps(indice, ensure_ascii=False, indent=2), encoding="utf-8")
    print(f"\nListo: subí todo lo de {SALIDA} a un release nuevo de GitHub con la etiqueta {nombre}.")


if __name__ == "__main__":
    main()
