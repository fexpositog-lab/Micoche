<div align="center">

<img src="icons/icon-192.png" alt="MiCoche" width="84" height="84" />

# MiCoche

### Encuentra tu coche aparcado con mapa en vivo, brújula táctica, **Realidad Aumentada (AR)** y detección automática.

Guarda tu plaza manualmente en 1 toque o de forma automática mediante **Bluetooth del coche** o **detección sin Bluetooth (Conducir → Parar)**, controla el **parquímetro** con alertas de retorno a pie y vuelve hasta tu vehículo con **mapa offline**, **brújula de precisión** o **Realidad Aumentada (AR)** sobre la cámara real.

<br/>

<a href="https://github.com/fexpositog-lab/Micoche/releases/latest/download/MiCoche.apk">
  <img src="assets/btn-download-android.svg" alt="Descargar MiCoche APK para Android" width="340" />
</a>

<br/>

<a href="https://github.com/fexpositog-lab/Micoche">
  <img src="assets/btn-star.svg" alt="¿Te gusta? Deja una estrella en GitHub" width="210" />
</a>

<br/>

Android 10+ &nbsp;·&nbsp; Realidad Aumentada (AR) &nbsp;·&nbsp; Auto-Bluetooth &amp; Sin-BT &nbsp;·&nbsp; Sin root

<a href="#capturas">Capturas</a> &nbsp;·&nbsp; <a href="#caracteristicas">Características</a> &nbsp;·&nbsp; <a href="#instalacion">Instalación APK</a> &nbsp;·&nbsp; <a href="#privacidad">Privacidad</a> &nbsp;·&nbsp; <a href="https://github.com/fexpositog-lab/Micoche/releases">Versiones</a>

<br/>

<a href="https://github.com/fexpositog-lab/Micoche/stargazers">
  <img src="https://img.shields.io/github/stars/fexpositog-lab/Micoche?style=flat&logo=github&label=Star&color=FFD60A&labelColor=1F2937" alt="GitHub Stars" />
</a>
<a href="https://github.com/fexpositog-lab/Micoche/releases">
  <img src="https://img.shields.io/github/downloads/fexpositog-lab/Micoche/total?style=flat&label=downloads&color=22C55E&labelColor=1F2937" alt="Total Downloads" />
</a>
<a href="https://github.com/fexpositog-lab/Micoche/releases/latest">
  <img src="https://img.shields.io/github/v/release/fexpositog-lab/Micoche?style=flat&label=version&color=FB923C&labelColor=1F2937" alt="Latest Release" />
</a>
<img src="https://img.shields.io/badge/Android-10%2B-3DDC84?style=flat&logo=android&logoColor=white&labelColor=1F2937" alt="Android 10+" />
<img src="https://img.shields.io/badge/Navegación-Realidad_Aumentada_(AR)-F59E0B?style=flat&labelColor=1F2937" alt="Realidad Aumentada AR" />
<img src="https://img.shields.io/badge/Privacidad-Almacenamiento_Local-64748B?style=flat&labelColor=1F2937" alt="Privacidad Local" />

</div>

---

<a id="capturas"></a>
## Capturas de pantalla

<div align="center">

| Mapa en vivo y telemetría | Realidad Aumentada (AR) · Guía direccional | Brújula táctica de precisión |
| :---: | :---: | :---: |
| <img src="assets/screenshots/01-mapa-telemetria.jpg" alt="Mapa en vivo y telemetría al vehículo" width="240" /> | <img src="assets/screenshots/02-ar-guia-camara.jpg" alt="Realidad Aumentada (AR) guía direccional en cámara" width="240" /> | <img src="assets/screenshots/03-brujula-tactica.jpg" alt="Brújula táctica de precisión" width="240" /> |

