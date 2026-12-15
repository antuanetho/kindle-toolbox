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

enum class Pantalla {
    PIN, INICIO, REPASO, ENTRE_TANDAS, FIN, AJUSTES, MAZOS, PALABRAS
}

/**
 * Una ronda de repaso.
 *
 * `decisiones[i]` guarda la respuesta de la tarjeta `i` (null = todavía no se
 * respondió). Así se puede volver atrás sin que los números mientan: las
 * tarjetas sabidas y falladas se cuentan desde ahí, no con contadores sueltos.
 *
 * Cuando el mazo es más grande que `tamanoTanda`, la ronda se reparte en
 * tandas y entre una y otra se muestra una evaluación.
 */
data class EstadoRepaso(
    val cartas: List<Carta> = emptyList(),
    val decisiones: List<Boolean?> = emptyList(),
    val indice: Int = 0,
    val sinKindle: Int = 0,
    val volteada: Boolean = false,
    val tamanoTanda: Int = 0,
    val tanda: Int = 1,
    val inicioTanda: Int = 0,
    val finTanda: Int = 0,
    val nombreMazo: String? = null,
    val faltantes: Int = 0,
) {
    val carta: Carta? get() = cartas.getOrNull(indice)
    val total: Int get() = cartas.size
    val respondidas: Int get() = decisiones.count { it != null }
    val sabidas: Int get() = decisiones.count { it == true }
    val falladas: Int get() = decisiones.count { it == false }

    /** El mazo se reparte en tandas solo si hay más tarjetas que el tamaño. */
    val enTandas: Boolean get() = tamanoTanda > 0 && cartas.size > tamanoTanda
    val totalTandas: Int
        get() = if (tamanoTanda <= 0) 1 else (cartas.size + tamanoTanda - 1) / tamanoTanda

    fun cartasEntre(desde: Int, hasta: Int): List<Carta> {
        val fin = hasta.coerceAtMost(cartas.size)
        if (desde < 0 || desde >= fin) {
            return emptyList()
        }
        return cartas.subList(desde, fin)
    }

    fun falladasEntre(desde: Int, hasta: Int): List<Carta> {
        val fin = hasta.coerceAtMost(cartas.size)
        val lista = ArrayList<Carta>()
        for (i in desde until fin) {
            if (decisiones.getOrNull(i) == false) {
                lista.add(cartas[i])
            }
        }
        return lista
    }

    fun falladasTodas(): List<Carta> =
        cartas.filterIndexed { i, _ -> decisiones.getOrNull(i) == false }
}

/**
 * El estado de la app: PIN -> inicio -> repaso -> fin, más los ajustes, la
 * lista de palabras y los mazos.
 *
 * La app no inventa endpoints: todo pasa por [Red], que habla la API de
 * docs/API.md. Lo único que resuelve sola es dónde está el Kindle.
 */
class RepasoViewModel(app: Application) : AndroidViewModel(app) {

    private val prefs = app.getSharedPreferences("toolbox", Context.MODE_PRIVATE)
    private val almacen = Almacen(app)
    private var red = Red()
    private var busqueda: Job? = null
    private var cargaInicial: Job? = null
    private var ultimoIntento = 0L

    var pantalla by mutableStateOf(Pantalla.PIN)
        private set

    /** A dónde vuelve el botón atrás desde los ajustes. */
    private var volverA = Pantalla.INICIO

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

    // --- copia local y sincronización -------------------------------------

    /** Ya hay palabras guardadas en el teléfono: se puede repasar sin Kindle. */
    var hayDatos by mutableStateOf(false)
        private set

    /** La última sincronización con el Kindle salió bien. */
    var conectado by mutableStateOf(false)
        private set

    var sincronizando by mutableStateOf(false)
        private set

    /** Timestamp Unix de la última sincronización completa. */
    var ultimaSync by mutableStateOf<Long?>(null)
        private set

    /** Respuestas guardadas que todavía no llegaron al Kindle. */
    var pendientes by mutableIntStateOf(0)
        private set

    var versionKindle by mutableStateOf<String?>(null)
        private set

    /** Definiciones guardadas para usar sin conexión. */
    var definicionesGuardadas by mutableIntStateOf(0)
        private set

    var definicionesFaltantes by mutableIntStateOf(0)
        private set

    /** Avance de la descarga en curso: definiciones hechas en esta pasada. */
    var definicionesHechas by mutableIntStateOf(0)
        private set

    var definicionesQuedan by mutableIntStateOf(0)
        private set

