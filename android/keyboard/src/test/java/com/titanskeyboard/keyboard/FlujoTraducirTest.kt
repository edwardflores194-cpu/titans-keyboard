package com.titanskeyboard.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test

/** 1.4.0 · Pantalla Traducir: hablar → Corregir → Traducir, y qué se usa para cada paso. */
class FlujoTraducirTest {
    private class Ayuda(private val encendida: Boolean) : AyudaNube {
        override fun encendida() = encendida
        override fun pedir(pedido: PedidoNube, alTerminar: (RespuestaNube) -> Unit) = CancelarNube { }
    }

    @Test fun ordenDelFlujo() {
        val flujo = FlujoTraducir()
        flujo.abrir(Idioma.ES, hayTexto = false)
        assertEquals(FlujoTraducir.Paso.ESCRIBIR, flujo.paso)
        flujo.dictado(Idioma.EN, hayTexto = true)
        assertEquals(FlujoTraducir.Paso.CORREGIR, flujo.paso)
        assertEquals(Idioma.EN, flujo.idiomaTexto) // se corrige en el idioma hablado
        flujo.corregido()
        assertEquals(FlujoTraducir.Paso.TRADUCIR, flujo.paso)
        flujo.traducido(Idioma.ES)
        assertEquals(FlujoTraducir.Paso.LISTO, flujo.paso)
        assertEquals(Idioma.ES, flujo.idiomaTexto)
        flujo.editado(hayTexto = true)
        assertEquals(FlujoTraducir.Paso.CORREGIR, flujo.paso)
    }

    @Test fun sinTextoNoSeSaltaACorregidoNiSeQuedaDictando() {
        val flujo = FlujoTraducir()
        flujo.abrir(Idioma.ES, hayTexto = false)
        flujo.corregido()
        assertEquals(FlujoTraducir.Paso.ESCRIBIR, flujo.paso)
        flujo.dictadoSinTexto(hayTexto = false)
        assertEquals(FlujoTraducir.Paso.ESCRIBIR, flujo.paso)
        flujo.abrir(Idioma.ES, hayTexto = true)
        assertEquals(FlujoTraducir.Paso.CORREGIR, flujo.paso)
    }

    @Test fun elBotonEsElDestino() {
        assertEquals(Idioma.ES, FlujoTraducir.origenPara(Idioma.EN))
        assertEquals(Idioma.EN, FlujoTraducir.origenPara(Idioma.ES))
    }

    @Test fun corregirUsaLaIASoloSiEstaEncendidaYPuedeSalir() {
        val texto = "hola como estas"
        assertEquals(FlujoTraducir.Corregir.IA, FlujoTraducir.decidirCorregir(texto, true, Ayuda(true)))
        assertEquals(FlujoTraducir.Corregir.TELEFONO, FlujoTraducir.decidirCorregir(texto, true, Ayuda(false)))
        assertEquals(FlujoTraducir.Corregir.TELEFONO, FlujoTraducir.decidirCorregir(texto, true, null))
        assertEquals(FlujoTraducir.Corregir.NADA, FlujoTraducir.decidirCorregir(texto, false, Ayuda(true)))
        assertEquals(FlujoTraducir.Corregir.NADA, FlujoTraducir.decidirCorregir("  ", true, Ayuda(true)))
        assertEquals(FlujoTraducir.Corregir.NADA, FlujoTraducir.decidirCorregir("¿?!", true, Ayuda(true)))
        assertEquals(FlujoTraducir.Corregir.LARGO, FlujoTraducir.decidirCorregir("a".repeat(ReglasNube.MAXIMO + 1), true, Ayuda(true)))
    }

    @Test fun traducirDiceConQueSeHizo() {
        assertEquals(FlujoTraducir.Fuente.IA, FlujoTraducir.fuenteTraduccion("hola", true, Ayuda(true)))
        assertEquals(FlujoTraducir.Fuente.TELEFONO, FlujoTraducir.fuenteTraduccion("hola", true, Ayuda(false)))
        assertEquals(FlujoTraducir.Fuente.TELEFONO, FlujoTraducir.fuenteTraduccion("hola", false, Ayuda(true)))
        assertEquals(FlujoTraducir.Fuente.TELEFONO, FlujoTraducir.fuenteTraduccion("hola", true, null))
    }

