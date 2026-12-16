import os
import sys
import json
import urllib.request
import urllib.error

token_path = os.path.expanduser('~/.config/github-sync/token')
token = open(token_path, 'r', encoding='utf-8').read().strip()

repo = 'fexpositog-lab/Micoche'
tag = 'v1.4.8'
release_name = 'v1.4.8 - Respaldo GPS si BT móvil está apagado, interruptor Sin-BT en panel principal y pie de versión'
release_body = """## MiCoche v1.4.8

### Correcciones y Mejoras
- **Respaldo GPS cuando el Bluetooth del móvil está apagado:** Aunque Auto-BT esté configurado en MiCoche, si el adaptador Bluetooth del teléfono está apagado, el monitor GPS en segundo plano (`ParkingMonitorService`) y `checkVehicleDeparture` permanecen activos para liberar la plaza al circular (`>= 20 km/h`). Al encender/apagar el Bluetooth del móvil, la app alterna el control automáticamente en tiempo real.
- **Protección anti-solapamiento BT / Sin-BT:** Añadido periodo de gracia de `30 s` tras desconectar Bluetooth para evitar notificaciones duplicadas de `NoBtAutoParkService` mientras se refina el GPS.
- **Interruptor "Auto-aparcar sin Bluetooth" en panel principal:** Movido fuera del modal Auto-BT a una fila compacta justo debajo de `Auto-BT` e `Historial`.
- **Pie de versión actualizado:** `#info-footer-version` ahora muestra la versión real instalada dinámicamente (`MiCoche v1.4.8`).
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
