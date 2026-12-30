#!/usr/bin/env python3
"""Lee lo que encontró Vigia.kt y abre o cierra los avisos (issues) del repo. Lo corre vigia-webs.yml.

  - La web cambió, o anda a medias  -> abre un aviso (uno solo por web)
  - Volvió a andar                  -> cierra el aviso
  - No responde o no deja entrar    -> solo lo anota en el resumen: puede ser que la web bloquee a GitHub

Uso: avisar.py resultado.json          (usa el comando gh y las variables que pone GitHub Actions)
"""
import json
import os
import subprocess
import sys

ETIQUETA = "web-rota"
RESUMEN = {
    "ANDA": "✅ Anda",
    "CAMBIO": "❌ Cambió la página",
    "NO_RESPONDE": "⚠️ No responde",
    "BLOQUEA": "⚠️ No deja entrar a GitHub",
    "SIN_INTERNET": "⚠️ Sin internet",
}


def gh(*args):
    return subprocess.run(["gh", *args], check=True, stdout=subprocess.PIPE, text=True).stdout


def limpio(texto):
    """Los detalles pueden traer texto de la web: que no se interprete como formato ni mencione a nadie."""
    return " ".join(str(texto).replace("`", "'").replace("|", "/").split())[:300]


def marca(web):
    return f"<!-- vigia:{web['id']} -->"


def situacion(web):
    if web["estado"] == "CAMBIO":
        return "rota"
    if web["estado"] == "ANDA":
        return "a medias" if web["partes"] else "bien"
    return "no se sabe"


def titulo(web):
    if situacion(web) == "rota":
        return f"{web['nombre']} cambió su página y la extensión ya no la entiende"
    return f"{web['nombre']} anda a medias"


def cuerpo(web, corrida, duenio):
    fallas = [web["detalle"]] if situacion(web) == "rota" else web["partes"]
    lineas = "\n".join(f"- `{limpio(f)}`" for f in fallas)
    return f"""{marca(web)}
@{duenio}, la prueba automática falló dos veces seguidas con **{web['nombre']}** (extensión {web['version']}, {web['dominio']}):

{lineas}

Antes de tocar nada, abrí la web desde la app: a veces a GitHub le muestran una página distinta.

[Ver la prueba completa]({corrida}). Este aviso se cierra solo cuando la web vuelva a andar.
"""


def resumen(webs):
    filas = ["| Web | Extensión | Estado | Detalle |", "| --- | --- | --- | --- |"]
    for w in webs:
        estado = "⚠️ Anda a medias" if situacion(w) == "a medias" else RESUMEN.get(w["estado"], w["estado"])
        filas.append(f"| {w['nombre']} | {w['version']} | {estado} | `{limpio('; '.join(w['partes']) or w['detalle'])}` |")
    return "## Estado de las webs\n\n" + "\n".join(filas) + "\n"


def main():
    with open(sys.argv[1], encoding="utf-8") as f:
        webs = json.load(f)
    texto = resumen(webs)
    print(texto)
    if os.environ.get("GITHUB_STEP_SUMMARY"):
        with open(os.environ["GITHUB_STEP_SUMMARY"], "a", encoding="utf-8") as f:
            f.write(texto)

    repo = os.environ["GITHUB_REPOSITORY"]
    corrida = f"{os.environ.get('GITHUB_SERVER_URL', 'https://github.com')}/{repo}/actions/runs/{os.environ.get('GITHUB_RUN_ID', '')}"
    gh("label", "create", ETIQUETA, "--repo", repo, "--color", "D93F0B", "--description", "Una web cambió y hay que arreglar su extensión", "--force")
    abiertos = json.loads(gh("issue", "list", "--repo", repo, "--label", ETIQUETA, "--state", "open", "--limit", "100", "--json", "number,title,body"))
    for w in webs:
        aviso = next((a for a in abiertos if marca(w) in a["body"]), None)
        como = situacion(w)
        if como in ("rota", "a medias"):
            if aviso is None:
                gh("issue", "create", "--repo", repo, "--label", ETIQUETA, "--title", titulo(w), "--body", cuerpo(w, corrida, repo.split("/")[0]))
                print("Aviso nuevo:", titulo(w))
            elif aviso["title"] != titulo(w):
                gh("issue", "edit", str(aviso["number"]), "--repo", repo, "--title", titulo(w), "--body", cuerpo(w, corrida, repo.split("/")[0]))
                print("Aviso actualizado:", titulo(w))
        elif como == "bien" and aviso is not None:
            gh("issue", "close", str(aviso["number"]), "--repo", repo, "--comment", f"{w['nombre']} volvió a andar con la extensión {w['version']}. [Prueba]({corrida})")
            print("Aviso cerrado:", w["nombre"])


if __name__ == "__main__":
    main()
