import os
import sys
import json
import urllib.request
import urllib.error

token_path = os.path.expanduser('~/.config/github-sync/token')
token = open(token_path, 'r', encoding='utf-8').read().strip()

repo = 'fexpositog-lab/Micoche'
tag = 'v1.4.4'
release_name = 'v1.4.4 - Corrección tranvía, Auto-aparcar sin Bluetooth y Botón Atrás'
release_body = """## MiCoche v1.4.4

### Novedades y Correcciones
- **Anti-falso positivo en tranvía/transporte público:** La liberación automática por velocidad (`>= 20 km/h`) solo se activa dentro de la zona de salida (`<= 200 m` del coche) o si previamente te acercaste al vehículo (`<= 25 m`). Viajar en tranvía, bus o tren a kilómetros de tu coche ya no libera la plaza.
- **Modo opcional Auto-aparcar sin Bluetooth (Conducir → Parar):** Activable desde el botón Auto-BT. Detecta paradas tras conducir (o pérdida de GPS al entrar bajo techo tras aparcar) y lanza una notificación de 1 toque (*"¿Has aparcado aquí? [Guardar plaza]"*) con la coordenada exterior antes de entrar a techo, sin pisar tu plaza si ibas en transporte público.
- **Botón Atrás de Android:** Cierra modales abiertos y minimiza la app limpiamente (`moveTaskToBack`) manteniendo todos los servicios en segundo plano activos al 100%.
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
