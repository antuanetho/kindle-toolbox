# API de Toolbox

Todo lo que hace la app del celular pasa por acá. Es HTTP/1.1 plano, JSON,
sin dependencias. La app web y la app Android consumen **esta** API: ninguna
inventa endpoints propios.

```
http://<ip-del-kindle>:8899
```

## Descubrimiento

La app nativa no sabe en qué IP está el lector, así que lo pregunta por UDP en
la red local:

| | |
|---|---|
| Puerto | `8898/udp` |
| Consulta | `TOOLBOX?1` (texto plano, 9 bytes) |
| Destino | `255.255.255.255` y/o la difusión de la subred (`192.168.1.255`) |
| Respuesta | JSON, al puerto de origen del pedido |

```json
{
  "app": "toolbox",
  "v": 1,
  "puerto": 8899,
  "dispositivo": "KindleBasic5",
  "version": "0.8.1"
}
```

- `v` es la versión del protocolo, no la del plugin: hoy siempre `1`. Un
  cliente que no la entienda debe ignorar la respuesta.
- **La IP del lector no va en el JSON.** El cliente tiene que quedarse con la
  dirección de origen del paquete: es lo único que no se puede falsificar
  escribiéndolo en el contenido.
- Si la consulta no es exactamente `TOOLBOX?1`, el plugin no contesta nada.
- **El PIN no viaja por acá.** Saber dónde está el lector no da acceso al
  vocabulario: sin `X-Pin` todo `/api/` sigue devolviendo 401.
- El descubrimiento escucha solo mientras el servidor HTTP está encendido y se
  apaga con él.
- En Kindle, el puerto UDP se abre en `iptables` junto con el TCP.

## Autenticación

Todo lo que esté bajo `/api/` exige el PIN de 6 dígitos que muestra la
pantalla del Kindle. Se pasa de dos formas:

- Query: `?pin=123456`
- Header: `X-Pin: 123456`

El PIN es estable: se genera la primera vez y queda en `toolbox/ajustes.json`.
Desde el panel se puede rotar (**Cambiar PIN**), y al hacerlo la app lo pide
una vez más.

Sin PIN válido, la respuesta es:

```http
HTTP/1.1 401 Unauthorized
Content-Type: application/json

{"error":"PIN incorrecto"}
```

El cascarón de la app (`/`, `/index.html`) se sirve **sin** PIN: no contiene
datos, solo el HTML.

El servidor se enciende desde el Kindle y se apaga al suspender, al entrar en
standby, al salir de KOReader, a mano desde el panel, o **solo a los 30 minutos
sin pedidos**. No hay daemon.

---

## GET /api/estado

Información del dispositivo. Sirve para el encabezado de la app y para
detectar que el servidor es el que esperamos.

```json
{
  "nombre": "Toolbox",
  "version": "0.8.1",
  "dispositivo": "KindleBasic5",
  "palabras": 128,
  "mazos": 4,
  "servidor": 8899
}
```

`mazos` cuenta los fijos (`todas`, `errores`) más los guardados por el usuario.

---

## GET /api/mazo

Devuelve el mazo de tarjetas **completo**, para repasar.

