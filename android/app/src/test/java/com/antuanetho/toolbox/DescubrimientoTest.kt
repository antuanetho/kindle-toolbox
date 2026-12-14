package com.antuanetho.toolbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * El descubrimiento es lo que reemplaza a escribir la dirección: la app
 * difunde una consulta y el Kindle contesta. Como la respuesta la puede mandar
 * cualquier cosa que esté en la red, el parseo tiene que ser estricto y no
 * depender del campo `host` (que sale del paquete, no del JSON).
 */
class DescubrimientoTest {

    private val valida =
        """{"app":"toolbox","v":1,"puerto":8899,"dispositivo":"Kindle Basic 2024","version":"0.6.0"}"""

    @Test
    fun `lee una respuesta valida`() {
        val kindle = Descubrimiento.leerRespuesta(valida, "192.168.1.20")

        assertEquals("192.168.1.20", kindle?.host)
        assertEquals(8899, kindle?.puerto)
        assertEquals("http://192.168.1.20:8899", kindle?.base)
        assertEquals("Kindle Basic 2024", kindle?.dispositivo)
        assertEquals("0.6.0", kindle?.version)
    }

    @Test
    fun `el host sale del paquete y no del json`() {
        val conIpAdentro =
            """{"app":"toolbox","v":1,"puerto":8899,"host":"10.0.0.99"}"""

        assertEquals("192.168.1.30", Descubrimiento.leerRespuesta(conIpAdentro, "192.168.1.30")?.host)
    }

    @Test
    fun `acepta la version del protocolo como texto`() {
        val texto = """{"app":"toolbox","v":"1","puerto":"8899"}"""

        assertEquals(8899, Descubrimiento.leerRespuesta(texto, "10.0.0.5")?.puerto)
    }

    @Test
    fun `ignora respuestas de otra aplicacion`() {
        assertNull(Descubrimiento.leerRespuesta("""{"app":"otra","v":1,"puerto":8899}""", "10.0.0.5"))
        assertNull(Descubrimiento.leerRespuesta("""{"v":1,"puerto":8899}""", "10.0.0.5"))
    }

    @Test
    fun `ignora un protocolo que no conoce`() {
        assertNull(Descubrimiento.leerRespuesta("""{"app":"toolbox","v":2,"puerto":8899}""", "10.0.0.5"))
        assertNull(Descubrimiento.leerRespuesta("""{"app":"toolbox","puerto":8899}""", "10.0.0.5"))
    }

    @Test
    fun `exige un puerto utilizable`() {
        assertNull(Descubrimiento.leerRespuesta("""{"app":"toolbox","v":1}""", "10.0.0.5"))
        assertNull(Descubrimiento.leerRespuesta("""{"app":"toolbox","v":1,"puerto":0}""", "10.0.0.5"))
        assertNull(Descubrimiento.leerRespuesta("""{"app":"toolbox","v":1,"puerto":70000}""", "10.0.0.5"))
        assertNull(Descubrimiento.leerRespuesta("""{"app":"toolbox","v":1,"puerto":"8899x"}""", "10.0.0.5"))
    }

    @Test
    fun `ignora lo que no es json`() {
        assertNull(Descubrimiento.leerRespuesta("", "10.0.0.5"))
        assertNull(Descubrimiento.leerRespuesta("TOOLBOX?1", "10.0.0.5"))
        assertNull(Descubrimiento.leerRespuesta("{", "10.0.0.5"))
    }

    @Test
    fun `los campos opcionales pueden faltar o ser null`() {
        val sinCampos = Descubrimiento.leerRespuesta("""{"app":"toolbox","v":1,"puerto":8899}""", "10.0.0.5")
        assertNull(sinCampos?.dispositivo)
        assertNull(sinCampos?.version)

        val conNull = Descubrimiento.leerRespuesta(
            """{"app":"toolbox","v":1,"puerto":8899,"dispositivo":null,"version":null}""",
            "10.0.0.5",
        )
        assertNull(conNull?.dispositivo)
        assertNull(conNull?.version)
    }

    @Test
    fun `sin direccion de origen no hay kindle`() {
        assertNull(Descubrimiento.leerRespuesta(valida, ""))
        assertNull(Descubrimiento.leerRespuesta(valida, "   "))
    }
}
