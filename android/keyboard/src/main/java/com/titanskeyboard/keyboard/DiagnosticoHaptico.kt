package com.titanskeyboard.keyboard

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.VibrationEffect
import android.view.HapticFeedbackConstants
import android.view.View

internal enum class RutaHaptica { NATIVA, REFERENCIA }

internal enum class ResultadoPruebaHaptica {
    AJUSTE_DESACTIVADO, AJUSTE_DESCONOCIDO, SIN_MOTOR, SIN_PERMISO,
    NATIVA_ACEPTADA, NATIVA_NO_ACEPTADA, REFERENCIA_SOLICITADA,
}

internal data class EstadoHaptico(
    val ajusteTactil: Boolean?,
    val motorDisponible: Boolean,
    val controlaAmplitud: Boolean,
    val admiteTick: Boolean,
    val permisoVibracion: Boolean,
) {
    fun probar(
        ruta: RutaHaptica,
        nativo: () -> Boolean,
        referencia: () -> Unit,
    ): ResultadoPruebaHaptica {
        if (ajusteTactil == false) return ResultadoPruebaHaptica.AJUSTE_DESACTIVADO
        return try {
            when (ruta) {
                RutaHaptica.NATIVA -> if (nativo()) ResultadoPruebaHaptica.NATIVA_ACEPTADA
                    else ResultadoPruebaHaptica.NATIVA_NO_ACEPTADA
                RutaHaptica.REFERENCIA -> when {
                    ajusteTactil == null -> ResultadoPruebaHaptica.AJUSTE_DESCONOCIDO
                    !motorDisponible -> ResultadoPruebaHaptica.SIN_MOTOR
                    !permisoVibracion -> ResultadoPruebaHaptica.SIN_PERMISO
                    else -> {
                        referencia()
                        ResultadoPruebaHaptica.REFERENCIA_SOLICITADA
                    }
                }
            }
        } catch (_: SecurityException) {
            ResultadoPruebaHaptica.SIN_PERMISO
        }
    }
}

/** Diagnóstico interactivo de Ajustes, separado de la respuesta al teclear. */
internal class DiagnosticoHaptico(private val contexto: Context) {
    private val pulso = PulsoTactil(contexto)

    fun estado(): EstadoHaptico {
        val vibrador = pulso.vibrador
        val motor = vibrador.hasVibrator()
        return EstadoHaptico(
            ajusteTactil = ajusteHapticoAndroid(contexto),
            motorDisponible = motor,
            controlaAmplitud = motor && vibrador.hasAmplitudeControl(),
            admiteTick = motor && vibrador.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_TICK),
            permisoVibracion = contexto.checkSelfPermission(Manifest.permission.VIBRATE) == PackageManager.PERMISSION_GRANTED,
        )
    }

    fun probar(ruta: RutaHaptica, anfitrion: View, estadoActual: EstadoHaptico): ResultadoPruebaHaptica =
        estadoActual.probar(
            ruta,
            nativo = { anfitrion.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP) },
            referencia = ::pulsoReferencia,
        )

    private fun pulsoReferencia() {
        pulso.enviar(pulso.crear(NivelHaptico.SUAVE.duracionMs))
    }
}
