package com.antuanetho.toolbox

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.random.Random

enum class Pantalla { PIN, INICIO, REPASO, FIN }

data class EstadoRepaso(
    val cartas: List<Carta> = emptyList(),
    val indice: Int = 0,
    val sabidas: Int = 0,
    val falladas: Int = 0,
    val sinKindle: Int = 0,
    val volteada: Boolean = false,
) {
    val carta: Carta? get() = cartas.getOrNull(indice)
    val total: Int get() = cartas.size
}

/**
 * El estado de la app, calcado del `estado` de toolbox/web/index.html:
 * PIN -> inicio -> repaso -> fin, mazo mezclado, definición al dar vuelta y
 * respuesta que se manda sin bloquear el repaso.
 *
 * Lo único que la web no tenía que resolver es dónde está el Kindle: la app lo
 * busca sola en la red (ver [Descubrimiento]) y, una vez que el PIN validó, lo
 * recuerda. A partir de ahí el usuario no vuelve a escribir ni la dirección ni
 * el PIN.
 */
class RepasoViewModel(app: Application) : AndroidViewModel(app) {

    private val prefs = app.getSharedPreferences("toolbox", Context.MODE_PRIVATE)
    private var red = Red()
    private var busqueda: Job? = null

    var pantalla by mutableStateOf(Pantalla.PIN)
        private set

    /** Kindle encontrado ahora o recordado de la última vez. */
    var kindle by mutableStateOf<Kindle?>(null)
        private set

    /** Hay una búsqueda en la red en curso. */
    var buscando by mutableStateOf(false)
        private set

    /** Se está validando el PIN contra el Kindle. */
    var conectando by mutableStateOf(false)
        private set

    /** Android 17+ exige permiso de red local; acá se recuerda si lo negó. */
    var permisoDenegado by mutableStateOf(false)
        private set

    var pin by mutableStateOf("")
        private set

    var errorPin by mutableStateOf<String?>(null)
        private set

    var errorConexion by mutableStateOf<String?>(null)
        private set

    /** Dirección escrita a mano, solo si el router bloquea la búsqueda. */
    var direccionManual by mutableStateOf("")
        private set

    var errorDireccion by mutableStateOf<String?>(null)
        private set

    var resumen by mutableStateOf("Leyendo el vocabulario…")
        private set

    /** -1 = todavía no se sabe cuántas palabras hay. */
    var total by mutableIntStateOf(-1)
        private set

    var soloPendientes by mutableStateOf(false)
        private set

    var cargandoMazo by mutableStateOf(false)
        private set

    var repaso by mutableStateOf(EstadoRepaso())
        private set

    init {
        recordarSesion()
    }

    // --- arranque y sesión -----------------------------------------------

    /**
     * Recupera el PIN y el último Kindle sin tocar la red. La conexión la
     * dispara [permisoRed], cuando ya se sabe si hay permiso de red local.
     */
    private fun recordarSesion() {
        val pinGuardado = prefs.getString(CLAVE_PIN, null)
        if (pinGuardado == null || pinGuardado.length != 6) {
            return
        }
        pin = pinGuardado

        val host = prefs.getString(CLAVE_HOST, null) ?: return
        kindle = Kindle(
            host = host,
            puerto = prefs.getInt(CLAVE_PUERTO, 8899),
            dispositivo = prefs.getString(CLAVE_DISPOSITIVO, null),
        )
    }

    /**
     * Se llama al abrir la actividad y cuando el usuario responde el diálogo
     * del permiso de red local (obligatorio desde Android 17).
     *
     * Si ya hay sesión guardada, entra directo; si no, busca el Kindle.
     */
    fun permisoRed(concedido: Boolean) {
        if (!concedido) {
            permisoDenegado = true
            buscando = false
            return
        }
        permisoDenegado = false

        // Una rotación o una vuelta desde segundo plano no interrumpe la ronda.
        if (pantalla != Pantalla.PIN || buscando || conectando) {
            return
        }

        if (pin.length == 6 && kindle != null) {
            conectar(avisar401 = false, reintentar = true)
        } else {
            buscar()
        }
    }

    /**
     * Difunde la consulta de descubrimiento y, si encuentra el Kindle, se
     * conecta sola cuando ya hay un PIN (guardado o escrito).
     */
    fun buscar() {
        busqueda?.cancel()
        buscando = true
        errorConexion = null

        busqueda = viewModelScope.launch {
            val encontrado = withContext(Dispatchers.IO) { Descubrimiento.buscar() }
            buscando = false

            if (encontrado == null) {
                errorConexion = if (permisoDenegado) {
                    "Toolbox necesita permiso para usar la red local."
                } else {
                    "No encontré el Kindle. Revisá que esté en la misma red WiFi " +
                        "y que Flashcards esté abierto en el lector."
                }
                return@launch
            }

            kindle = encontrado
            if (pin.length == 6 && pantalla != Pantalla.REPASO) {
                conectar(avisar401 = false, reintentar = false)
            }
        }
    }

