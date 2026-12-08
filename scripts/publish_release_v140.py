import os
import sys
import json
import urllib.request
import urllib.error

token_path = os.path.expanduser('~/.config/github-sync/token')
token = open(token_path, 'r', encoding='utf-8').read().strip()

repo = 'fexpositog-lab/Micoche'
tag = 'v1.4.0'
release_name = 'v1.4.0 - Servicio nativo en segundo plano, Bluetooth instantáneo, Actualizaciones Pasos 1-6 y Compartir APK'
release_body = """## MiCoche v1.4.0

### Correcciones y novedades principales
- Bluetooth instantáneo y fiable: Reparado el error en notificaciones nativas, añadida escucha inmediata de perfiles manos libres/audio (Headset/A2DP) y buffer de ubicación con refinamiento al iniciar paso humano.
- Servicio nativo de supervisión en segundo plano (Solución 2): Activo únicamente mientras hay un aparcamiento guardado, liberando la plaza automáticamente al circular a >= 20 km/h incluso con la app cerrada o pantalla apagada.
- Asistente de permisos al instalar o actualizar: Comprueba y solicita todos los permisos faltantes (incluyendo Ubicación en segundo plano "Permitir siempre", Bluetooth, Micrófono, Cámara y Notificaciones).
- Sistema de actualización silencioso y sin esperas (Pasos 1-6): Búsqueda en segundo plano sin ruido cuando estás al día, banner amable con Actualizar/Cerrar cuando hay novedad y conservación intacta de tus datos.
- Compartir MiCoche: Nueva tarjeta para enviar directamente el APK más reciente desde la caché por WhatsApp, Telegram u otras apps.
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
