import os
import sys
import json
import urllib.request
import urllib.error

token_path = os.path.expanduser('~/.config/github-sync/token')
token = open(token_path, 'r', encoding='utf-8').read().strip()

repo = 'fexpositog-lab/Micoche'
tag = 'v1.5.1'
release_name = 'v1.5.1 - Nuevos iconos de Persona y Coche en el mapa + README con capturas AR'
release_body = """## MiCoche v1.5.1

### Novedades
- **Nuevos iconos en el mapa:**
  - Ubicación de la persona representada con **icono azul de persona (silueta)** en lugar del punto azul.
  - Ubicación del coche representada con **icono verde de coche** en lugar del pin genérico.
- **Documentación README.md:** Añadido `README.md` con botón de descarga directa, badges de GitHub y galería de capturas destacando las vistas de **Realidad Aumentada (AR)**, brújula táctica y mapa en vivo.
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

apk_path = '/home/fexpositog/proyecto-web/micoche-app/android/app/build/outputs/apk/release/app-release.apk'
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
