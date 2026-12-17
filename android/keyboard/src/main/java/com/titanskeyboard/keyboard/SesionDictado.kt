package com.titanskeyboard.keyboard

import java.util.concurrent.atomic.AtomicReference

internal enum class OrdenDictado { CAPTURAR, FINALIZAR, CANCELAR }

internal class ControlDictado {
    private val orden = AtomicReference(OrdenDictado.CAPTURAR)
    val actual: OrdenDictado get() = orden.get()
    fun finalizar() = orden.compareAndSet(OrdenDictado.CAPTURAR, OrdenDictado.FINALIZAR)
    fun cancelar() = orden.set(OrdenDictado.CANCELAR)
}

internal class TextoDictado {
    private val segmentos = StringBuilder()

    fun agregar(texto: String) {
        val limpio = texto.trim()
        if (limpio.isNotEmpty()) {
            if (segmentos.isNotEmpty()) segmentos.append(' ')
            segmentos.append(limpio)
        }
    }

    fun conParcial(parcial: String = ""): String =
        listOf(segmentos.toString(), parcial.trim()).filter(String::isNotEmpty).joinToString(" ")
}

/** [crudo] es lo que devolvió el motor de voz; [texto] puede traer las correcciones de la Memoria. */
internal data class SegmentoDictado(val numero: Int, val texto: String, val crudo: String = texto)

internal class SesionDictado {
    enum class Estado { LISTO, PREPARANDO, GRABANDO, FINALIZANDO, BORRADOR }
    enum class Fin { BORRADOR, RECUPERADO, INSERTADO, SIN_TEXTO, INTERRUMPIDO }
    data class Captura(
        val modo: ModoDictado,
        val ancla: AnclaDictado?,
        val control: ControlDictado = ControlDictado(),
    )

    var estado = Estado.LISTO
        private set
    var texto = ""
        private set
    /** v0.2.2: el mismo dictado tal como lo devolvió el motor, sin correcciones. Solo en memoria. */
    var textoCrudo = ""
        private set
    var inicioGrabacion: Long? = null
        private set
    private var captura: Captura? = null
    private var acumulador = TextoDictado()
    private var acumuladorCrudo = TextoDictado()
    private var siguiente = 0

    fun iniciar(permitido: Boolean, modo: ModoDictado = ModoDictado.REVISION, ancla: AnclaDictado? = null): Captura? {
        if (!permitido || estado != Estado.LISTO || modo == ModoDictado.DIRECTO && ancla == null) return null
        estado = Estado.PREPARANDO
        return Captura(modo, ancla).also { captura = it }
    }

    val anclaDirecta get() = captura?.ancla
    val modoActivo get() = captura?.modo

    fun esActual(cual: Captura): Boolean = captura === cual

    fun graba(cual: Captura, desde: Long) {
        if (!esActual(cual) || estado != Estado.PREPARANDO) return
        inicioGrabacion = desde
        estado = Estado.GRABANDO
    }

    fun parcial(cual: Captura, valor: String) {
        if (esActual(cual) && estado == Estado.GRABANDO) {
            texto = acumulador.conParcial(valor)
        }
    }

    /** false indica que la secuencia o el destino fallaron y se debe cerrar la sesión. */
    fun confirmar(cual: Captura, segmento: SegmentoDictado, insertar: (String) -> Boolean): Boolean {
        if (!esActual(cual) || estado != Estado.GRABANDO && estado != Estado.FINALIZANDO) return true
        if (segmento.numero < siguiente) return true
        val limpio = segmento.texto.trim()
        if (segmento.numero != siguiente || limpio.isEmpty()) return false
        if (cual.modo == ModoDictado.DIRECTO && !insertar(limpio)) return false
        // Un editor del mismo proceso puede invalidar la sesión durante commitText.
        if (!esActual(cual)) return true
        siguiente++
        acumulador.agregar(limpio)
        acumuladorCrudo.agregar(segmento.crudo.ifBlank { limpio })
        texto = acumulador.conParcial()
        return true
    }

    fun finalizar() {
        val activa = captura ?: return
        if (activa.control.finalizar()) estado = Estado.FINALIZANDO
    }

    fun terminado(cual: Captura, completo: Boolean, recuperar: Boolean = false): Fin? {
        if (!esActual(cual)) return null
        val fin = when {
            !completo && recuperar && cual.modo == ModoDictado.REVISION && siguiente > 0 &&
                cual.control.actual != OrdenDictado.CANCELAR -> Fin.RECUPERADO
            !completo || estado != Estado.FINALIZANDO -> Fin.INTERRUMPIDO
            siguiente == 0 -> Fin.SIN_TEXTO
            cual.modo == ModoDictado.DIRECTO -> Fin.INSERTADO
            else -> Fin.BORRADOR
        }
        val borrador = if (fin == Fin.BORRADOR || fin == Fin.RECUPERADO) acumulador.conParcial() else ""
        val crudo = if (fin == Fin.BORRADOR || fin == Fin.RECUPERADO) acumuladorCrudo.conParcial() else ""
        invalidar()
        if (fin == Fin.BORRADOR || fin == Fin.RECUPERADO) {
            texto = borrador
            textoCrudo = crudo
            estado = Estado.BORRADOR
        }
        return fin
    }

    fun insertar(destino: DestinoTexto?): Boolean {
        if (estado != Estado.BORRADOR || destino?.insertar(texto) != true) return false
        invalidar()
        return true
    }

    fun invalidar() {
        captura?.control?.cancelar()
        captura = null
        acumulador = TextoDictado()
        acumuladorCrudo = TextoDictado()
        siguiente = 0
        estado = Estado.LISTO
        texto = ""
        textoCrudo = ""
        inicioGrabacion = null
    }
}
