package com.titanskeyboard.keyboard

/**
 * 1.4.0 · Un término que la app trae de fábrica para «Mi manera de escribir». Sin [origen]: término profesional
 * (sale en las sugerencias con su forma exacta). Con [origen]: corrección de lo que el motor de voz suele oír mal
 * (se aplica con «Aplicar correcciones» encendido). [idioma]: "es", "en" o "ambos".
 */
data class TerminoFabrica(val texto: String, val origen: String = "", val idioma: String = "ambos")

/**
 * 1.4.0 · El único punto de enganche de los términos de fábrica. El teclado no trae ninguno: la app que lo aloja
 * los registra al arrancar (antes de abrir la Memoria). Sin registro, la lista queda vacía y la sección de
 * Memoria no se muestra. Nada de esto se guarda en el archivo de la Memoria: solo lo que la persona quitó y el
 * interruptor.
 */
object TerminosDeFabrica {
    @Volatile private var registrados: List<TerminoFabrica> = emptyList()

    /** Recurso de texto con el título de la sección en Memoria (0: «Términos de fábrica»). */
    @Volatile var titulo: Int = 0
        private set

    fun registrar(tituloSeccion: Int, terminos: List<TerminoFabrica>) {
        titulo = tituloSeccion
        registrados = terminos.toList()
    }

    /** Los términos de [lista] que la Memoria no aceptaría (para comprobar una lista en las pruebas de la app). */
    fun noValidos(lista: List<TerminoFabrica>): List<TerminoFabrica> =
        lista.filter { t -> entradas(listOf(t)).isEmpty() }

    /** Cuántos registró la app. */
    val cantidad: Int get() = registrados.size

    /** Solo para las pruebas. */
    internal fun limpiar() {
        titulo = 0
        registrados = emptyList()
    }

    /** Las entradas válidas para la Memoria (las que no pasan la validación se ignoran, sin romper nada). */
    internal fun entradas(lista: List<TerminoFabrica> = registrados): List<EntradaEscritura> {
        val salida = ArrayList<EntradaEscritura>()
        for (t in lista) {
            val entrada = if (t.origen.isBlank()) EntradaEscritura(ClaseEntrada.PROFESIONAL, t.idioma, t.texto.trim())
                else EntradaEscritura(
                    ClaseEntrada.CORRECCION, t.idioma, t.texto.trim(),
                    DiccionarioEscritura.normalizarOrigen(t.origen).lowercase(java.util.Locale.ROOT),
                )
            if (entrada.valida() && salida.none { it.coincideCon(entrada) } &&
                (entrada.clase != ClaseEntrada.CORRECCION ||
                    DiccionarioEscritura.riesgoOrigen(entrada.origen) != DiccionarioEscritura.RiesgoOrigen.PROHIBIDO)
            ) salida += entrada
        }
        return salida
    }
}
