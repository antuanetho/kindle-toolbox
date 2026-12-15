package com.antuanetho.toolbox

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Cliente de la API de Toolbox (docs/API.md).
 *
 * HTTP plano, sin librerías: `HttpURLConnection` y `org.json`, los dos que ya
 * vienen en Android. El servidor del Kindle cierra la conexión en cada
 * respuesta (`Connection: close`), así que no hay keep-alive que cuidar.
 */

sealed class ErrorRed(mensaje: String, causa: Throwable? = null) : Exception(mensaje, causa) {
    /** El Kindle rechazó el PIN. */
    object Pin : ErrorRed("PIN incorrecto")

    /** 503: no hay diccionarios instalados en el lector. */
    object SinDiccionarios : ErrorRed("HTTP 503")

    /** 400/404/409 con el motivo en `error`, ya en español. */
    class Rechazo(val motivo: String) : ErrorRed(motivo)

    class Codigo(val codigo: Int) : ErrorRed("HTTP $codigo")

    class Conexion(causa: Throwable) : ErrorRed("No se pudo conectar con el Kindle", causa)

    class Datos(causa: Throwable? = null) : ErrorRed("Respuesta inesperada del Kindle", causa)
}

/**
 * Dirección del Kindle, ya normalizada.
 *
 * Se acepta lo que el panel del lector muestra tal cual:
 * `http://192.168.1.20:8899/?pin=123456`. Se descarta el esquema, la barra
 * final y la consulta; si venía un PIN de 6 dígitos se devuelve aparte para
 * no hacerlo escribir dos veces.
 */
data class Direccion(val host: String, val puerto: Int, val pin: String?) {
    val texto: String get() = "$host:$puerto"
    val base: String get() = "http://$host:$puerto"
}

private val HOST_VALIDO = Regex("^[A-Za-z0-9](?:[A-Za-z0-9.-]*[A-Za-z0-9])?$")
private val PIN_EN_URL = Regex("[?&]pin=(\\d{6})")

private fun codificar(texto: String): String = URLEncoder.encode(texto, "UTF-8")

fun pinDeUrl(entrada: String): String? = PIN_EN_URL.find(entrada)?.groupValues?.get(1)

fun normalizarDireccion(entrada: String): Direccion? {
    var texto = entrada.trim()
    if (texto.isEmpty()) {
        return null
    }

    val pin = pinDeUrl(texto)

    texto = texto
        .removePrefix("http://")
        .removePrefix("https://")
        .substringBefore('?')
        .substringBefore('#')
        .trimEnd('/')

    // Credenciales embebidas (usuario:clave@host) no tienen sentido acá.
    texto = texto.substringAfterLast('@')

    val partes = texto.split(':')
    if (partes.size > 2) {
        return null
    }

    val host = partes[0]
    if (!HOST_VALIDO.matches(host)) {
        return null
    }

    val puerto = if (partes.size == 2) {
        partes[1].toIntOrNull() ?: return null
    } else {
        8899
    }

    if (puerto !in 1..65535) {
        return null
    }

    return Direccion(host, puerto, pin)
}

class Red {

    var base: String? = null

    fun mazo(
        pin: String,
        soloPendientes: Boolean,
        mazo: String? = null,
        orden: String? = null,
    ): Mazo {
        val partes = ArrayList<String>(3)
        if (soloPendientes) {
            partes.add("modo=pendientes")
        }
        if (!mazo.isNullOrBlank()) {
            partes.add("mazo=" + codificar(mazo))
        }
        if (!orden.isNullOrBlank()) {
            partes.add("orden=" + codificar(orden))
        }

        val ruta = if (partes.isEmpty()) "/api/mazo" else "/api/mazo?" + partes.joinToString("&")
        return Mazo.desde(pedir(ruta, pin) ?: throw ErrorRed.Datos())
    }

    fun definir(pin: String, palabra: String): Definicion {
        val consulta = codificar(palabra)
        return Definicion.desde(pedir("/api/definir?palabra=$consulta", pin) ?: throw ErrorRed.Datos())
    }

    fun progreso(pin: String, palabra: String, sabia: Boolean): ResultadoProgreso {
        val cuerpo = JSONObject()
            .put("palabra", palabra)
            .put("sabia", sabia)
            .toString()

        val json = pedir("/api/progreso", pin, metodo = "POST", cuerpo = cuerpo)
            ?: throw ErrorRed.Datos()
        return ResultadoProgreso.desde(json)
    }

    // --- copia local -------------------------------------------------------

    /** `GET /api/estado`: también sirve para validar el PIN sin bajar nada. */
    fun estado(pin: String): EstadoKindle {
        val json = pedir("/api/estado", pin) ?: throw ErrorRed.Datos()
        return EstadoKindle.desde(json)
    }

    /** Todo el progreso propio del Kindle, para la copia local. */
    fun progresoMapa(pin: String): Map<String, EntradaProgreso> {
        val json = pedir("/api/progreso", pin) ?: return emptyMap()
        return EntradaProgreso.mapa(json)
    }

