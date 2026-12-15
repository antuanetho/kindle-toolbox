# Toolbox para KOReader

Caja de herramientas para lectores con **KOReader**. Hoy trae una sola cosa,
pero es la que importa: **tu vocabulario del Kindle, repasado desde el
celular**, con la definición del diccionario en el dorso y el resultado del
repaso escrito de vuelta en la base de KOReader.

Está pensado para funcionar en **cualquier dispositivo que corra KOReader**
(Kindle, Kobo, PocketBook, Android…), no solo en el modelo de quien lo escribió.

> **Estado: plugin 0.8.1 + app 0.8.1.** El plugin levanta un servidor HTTP
> mientras mirás Flashcards y se apaga solo; la app Android lo encuentra en la
> red y **con el PIN alcanza**: no hay que escribir direcciones ni volver a
> iniciar sesión. Desde la app se organizan las palabras en **mazos**, se
> repasan en **tandas** con evaluación intermedia y se puede **volver a una
> tarjeta anterior** para repetirla.
>
> Desde la 0.8.0 la app **guarda todo en el teléfono**: se puede repasar con el
> Kindle apagado y sin red, y la conexión queda solo para **sincronizar** las
> palabras nuevas y las respuestas pendientes.
>
> Compatible con KOReader 2025/2026: probado en `v2026.07.1`. La 0.6.1 existe
> justamente porque ahí cambió la API del dispositivo y el menú se cerraba.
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
| **Sistema** | Modelo, pantalla, batería, disco, memoria, IP | Shell en subproceso sin congelar la UI |
| **Flashcards** | Sirve tu vocabulario al celular, con definiciones | Servidor sin bloquear, SQLite, `sdcv`, API JSON |

Más **Acerca de Toolbox**, que muestra versión, rutas y qué hardware detecta.

---

## Flashcards desde el celular

Esta es la herramienta que justifica todo lo demás.

1. En el Kindle: **Herramientas → Toolbox → Flashcards (vocabulario)**.
2. KOReader prende el WiFi si hace falta y muestra el **PIN de 6 dígitos**.
   También muestra la dirección (`http://192.168.1.42:8899/?pin=482913`), pero
   solo hace falta si usás el navegador: la app Android busca el lector sola.
3. En el celular, poné la app y los dos en la misma red WiFi.
4. Escribí el PIN. Nada más: la sesión queda guardada y no se vuelve a pedir.
5. Repasá: tocás la tarjeta para darla vuelta y marcás **La sabía** o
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

### Mazos, tandas y repaso hacia atrás

Desde el engranaje del inicio se abre **Ajustes**: ahí se elige el tamaño de
tanda, se ven todas las palabras y se administran los mazos.

- **Mazos fijos**: *Todas las palabras* y *Mis errores* (las que fallaste en el
  último repaso). Se arman solos cada vez que la app los pide.
- **Mazos guardados**: una foto de palabras que no cambia aunque después borres
  algo del Vocabulary Builder. Se crean con las falladas, con las palabras de
  un libro, con todo el vocabulario o con una lista explícita. Se pueden
  renombrar, cambiarles el tamaño de tanda y borrar.
- **Ver todas las palabras**: lista paginada con orden por vencimiento,
  alfabético, por libro o por fecha, y filtro por libro.
- **Tandas**: si el mazo tiene más palabras que el tamaño elegido (10, 20, 50 o
  sin repartir), al terminar cada tanda aparece la evaluación y podés seguir o
  **repetir solo las falladas**.
- **Volver atrás**: durante el repaso, **← Anterior** vuelve a la tarjeta
  previa. Si la respondés otra vez, se registra como otro repaso y los números
  se recalculan.

### Repasar sin el Kindle

Desde la 0.8.0 el repaso ya no necesita el lector encendido. La app guarda una
copia de todo en el teléfono y la conexión queda solo para sincronizar.

