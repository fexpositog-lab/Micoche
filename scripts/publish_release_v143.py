import os
import sys
import json
import urllib.request
import urllib.error

token_path = os.path.expanduser('~/.config/github-sync/token')
token = open(token_path, 'r', encoding='utf-8').read().strip()

repo = 'fexpositog-lab/Micoche'
tag = 'v1.4.3'
release_name = 'v1.4.3 - Contraste diurno del banner de actualización y verificación E2E'
release_body = """## MiCoche v1.4.3

### Correcciones
- Modo Diurno en banner y permisos: Corrige el contraste de `#update-available-banner` y `#modal-permissions` en modo diurno (`body.theme-light`) para que el texto sea perfectamente legible sobre fondo claro.
- Sincronización nativa/WebView: Asegura que si el servicio en segundo plano libera el aparcamiento, al reabrir la app no se restaure desde `localStorage`.
- Incluye todas las mejoras de Bluetooth (Verde `BT-Conectado`, Naranja `BT-Desconectado`, Rojo `BT-Desactivado`, `BootReceiver`, captura paralela GPS+Red y chequeo de respaldo cada 15s).
"""

headers = {
    'User-Agent': 'MiCoche-Deployer',
    'Authorization': f'token {token}',
    'Accept': 'application/vnd.github.v3+json',
    'Content-Type': 'application/json'
}

print(f"=== Creando Release {tag} en {repo} ===")
create_url = f"https://api.github.com/repos/{repo}/releases"
payload = {
    "tag_name": tag,
    "target_commitish": "main",
    "name": release_name,
    "body": release_body,
    "draft": False,
    "prerelease": False
}

try:
    req = urllib.request.Request(create_url, data=json.dumps(payload).encode('utf-8'), headers=headers, method='POST')
    res = urllib.request.urlopen(req)
    release = json.loads(res.read().decode('utf-8'))
    print(f"Release creado con éxito: {release['html_url']}")
except urllib.error.HTTPError as e:
    if e.code == 422:
        req = urllib.request.Request(f"https://api.github.com/repos/{repo}/releases/tags/{tag}", headers=headers)
        release = json.loads(urllib.request.urlopen(req).read().decode('utf-8'))
    else:
        print("Error al crear release:", e.read().decode('utf-8'))
        sys.exit(1)

for asset in release.get('assets', []):
    if asset['name'] == 'MiCoche.apk':
        del_req = urllib.request.Request(asset['url'], headers=headers, method='DELETE')
        urllib.request.urlopen(del_req)

apk_path = '/home/fexpositog/proyecto-web/micoche-app/android/app/build/outputs/apk/debug/app-debug.apk'
with open(apk_path, 'rb') as f:
    apk_data = f.read()

apk_size = len(apk_data)
upload_url = release['upload_url'].split('{')[0] + "?name=MiCoche.apk"
up_headers = {
    'User-Agent': 'MiCoche-Deployer',
    'Authorization': f'token {token}',
    'Accept': 'application/vnd.github.v3+json',
    'Content-Type': 'application/vnd.android.package-archive',
    'Content-Length': str(apk_size)
}
asset_res = json.loads(urllib.request.urlopen(urllib.request.Request(upload_url, data=apk_data, headers=up_headers, method='POST')).read().decode('utf-8'))
print(f"Release: {release['html_url']}")
print(f"Descarga APK: {asset_res['browser_download_url']}")