    /**
     * Definiciones en lote. El Kindle responde como mucho `limite` y dice
     * cuántas quedaron en `faltan`, para pedir el lote siguiente.
     */
    fun definiciones(
        pin: String,
        palabras: List<String>,
        limite: Int = 25,
    ): RespuestaDefiniciones {
        val cuerpo = JSONObject()
            .put("palabras", JSONArray(palabras))
            .put("limite", limite)
            .toString()

        val json = pedir("/api/definiciones", pin, metodo = "POST", cuerpo = cuerpo)
            ?: throw ErrorRed.Datos()
        return RespuestaDefiniciones.desde(json)
    }

    // --- mazos ------------------------------------------------------------

    fun mazos(pin: String): List<MazoResumen> {
        val json = pedir("/api/mazos", pin) ?: throw ErrorRed.Datos()
        return MazoResumen.desdeLista(json)
    }

    fun palabras(
        pin: String,
        mazo: String?,
        orden: String?,
        libro: String?,
        sinLibro: Boolean,
        pagina: Int,
        tamano: Int,
    ): PaginaPalabras {
        val partes = ArrayList<String>(6)
        if (!mazo.isNullOrBlank()) {
            partes.add("mazo=" + codificar(mazo))
        }
        if (!orden.isNullOrBlank()) {
            partes.add("orden=" + codificar(orden))
        }
        if (!libro.isNullOrBlank()) {
            partes.add("libro=" + codificar(libro))
        } else if (sinLibro) {
            partes.add("sinLibro=1")
        }
        partes.add("pagina=$pagina")
        partes.add("tamano=$tamano")

        val json = pedir("/api/palabras?" + partes.joinToString("&"), pin)
            ?: throw ErrorRed.Datos()
        return PaginaPalabras.desde(json)
    }

    fun crearMazo(
        pin: String,
        nombre: String,
        desde: String? = null,
        libro: String? = null,
        palabras: List<String> = emptyList(),
        tamano: Int? = null,
    ): MazoResumen {
        val cuerpo = JSONObject().put("nombre", nombre)
        if (!desde.isNullOrBlank()) {
            cuerpo.put("desde", desde)
        }
        if (!libro.isNullOrBlank()) {
            cuerpo.put("libro", libro)
        }
        if (palabras.isNotEmpty()) {
            cuerpo.put("palabras", org.json.JSONArray(palabras))
        }
        if (tamano != null) {
            cuerpo.put("tamano", tamano)
        }

        val json = pedir("/api/mazos", pin, metodo = "POST", cuerpo = cuerpo.toString())
            ?: throw ErrorRed.Datos()
        return MazoResumen.desde(json)
    }

    fun editarMazo(pin: String, id: String, nombre: String?, tamano: Int?): MazoResumen {
        val cuerpo = JSONObject()
        if (nombre != null) {
            cuerpo.put("nombre", nombre)
        }
        if (tamano != null) {
            cuerpo.put("tamano", tamano)
        }

        val json = pedir("/api/mazos/$id", pin, metodo = "PATCH", cuerpo = cuerpo.toString())
            ?: throw ErrorRed.Datos()
        return MazoResumen.desde(json)
    }

    fun borrarMazo(pin: String, id: String) {
        pedir("/api/mazos/$id", pin, metodo = "DELETE")
    }

    private fun pedir(
        ruta: String,
        pin: String,
        metodo: String = "GET",
        cuerpo: String? = null,
    ): JSONObject? {
        val raiz = base ?: throw ErrorRed.Conexion(IllegalStateException("sin dirección"))

        val conexion = try {
            URL(raiz + ruta).openConnection() as HttpURLConnection
        } catch (e: IOException) {
            throw ErrorRed.Conexion(e)
        }

        try {
            conexion.requestMethod = metodo
            conexion.connectTimeout = 6_000
            // Una definición puede tardar (sdcv corre en el Kindle). El resto
            // de los pedidos son instantáneos.
            conexion.readTimeout = 25_000
            conexion.useCaches = false
            conexion.setRequestProperty("X-Pin", pin)
            conexion.setRequestProperty("Accept", "application/json")

            if (cuerpo != null) {
                conexion.doOutput = true
                conexion.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conexion.outputStream.use { salida ->
                    salida.write(cuerpo.toByteArray(Charsets.UTF_8))
                }
            }

            val codigo = conexion.responseCode
            val flujo = if (codigo in 200..299) conexion.inputStream else conexion.errorStream
            val textoRespuesta = flujo?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""

            when (codigo) {
                401 -> throw ErrorRed.Pin
                503 -> throw ErrorRed.SinDiccionarios
            }
            if (codigo == 400 || codigo == 404 || codigo == 409) {
                // El plugin explica en español qué pasó (mazo sin nombre,
                // mazo fijo, demasiados mazos...). Se muestra tal cual.
                val motivo = try {
                    JSONObject(textoRespuesta).optString("error", "")
                } catch (e: Exception) {
                    ""
                }
                throw ErrorRed.Rechazo(motivo.ifBlank { "El Kindle rechazó el pedido" })
            }
            if (codigo !in 200..299) {
                throw ErrorRed.Codigo(codigo)
            }
            if (textoRespuesta.isBlank()) {
                return null
            }

            return try {
                JSONObject(textoRespuesta)
            } catch (e: Exception) {
                throw ErrorRed.Datos(e)
            }
        } catch (e: ErrorRed) {
            throw e
        } catch (e: IOException) {
            throw ErrorRed.Conexion(e)
        } finally {
            conexion.disconnect()
        }
    }
}