La primera vez que te conectás, la app baja **las palabras con su contexto, los
mazos, el progreso y las definiciones** que el Kindle ya tenía en caché. En la
primera sincronización también pide las definiciones que faltan, de a lotes, y
podés detener la descarga cuando quieras y seguirla en otro momento. A partir
de ahí:

- **Repasar** funciona en modo avión. Las definiciones ya bajadas aparecen al
  instante; si una no está guardada, la tarjeta avisa que hace falta conectar.
- **Listas, mazos, *Mis errores* y el progreso** se leen de la copia del
  teléfono. La app no consulta la red al abrir cada pantalla.
- **Cada respuesta se guarda primero en el teléfono.** Si el Kindle está
  encendido se manda en el momento; si no, queda en una **cola** y viaja en la
  próxima sincronización. Nada de lo que repasaste se pierde.
- Al abrir la app con sesión y datos guardados entra directo al inicio. Si el
  lector no responde, sigue **sin conexión**. En la pantalla del PIN hay un
  botón **Entrar sin conexión** para el mismo caso.
- En **Ajustes** se ve el estado (*Kindle conectado* o *Sin conexión*), la
  última sincronización, las respuestas pendientes, y están los botones
  **Sincronizar ahora** y **Descargar definiciones para usar sin conexión**.

Sincronizar sube primero la cola y recién después baja la foto nueva del
lector, así las respuestas hechas sin conexión nunca se pisan. Los **mazos**
(crear, renombrar, borrar) siguen necesitando el Kindle porque son cambios en
el lector; si no está, la app lo dice sin perder nada de lo repasado.

### Consumo y batería

El servidor **no es un daemon**: vive dentro de KOReader y solo mientras la
pantalla de Flashcards está abierta. Eso ya acota el gasto, pero conviene saber
qué pasa mientras está encendido:

- **WiFi asociado.** El lector mantiene la conexión a la red mientras el
  servidor atiende. Es la radio encendida, no el chip de e-ink: la pantalla no
  se refresca ni una vez por esto.
- **Un despertar cada 50 ms.** KOReader usa el mismo bucle de eventos que ya
  usa para todo (`UIManager`); el servidor se cuelga de ahí vía ZMQ. Entre
  despertar y despertar la CPU duerme, y el trabajo es mirar si llegó un
  pedido. No hay temporizadores nuestros ni subprocesos en segundo plano.
- **El descubrimiento UDP suma lo mismo**: no tiene hilo ni reloj propio, se
  consulta en ese mismo bucle. Cuando nadie busca el Kindle, no cuesta nada.

Aun así, "un despertar cada 50 ms" toda la tarde no es gratis: el consumo real
depende del modelo y de la señal WiFi y **no lo medimos con instrumental**. Por
eso el diseño apunta a que esté encendido lo menos posible:

| Cuándo | Qué pasa |
|---|---|
| Suspendés el lector, entra en standby o salís de KOReader | El servidor se apaga |
| **30 minutos sin ningún pedido** | El servidor se apaga solo |
| Cerrás Flashcards desde el panel (**Detener servidor**) | El servidor se apaga |
| El servidor está apagado | Cero gasto: ni radio ni bucle |

El precio de ese auto-apagado es bajo: si volvés al celular después de media
hora, abrí Flashcards otra vez y tocá **Buscar de nuevo** en la app. **No hay
que volver a escribir el PIN**: la sesión sigue guardada.

La recomendación práctica es la obvia: cuando terminás de repasar, volvé al
lector y salí de Flashcards (o cerrá la tapa). El WiFi del Kindle se suspende
con el equipo.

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

La web funciona en cualquier celular con navegador y mantiene el repaso
simple. La app nativa hace lo mismo —dar vuelta, leer la definición,
responder— contra la misma API, y suma lo que pide el repaso diario: mazos,
listas ordenadas, tandas con evaluación y volver a tarjetas anteriores.

### Instalar

