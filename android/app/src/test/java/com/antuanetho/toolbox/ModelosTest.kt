package com.antuanetho.toolbox

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Contrato real de la API (docs/API.md): nulls explícitos, tablas vacías
 * codificadas como `{}` y campos que no están.
 */
class ModelosTest {

    @Test
    fun `lee una carta completa`() {
        val json = JSONObject(
            """
            {
              "palabra": "serendipity",
              "libro": "The Signal and the Noise",
              "resaltado": "serendipity",
              "antes": "What we call",
              "despues": "is often just a failure of imagination.",
              "creada": 1765000000,
              "vence": 1765600000,
              "repasos": 3,
              "racha": 2
            }
            """.trimIndent(),
        )

        val carta = Carta.desde(json)
        assertEquals("serendipity", carta.palabra)
        assertEquals("The Signal and the Noise", carta.libro)
        assertEquals(3, carta.repasos)
        assertEquals(2, carta.racha)
        assertNull(carta.definicion)
    }

    @Test
    fun `json null no se convierte en la cadena null`() {
        // La trampa de org.json: optString devuelve "null" para JSON null.
        val json = JSONObject(
            """{"palabra":"hola","libro":null,"resaltado":null,"antes":null,"despues":null}""",
        )

        val carta = Carta.desde(json)
        assertNull(carta.libro)
        assertNull(carta.resaltado)
        assertNull(carta.antes)
        assertNull(carta.despues)
    }

    @Test
    fun `un mazo vacio llega como objeto y no rompe`() {
        val mazo = Mazo.desde(JSONObject("""{"total":0,"palabras":{}}"""))
        assertEquals(0, mazo.total)
        assertTrue(mazo.palabras.isEmpty())
    }

    @Test
    fun `mazo con palabras y definicion cacheada`() {
        val mazo = Mazo.desde(
            JSONObject(
                """
                {
                  "total": 2,
                  "palabras": [
                    {"palabra": "uno", "repasos": 0, "racha": 0,
                     "definicion": "primero", "diccionario": "Oxford", "otras": 2},
                    {"palabra": "dos", "repasos": 1, "racha": 0, "sin_resultado": true}
                  ]
                }
                """.trimIndent(),
            ),
        )

        assertEquals(2, mazo.total)
        assertEquals(2, mazo.palabras.size)
        assertEquals("primero", mazo.palabras[0].definicion)
        assertEquals("Oxford", mazo.palabras[0].diccionario)
        assertEquals(2, mazo.palabras[0].otras)
        assertTrue(mazo.palabras[1].sinResultado)
    }

    @Test
    fun `si falta total se usa el tamano de la lista`() {
        val mazo = Mazo.desde(JSONObject("""{"palabras":[{"palabra":"uno"}]}"""))
        assertEquals(1, mazo.total)
    }

    @Test
    fun `una carta sin palabra se descarta`() {
        val mazo = Mazo.desde(JSONObject("""{"total":1,"palabras":[{"repasos":0}]}"""))
        assertTrue(mazo.palabras.isEmpty())
    }

    @Test
    fun `progreso de un servidor viejo se toma como guardado`() {
        val resultado = ResultadoProgreso.desde(JSONObject("""{"ok":true}"""))
        assertTrue(resultado.kindle)
        assertNull(resultado.motivo)
    }

    @Test
    fun `progreso sin write-back trae el motivo`() {
        val resultado = ResultadoProgreso.desde(
            JSONObject("""{"ok":true,"kindle":false,"motivo":"Escritura desactivada"}"""),
        )
        assertFalse(resultado.kindle)
        assertEquals("Escritura desactivada", resultado.motivo)
    }
}
