package com.titanskeyboard.keyboard.hablar

import android.content.Context
import com.titanskeyboard.keyboard.Interfaz
import com.titanskeyboard.keyboard.guia.AjustesGuia
import com.titanskeyboard.keyboard.guia.LecturaPantalla
import com.titanskeyboard.keyboard.guia.MotivoBloqueo
import com.titanskeyboard.keyboard.guia.PuenteGuia
import com.titanskeyboard.keyboard.guia.ResultadoLectura
import com.titanskeyboard.keyboard.guia.visible
import java.util.concurrent.Executor

/**
 * 1.5.0 · La pantalla para «Hablar con la IA»: la misma lectura de la guía (sin bancos, contraseñas ni ajustes en Modo seguro)
 * y tapada con OcultarDatos ([LecturaPantalla.texto]). Solo si la persona ya encendió «Guía de pantalla» en Accesibilidad.
 */
internal class PantallaHablar(private val contexto: Context, private val hilo: Executor) : PantallaCharla {
    override fun leer(alTerminar: (PantallaCharla.Lectura) -> Unit) {
        val fuente = PuenteGuia.fuente ?: return alTerminar(PantallaCharla.Lectura.No(sinServicio()))
        // El aviso de la guía (el texto de la pantalla va a la IA) tiene que estar aceptado, igual que en «Guíame».
        if (!AjustesGuia(contexto).avisoGuiaVisto) return alTerminar(PantallaCharla.Lectura.No(sinAviso()))
        hilo.execute {
            val lectura = try {
                when (val r = fuente.leerParaMostrar()) {
                    is ResultadoLectura.Texto -> {
                        val texto = LecturaPantalla.texto(r.elementos.map { it.visible() })
                        if (texto.isBlank()) PantallaCharla.Lectura.No(Interfaz.t("No veo texto en esta pantalla.", "I don’t see any text on this screen."))
                        else PantallaCharla.Lectura.Texto(if (r.recortado) texto + Interfaz.t(" (hay más texto que no cupo)", " (there is more text that didn’t fit)") else texto)
                    }
                    is ResultadoLectura.Bloqueada -> PantallaCharla.Lectura.No(if (r.motivo == MotivoBloqueo.GUIA_APAGADA) apagada() else r.motivo.explicacion())
                    ResultadoLectura.SinServicio -> PantallaCharla.Lectura.No(sinServicio())
                }
            } catch (_: RuntimeException) {
                PantallaCharla.Lectura.No(Interfaz.t("No pude leer la pantalla.", "I couldn’t read the screen."))
            }
            contexto.mainExecutor.execute { alTerminar(lectura) }
        }
    }

    // Los nombres son los de las pantallas de verdad: sección y casilla «Guía de pantalla», «Activar» (acepta el aviso y abre
    // Accesibilidad) y, en Android, el servicio «Guía de pantalla».
    private fun sinServicio() = Interfaz.t(
        "Para ver tu pantalla falta encender la Guía de pantalla. Abre Ajustes de Titans Keyboard, sección Guía de pantalla, " +
            "marca la casilla y toca Activar. Se abre Accesibilidad: busca Guía de pantalla (en Samsung, dentro de Apps instaladas) y enciéndela.",
        "To see your screen, Screen guide needs to be on. Open Titans Keyboard Settings, Screen guide section, check the box and tap " +
            "Turn on. Accessibility opens: find Screen guide (on Samsung, under Installed apps) and turn it on.",
    )

    private fun apagada() = Interfaz.t(
        "La Guía de pantalla está apagada. Abre Ajustes de Titans Keyboard, sección Guía de pantalla, marca la casilla y toca Activar.",
        "Screen guide is off. Open Titans Keyboard Settings, Screen guide section, check the box and tap Turn on.",
    )

    private fun sinAviso() = Interfaz.t(
        "Falta aceptar una sola vez el aviso para leer tu pantalla. Cierra con la X, mantén pulsado el botón IA, toca Guíame y luego Entendido.",
        "You need to accept the screen notice once. Close with the X, press and hold the AI button, tap Guide me and then Got it.",
    )
}
