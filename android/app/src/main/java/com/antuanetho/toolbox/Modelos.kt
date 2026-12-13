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
            definicion = texto(json, "definicion"),
            diccionario = texto(json, "diccionario"),
            otras = enteroONulo(json, "otras"),
            sinResultado = json.optBoolean("sin_resultado", false),
        )
    }
}

enum class ErrorDefinicion { SIN_DICCIONARIOS, OTRO }

data class Mazo(val total: Int, val palabras: List<Carta>) {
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
            return Mazo(total, lista)
        }
    }
}

data class Definicion(
    val definicion: String?,
    val diccionario: String?,
    val otras: Int?,
    val sinResultado: Boolean,
) {
    companion object {
        fun desde(json: JSONObject) = Definicion(
            definicion = texto(json, "definicion"),
            diccionario = texto(json, "diccionario"),
            otras = enteroONulo(json, "otras"),
            sinResultado = json.optBoolean("sin_resultado", false),
        )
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

// --- ayudas de lectura de JSON ---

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
