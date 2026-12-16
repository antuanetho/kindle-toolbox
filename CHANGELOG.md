# Changelog

Todas las versiones notables de este proyecto. Formato basado en
[Keep a Changelog](https://keepachangelog.com/es-ES/1.1.0/) y
[Versionado Semántico](https://semver.org/lang/es/).

## [0.8.1] - 2026-12-16

Arreglo del servidor al reabrir Flashcards.

Al salir de Flashcards, agregar una palabra y volver a entrar, el plugin podía
mostrar *"no se pudo iniciar el servidor… address already in use"*. El servidor
cerraba el socket al detenerse y, en el Kindle, el puerto seguía tomado un
instante. Ahora el socket se **conserva y se reutiliza** entre detener y
reabrir; solo se vuelve a pedir el puerto si el anterior ya no existe. Además,
si el primer intento falla, se reintenta hasta tres veces, con 2 segundos entre
intento e intento.

### Corregido

- Reabrir Flashcards después de agregar una palabra ya no falla con
  `address already in use`.
- El socket se cierra de verdad solo cuando se descarta la instancia por un
  error o al salir del todo, no en cada detención.

### Cambiado

- El descubrimiento UDP informa la versión `0.8.1`.

## [0.8.0] - 2026-12-15

Fase 3.3: repasar sin el Kindle.

La app deja de necesitar el lector encendido. La primera vez que se conecta
baja una copia de las palabras, los mazos y el progreso; desde ahí se puede
repasar en cualquier momento, incluso en modo avión. Las respuestas se guardan
en una cola y viajan al Kindle en la próxima sincronización.

### Agregado

- **Copia local en el teléfono** (`SQLite`, sin dependencias nuevas): tarjetas
  completas con contexto, mazos, progreso y definiciones.
- **Cola de respuestas**: cada repaso se guarda primero en el teléfono. Si el
  Kindle responde, se envía en el momento; si no, espera a la próxima
  sincronización.
- **Sincronización** desde Ajustes y automática al abrir la app, con estado,
  última vez y cantidad de respuestas pendientes.
- **`POST /api/definiciones`**: definiciones en lote (hasta 50 por pedido) para
  bajarlas al teléfono. La app pide solo las que no tiene y empieza por las que
  vencen antes.
- **"Entrar sin conexión"** en la pantalla del PIN, para cuando el Kindle está
  apagado o en otra red.
- La pantalla de fin avisa cuántas respuestas quedaron esperando al Kindle.
- El repaso sigue funcionando si el diccionario no está bajado: la tarjeta
  avisa que hace falta conectar para ver esa definición.

### Cambiado

- Las listas, los mazos, *Mis errores* y el repaso se leen de la copia local.
  La red ya no se consulta al abrir cada pantalla.
- Al abrir la app con una sesión guardada y datos locales se entra directo al
  inicio, sin esperar al Kindle. Si el lector no responde, se sigue sin
  conexión en vez de volver al PIN.
- Crear, renombrar o borrar mazos sigue necesitando el Kindle; si no está, la
  app lo dice sin perder nada de lo repasado.
- El descubrimiento UDP informa la versión `0.8.0`.

### Notas

- La API 0.8.0 necesita **plugin 0.8.0** para descargar definiciones. Las
  palabras, los mazos y el progreso se sincronizan igual con un plugin 0.7.0;
  solo falta el endpoint nuevo de definiciones.
- La app 0.8.0 sigue tolerando un plugin 0.7.0; el plugin 0.8.0 sigue
  atendiendo a la app 0.7.0.
- **Sin probar en hardware todavía.** La copia local, la cola y la
  sincronización están verificadas con pruebas unitarias y con el servidor
  simulado, pero no en un Kindle real. Se publica como beta.

## [0.7.0] - 2026-12-14

Fase 3.2: mazos, tandas y repaso hacia atrás.

El repaso deja de ser una sola lista plana. Desde la app se elige un mazo, se
ven todas las palabras, se ordena por vencimiento, alfabéticamente, por libro o
por fecha, y un mazo grande se reparte en tandas con una evaluación en el
medio. También se pueden guardar en un mazo las palabras falladas.

### Agregado

- **Mazos guardados** (`toolbox/mazos.json`): crear, renombrar, cambiar el
  tamaño de tanda y borrar. Un mazo guarda una *foto* de palabras, así no
  cambia solo en medio de una ronda.
- **Mazos fijos**: *Todas las palabras* y *Mis errores*. Los arma el plugin en
  cada pedido y no se editan ni se borran.
- **"Mis errores"** usa `ultimaSabia` de `toolbox/progreso.json`: son las
  palabras cuyo **último** repaso fue un fallo. Los archivos viejos se leen con
  la aproximación `falladas > 0`.
- **Orígenes de mazo**: las palabras falladas, todas las de un libro, todo el
  vocabulario o una lista explícita (`palabras`). Este último es el que usa
  **"guardar las falladas de esta ronda"**.
- **`/api/mazos`** (listar, crear), **`/api/mazos/:id`** (ver, editar, borrar)
  y **`/api/palabras`** (lista paginada con filtro por libro y `sinLibro`).
- **Órdenes**: `vencimiento`, `alfabetico`, `libro`, `reciente` y `mazo` (el
  orden guardado). El repaso sigue mezclado: el orden es para las listas.
- **Tandas en la app**: 10, 20, 50 o sin repartir, con evaluación al terminar
  cada tanda, opción de seguir y de repetir solo las falladas.
- **Volver a tarjetas anteriores** desde el repaso. Responder de nuevo cuenta
  como otro repaso y los números se recalculan desde las decisiones, sin
  contadores paralelos que mientan.
- Pantalla de **ajustes** (engranaje en el inicio), **mazos** con diálogos y
  **lista de palabras** paginada.

### Cambiado

- **`GET /api/mazo`** acepta `mazo` y `orden`, y devuelve `mazo`, `nombre`,
  `orden` y `faltantes` (palabras del mazo que ya no están en el Vocabulary
  Builder).
- **`POST /api/progreso`** guarda `ultimaSabia` además de los contadores.
- El panel del Kindle muestra la cantidad de mazos guardados y de palabras
  falladas.
- El descubrimiento UDP informa la versión `0.7.0`.

### Notas

- La API 0.7.0 necesita **plugin 0.7.0 y app 0.7.0** para las funciones nuevas.
  La app 0.7.0 tolera un plugin 0.6.x y cae al mazo clásico; el plugin 0.7.0
  sigue atendiendo a la app 0.6.0.
- **Sin probar en hardware todavía.** Las tandas, los mazos y el volver atrás
  están verificados con pruebas unitarias y con el servidor simulado, pero no
  en un Kindle real. Se publica como beta.
- 37 pruebas unitarias y `lintDebug` sin avisos.

## [0.6.1] - 2026-12-14

Compatibilidad con KOReader 2025/2026 y el menú Toolbox.

En las versiones nuevas de KOReader (probado con `v2026.07.1`) el modelo del
equipo dejó de ser un método y pasó a ser un campo de texto:
`Device:model()` tiraba `attempt to call method 'model' (a string value)` y
KOReader se cerraba con su diálogo de crash. Como ese dato lo pedía
**Acerca de Toolbox**, fallaba cualquier entrada del menú, no una herramienta
en particular.

### Corregido

- **Modelo del dispositivo** leído a través de un módulo nuevo,
  `toolbox/dispositivo.lua`, que prueba las tres variantes conocidas
  (`Device.model` como campo, `Device:model()` y `Device:getModel()`) y nunca
  llama a algo que no sea función. Afecta a *Acerca de Toolbox*, a la
  herramienta *Sistema*, al panel de Flashcards y a la respuesta de
  descubrimiento UDP.
- Mismo tratamiento defensivo para `hasFrontlight`, `hasKeys` e `isKindle`
  (siguen siendo funciones en `v2026.07.1`, pero el helper tolera que alguna
  versión las convierta en campos) y para el tamaño de pantalla.

## [0.6.0] - 2026-12-14

Fase 3.1: solo el PIN y menos gasto en el lector.

La app ya no pregunta la dirección: descubre el Kindle en la red local. La
sesión queda guardada, así que el PIN se escribe una sola vez. El servidor del
lector se apaga solo a los 30 minutos sin pedidos, y de la caja de herramientas
quedan solo las que se usan.

### Agregado

- **Descubrimiento por UDP** (puerto 8898): el plugin responde `TOOLBOX?1` con
  el puerto HTTP, el modelo y la versión. El PIN nunca viaja en esa respuesta.
- La app encuentra el lector sola y entra al completar el sexto dígito.
- **Permiso `ACCESS_LOCAL_NETWORK`**: Android 17 (API 37) lo exige para
  hablar con la red local. Se pide al primer arranque y se explica si se niega.
- **Auto-apagado del servidor** a los 30 minutos sin pedidos, además del
  apagado al suspender, entrar en standby o salir de KOReader.
- Salida de emergencia **Escribir la dirección a mano**, para redes que
  bloquean la difusión.

### Cambiado

- El **PIN es persistente**: se guarda en `toolbox/ajustes.json` y se rota
  desde el panel. Antes cambiaba en cada arranque del servidor y había que
  volver a escribirlo.
- La app guarda host, puerto y PIN: reabrir no pide nada, aunque el lector se
  haya suspendido. Si el DHCP le dio otra IP al Kindle, la app lo redescubre.
- Gradle 9.9.4.

### Eliminado

- Herramientas **Reloj** y **Notas**.
- **Código QR** del panel de Flashcards (la app va sola; la dirección sigue
  visible para el navegador).

### Notas

- Tradeoff del auto-apagado: para reconectar después de media hora hay que
  reabrir Flashcards, pero **no** reescribir el PIN.
- 24 pruebas unitarias y `lintDebug` sin avisos. El APK sigue siendo de
  depuración y todavía no se probó en un teléfono real.

## [0.5.0] - 2026-12-13

Fase 3: la app Android.

La web ya funcionaba en cualquier celular con navegador. La app nativa hace
exactamente lo mismo —elegir mazo, dar vuelta, leer la definición, responder—
contra la misma API, sin navegador y con el mismo diseño.

El plugin no cambia en esta versión: sigue en 0.4.0. Lo nuevo es
`android/`, un proyecto Gradle aparte que compila un APK.

### Agregado

- **App Android en Kotlin** (`android/`), paquete `com.antuanetho.toolbox`,
  Android 8.0 (API 26) o superior, Compose + Material 3.
- **Mismo flujo que la web**: PIN → inicio con el total y el filtro *Solo las
  que tocan hoy* → repaso con tarjeta que gira, definición al dorso y botones
  *No la sabía / La sabía* → resumen de la ronda.
- **Definición pedida al dar vuelta**, nunca antes, y respuestas enviadas sin
  bloquear el repaso. Al final se avisa cuántas no llegaron al Vocabulary
  Builder.
- **Dirección del Kindle** en la propia app (IP:puerto). Acepta pegar la URL
  completa del panel (`http://IP:8899/?pin=123456`) y separa el PIN sola.
- **PIN en el header `X-Pin`**, nunca en la URL, y guardado local sin respaldo
  en la nube (`allowBackup="false"`).
- **15 pruebas unitarias** de normalización de direcciones y de lectura del
  JSON de la API, más `lintDebug` sin avisos.
- Wrapper de Gradle incluido: no hace falta instalar Gradle para compilar.

### Notas

- Se publica un **APK de depuración** firmado con la clave de depuración. Sirve
  para instalar y usar; no para Google Play. La firma propia queda para 1.0.0.
- **No se probó en un teléfono real todavía.** Compila, pasan las 15 pruebas y
  lint está limpio, pero falta el primer arranque en hardware.
- HTTP plano en la red local, igual que la web: no hay TLS en el servidor del
  Kindle.

## [0.4.0] - 2026-12-13

Fase 2.6: el repaso vuelve al Kindle.

Hasta ahora el celular era un espejo del vocabulario: repasabas, pero KOReader
no se enteraba. Ahora cada respuesta se escribe en la base del Vocabulary
Builder, con el mismo algoritmo de intervalos del lector.

### Agregado

- **`toolbox/repaso.lua`**: réplica de `VocabularyBuilder:gotOrForgot`
  (intervalos 5 min → 30 min → 12 h → 24 h → 48 h → 96 h → 7 d → 15 d →
  30 d × 2^(racha−8), con techo de 6 doblajes).
- **Respaldo previo obligatorio**: copia consistente con `VACUUM INTO` en
  `toolbox/respaldos/`, uno por día, se conservan 5. Sin respaldo no se
  escribe.
- **Verificación de `PRAGMA user_version`** antes de escribir. Si el esquema
  no es el conocido (20240905), no se escribe nada.
- **Guarda de concurrencia**: no se escribe con el diálogo del Vocabulary
  Builder abierto, porque KOReader vuelca sus cambios en memoria al cerrarlo.
- **Interruptor** en el panel del Kindle: activar/desactivar la escritura.
- `/api/progreso` devuelve `kindle`, `racha`, `repasos`, `proximo` y, si falló,
  `motivo`. La app web avisa al final de la ronda cuántas respuestas no
  llegaron al lector.

### Notas

- Se escribe solo en `review_count`, `streak_count`, `review_time` y
  `due_time` de una fila existente. Nada más.
- `sabia` ahora tiene que ser un booleano JSON.
- Sigue sin probarse en un dispositivo real. Es la función más delicada del
  proyecto.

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
