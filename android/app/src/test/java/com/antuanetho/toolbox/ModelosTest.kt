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

    @Test
    fun `lista de mazos descarta los que no tienen id`() {
        val mazos = MazoResumen.desdeLista(
            JSONObject(
                """
                {
                  "mazos": [
                    {"id": "todas", "nombre": "Todas las palabras", "tipo": "todas",
                     "palabras": 120, "tamano": 0, "fijo": true},
                    {"id": "m3", "nombre": "Mis errores", "tipo": "guardado",
                     "palabras": 8, "tamano": 10, "fijo": false, "libro": "Dune"},
                    {"nombre": "sin id"}
                  ]
                }
                """.trimIndent(),
            ),
        )

        assertEquals(2, mazos.size)
        assertEquals("todas", mazos[0].id)
        assertTrue(mazos[0].fijo)
        assertEquals(10, mazos[1].tamano)
        assertEquals("Dune", mazos[1].libro)
        assertEquals("de Dune · 8 palabras", mazos[1].detalle)
    }

    @Test
    fun `mazo sin array de mazos devuelve lista vacia`() {
        // El codificador de Lua escribe las tablas vacías como `{}`.
        assertTrue(MazoResumen.desdeLista(JSONObject("""{"mazos":{}}""")).isEmpty())
        assertTrue(MazoResumen.desdeLista(JSONObject("""{}""")).isEmpty())
    }

    @Test
    fun `los libros leen el nombre nulo como sin libro`() {
        val libros = Libro.desdeLista(
            JSONObject(
                """
                {"libros": [
                  {"nombre": "Dune", "total": 12},
                  {"nombre": null, "total": 3}
                ]}
                """.trimIndent(),
            ),
        )

        assertEquals(2, libros.size)
        assertEquals("Dune", libros[0].titulo)
        assertEquals("Sin libro", libros[1].titulo)
    }

    @Test
    fun `una pagina de palabras vacia no rompe`() {
        val pagina = PaginaPalabras.desde(
            JSONObject(
                """{"mazo":"m3","nombre":"Mis errores","orden":"mazo",
                    "pagina":1,"tamano":50,"total":0,"paginas":0,
                    "libros":{},"palabras":{}}""",
            ),
        )

        assertEquals("m3", pagina.mazo)
        assertEquals("Mis errores", pagina.nombre)
        assertEquals("mazo", pagina.orden)
        assertEquals(0, pagina.total)
        assertTrue(pagina.libros.isEmpty())
        assertTrue(pagina.palabras.isEmpty())
    }

    @Test
    fun `pagina con palabras y repasos`() {
        val pagina = PaginaPalabras.desde(
            JSONObject(
                """
                {"mazo":"todas","nombre":"Todas las palabras","orden":"alfabetico",
                 "pagina":2,"tamano":50,"total":120,"paginas":3,
                 "libros":[{"nombre":"Dune","total":120}],
                 "palabras":[{"palabra":"apple","libro":"Dune","repasos":4,"racha":2}]}
                """.trimIndent(),
            ),
        )

        assertEquals(120, pagina.total)
        assertEquals(3, pagina.paginas)
        assertEquals("apple", pagina.palabras[0].palabra)
        assertEquals(4, pagina.palabras[0].repasos)
        assertEquals(2, pagina.palabras[0].racha)
    }
}
