package com.antuanetho.toolbox

/**
 * Mantiene al día la copia local del teléfono.
 *
 * La idea es simple: el Kindle es la fuente de verdad, pero el teléfono puede
 * repasar sin él. Al sincronizar se suben las respuestas que quedaron
 * guardadas y después se baja una foto completa: palabras, mazos y progreso.
 *
 * Como todo lo demás, bloquea: se llama desde un hilo de IO.
 */
class Sincronizacion(
    private val red: Red,
    private val almacen: Almacen,
) {

    data class Resultado(
        val palabras: Int,
        val mazos: Int,
        val subidas: Int,
        val version: String,
        val cuando: Long,
    )

    /**
     * Sube lo pendiente y baja todo. `alPaso` recibe un texto para mostrar
     * mientras tarda (en el Kindle son unos segundos).
     */
    fun sincronizar(pin: String, alPaso: (String) -> Unit = {}): Resultado {
        alPaso("Comprobando el Kindle…")
        val estado = red.estado(pin)

        // Primero lo que quedó sin conexión: cuando se baje el progreso, ya
        // tiene que incluir estas respuestas.
        var subidas = 0
        val cola = almacen.cola()
        if (cola.isNotEmpty()) {
            alPaso(
                if (cola.size == 1) {
                    "Enviando 1 respuesta…"
                } else {
                    "Enviando ${cola.size} respuestas…"
                },
            )
            for (pendiente in cola) {
                red.progreso(pin, pendiente.palabra, pendiente.sabia)
                almacen.borrarDeCola(pendiente.id)
                subidas++
            }
        }

        alPaso("Descargando las palabras…")
        val todas = red.mazo(pin, soloPendientes = false)

        alPaso("Descargando los mazos…")
        val resumenes = red.mazos(pin)
        val miembros = HashMap<String, List<String>>()
        val faltantes = HashMap<String, Int>()
        for (mazo in resumenes) {
            if (mazo.tipo != "guardado") {
                continue
            }
            val completo = try {
                red.mazo(pin, soloPendientes = false, mazo = mazo.id)
            } catch (e: ErrorRed.Rechazo) {
                // Se borró en el Kindle entre los dos pedidos: no rompe nada.
                continue
            }
            miembros[mazo.id] = completo.palabras.map { it.palabra }
            faltantes[mazo.id] = completo.faltantes
        }

        alPaso("Descargando el progreso…")
        val progreso = red.progresoMapa(pin)

        val cuando = Almacen.ahora()
        almacen.reemplazarTodo(
            cartas = todas.palabras,
            mazos = resumenes,
            miembros = miembros,
            faltantes = faltantes,
            progreso = progreso,
            version = estado.version,
            cuando = cuando,
        )

        return Resultado(
            palabras = todas.palabras.size,
            mazos = resumenes.size,
            subidas = subidas,
            version = estado.version,
            cuando = cuando,
        )
    }

    /**
     * Baja definiciones de a lotes hasta que no queden palabras sin guardar
     * (o hasta [maximo]). Devuelve cuántas se agregaron.
     *
     * `cancelado` se consulta entre lote y lote: el botón "Detener" corta sin
     * dejar la base a medias.
     */
    fun descargarDefiniciones(
        pin: String,
        maximo: Int = Almacen.LIMITE_PALABRAS,
        limite: Int = 25,
        mazo: String? = null,
        alAvanzar: (hechas: Int, quedan: Int) -> Unit = { _, _ -> },
        cancelado: () -> Boolean = { false },
    ): Int {
        var hechas = 0
        while (hechas < maximo && !cancelado()) {
            val faltantes = almacen.palabrasSinDefinicion(limite, mazo)
            if (faltantes.isEmpty()) {
                break
            }

            val respuesta = red.definiciones(pin, faltantes, limite)
            if (respuesta.definiciones.isEmpty()) {
                // Un plugin viejo o un diccionario que no responde: mejor no
                // dar vueltas para siempre.
                break
            }

            val antes = hechas
            for (definicion in respuesta.definiciones) {
                val palabra = definicion.palabra ?: continue
                almacen.guardarDefinicion(palabra, definicion)
                hechas++
            }
            // Si el servidor contestó pero ninguna entrada traía `palabra`, no
            // se guarda nada y el mismo lote volvería a pedirse: se corta.
            if (hechas == antes) {
                break
            }
            alAvanzar(hechas, almacen.contarSinDefinicion())
        }
        return hechas
    }
}
