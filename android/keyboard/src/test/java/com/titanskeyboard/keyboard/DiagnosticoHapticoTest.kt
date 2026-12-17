package com.titanskeyboard.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test

class DiagnosticoHapticoTest {
    private val disponible = EstadoHaptico(true, true, true, true, true)

    @Test fun ajusteDelSistemaDesactivadoBloqueaAmbasRutas() {
        val estado = disponible.copy(ajusteTactil = false)
        for (ruta in RutaHaptica.entries) {
            assertEquals(ResultadoPruebaHaptica.AJUSTE_DESACTIVADO, estado.probar(ruta, ::inesperada, ::inesperada))
        }
    }

    @Test fun sinAjusteLegibleSoloSePermiteLaRutaQueControlaAndroid() {
        val estado = disponible.copy(ajusteTactil = null)
        assertEquals(ResultadoPruebaHaptica.AJUSTE_DESCONOCIDO,
            estado.probar(RutaHaptica.REFERENCIA, ::inesperada, ::inesperada))
        assertEquals(ResultadoPruebaHaptica.NATIVA_NO_ACEPTADA,
            estado.probar(RutaHaptica.NATIVA, { false }, ::inesperada))
    }

    @Test fun pulsoNativoComunicaLaRespuestaSinAlternativaAutomatica() {
        val estado = disponible.copy(motorDisponible = false, permisoVibracion = false)
        assertEquals(ResultadoPruebaHaptica.NATIVA_ACEPTADA,
            estado.probar(RutaHaptica.NATIVA, { true }, ::inesperada))
        assertEquals(ResultadoPruebaHaptica.NATIVA_NO_ACEPTADA,
            estado.probar(RutaHaptica.NATIVA, { false }, ::inesperada))
    }

    @Test fun laReferenciaFuncionaSinControlDeAmplitudNiTickYSoloSeSolicitaUnaVez() {
        val estado = disponible.copy(controlaAmplitud = false, admiteTick = false)
        var veces = 0
        val resultado = estado.probar(RutaHaptica.REFERENCIA, ::inesperada) { veces++ }
        assertEquals(ResultadoPruebaHaptica.REFERENCIA_SOLICITADA, resultado)
        assertEquals(1, veces)
    }

    @Test fun laReferenciaDistingueAusenciaDeMotorYDenegacionDePermiso() {
        assertEquals(ResultadoPruebaHaptica.SIN_MOTOR,
            disponible.copy(motorDisponible = false).probar(RutaHaptica.REFERENCIA, ::inesperada, ::inesperada))
        assertEquals(ResultadoPruebaHaptica.SIN_PERMISO,
            disponible.copy(permisoVibracion = false).probar(RutaHaptica.REFERENCIA, ::inesperada, ::inesperada))
        assertEquals(ResultadoPruebaHaptica.SIN_PERMISO,
            disponible.probar(RutaHaptica.REFERENCIA, ::inesperada) { throw SecurityException() })
    }

    private fun inesperada(): Nothing = error("No se debía solicitar este pulso")
}