| Realidad Aumentada (AR) · Marcador del coche | Actualizaciones, Compartir APP y Enviar Log | |
| :---: | :---: | :---: |
| <img src="assets/screenshots/04-ar-marcador-coche.jpg" alt="Realidad Aumentada (AR) marcador flotante sobre el vehículo" width="240" /> | <img src="assets/screenshots/05-actualizaciones-log.jpg" alt="Actualizaciones, Compartir APP y Enviar Log" width="240" /> | |

</div>

---

<a id="instalacion"></a>
## Instalación en Android (APK)

1. Pulsa el botón **Descargar MiCoche APK** de arriba (o ve a la [última release](https://github.com/fexpositog-lab/Micoche/releases/latest)).
2. Abre el archivo `MiCoche.apk` descargado desde tu navegador o gestor de archivos.
3. Si Android lo solicita, activa *Permitir instalar aplicaciones de fuentes desconocidas* para tu navegador.
4. La app incluye un **comprobador automático de actualizaciones** en *Actualizaciones* y botón **Compartir APP** para enviársela a cualquier contacto por WhatsApp o Telegram.

---

<a id="caracteristicas"></a>
## Características principales

### Realidad Aumentada (AR), Brújula y Mapa
- **Realidad Aumentada (AR) en cámara real:** Proyecta en pantalla el marcador flotante **TU COCHE** con la distancia exacta en metros y flechas de guía direccional (*"GIRA A LA DERECHA → 31°"*) usando la cámara y el magnetómetro del dispositivo.
- **Brújula táctica de precisión:** Activación automática al acercarte a menos de `30 m` del vehículo para localizarlo rápidamente entre calles o parkings.
- **Mapa interactivo con iconos diferenciados:** Ubicación de la persona en azul, ubicación del coche en verde, línea de ruta directa, modo diurno/nocturno y caché offline de teselas alrededor de tu plaza.

### Aparcamiento y Liberación Automática
- **Auto-BT inteligente (`CarBluetoothService`):** Vincula el manos libres de tu coche; guarda la ubicación al apagar el motor (captura paralela GPS + Red para funcionar incluso entrando bajo techo) y libera la plaza al reconectar.
- **Modo opcional Sin Bluetooth (`NoBtAutoParkService`):** Detecta paradas tras conducir (`>= 20 km/h` → parar) y muestra una notificación de 1 toque (*"¿Has aparcado aquí?"*) con validación de proximidad, evitando pisar tu plaza si vas en transporte público.
- **Respaldo GPS en segundo plano (`ParkingMonitorService`):** Si conduces sin Bluetooth conectado, libera automáticamente la plaza al salir de la zona (`300 m`) circulando a `>= 20 km/h`, bloqueando falsos positivos en tranvía o tren a larga distancia.

### Control, Parquímetro y Diagnóstico
- **Detalles de parking subterráneo:** Selector de planta (`S3`–`3+`), número de plaza, nota de voz/texto y foto de referencia.
- **Parquímetro y retorno inteligente:** Temporizador con avisos previos y cálculo del tiempo de regreso a pie según tu distancia actual.
- **Compartir APP y Enviar Log:** Envía el `.apk` directamente o genera un registro de diagnóstico de los últimos 15 días (con coordenadas ocultas) listo para adjuntar en Gmail.

---

<a id="privacidad"></a>
## Privacidad y almacenamiento local

- **Datos 100% locales:** Tu ubicación, historial de plazas y fotografías se guardan exclusivamente en tu dispositivo (`localStorage` / `IndexedDB` / `CapacitorStorage`), sin servidores externos ni cuentas obligatorias.
- **Logs sin coordenadas exactas:** El archivo de diagnóstico (`Enviar Log`) enmascara la latitud y longitud reales, registrando únicamente distancias, velocidades y precisiones.

---

## Autor y soporte

Desarrollado por **Paco Expósito**.

Si te resulta útil **MiCoche** y quieres apoyar su desarrollo continuo:
[Invitar a un café en Ko-fi](https://ko-fi.com/fexpositog)
