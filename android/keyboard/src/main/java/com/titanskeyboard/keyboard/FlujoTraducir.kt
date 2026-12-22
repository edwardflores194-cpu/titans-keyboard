package com.titanskeyboard.keyboard

/**
 * 1.4.0 · Pantalla «Traducir» del panel de Revisión: hablar (o escribir) → Corregir → Traducir.
 * 1.4.0: se habla con el micrófono de siempre del teclado (ya no hay botón «Hablar» en la pantalla).
 *
 * Solo lógica, comprobable sin teléfono. El panel la consulta para saber qué botón sugerir (se pinta dorado), de
 * qué idioma se traduce y qué decir en pantalla. Nada de esto escribe en la app: solo «Insertar» lo hace.
 */
internal class FlujoTraducir {
    enum class Paso { ESCRIBIR, CORREGIR, TRADUCIR, LISTO }

    var paso = Paso.ESCRIBIR
        private set

    /** Idioma del texto que se ve (el hablado o escrito), para corregir en ese idioma. */
    var idiomaTexto = Idioma.ES
        private set

    fun abrir(idioma: Idioma, hayTexto: Boolean) {
        idiomaTexto = idioma
        paso = if (hayTexto) Paso.CORREGIR else Paso.ESCRIBIR
    }

    /** Llegó lo dictado: lo siguiente es corregirlo en el idioma en que se habló. */
    fun dictado(idioma: Idioma, hayTexto: Boolean) {
        idiomaTexto = idioma
        paso = if (hayTexto) Paso.CORREGIR else Paso.ESCRIBIR
    }

    /** El dictado no arrancó o no trajo nada: se vuelve a como estaba. */
    fun dictadoSinTexto(hayTexto: Boolean) {
        paso = if (hayTexto) Paso.CORREGIR else Paso.ESCRIBIR
    }

    /** La persona escribió o borró a mano: se puede corregir otra vez. */
    fun editado(hayTexto: Boolean) {
        paso = if (hayTexto) Paso.CORREGIR else Paso.ESCRIBIR
    }

    /** Ya se corrigió (con la IA o en el teléfono): lo siguiente es traducir. */
    fun corregido() {
        if (paso != Paso.ESCRIBIR) paso = Paso.TRADUCIR
    }

    fun traducido(destino: Idioma) {
        idiomaTexto = destino
        paso = Paso.LISTO
    }

    /** Cambió el idioma del texto con el botón «ES → EN» del panel. */
    fun fijarIdioma(idioma: Idioma) {
        idiomaTexto = idioma
    }

    companion object {
        /**
         * 1.4.0 · ¿El micrófono del teclado sirve con el panel de Revisión abierto? Solo en la pantalla Traducir (y si
         * la Revisión se permite): ahí dicta hacia el panel. En la Revisión normal sigue apagado, como siempre.
         */
        fun microfonoEnRevision(modoTraducir: Boolean, revisionPermitida: Boolean) = modoTraducir && revisionPermitida

        /**
         * 1.4.0: al terminar el dictado de Traducir, el panel solo vuelve con el texto de antes si sigue el mismo
         * campo ([editorDelDictado] = [editorActual]) y la Revisión se permite. Si cambiaste de campo o de app a
         * media grabación, ese texto se olvida.
         */
        fun puedeVolver(editorDelDictado: Long, editorActual: Long, revisionPermitida: Boolean) =
            revisionPermitida && editorDelDictado == editorActual

        /** Se traduce desde el otro idioma: «Inglés» traduce del español al inglés y «Español», del inglés al español. */
        fun origenPara(destino: Idioma) = if (destino == Idioma.EN) Idioma.ES else Idioma.EN

        /**
         * Corregir es un toque de la persona: no depende del interruptor «Corregir el dictado con IA» (ese es el
         * automático), pero sí de las mismas reglas de lo que puede salir a Internet.
         */
        fun decidirCorregir(texto: String, permitida: Boolean, ayuda: AyudaNube?): Corregir = when {
            texto.isBlank() || texto.none { it.isLetterOrDigit() } -> Corregir.NADA
            !permitida -> Corregir.NADA
            ayuda == null || !ayuda.encendida() -> Corregir.TELEFONO
            texto.length > ReglasNube.MAXIMO -> Corregir.LARGO
            CorreccionDictado.pareceDatoPrivado(texto) -> Corregir.PRIVADO
            else -> Corregir.IA
        }

        /** 1.4.0: el pedido de «Corregir»: la acción CORREGIR en el idioma hablado. */
        fun pedidoCorregir(texto: String, idioma: Idioma) =
            PedidoNube(texto, idioma, traducir = false, accion = AccionTexto.CORREGIR)

        /** Con qué se va a traducir, para decirlo en pantalla con palabras sencillas. */
        fun fuenteTraduccion(texto: String, permitida: Boolean, ayuda: AyudaNube?): Fuente = when {
            !ReglasNube.puedeSalir(texto, permitida, ayuda) -> Fuente.TELEFONO
            // 1.4.0: igual que «Corregir», lo que parece un dato privado no va a la IA.
            CorreccionDictado.pareceDatoPrivado(texto) -> Fuente.PRIVADO
            else -> Fuente.IA
        }
    }

    enum class Corregir { NADA, IA, TELEFONO, LARGO, PRIVADO }
    enum class Fuente { IA, TELEFONO, PRIVADO }
}
