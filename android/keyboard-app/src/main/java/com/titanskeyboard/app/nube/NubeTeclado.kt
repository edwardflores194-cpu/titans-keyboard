package com.titanskeyboard.app.nube

import com.titanskeyboard.keyboard.AyudaNube
import com.titanskeyboard.keyboard.CancelarNube
import com.titanskeyboard.keyboard.CorreccionDictado
import com.titanskeyboard.keyboard.Interfaz
import com.titanskeyboard.keyboard.PedidoNube
import com.titanskeyboard.keyboard.ReglasCorrectorIA
import com.titanskeyboard.keyboard.ReglasNube
import com.titanskeyboard.keyboard.RespuestaNube
import com.titanskeyboard.keyboard.guia.PromptGuia
import com.titanskeyboard.keyboard.hablar.EstadoBusqueda
import com.titanskeyboard.keyboard.hablar.ReglasHablar
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean

/**
 * v0.2.5 · Lo que la app le presta al teclado para «IA» y «Traducir» por Internet.
 * Con «Usar Internet» apagado no sale nada: [encendida] es falso y [pedir] responde vacío sin tocar la
 * red. v0.2.6: viene encendido si nunca se tocó, pero sin ninguna clave pegada tampoco sale nada (no hay
 * proveedor listo: [encendida] es falso y la cadena no tiene a quién pedir). Nada de analítica ni telemetría; nada se escribe en registros.
 */
