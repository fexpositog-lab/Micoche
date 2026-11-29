#!/usr/bin/env python3
"""Publica una Release en GitHub y adjunta el archivo APK compilado."""

import argparse
import json
import mimetypes
import os
import sys
import urllib.error
import urllib.request

DEFAULT_TOKEN_PATH = os.path.expanduser("~/.config/github-sync/token")
REPO = "fexpositog-lab/Micoche"


def load_token():
    token = os.environ.get("GITHUB_TOKEN", "").strip()
    if not token and os.path.exists(DEFAULT_TOKEN_PATH):
        with open(DEFAULT_TOKEN_PATH, "r", encoding="utf-8") as f:
            token = f.read().strip()
    if not token:
        raise RuntimeError("No se encontró token de GitHub.")
    return token


def api_request(url, token, data=None, method="GET", content_type="application/json"):
    headers = {
        "Authorization": f"token {token}",
        "User-Agent": "Antigravity-Release-Publisher",
        "Accept": "application/vnd.github.v3+json",
    }
    if content_type:
        headers["Content-Type"] = content_type

    body = None
    if data is not None:
        if isinstance(data, (dict, list)):
            body = json.dumps(data).encode("utf-8")
        else:
            body = data

    req = urllib.request.Request(url, headers=headers, data=body, method=method)
    try:
        with urllib.request.urlopen(req) as resp:
            return json.loads(resp.read().decode("utf-8"))
    except urllib.error.HTTPError as e:
        err_msg = e.read().decode("utf-8", errors="replace")
        raise RuntimeError(f"HTTP {e.code} en {url}: {err_msg}") from e


def upload_asset(upload_url_template, token, file_path, name):
    upload_url = upload_url_template.split("{")[0] + f"?name={name}"
    mime = mimetypes.guess_type(file_path)[0] or "application/vnd.android.package-archive"

    with open(file_path, "rb") as f:
        file_bytes = f.read()

    print(f"Subiendo binario {name} ({len(file_bytes)} bytes) a GitHub...")
    headers = {
        "Authorization": f"token {token}",
        "User-Agent": "Antigravity-Release-Publisher",
        "Accept": "application/vnd.github.v3+json",
        "Content-Type": mime,
    }
    req = urllib.request.Request(upload_url, headers=headers, data=file_bytes, method="POST")
    try:
        with urllib.request.urlopen(req) as resp:
            return json.loads(resp.read().decode("utf-8"))
    except urllib.error.HTTPError as e:
        err_msg = e.read().decode("utf-8", errors="replace")
        raise RuntimeError(f"Error subiendo asset: {err_msg}") from e


def create_release(tag, title, body, apk_path=None):
    token = load_token()
    url = f"https://api.github.com/repos/{REPO}/releases"

    payload = {
        "tag_name": tag,
        "target_commitish": "main",
        "name": title,
        "body": body,
        "draft": False,
        "prerelease": False,
    }

    print(f"Creando Release {tag} en {REPO}...")
    release = api_request(url, token, data=payload, method="POST")
    print(f"Release creada: {release.get('html_url')}")

    if apk_path and os.path.exists(apk_path):
        upload_url = release.get("upload_url")
        asset_name = f"MiCoche-{tag}.apk"
        upload_asset(upload_url, token, apk_path, asset_name)
        print(f"APK {asset_name} subida con éxito a la Release.")

    return release


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description="Publicar release en GitHub con APK")
    parser.add_argument("--tag", default="v1.1.0", help="Etiqueta de versión (ej. v1.1.0)")
    parser.add_argument("--title", default="MiCoche v1.1.0", help="Título del lanzamiento")
    parser.add_argument("--apk", help="Ruta al archivo APK compilado")
    parser.add_argument("--body", help="Texto de notas y changelog de la versión")
    args = parser.parse_args()

    default_body = """### Novedades en MiCoche v1.1.0:
- Icono renovado: Incorpora el icono táctico original de la versión PWA.
- Sistema de actualización inteligente: Comprobación y descarga directa del instalador desde la propia aplicación.
- Funcionalidades tácticas nativas: Sensor Bluetooth para auto-aparcamiento en segundo plano y notificaciones inteligentes.
- Rendimiento y estabilidad: Optimizaciones en la brújula táctica y soporte para modo diurno predeterminado.
"""

    body = args.body or default_body
    create_release(args.tag, args.title, body, args.apk)
