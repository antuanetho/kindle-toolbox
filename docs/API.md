# API de Toolbox

Todo lo que hace la app del celular pasa por acá. Es HTTP/1.1 plano, JSON,
sin dependencias. La app Android (fase 3) tiene que consumir **esta** API,
no inventar otra.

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

> **Ojo con las listas vacías.** El codificador JSON de Lua escribe una tabla
> vacía como `{}`, no como `[]`. En el cliente hay que hacer
> `Array.isArray(x) ? x : []`.

> **No hay definición.** El Vocabulary Builder de KOReader guarda la palabra
> y el contexto, no el significado del diccionario. El dorso de la tarjeta
> muestra contexto, libro y estadísticas.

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

Respuesta:

```json
{ "ok": true }
```

Errores:

- `400` si falta `palabra` o el JSON no se puede leer.

> Este progreso se guarda en `toolbox/progreso.json`, **aparte** de
> `vocabulary_builder.sqlite3`. Toolbox nunca escribe en la base de KOReader.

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

---

## Notas para la app Kotlin

- **Descubrimiento**: por ahora no hay mDNS. La IP y el PIN se leen de la
  pantalla del Kindle. Se puede agregar `_toolbox._tcp` más adelante.
- **Sin HTTPS**: es HTTP plano en la red local. No transmite contraseñas
  ni datos sensibles, pero tampoco lo uses fuera de tu casa.
- **Sin keep-alive**: cada pedido abre y cierra conexión (`Connection: close`).
  Con `OkHttp` es transparente.
- **Sin CORS**: la app nativa no lo necesita. Si algún día se sirve una web
  desde otro origen, hay que agregar los headers.
- El PIN se puede guardar entre sesiones: sobrevive mientras el plugin viva.
