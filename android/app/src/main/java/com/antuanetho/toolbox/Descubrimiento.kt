package com.antuanetho.toolbox

import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException

/**
 * El Kindle ya localizado en la red.
 *
 * `host` y `puerto` salen del paquete de respuesta (la dirección de origen), no
 * de un campo del JSON: así no hay forma de que el lector nos mande a hablar
 * con otra máquina.
 */
data class Kindle(
    val host: String,
    val puerto: Int,
    val dispositivo: String? = null,
    val version: String? = null,
) {
    val texto: String get() = "$host:$puerto"
    val base: String get() = "http://$host:$puerto"
}

/**
 * Descubrimiento del servidor del Kindle por UDP.
 *
 * El plugin escucha `TOOLBOX?1` en el puerto 8898 y contesta un JSON con el
 * puerto HTTP y el modelo del lector. La consulta se manda por difusión a la
 * red local, así que no hace falta saber la IP: alcanza con estar en la misma
 * red WiFi que el Kindle y tener Flashcards abierto.
 *
 * Qué NO viaja por acá: el PIN. Ese se sigue pidiendo por HTTP en el header
 * `X-Pin`, y sin él la API no devuelve nada.
 *
 * Ver `docs/API.md` para el protocolo exacto.
 */
object Descubrimiento {

    /** Tiene que coincidir con `PUERTO` de toolbox/descubrimiento.lua. */
    const val PUERTO = 8898

    const val CONSULTA = "TOOLBOX?1"

    /** Cuánto se espera una respuesta antes de darse por vencido. */
    private const val ESPERA_MS = 1600L

    /** Cada cuánto se repite la difusión durante esa espera (UDP se pierde). */
    private const val REPETIR_MS = 500L

    /**
     * Manda la consulta y devuelve el primer Kindle que conteste, o `null`.
     *
     * Bloquea hasta `esperaMs`, así que hay que llamarlo fuera del hilo
     * principal. Un socket por búsqueda: se cierra al salir.
     */
    fun buscar(esperaMs: Long = ESPERA_MS): Kindle? {
        val destinos = direccionesDeDifusion()
        if (destinos.isEmpty()) {
            return null
        }

        val consulta = CONSULTA.toByteArray(Charsets.US_ASCII)
        val buffer = ByteArray(2048)

        // Sin `use`: adentro hay `continue` y `return`, y el cierre va en el
        // `finally` para que no se escape ningún socket.
        val socket = DatagramSocket()
        try {
            socket.broadcast = true
            // Corto a propósito: el bucle revisa el reloj entre esperas.
            socket.soTimeout = 200

            enviar(socket, consulta, destinos)
            val limite = System.currentTimeMillis() + esperaMs
            var proximoEnvio = System.currentTimeMillis() + REPETIR_MS

            while (System.currentTimeMillis() < limite) {
                val paquete = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(paquete)
                } catch (e: SocketTimeoutException) {
                    if (System.currentTimeMillis() >= proximoEnvio) {
                        enviar(socket, consulta, destinos)
                        proximoEnvio = System.currentTimeMillis() + REPETIR_MS
                    }
                    continue
                } catch (e: Exception) {
                    // Sin permiso de red local, Android corta acá (EPERM).
                    return null
                }

                val origen = paquete.address?.hostAddress
                if (origen == null) {
                    continue
                }
                val texto = String(paquete.data, paquete.offset, paquete.length, Charsets.UTF_8)
                val encontrado = leerRespuesta(texto, origen)
                if (encontrado != null) {
                    return encontrado
                }
            }
        } finally {
            socket.close()
        }

        return null
    }

    /** Manda la consulta a todas las difusiones conocidas. */
    private fun enviar(socket: DatagramSocket, consulta: ByteArray, destinos: List<InetAddress>) {
        for (destino in destinos) {
            try {
                socket.send(DatagramPacket(consulta, consulta.size, destino, PUERTO))
            } catch (e: Exception) {
                // Una interfaz puede rechazar la difusión; las otras siguen.
            }
        }
    }

    /**
     * Direcciones de difusión de cada interfaz activa, más la difusión
     * limitada. Algunos routers descartan `255.255.255.255` y otros la
     * específica de la subred; se prueban las dos.
     */
    fun direccionesDeDifusion(): List<InetAddress> {
        val vistas = LinkedHashSet<String>()
        val salida = ArrayList<InetAddress>()

        val interfaces = try {
            NetworkInterface.getNetworkInterfaces()
        } catch (e: Exception) {
            null
        }

        if (interfaces != null) {
            for (interfaz in interfaces) {
                try {
                    if (!interfaz.isUp || interfaz.isLoopback) {
                        continue
                    }
                    for (direccion in interfaz.interfaceAddresses) {
                        val difusion = direccion.broadcast ?: continue
                        val ip = difusion.hostAddress ?: continue
                        if (vistas.add(ip)) {
                            salida.add(difusion)
                        }
                    }
                } catch (e: Exception) {
                    // Interfaz que se cayó entre la lista y la consulta.
                }
            }
        }

        try {
            val limitada = InetAddress.getByName("255.255.255.255")
            val ip = limitada.hostAddress
            if (ip != null && vistas.add(ip)) {
                salida.add(limitada)
            }
        } catch (e: Exception) {
            // Sin red: queda lo que haya devuelto cada interfaz.
        }

        return salida
    }

    /**
     * Interpreta una respuesta del descubrimiento.
     *
     * Es una función pura (el `host` se pasa aparte) para poder probarla sin
     * red: en el peor caso, la respuesta la manda alguien que no es Toolbox.
     */
    fun leerRespuesta(texto: String, host: String): Kindle? {
        if (host.isBlank()) {
            return null
        }

        val json = try {
            JSONObject(texto)
        } catch (e: Exception) {
            return null
        }

        if (!json.optString("app").equals("toolbox", ignoreCase = true)) {
            return null
        }

        // v = versión del protocolo. Si no es la que conocemos, se ignora: es
        // preferible no encontrar nada que conectar a ciegas.
        val protocolo = aNumero(json.opt("v")) ?: return null
        if (protocolo != 1) {
            return null
        }

        val puerto = aNumero(json.opt("puerto")) ?: return null
        if (puerto !in 1..65535) {
            return null
        }

        return Kindle(
            host = host,
            puerto = puerto,
            dispositivo = textoOpcional(json, "dispositivo"),
            version = textoOpcional(json, "version"),
        )
    }

    /** Acepta 1 y "1": el JSON del plugin manda números, pero no cuesta nada. */
    private fun aNumero(valor: Any?): Int? = when (valor) {
        is Number -> valor.toInt()
        is String -> valor.trim().toIntOrNull()
        else -> null
    }

    /**
     * `optString` devuelve la cadena "null" cuando el JSON trae null, y el
     * plugin puede omitir el campo. Las dos cosas tienen que dar `null`.
     */
    private fun textoOpcional(json: JSONObject, clave: String): String? {
        if (!json.has(clave) || json.isNull(clave)) {
            return null
        }
        val valor = json.optString(clave).trim()
        return if (valor.isEmpty() || valor == "null") null else valor
    }
}