1. Descargá `toolbox-app-0.8.1.apk` desde
   [**Releases**](https://github.com/antuanetho/kindle-toolbox/releases).
2. Abrila en el teléfono y aceptá instalar desde esa fuente.
3. O por USB, con `adb`:

   ```sh
   adb install toolbox-app-0.8.1.apk
   ```

El APK es de **depuración**, firmado con la clave de depuración de Android:
sirve para instalar y usar, no para publicar en Google Play. Si más adelante
firmás un release con una clave propia, Android va a pedir desinstalar esta
versión primero.

### Primer uso

1. En el Kindle: **Herramientas → Toolbox → Flashcards**.
2. Abrí la app en el teléfono, en la misma red WiFi que el lector.
3. La app difunde una consulta en la red y muestra **Encontrado: Kindle…**
   en un segundo. Si el teléfono corre Android 17, la primera vez va a pedir
   permiso para **dispositivos cercanos / red local**: sin eso no puede
   hablar con el Kindle.
4. Escribí el PIN de 6 dígitos. Al sexto dígito entra sola.
5. Listo: la próxima vez abre directo, sin PIN y sin buscar nada.

Si el router bloquea la difusión (pasa en redes de invitados o con
"aislamiento de clientes"), aparece **Escribir la dirección a mano**: es la
salida de emergencia y también acepta pegar la URL completa del panel, de donde
saca el PIN.

**Cambiar de Kindle** olvida la sesión, vuelve a buscar y pide el PIN de nuevo.
Si rotaste el PIN desde el panel del lector, es el botón que hay que tocar.

### Qué hace igual que la web

- Mezcla el mazo en cada ronda.
- Filtro **Solo las que tocan hoy**.
- La definición se pide **al dar vuelta** cada tarjeta, nunca antes; si ya está
  guardada en el teléfono, aparece sin tocar la red.
- Las respuestas se guardan sin bloquear: se pasa a la siguiente tarjeta al
  instante. Si el Kindle no está conectado, quedan en cola y viajan en la
  próxima sincronización.
- Elegir el mazo antes de empezar.

### Lo que agrega la app

- **Repaso sin conexión**: las palabras, los mazos, el progreso y las
  definiciones quedan guardados en el teléfono, y las respuestas viajan al
  Kindle en la próxima sincronización.
- **Engranaje de ajustes** en el inicio: tamaño de tanda, mazos, listas y la
  sección *Sin conexión* con el estado, los pendientes y las definiciones.
- **Mazos guardados** con diálogos para crear, renombrar, cambiar el tamaño de
  tanda o eliminar, y **lista de palabras** paginada con filtros.
- **Tandas** con evaluación intermedia y opción de repetir solo las falladas.
- **← Anterior** durante el repaso, para volver a una tarjeta y responderla de
  nuevo.
- Al terminar la ronda, **guardar las falladas en un mazo** con un toque.

La única diferencia de fondo con la web es cómo llega hasta el servidor: el
navegador saca la dirección de la URL y una app nativa no tiene de dónde
sacarla, así que la busca por UDP en la red local (ver
[`docs/API.md`](docs/API.md#descubrimiento)) y se acuerda del PIN.

> Las funciones nuevas necesitan **plugin 0.8.0 o posterior y app 0.8.0 o
> posterior**. La app 0.8.x sigue sincronizando palabras, mazos y progreso con
> un plugin 0.7.0; solo la descarga de definiciones para usar sin conexión
> necesita el plugin nuevo. La web sigue usando el repaso simple.

### Compilar

Requiere JDK 17 o superior y el SDK de Android con la plataforma **37.1**. El
wrapper de Gradle está incluido, así que no hace falta instalar Gradle.

```sh
cd android
./gradlew :app:assembleDebug        # Windows: .\gradlew.bat
./gradlew :app:testDebugUnitTest    # 52 pruebas de modelos, rondas, listas y red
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
- La copia local usa **SQLite** (`SQLiteOpenHelper`), también sin dependencias
  nuevas. Las reglas puras de orden, *Mis errores* y libros viven en
  `Consultas.kt` para poder probarlas en la JVM.
- El descubrimiento es UDP puro (`DatagramSocket`): difunde `TOOLBOX?1` al
  puerto 8898 por cada interfaz y usa la dirección de origen de la respuesta,
  no un campo del JSON.
- El PIN viaja en el header `X-Pin`, no en la URL. Se guarda en
  `SharedPreferences` (con `allowBackup=false`) para no volver a pedirlo.
- Desde Android 17 la app pide el permiso `ACCESS_LOCAL_NETWORK` al abrir.
- El giro de la tarjeta es un `graphicsLayer` con `rotationY`; a los 90° se
  cambia de cara, cuando está de canto.
- El tema claro y los colores son los mismos de `toolbox/web/index.html`.

### Firma

`./gradlew :app:assembleRelease` genera un APK **sin firmar**. Para firmarlo:

```sh
keytool -genkeypair -keystore toolbox.jks -alias toolbox \
        -keyalg RSA -keysize 2048 -validity 10000
apksigner sign --ks toolbox.jks --out toolbox-app-0.8.1.apk \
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
- `Almacen.ruta("progreso.json")` → ruta armada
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

- **El servidor se apaga si el Kindle se suspende o si pasan 30 minutos sin
  pedidos.** Es a propósito: preferimos eso a dejar la radio y el bucle de
  KOReader trabajando por olvido. Para volver a conectar, abrí Flashcards otra
  vez y tocá **Buscar de nuevo** en la app; el PIN sigue guardado.
- **El PIN es de 6 dígitos y el navegador lo manda en la URL.** No es HTTPS:
  cualquiera en tu red que vea el tráfico podría leerlo. Por eso el servidor
  solo escucha cuando vos lo encendés, y solo en tu red local. La app Android
  lo manda en un header y lo guarda en el teléfono.
- **El descubrimiento necesita que el router deje pasar la difusión.** En redes
  con aislamiento de clientes o invitados, la app no encuentra nada; para eso
  está la dirección a mano.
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
  52 pruebas y lint queda limpio, pero el primer arranque en hardware está
  pendiente de confirmación. Si falla, un `adb logcat` alcanza para ubicarlo.
- **El repaso sin conexión es nuevo y no se probó en hardware.** La copia
  local, la cola y la sincronización están cubiertas con pruebas JVM, pero
  falta confirmarlo con el Kindle real. Se publica como beta.
- **La descarga de definiciones puede tardar.** Cada palabra que no estaba en
  la caché del Kindle lanza `sdcv` (100 ms a 2 s), así que la primera vez lleva
  su tiempo. Va de a lotes y se puede detener y retomar cuando quieras.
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
- **0.6.0** — Fase 3.1: solo el PIN, descubrimiento del lector en la red,
  sesión guardada, PIN persistente, auto-apagado a los 30 minutos y menos
  herramientas (se van Reloj, Notas y el código QR). ✅ (beta)
- **0.6.1** — Arreglo de compatibilidad con KOReader 2025/2026: el modelo del
  equipo pasó de método a campo y el menú Toolbox cerraba KOReader. ✅ (beta)
- **0.7.0** — Fase 3.2: mazos guardados y fijos, *Mis errores*, listas
  ordenadas y paginadas, tandas con evaluación intermedia, volver a tarjetas
  anteriores y guardar las falladas en un mazo. ✅ (beta)
- **0.8.0** — Fase 3.3: repaso sin el Kindle. Copia local en SQLite, cola de
  respuestas, sincronización y definiciones en lote para bajar al teléfono.
  ✅ (beta)
- **0.8.1** — Arreglo del servidor al reabrir Flashcards: el socket TCP se
  reutiliza en vez de cerrarse y volver a pedir el puerto, y hay un reintento
  corto si el sistema todavía no lo soltó. ✅ (beta)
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