    var bajandoDefiniciones by mutableStateOf(false)
        private set

    @Volatile
    private var cancelarDescarga = false

    /** Cuántas palabras hay en total en la copia local. */
    private var palabrasGuardadas = 0

    var repaso by mutableStateOf(EstadoRepaso())
        private set

    // --- mazos y ajustes --------------------------------------------------

    var mazos by mutableStateOf<List<MazoResumen>>(emptyList())
        private set

    /** Mazo elegido en el inicio para repasar. */
    var mazoSeleccionado by mutableStateOf("todas")
        private set

    /** Tamaño de tanda. 0 = repasar todo de una. */
    var tamanoTanda by mutableIntStateOf(10)
        private set

    var ordenLista by mutableStateOf("alfabetico")
        private set

    var libroFiltro by mutableStateOf<String?>(null)
        private set

    /** El filtro "Sin libro" no es un nombre: se pide aparte. */
    var soloSinLibro by mutableStateOf(false)
        private set

    var palabrasLista by mutableStateOf<List<PalabraResumen>>(emptyList())
        private set

    var libros by mutableStateOf<List<Libro>>(emptyList())
        private set

    var librosTodos by mutableStateOf<List<Libro>>(emptyList())
        private set

    var mazoDeLista by mutableStateOf("todas")
        private set

    var nombreLista by mutableStateOf("Todas las palabras")
        private set

    var totalLista by mutableIntStateOf(0)
        private set

    var paginaLista by mutableIntStateOf(0)
        private set

    var paginasLista by mutableIntStateOf(0)
        private set

    var cargandoLista by mutableStateOf(false)
        private set

    var trabajando by mutableStateOf(false)
        private set

    /** Último aviso ("Mazo creado", "PIN nuevo"...). */
    var mensaje by mutableStateOf<String?>(null)
        private set

    var errorAjustes by mutableStateOf<String?>(null)
        private set

    init {
        mazoSeleccionado = prefs.getString(CLAVE_MAZO, "todas") ?: "todas"
        tamanoTanda = prefs.getInt(CLAVE_TANDA, 10)
        ordenLista = prefs.getString(CLAVE_ORDEN, "alfabetico") ?: "alfabetico"
        recordarSesion()

        // La copia local se lee una vez al arrancar: si hay datos, la app
        // puede entrar y repasar aunque el Kindle esté apagado.
        cargaInicial = viewModelScope.launch {
            val local = leerLocal()
            hayDatos = local.hay
            mazos = local.mazos
            ultimaSync = local.ultima
            pendientes = local.pendientes
            versionKindle = local.version
            definicionesFaltantes = local.sinDefinicion
            definicionesGuardadas = (local.palabras - local.sinDefinicion).coerceAtLeast(0)
            if (local.hay) {
                aplicarResumen(local.mazos, local.palabras)
            }
        }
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
        val recordado = Kindle(
            host = host,
            puerto = prefs.getInt(CLAVE_PUERTO, 8899),
            dispositivo = prefs.getString(CLAVE_DISPOSITIVO, null),
        )
        kindle = recordado
        red = Red().apply { base = recordado.base }
    }

    /**
     * Se llama al abrir la actividad y cuando el usuario responde el diálogo
     * del permiso de red local (obligatorio desde Android 17).
     *
     * Primero se espera la lectura de la copia local: si ya hay datos, se
     * entra sin tocar la red y la sincronización va de fondo. Solo si no hay
     * nada guardado se pide conectar.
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

        viewModelScope.launch {
            cargaInicial?.join()
            if (pantalla != Pantalla.PIN || buscando || conectando) {
                return@launch
            }

            if (pin.length == 6 && kindle != null) {
                if (hayDatos) {
                    entrarSinConexion()
                    sincronizar(silencioso = true)
                } else {
                    conectar(avisar401 = false, reintentar = true)
                }
            } else {
                buscar()
            }
        }
    }

    /**
     * Entra a la app con lo que ya está guardado. Es el camino cuando el
     * Kindle está apagado, guardado o en otra red.
     */
    fun entrarSinConexion() {
        if (!hayDatos) {
            errorConexion = "Todavía no hay palabras guardadas. Conectá el Kindle una vez."
            return
        }
        errorConexion = null
        pantalla = Pantalla.INICIO
        cargarInicio(avisar401 = false)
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
                val estado = conIo { red.estado(pin) }
                guardarSesion(destino, pin)
                conectado = true
                total = estado.palabras
                resumen = resumenDe(estado.palabras)
                pantalla = Pantalla.INICIO
                // La copia local se arma recién acá. Sin esto no se puede
                // repasar cuando el Kindle se apaga.
                sincronizar(silencioso = true)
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
        conectado = false
        errorPin = null
        errorConexion = null
        direccionManual = ""
        errorDireccion = null
        mazos = emptyList()
        repaso = EstadoRepaso()
        mensaje = null
        errorAjustes = null
        prefs.edit {
            remove(CLAVE_PIN)
            remove(CLAVE_HOST)
            remove(CLAVE_PUERTO)
            remove(CLAVE_DISPOSITIVO)
        }
        // Los datos locales se conservan: si no aparece el Kindle, abajo está
        // el botón para entrar sin conexión.
        buscar()
    }

