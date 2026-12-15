package com.antuanetho.toolbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * La lógica de la ronda: decisiones, contadores y tandas.
 *
 * Los contadores salen de `decisiones`, no de sumas aparte. Eso es lo que
 * permite volver a una tarjeta anterior y responderla otra vez sin que los
 * números queden mintiendo.
 */
class EstadoRepasoTest {

    private fun carta(palabra: String) = Carta(
        palabra = palabra,
        libro = null,
        resaltado = null,
        antes = null,
        despues = null,
        repasos = 0,
        racha = 0,
    )

    private fun ronda(cantidad: Int, tamanoTanda: Int = 0): EstadoRepaso {
        val cartas = (1..cantidad).map { carta("palabra$it") }
        return EstadoRepaso(
            cartas = cartas,
            decisiones = List(cantidad) { null },
            tamanoTanda = if (tamanoTanda > 0 && cantidad > tamanoTanda) tamanoTanda else 0,
        )
    }

    @Test
    fun `cuenta solo las respondidas`() {
        val estado = ronda(3).copy(
            decisiones = listOf(true, false, null),
        )

        assertEquals(2, estado.respondidas)
        assertEquals(1, estado.sabidas)
        assertEquals(1, estado.falladas)
    }

    @Test
    fun `repetir una carta no duplica el conteo`() {
        // Volver atrás y responder de nuevo reemplaza la decisión.
        val estado = ronda(3).copy(decisiones = listOf(true, null, null))

        assertEquals(1, estado.respondidas)
        assertEquals(1, estado.sabidas)
        assertEquals(0, estado.falladas)
    }

    @Test
    fun `sin repartir no hay tandas`() {
        assertFalse(ronda(100, tamanoTanda = 0).enTandas)
        assertEquals(1, ronda(100, tamanoTanda = 0).totalTandas)
    }

    @Test
    fun `un mazo que cabe en una tanda no se reparte`() {
        assertFalse(ronda(10, tamanoTanda = 10).enTandas)
    }

    @Test
    fun `las tandas se redondean hacia arriba`() {
        val estado = ronda(25, tamanoTanda = 10)
        assertTrue(estado.enTandas)
        assertEquals(3, estado.totalTandas)
        assertEquals(2, ronda(20, tamanoTanda = 10).totalTandas)
    }

    @Test
    fun `falladas entre dos indices respeta la tanda`() {
        val estado = ronda(5).copy(
            decisiones = listOf(true, false, true, false, true),
        )

        assertEquals(
            listOf("palabra2"),
            estado.falladasEntre(0, 3).map { it.palabra },
        )
        assertEquals(
            listOf("palabra4"),
            estado.falladasEntre(3, 5).map { it.palabra },
        )
    }

    @Test
    fun `los rangos fuera de la ronda no rompen`() {
        val estado = ronda(3)

        assertTrue(estado.cartasEntre(5, 9).isEmpty())
        assertTrue(estado.falladasEntre(0, 99).isEmpty())
    }

    @Test
    fun `todas las falladas de la ronda`() {
        val estado = ronda(4).copy(
            decisiones = listOf(false, true, null, false),
        )

        assertEquals(
            listOf("palabra1", "palabra4"),
            estado.falladasTodas().map { it.palabra },
        )
    }
}
