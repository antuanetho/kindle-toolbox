package com.antuanetho.toolbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Las reglas de las listas sin conexión tienen que ser las mismas que las del
 * plugin: si el teléfono ordena o filtra distinto, el repaso cambia de sentido.
 */
class ConsultasTest {

    private fun carta(
        palabra: String,
        libro: String? = null,
        creada: Long = 0,
        vence: Long = 0,
    ) = Carta(
        palabra = palabra,
        libro = libro,
        resaltado = null,
        antes = null,
        despues = null,
        repasos = 0,
        racha = 0,
        creada = creada,
        vence = vence,
    )

    private fun progreso(
        sabidas: Int = 0,
        falladas: Int = 0,
        ultima: Long = 0,
        ultimaSabia: Boolean? = null,
    ) = EntradaProgreso(sabidas, falladas, ultima, ultimaSabia)

    @Test
    fun `mis errores usa el ultimo repaso y no el historico`() {
        val cartas = listOf(carta("a"), carta("b"), carta("c"))
        val mapa = mapOf(
            "a" to progreso(falladas = 9, ultimaSabia = true),
            "b" to progreso(falladas = 1, ultimaSabia = false),
            "c" to progreso(falladas = 0, ultimaSabia = true),
        )

        val errores = Consultas.errores(cartas, mapa)

        assertEquals(listOf("b"), errores.map { it.palabra })
    }

    @Test
    fun `progreso viejo sin ultimaSabia cuenta como error si fallo alguna vez`() {
        val cartas = listOf(carta("vieja"), carta("nueva"))
        val mapa = mapOf(
            "vieja" to progreso(falladas = 2, ultimaSabia = null),
            "nueva" to progreso(sabidas = 3, ultimaSabia = null),
        )

        val errores = Consultas.errores(cartas, mapa)

        assertEquals(listOf("vieja"), errores.map { it.palabra })
    }

    @Test
    fun `mis errores ordena por falladas y despues por fecha`() {
        val cartas = listOf(carta("a"), carta("b"), carta("c"), carta("d"))
        val mapa = mapOf(
            "a" to progreso(falladas = 2, ultima = 100, ultimaSabia = false),
            "b" to progreso(falladas = 5, ultima = 50, ultimaSabia = false),
            "c" to progreso(falladas = 2, ultima = 200, ultimaSabia = false),
            "d" to progreso(falladas = 2, ultima = 100, ultimaSabia = false),
        )

        val errores = Consultas.errores(cartas, mapa)

        assertEquals(listOf("b", "c", "a", "d"), errores.map { it.palabra })
    }

    @Test
    fun `esError ignora palabras sin progreso`() {
        assertFalse(Consultas.esError(null))
        assertFalse(Consultas.esError(progreso(sabidas = 1, ultimaSabia = true)))
        assertTrue(Consultas.esError(progreso(falladas = 1)))
    }

    @Test
    fun `ordena alfabeticamente sin distinguir mayusculas`() {
        val cartas = listOf(carta("Zorro"), carta("apple"), carta("Banana"))

        val ordenadas = Consultas.ordenar(cartas, "alfabetico", "todas")

        assertEquals(listOf("apple", "Banana", "Zorro"), ordenadas.map { it.palabra })
    }

    @Test
    fun `ordena por libro y deja los sin libro al final`() {
        val cartas = listOf(
            carta("z", libro = null),
            carta("b", libro = "Dune"),
            carta("a", libro = "Dune"),
            carta("c", libro = "Algoritmos"),
        )

        val ordenadas = Consultas.ordenar(cartas, "libro", "todas")

        assertEquals(listOf("c", "a", "b", "z"), ordenadas.map { it.palabra })
    }

    @Test
    fun `reciente va de la ultima guardada a la primera`() {
        val cartas = listOf(carta("a", creada = 10), carta("b", creada = 30), carta("c", creada = 20))

        val ordenadas = Consultas.ordenar(cartas, "reciente", "todas")

        assertEquals(listOf("b", "c", "a"), ordenadas.map { it.palabra })
    }

    @Test
    fun `vencimiento pone primero lo que toca antes`() {
        val cartas = listOf(carta("a", vence = 300), carta("b", vence = 100), carta("c", vence = 200))

        val ordenadas = Consultas.ordenar(cartas, "vencimiento", "todas")

        assertEquals(listOf("b", "c", "a"), ordenadas.map { it.palabra })
    }

    @Test
    fun `el orden del mazo guardado se respeta`() {
        val cartas = listOf(carta("tercera"), carta("primera"), carta("segunda"))

        val ordenadas = Consultas.ordenar(cartas, "mazo", "m1")

        assertEquals(listOf("tercera", "primera", "segunda"), ordenadas.map { it.palabra })
    }

    @Test
    fun `en un mazo fijo el orden mazo cae a alfabetico`() {
        val cartas = listOf(carta("tercera"), carta("primera"), carta("segunda"))

        val ordenadas = Consultas.ordenar(cartas, "mazo", "todas")

        assertEquals(listOf("primera", "segunda", "tercera"), ordenadas.map { it.palabra })
    }

    @Test
    fun `los libros se cuentan y se ordenan por cantidad`() {
        val cartas = listOf(
            carta("a", libro = "Dune"),
            carta("b", libro = "Dune"),
            carta("c", libro = "Algoritmos"),
            carta("d", libro = null),
        )

        val libros = Consultas.libros(cartas)

        assertEquals(listOf("Dune", null, "Algoritmos"), libros.map { it.nombre })
        assertEquals(listOf(2, 1, 1), libros.map { it.total })
    }
}