    fun escribirPin(texto: String) {
        pin = texto.filter { it.isDigit() }.take(6)
        errorPin = null

        // Al sexto dígito no queda nada más que hacer: se entra solo.
        if (pin.length == 6 && kindle != null && !buscando && !conectando) {
            conectar(avisar401 = true, reintentar = false)
        }
    }

    /**
     * Valida el PIN leyendo el mazo. Mientras tanto se queda en la pantalla de
     * conexión, así no se muestra un inicio vacío si el Kindle no responde.
     */
    fun conectar(avisar401: Boolean = true, reintentar: Boolean = true) {
        if (conectando) {
            return
        }
        if (pin.length != 6) {
            errorPin = "El PIN tiene 6 dígitos."
            return
        }

        val destino = kindle
        if (destino == null) {
            errorConexion = "Todavía no encontré el Kindle. Buscando…"
            buscar()
            return
        }

        red = Red().apply { base = destino.base }
        errorPin = null
        errorConexion = null
        conectando = true

        viewModelScope.launch {
            try {
                val mazo = conIo { red.mazo(pin, soloPendientes = false) }
                guardarSesion(destino, pin)
                total = mazo.total
                resumen = resumenDe(mazo.total)
                pantalla = Pantalla.INICIO
            } catch (e: ErrorRed.Pin) {
                sesionVencida(avisar = avisar401)
            } catch (e: Exception) {
                errorConexion = "El Kindle no responde. Revisá que Flashcards siga abierto."
                if (reintentar) {
                    // La IP pudo cambiar por DHCP: una búsqueda más y listo.
                    buscar()
                }
            } finally {
                conectando = false
            }
        }
    }

    /**
     * "Cambiar de Kindle": olvida la sesión, pide el PIN de nuevo y vuelve a
     * buscar en la red. Es lo que hay que tocar si se rotó el PIN desde el
     * panel del lector.
     */
    fun pedirPin() {
        busqueda?.cancel()
        pantalla = Pantalla.PIN
        pin = ""
        kindle = null
        errorPin = null
        errorConexion = null
        direccionManual = ""
        errorDireccion = null
        prefs.edit {
            remove(CLAVE_PIN)
            remove(CLAVE_HOST)
            remove(CLAVE_PUERTO)
            remove(CLAVE_DISPOSITIVO)
        }
        buscar()
    }

    private fun sesionVencida(avisar: Boolean) {
        pantalla = Pantalla.PIN
        pin = ""
        conectando = false
        buscando = false
        errorConexion = null
        errorPin = if (avisar) {
            "El PIN no es válido. Mirá el que muestra el Kindle."
        } else {
            // Al reabrir la app, un PIN viejo no es un error del usuario: solo
            // se le pide el nuevo, como hace la web.
            null
        }
        prefs.edit { remove(CLAVE_PIN) }
    }

    private fun guardarSesion(destino: Kindle, conPin: String) {
        kindle = destino
        prefs.edit {
            putString(CLAVE_HOST, destino.host)
            putInt(CLAVE_PUERTO, destino.puerto)
            putString(CLAVE_PIN, conPin)
            putString(CLAVE_DISPOSITIVO, destino.dispositivo)
        }
    }

    // --- dirección a mano -------------------------------------------------

    fun cambiarDireccion(texto: String) {
        direccionManual = texto
        errorDireccion = null

        // Si pegó la URL completa del panel del Kindle, el PIN viene adentro.
        pinDeUrl(texto)?.let {
            pin = it
            errorPin = null
        }
    }

    fun conectarManual() {
        val destino = normalizarDireccion(direccionManual)
        if (destino == null) {
            errorDireccion = "Escribí la dirección que muestra la pantalla del Kindle."
            return
        }

        direccionManual = destino.texto
        errorDireccion = null
        kindle = Kindle(destino.host, destino.puerto, dispositivo = null)
        conectar()
    }

    // --- inicio -----------------------------------------------------------

    fun cargarInicio(avisar401: Boolean = true) {
        pantalla = Pantalla.INICIO
        resumen = "Leyendo el vocabulario…"
        total = -1

        viewModelScope.launch {
            try {
                val mazo = conIo { red.mazo(pin, soloPendientes = false) }
                total = mazo.total
                resumen = resumenDe(mazo.total)
            } catch (e: ErrorRed.Pin) {
                sesionVencida(avisar401)
            } catch (e: Exception) {
                // El servidor se apaga solo a los 30 minutos sin uso. El PIN
                // guardado sigue sirviendo: se busca el Kindle de nuevo y se
                // entra sin escribirlo.
                resumen = "No se pudo leer el vocabulario."
                pantalla = Pantalla.PIN
                buscar()
            }
        }
    }

    fun cambiarSoloPendientes(valor: Boolean) {
        soloPendientes = valor
    }

