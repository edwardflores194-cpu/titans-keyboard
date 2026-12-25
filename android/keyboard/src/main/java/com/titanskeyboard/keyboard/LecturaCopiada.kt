package com.titanskeyboard.keyboard

/**
 * v0.2.3 · C1: «Escuchar» con lo copiado.
 *
 * Regla simple: si hay texto seleccionado en el campo, Escuchar lee lo seleccionado (como antes).
 * Si no hay nada seleccionado, lee lo último que copiaste. El portapapeles solo se mira en ese
 * momento, al tocar Escuchar; nunca en segundo plano, nunca se guarda y no se escribe en registros.
 * No sale del teléfono; un clip marcado como privado (contraseñas) no se lee.
 */
internal object LecturaCopiada {
    const val MAXIMO = 12_000

    sealed interface Resultado {
        data class Leer(val texto: String) : Resultado
        data object SinTexto : Resultado
        data object Sensible : Resultado
        data object Largo : Resultado
    }

    fun decidir(copiado: CharSequence?, sensible: Boolean): Resultado {
        if (sensible) return Resultado.Sensible
        val texto = copiado?.toString()?.trim().orEmpty()
        return when {
            texto.isEmpty() -> Resultado.SinTexto
            texto.length > MAXIMO -> Resultado.Largo
            else -> Resultado.Leer(texto)
        }
    }
}
