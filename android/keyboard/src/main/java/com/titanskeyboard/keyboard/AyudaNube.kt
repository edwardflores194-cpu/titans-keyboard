package com.titanskeyboard.keyboard

/**
 * v0.2.5 · «IA» y «Traducir» con un modelo por Internet (opcional; sin claves pegadas no sale nada).
 *
 * El teclado no sabe nada de la red: solo pregunta a la app que lo aloja (su Application) si tiene
 * una [AyudaNube] encendida. La app Titans Keyboard la implementa; cualquier otra no, y entonces todo
 * sigue local como siempre. Lo único que se pasa es el texto del panel en el momento en que la persona
 * toca IA o Traducir; nunca el portapapeles, nunca un campo de contraseña ni el modo privado.
 */
interface AyudaNube {
    /**
     * Verdadero si hay alguna IA lista: un proveedor de Internet (con «Usar Internet» encendido) o, desde la 1.4.0,
     * la IA del teléfono.
     */
    fun encendida(): Boolean

    /**
     * 1.4.0: verdadero solo si hay IA **por Internet** lista («Usar Internet» encendido y al menos un
     * proveedor de Internet listo). Lo que necesita Internet (la guía de pantalla, los avisos de Internet) mira esto.
     * Otra app que aloje el teclado: lo mismo que [encendida].
     */
    fun internetListo(): Boolean = encendida()

    /**
     * Pide el texto a la cadena de proveedores. [alTerminar] se llama una sola vez en el hilo
     * principal (también si todos fallan, con [RespuestaNube.texto] nulo). Devuelve con qué cancelar.
     */
    fun pedir(pedido: PedidoNube, alTerminar: (RespuestaNube) -> Unit): CancelarNube

    /**
     * Un aviso corto si «Usar Internet» está encendido pero no se puede usar por un problema que la
     * persona debe resolver (p. ej. claves que ya no se pueden leer: «Vuelve a pegar tus claves»).
     * null si no hay nada que avisar.
     */
    fun avisoClaves(): String? = null

    /**
     * v0.2.10: el interruptor «Corregir el dictado con IA» (encendido de fábrica en la app). Solo tiene
     * efecto si además [encendida] es verdadero. Otra app que aloje el teclado: apagado.
     */
    fun corregirDictado(): Boolean = false

    /**
     * 1.4.0 · Empezó un dictado que se va a corregir con IA: la app puede ir abriendo su modelo local en segundo
     * plano. No recibe nada de lo dictado. Otra app que aloje el teclado: nada.
     */
    fun prepararCorreccionDictado() {}

    /**
     * v1.0.3: el interruptor «Mejorar el corrector con IA» (encendido de fábrica en la app). Solo tiene efecto si
     * además [encendida] es verdadero. Otra app que aloje el teclado: apagado.
     */
    fun corregirPalabras(): Boolean = false
}

fun interface CancelarNube {
    fun cancelar()
}

/** Qué se pide. [accion] y [modo] solo para IA; [origen] es el idioma del texto. */
data class PedidoNube(
    val texto: String,
    val origen: Idioma,
    val traducir: Boolean,
    val modo: ModoEscritura? = null,
    val accion: AccionTexto? = null,
    /** v0.2.10: solo arreglar palabras mal oídas, puntuación y mayúsculas de un dictado. */
    val corregirDictado: Boolean = false,
    /** v1.0.3: elegir entre los candidatos del corrector local según la oración en curso ([ReglasCorrectorIA]). */
    val corregirPalabra: Boolean = false,
    /** Guía de pantalla: [texto] es la meta, los pasos dados y la pantalla ya tapada (guia.PromptGuia). */
    val guiarPantalla: Boolean = false,
)

/** [proveedor]: nombre visible de quien respondió (null si no respondió nadie). */
data class RespuestaNube(val texto: String?, val proveedor: String?)

/**
 * Las reglas de lo que puede salir a la red, en un solo lugar y comprobables sin teléfono.
 * El panel las mira al tocar IA o Traducir y otra vez al llegar la respuesta.
 */
object ReglasNube {
    /** Igual que la traducción local: entre 1 y 4.000 caracteres. */
    const val MAXIMO = 4_000

    /**
     * [permitida] es `revisionPermitida()` del teclado: campo vigente, no es contraseña ni dato
     * sensible, no está el modo privado, el teléfono no está bloqueado y no se está dictando.
     */
    fun puedeSalir(texto: String, permitida: Boolean, ayuda: AyudaNube?): Boolean =
        permitida && ayuda != null && texto.isNotBlank() && texto.length <= MAXIMO && ayuda.encendida()

    /**
     * Internet está encendido y se permitía, pero el texto pasa de [MAXIMO]: no sale nada, se usan las
     * reglas locales y el panel debe decirlo.
     */
    fun demasiadoLargo(texto: String, permitida: Boolean, ayuda: AyudaNube?): Boolean =
        permitida && ayuda != null && texto.length > MAXIMO && ayuda.encendida()

    val AVISO_LARGO get() = Interfaz.t(
        // 1.4.0: vale para Internet y para la IA del teléfono.
        "Texto muy largo para la IA (más de 4.000 caracteres) · Se usaron las reglas locales",
        "Text too long for the AI (over 4,000 characters) · Local rules were used",
    )

    /** La ayuda de la app que aloja el teclado, si la hay. */
    fun de(contexto: android.content.Context): AyudaNube? = contexto.applicationContext as? AyudaNube
}
