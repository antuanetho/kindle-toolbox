package com.antuanetho.toolbox

import org.junit.Assert.assertEquals
import org.junit.Test

class TiempoTest {

    private val ahora = 1_800_000_000L

    @Test
    fun `sin fecha se muestra nunca`() {
        assertEquals("nunca", hace(null, ahora))
        assertEquals("nunca", hace(0, ahora))
    }

    @Test
    fun `los primeros segundos son recien`() {
        assertEquals("recién", hace(ahora - 10, ahora))
    }

    @Test
    fun `minutos horas y dias`() {
        assertEquals("hace 5 min", hace(ahora - 5 * 60, ahora))
        assertEquals("hace 2 h", hace(ahora - 2 * 3_600, ahora))
        assertEquals("ayer", hace(ahora - 30 * 3_600, ahora))
        assertEquals("hace 3 días", hace(ahora - 3 * 86_400, ahora))
    }

    @Test
    fun `una fecha del futuro no rompe`() {
        assertEquals("recién", hace(ahora + 500, ahora))
    }
}
