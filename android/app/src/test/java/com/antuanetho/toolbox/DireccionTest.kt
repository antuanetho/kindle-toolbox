package com.antuanetho.toolbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * La dirección ya no se escribe en el camino normal: la app descubre el Kindle
 * sola. Queda como salida de emergencia para redes donde el router filtra la
 * difusión, así que conviene que tolere lo que copia del panel del lector y
 * que rechace lo que no es una dirección.
 */
class DireccionTest {

    @Test
    fun `solo ip usa el puerto por defecto`() {
        val direccion = normalizarDireccion("192.168.1.20")
        assertEquals("192.168.1.20", direccion?.host)
        assertEquals(8899, direccion?.puerto)
        assertEquals("http://192.168.1.20:8899", direccion?.base)
        assertNull(direccion?.pin)
    }

    @Test
    fun `ip con puerto explicito`() {
        val direccion = normalizarDireccion("192.168.1.20:9000")
        assertEquals("192.168.1.20", direccion?.host)
        assertEquals(9000, direccion?.puerto)
    }

    @Test
    fun `acepta la url completa del panel del kindle`() {
        val direccion = normalizarDireccion("http://192.168.1.20:8899/?pin=123456")
        assertEquals("192.168.1.20", direccion?.host)
        assertEquals(8899, direccion?.puerto)
        assertEquals("123456", direccion?.pin)
    }

    @Test
    fun `acepta espacios y barra final`() {
        assertEquals("192.168.1.20", normalizarDireccion("  192.168.1.20:8899/  ")?.host)
    }

    @Test
    fun `un pin incompleto no se toma como pin`() {
        assertNull(normalizarDireccion("192.168.1.20:8899/?pin=12345")?.pin)
    }

    @Test
    fun `rechaza lo que no es una direccion`() {
        assertNull(normalizarDireccion(""))
        assertNull(normalizarDireccion("   "))
        assertNull(normalizarDireccion("192.168.1.20:99999"))
        assertNull(normalizarDireccion("192.168.1.20:abc"))
        assertNull(normalizarDireccion("no es una ip"))
        assertNull(normalizarDireccion("http://"))
        assertNull(normalizarDireccion("192.168.1.20:8899:1234"))
    }

    @Test
    fun `extrae el pin de una url`() {
        assertEquals("654321", pinDeUrl("http://10.0.0.2:8899/?pin=654321"))
        assertEquals("654321", pinDeUrl("10.0.0.2:8899?pin=654321"))
        assertNull(pinDeUrl("10.0.0.2:8899"))
    }
}
