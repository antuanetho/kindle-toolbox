package com.antuanetho.toolbox

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray

/**
 * Copia local de todo lo que la app necesita para repasar sin el Kindle.
 *
 * Es SQLite, que ya viene con Android: nada de dependencias nuevas. Acá se
 * guardan las tarjetas completas, los mazos, el progreso propio y las
 * definiciones que se bajaron del diccionario. La red solo se usa para
 * sincronizar; una vez sincronizado, repasar funciona en modo avión.
 *
 * Todo este archivo bloquea: se llama siempre desde [kotlinx.coroutines.Dispatchers.IO].
 */
class Almacen(context: Context) :
    SQLiteOpenHelper(context.applicationContext, NOMBRE, null, VERSION) {

    // --- ciclo de vida ----------------------------------------------------

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE palabras (
                palabra TEXT PRIMARY KEY,
                libro TEXT,
                resaltado TEXT,
                antes TEXT,
                despues TEXT,
                creada INTEGER NOT NULL DEFAULT 0,
                vence INTEGER NOT NULL DEFAULT 0,
                repasos INTEGER NOT NULL DEFAULT 0,
                racha INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE mazos (
                id TEXT PRIMARY KEY,
                nombre TEXT NOT NULL,
                tipo TEXT NOT NULL,
                fijo INTEGER NOT NULL DEFAULT 0,
                tamano INTEGER NOT NULL DEFAULT 0,
                libro TEXT,
                palabras TEXT,
                faltantes INTEGER NOT NULL DEFAULT 0,
                posicion INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE progreso (
                palabra TEXT PRIMARY KEY,
                sabidas INTEGER NOT NULL DEFAULT 0,
                falladas INTEGER NOT NULL DEFAULT 0,
                ultima INTEGER NOT NULL DEFAULT 0,
                ultima_sabia INTEGER
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE definiciones (
                palabra TEXT PRIMARY KEY,
                definicion TEXT,
                diccionario TEXT,
                otras INTEGER,
                sin_resultado INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE cola (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                palabra TEXT NOT NULL,
                sabia INTEGER NOT NULL,
                fecha INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE TABLE meta (clave TEXT PRIMARY KEY, valor TEXT)")
    }

    override fun onUpgrade(db: SQLiteDatabase, versionVieja: Int, versionNueva: Int) {
        // La copia es descartable: se vuelve a bajar entera en la próxima
        // sincronización. Así no hay migraciones que se puedan romper.
        if (versionVieja < VERSION) {
            db.execSQL("DROP TABLE IF EXISTS palabras")
            db.execSQL("DROP TABLE IF EXISTS mazos")
            db.execSQL("DROP TABLE IF EXISTS progreso")
            db.execSQL("DROP TABLE IF EXISTS definiciones")
            db.execSQL("DROP TABLE IF EXISTS cola")
            db.execSQL("DROP TABLE IF EXISTS meta")
            onCreate(db)
        }
    }

    // --- lectura ----------------------------------------------------------

    fun hayPalabras(): Boolean = contarPalabras() > 0

    fun contarPalabras(): Int =
        readableDatabase.rawQuery("SELECT COUNT(*) FROM palabras", null).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }

    fun ultimaSincronizacion(): Long? =
        leerMeta(CLAVE_ULTIMA_SYNC)?.toLongOrNull()

    fun versionServidor(): String? = leerMeta(CLAVE_VERSION)

    /** Cuántas respuestas quedaron guardadas esperando viajar al Kindle. */
    fun pendientes(): Int =
        readableDatabase.rawQuery("SELECT COUNT(*) FROM cola", null).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }

    fun cola(): List<RepasoPendiente> {
        val lista = ArrayList<RepasoPendiente>()
        readableDatabase.rawQuery(
            "SELECT id, palabra, sabia, fecha FROM cola ORDER BY id",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                lista.add(
                    RepasoPendiente(
                        id = c.getLong(0),
                        palabra = c.getString(1),
                        sabia = c.getInt(2) == 1,
                        fecha = c.getLong(3),
                    ),
                )
            }
        }
        return lista
    }

    fun definicion(palabra: String): Definicion? =
        readableDatabase.rawQuery(
            "SELECT palabra, definicion, diccionario, otras, sin_resultado " +
                "FROM definiciones WHERE palabra = ?",
            arrayOf(palabra),
        ).use { c ->
            if (!c.moveToFirst()) {
                return null
            }
            Definicion(
                palabra = c.getString(0),
                definicion = c.textoONulo(1),
                diccionario = c.textoONulo(2),
                otras = if (c.isNull(3)) null else c.getInt(3),
                sinResultado = c.getInt(4) == 1,
            )
        }

    fun contarSinDefinicion(): Int =
        readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM palabras p LEFT JOIN definiciones d " +
                "ON d.palabra = p.palabra WHERE d.palabra IS NULL",
            null,
        ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    /**
     * Palabras que todavía no tienen definición guardada, empezando por las
     * que vencen antes. Si se pasa un mazo, se limita a sus palabras.
     */
    fun palabrasSinDefinicion(limite: Int, mazo: String? = null): List<String> {
        val consulta = StringBuilder(
            "SELECT p.palabra FROM palabras p LEFT JOIN definiciones d " +
                "ON d.palabra = p.palabra WHERE d.palabra IS NULL",
        )
        val argumentos = ArrayList<String>()

        if (!mazo.isNullOrBlank() && mazo != MAZO_TODAS && mazo != MAZO_ERRORES) {
            val miembros = mazoGuardado(mazo)?.palabras ?: return emptyList()
            if (miembros.isEmpty()) {
                return emptyList()
            }
            consulta.append(" AND p.palabra IN (")
            consulta.append(miembros.joinToString(",") { "?" })
            consulta.append(")")
            argumentos.addAll(miembros)
        } else if (mazo == MAZO_ERRORES) {
            consulta.append(
                " AND p.palabra IN (SELECT g.palabra FROM progreso g " +
                    "WHERE g.ultima_sabia = 0 OR " +
                    "(g.ultima_sabia IS NULL AND g.falladas > 0))",
            )
        }

        consulta.append(" ORDER BY p.vence ASC, p.palabra COLLATE NOCASE ASC LIMIT ?")
        argumentos.add(limite.toString())

        val lista = ArrayList<String>()
        readableDatabase.rawQuery(consulta.toString(), argumentos.toTypedArray()).use { c ->
            while (c.moveToNext()) {
                lista.add(c.getString(0))
            }
        }
        return lista
    }

    fun listaMazos(): List<MazoResumen> {
        val palabras = contarPalabras()
        val errores = contarErrores()
        val lista = ArrayList<MazoResumen>()
        lista.add(
            MazoResumen(
                id = MAZO_TODAS,
                nombre = "Todas las palabras",
                tipo = "todas",
                palabras = palabras,
                tamano = 0,
                fijo = true,
            ),
        )
        lista.add(
            MazoResumen(
                id = MAZO_ERRORES,
                nombre = "Mis errores",
                tipo = "errores",
                palabras = errores,
                tamano = 0,
                fijo = true,
            ),
        )

        readableDatabase.rawQuery(
            "SELECT id, nombre, tipo, fijo, tamano, libro, palabras " +
                "FROM mazos WHERE tipo = 'guardado' ORDER BY posicion, id",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                val miembros = leerLista(c.getString(6))
                lista.add(
                    MazoResumen(
                        id = c.getString(0),
                        nombre = c.getString(1),
                        tipo = c.getString(2),
                        palabras = miembros.size,
                        tamano = c.getInt(4),
                        fijo = c.getInt(3) == 1,
                        libro = c.textoONulo(5),
                    ),
                )
            }
        }
        return lista
    }

    fun contarErrores(): Int =
        readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM palabras p INNER JOIN progreso g " +
                "ON g.palabra = p.palabra WHERE g.ultima_sabia = 0 OR " +
                "(g.ultima_sabia IS NULL AND g.falladas > 0)",
            null,
        ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    /**
     * El mazo completo, listo para repasar. Devuelve `null` solo si el id no
     * existe (por ejemplo, un mazo borrado en el Kindle y todavía no
     * sincronizado).
     */
    fun mazo(id: String, soloPendientes: Boolean): Mazo? {
        val resumen = listaMazos().firstOrNull { it.id == id } ?: return null

        val cartas = when (id) {
            MAZO_TODAS -> todasLasCartas().values.toList()
            MAZO_ERRORES -> cartasDeErrores()
            else -> cartasDeMazoGuardado(id)
        }

        val filtradas = if (soloPendientes) {
            val ahora = ahora()
            cartas.filter { it.vence <= ahora }
        } else {
            cartas
        }

        val conDefiniciones = adjuntarDefiniciones(filtradas)

        val faltantes = if (id == MAZO_TODAS || id == MAZO_ERRORES) {
            0
        } else {
            mazoGuardado(id)?.faltantes ?: 0
        }

        return Mazo(
            total = conDefiniciones.size,
            palabras = conDefiniciones,
            nombre = resumen.nombre,
            faltantes = faltantes,
        )
    }

    /**
     * Una página de la lista de palabras, con los mismos órdenes y filtros que
     * `GET /api/palabras` (docs/API.md). Se ordena en memoria: el techo son
     * [LIMITE_PALABRAS] palabras y así el código queda igual de simple que el
     * del servidor.
     */
    fun pagina(
        mazo: String,
        orden: String,
        libro: String?,
        sinLibro: Boolean,
        pagina: Int,
        tamano: Int,
    ): PaginaPalabras? {
        val resumen = listaMazos().firstOrNull { it.id == mazo } ?: return null
        val cartas = when (mazo) {
            MAZO_TODAS -> todasLasCartas().values.toList()
            MAZO_ERRORES -> cartasDeErrores()
            else -> cartasDeMazoGuardado(mazo)
        }

        val libros = Consultas.libros(cartas)

        val filtradas = cartas.filter { carta ->
            when {
                libro != null -> carta.libro == libro
                sinLibro -> carta.libro == null
                else -> true
            }
        }

        val ordenadas = Consultas.ordenar(filtradas, orden, mazo)
        val total = ordenadas.size
        val paginas = if (tamano <= 0) 0 else (total + tamano - 1) / tamano
        val desde = ((pagina - 1).coerceAtLeast(0)) * tamano
        val hasta = (desde + tamano).coerceAtMost(total)
        val trozo = if (desde < 0 || desde >= total) emptyList() else ordenadas.subList(desde, hasta)

        return PaginaPalabras(
            mazo = mazo,
            nombre = resumen.nombre,
            orden = orden,
            pagina = pagina,
            paginas = paginas,
            total = total,
            libros = libros,
            palabras = trozo.map {
                PalabraResumen(
                    palabra = it.palabra,
                    libro = it.libro,
                    repasos = it.repasos,
                    racha = it.racha,
                )
            },
        )
    }

    // --- escritura --------------------------------------------------------

    /**
     * Reemplaza la copia local con una foto del Kindle. La cola de respuestas
     * pendientes no se toca: se vacía antes de llamar a esto.
     */
    fun reemplazarTodo(
        cartas: List<Carta>,
        mazos: List<MazoResumen>,
        miembros: Map<String, List<String>>,
        faltantes: Map<String, Int>,
        progreso: Map<String, EntradaProgreso>,
        version: String?,
        cuando: Long,
    ) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("palabras", null, null)
            db.delete("mazos", null, null)
            db.delete("progreso", null, null)

            for (carta in cartas) {
                insertarCarta(db, carta)
            }
            for ((i, mazo) in mazos.withIndex()) {
                insertarMazo(db, mazo, miembros[mazo.id] ?: emptyList(), faltantes[mazo.id] ?: 0, i)
            }
            for ((palabra, entrada) in progreso) {
                db.insertWithOnConflict(
                    "progreso",
                    null,
                    ContentValues().apply {
                        put("palabra", palabra)
                        put("sabidas", entrada.sabidas)
                        put("falladas", entrada.falladas)
                        put("ultima", entrada.ultima)
                        if (entrada.ultimaSabia == null) {
                            putNull("ultima_sabia")
                        } else {
                            put("ultima_sabia", if (entrada.ultimaSabia) 1 else 0)
                        }
                    },
                    SQLiteDatabase.CONFLICT_REPLACE,
                )
            }

            guardarMeta(db, CLAVE_ULTIMA_SYNC, cuando.toString())
            if (version != null) {
                guardarMeta(db, CLAVE_VERSION, version)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun guardarDefinicion(palabra: String, definicion: Definicion) {
        writableDatabase.insertWithOnConflict(
            "definiciones",
            null,
            ContentValues().apply {
                put("palabra", palabra)
                put("definicion", definicion.definicion)
                put("diccionario", definicion.diccionario)
                if (definicion.otras == null) putNull("otras") else put("otras", definicion.otras)
                put("sin_resultado", if (definicion.sinResultado) 1 else 0)
            },
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    /**
     * Guarda una respuesta y la deja en la cola para mandarla al Kindle.
     * Devuelve el id de la entrada en la cola.
     */
    fun registrarRepaso(palabra: String, sabia: Boolean): Long {
        val db = writableDatabase
        val ahora = ahora()
        db.beginTransaction()
        try {
            db.execSQL(
                "INSERT OR IGNORE INTO progreso (palabra, sabidas, falladas, ultima, ultima_sabia) " +
                    "VALUES (?, 0, 0, 0, NULL)",
                arrayOf(palabra),
            )
            if (sabia) {
                db.execSQL(
                    "UPDATE progreso SET sabidas = sabidas + 1, ultima = ?, ultima_sabia = 1 " +
                        "WHERE palabra = ?",
                    arrayOf<Any>(ahora, palabra),
                )
            } else {
                db.execSQL(
                    "UPDATE progreso SET falladas = falladas + 1, ultima = ?, ultima_sabia = 0 " +
                        "WHERE palabra = ?",
                    arrayOf<Any>(ahora, palabra),
                )
            }

            // El repaso y la racha son solo para mostrar en la tarjeta; la
            // próxima sincronización los reemplaza por los del Kindle.
            db.execSQL(
                "UPDATE palabras SET repasos = repasos + 1, " +
                    "racha = CASE WHEN ? THEN racha + 1 ELSE 0 END WHERE palabra = ?",
                arrayOf<Any>(if (sabia) 1 else 0, palabra),
            )

            val valores = ContentValues().apply {
                put("palabra", palabra)
                put("sabia", if (sabia) 1 else 0)
                put("fecha", ahora)
            }
            val id = db.insert("cola", null, valores)
            db.setTransactionSuccessful()
            return id
        } finally {
            db.endTransaction()
        }
    }

    fun borrarDeCola(id: Long) {
        writableDatabase.delete("cola", "id = ?", arrayOf(id.toString()))
    }

    fun marcarSincronizado(cuando: Long) {
        guardarMeta(writableDatabase, CLAVE_ULTIMA_SYNC, cuando.toString())
    }

    // --- ayudas internas --------------------------------------------------

    private fun todasLasCartas(): Map<String, Carta> {
        val mapa = LinkedHashMap<String, Carta>()
        readableDatabase.rawQuery(
            "SELECT palabra, libro, resaltado, antes, despues, creada, vence, repasos, racha " +
                "FROM palabras ORDER BY palabra COLLATE NOCASE",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                val carta = cartaDe(c)
                mapa[carta.palabra] = carta
            }
        }
        return mapa
    }

    private fun cartasDeErrores(): List<Carta> =
        Consultas.errores(todasLasCartas().values.toList(), leerProgreso())

    private fun cartasDeMazoGuardado(id: String): List<Carta> {
        val guardado = mazoGuardado(id) ?: return emptyList()
        if (guardado.palabras.isEmpty()) {
            return emptyList()
        }
        val mapa = todasLasCartas()
        return guardado.palabras.mapNotNull { mapa[it] }
    }

    /**
     * Pega las definiciones guardadas a las tarjetas antes de repasar. Así, al
     * dar vuelta una palabra que ya se descargó, aparece al instante y sin
     * red. Las que faltan se piden al Kindle (si está conectado) al voltear.
     */
    private fun adjuntarDefiniciones(cartas: List<Carta>): List<Carta> {
        if (cartas.isEmpty()) {
            return cartas
        }

        val guardadas = HashMap<String, Definicion>()
        for (trozo in cartas.chunked(400)) {
            val argumentos = trozo.map { it.palabra }.toTypedArray()
            val marcas = argumentos.joinToString(",") { "?" }
            readableDatabase.rawQuery(
                "SELECT palabra, definicion, diccionario, otras, sin_resultado " +
                    "FROM definiciones WHERE palabra IN ($marcas)",
                argumentos,
            ).use { c ->
                while (c.moveToNext()) {
                    val palabra = c.getString(0)
                    guardadas[palabra] = Definicion(
                        palabra = palabra,
                        definicion = c.textoONulo(1),
                        diccionario = c.textoONulo(2),
                        otras = if (c.isNull(3)) null else c.getInt(3),
                        sinResultado = c.getInt(4) == 1,
                    )
                }
            }
        }

        if (guardadas.isEmpty()) {
            return cartas
        }

        return cartas.map { carta ->
            val definicion = guardadas[carta.palabra] ?: return@map carta
            when {
                definicion.sinResultado -> carta.copy(sinResultado = true)
                definicion.definicion != null -> carta.copy(
                    definicion = definicion.definicion,
                    diccionario = definicion.diccionario,
                    otras = definicion.otras,
                )
                else -> carta
            }
        }
    }

    private fun mazoGuardado(id: String): Guardado? =
        readableDatabase.rawQuery(
            "SELECT nombre, palabras, faltantes FROM mazos WHERE id = ? AND tipo = 'guardado'",
            arrayOf(id),
        ).use { c ->
            if (!c.moveToFirst()) {
                return null
            }
            Guardado(
                nombre = c.getString(0),
                palabras = leerLista(c.getString(1)),
                faltantes = c.getInt(2),
            )
        }

    /** Progreso guardado en el teléfono, por palabra. */
    private fun leerProgreso(): Map<String, EntradaProgreso> {
        val mapa = HashMap<String, EntradaProgreso>()
        readableDatabase.rawQuery(
            "SELECT palabra, sabidas, falladas, ultima, ultima_sabia FROM progreso",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                mapa[c.getString(0)] = EntradaProgreso(
                    sabidas = c.getInt(1),
                    falladas = c.getInt(2),
                    ultima = c.getLong(3),
                    ultimaSabia = if (c.isNull(4)) null else c.getInt(4) == 1,
                )
            }
        }
        return mapa
    }

    private fun insertarCarta(db: SQLiteDatabase, carta: Carta) {
        db.insertWithOnConflict(
            "palabras",
            null,
            ContentValues().apply {
                put("palabra", carta.palabra)
                put("libro", carta.libro)
                put("resaltado", carta.resaltado)
                put("antes", carta.antes)
                put("despues", carta.despues)
                put("creada", carta.creada)
                put("vence", carta.vence)
                put("repasos", carta.repasos)
                put("racha", carta.racha)
            },
            SQLiteDatabase.CONFLICT_REPLACE,
        )

        // El Kindle adjunta las definiciones que ya tenía cacheadas: se
        // guardan de paso, sin pedir nada.
        if (carta.definicion != null || carta.sinResultado) {
            guardarDefinicion(
                carta.palabra,
                Definicion(
                    palabra = carta.palabra,
                    definicion = carta.definicion,
                    diccionario = carta.diccionario,
                    otras = carta.otras,
                    sinResultado = carta.sinResultado,
                ),
            )
        }
    }

    private fun insertarMazo(
        db: SQLiteDatabase,
        mazo: MazoResumen,
        miembros: List<String>,
        faltantes: Int,
        posicion: Int,
    ) {
        val lista = when {
            mazo.tipo == "guardado" -> JSONArray(miembros)
            // Los fijos se resuelven al leer; no hace falta guardar la lista.
            else -> null
        }
        db.insertWithOnConflict(
            "mazos",
            null,
            ContentValues().apply {
                put("id", mazo.id)
                put("nombre", mazo.nombre)
                put("tipo", mazo.tipo)
                put("fijo", if (mazo.fijo) 1 else 0)
                put("tamano", mazo.tamano)
                put("libro", mazo.libro)
                put("palabras", lista?.toString())
                put("faltantes", faltantes)
                put("posicion", posicion)
            },
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    private fun leerLista(texto: String?): List<String> {
        if (texto.isNullOrBlank()) {
            return emptyList()
        }
        return try {
            val array = JSONArray(texto)
            val lista = ArrayList<String>(array.length())
            for (i in 0 until array.length()) {
                val palabra = array.optString(i, "")
                if (palabra.isNotBlank()) {
                    lista.add(palabra)
                }
            }
            lista
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun cartaDe(c: Cursor) = Carta(
        palabra = c.getString(0),
        libro = c.textoONulo(1),
        resaltado = c.textoONulo(2),
        antes = c.textoONulo(3),
        despues = c.textoONulo(4),
        creada = c.getLong(5),
        vence = c.getLong(6),
        repasos = c.getInt(7),
        racha = c.getInt(8),
    )

    private fun leerMeta(clave: String): String? =
        readableDatabase.rawQuery(
            "SELECT valor FROM meta WHERE clave = ?",
            arrayOf(clave),
        ).use { c -> if (c.moveToFirst()) c.getString(0) else null }

    private fun guardarMeta(db: SQLiteDatabase, clave: String, valor: String) {
        db.insertWithOnConflict(
            "meta",
            null,
            ContentValues().apply {
                put("clave", clave)
                put("valor", valor)
            },
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    private data class Guardado(
        val nombre: String,
        val palabras: List<String>,
        val faltantes: Int,
    )

    companion object {
        private const val NOMBRE = "toolbox.db"
        private const val VERSION = 1

        const val MAZO_TODAS = "todas"
        const val MAZO_ERRORES = "errores"

        private const val CLAVE_ULTIMA_SYNC = "ultima_sync"
        private const val CLAVE_VERSION = "version_servidor"

        /** Mismo techo que el servidor: 5000 palabras por mazo. */
        const val LIMITE_PALABRAS = 5000

        fun ahora(): Long = System.currentTimeMillis() / 1000
    }
}

/** Una respuesta guardada en el teléfono que todavía no viajó al Kindle. */
data class RepasoPendiente(
    val id: Long,
    val palabra: String,
    val sabia: Boolean,
    val fecha: Long,
)

private fun Cursor.textoONulo(indice: Int): String? =
    if (isNull(indice)) null else getString(indice)