    // ---------- 1.4.0 · Un solo micrófono ----------

    @Test fun elMicrofonoDelTecladoSoloDictaEnTraducir() {
        assertEquals(true, FlujoTraducir.microfonoEnRevision(modoTraducir = true, revisionPermitida = true))
        assertEquals(false, FlujoTraducir.microfonoEnRevision(modoTraducir = false, revisionPermitida = true)) // Revisión normal
        assertEquals(false, FlujoTraducir.microfonoEnRevision(modoTraducir = true, revisionPermitida = false)) // contraseña, privado…
        assertEquals(false, FlujoTraducir.Paso.entries.any { it.name == "DICTANDO" })
    }

    @Test fun traducirYaNoTieneBotonHablar() {
        val panel = java.io.File("src/main/java/com/titanskeyboard/keyboard/PanelRevision.kt").readText()
        assertEquals(false, "tk_trad_hablar" in panel)
        assertEquals(false, "hablarParaTraducir" in panel)
        val ime = java.io.File("src/main/java/com/titanskeyboard/keyboard/TitansInputMethodService.kt").readText()
        assertEquals(true, "FlujoTraducir.microfonoEnRevision(" in ime)
        val vista = java.io.File("src/main/java/com/titanskeyboard/keyboard/TecladoVista.kt").readText()
        assertEquals(true, "FlujoTraducir.microfonoEnRevision(" in vista)
        for (carpeta in listOf("values", "values-es", "values-en")) {
            val textos = java.io.File("src/main/res/$carpeta/strings.xml").readText()
            assertEquals(carpeta, false, "tk_trad_hablar" in textos)
            assertEquals(carpeta, false, Regex("<string name=\"tk_trad_(vacio|sin_voz)\">[^<]*(Hablar|Speak)").containsMatchIn(textos))
        }
    }

    // ---------- 1.4.0 · Arreglos tras la revisión ----------

    @Test fun elTextoPrevioSoloVuelveEnElMismoCampo() {
        assertEquals(true, FlujoTraducir.puedeVolver(5, 5, true))
        assertEquals(false, FlujoTraducir.puedeVolver(5, 6, true)) // cambió de campo o de app
        assertEquals(false, FlujoTraducir.puedeVolver(5, 5, false)) // contraseña, bloqueado, privado…
    }

    @Test fun corregirEsLaAccionNormalEnElIdiomaHablado() {
        val pedido = FlujoTraducir.pedidoCorregir("hello", Idioma.EN)
        assertEquals(AccionTexto.CORREGIR, pedido.accion)
        assertEquals(Idioma.EN, pedido.origen)
        assertEquals(false, pedido.corregirDictado)
        assertEquals(false, pedido.traducir)
    }

    @Test fun traducirNoMandaALaIALoQueParecePrivado() {
        val privado = "mi tarjeta es 4111 1111 1111 1111"
        assertEquals(true, CorreccionDictado.pareceDatoPrivado(privado))
        assertEquals(FlujoTraducir.Fuente.PRIVADO, FlujoTraducir.fuenteTraduccion(privado, true, Ayuda(true)))
        assertEquals(FlujoTraducir.Corregir.PRIVADO, FlujoTraducir.decidirCorregir(privado, true, Ayuda(true)))
        assertEquals(FlujoTraducir.Fuente.TELEFONO, FlujoTraducir.fuenteTraduccion(privado, true, Ayuda(false)))
    }

    @Test fun sinRespuestaDiceQuienFallo() {
        assertEquals(TraductorConNube.SIN_RESPUESTA, TraductorConNube.sinRespuesta(true))
        assertEquals(true, TraductorConNube.sinRespuesta(false).contains("IA del teléfono"))
        assertEquals(false, ReglasNube.AVISO_LARGO.contains("Internet"))
    }

    @Test fun otraAppQueAlojeElTecladoUsaEncendidaComoInternet() {
        assertEquals(true, Ayuda(true).internetListo())
        assertEquals(false, Ayuda(false).internetListo())
    }
}
