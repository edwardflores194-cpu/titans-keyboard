package com.titanskeyboard.keyboard

import org.junit.Assert.*
import org.junit.Test

/** v0.2.9 · Panel de emojis con dibujitos: una sola lista con títulos, salto por grupo y grupo marcado. */
class PanelEmojisV029Test {
    private val porFila = 8

    @Test fun ordenDeLaFilaDeArriba() {
        assertNull("primero Recientes (el reloj)", ListaEmojis.GRUPOS.first())
        assertEquals(CategoriaEmoji.entries.toList(), ListaEmojis.GRUPOS.drop(1))
        assertEquals("😀", ListaEmojis.icono(CategoriaEmoji.CARAS))
        assertEquals("👋", ListaEmojis.icono(CategoriaEmoji.GESTOS))
        assertEquals("❤️", ListaEmojis.icono(CategoriaEmoji.CORAZONES))
        // Cada dibujito es un emoji de su propia categoría y no se repite.
        for (categoria in CategoriaEmoji.entries) {
            val icono = ListaEmojis.icono(categoria)
            assertTrue(categoria.etiqueta, CatalogoEmojis.de(categoria).any { it.base == icono })
        }
        assertEquals(CategoriaEmoji.entries.size, CategoriaEmoji.entries.map(ListaEmojis::icono).toSet().size)
    }

    @Test fun abreEnRecientesSiHayYSiNoEnCaras() {
        assertNull(ListaEmojis.inicial(listOf("😂")))
        assertEquals(CategoriaEmoji.CARAS, ListaEmojis.inicial(emptyList()))
    }

    @Test fun unaSolaListaConTituloPorGrupoYTodosLosEmojis() {
        val filas = ListaEmojis.filas(emptyList(), porFila, TonoPiel.NINGUNO)
        val titulos = filas.filter { it.tipo == FilaEmoji.Tipo.TITULO }.map { it.grupo }
        assertEquals(ListaEmojis.GRUPOS, titulos)
        assertEquals("Recientes vacío lleva un aviso", FilaEmoji.Tipo.VACIO, filas[1].tipo)
        val celdas = filas.filter { it.tipo == FilaEmoji.Tipo.CELDAS }
        assertTrue(celdas.all { it.celdas.size in 1..porFila })
        assertEquals(CatalogoEmojis.todos.size, celdas.sumOf { it.celdas.size })
        // Los grupos van seguidos, sin mezclarse.
        val orden = filas.map { it.grupo }.distinct()
        assertEquals(ListaEmojis.GRUPOS, orden)
        // Las descripciones del lector de pantalla son palabras, no el emoji.
        assertEquals("feliz", filas.first { it.grupo == CategoriaEmoji.CARAS && it.tipo == FilaEmoji.Tipo.CELDAS }.celdas[0].second)
    }

    @Test fun recientesArribaEnFilas() {
        val recientes = listOf("😂", "❤️", "👍", "🙏", "😊", "🔥", "😭", "🥰", "😎")
        val filas = ListaEmojis.filas(recientes, porFila, TonoPiel.NINGUNO)
        assertEquals(FilaEmoji(null, FilaEmoji.Tipo.TITULO), filas[0])
        assertEquals(recientes.take(8), filas[1].celdas.map { it.first })
        assertEquals(listOf("😎"), filas[2].celdas.map { it.first })
        assertEquals(CategoriaEmoji.CARAS, filas[3].grupo)
        assertEquals(FilaEmoji.Tipo.TITULO, filas[3].tipo)
    }

    @Test fun tocarUnDibujitoSaltaAlTituloDeSuGrupo() {
        val filas = ListaEmojis.filas(listOf("😂"), porFila, TonoPiel.NINGUNO)
        assertEquals(0, ListaEmojis.filaDeGrupo(filas, null))
        for (categoria in CategoriaEmoji.entries) {
            val indice = ListaEmojis.filaDeGrupo(filas, categoria)
            assertEquals(categoria, filas[indice].grupo)
            assertEquals(FilaEmoji.Tipo.TITULO, filas[indice].tipo)
            // Justo después del título salen sus emojis.
            assertEquals(categoria, filas[indice + 1].grupo)
            assertEquals(FilaEmoji.Tipo.CELDAS, filas[indice + 1].tipo)
        }
    }

    @Test fun alDeslizarSeMarcaElGrupoVisible() {
        val filas = ListaEmojis.filas(listOf("😂"), porFila, TonoPiel.NINGUNO)
        val gestos = ListaEmojis.filaDeGrupo(filas, CategoriaEmoji.GESTOS)
        assertNull(ListaEmojis.grupoVisible(filas, 0, 4, alFinal = false))
        assertEquals(CategoriaEmoji.GESTOS, ListaEmojis.grupoVisible(filas, gestos, 4, alFinal = false))
        assertEquals(CategoriaEmoji.CARAS, ListaEmojis.grupoVisible(filas, gestos - 1, 4, alFinal = false))
        // Al llegar al final se marca el último grupo aunque su título no haya subido hasta arriba.
        val ultimo = CategoriaEmoji.entries.last()
        assertEquals(ultimo, ListaEmojis.grupoVisible(filas, filas.size - 6, 6, alFinal = true))
        assertNull(ListaEmojis.grupoVisible(emptyList(), 0, 0, alFinal = false))
    }

    @Test fun elTonoCambiaLosEmojisSinMoverLasFilas() {
        val sinTono = ListaEmojis.filas(emptyList(), porFila, TonoPiel.NINGUNO)
        val conTono = ListaEmojis.filas(emptyList(), porFila, TonoPiel.MEDIO)
        assertEquals(sinTono.size, conTono.size)
        assertEquals(sinTono.map { it.grupo to it.tipo }, conTono.map { it.grupo to it.tipo })
        val mano = conTono.first { it.grupo == CategoriaEmoji.GESTOS && it.tipo == FilaEmoji.Tipo.CELDAS }.celdas[0]
        assertEquals("👋\uD83C\uDFFD", mano.first)
        assertEquals("hola", mano.second)
        assertEquals("el tono no cambia la descripción", "hola", CatalogoEmojis.descripcion("👋\uD83C\uDFFD"))
    }

    @Test fun emojisPorFilaSegunElAncho() {
        assertEquals(7, ListaEmojis.porFila(280))
        assertEquals(8, ListaEmojis.porFila(380))
        assertEquals(14, ListaEmojis.porFila(1200))
    }
}