    private fun sesionVencida(avisar: Boolean) {
        pantalla = Pantalla.PIN
        pin = ""
        conectando = false
        buscando = false
        conectado = false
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
        red = Red().apply { base = destino.base }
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
        resumen = if (hayDatos) "Leyendo lo guardado…" else "Leyendo el vocabulario…"

        viewModelScope.launch {
            recargarLocal()
            // Si la última sincronización falló, se reintenta sola, pero sin
            // insistir en cada navegación.
            if (deberiaSincronizar()) {
                sincronizar(silencioso = true)
            }
        }
    }

    fun cambiarSoloPendientes(valor: Boolean) {
        soloPendientes = valor
    }

    fun elegirMazo(id: String) {
        mazoSeleccionado = id
        prefs.edit { putString(CLAVE_MAZO, id) }
        val elegido = mazos.firstOrNull { it.id == id }
        total = elegido?.palabras ?: total
        resumen = resumenDe(total, elegido?.nombre)
    }

    fun cambiarTamanoTanda(valor: Int) {
        tamanoTanda = valor
        prefs.edit { putInt(CLAVE_TANDA, valor) }
    }

    fun empezar() {
        if (cargandoMazo || total == 0) {
            return
        }
        cargandoMazo = true

        viewModelScope.launch {
            try {
                val mazo = withContext(Dispatchers.IO) {
                    almacen.mazo(mazoSeleccionado, soloPendientes)
                }
                if (mazo == null || mazo.palabras.isEmpty()) {
                    resumen = "No hay palabras para repasar con ese filtro."
                    return@launch
                }

                empezarCon(mezclar(mazo.palabras), mazo.nombre, mazo.faltantes)
            } catch (e: Exception) {
                errorAjustes = mensajeDe(e)
            } finally {
                cargandoMazo = false
            }
        }
    }

    private fun empezarCon(
        cartas: List<Carta>,
        nombre: String? = null,
        faltantes: Int = 0,
    ) {
        if (cartas.isEmpty()) {
            return
        }
        val tanda = if (tamanoTanda > 0 && cartas.size > tamanoTanda) tamanoTanda else 0
        repaso = EstadoRepaso(
            cartas = cartas,
            decisiones = List(cartas.size) { null },
            tamanoTanda = tanda,
            nombreMazo = nombre,
            faltantes = faltantes,
        )
        pantalla = Pantalla.REPASO
    }

    fun volverInicio() {
        cargarInicio()
    }

    fun otraRonda() {
        empezar()
    }

    /** Repasa un mazo guardado sin pasar por el inicio. */
    fun repasarMazo(id: String) {
        elegirMazo(id)
        empezar()
    }

    fun terminarRonda() {
        pantalla = Pantalla.FIN
    }

    /** Desde la evaluación de tanda, vuelve a la última tarjeta vista. */
    fun ultimaTarjeta() {
        if (pantalla != Pantalla.ENTRE_TANDAS) {
            return
        }
        val indice = (repaso.finTanda - 1).coerceAtLeast(0)
        repaso = repaso.copy(indice = indice, volteada = false)
        pantalla = Pantalla.REPASO
    }

    // --- repaso -----------------------------------------------------------

    fun voltear() {
        if (pantalla != Pantalla.REPASO && pantalla != Pantalla.ENTRE_TANDAS) {
            return
        }
        if (pantalla == Pantalla.ENTRE_TANDAS) {
            return
        }
        val carta = repaso.carta ?: return
        val nueva = !repaso.volteada
        repaso = repaso.copy(volteada = nueva)

        if (nueva) {
            pedirDefinicion(carta)
        }
    }

