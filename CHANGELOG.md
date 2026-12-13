# Changelog

Todas las versiones notables de este proyecto. Formato basado en
[Keep a Changelog](https://keepachangelog.com/es-ES/1.1.0/) y
[Versionado Semántico](https://semver.org/lang/es/).

## [0.3.0] - 2026-12-13

Fase 2.5: definiciones del diccionario.

### Agregado

- **Definiciones automáticas**: al dar vuelta una tarjeta, el Kindle busca la
  palabra con el mismo binario `sdcv` que usa KOReader, así que la definición
  es idéntica a la que ves al tocar una palabra en el lector.
- **`toolbox/diccionario.lua`**: envoltorio de `sdcv` con `--json-output`,
  conversión de HTML a texto plano y caché en `toolbox/definiciones.json`.
- **`GET /api/definir?palabra=...`**: endpoint nuevo de la API, documentado
  en [`docs/API.md`](docs/API.md). Devuelve `503` si no hay diccionarios.
- **`/api/mazo` adjunta definiciones cacheadas** sin lanzar `sdcv` nunca:
  buscar es caro y bloquearía la interfaz.
- La app web muestra la definición y el nombre del diccionario en el dorso,
  y pide la definición de a una tarjeta al darla vuelta.
- **Vaciar caché de definiciones** desde el panel del Kindle.

### Notas

- La primera consulta de cada palabra bloquea la interfaz del Kindle entre
  100 ms y 2 s. Se mitiga con caché y pidiendo de a una.
- Los fallos también se cachean, para no reintentar en cada vuelta.
- La búsqueda exacta va primero; si falla, un único intento aproximado
  (plurales, conjugaciones).

## [0.2.0] - 2026-12-13

Fase 2: transporte. Primera herramienta con red.

### Agregado

- **Flashcards (vocabulario)**: sirve las palabras guardadas por el
  Vocabulary Builder de KOReader a un navegador de celular, como tarjetas
  de repaso con vuelta de tarjeta y marcado "la sabía / no la sabía".
- **Servidor HTTP** (`toolbox/servidor.lua`) montado sobre
  `ui/message/simpletcpserver` de KOReader: atiende sin bloquear la
  interfaz, con PIN de 6 dígitos.
- Apertura automática del puerto en `iptables` en Kindle, y cierre al
  detener el servidor.
- **API JSON** documentada en [`docs/API.md`](docs/API.md):
  `/api/estado`, `/api/mazo`, `GET|POST /api/progreso`.
- **App web** (`toolbox/web/index.html`) sin dependencias: funciona en
  cualquier navegador, guarda el PIN y permite filtrar por vencidas.
- Lectura de solo lectura de `vocabulary_builder.sqlite3`.
- Progreso de repaso propio en `toolbox/progreso.json`.
- Código QR de la dirección para escanear desde el celular.
- El servidor se detiene solo en `onSuspend`, `onEnterStandby` y `onExit`.

### Notas

- No se escribe en la base de vocabulario de KOReader. Es deliberado.
- El servidor no sobrevive a la suspensión del equipo.

## [0.1.0] - 2026-12-13

Primera versión instalable. Fase 0 + 1: todo local, sin red.

### Agregado

- Estructura de plugin `toolbox.koplugin` con menú en **Herramientas → Toolbox**.
- Registro automático de herramientas: cada `.lua` en `toolbox/herramientas/`
  se descubre sola, se valida y se ordena por `orden`.
- Herramienta **Reloj**: pantalla completa, refresco parcial cada minuto.
- Herramienta **Notas**: crear, leer y borrar notas en texto plano.
- Herramienta **Sistema**: modelo, pantalla, batería, almacenamiento,
  memoria y dirección IP.
- Panel **Acerca de** con rutas y capacidades detectadas del dispositivo.
- `Almacen`: rutas portables y archivos, sin `/mnt/us` hardcodeado.
- Scripts de empaquetado (`build.sh`, `build.ps1`).
- Integración continua con `luacheck`.

### Notas

- Probado solamente en Kindle Basic 2024 (11.ª gen). El resto de los
  dispositivos usa las mismas APIs abstractas de KOReader, pero falta
  confirmación en hardware.
- El reloj se apaga si el dispositivo se suspende. Es intencional.
