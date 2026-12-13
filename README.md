# Toolbox para KOReader

Caja de herramientas para lectores con **KOReader**. La idea es que el
e-reader deje de ser solo un lector y pase a ser también una pequeña
navaja suiza: reloj, notas, panel del sistema, y lo que venga.

Está pensado para funcionar en **cualquier dispositivo que corra KOReader**
(Kindle, Kobo, PocketBook, Android…), no solo en el modelo de quien lo escribió.

> **Estado: plugin 0.4.0 + app 0.5.0.** Tres herramientas locales y la primera
> con red: un servidor HTTP que sirve tu vocabulario al celular como tarjetas
> de repaso, con la definición del diccionario en el dorso y el resultado del
> repaso escrito de vuelta en la base de KOReader. La app Android hace lo mismo
> sin navegador, contra la misma API.
>
> Probado en un solo modelo (Kindle Basic 2024). Si lo probás en otro lector,
> contá cómo fue en *Issues*.

---

## Requisitos

- Un lector con **KOReader** instalado y funcionando.
  En Kindle eso implica jailbreak + KUAL, pero eso es requisito de KOReader,
  no de este plugin: si KOReader corre, el plugin corre.
- Nada más. Es Lua puro, sin binarios compilados.
- Para la app: un teléfono **Android 8.0 (API 26) o superior**. No hace falta
  Android Studio para usarla, solo para compilarla.

---

## Instalación

### Opción A — desde el zip (recomendada)