| Parámetro | Valores | Defecto | Qué hace |
|---|---|---|---|
| `mazo` | `todas` \| `errores` \| `m1`, `m2`… | `todas` | qué palabras entran |
| `modo` | `todas` \| `pendientes` | `todas` | `pendientes` filtra las que vencen hoy o antes |
| `orden` | `vencimiento` \| `alfabetico` \| `libro` \| `reciente` \| `mazo` | según el mazo | orden de la lista (ver [Órdenes](#órdenes)) |

`todas` y `errores` son mazos fijos que el plugin arma en cada pedido;
`m1`, `m2`… son mazos guardados por el usuario (ver
[`/api/mazos`](#get-apimazos)). Un id inexistente devuelve `404`.

```json
{
  "total": 2,
  "mazo": "m3",
  "nombre": "Mis errores",
  "orden": "mazo",
  "faltantes": 1,
  "palabras": [
    {
      "palabra": "serendipity",
      "libro": "The Signal and the Noise",
      "resaltado": "serendipity",
      "antes": "What we call",
      "despues": "is often just a failure of imagination.",
      "creada": 1765000000,
      "vence": 1765600000,
      "repasos": 3,
      "racha": 2
    }
  ]
}
```

Campos de la respuesta:

- `mazo` — id resuelto.
- `nombre` — nombre visible del mazo.
- `orden` — orden efectivamente aplicado.
- `faltantes` — palabras del mazo guardado que ya no están en el Vocabulary
  Builder. Se descartan del repaso, pero se informan para que el cliente no
  muestre un total que no puede cumplir.

Campos de cada palabra:

- `palabra` — la palabra guardada. Único.
- `libro` — título del libro donde se buscó (puede ser `null`).
- `resaltado` — el texto resaltado, si lo hay (puede ser `null`).
- `antes` / `despues` — contexto previo y posterior. `antes + palabra + despues`
  reconstruye la oración.
- `creada` / `vence` — timestamps Unix en segundos.
- `repasos` — cuántas veces se repasó (`review_count`).
- `racha` — racha de aciertos (`streak_count`).

Si la definición de esa palabra ya está en la caché del Kindle, la tarjeta
trae además:

- `definicion` — texto plano.
- `diccionario` — nombre del diccionario que la aportó.
- `otras` — cuántos otros diccionarios también la tienen.
- `sin_resultado` — `true` si ya se buscó y no se encontró.

> **Importante:** `/api/mazo` **nunca** busca en el diccionario. Solo adjunta
> lo que ya está cacheado. Buscar es caro (lanza el binario `sdcv`) y hacerlo
> acá congelaría la interfaz del Kindle por cada palabra del mazo.

> **Ojo con las listas vacías.** El codificador JSON de Lua escribe una tabla
> vacía como `{}`, no como `[]`. En el cliente hay que hacer
> `Array.isArray(x) ? x : []`.

### Órdenes

| `orden` | Criterio |
|---|---|
| `vencimiento` | `due_time` ascendente; primero las que tocan antes |
| `alfabetico` | palabra A-Z, sin distinguir mayúsculas |
| `libro` | nombre del libro A-Z y, dentro de cada libro, palabra A-Z |
| `reciente` | `create_time` descendente; primero las últimas guardadas |
| `mazo` | el orden en que están guardadas en el mazo. Solo tiene sentido con un mazo guardado; es el defecto de `m1`, `m2`… |

El repaso **no** usa estos órdenes: la app mezcla las tarjetas antes de
empezar. El orden es para las listas y para consultar.

### Tandas

**Las tandas son lógica del cliente.** La API devuelve el mazo completo y la
app lo corta cada N palabras (10, 20, 50 o sin repartir), muestra una
evaluación al terminar cada tanda y ofrece seguir o repetir solo las falladas.
Así el servidor no guarda estado de una ronda a medias y dos clientes pueden
repasar a la vez sin pisarse.

---

## GET /api/mazos

Lista todos los mazos: los dos fijos y los guardados por el usuario.

```json
{
  "mazos": [
    {
      "id": "todas",
      "nombre": "Todas las palabras",
      "tipo": "todas",
      "fijo": true,
      "palabras": 128,
      "tamano": 0
    },
    {
      "id": "errores",
      "nombre": "Mis errores",
      "tipo": "errores",
      "fijo": true,
      "palabras": 6,
      "tamano": 0
    },
    {
      "id": "m1",
      "nombre": "Dune",
      "tipo": "guardado",
      "fijo": false,
      "palabras": 24,
      "tamano": 10,
      "libro": "Dune",
      "origen": "libro",
      "creado": 1765600000
    }
  ]
}
```

- `tipo` — `todas`, `errores` o `guardado`.
- `palabras` — cuántas palabras tiene el mazo **ahora**.
- `tamano` — tamaño de tanda guardado en el mazo. `0` = sin repartir. Es una
  preferencia para el cliente; la API no reparte nada.
- `fijo` — los fijos no se pueden renombrar, borrar ni cambiar de tamaño.
- `libro` — libro del que se armó (puede faltar).
- `origen` — `errores`, `libro`, `todas` o `manual`.
- `creado` — timestamp Unix en segundos.

### Mis errores

Es un mazo fijo que **no se guarda como archivo**: se resuelve en cada pedido
desde `toolbox/progreso.json`. Contiene las palabras cuyo **último repaso fue
un fallo** (`ultimaSabia: false`). Se ordenan por cantidad de fallos y después
por fecha del último repaso.

Para `progreso.json` viejos, sin `ultimaSabia`, se usa la aproximación
"alguna vez la falló" (`falladas > 0`). Es retrocompatible y se corrige sola
con el próximo repaso.

---

## GET /api/mazos/:id

Devuelve un mazo por id, incluidos `todas` y `errores`.

```json
{
  "id": "m1",
  "nombre": "Dune",
  "tipo": "guardado",
  "libro": "Dune",
  "tamano": 10,
  "fijo": false,
  "creado": 1765600000,
  "origen": "libro",
  "palabras": 24,
  "faltantes": 0
}
```

`faltantes` es cuántas de las palabras guardadas ya no están en el Vocabulary
Builder. En los mazos fijos es siempre `0`.

---

## POST /api/mazos

Crea un mazo guardado. `Content-Type: application/json`.

El cuerpo tiene que traer `nombre` y **una** de estas cuatro formas de elegir
las palabras:

```json
{ "nombre": "Mis errores de hoy", "desde": "errores", "tamano": 10 }
```

```json
{ "nombre": "Dune", "desde": "libro", "libro": "Dune", "tamano": 20 }
```

```json
{ "nombre": "Todo el vocabulario", "desde": "todas" }
```

```json
{ "nombre": "Palabras sueltas", "palabras": ["apple", "pear"], "tamano": 5 }
```

- `desde: "errores"` — foto de las palabras que hoy están en *Mis errores*.
- `desde: "libro"` — todas las palabras de ese libro. `libro` es obligatorio.
- `desde: "todas"` — todas las palabras del Vocabulary Builder.
- `palabras` — lista explícita. Se descartan vacías, repetidas y las que
  superen 120 caracteres. Es lo que usa la app para
  **"guardar las falladas de esta ronda"**.

Límites: 50 mazos guardados, 5000 palabras por mazo, nombre de 60 caracteres,
`tamano` entre `0` y `500`. El nombre no puede quedar vacío.

Responde `201 Created` con el mismo objeto que
[`GET /api/mazos/:id`](#get-apimazosid). Si no se puede crear, `400` con
`{"error": "..."}`.

> **Un mazo es una foto.** Guarda la lista de palabras, no una consulta. Aunque
> después borres una palabra del Vocabulary Builder, el mazo la conserva
> (aparece en `faltantes` y se descarta al repasar). Así "eliminar mazo" tiene
> sentido y *Mis errores* no cambia solo en medio de una ronda.

Los mazos se guardan en `toolbox/mazos.json` con escritura atómica: se escribe
un `.tmp` y se renombra. Si se corta la luz a mitad de camino, el archivo viejo
sigue entero.

---

## PATCH /api/mazos/:id

Cambia el nombre y/o el tamaño de tanda de un mazo guardado.

```json
{ "nombre": "Dune (capítulos 1-5)", "tamano": 20 }
```

Los dos campos son opcionales. Responde `200` con el mazo actualizado.

- `404` si el id no existe.
- `409 Conflict` si es un mazo fijo (`todas`, `errores`): no se edita.
- `400` si el nombre queda vacío o el tamaño no es un número.

---

## DELETE /api/mazos/:id

Borra un mazo guardado. Las palabras siguen en el Vocabulary Builder.

```json
{ "ok": true }
```

- `404` si el id no existe.
- `409 Conflict` si es un mazo fijo.

---

## GET /api/palabras

Lista paginada de palabras, **sin contexto ni definición**, para ver el
contenido de un mazo y elegir qué repasar. Es lo que usa la pantalla "ver
todas las palabras".

| Parámetro | Valores | Defecto | Qué hace |
|---|---|---|---|
| `mazo` | `todas` \| `errores` \| id guardado | `todas` | qué mazo listar |
| `orden` | `vencimiento` \| `alfabetico` \| `libro` \| `reciente` \| `mazo` | según el mazo | ver [Órdenes](#órdenes) |
| `libro` | nombre exacto | — | solo las palabras de ese libro |
| `sinLibro` | `1` | — | solo las que no tienen libro |
| `pagina` | entero ≥ 1 | `1` | página pedida |
| `tamano` | 1..500 | `50` | palabras por página |

```json
{
  "mazo": "todas",
  "nombre": "Todas las palabras",
  "orden": "alfabetico",
  "pagina": 1,
  "tamano": 50,
  "total": 128,
  "paginas": 3,
  "libros": [
    { "nombre": "Dune", "total": 12 },
    { "nombre": null, "total": 3 }
  ],
  "palabras": [
    { "palabra": "apple", "libro": "Dune", "repasos": 4, "racha": 2,
      "creada": 1765000000, "vence": 1765600000 }
  ]
}
```

- `total` — palabras que cumplen el filtro, no las de esta página.
- `paginas` — `ceil(total / tamano)`.
- `libros` — libros presentes **en ese mazo**, con cuántas palabras aporta
  cada uno. `nombre: null` agrupa las que no tienen libro. Sirve para armar el
  filtro sin una llamada extra.
- `palabras` — resumen de cada palabra: `palabra`, `libro`, `repasos`,
  `racha`, `creada` y `vence`.

Para repasar hay que usar [`/api/mazo`](#get-apimazo), que devuelve el
contexto y las definiciones cacheadas.

---

## GET /api/definir?palabra=...

Busca una palabra en los diccionarios instalados del Kindle y la cachea.
Se llama **al dar vuelta cada tarjeta**, no antes.

```json
{
  "palabra": "serendipity",
  "definicion": "n. The occurrence of events by chance in a happy way.\n...",
  "diccionario": "Oxford Advanced Learner's Dictionary",
  "otras": 2
}
```

Si no hay coincidencia:

```json
{ "palabra": "serendipitys", "sin_resultado": true }
```

Si el Kindle no tiene diccionarios instalados: `503`.

Detalles:

- Primero intenta coincidencia exacta (`--exact-search`). Si falla, hace un
  único intento aproximado (plurales, conjugaciones).
- El resultado se guarda en `toolbox/definiciones.json`. La segunda consulta
  de la misma palabra es instantánea.
- Los fallos también se cachean, para no reintentar en cada vuelta.
- La definición llega como texto plano: el HTML de algunos diccionarios se
  convierte en saltos de línea y se le quitan las etiquetas.
- La búsqueda bloquea el hilo principal del Kindle mientras corre `sdcv`
  (100 ms a 2 s). Por eso se pide de a una tarjeta y se cachea. Para bajar
  muchas de golpe está [`POST /api/definiciones`](#post-apidefiniciones).

---

## POST /api/definiciones

Busca definiciones **en lote**, para que el teléfono pueda guardarlas y
repasar sin el Kindle. Es el mismo trabajo que `/api/definir` (primero la
caché, después `sdcv`), pero de a varias palabras por pedido.

```json
{ "palabras": ["serendipity", "apple", "pear"], "limite": 25 }
```

`limite` es opcional: cuántas palabras se buscan en este pedido. Por defecto y
como máximo el plugin procesa **50** (25 si no se manda), para que un pedido no
deje el lector bloqueado durante minutos.

```json
{
  "definiciones": [
    {
      "palabra": "serendipity",
      "definicion": "n. The occurrence of events by chance in a happy way.",
      "diccionario": "Oxford Advanced Learner's Dictionary",
      "otras": 2
    },
    { "palabra": "pear", "sin_resultado": true }
  ],
  "faltan": 1
}
```

- `faltan` cuenta las palabras del pedido que quedaron sin procesar por el
  límite. El cliente repite con esas hasta que sea `0`.
- Cada entrada trae `palabra`, así el cliente sabe a cuál corresponde aunque
  el orden cambie.
- `503` si el Kindle no tiene diccionarios instalados; `400` si falta
  `palabras`.

> El cliente manda **solo las palabras que no tiene guardadas**. Las que ya
> estaban en la caché del Kindle vuelven al instante, sin lanzar `sdcv`.

---

## GET /api/progreso

Progreso de repaso guardado por Toolbox (no por KOReader).

```json
{
  "serendipity": {
    "sabidas": 4,
    "falladas": 1,
    "ultima": 1765600123,
    "ultimaSabia": false
  }
}
```

`ultimaSabia` es el resultado del último repaso y es lo que arma el mazo fijo
*Mis errores*. En archivos viejos puede faltar: en ese caso se usa
`falladas > 0` como aproximación.

---

## POST /api/progreso

Registra un repaso. `Content-Type: application/json`.

```json
{ "palabra": "serendipity", "sabia": true }
```

`sabia` tiene que ser un **booleano JSON** (`true` / `false`), no `0`, `1` ni
la cadena `"true"`. Cualquier otra cosa se interpreta como `false`.

### Respuesta cuando el repaso llegó al Kindle

```json
{
  "ok": true,
  "kindle": true,
  "racha": 3,
  "repasos": 4,
  "proximo": 1765686400
}
```

- `racha` — aciertos consecutivos después de este repaso (un fallo la pone en 0).
- `repasos` — `review_count` resultante.
- `proximo` — timestamp Unix del próximo repaso, según el algoritmo de KOReader.

### Respuesta cuando no se pudo escribir en el Kindle

```json
{
  "ok": true,
  "kindle": false,
  "motivo": "El Vocabulary Builder está abierto en el lector"
}
```

`ok` sigue siendo `true` a propósito: el repaso **sí** quedó registrado en
`toolbox/progreso.json`. Lo que no llegó fue la escritura en la base de
KOReader. `motivo` dice por qué. Motivos posibles:

| `motivo` | Por qué |
|---|---|
| `Escritura desactivada` | Se apagó desde el panel del Kindle |
| `El Vocabulary Builder está abierto en el lector` | Guarda cambios en memoria al cerrar y pisaría el nuestro |
| `Esquema desconocido (…)` | KOReader cambió el esquema; no adivinamos columnas |
| `No se pudo respaldar la base` | Sin respaldo previo no se escribe |
| `La base está bloqueada` | Otro proceso tiene el candado de escritura |
| `La palabra no está en el Vocabulary Builder` | Se borró del lector y el celular todavía la tenía |

### Qué escribe

Un solo `UPDATE` sobre una fila existente:

```sql
UPDATE vocabulary
   SET review_count = ?, streak_count = ?, review_time = ?, due_time = ?
 WHERE word = ?;
```

Nunca `INSERT`, nunca `DELETE`, nunca cambios de esquema. `word`, `title_id`,
`highlight`, `prev_context`, `next_context`, `create_time` y `title.filter`
no se tocan.

Los intervalos replican `VocabularyBuilder:gotOrForgot` de KOReader:

| Racha tras responder | Próximo repaso |
|---|---|
| 0 | +5 min |
| 1 | +30 min |
| 2 | +12 h |
| 3 | +24 h |
| 4 | +48 h |
| 5 | +96 h |
| 6 | +7 días |
| 7 | +15 días |
| ≥ 8 | +30 días × 2^(racha−8), techo de 6 doblajes |

Antes de escribir se guarda un respaldo consistente en
`toolbox/respaldos/vocabulary_builder-<fecha>.sqlite3` (uno por día, se
conservan los últimos 5). Si no se puede respaldar, no se escribe.

> `GET /api/progreso` sigue devolviendo **solo** el registro propio de
> Toolbox. La verdad sobre el repaso ahora vive en la base de KOReader:
> después de cada `POST`, `/api/mazo?modo=pendientes` refleja lo que el
> lector tiene agendado.

---

## Códigos de estado

| Código | Cuándo |
|---|---|
| `200` | OK |
| `201` | Mazo creado |
| `204` | Sin contenido (`/favicon.ico`) |
| `400` | Pedido mal formado o validación fallida |
| `401` | PIN faltante o incorrecto |
| `404` | Ruta o mazo inexistente |
| `409` | Conflicto: mazo fijo que no se puede editar ni borrar |
| `500` | Error interno (queda en `koreader.log`) |
| `503` | Funcionalidad no disponible (sin diccionarios) |

Los `400`, `404` y `409` de mazos traen `{"error": "..."}` con el motivo ya en
español, listo para mostrar en la app.

---

## Uso sin conexión (app Android)

La app guarda una copia en SQLite dentro del teléfono. Repasar, ver las
listas, "Mis errores" y las definiciones ya bajadas funciona con el Kindle
apagado y sin red. El Kindle solo se necesita para **sincronizar**.

Sincronizar es, en este orden:

1. `POST /api/progreso` por cada respuesta guardada en la cola del teléfono.
   Se borra de la cola cuando el Kindle responde `200`.
2. `GET /api/estado` para validar el PIN y saber la versión del plugin.
3. `GET /api/mazo?mazo=todas` para bajar todas las tarjetas (con contexto y
   con las definiciones que el Kindle ya tenía cacheadas).
4. `GET /api/mazos` y, por cada mazo guardado, `GET /api/mazo?mazo=<id>` para
   guardar sus palabras en orden y sus `faltantes`.
5. `GET /api/progreso` para reemplazar la copia local del progreso. Como las
   respuestas del paso 1 ya viajaron, la foto las incluye.
6. `POST /api/definiciones` en lotes, solo con las palabras sin definición en
   el teléfono, empezando por las que vencen antes.

El orden importa: si se bajara el progreso antes de subir la cola, las
respuestas hechas sin conexión se perderían.

La copia local es **descartable**: si el archivo se corrompe o cambia el
formato, la app lo vuelve a bajar entero en la próxima sincronización. La
cola de respuestas es lo único que no se descarta sin enviar.

> Los mazos (crear, renombrar, borrar) siguen necesitando el Kindle: son
> cambios en el lector, no en la copia del teléfono.

---

## Notas para la app Kotlin

- **`POST /api/progreso` es el único endpoint con efectos persistentes en
  KOReader.** Todo lo demás es de solo lectura. Si el cliente quiere ser
  conservador, puede ofrecer un modo "solo repasar" y no llamarlo.
- **Volver a una tarjeta anterior y responder de nuevo es otro repaso**: se
  manda otro `POST /api/progreso`. La app cuenta sabidas/falladas desde su
  propia lista de decisiones, no sumando respuestas.
- **Las tandas y la evaluación intermedia son del cliente.** La API entrega el
  mazo completo; el cliente decide cortarlo cada N y qué hacer con las
  falladas (repetirlas o guardarlas en un mazo nuevo con `POST /api/mazos` y
  `palabras` explícitas).
- **Descubrimiento**: por UDP en el puerto 8898, sin mDNS ni dependencias (ver
  [Descubrimiento](#descubrimiento)). El PIN sigue siendo obligatorio para
  cualquier dato.
- **Sin HTTPS**: es HTTP plano en la red local. No transmite contraseñas
  ni datos sensibles, pero tampoco lo uses fuera de tu casa.
- **Sin keep-alive**: cada pedido abre y cierra conexión (`Connection: close`).
  Con `OkHttp` es transparente.
- **Sin CORS**: la app nativa no lo necesita. Si algún día se sirve una web
  desde otro origen, hay que agregar los headers.
- El PIN se guarda en `toolbox/ajustes.json`: sobrevive a reinicios y
  suspensiones del lector, y a la app le alcanza con recordarlo una vez.
