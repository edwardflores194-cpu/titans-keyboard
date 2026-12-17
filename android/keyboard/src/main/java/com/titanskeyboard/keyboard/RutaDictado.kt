package com.titanskeyboard.keyboard

import android.media.AudioDeviceInfo

/** Fija la entrada observada. Un cambio de micrófono exige iniciar otra captura. */
internal data class RutaDictado(val dispositivo: Int, val tipo: Int) {
    val bluetooth get() = esBluetooth(tipo)

    fun acepta(soloBluetooth: Boolean, solicitado: Int?): Boolean =
        dispositivo > 0 && (!soloBluetooth || bluetooth) && (solicitado == null || solicitado == dispositivo)

    fun sigue(idActual: Int?, tipoActual: Int?): Boolean = idActual == dispositivo && tipoActual == tipo

    companion object {
        fun esBluetooth(tipo: Int) =
            tipo == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || tipo == AudioDeviceInfo.TYPE_BLE_HEADSET
    }
}