1. Descargá el último `toolbox-X.Y.Z.zip` de
   [**Releases**](https://github.com/antuanetho/kindle-toolbox/releases/latest)
   (o generálo con `scripts/build.sh` / `scripts/build.ps1`).
2. Descomprimilo dentro de la carpeta `plugins/` de KOReader.
3. Tiene que quedar así:

```
koreader/
└── plugins/
    └── toolbox.koplugin/
        ├── _meta.lua
        ├── main.lua
        └── toolbox/
```

4. Reiniciá KOReader.

### Opción B — desde el código

```sh
git clone https://github.com/antuanetho/kindle-toolbox.git
cp -r kindle-toolbox/plugins/toolbox.koplugin /ruta/a/koreader/plugins/
```

En un Kindle la ruta es `/mnt/us/koreader/plugins/`.

### Comprobar que cargó

Menú de KOReader → **Herramientas** (o *More tools*) → **Toolbox**.

Si no aparece, revisá `/mnt/us/koreader/crash.log` y `koreader.log`.

---

## Qué trae

| Herramienta | Qué hace | Qué demuestra |
|---|---|---|
| **Reloj** | Hora gigante a pantalla completa | Widget propio, refresco e-ink controlado |
| **Notas** | Crear, leer y borrar notas `.txt` | Listas, entrada de texto, persistencia |
| **Sistema** | Modelo, pantalla, batería, disco, memoria, IP | Shell en subproceso sin congelar la UI |
| **Flashcards** | Sirve tu vocabulario al celular, con definiciones | Servidor sin bloquear, SQLite, `sdcv`, API JSON |

Más **Acerca de Toolbox**, que muestra versión, rutas y qué hardware detecta.

---

## Flashcards desde el celular

Esta es la herramienta que justifica todo lo demás.

1. En el Kindle: **Herramientas → Toolbox → Flashcards (vocabulario)**.
2. KOReader prende el WiFi si hace falta y muestra una dirección y un PIN:
   `http://192.168.1.42:8899/?pin=482913`
3. Abrí esa dirección en el navegador del celular (o tocá **Código QR** y
   escanealo). Tiene que estar en la misma red WiFi.
4. Repasá: tocás la tarjeta para darla vuelta y marcás **La sabía** o
   **No la sabía**.

Las palabras salen del plugin **Vocabulary Builder** de KOReader: son las
que guardaste al buscar en el diccionario. No hay que exportar nada.

La **definición** la saca del diccionario del propio KOReader: al dar vuelta
una tarjeta, el Kindle consulta con el mismo binario `sdcv` que usa el lector
al tocar una palabra, así que ves exactamente lo mismo que en el libro. La
primera consulta de cada palabra tarda un instante (se nota en el Kindle, no
en el celular); después queda cacheada en `toolbox/definiciones.json`.

**El repaso vuelve al Kindle.** Cuando marcás una tarjeta en el celular,
Toolbox escribe el resultado en la base del Vocabulary Builder: se actualizan
`review_count`, `streak_count`, `review_time` y `due_time`, con el mismo
algoritmo de intervalos que usa KOReader. El lector y el celular dejan de ser
dos historiales paralelos: son el mismo.

### Qué toca y qué no

Un `UPDATE` de cuatro columnas numéricas de una fila que ya existe. Nunca
`INSERT`, nunca `DELETE`, nunca cambios de esquema. La palabra, el libro, los
contextos y el filtro de libros no se tocan.

### Las tres guardas

1. **Respaldo previo.** Antes de escribir se guarda una copia consistente en
   `toolbox/respaldos/` (uno por día, se conservan 5). Si no se puede
   respaldar, **no se escribe**.
2. **Versión de esquema.** Si `PRAGMA user_version` no es la que conocemos,
   no se escribe: preferimos no adivinar columnas.
3. **Concurrencia.** Si el diálogo del Vocabulary Builder está abierto, no se
   escribe. KOReader acumula los cambios en memoria y los vuelca al cerrarlo;
   escribir en ese momento es pedir que nos pise.

Se puede apagar desde el panel del Kindle (**Activar/desactivar escritura**).
También hay que saber una cosa del diseño: si repasás en el Kindle **con el
Vocabulary Builder abierto** y en paralelo respondés en el celular, al cerrar
ese diálogo el lector puede sobrescribir lo que hiciste en el celular. No hay
forma limpia de evitarlo sin que sea KOReader el que escriba; la guarda 3
reduce la ventana, no la elimina.

### Restaurar un respaldo

```sh
# en el lector, con KOReader CERRADO
cd koreader/settings       # o donde esté tu carpeta de ajustes
cp toolbox/respaldos/vocabulary_builder-2026-12-13-193000.sqlite3 vocabulary_builder.sqlite3
```

El progreso propio (lo que Toolbox registró por su cuenta) queda en
`toolbox/progreso.json`, aparte, como registro de auditoría.

La API está documentada en [`docs/API.md`](docs/API.md). La consumen la web y
la app Android.

---

## La app Android

La web funciona en cualquier celular con navegador. La app nativa hace
exactamente lo mismo —elegir mazo, dar vuelta, leer la definición, responder—
sin navegador, con el mismo diseño y el mismo comportamiento.

### Instalar

1. Descargá `toolbox-app-0.5.0.apk` desde
   [**Releases**](https://github.com/antuanetho/kindle-toolbox/releases).
2. Abrila en el teléfono y aceptá instalar desde esa fuente.
3. O por USB, con `adb`:

   ```sh
   adb install toolbox-app-0.5.0.apk
   ```

El APK es de **depuración**, firmado con la clave de depuración de Android:
sirve para instalar y usar, no para publicar en Google Play. Si más adelante
firmás un release con una clave propia, Android va a pedir desinstalar esta
versión primero.

### Primer uso

1. En el Kindle: **Herramientas → Toolbox → Flashcards**.
2. En la app, escribí la dirección y el PIN que muestra esa pantalla:
   - Dirección: `192.168.1.42:8899`
   - PIN: los 6 dígitos
3. También podés pegar la dirección completa
   (`http://192.168.1.42:8899/?pin=482913`): la app separa el PIN sola.
4. La dirección y el PIN quedan guardados; la próxima vez entra directo.

**Cambiar de Kindle** pide el PIN de nuevo. Si el lector reinicia el servidor,
el PIN cambia: la app te lo vuelve a pedir en el primer pedido.

### Qué hace igual que la web

- Mezcla el mazo en cada ronda.
- Filtro **Solo las que tocan hoy**.
- La definición se pide **al dar vuelta** cada tarjeta, nunca antes.
- Las respuestas se mandan sin bloquear: se pasa a la siguiente tarjeta al
  instante y, si alguna no llegó al Vocabulary Builder, al final se avisa
  cuántas fueron.
- El botón **atrás** durante una ronda vuelve al inicio.

La única diferencia es la dirección: el navegador la saca de la URL y una app
nativa no tiene de dónde sacarla.

### Compilar

Requiere JDK 17 o superior y el SDK de Android con la plataforma **37.1**. El
wrapper de Gradle está incluido, así que no hace falta instalar Gradle.

```sh
cd android
./gradlew :app:assembleDebug        # Windows: .\gradlew.bat
./gradlew :app:testDebugUnitTest    # 15 pruebas de direcciones y JSON
./gradlew :app:lintDebug
```

El APK queda en `android/app/build/outputs/apk/debug/app-debug.apk`.

`android/local.properties` (con `sdk.dir`) no se versiona: lo genera Android
Studio al abrir el proyecto, o lo escribís a mano. Si no tenés Android Studio,
el SDK se puede bajar con las *command-line tools* de Google y apuntar
`ANDROID_HOME` a esa carpeta.

Detalles que no se ven a simple vista:

- **Compose + Material 3**, sin OkHttp ni librerías de JSON: `HttpURLConnection`
  y `org.json`, los dos que ya trae Android.
- El PIN viaja en el header `X-Pin`, no en la URL.
- El giro de la tarjeta es un `graphicsLayer` con `rotationY`; a los 90° se
  cambia de cara, cuando está de canto.
- El tema claro y los colores son los mismos de `toolbox/web/index.html`.

### Firma

`./gradlew :app:assembleRelease` genera un APK **sin firmar**. Para firmarlo:

```sh
keytool -genkeypair -keystore toolbox.jks -alias toolbox \
        -keyalg RSA -keysize 2048 -validity 10000
apksigner sign --ks toolbox.jks --out toolbox-app-0.5.0.apk \
        android/app/build/outputs/apk/release/app-release-unsigned.apk
```

Guardá `toolbox.jks` fuera del repositorio y no lo pierdas: sin esa clave no
se pueden publicar actualizaciones (Android rechaza una firma distinta).

---

## Cómo agregar una herramienta

Esta es la parte importante: **no hay que tocar `main.lua`**.

1. Copiá `toolbox/herramientas/_plantilla.lua.txt` a
   `toolbox/herramientas/mi_cosa.lua`.
2. Reiniciá KOReader. Ya está en el menú.

### El contrato

Un archivo `.lua` dentro de `toolbox/herramientas/` es una herramienta si
devuelve una tabla con esto:

```lua
return {
    -- Obligatorios
    id     = "mi_cosa",              -- único, sin espacios
    nombre = _("Mi cosa"),           -- texto del menú
    abrir  = function(ctx) end,      -- se ejecuta al tocarla

    -- Opcionales
    orden       = 100,                       -- menor = más arriba
    descripcion = _("Qué hace."),
    disponible  = function(ctx) return true end,  -- false = se oculta
}
```

`ctx` es la instancia del plugin: desde ahí tenés `ctx.ui`, `ctx.raiz`
y lo que le agregues a `main.lua`.

Si un archivo no cumple el contrato, o explota al cargarse, se ignora con
un aviso en el log. **Una herramienta rota no rompe el resto.**

### Utilidades disponibles

```lua
local Almacen = require("toolbox.almacen")  -- rutas y archivos portables
local UI      = require("toolbox.ui")       -- avisos y confirmaciones
```

- `Almacen.raiz()` → carpeta de datos del plugin
- `Almacen.ruta("notas", "x.txt")` → ruta armada
- `Almacen.escribir / leer / listar / borrar`
- `UI.aviso(texto)`, `UI.error(texto)`, `UI.confirmar(texto, callback)`

---

## Reglas de portabilidad

Si respetás estas cuatro, funciona en cualquier lector:

| ❌ No | ✅ Sí |
|---|---|
| `/mnt/us/...` | `DataStorage:getSettingsDir()` vía `Almacen` |
| Tamaños en píxeles fijos | `Screen:getWidth()`, `Screen:scaleBySize(n)` |
| `if modelo == "Kindle"` | `Device:hasFrontlight()`, `Device:hasKeys()`… |
| Colores | `Blitbuffer.COLOR_BLACK / WHITE / GRAY_*` |

Regla de oro: **detectar capacidades, no modelos**.

Y dos trampas de KOReader:

- **Nada de comandos lentos con `os.execute`**: congela la interfaz. Usá
  `Trapper:dismissableRunInSubprocess(función, "texto…", true)`. Los comandos
  instantáneos (`iptables`) sí pueden ir directo.
- **Nunca envuelvas en `pcall` una herramienta que use `Trapper`**: `Trapper`
  hace `coroutine.yield()` y el `pcall` rompe el yield.

---

## Desarrollo

### Probar sin el lector

KOReader trae `kodev`, que levanta un emulador de escritorio:

```sh
git clone https://github.com/koreader/koreader.git
cd koreader
ln -s /ruta/a/kindle-toolbox/plugins/toolbox.koplugin plugins/toolbox.koplugin
./kodev run
```

Funciona en Linux y macOS. En Windows, usá WSL2.

### Revisar estilo

```sh
luacheck plugins/
```

Es lo mismo que corre la integración continua en cada push.

### Empaquetar

```sh
./scripts/build.sh          # Linux / macOS / Git Bash (necesita zip)
pwsh -File scripts/build.ps1  # Windows
```

Genera `dist/toolbox-<versión>.zip`.

---

## Limitaciones conocidas

- **El servidor se apaga si el Kindle se suspende.** Es a propósito: preferimos
  eso a que te encuentres el puerto abierto por olvido. Si necesitás sesiones
  largas, subí el tiempo de autosuspensión en KOReader antes de empezar.
- **El PIN es de 6 dígitos y va en la URL.** No es HTTPS: cualquiera en tu
  red que vea el tráfico podría leerlo. Por eso el servidor solo escucha
  cuando vos lo encendés, y solo en tu red local.
- **El reloj se apaga si el dispositivo se suspende.** Igual que arriba.
- **Las notas son de una línea.** `InputDialog` en KOReader es de una línea;
  un editor multilínea propio es trabajo aparte.
- **La primera consulta de una palabra frena el Kindle un instante.** Es el
  binario `sdcv` trabajando; el celular no lo nota porque espera la respuesta.
  Después queda en caché y es instantáneo. Si una palabra no aparece, revisá
  que tengas diccionarios instalados en KOReader (`data/dict`).
- **La escritura en la base de KOReader es lo más delicado del proyecto.**
  Es la única parte que modifica datos que no son suyos. Está protegida con
  respaldo previo, verificación de esquema y bloqueo del caso concurrente,
  pero **todavía no se probó en un dispositivo real**: tratala como beta y,
  si algo sale mal, restaurá el respaldo de `toolbox/respaldos/`.
- **La app Android tampoco se probó en un teléfono real.** Compila, pasan sus
  15 pruebas y lint queda limpio, pero el primer arranque en hardware está
  pendiente de confirmación. Si falla, un `adb logcat` alcanza para ubicarlo.
- **Probado en un solo modelo** (Kindle Basic 2024, 11.ª gen). Las APIs son
  las abstractas de KOReader, pero falta confirmación en el resto.
- **Comandos de shell**: si un modelo no trae `free` o `ifconfig`, esa fila
  simplemente no aparece. No rompe nada.

---

## Hoja de ruta

- **0.1.0** — Fase 0 + 1: esqueleto instalable, reloj, notas, sistema. ✅
- **0.2.0** — Fase 2: servidor HTTP bajo demanda, PIN, API JSON y
  **Flashcards** con el vocabulario de KOReader. ✅
- **0.3.0** — Fase 2.5: definiciones del diccionario vía `sdcv`, con caché,
  y tarjetas que se dan vuelta con significado. ✅
- **0.4.0** — Fase 2.6: el repaso se escribe de vuelta en la base del
  Vocabulary Builder, con respaldo previo. ✅
- **0.5.0** — Fase 3: app Android en Kotlin, cliente de la misma API. ✅ (beta)
- **1.0.0** — Fase 4: probar todo en hardware real, firma propia, traducción
  al inglés y lo que falte.

La regla de siempre: **la API ya está definida en [`docs/API.md`](docs/API.md)**.
Cualquier cliente (app, web, script) se escribe contra eso.

---

## Contribuir

Es un proyecto chico y las contribuciones son bienvenidas, sobre todo
**reportes de otros dispositivos**: hasta ahora solo se probó en un Kindle.

- **Código y textos en español** por ahora. La traducción al inglés es una
  tarea abierta y bienvenida.
- Antes de mandar un pull request, corré `luacheck plugins/` (necesita
  `luarocks install luacheck`): es exactamente lo que valida la CI.
- Si tocaste la app, corré `cd android && ./gradlew :app:testDebugUnitTest
  :app:lintDebug`.
- Si algo no anda, abrí un *issue* con: modelo de lector, versión de KOReader,
  qué herramienta falló y las últimas líneas de `koreader.log`.

No hay formulario ni ceremonia. Un issue con "en mi Kobo pasa esto" ya sirve.

---

## Licencia

AGPL-3.0-or-later. Ver [`LICENSE`](LICENSE).

Es la misma familia que KOReader, así que no hay fricción si algún día se
mezcla código de plugins existentes.
