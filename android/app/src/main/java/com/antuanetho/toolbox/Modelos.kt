package com.antuanetho.toolbox

import org.json.JSONObject

/**
 * Las tarjetas y las respuestas de la API, ya interpretadas.
 *
 * Todo el JSON se lee acá y en ningún otro lado. `org.json` tiene una trampa
 * conocida: `optString` devuelve el texto "null" cuando el valor es JSON null.
 * Por eso todos los campos opcionales pasan por [texto].
 */

data class Carta(
    val palabra: String,
    val libro: String?,
    val resaltado: String?,
    val antes: String?,
    val despues: String?,
    val repasos: Int,
    val racha: Int,
    /** Timestamps Unix en segundos; 0 cuando el servidor no los manda. */
    val creada: Long = 0,
    val vence: Long = 0,
    val definicion: String? = null,
    val diccionario: String? = null,
    val otras: Int? = null,
    val sinResultado: Boolean = false,
    /** Hay un pedido a /api/definir en curso para esta carta. */
    val consultando: Boolean = false,
    val errorDefinicion: ErrorDefinicion? = null,
) {
    companion object {
        fun desde(json: JSONObject) = Carta(
            palabra = json.optString("palabra", ""),
            libro = texto(json, "libro"),
            resaltado = texto(json, "resaltado"),
            antes = texto(json, "antes"),
            despues = texto(json, "despues"),
            repasos = json.optInt("repasos", 0),
            racha = json.optInt("racha", 0),
            creada = json.optLong("creada", 0),
            vence = json.optLong("vence", 0),
            definicion = texto(json, "definicion"),
            diccionario = texto(json, "diccionario"),
            otras = enteroONulo(json, "otras"),
            sinResultado = json.optBoolean("sin_resultado", false),
        )
    }
}

enum class ErrorDefinicion {
    SIN_DICCIONARIOS,

    /** Sin conexión y la definición no estaba guardada en el teléfono. */
    SIN_CONEXION,
    OTRO,
}

data class Mazo(
    val total: Int,
    val palabras: List<Carta>,
    val nombre: String? = null,
    val faltantes: Int = 0,
) {
    companion object {
        fun desde(json: JSONObject): Mazo {
            // El codificador JSON de Lua escribe una tabla vacía como `{}`, así
            // que `palabras` puede no ser un array. Se tolera como en la web.
            val array = if (json.isNull("palabras")) null else json.optJSONArray("palabras")

            val lista = ArrayList<Carta>(array?.length() ?: 0)
            if (array != null) {
                for (i in 0 until array.length()) {
                    val objeto = array.optJSONObject(i) ?: continue
                    val carta = Carta.desde(objeto)
                    if (carta.palabra.isNotBlank()) {
                        lista.add(carta)
                    }
                }
            }

            // `total` es el del Kindle. Si faltara, el largo de la lista es una
            // aproximación honesta.
            val total = if (json.has("total")) json.optInt("total", lista.size) else lista.size
            return Mazo(
                total = total,
                palabras = lista,
                nombre = texto(json, "nombre"),
                faltantes = json.optInt("faltantes", 0),
            )
        }
    }
}

data class Definicion(
    val definicion: String?,
    val diccionario: String?,
    val otras: Int?,
    val sinResultado: Boolean,
    /** Solo la trae `/api/definiciones`, que responde por lote. */
    val palabra: String? = null,
) {
    companion object {
        fun desde(json: JSONObject) = Definicion(
            definicion = texto(json, "definicion"),
            diccionario = texto(json, "diccionario"),
            otras = enteroONulo(json, "otras"),
            sinResultado = json.optBoolean("sin_resultado", false),
            palabra = texto(json, "palabra"),
        )

        fun desdeLista(json: JSONObject): List<Definicion> {
            val array = json.optJSONArray("definiciones") ?: return emptyList()
            val lista = ArrayList<Definicion>(array.length())
            for (i in 0 until array.length()) {
                val objeto = array.optJSONObject(i) ?: continue
                lista.add(desde(objeto))
            }
            return lista
        }
    }
}

data class ResultadoProgreso(
    val kindle: Boolean,
    val motivo: String?,
) {
    companion object {
        fun desde(json: JSONObject): ResultadoProgreso {
            // Un servidor viejo (0.2.0) respondía `{"ok": true}` sin más: en ese
            // caso no hay nada que avisar.
            val kindle = !json.has("kindle") || json.optBoolean("kindle", true)
            return ResultadoProgreso(kindle = kindle, motivo = texto(json, "motivo"))
        }
    }
}

// --- mazos y listas ------------------------------------------------------

/** Un mazo tal como lo lista `GET /api/mazos`. */
data class MazoResumen(
    val id: String,
    val nombre: String,
    val tipo: String,
    val palabras: Int,
    val tamano: Int,
    val fijo: Boolean,
    val libro: String? = null,
) {
    companion object {
        fun desde(json: JSONObject) = MazoResumen(
            id = json.optString("id", ""),
            nombre = texto(json, "nombre") ?: "Mazo",
            tipo = texto(json, "tipo") ?: "guardado",
            palabras = json.optInt("palabras", 0),
            tamano = json.optInt("tamano", 0),
            fijo = json.optBoolean("fijo", false),
            libro = texto(json, "libro"),
        )

        fun desdeLista(json: JSONObject): List<MazoResumen> {
            val array = json.optJSONArray("mazos") ?: return emptyList()
            val lista = ArrayList<MazoResumen>(array.length())
            for (i in 0 until array.length()) {
                val objeto = array.optJSONObject(i) ?: continue
                val mazo = desde(objeto)
                if (mazo.id.isNotBlank()) {
                    lista.add(mazo)
                }
            }
            return lista
        }
    }

    /** Texto corto para la lista de mazos. */
    val detalle: String
        get() {
            val cuantas = if (palabras == 1) "1 palabra" else "$palabras palabras"
            val tipoTexto = when (tipo) {
                "todas" -> "todo el vocabulario"
                "errores" -> "las que fallaste"
                else -> libro?.let { "de $it" } ?: "guardado"
            }
            return "$tipoTexto · $cuantas"
        }
}

