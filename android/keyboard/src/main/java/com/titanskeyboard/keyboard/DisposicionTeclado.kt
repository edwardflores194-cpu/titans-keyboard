package com.titanskeyboard.keyboard

import android.content.SharedPreferences

/**
 * v0.2.2 · Punto 1: las sugerencias ya no tienen una fila propia (era la franja vacía entre los
 * iconos y los números). Ocupan la fila de iconos mientras hay una palabra en curso, como Gboard,
 * aunque no haya coincidencias; los iconos vuelven con espacio, signo o cambio de campo. El
 * micrófono se queda siempre. La fila mide lo mismo en los dos modos, así que las teclas nunca se
 * mueven bajo el dedo, y los iconos no reaparecen a mitad de palabra donde estaban las sugerencias.
 */
internal object BarraSugerencias {
    fun mostrar(permitidas: Boolean, enPalabra: Boolean): Boolean = permitidas && enPalabra

    /** Tras escribir [texto]: una letra sigue la palabra; espacio, signo o número la terminan. */
    fun sigueLaPalabra(texto: String): Boolean = texto.lastOrNull()?.isLetter() == true

    /** Un movimiento del cursor que no hizo el teclado obliga a volver a mirar si hay palabra. */
    fun revisarCursor(filaEnPalabra: Boolean, movimientoPropio: Boolean): Boolean =
        filaEnPalabra && !movimientoPropio

    /** v0.2.8: con sugerencias se quedan Ajustes y Emoji (izquierda) y el micrófono (derecha). */
    fun herramientaVisible(accion: AccionTeclado, conSugerencias: Boolean): Boolean =
        !conSugerencias || accion in fijasConSugerencias

    private val fijasConSugerencias = setOf(AccionTeclado.AJUSTES, AccionTeclado.EMOJI, AccionTeclado.DICTAR)
}

/**
 * v0.2.2 · Punto 2: mano con la que se sostiene el teléfono. Con la derecha (de fábrica), «Insertar»
 * va a la derecha, al alcance del pulgar, y «Cancelar» a la izquierda. Con la izquierda, al revés.
 */
enum class ManoTeclado {
    DERECHA, IZQUIERDA;

    /** Orden de izquierda a derecha de un par «Cancelar» / «Insertar». */
    fun <T> ordenar(cancelar: T, insertar: T): List<T> =
        if (this == DERECHA) listOf(cancelar, insertar) else listOf(insertar, cancelar)

    fun guardar(preferencias: SharedPreferences) {
        preferencias.edit().putString(CLAVE, name).apply()
    }

    companion object {
        const val CLAVE = "mano"
        fun de(valor: String?): ManoTeclado = if (valor == IZQUIERDA.name) IZQUIERDA else DERECHA
        fun leer(preferencias: SharedPreferences): ManoTeclado = de(preferencias.getString(CLAVE, null))
    }
}

/**
 * v0.2.8: «Pantalla grande» y «Modo privado» salieron de la fila de iconos y viven en Ajustes (la
 * pantalla del engranaje). Se guardan aquí para que el teclado y Ajustes lean lo mismo.
 * - Pantalla grande: con las teclas a la vista, muestra la fila Todo, Copiar, Pegar, Cortar, Deshacer,
 *   Rehacer (lo que hacía el botón Ampliar fuera de la revisión).
 * - Modo privado: sin sugerencias, voz ni asistencia (lo mismo que el escudo). Mantener pulsado el
 *   engranaje lo activa o lo quita sin salir del campo.
 */
object AjustesBarra {
    const val PANTALLA_GRANDE = "pantalla_grande"
    const val PRIVADO = "privado_manual"

    fun pantallaGrande(preferencias: SharedPreferences): Boolean = preferencias.getBoolean(PANTALLA_GRANDE, false)
    fun privado(preferencias: SharedPreferences): Boolean = preferencias.getBoolean(PRIVADO, false)

    /** La fila de edición se ve si se pidió a mano (revisión, dictado) o, sin revisión, con Pantalla grande. */
    internal fun ampliadoVisible(ampliado: Boolean, pantallaGrande: Boolean, enRevision: Boolean): Boolean =
        ampliado || pantallaGrande && !enRevision
}