    fun empezar() {
        if (cargandoMazo || total == 0) {
            return
        }
        cargandoMazo = true

        viewModelScope.launch {
            try {
                val mazo = conIo { red.mazo(pin, soloPendientes) }
                if (mazo.palabras.isEmpty()) {
                    resumen = "No hay palabras para repasar con ese filtro."
                    return@launch
                }

                repaso = EstadoRepaso(cartas = mezclar(mazo.palabras))
                pantalla = Pantalla.REPASO
            } catch (e: ErrorRed.Pin) {
                sesionVencida(avisar = true)
            } catch (e: Exception) {
                // La web tampoco dice nada más acá: deja el botón como estaba.
            } finally {
                cargandoMazo = false
            }
        }
    }

    fun volverInicio() {
        cargarInicio()
    }

    fun otraRonda() {
        empezar()
    }

    // --- repaso -----------------------------------------------------------

    fun voltear() {
        if (pantalla != Pantalla.REPASO) {
            return
        }
        val carta = repaso.carta ?: return
        val nueva = !repaso.volteada
        repaso = repaso.copy(volteada = nueva)

        if (nueva) {
            pedirDefinicion(carta)
        }
    }

    private fun pedirDefinicion(carta: Carta) {
        if (carta.definicion != null || carta.sinResultado || carta.consultando) {
            return
        }

        actualizarCarta(carta.palabra) {
            it.copy(consultando = true, errorDefinicion = null)
        }

        viewModelScope.launch {
            try {
                val resultado = conIo { red.definir(pin, carta.palabra) }
                actualizarCarta(carta.palabra) { actual ->
                    if (resultado.definicion != null) {
                        actual.copy(
                            definicion = resultado.definicion,
                            diccionario = resultado.diccionario,
                            otras = resultado.otras,
                            consultando = false,
                            errorDefinicion = null,
                        )
                    } else {
                        actual.copy(sinResultado = true, consultando = false)
                    }
                }
            } catch (e: ErrorRed.SinDiccionarios) {
                actualizarCarta(carta.palabra) {
                    it.copy(consultando = false, errorDefinicion = ErrorDefinicion.SIN_DICCIONARIOS)
                }
            } catch (e: Exception) {
                // Un 401 acá no manda a la pantalla de PIN: la web tampoco lo
                // hace y la ronda no se tiene que cortar por el diccionario.
                actualizarCarta(carta.palabra) {
                    it.copy(consultando = false, errorDefinicion = ErrorDefinicion.OTRO)
                }
            }
        }
    }

    fun responder(sabia: Boolean) {
        if (pantalla != Pantalla.REPASO) {
            return
        }
        val carta = repaso.carta ?: return

        repaso = repaso.copy(
            sabidas = repaso.sabidas + if (sabia) 1 else 0,
            falladas = repaso.falladas + if (sabia) 0 else 1,
        )

        // Se manda sin bloquear: si falla, el repaso sigue. Si la respuesta no
        // llegó al Vocabulary Builder, se cuenta para avisarlo al final.
        viewModelScope.launch {
            try {
                val resultado = conIo { red.progreso(pin, carta.palabra, sabia) }
                if (!resultado.kindle) {
                    contarSinKindle()
                }
            } catch (e: Exception) {
                contarSinKindle()
            }
        }

        avanzar()
    }

    private fun contarSinKindle() {
        repaso = repaso.copy(sinKindle = repaso.sinKindle + 1)
    }

    private fun avanzar() {
        val siguiente = repaso.copy(indice = repaso.indice + 1, volteada = false)
        repaso = siguiente
        if (siguiente.indice >= siguiente.cartas.size) {
            pantalla = Pantalla.FIN
        }
    }

    private fun actualizarCarta(palabra: String, cambio: (Carta) -> Carta) {
        val lista = repaso.cartas.map { carta ->
            if (carta.palabra == palabra) cambio(carta) else carta
        }
        repaso = repaso.copy(cartas = lista)
    }

    private fun resumenDe(cantidad: Int): String = when (cantidad) {
        0 -> "No hay palabras guardadas todavía."
        1 -> "Hay 1 palabra guardada."
        else -> "Hay $cantidad palabras guardadas."
    }

    /**
     * Fisher-Yates, igual que la web. El mazo del Kindle viene ordenado por
     * fecha de vencimiento y repasar siempre en el mismo orden sería una
     * trampa.
     */
    private fun mezclar(lista: List<Carta>): List<Carta> {
        val copia = lista.toMutableList()
        for (i in copia.lastIndex downTo 1) {
            val j = Random.nextInt(i + 1)
            val temporal = copia[i]
            copia[i] = copia[j]
            copia[j] = temporal
        }
        return copia
    }

    private suspend fun <T> conIo(bloque: () -> T): T = withContext(Dispatchers.IO) { bloque() }

    private companion object {
        const val CLAVE_HOST = "host"
        const val CLAVE_PUERTO = "puerto"
        const val CLAVE_PIN = "pin"
        const val CLAVE_DISPOSITIVO = "dispositivo"
    }
}
