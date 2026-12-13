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
 * La única diferencia de fondo es que acá también hace falta la dirección del
 * Kindle: un navegador la sabe por la URL, una app nativa no.
 */
class RepasoViewModel(app: Application) : AndroidViewModel(app) {

    private val prefs = app.getSharedPreferences("toolbox", Context.MODE_PRIVATE)
    private var red = Red()

    var pantalla by mutableStateOf(Pantalla.PIN)
        private set

    var direccion by mutableStateOf(prefs.getString(CLAVE_DIRECCION, "").orEmpty())
        private set

    var pin by mutableStateOf("")
        private set

    var errorPin by mutableStateOf<String?>(null)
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
        reanudarSesion()
    }

    // --- sesión ---------------------------------------------------------

    /**
     * Si hay dirección y PIN guardados, se entra directo. Es el equivalente
     * del `localStorage` de la web, con una diferencia: acá los dos hacen
     * falta, y si el Kindle cambió de PIN la primera lectura lo va a detectar.
     */
    private fun reanudarSesion() {
        val guardada = prefs.getString(CLAVE_DIRECCION, null) ?: return
        val pinGuardado = prefs.getString(CLAVE_PIN, null) ?: return
        if (pinGuardado.length != 6 || normalizarDireccion(guardada) == null) {
            return
        }

        direccion = guardada
        pin = pinGuardado
        conectar(avisar = false)
    }

    fun cambiarDireccion(texto: String) {
        direccion = texto
        errorDireccion = null

        // Si pegó la URL completa del panel del Kindle, el PIN viene adentro.
        pinDeUrl(texto)?.let {
            pin = it
            errorPin = null
        }
    }

    fun cambiarPin(texto: String) {
        pin = texto.filter { it.isDigit() }.take(6)
        errorPin = null
    }

    fun conectar(avisar: Boolean = true) {
        if (pin.length != 6) {
            errorPin = "El PIN tiene 6 dígitos."
            return
        }

        val destino = normalizarDireccion(direccion)
        if (destino == null) {
            errorDireccion = "Escribí la dirección que muestra la pantalla del Kindle."
            return
        }

        direccion = destino.texto
        errorPin = null
        errorDireccion = null
        red = Red().apply { base = destino.base }

        prefs.edit {
            putString(CLAVE_DIRECCION, destino.texto)
            putString(CLAVE_PIN, pin)
        }

        cargarInicio(avisar401 = avisar)
    }

    /** "Cambiar de Kindle": se pide el PIN otra vez y se olvida el guardado. */
    fun pedirPin() {
        pantalla = Pantalla.PIN
        pin = ""
        errorPin = null
        errorDireccion = null
        prefs.edit { remove(CLAVE_PIN) }
    }

    private fun sesionVencida(avisar: Boolean) {
        pantalla = Pantalla.PIN
        pin = ""
        errorPin = if (avisar) {
            "El PIN no es válido. Mirá el que muestra el Kindle."
        } else {
            // Al reabrir la app, un PIN viejo no es un error del usuario: solo
            // se le pide el nuevo, como hace la web.
            null
        }
        prefs.edit { remove(CLAVE_PIN) }
    }

    // --- inicio ---------------------------------------------------------

    fun cargarInicio(avisar401: Boolean = true) {
        pantalla = Pantalla.INICIO
        resumen = "Leyendo el vocabulario…"
        total = -1

        viewModelScope.launch {
            try {
                val mazo = conIo { red.mazo(pin, soloPendientes = false) }
                total = mazo.total
                resumen = when (mazo.total) {
                    0 -> "No hay palabras guardadas todavía."
                    1 -> "Hay 1 palabra guardada."
                    else -> "Hay ${mazo.total} palabras guardadas."
                }
            } catch (e: ErrorRed.Pin) {
                sesionVencida(avisar401)
            } catch (e: Exception) {
                resumen = "No se pudo leer el vocabulario."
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

    // --- repaso ---------------------------------------------------------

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
        const val CLAVE_DIRECCION = "direccion"
        const val CLAVE_PIN = "pin"
    }
}
