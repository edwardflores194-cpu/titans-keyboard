package com.titanskeyboard.keyboard.hablar

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.titanskeyboard.core.audio.CoordinadorAudio
import com.titanskeyboard.keyboard.CapturaDictado
import com.titanskeyboard.keyboard.ControlDictado
import com.titanskeyboard.keyboard.EventosDictado
import com.titanskeyboard.keyboard.Idioma
import com.titanskeyboard.keyboard.Interfaz
import com.titanskeyboard.keyboard.OrdenDictado
import com.titanskeyboard.keyboard.ReconocedorPcm
import com.titanskeyboard.keyboard.SegmentoDictado
import com.titanskeyboard.keyboard.TextoDictado
import com.titanskeyboard.keyboard.guia.OidoVivo
import com.titanskeyboard.keyboard.guia.PipGuia
import java.util.concurrent.Executor

/**
 * 1.5.0 · Un turno de micrófono de «Hablar con la IA»: el MISMO dictado sin Internet del teclado ([CapturaDictado], con el
 * motor escogido en Ajustes, el mismo turno de micrófono y los mismos controles de permiso, bloqueo y llamada). El audio no
 * se guarda ni sale del teléfono. [trabajo] es el hilo del dictado: nunca hay dos capturas a la vez.
 */
internal class OidoHablar(
    private val app: Context,
    private val trabajo: Executor,
    private val idiomaTeclas: () -> Idioma,
    /** Prepara el motor (hilo principal); lo que devuelve lo abre en el hilo del dictado. */
    private val motor: (alDetectar: (Idioma) -> Unit) -> () -> ReconocedorPcm,
    private val corregir: (String, Idioma) -> String,
    private val alNivel: (Float) -> Unit,
    /** Dejó de oír por la pausa; cuánto duró esa pausa. */
    private val alCallar: (pausaMs: Long) -> Unit,
) : OidoCharla {
    private val principal = Handler(Looper.getMainLooper())
    private var control: ControlDictado? = null
    private val captura by lazy { CapturaDictado(app) }

    override fun empezar(pip: Boolean, oyente: OidoCharla.Oyente) {
        cancelar()
        com.titanskeyboard.keyboard.ReglasVozTitans.alEscuchar(app, soltar = false) // 1.6.0
        val orden = ControlDictado()
        control = orden
        var idioma = idiomaTeclas()
        val texto = TextoDictado()
        var fin: FinDeHabla? = null
        fun vale() = control === orden
        val abrir = motor { detectado -> principal.post { if (vale()) idioma = detectado } }
        val revisar = object : Runnable {
            override fun run() {
                if (!vale() || orden.actual != OrdenDictado.CAPTURAR) return
                val ahora = SystemClock.elapsedRealtime()
                when (fin?.revisar(ahora)) {
                    FinDeHabla.Accion.TERMINAR, FinDeHabla.Accion.SIN_VOZ -> {
                        orden.finalizar()
                        alCallar(fin?.callada(ahora) ?: 0)
                    }
                    else -> principal.postDelayed(this, 150)
                }
            }
        }
        val eventos = object : EventosDictado {
            override fun inicio(desde: Long) {
                principal.post {
                    if (!vale()) return@post
                    fin = FinDeHabla(SystemClock.elapsedRealtime())
                    oyente.abierto()
                    revisar.run()
                }
            }
            override fun nivel(amplitud: Float) {
                principal.post {
                    if (!vale()) return@post
                    fin?.nivel(amplitud, SystemClock.elapsedRealtime())
                    alNivel(amplitud)
                }
            }
            override fun parcial(texto: String) = oyo(texto)
            override fun confirmar(segmento: SegmentoDictado) {
                principal.post { if (vale()) texto.agregar(corregir(segmento.texto, idioma)) }
                oyo("")
            }
            private fun oyo(parte: String) {
                principal.post {
                    if (!vale()) return@post
                    val todo = texto.conParcial(parte)
                    fin?.texto(todo, SystemClock.elapsedRealtime())
                    oyente.parcial(todo)
                }
            }
        }
        val tarea = Runnable {
            var completo = false
            var turno: CoordinadorAudio.Turno? = null
            try {
                if (orden.actual == OrdenDictado.CAPTURAR) turno = CoordinadorAudio.compartido.reservar(CoordinadorAudio.Uso.TECLADO)
                val hasta = SystemClock.elapsedRealtime() + 2_000
                while (turno != null && orden.actual == OrdenDictado.CAPTURAR) {
                    if (turno.tomar()) {
                        if (pip) {
                            PipGuia.agudo()
                            Thread.sleep(OidoVivo.TRAS_PIP_MS) // que el micrófono no grabe el pip
                        }
                        completo = captura.capturar(orden, turno::puedeContinuar, eventos, abrir)
                        break
                    }
                    if (!turno.sigueReservado() || SystemClock.elapsedRealtime() >= hasta) break
                    Thread.sleep(25)
                }
            } catch (_: Throwable) {
                // Como en el dictado: un error del motor nunca tumba el teclado, y no se escribe en registros.
            } finally {
                try { turno?.close() } catch (_: Throwable) { }
                principal.post {
                    if (!vale()) return@post
                    control = null
                    if (completo) oyente.termino(texto.conParcial(), idioma)
                    else oyente.fallo(Interfaz.t("No pude usar el micrófono. Toca el orbe para intentarlo otra vez.",
                        "I couldn’t use the microphone. Tap the orb to try again."))
                }
            }
        }
        try {
            trabajo.execute(tarea)
        } catch (_: RuntimeException) {
            control = null // el teclado se está cerrando
        }
    }

    override fun terminar() { control?.finalizar() }

    override fun cancelar() {
        control?.cancelar()
        control = null
    }
}