class NubeTeclado(
    private val ajustes: AjustesNube,
    private val claves: AlmacenClaves,
    private val cadena: CadenaNube,
    private val trabajo: Executor,
    private val principal: (Runnable) -> Unit,
    /** v0.2.6 · Parte C: ¿hay tokens de ChatGPT guardados? (sin tokens el proveedor se salta). */
    private val planConectado: () -> Boolean = { false },
    /** 1.4.0 · La IA del teléfono (Gemini Nano por AICore). null: no hay (otra app o pruebas viejas). */
    private val telefono: IaTelefono? = null,
    /** 1.4.0 · El modelo propio del teléfono (MediaPipe + Qwen2.5). null: no hay. */
    private val modeloLocal: IaModeloLocal? = null,
) : AyudaNube {
    /**
     * 1.4.0: encendida si la IA del teléfono está lista (su interruptor, sin depender de «Usar Internet») o si
     * «Usar Internet» está encendido con algún proveedor listo.
     */
    override fun encendida(): Boolean = telefonoListo() || localListo() || internetListo()

    /**
     * 1.4.0: solo Internet («Usar Internet» y algún proveedor listo). El corrector de palabras y la guía siguen solo
     * por Internet. 1.4.0: la corrección del dictado también puede ir a la IA del teléfono (ver [pedir]).
     * 1.5.0: solo cuentan las claves de «Texto»; una «Clave solo para buscar» no (ver [charlaLista]).
     */
    override fun internetListo(): Boolean = ajustes.usarInternet && ajustes.hayListos(claves, planConectado())

    /** 1.5.0 · «Hablar con la IA» también puede contestar solo con una «Clave solo para buscar». */
    override fun charlaLista(): Boolean = encendida() || hablarListo()

    private fun hablarListo(): Boolean =
        ajustes.usarInternet && ajustes.ordenHablar.any { ajustes.listoHablar(it, claves, planConectado()) }

    /** 1.4.0: el interruptor de la IA del teléfono encendido y AICore dice que el modelo está listo. */
    fun telefonoListo(): Boolean = telefono != null && ajustes.activo(ProveedorNube.TELEFONO) && telefono.disponible()

    /** 1.4.0: el interruptor del modelo propio encendido y el modelo descargado (y sin pausa por un fallo al abrir). */
    fun localListo(): Boolean = modeloLocal != null && ajustes.activo(ProveedorNube.MODELO_LOCAL) && modeloLocal.disponible()

    /**
     * 1.4.0 · Empezó un dictado: se abre el modelo propio en segundo plano para que esté listo al terminar de hablar.
     * Solo si de verdad le toca corregir: «Corregir el dictado con IA» encendido, su interruptor, descargado, sin pausa
     * y primero entre los que están listos (con Groq delante, por ejemplo, no se gastan ~2 GB por si acaso). La memoria
     * libre la mira [IaModeloLocal.precargar].
     */
    override fun prepararCorreccionDictado() {
        if (!ajustes.corregirDictado || !localListo()) return
        trabajo.execute {
            val listos = ajustes.listos(claves, planConectado(), telefono = telefonoListo(), local = true)
            val primero = listos.firstOrNull { ajustes.usarInternet || !it.proveedor.porInternet }
            if (primero?.proveedor == ProveedorNube.MODELO_LOCAL) modeloLocal?.precargar()
        }
    }

    /**
     * 1.5.0 · «Hablar con la IA» se abrió: si el modelo propio es el primero de los que están listos, se abre mientras la
     * persona habla (igual que con el dictado, sin depender de «Corregir el dictado con IA»).
     */
    override fun prepararCharla() {
        if (!localListo()) return
        trabajo.execute {
            val listos = ajustes.listosCharla(claves, planConectado(), telefono = telefonoListo(), local = true)
            val primero = listos.firstOrNull { ajustes.usarInternet || !it.proveedor.porInternet }
            if (primero?.proveedor == ProveedorNube.MODELO_LOCAL) modeloLocal?.precargar()
        }
    }

    /** 1.5.0 · Puede buscar cualquiera de «Hablar y buscar» que esté lista. */
    override fun busqueda(): EstadoBusqueda = when {
        !hablarListo() -> EstadoBusqueda.SIN_IA
        !ajustes.buscarInternet -> EstadoBusqueda.APAGADA
        else -> EstadoBusqueda.LISTA
    }

    override fun pedir(pedido: PedidoNube, alTerminar: (RespuestaNube) -> Unit): CancelarNube {
        val cancelado = AtomicBoolean(false)
        val texto = pedido.texto
        // Segunda guarda (la primera está en el panel): apagado o fuera de tamaño, no sale nada.
        // v0.2.10: la corrección del dictado además necesita su interruptor encendido.
        // 0.2.12 · Guía de pantalla: su pedido (meta + pasos + pantalla tapada) tiene su propio tope.
        val maximo = if (pedido.guiarPantalla) PromptGuia.MAXIMO_PEDIDO else ReglasNube.MAXIMO
        // 1.4.0: la IA del teléfono para IA y Traducir, con su propio interruptor; con «Usar Internet» apagado solo
        // ella puede responder. 1.4.0: también para la corrección del dictado (con su interruptor «Corregir el dictado
        // con IA»); el corrector de palabras y la guía siguen solo por Internet.
        val local = if (telefono != null && ajustes.activo(ProveedorNube.TELEFONO)) PromptTelefono.de(pedido) else null
        val especial = pedido.corregirPalabra || pedido.guiarPantalla
        // 1.4.0: segunda guarda del dictado (la primera es CorreccionDictado.decidir en la Revisión): nada que parezca
        // una clave o un dato privado sale, ni a Internet ni a la IA del teléfono.
        // 1.5.0: lo mismo con «Hablar con la IA» (la primera guarda es ConversacionHablar).
        if (pedido.corregirDictado && CorreccionDictado.pareceDatoPrivado(texto) ||
            pedido.charla != null && ReglasHablar.pareceDatoPrivado(texto)
        ) {
            principal(Runnable { if (!cancelado.get()) alTerminar(RespuestaNube(null, null)) })
            return CancelarNube { cancelado.set(true) }
        }
        val internet = ajustes.usarInternet && texto.isNotBlank() && texto.length <= maximo &&
            !(pedido.corregirDictado && !ajustes.corregirDictado) &&
            // v1.0.3: la ayuda al corrector necesita su interruptor y un pedido corto.
            !(pedido.corregirPalabra && (!ajustes.corregirPalabras || texto.length > ReglasCorrectorIA.MAXIMO_PEDIDO))
        // El teléfono entra en la lista aunque el texto no le quepa (se anota «muy largo» y se salta al siguiente).
        val conTelefono = telefono != null && !especial && texto.isNotBlank() && texto.length <= ReglasNube.MAXIMO &&
            !(pedido.corregirDictado && !ajustes.corregirDictado) && ajustes.activo(ProveedorNube.TELEFONO)
        // 1.4.0: el modelo propio, con las mismas reglas que la IA del teléfono (su interruptor, descargado, nada de
        // corrector de palabras ni guía, y la corrección del dictado solo con su interruptor). Si el texto no le cabe,
        // se anota «muy largo» y se salta al siguiente.
        val propio = if (modeloLocal != null && ajustes.activo(ProveedorNube.MODELO_LOCAL)) PromptLocal.de(pedido) else null
        val conLocal = modeloLocal != null && !especial && texto.isNotBlank() && texto.length <= ReglasNube.MAXIMO &&
            !(pedido.corregirDictado && !ajustes.corregirDictado) && ajustes.activo(ProveedorNube.MODELO_LOCAL) &&
            modeloLocal.instalado()
        if (!internet && !conTelefono && !conLocal) {
            principal(Runnable { if (!cancelado.get()) alTerminar(RespuestaNube(null, null)) })
            return CancelarNube { cancelado.set(true) }
        }
        val mensajes = Instrucciones.de(pedido)
        // Cancelar marca el pedido y corta la conexión en curso (o el pedido a AICore).
        val corte = Corte()
        trabajo.execute {
            var sinBuscar = emptyList<Fallo>()
            // 1.5.0: las que ni se intentan porque su clave de buscar ya no se puede leer: hay que decirlo.
            val perdidas = if (pedido.charla != null && internet && ajustes.usarInternet) clavesBuscarPerdidas() else emptyList()
            val primero = if (cancelado.get()) {
                ResultadoCadena.Fallaron(emptyList())
            } else run {
                // «Usar Internet» se vuelve a mirar aquí: si se apagó mientras tanto, solo queda el teléfono.
                val todos = if (pedido.charla != null) ajustes.listosCharla(claves, planConectado(), telefono = conTelefono, local = conLocal)
                    else ajustes.listos(claves, planConectado(), telefono = conTelefono, local = conLocal)
                val permitidos = (if (internet && ajustes.usarInternet) todos else todos.filter { !it.proveedor.porInternet })
                    // Sin crédito, el corrector y la guía (que salen a menudo) no le mandan texto a Claude (ni a la OpenAI API)
                    // para nada: lo vuelven a intentar los demás pedidos, y en cuanto conteste también estos.
                    .filterNot { especial && ajustes.sinSaldo(it.proveedor, it.uso) != null }
                // 1.5.0 · Redactar en la charla: el modelo propio (1.5B) se inventa cosas, así que va después de todos los
                // demás. Si es el único listo, contesta él.
                val enOrden = if (pedido.charla?.redactar == true) permitidos.sortedBy { it.proveedor == ProveedorNube.MODELO_LOCAL } else permitidos
                // 1.5.0 · Pidió verificar, investigar o buscar: primero con búsqueda, si está encendida (cada una de «Hablar y
                // buscar», en su orden). Si no se pudo, contesta la lista de siempre (sin buscar, y la charla lo dice).
                // 1.5.0: cada una solo con la clave que le toca ahí. Si esa falla, no se busca con la de su tarjeta: sigue la próxima.
                val buscadores = enOrden.filter { it.proveedor in ProveedorNube.BUSCADORES && it.uso == claves.usoHablar(it.proveedor) }
                val hallado = pedido.charla?.takeIf { it.buscar && ajustes.buscarInternet && buscadores.isNotEmpty() }
                    ?.let { cadena.buscar(buscadores, Instrucciones.paraBuscar(it), corte) }
                if (hallado is ResultadoCadena.Respondio) {
                    if (!hallado.busco) sinBuscar = hallado.saltados
                    return@run hallado
                }
                sinBuscar = (hallado as? ResultadoCadena.Fallaron)?.fallos.orEmpty()
                // Repetir sin buscar con quien ya falló solo vale la pena si lo que falló fue la búsqueda, no la red, la clave o el crédito.
                // 1.5.0: si lo que falló fue la clave de buscar, la de «Texto» todavía puede contestar (sin buscar).
                val inutiles = sinBuscar.filter { it.motivo !in soloLaBusqueda }
                val lista = enOrden.filterNot { config -> inutiles.any { it.seRepiteCon(config) } }
                val primera = cadena.pedir(lista, mensajes, corte, local, propio, cancelado::get)
                // 1.5.0 · Charla: si nadie contestó y el modelo propio apenas se estaba abriendo (p. ej. sin Internet), vale la
                // pena esperarlo: no hay nadie más después de él.
                if (pedido.charla != null && propio != null && modeloLocal != null && !cancelado.get() &&
                    primera is ResultadoCadena.Fallaron && (ProveedorNube.MODELO_LOCAL to Motivo.LOCAL_OCUPADO) in primera.motivos
                ) {
                    when (val r = modeloLocal.responder(propio, corte, desdeTeclado = false)) {
                        is ResultadoTelefono.Bien -> ResultadoCadena.Respondio(ProveedorNube.MODELO_LOCAL, r.texto).also { it.saltados = primera.fallos }
                        is ResultadoTelefono.Mal -> primera
                    }
                } else primera
            }
            // Lo que falló al buscar también cuenta (p. ej. para avisar del crédito).
            val resultado = when (primero) {
                is ResultadoCadena.Respondio -> primero.also { it.saltados = (sinBuscar + it.saltados).distinct() }
                is ResultadoCadena.Fallaron -> ResultadoCadena.Fallaron((sinBuscar + primero.fallos).distinct())
            }
            // Se dice el de la primera de la lista: es la que la persona espera que busque.
            val sinSuClave = if (pedido.charla?.buscar == true && ajustes.buscarInternet && (resultado as? ResultadoCadena.Respondio)?.busco != true) perdidas else emptyList()
            val fallo = (sinBuscar + sinSuClave).minByOrNull { ajustes.ordenHablar.indexOf(it.proveedor) }?.let(::avisoDe)
            val claveCaida = claveCaida(resultado, perdidas, yaDicho = fallo != null)
            val (aviso, deBuscar) = avisoSaldo(resultado, callado = especial || cancelado.get(), conNota = claveCaida != null)
            val nota = listOfNotNull(claveCaida, deBuscar).joinToString(" ").ifEmpty { null }
            principal(Runnable {
                if (cancelado.get()) return@Runnable
                alTerminar(
                    when (resultado) {
                        is ResultadoCadena.Respondio -> RespuestaNube(resultado.texto, resultado.proveedor.visible, resultado.proveedor.porInternet, aviso,
                            busco = resultado.busco, fuentes = resultado.fuentes, falloBusqueda = fallo, claveCaida = nota)
                        is ResultadoCadena.Fallaron -> RespuestaNube(null, null, aviso = aviso, falloBusqueda = fallo, claveCaida = nota)
                    },
                )
            })
        }
        return CancelarNube {
            cancelado.set(true)
            corte.cortar()
        }
    }

    private val soloLaBusqueda = setOf(Motivo.BUSQUEDA_CUENTA, Motivo.BUSQUEDA_PLAN, Motivo.BUSQUEDA_FALLO, Motivo.RECHAZO, Motivo.VACIA, Motivo.TEXTO_ROTO)

    /**
     * 1.5.0 · Anota si Claude (o la OpenAI API) se quedó sin crédito o en su tope y devuelve el aviso solo la primera vez, no en cada pedido.
     * 1.5.0: aparte (segundo), el de las claves de buscar, que la charla además lee en voz alta.
     * [callado]: el corrector de palabras y la guía no tienen dónde decirlo (y un pedido cancelado tampoco); se dirá en el siguiente pedido.
     */
    private fun avisoSaldo(resultado: ResultadoCadena, callado: Boolean, conNota: Boolean): Pair<String?, String?> {
        val fallos = fallosDe(resultado)
        if (resultado is ResultadoCadena.Respondio) ajustes.anotarSaldo(resultado.proveedor, null, resultado.uso)
        if (callado) return null to null
        val nuevos = fallos.filter { it.motivo in (if (it.uso == UsoClave.BUSCAR) Motivo.ANOTA_BUSCAR else AjustesNube.DE_DINERO) && ajustes.sinSaldo(it.proveedor, it.uso) != it.motivo }
        val deTexto = nuevos.filter { it.uso == UsoClave.TEXTO }
        // Las de buscar, si [conNota] ya las cuenta, no se repiten; lo pasajero (límite por minuto, rechazo) solo va en su fila.
        val deBuscar = nuevos.filter { it.uso == UsoClave.BUSCAR && !conNota && it.motivo != Motivo.LIMITE && it.motivo != Motivo.RECHAZO }
        nuevos.forEach { ajustes.anotarSaldo(it.proveedor, it.motivo, it.uso) }
        return deTexto.joinToString(" ") { avisoDe(it) + "." }.ifEmpty { null } to deBuscar.joinToString(" ", transform = ::caidaDe).ifEmpty { null }
    }

    private fun fallosDe(resultado: ResultadoCadena): List<Fallo> = when (resultado) {
        // Si al final contestó esa misma clave (p. ej. rechazó buscar y contestó sin buscar), no falló.
        is ResultadoCadena.Respondio -> resultado.saltados.filterNot { it.proveedor == resultado.proveedor && it.uso == resultado.uso }
        is ResultadoCadena.Fallaron -> resultado.fallos
    }

    private fun clavesBuscarPerdidas(): List<Fallo> =
        ajustes.ordenHablar.filter { ajustes.activo(it) && claves.ilegible(it, UsoClave.BUSCAR) }.map { Fallo(it, Motivo.CLAVE_PERDIDA, UsoClave.BUSCAR) }

    /**
     * 1.5.0 · Una clave de buscar falló y está gastando la de una tarjeta en su lugar: se dice siempre, y la charla lo enseña una vez
     * por conversación. Si contestó otra cosa (o nadie), solo lo de la clave que ya no se puede leer, salvo que [yaDicho].
     */
    private fun claveCaida(resultado: ResultadoCadena, perdidas: List<Fallo>, yaDicho: Boolean): String? {
        val caidas = fallosDe(resultado).filter { it.uso == UsoClave.BUSCAR && it.motivo in Motivo.ANOTA_BUSCAR }.distinctBy { it.proveedor }
        val quien = (resultado as? ResultadoCadena.Respondio)?.takeIf { it.uso == UsoClave.TEXTO }?.proveedor
            ?.takeIf { it.porInternet && it != ProveedorNube.CHATGPT }
        if (quien == null) return if (yaDicho) null else perdidas.joinToString(" ", transform = ::caidaDe).ifEmpty { null }
        val todas = (caidas + perdidas).ifEmpty { return null }
        return todas.joinToString(" ", transform = ::caidaDe) +
            Interfaz.t(" Contestó ${quien.visible} con la clave de su tarjeta.", " ${quien.visible} answered with the key on its card.")
    }

    private fun caidaDe(fallo: Fallo): String = Interfaz.t(
        "La clave solo para buscar de ${fallo.proveedor.visible} falló: ${fallo.motivo.aviso}.",
        "The key only for search for ${fallo.proveedor.visible} failed: ${fallo.motivo.aviso}.",
    )

    /** 1.5.0 · El motivo y, si ese proveedor tiene su clave de buscar y lo que falló fue una clave, cuál de las dos. */
    private fun avisoDe(fallo: Fallo): String = fallo.motivo.aviso + when {
        fallo.motivo !in Motivo.ANOTA_BUSCAR && fallo.motivo != Motivo.CLAVE_PERDIDA -> ""
        fallo.uso == UsoClave.BUSCAR -> Interfaz.t(" (clave solo para buscar)", " (key only for search)")
        claves.guardada(fallo.proveedor, UsoClave.BUSCAR) -> Interfaz.t(" (clave de «Texto»)", " (“Text” key)")
        else -> ""
    }

    /**
     * «Usar Internet» está encendido, pero ningún proveedor sirve porque Android perdió la llave y las
     * claves guardadas ya no se pueden leer (p. ej. tras restaurar el teléfono): hay que volver a pegarlas.
     * Solo las de «Texto»; de las de buscar habla [avisoCharla].
     */
    fun clavesIlegibles(): Boolean =
        ajustes.usarInternet && !ajustes.hayListos(claves, planConectado()) &&
            ajustes.orden.any { ajustes.activo(it) && claves.ilegible(it) }

    /** 1.5.0 · «Hablar con la IA» no tiene quien conteste y hay una clave de buscar que ya no se puede leer: se dice eso. */
    override fun avisoCharla(): String? =
        if (ajustes.usarInternet && !charlaLista()) clavesBuscarPerdidas().joinToString(" ", transform = ::caidaDe).ifEmpty { null } else null

    /** Botón «Probar» de Ajustes: un texto fijo, solo a ese proveedor (y con esa clave). Devuelve null si respondió bien. */
    fun probar(proveedor: ProveedorNube, uso: UsoClave = UsoClave.TEXTO, alTerminar: (Motivo?) -> Unit) {
        if (proveedor == ProveedorNube.MODELO_LOCAL) {
            // La prueba completa del modelo propio es [IaModeloLocal.probar] (tiene su propio informe).
            principal(Runnable { alTerminar(if (modeloLocal?.instalado() == true) null else Motivo.LOCAL_FALTA) })
            return
        }
        if (proveedor == ProveedorNube.TELEFONO) {
            // La prueba completa de la IA del teléfono es [IaTelefono.probar] (tiene su propio informe).
            principal(Runnable { alTerminar(if (telefono == null) Motivo.TELEFONO_NO_DISPONIBLE else null) })
            return
        }
        if (!ajustes.usarInternet) {
            principal(Runnable { alTerminar(Motivo.RED) })
            return
        }
        if (proveedor == ProveedorNube.CHATGPT) {
            trabajo.execute {
                val motivo = if (!planConectado()) Motivo.SIN_CONECTAR
                    else cadena.probar(ConfigProveedor(proveedor, "", ajustes.modelo(proveedor)), Instrucciones.PRUEBA)
                principal(Runnable { alTerminar(motivo) })
            }
            return
        }
        trabajo.execute {
            val clave = claves.leer(proveedor, uso)
            val cuenta = if (proveedor == ProveedorNube.CLOUDFLARE) ajustes.cuentaCloudflare else null
            val motivo = when {
                clave == null && claves.ilegible(proveedor, uso) -> Motivo.CLAVE_PERDIDA
                clave == null -> Motivo.SIN_CLAVE
                proveedor.direccion(cuenta) == null -> Motivo.SIN_CUENTA
                else -> cadena.probar(ConfigProveedor(proveedor, clave, ajustes.modelo(proveedor), cuenta, uso), Instrucciones.PRUEBA)
            }
            ajustes.anotarSaldo(proveedor, motivo, uso)
            principal(Runnable { alTerminar(motivo) })
        }
    }
}
