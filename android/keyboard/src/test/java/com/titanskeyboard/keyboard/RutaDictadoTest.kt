package com.titanskeyboard.keyboard

import android.media.AudioDeviceInfo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RutaDictadoTest {
    @Test fun soloScoYBleSeAnuncianComoMicrofonoBluetooth() {
        assertTrue(RutaDictado(9, AudioDeviceInfo.TYPE_BLUETOOTH_SCO).bluetooth)
        assertTrue(RutaDictado(8, AudioDeviceInfo.TYPE_BLE_HEADSET).bluetooth)
        assertFalse(RutaDictado(1, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP).bluetooth)
        assertFalse(RutaDictado(2, AudioDeviceInfo.TYPE_BUILTIN_MIC).bluetooth)
    }

    @Test fun laPreferenciaNoAutorizaUnaRutaDistinta() {
        val interno = RutaDictado(2, AudioDeviceInfo.TYPE_BUILTIN_MIC)
        val auricular = RutaDictado(7, AudioDeviceInfo.TYPE_BLUETOOTH_SCO)
        assertFalse(interno.acepta(soloBluetooth = true, solicitado = null))
        assertTrue(interno.acepta(soloBluetooth = false, solicitado = null))
        assertTrue(auricular.acepta(soloBluetooth = true, solicitado = 7))
        assertFalse(auricular.acepta(soloBluetooth = true, solicitado = 8))
    }

    @Test fun interrumpeAntePerdidaOCambioDeDispositivoOTipo() {
        val auricular = RutaDictado(7, AudioDeviceInfo.TYPE_BLE_HEADSET)
        assertTrue(auricular.sigue(7, AudioDeviceInfo.TYPE_BLE_HEADSET))
        assertFalse(auricular.sigue(null, null))
        assertFalse(auricular.sigue(9, AudioDeviceInfo.TYPE_BLE_HEADSET))
        assertFalse(auricular.sigue(7, AudioDeviceInfo.TYPE_BUILTIN_MIC))
    }
}
