import os
import sys
import json
import urllib.request
import urllib.error

token_path = os.path.expanduser('~/.config/github-sync/token')
token = open(token_path, 'r', encoding='utf-8').read().strip()

repo = 'fexpositog-lab/Micoche'
tag = 'v1.4.1'
release_name = 'v1.4.1 - Estados reales Bluetooth (Verde/Naranja/Rojo), BootReceiver y captura garantizada bajo techo'
release_body = """## MiCoche v1.4.1

### Correcciones y novedades
- Estados reales del botón Bluetooth: Verde (`BT-Conectado`) cuando está enlazado al manos libres, Naranja (`BT-Desconectado`) cuando está en espera escuchando y Rojo (`BT-Desactivado`) cuando está apagado.
- Aparcamiento automático bajo techo / tras entrar en nave: Escucha en paralelo GPS y Red al desconectar, más buffer en ruta persistente y chequeo Bluetooth de respaldo cada 15 segundos.
- Arranque automático al abrir la app o reiniciar el móvil (`BootReceiver`).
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
        print(f"El release {tag} ya existe, obteniendo detalles...")
        req = urllib.request.Request(f"https://api.github.com/repos/{repo}/releases/tags/{tag}", headers=headers)
        release = json.loads(urllib.request.urlopen(req).read().decode('utf-8'))
    else:
        print("Error al crear release:", e.read().decode('utf-8'))
        sys.exit(1)

for asset in release.get('assets', []):
    if asset['name'] == 'MiCoche.apk':
        print(f"Eliminando asset existente MiCoche.apk (ID {asset['id']})...")
        del_req = urllib.request.Request(asset['url'], headers=headers, method='DELETE')
        urllib.request.urlopen(del_req)

apk_path = '/home/fexpositog/proyecto-web/micoche-app/android/app/build/outputs/apk/debug/app-debug.apk'
with open(apk_path, 'rb') as f:
    apk_data = f.read()

apk_size = len(apk_data)
print(f"Subiendo MiCoche.apk ({apk_size} bytes, {apk_size / (1024*1024):.2f} MB)...")

upload_url_base = release['upload_url'].split('{')[0]
upload_url = f"{upload_url_base}?name=MiCoche.apk"

up_headers = {
    'User-Agent': 'MiCoche-Deployer',
    'Authorization': f'token {token}',
    'Accept': 'application/vnd.github.v3+json',
    'Content-Type': 'application/vnd.android.package-archive',
    'Content-Length': str(apk_size)
}

up_req = urllib.request.Request(upload_url, data=apk_data, headers=up_headers, method='POST')
asset_res = json.loads(urllib.request.urlopen(up_req).read().decode('utf-8'))

print("\n==========================================")
print(" DESPLIEGUE FINALIZADO CON ÉXITO")
print("==========================================")
print(f"Release: {release['html_url']}")
print(f"Descarga APK: {asset_res['browser_download_url']}")
