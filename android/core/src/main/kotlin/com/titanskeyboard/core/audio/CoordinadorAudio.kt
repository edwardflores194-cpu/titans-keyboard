package com.titanskeyboard.core.audio

/** Arbitra la captura dentro del proceso. Una reserva no es permiso para abrir el grabador. */
class CoordinadorAudio {
    enum class Uso { ASISTENTE_VOZ, INTERRUPTOR, CONVERSACION, RECONOCEDOR_ANDROID, TECLADO }

    private var activo: Turno? = null
    private var pendiente: Turno? = null
    private var conversacion: Any? = null

    @Synchronized
    fun marcarConversacion(propietario: Any, activa: Boolean) {
        if (activa) {
            conversacion = propietario
            if (pendiente?.uso == Uso.TECLADO) pendiente = null
        } else if (conversacion === propietario) conversacion = null
    }

    @Synchronized
    fun reservar(uso: Uso): Turno? {
        if (pendiente != null || uso == Uso.TECLADO && conversacion != null) return null
        val actual = activo
        if (actual != null) {
            val cedeAsistente = actual.uso == Uso.ASISTENTE_VOZ && uso != Uso.ASISTENTE_VOZ
            val cedeTeclado = actual.uso == Uso.TECLADO && conversacion != null &&
                (uso == Uso.CONVERSACION || uso == Uso.INTERRUPTOR)
            if (!cedeAsistente && !cedeTeclado) return null
        }
        return Turno(uso).also { pendiente = it }
    }

    /** v0.2.3: alguien tiene o espera el micrófono (por ejemplo, el dictado). Solo consulta. */
    @Synchronized
    fun ocupado(): Boolean = activo != null || pendiente != null

    @Synchronized
    private fun tomar(turno: Turno): Boolean {
        if (activo === turno) return true
        if (pendiente !== turno || activo != null || turno.uso == Uso.TECLADO && conversacion != null) return false
        pendiente = null
        activo = turno
        return true
    }

    @Synchronized
    private fun puedeContinuar(turno: Turno): Boolean =
        activo === turno && (turno.uso != Uso.ASISTENTE_VOZ || pendiente == null) &&
            (turno.uso != Uso.TECLADO || conversacion == null)

    @Synchronized
    private fun sigueReservado(turno: Turno): Boolean = activo === turno || pendiente === turno

    @Synchronized
    private fun cerrar(turno: Turno) {
        if (pendiente === turno) pendiente = null
        if (activo === turno) activo = null
    }

    inner class Turno internal constructor(val uso: Uso) : AutoCloseable {
        fun tomar(): Boolean = this@CoordinadorAudio.tomar(this)
        fun puedeContinuar(): Boolean = this@CoordinadorAudio.puedeContinuar(this)
        fun sigueReservado(): Boolean = this@CoordinadorAudio.sigueReservado(this)
        override fun close() = this@CoordinadorAudio.cerrar(this)
    }

    companion object {
        val compartido = CoordinadorAudio()
    }
}
