package com.titanskeyboard.keyboard

import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection

/**
 * Qué hace la tecla ↵:
 * - Buscar, Ir y Siguiente ejecutan la acción del campo, solo cuando la persona toca la tecla.
 * - Hecho esconde el teclado, como antes.
 * - Enviar NUNCA se ejecuta: el teclado jamás manda un mensaje por su cuenta.
 * - Sin acción, con IME_FLAG_NO_ENTER_ACTION o en campos de varias líneas se conserva lo de antes:
 *   salto de línea en varias líneas y esconder el teclado en una sola línea (un salto de línea en un
 *   campo de una línea puede hacer que la app envíe, así que no se escribe).
 */
internal sealed class DecisionIntro {
    data object SaltoDeLinea : DecisionIntro()
    data object Ocultar : DecisionIntro()
    data class AccionDelCampo(val accion: Int) : DecisionIntro()

    companion object {
        /** Únicas acciones que la tecla puede ejecutar. Enviar no está, a propósito. */
        val permitidas = setOf(EditorInfo.IME_ACTION_SEARCH, EditorInfo.IME_ACTION_GO, EditorInfo.IME_ACTION_NEXT)

        fun de(tipo: Int, opciones: Int, enRevision: Boolean): DecisionIntro {
            if (enRevision) return SaltoDeLinea
            val texto = tipo and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_TEXT
            val multilinea = texto && tipo and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0
            if (multilinea) return SaltoDeLinea
            val accion = opciones and EditorInfo.IME_MASK_ACTION
            val sinAccion = opciones and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0
            if (!sinAccion && accion in permitidas) return AccionDelCampo(accion)
            return Ocultar
        }

        /**
         * Aplica la decisión. Es el único lugar del teclado que llama a performEditorAction, y solo con
         * Buscar, Ir o Siguiente. Devuelve falso si la app no aceptó la acción.
         */
        fun aplicar(
            decision: DecisionIntro,
            conexion: InputConnection?,
            escribir: (String) -> Unit,
            ocultar: () -> Unit,
        ): Boolean = when (decision) {
            SaltoDeLinea -> { escribir("\n"); true }
            Ocultar -> { ocultar(); true }
            is AccionDelCampo -> {
                if (decision.accion !in permitidas || decision.accion == EditorInfo.IME_ACTION_SEND) false
                else try { conexion?.performEditorAction(decision.accion) == true } catch (_: RuntimeException) { false }
            }
        }
    }
}

/**
 * v0.2.8: dibujo de la tecla Intro (dorada, icono oscuro). Palomita de fábrica (ocultar el teclado o
 * terminar); flecha de retorno cuando la tecla escribe un salto de línea (campos de varias líneas y la
 * revisión); palabra cuando el campo pide Buscar, Ir o Siguiente. Enviar sigue sin ejecutarse nunca.
 */
internal enum class IconoIntro {
    PALOMITA, RETORNO, PALABRA;

    companion object {
        fun de(decision: DecisionIntro): IconoIntro = when (decision) {
            DecisionIntro.SaltoDeLinea -> RETORNO
            DecisionIntro.Ocultar -> PALOMITA
            is DecisionIntro.AccionDelCampo -> PALABRA
        }
    }
}
