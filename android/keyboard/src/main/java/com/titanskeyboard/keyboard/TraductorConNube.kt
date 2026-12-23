package com.titanskeyboard.keyboard

/**
 * v0.2.5: «Traducir» con Internet si la persona lo encendió; si no, o si fallan todos los
 * proveedores, la traducción local de siempre ([local], con su diccionario de frases).
 * «Android local» (permitirAndroid) nunca usa Internet.
 *
 * [permitida] se consulta al tocar y otra vez al llegar la respuesta (campo de contraseña, modo
 * privado, cambio de campo…): si ya no se permite, la respuesta se descarta.
 */
internal class TraductorConNube(
    private val local: ProveedorTraduccion,
    private val ayuda: () -> AyudaNube?,
    private val permitida: () -> Boolean,
) : ProveedorTraduccion {
    private var pedido: CancelarNube? = null
    private var turno = 0L

    override fun traducir(
        texto: String,
        origen: Idioma,
        permitirAndroid: Boolean,
        alTerminar: (ResultadoTraduccion) -> Unit,
    ) {
        cancelar()
        val nube = ayuda()
        if (permitirAndroid || !ReglasNube.puedeSalir(texto, permitida(), nube)) {
            local.traducir(texto, origen, permitirAndroid, alTerminar)
            return
        }
        val mio = turno
        pedido = checkNotNull(nube).pedir(PedidoNube(texto, origen, traducir = true)) { respuesta ->
            if (mio != turno) return@pedir
            pedido = null
            if (!permitida()) return@pedir
            val traducido = respuesta.texto
            if (traducido != null && respuesta.proveedor != null) {
                val aviso = if (TraductorLocal.conservaDatos(texto, traducido)) avisoNube(respuesta.proveedor)
                    else avisoCifras(respuesta.proveedor)
                alTerminar(ResultadoTraduccion(traducido, listOfNotNull(respuesta.aviso, aviso).joinToString(" ")))
            } else {
                // Fallaron todos: la traducción local de siempre, con el aviso de que no hubo respuesta.
                local.traducir(texto, origen, false) { resultado ->
                    if (mio == turno) alTerminar(resultado.copy(aviso = respuesta.aviso?.let { "$it " }.orEmpty() + sinRespuesta(nube.internetListo()) + resultado.aviso))
                }
            }
        }
    }

    override fun cancelar() {
        turno++
        pedido?.cancelar()
        pedido = null
        local.cancelar()
    }

    companion object {
        val SIN_RESPUESTA get() = sinRespuesta(true)

        /**
         * 1.4.0: quién no respondió. Con Internet en la lista, «ninguna IA» (puede haber fallado
         * también el teléfono); sin Internet, solo pudo ser la IA del teléfono.
         */
        fun sinRespuesta(conInternet: Boolean) = if (conInternet) {
            Interfaz.t("Ninguna IA respondió · Se usó la traducción del teléfono · ", "No AI responded · Used on-device translation · ")
        } else {
            Interfaz.t("La IA del teléfono no respondió · Se usó la traducción del teléfono · ", "The phone AI didn’t respond · Used on-device translation · ")
        }
        fun avisoNube(proveedor: String) = Interfaz.t("Traducido con $proveedor · Revisa los nombres", "Translated with $proveedor · Check the names")
        fun avisoCifras(proveedor: String) =
            Interfaz.t("Traducido con $proveedor · Ojo: cambió una cifra o un enlace, revísalo", "Translated with $proveedor · Heads up: a number or link changed, check it")
    }
}
