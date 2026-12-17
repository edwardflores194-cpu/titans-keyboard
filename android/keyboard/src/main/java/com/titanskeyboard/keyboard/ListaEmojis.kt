package com.titanskeyboard.keyboard

/**
 * v0.2.9 · Panel de emojis como los teclados de siempre: una sola lista continua con un título por grupo
 * (Recientes, Caras, Gestos…) y una fila de dibujitos arriba que salta a cada grupo. Esta parte es lógica
 * pura (sin vistas): arma las filas y responde a qué grupo pertenece cada una.
 *
 * Un grupo es una categoría del catálogo o null, que significa «Recientes».
 */
internal data class FilaEmoji(
    val grupo: CategoriaEmoji?,
    val tipo: Tipo,
    /** Pares (lo que se escribe y se ve, descripción para el lector de pantalla). */
    val celdas: List<Pair<String, String>> = emptyList(),
) {
    enum class Tipo { TITULO, CELDAS, VACIO }
}

internal object ListaEmojis {
    /** Orden de la fila de arriba y de la lista: Recientes primero, luego las categorías del catálogo. */
    val GRUPOS: List<CategoriaEmoji?> = listOf<CategoriaEmoji?>(null) + CategoriaEmoji.entries

    /** El dibujito de cada categoría en la fila de arriba (siempre un emoji de esa misma categoría). */
    fun icono(categoria: CategoriaEmoji): String = when (categoria) {
        CategoriaEmoji.CARAS -> "😀"
        CategoriaEmoji.GESTOS -> "👋"
        CategoriaEmoji.CORAZONES -> "❤️"
        CategoriaEmoji.ANIMALES -> "🐶"
        CategoriaEmoji.COMIDA -> "🍔"
        CategoriaEmoji.VIAJES -> "🚗"
        CategoriaEmoji.OBJETOS -> "💡"
        CategoriaEmoji.SIMBOLOS -> "✅"
    }

    /** Dónde abre el panel: en Recientes si hay; si no, en Caras. Nunca en Frases. */
    fun inicial(recientes: List<String>): CategoriaEmoji? = if (recientes.isEmpty()) CategoriaEmoji.CARAS else null

    /** Todas las filas: título del grupo y sus emojis en filas de [porFila]; Recientes vacío lleva un aviso. */
    fun filas(recientes: List<String>, porFila: Int, tono: TonoPiel): List<FilaEmoji> {
        require(porFila > 0)
        val filas = ArrayList<FilaEmoji>(80)
        filas += FilaEmoji(null, FilaEmoji.Tipo.TITULO)
        if (recientes.isEmpty()) filas += FilaEmoji(null, FilaEmoji.Tipo.VACIO)
        else recientes.map { it to CatalogoEmojis.descripcion(it) }.chunked(porFila)
            .forEach { filas += FilaEmoji(null, FilaEmoji.Tipo.CELDAS, it) }
        for (categoria in CategoriaEmoji.entries) {
            filas += FilaEmoji(categoria, FilaEmoji.Tipo.TITULO)
            CatalogoEmojis.de(categoria)
                .map { emoji -> CatalogoEmojis.conTono(emoji, tono) to (emoji.palabras.firstOrNull() ?: emoji.base) }
                .chunked(porFila)
                .forEach { filas += FilaEmoji(categoria, FilaEmoji.Tipo.CELDAS, it) }
        }
        return filas
    }

    /** La fila del título de [grupo] (a donde salta un toque en su dibujito). */
    fun filaDeGrupo(filas: List<FilaEmoji>, grupo: CategoriaEmoji?): Int =
        filas.indexOfFirst { it.grupo == grupo && it.tipo == FilaEmoji.Tipo.TITULO }.coerceAtLeast(0)

    /**
     * El grupo que se marca en dorado al deslizar: el de la primera fila visible; si la lista ya llegó al
     * final, el de la última (los grupos cortos del final nunca suben hasta arriba).
     */
    fun grupoVisible(filas: List<FilaEmoji>, primera: Int, visibles: Int, alFinal: Boolean): CategoriaEmoji? {
        if (filas.isEmpty()) return null
        if (alFinal && primera + visibles >= filas.size) return filas.last().grupo
        return filas[primera.coerceIn(0, filas.lastIndex)].grupo
    }

    /** Cuántos emojis caben por fila según el ancho (el mismo cálculo de la v0.2.7). */
    fun porFila(anchoDp: Int): Int = (anchoDp.coerceAtMost(740) / 46).coerceIn(7, 14)
}
