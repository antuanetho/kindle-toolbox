# API de Toolbox

Todo lo que hace la app del celular pasa por acá. Es HTTP/1.1 plano, JSON,
sin dependencias. La app web y la app Android consumen **esta** API: ninguna
inventa endpoints propios.

```
http://<ip-del-kindle>:8899
```

## Autenticación

Todo lo que esté bajo `/api/` exige el PIN de 6 dígitos que muestra la
pantalla del Kindle. Se pasa de dos formas:

- Query: `?pin=123456`
- Header: `X-Pin: 123456`

Sin PIN válido, la respuesta es:

```http
HTTP/1.1 401 Unauthorized
Content-Type: application/json

{"error":"PIN incorrecto"}
```

El cascarón de la app (`/`, `/index.html`) se sirve **sin** PIN: no contiene
datos, solo el HTML.

El servidor se enciende y se apaga a mano desde el Kindle. No hay daemon:
si el equipo se suspende, el servidor se detiene.

---

## GET /api/estado

Información del dispositivo. Sirve para el encabezado de la app y para
detectar que el servidor es el que esperamos.

```json
{
  "nombre": "Toolbox",
  "version": "0.2.0",
  "dispositivo": "KindleBasic5",
  "palabras": 128,
  "servidor": 8899
}
```

---

## GET /api/mazo

Devuelve el mazo de tarjetas.

| Parámetro | Valores | Defecto | Qué hace |
|---|---|---|---|
| `modo` | `todas` \| `pendientes` | `todas` | `pendientes` filtra las que vencen hoy o antes |

```json
{
  "total": 2,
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

Campos:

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
  (100 ms a 2 s). Por eso se pide de a una tarjeta y se cachea.

---

## GET /api/progreso

Progreso de repaso guardado por Toolbox (no por KOReader).

```json
{
  "serendipity": { "sabidas": 4, "falladas": 1, "ultima": 1765600123 }
}
```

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
| `204` | Sin contenido (`/favicon.ico`) |
| `400` | Pedido mal formado |
| `401` | PIN faltante o incorrecto |
| `404` | Ruta inexistente |
| `500` | Error interno (queda en `koreader.log`) |
| `503` | Funcionalidad no disponible (sin diccionarios) |

---

## Notas para la app Kotlin

- **`POST /api/progreso` es el único endpoint con efectos persistentes en
  KOReader.** Todo lo demás es de solo lectura. Si el cliente quiere ser
  conservador, puede ofrecer un modo "solo repasar" y no llamarlo.
- **Descubrimiento**: por ahora no hay mDNS. La IP y el PIN se leen de la
  pantalla del Kindle. Se puede agregar `_toolbox._tcp` más adelante.
- **Sin HTTPS**: es HTTP plano en la red local. No transmite contraseñas
  ni datos sensibles, pero tampoco lo uses fuera de tu casa.
- **Sin keep-alive**: cada pedido abre y cierra conexión (`Connection: close`).
  Con `OkHttp` es transparente.
- **Sin CORS**: la app nativa no lo necesita. Si algún día se sirve una web
  desde otro origen, hay que agregar los headers.
- El PIN se puede guardar entre sesiones: sobrevive mientras el plugin viva.