    /** Vuelve a la tarjeta anterior para verla o responderla otra vez. */
    fun anterior() {
        if (pantalla != Pantalla.REPASO && pantalla != Pantalla.ENTRE_TANDAS) {
            return
        }
        if (repaso.indice <= 0) {
            return
        }
        repaso = repaso.copy(indice = repaso.indice - 1, volteada = false)
        pantalla = Pantalla.REPASO
    }

    private fun pedirDefinicion(carta: Carta) {
        if (carta.definicion != null || carta.sinResultado || carta.consultando) {
            return
        }

        actualizarCarta(carta.palabra) {
            it.copy(consultando = true, errorDefinicion = null)
        }

        viewModelScope.launch {
            // Primero la copia del teléfono: en modo avión las definiciones
            // bajadas aparecen al instante.
            val guardada = withContext(Dispatchers.IO) { almacen.definicion(carta.palabra) }
            if (guardada != null) {
                aplicarDefinicion(carta.palabra, guardada)
                return@launch
            }

            if (!conectado || pin.length != 6 || red.base == null) {
                actualizarCarta(carta.palabra) {
                    it.copy(consultando = false, errorDefinicion = ErrorDefinicion.SIN_CONEXION)
                }
                return@launch
            }

            try {
                val resultado = conIo { red.definir(pin, carta.palabra) }
                withContext(Dispatchers.IO) {
                    almacen.guardarDefinicion(
                        carta.palabra,
                        Definicion(
                            definicion = resultado.definicion,
                            diccionario = resultado.diccionario,
                            otras = resultado.otras,
                            sinResultado = resultado.sinResultado,
                            palabra = carta.palabra,
                        ),
                    )
                }
                aplicarDefinicion(carta.palabra, resultado)
            } catch (e: ErrorRed.SinDiccionarios) {
                actualizarCarta(carta.palabra) {
                    it.copy(consultando = false, errorDefinicion = ErrorDefinicion.SIN_DICCIONARIOS)
                }
            } catch (e: Exception) {
                // Un 401 acá no manda a la pantalla de PIN: la web tampoco lo
                // hace y la ronda no se tiene que cortar por el diccionario.
                if (e is ErrorRed.Conexion) {
                    conectado = false
                }
                actualizarCarta(carta.palabra) {
                    it.copy(consultando = false, errorDefinicion = ErrorDefinicion.OTRO)
                }
            }
        }
    }

