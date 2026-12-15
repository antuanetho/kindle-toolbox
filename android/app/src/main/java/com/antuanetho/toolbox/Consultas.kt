package com.antuanetho.toolbox

/**
 * Las consultas que hace la app sobre la copia local, sin SQLite de por medio.
 *
 * Están acá, separadas de [Almacen], por dos motivos: se pueden probar en la
 * JVM sin Android y son las mismas reglas que el servidor aplica en
 * `vocabulario.lua` (órdenes, "Mis errores", libros).
 */
internal object Consultas {

    /** Misma regla que el mazo fijo "Mis errores" del plugin. */
    fun esError(entrada: EntradaProgreso?): Boolean {
        if (entrada == null) {
            return false
        }
        return entrada.ultimaSabia == false ||
            (entrada.ultimaSabia == null && entrada.falladas > 0)
    }

    /**
     * Palabras de "Mis errores": primero las que más se fallaron, después las
     * repasadas más recientemente y, por último, alfabéticamente.
     */
    fun errores(
        cartas: List<Carta>,
        progreso: Map<String, EntradaProgreso>,
    ): List<Carta> = cartas
        .filter { esError(progreso[it.palabra]) }
        .sortedWith(
            compareByDescending<Carta> { progreso[it.palabra]?.falladas ?: 0 }
                .thenByDescending { progreso[it.palabra]?.ultima ?: 0 }
                .thenBy { it.palabra.lowercase() },
        )

    /**
     * Los órdenes de `GET /api/palabras`. `mazo` respeta el orden guardado y
     * solo tiene sentido con un mazo guardado; en los fijos se cae a
     * alfabético, como en el Kindle.
     */
    fun ordenar(cartas: List<Carta>, orden: String, mazo: String): List<Carta> {
        if (orden == "mazo" && mazo != Almacen.MAZO_TODAS && mazo != Almacen.MAZO_ERRORES) {
            return cartas
        }
        val comparador: Comparator<Carta> = when (orden) {
            "alfabetico" -> compareBy { it.palabra.lowercase() }
            "libro" -> compareBy<Carta> { it.libro == null }
                .thenBy { it.libro?.lowercase() ?: "" }
                .thenBy { it.palabra.lowercase() }
            "reciente" -> compareByDescending<Carta> { it.creada }
                .thenBy { it.palabra.lowercase() }
            "vencimiento" -> compareBy<Carta> { it.vence }
                .thenBy { it.palabra.lowercase() }
            else -> compareBy { it.palabra.lowercase() }
        }
        return cartas.sortedWith(comparador)
    }

    /** Libros del mazo con su cantidad, como `librosDelMazo` del plugin. */
    fun libros(cartas: List<Carta>): List<Libro> {
        val cuenta = LinkedHashMap<String?, Int>()
        for (carta in cartas) {
            cuenta[carta.libro] = (cuenta[carta.libro] ?: 0) + 1
        }
        return cuenta.entries
            .map { Libro(nombre = it.key, total = it.value) }
            .sortedWith(compareByDescending<Libro> { it.total }.thenBy { it.nombre ?: "" })
    }
}