data class Libro(val nombre: String?, val total: Int) {
    val titulo: String get() = nombre ?: "Sin libro"

    companion object {
        fun desdeLista(json: JSONObject): List<Libro> {
            val array = json.optJSONArray("libros") ?: return emptyList()
            val lista = ArrayList<Libro>(array.length())
            for (i in 0 until array.length()) {
                val objeto = array.optJSONObject(i) ?: continue
                lista.add(
                    Libro(
                        nombre = texto(objeto, "nombre"),
                        total = objeto.optInt("total", 0),
                    ),
                )
            }
            return lista
        }
    }
}

/** Una palabra en las listas: sin contexto ni definición. */
data class PalabraResumen(
    val palabra: String,
    val libro: String?,
    val repasos: Int,
    val racha: Int,
) {
    companion object {
        fun desde(json: JSONObject) = PalabraResumen(
            palabra = json.optString("palabra", ""),
            libro = texto(json, "libro"),
            repasos = json.optInt("repasos", 0),
            racha = json.optInt("racha", 0),
        )
    }
}

/** Una página de `GET /api/palabras`. */
data class PaginaPalabras(
    val mazo: String,
    val nombre: String,
    val orden: String,
    val pagina: Int,
    val paginas: Int,
    val total: Int,
    val libros: List<Libro>,
    val palabras: List<PalabraResumen>,
) {
    companion object {
        fun desde(json: JSONObject): PaginaPalabras {
            val array = json.optJSONArray("palabras")
            val lista = ArrayList<PalabraResumen>(array?.length() ?: 0)
            if (array != null) {
                for (i in 0 until array.length()) {
                    val objeto = array.optJSONObject(i) ?: continue
                    val palabra = PalabraResumen.desde(objeto)
                    if (palabra.palabra.isNotBlank()) {
                        lista.add(palabra)
                    }
                }
            }
            return PaginaPalabras(
                mazo = json.optString("mazo", "todas"),
                nombre = texto(json, "nombre") ?: "Todas las palabras",
                orden = json.optString("orden", "vencimiento"),
                pagina = json.optInt("pagina", 1),
                paginas = json.optInt("paginas", 0),
                total = json.optInt("total", lista.size),
                libros = Libro.desdeLista(json),
                palabras = lista,
            )
        }
    }
}

// --- progreso y definiciones en lote -------------------------------------

/** Una entrada de `GET /api/progreso` (o de la copia local). */
data class EntradaProgreso(
    val sabidas: Int,
    val falladas: Int,
    val ultima: Long,
    /** `null` en progreso.json viejos, sin el campo. */
    val ultimaSabia: Boolean?,
) {
    companion object {
        fun desde(json: JSONObject) = EntradaProgreso(
            sabidas = json.optInt("sabidas", 0),
            falladas = json.optInt("falladas", 0),
            ultima = json.optLong("ultima", 0),
            ultimaSabia = if (json.has("ultimaSabia") && !json.isNull("ultimaSabia")) {
                json.optBoolean("ultimaSabia", false)
            } else {
                null
            },
        )

        fun mapa(json: JSONObject): Map<String, EntradaProgreso> {
            val mapa = HashMap<String, EntradaProgreso>()
            val claves = json.keys()
            while (claves.hasNext()) {
                val palabra = claves.next()
                val objeto = json.optJSONObject(palabra) ?: continue
                mapa[palabra] = desde(objeto)
            }
            return mapa
        }
    }
}

/** Respuesta de `POST /api/definiciones`, que busca de a varios por pedido. */
data class RespuestaDefiniciones(
    val definiciones: List<Definicion>,
    val faltan: Int,
) {
    companion object {
        fun desde(json: JSONObject) = RespuestaDefiniciones(
            definiciones = Definicion.desdeLista(json),
            faltan = json.optInt("faltan", 0),
        )
    }
}

/** Lo mínimo de `GET /api/estado` para validar el PIN y saber la versión. */
data class EstadoKindle(
    val version: String,
    val palabras: Int,
    val mazos: Int,
) {
    companion object {
        fun desde(json: JSONObject) = EstadoKindle(
            version = json.optString("version", ""),
            palabras = json.optInt("palabras", 0),
            mazos = json.optInt("mazos", 0),
        )
    }
}

// --- ayudas de lectura de JSON --------------------------------------------

internal fun texto(json: JSONObject, clave: String): String? {
    if (!json.has(clave) || json.isNull(clave)) {
        return null
    }
    return json.optString(clave, "").ifEmpty { null }
}

internal fun enteroONulo(json: JSONObject, clave: String): Int? {
    if (!json.has(clave) || json.isNull(clave)) {
        return null
    }
    val valor = json.opt(clave)
    return when (valor) {
        is Number -> valor.toInt()
        is String -> valor.toIntOrNull()
        else -> null
    }
}