    private fun aplicarDefinicion(palabra: String, resultado: Definicion) {
        actualizarCarta(palabra) { actual ->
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
    }

    fun responder(sabia: Boolean) {
        if (pantalla != Pantalla.REPASO) {
            return
        }
        val carta = repaso.carta ?: return

        // Responder de nuevo una tarjeta a la que volviste es un repaso más:
        // se registra igual, y los números de la ronda se recalculan.
        val decisiones = repaso.decisiones.toMutableList()
        decisiones[repaso.indice] = sabia
        repaso = repaso.copy(decisiones = decisiones)

        // Primero se guarda en el teléfono: la respuesta no se pierde aunque
        // el Kindle esté apagado. Después se intenta mandar en el momento; si
        // no se puede, queda en la cola y viaja en la próxima sincronización.
        viewModelScope.launch {
            val enCola = withContext(Dispatchers.IO) {
                almacen.registrarRepaso(carta.palabra, sabia)
            }
            pendientes += 1

            if (!conectado || sincronizando || pin.length != 6) {
                return@launch
            }

            try {
                val resultado = conIo { red.progreso(pin, carta.palabra, sabia) }
                withContext(Dispatchers.IO) { almacen.borrarDeCola(enCola) }
                pendientes = (pendientes - 1).coerceAtLeast(0)
                if (!resultado.kindle) {
                    contarSinKindle()
                }
            } catch (e: Exception) {
                // Sigue en la cola. No se avisa nada: se manda al sincronizar.
            }
        }

        avanzar()
    }

    private fun contarSinKindle() {
        repaso = repaso.copy(sinKindle = repaso.sinKindle + 1)
    }

    private fun avanzar() {
        val siguiente = repaso.indice + 1
        if (siguiente >= repaso.total) {
            pantalla = Pantalla.FIN
            return
        }

        // Fin de tanda: se muestra la evaluación antes de seguir.
        if (repaso.enTandas && siguiente % repaso.tamanoTanda == 0) {
            repaso = repaso.copy(
                finTanda = siguiente,
                inicioTanda = siguiente - repaso.tamanoTanda,
                volteada = false,
            )
            pantalla = Pantalla.ENTRE_TANDAS
            return
        }

        repaso = repaso.copy(indice = siguiente, volteada = false)
    }

    fun seguirTanda() {
        val fin = repaso.finTanda
        if (fin >= repaso.total) {
            pantalla = Pantalla.FIN
            return
        }
        repaso = repaso.copy(
            indice = fin,
            inicioTanda = fin,
            tanda = repaso.tanda + 1,
            finTanda = 0,
            volteada = false,
        )
        pantalla = Pantalla.REPASO
    }

    /** Repite solo las falladas de la tanda que acaba de terminar. */
    fun repetirTanda() {
        val falladas = repaso.falladasEntre(repaso.inicioTanda, repaso.finTanda)
        if (falladas.isEmpty()) {
            mensaje = "No fallaste ninguna en esta tanda."
            return
        }
        val tanda = if (repaso.tamanoTanda > 0) {
            (repaso.finTanda + repaso.tamanoTanda - 1) / repaso.tamanoTanda
        } else {
            1
        }
        empezarCon(falladas, "Falladas de la tanda $tanda")
    }

    fun repetirFalladas() {
        val falladas = repaso.falladasTodas()
        if (falladas.isEmpty()) {
            mensaje = "No fallaste ninguna palabra en esta ronda."
            return
        }
        empezarCon(falladas, "Falladas de esta ronda")
    }

    // --- ajustes, palabras y mazos ----------------------------------------

    fun abrirAjustes() {
        mensaje = null
        errorAjustes = null
        volverA = Pantalla.INICIO
        pantalla = Pantalla.AJUSTES
        cargarMazos()
        cargarLibros()
        refrescarDefiniciones()
    }

    fun abrirMazos() {
        mensaje = null
        errorAjustes = null
        volverA = Pantalla.AJUSTES
        pantalla = Pantalla.MAZOS
        cargarMazos()
        cargarLibros()
        refrescarDefiniciones()
    }

    fun abrirPalabras(mazo: String) {
        mensaje = null
        errorAjustes = null
        mazoDeLista = mazo
        libroFiltro = null
        soloSinLibro = false
        ordenLista = if (mazo == "todas") {
            prefs.getString(CLAVE_ORDEN, "alfabetico") ?: "alfabetico"
        } else {
            "mazo"
        }
        volverA = if (pantalla == Pantalla.MAZOS) Pantalla.MAZOS else Pantalla.AJUSTES
        pantalla = Pantalla.PALABRAS
        cargarPalabras(pagina = 1, acumular = false)
    }

    /** Botón atrás (gesto del sistema y botones de la pantalla). */
    fun atras() {
        when (pantalla) {
            Pantalla.INICIO, Pantalla.AJUSTES, Pantalla.REPASO,
            Pantalla.ENTRE_TANDAS, Pantalla.FIN,
            -> cargarInicio()
            Pantalla.MAZOS, Pantalla.PALABRAS -> {
                if (volverA == Pantalla.MAZOS) {
                    abrirMazos()
                } else {
                    abrirAjustes()
                }
            }
            Pantalla.PIN -> Unit
        }
    }

    fun limpiarMensaje() {
        mensaje = null
        errorAjustes = null
    }

    private fun cargarMazos() {
        viewModelScope.launch {
            val lista = withContext(Dispatchers.IO) { almacen.listaMazos() }
            mazos = lista
            if (lista.none { it.id == mazoSeleccionado }) {
                mazoSeleccionado = lista.firstOrNull()?.id ?: "todas"
                prefs.edit { putString(CLAVE_MAZO, mazoSeleccionado) }
            }
        }
    }

    private fun cargarLibros() {
        viewModelScope.launch {
            val pagina = withContext(Dispatchers.IO) {
                almacen.pagina("todas", "alfabetico", null, false, 1, 1)
            }
            librosTodos = pagina?.libros ?: emptyList()
        }
    }

    fun cambiarOrdenLista(orden: String) {
        ordenLista = orden
        if (mazoDeLista == "todas") {
            prefs.edit { putString(CLAVE_ORDEN, orden) }
        }
        cargarPalabras(pagina = 1, acumular = false)
    }

    fun filtrarLibro(libro: String?) {
        libroFiltro = libro
        soloSinLibro = false
        cargarPalabras(pagina = 1, acumular = false)
    }

    fun filtrarSinLibro() {
        libroFiltro = null
        soloSinLibro = true
        cargarPalabras(pagina = 1, acumular = false)
    }

    fun cargarMas() {
        if (cargandoLista || paginaLista >= paginasLista) {
            return
        }
        cargarPalabras(pagina = paginaLista + 1, acumular = true)
    }

    private fun cargarPalabras(pagina: Int, acumular: Boolean) {
        if (cargandoLista) {
            return
        }
        cargandoLista = true
        errorAjustes = null

        viewModelScope.launch {
            try {
                val resultado = withContext(Dispatchers.IO) {
                    almacen.pagina(
                        mazo = mazoDeLista,
                        orden = ordenLista,
                        libro = libroFiltro,
                        sinLibro = soloSinLibro,
                        pagina = pagina,
                        tamano = TAMANO_PAGINA,
                    )
                }
                if (resultado == null) {
                    errorAjustes = "Ese mazo ya no está en la copia local. Sincronizá de nuevo."
                    return@launch
                }
                nombreLista = resultado.nombre
                totalLista = resultado.total
                paginaLista = resultado.pagina
                paginasLista = resultado.paginas
                libros = resultado.libros
                palabrasLista = if (acumular) {
                    palabrasLista + resultado.palabras
                } else {
                    resultado.palabras
                }
            } catch (e: Exception) {
                errorAjustes = mensajeDe(e)
            } finally {
                cargandoLista = false
            }
        }
    }

    // --- acciones sobre mazos ---------------------------------------------

    fun crearMazoConErrores(nombre: String) {
        crearMazo(nombre = nombre, desde = "errores", libro = null, palabras = emptyList())
    }

    fun crearMazoConTodas(nombre: String) {
        crearMazo(nombre = nombre, desde = "todas", libro = null, palabras = emptyList())
    }

    fun crearMazoDeLibro(nombre: String, libro: String) {
        crearMazo(nombre = nombre, desde = "libro", libro = libro, palabras = emptyList())
    }

    fun crearMazoConFalladas(nombre: String) {
        val palabras = repaso.falladasTodas().map { it.palabra }
        if (palabras.isEmpty()) {
            mensaje = "No hay falladas para guardar."
            return
        }
        crearMazo(nombre = nombre, desde = null, libro = null, palabras = palabras)
    }

    private fun crearMazo(
        nombre: String,
        desde: String?,
        libro: String?,
        palabras: List<String>,
    ) {
        if (trabajando) {
            return
        }
        if (!conectado) {
            errorAjustes = "Para crear un mazo hace falta el Kindle. El repaso " +
                "sin conexión sigue funcionando."
            return
        }
        trabajando = true
        mensaje = null
        errorAjustes = null

        viewModelScope.launch {
            try {
                val mazo = conIo {
                    red.crearMazo(
                        pin = pin,
                        nombre = nombre,
                        desde = desde,
                        libro = libro,
                        palabras = palabras,
                        tamano = tamanoTanda.takeIf { it > 0 },
                    )
                }
                mensaje = "Mazo «${mazo.nombre}» creado con ${mazo.palabras} palabras."
                sincronizar(silencioso = true)
            } catch (e: ErrorRed.Pin) {
                sesionVencida(avisar = true)
            } catch (e: Exception) {
                errorAjustes = mensajeDe(e)
            } finally {
                trabajando = false
            }
        }
    }

    fun renombrarMazo(id: String, nombre: String) {
        editarMazo(id, nombre, tamano = null, aviso = "Mazo renombrado.")
    }

    fun cambiarTamanoDeMazo(id: String, tamano: Int) {
        editarMazo(id, nombre = null, tamano = tamano, aviso = "Tamaño de tanda guardado.")
    }

    private fun editarMazo(id: String, nombre: String?, tamano: Int?, aviso: String) {
        if (trabajando) {
            return
        }
        if (!conectado) {
            errorAjustes = "Para cambiar un mazo hace falta el Kindle. El repaso " +
                "sin conexión sigue funcionando."
            return
        }
        trabajando = true
        errorAjustes = null

        viewModelScope.launch {
            try {
                conIo { red.editarMazo(pin, id, nombre, tamano) }
                mensaje = aviso
                sincronizar(silencioso = true)
            } catch (e: ErrorRed.Pin) {
                sesionVencida(avisar = true)
            } catch (e: Exception) {
                errorAjustes = mensajeDe(e)
            } finally {
                trabajando = false
            }
        }
    }

    fun borrarMazo(id: String) {
        if (trabajando) {
            return
        }
        if (!conectado) {
            errorAjustes = "Para borrar un mazo hace falta el Kindle. El repaso " +
                "sin conexión sigue funcionando."
            return
        }
        trabajando = true
        errorAjustes = null

        viewModelScope.launch {
            try {
                conIo { red.borrarMazo(pin, id) }
                if (mazoSeleccionado == id) {
                    elegirMazo("todas")
                }
                mensaje = "Mazo borrado."
                sincronizar(silencioso = true)
            } catch (e: ErrorRed.Pin) {
                sesionVencida(avisar = true)
            } catch (e: Exception) {
                errorAjustes = mensajeDe(e)
            } finally {
                trabajando = false
            }
        }
    }

    // --- sincronización ---------------------------------------------------

    /**
     * Sube lo pendiente y baja una foto del Kindle. `silencioso` es el modo de
     * fondo: sin mensajes de éxito y sin pedir el PIN si algo falla.
     */
    fun sincronizar(silencioso: Boolean = false) {
        if (sincronizando) {
            return
        }
        val destino = kindle
        if (destino == null || pin.length != 6) {
            if (!silencioso) {
                errorAjustes = "Conectate al Kindle para sincronizar."
            }
            return
        }
        if (red.base == null) {
            red = Red().apply { base = destino.base }
        }

        sincronizando = true
        if (!silencioso) {
            errorAjustes = null
            mensaje = null
        }

        viewModelScope.launch {
            try {
                val resultado = withContext(Dispatchers.IO) {
                    Sincronizacion(red, almacen).sincronizar(pin)
                }
                conectado = true
                ultimaSync = resultado.cuando
                recargarLocal()

                if (!silencioso) {
                    mensaje = if (resultado.subidas > 0) {
                        "Sincronizado: ${resultado.palabras} palabras y " +
                            "${resultado.subidas} respuestas enviadas."
                    } else {
                        "Sincronizado: ${resultado.palabras} palabras."
                    }
                }
                // Las palabras nuevas necesitan su definición para poder
                // repasarlas sin el Kindle. Se baja de a poco y se puede parar.
                descargarDefiniciones(avisar = !silencioso)
            } catch (e: ErrorRed.Pin) {
                sesionVencida(avisar = !silencioso)
            } catch (e: Exception) {
                conectado = false
                if (!silencioso) {
                    errorAjustes = mensajeDe(e)
                }
            } finally {
                sincronizando = false
            }
        }
    }

    /**
     * Baja definiciones para poder repasar sin conexión. Va de a lotes y se
     * puede detener: en el Kindle cada palabra nueva lanza `sdcv`.
     */
    fun descargarDefiniciones(avisar: Boolean = true) {
        if (bajandoDefiniciones) {
            return
        }
        val destino = kindle
        if (destino == null || pin.length != 6) {
            if (avisar) {
                errorAjustes = "Conectate al Kindle para descargar definiciones."
            }
            return
        }
        if (red.base == null) {
            red = Red().apply { base = destino.base }
        }

        bajandoDefiniciones = true
        cancelarDescarga = false
        if (avisar) {
            errorAjustes = null
        }

        viewModelScope.launch {
            try {
                val cuantas = withContext(Dispatchers.IO) {
                    Sincronizacion(red, almacen).descargarDefiniciones(
                        pin = pin,
                        alAvanzar = { hechas, quedan ->
                            viewModelScope.launch {
                                definicionesHechas = hechas
                                definicionesQuedan = quedan
                                definicionesGuardadas =
                                    (palabrasGuardadas - quedan).coerceAtLeast(0)
                            }
                        },
                        cancelado = { cancelarDescarga },
                    )
                }
                definicionesQuedan = withContext(Dispatchers.IO) {
                    almacen.contarSinDefinicion()
                }
                definicionesGuardadas = (palabrasGuardadas - definicionesQuedan)
                    .coerceAtLeast(0)
                if (avisar) {
                    mensaje = when {
                        cuantas == 0 && cancelarDescarga -> "Descarga detenida."
                        cuantas > 0 -> "Se guardaron $cuantas definiciones para usar sin conexión."
                        else -> mensaje
                    }
                }
            } catch (e: ErrorRed.SinDiccionarios) {
                if (avisar) {
                    errorAjustes = "El Kindle no tiene diccionarios instalados."
                }
            } catch (e: ErrorRed.Rechazo) {
                if (avisar) {
                    errorAjustes = "Actualizá el plugin del Kindle a la versión 0.8.0 " +
                        "para poder descargar definiciones."
                }
            } catch (e: Exception) {
                if (avisar) {
                    errorAjustes = "No se pudieron descargar las definiciones. ${mensajeDe(e)}"
                }
            } finally {
                bajandoDefiniciones = false
            }
        }
    }

    fun detenerDefiniciones() {
        cancelarDescarga = true
    }

    private fun refrescarDefiniciones() {
        viewModelScope.launch {
            val quedan = withContext(Dispatchers.IO) { almacen.contarSinDefinicion() }
            definicionesFaltantes = quedan
            definicionesGuardadas = (palabrasGuardadas - quedan).coerceAtLeast(0)
            if (quedan > 0 || !bajandoDefiniciones) {
                definicionesHechas = 0
            }
        }
    }

    /** Reintenta solo cada tanto, para no golpear el Kindle en cada pantalla. */
    private fun deberiaSincronizar(): Boolean {
        if (sincronizando || conectado) {
            return false
        }
        if (pin.length != 6 || kindle == null) {
            return false
        }
        val ahora = System.currentTimeMillis()
        if (ahora - ultimoIntento < 30_000) {
            return false
        }
        ultimoIntento = ahora
        return true
    }

    private suspend fun recargarLocal() {
        val local = leerLocal()
        hayDatos = local.hay
        mazos = local.mazos
        ultimaSync = local.ultima
        pendientes = local.pendientes
        versionKindle = local.version
        definicionesFaltantes = local.sinDefinicion
        definicionesGuardadas = (local.palabras - local.sinDefinicion).coerceAtLeast(0)
        aplicarResumen(local.mazos, local.palabras)
    }

    private suspend fun leerLocal(): EstadoLocal = withContext(Dispatchers.IO) {
        EstadoLocal(
            hay = almacen.hayPalabras(),
            mazos = almacen.listaMazos(),
            palabras = almacen.contarPalabras(),
            ultima = almacen.ultimaSincronizacion(),
            pendientes = almacen.pendientes(),
            version = almacen.versionServidor(),
            sinDefinicion = almacen.contarSinDefinicion(),
        )
    }

    private fun aplicarResumen(lista: List<MazoResumen>, palabras: Int) {
        palabrasGuardadas = palabras
        if (lista.isEmpty()) {
            total = palabras
            resumen = resumenDe(palabras)
            return
        }
        if (lista.none { it.id == mazoSeleccionado }) {
            mazoSeleccionado = lista.firstOrNull()?.id ?: "todas"
            prefs.edit { putString(CLAVE_MAZO, mazoSeleccionado) }
        }
        val elegido = lista.firstOrNull { it.id == mazoSeleccionado }
        total = elegido?.palabras ?: palabras
        resumen = resumenDe(total, elegido?.nombre)
    }

    private data class EstadoLocal(
        val hay: Boolean,
        val mazos: List<MazoResumen>,
        val palabras: Int,
        val ultima: Long?,
        val pendientes: Int,
        val version: String?,
        val sinDefinicion: Int,
    )

    private fun actualizarCarta(palabra: String, cambio: (Carta) -> Carta) {
        val lista = repaso.cartas.map { carta ->
            if (carta.palabra == palabra) cambio(carta) else carta
        }
        repaso = repaso.copy(cartas = lista)
    }

    private fun resumenDe(tamano: Int, nombre: String? = null): String {
        val cuantas = when (tamano) {
            0 -> "No hay palabras guardadas todavía."
            1 -> "Hay 1 palabra guardada."
            else -> "Hay $tamano palabras guardadas."
        }
        if (nombre == null || tamano == 0) {
            return cuantas
        }
        return "$nombre: $tamano palabras."
    }

    private fun mensajeDe(error: Exception): String = when (error) {
        is ErrorRed.Rechazo -> error.motivo
        is ErrorRed.Conexion -> "El Kindle no responde. Revisá que Flashcards siga abierto."
        is ErrorRed.Pin -> "El PIN no es válido. Mirá el que muestra el Kindle."
        is ErrorRed.SinDiccionarios -> "No hay diccionarios instalados en el Kindle."
        else -> "No se pudo completar la operación. Probá de nuevo."
    }

    /**
     * Fisher-Yates, igual que la web. El mazo del Kindle viene ordenado por
     * fecha de vencimiento y repasar siempre en el mismo orden sería una
     * trampa. El orden alfabético se usa para las listas, no para repasar.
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
        const val CLAVE_MAZO = "mazo"
        const val CLAVE_TANDA = "tanda"
        const val CLAVE_ORDEN = "orden"
        const val TAMANO_PAGINA = 50
    }
}
