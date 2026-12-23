package com.titanskeyboard.app

import android.app.AlertDialog
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.titanskeyboard.app.nube.AlmacenClaves
import com.titanskeyboard.app.nube.EstadoTelefono
import com.titanskeyboard.app.nube.IaTelefono
import com.titanskeyboard.app.nube.IaModeloLocal
import com.titanskeyboard.app.nube.LecturaTelefono
import com.titanskeyboard.app.nube.OyenteDescarga
import com.titanskeyboard.app.nube.FormatoVoz
import com.titanskeyboard.app.nube.Motivo
import com.titanskeyboard.app.nube.ProveedorNube
import com.titanskeyboard.app.nube.UsoClave

/**
 * v0.2.5 · Ajustes de Internet: el interruptor general, el aviso de la primera vez y, por proveedor, su
 * interruptor, su clave (campo de contraseña; nunca se vuelve a mostrar completa), el modelo, el Account
 * ID de Cloudflare, «Probar» y el orden.
 * v0.2.6: «Usar Internet» viene encendido si nunca se tocó (sin claves no sale nada); el aviso sale al
 * entrar aquí la primera vez o al pegar la primera clave, sin bloquear nada; y la «Voz mejorada» para
 * Escuchar lo copiado (apagada de fábrica, con su propio aviso al encenderla).
 * La pantalla se protege de capturas porque aquí se pegan claves.
 */
class InternetActivity : PantallaTeclado() {
    private val app get() = application as MotoresAplicacion
    private var usar: CheckBox? = null
    private var corregir: CheckBox? = null
    private var palabras: CheckBox? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dibujar()
        anclarTarjeta(savedInstanceState)
        if (savedInstanceState == null) {
            when {
                app.ajustesNube.avisoEncenderPendiente -> avisoParaEncender()
                app.ajustesNube.avisoCorregirPendiente -> avisoCorregir()
                app.ajustesNube.avisoPalabrasPendiente -> avisoPalabras()
                !app.ajustesNube.avisoVisto -> avisoPrimeraVez()
            }
        }
    }

    private fun dibujar() {
        val ajustes = app.ajustesNube
        val raiz = montar(R.string.tkn_titulo)
        raiz.descripcion(R.string.tkn_intro)
        // 1.2.0: encender cualquiera de estos interruptores pide «¿Seguro?» con lo que sale del teléfono; apagar es un toque.
        usar = CheckBox(this).apply {
            setText(R.string.tkn_usar)
            textSize = 17f
            minHeight = dp(52)
            interruptorDelicado(InterruptorDelicado.USAR_INTERNET, ajustes.usarInternet) { valor ->
                ajustes.usarInternet = valor
                refrescarEstados()
            }
        }
        raiz.addView(usar)
        raiz.descripcion(R.string.tkn_sin_claves)
        raiz.descripcion(R.string.tkn_gratis_aviso)
        raiz.descripcion(R.string.tkn_gasto_aviso)
        // v0.2.10 · «Corregir el dictado con IA»: encendido de fábrica; solo sale el texto dictado, nunca el audio.
        corregir = CheckBox(this).apply {
            setText(R.string.tkn_corregir_dictado)
            textSize = 17f
            minHeight = dp(52)
            interruptorDelicado(InterruptorDelicado.CORREGIR_DICTADO, ajustes.corregirDictado) { valor -> ajustes.corregirDictado = valor }
        }
        raiz.addView(corregir)
        raiz.descripcion(R.string.tkn_corregir_dictado_info)
        // v1.0.3 · «Mejorar el corrector con IA» (encendido de fábrica; sin Internet ni clave no hace nada): solo sale la oración en curso, la palabra y las opciones.
        palabras = CheckBox(this).apply {
            setText(R.string.tkn_corregir_palabras)
            textSize = 17f
            minHeight = dp(52)
            interruptorDelicado(InterruptorDelicado.CORREGIR_PALABRAS, ajustes.corregirPalabras) { valor -> ajustes.corregirPalabras = valor }
        }
        raiz.addView(palabras)
        raiz.descripcion(R.string.tkn_corregir_palabras_info)
        vozMejorada(raiz)
        hablarYBuscar(raiz)
        // 1.2.0: un subtítulo para que la explicación del orden tenga dónde poner su «?».
        raiz.addView(texto(getString(R.string.tkn_proveedores), 17f, getColor(R.color.tka_texto), titulo = true).apply {
            setPadding(0, dp(20), 0, 0)
            minHeight = dp(48)
        })
        raiz.descripcion(R.string.tkn_orden)
        val orden = ajustes.orden
        orden.forEachIndexed { indice, proveedor ->
            when (proveedor) {
                ProveedorNube.CHATGPT -> tarjetaChatGpt(raiz, indice, orden.size)
                ProveedorNube.TELEFONO -> tarjetaTelefono(raiz, indice, orden.size)
                ProveedorNube.MODELO_LOCAL -> tarjetaModeloPropio(raiz, indice, orden.size)
                else -> tarjeta(raiz, proveedor, indice, orden.size)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refrescarPlan?.invoke()
        refrescarEstados()
        refrescarTelefono?.invoke()
    }

    override fun onDestroy() {
        // 1.4.0: se deja de escuchar la descarga (AICore la sigue sola).
        dejarDescarga?.invoke()
        dejarDescarga = null
        cortarPrueba?.invoke() // 1.4.0: la prueba de la IA del teléfono se corta al salir
        cortarPrueba = null
        cortarPruebaPropio?.invoke() // 1.4.0: lo mismo con la prueba del modelo propio
        cortarPruebaPropio = null
        oyentePropio?.let { app.modeloPropio.dejarDeObservar(it) }
        oyentePropio = null
        // Si se cierra la pantalla esperando al navegador, el servidor de un solo uso se cierra.
        if (isFinishing) app.planChatGpt.cancelar()
        super.onDestroy()
    }

    // 1.4.0: la descarga del modelo propio solo corre con esta pantalla a la vista; al volver, sigue donde quedó.
    override fun onStart() {
        super.onStart()
        val gestor = app.modeloPropio
        gestor.refrescar()
        val estado = gestor.estado
        if (ReglasDescarga.sigueSola(
                descargaPropioPedida(), estado.trabajando, estado is EstadoModeloPropio.Listo,
                (estado as? EstadoModeloPropio.Error)?.motivo, ReglasDescarga.redMedida(this),
            )
        ) gestor.descargar()
    }

    override fun onStop() {
        // Girar o plegar el teléfono rehace la pantalla: ahí no se pausa.
        if (!isChangingConfigurations) app.modeloPropio.pausar()
        super.onStop()
    }

    private var refrescarPlan: (() -> Unit)? = null
    private var cortarPrueba: (() -> Unit)? = null
    private var refrescarTelefono: (() -> Unit)? = null
    private var dejarDescarga: (() -> Unit)? = null

    /**
     * 1.4.0 · «IA del teléfono» (Gemini Nano por AICore): en la misma lista ordenable, pero sin clave ni Internet y
     * con su propio interruptor (no depende de «Usar Internet»). Plegada: el estado va en la línea pequeña, la
     * explicación detrás del «?». Apagada de fábrica; encenderla no pide «¿Seguro?»: el texto no sale del teléfono.
     */
    private fun tarjetaTelefono(raiz: LinearLayout, indice: Int, total: Int) {
        val ajustes = app.ajustesNube
        val ia = app.iaTelefono
        val proveedor = ProveedorNube.TELEFONO
        val grupo = raiz.seccion("${indice + 1}. ${proveedor.visible}", "prov:" + proveedor.name)
        filaOrden(grupo, proveedor, indice, total)
        grupo.descripcion(R.string.tk_nano_info)
        val resultado = texto("", 14f, getColor(R.color.tka_dorado))
        // 1.4.0: lo crudo de AICore (estado y último código de error), plegado en su propia sección.
        val detalle = texto("", 13f)
        // 1.5.0: Google solo la baja por Wi‑Fi. A la vista (no detrás del «?») mientras falte descargarla.
        val avisoWifi = texto(getString(R.string.tk_nano_wifi), 14f, getColor(R.color.tka_dorado))
        lateinit var descargar: android.widget.Button
        fun nombreEstado(estado: EstadoTelefono): String = getString(
            when (estado) {
                EstadoTelefono.DISPONIBLE -> R.string.tk_nano_estado_lista
                EstadoTelefono.DESCARGABLE -> R.string.tk_nano_estado_descargable
                EstadoTelefono.DESCARGANDO -> R.string.tk_nano_estado_descargando
                EstadoTelefono.NO_DISPONIBLE -> R.string.tk_nano_estado_no
                EstadoTelefono.DESCONOCIDO -> R.string.tk_nano_estado_buscando
            },
        )
        fun mostrar(estado: EstadoTelefono) {
            grupo.fijarResumen(
                if (!ajustes.activo(proveedor)) getString(R.string.tk_nano_estado_apagada) + " · " + nombreEstado(estado)
                else nombreEstado(estado),
            )
            descargar.visibility = if (estado == EstadoTelefono.DESCARGABLE || estado == EstadoTelefono.DESCARGANDO) View.VISIBLE else View.GONE
            avisoWifi.visibility = descargar.visibility
            detalle.text = lineasDetalle(ia.ultimaLectura, ia.ultimoCodigoError).joinToString("\n")
        }
        grupo.addView(CheckBox(this).apply {
            setText(R.string.tk_nano_usar)
            minHeight = dp(48)
            isChecked = ajustes.activo(proveedor)
            setOnCheckedChangeListener { _, valor ->
                ajustes.activar(proveedor, valor)
                mostrar(ia.estadoConocido())
            }
        })
        descargar = grupo.accion(R.string.tk_nano_descargar, principal = true) {
            resultado.text = getString(R.string.tk_nano_descarga_pidiendo)
            dejarDescarga?.invoke()
            totalDescarga = 0L
            dejarDescarga = ia.descargar(object : OyenteDescarga {
                override fun empezo(total: Long) {
                    if (isFinishing || isDestroyed) return
                    if (total > 0) {
                        resultado.text = getString(R.string.tk_nano_descarga_empezo, tamano(total))
                    }
                    totalDescarga = total
                }
                override fun avanzo(bajado: Long) {
                    if (isFinishing || isDestroyed) return
                    val total = totalDescarga
                    resultado.text = if (total > 0) {
                        getString(R.string.tk_nano_descarga_avance, (bajado * 100 / total).toInt().coerceIn(0, 100), tamano(bajado), tamano(total))
                    } else getString(R.string.tk_nano_descarga_avance_sin_total, tamano(bajado))
                }
                override fun termino() {
                    if (isFinishing || isDestroyed) return
                    // 1.4.0: AICore dijo «terminó», pero todavía no se da por lista: se comprueba el estado real.
                    resultado.text = getString(R.string.tk_nano_descarga_comprobando)
                }
                override fun comprobado(lectura: LecturaTelefono) {
                    if (isFinishing || isDestroyed) return
                    resultado.text = if (lectura.estado == EstadoTelefono.DISPONIBLE) getString(R.string.tk_nano_descarga_lista)
                    else getString(R.string.tk_nano_descarga_no_lista, lectura.nombreCrudo() ?: nombreEstado(lectura.estado).lowercase())
                    mostrar(lectura.estado)
                }
                override fun fallo(motivo: Motivo, codigo: Int?) {
                    if (isFinishing || isDestroyed) return
                    resultado.text = getString(R.string.tk_nano_descarga_fallo, motivo.aviso.lowercase())
                    ia.refrescar { if (!isFinishing && !isDestroyed) mostrar(it) }
                }
            })
        }
        grupo.descripcion(R.string.tk_nano_descargar_info)
        grupo.addView(avisoWifi)
        grupo.accion(R.string.tkn_probar) {
            resultado.text = getString(R.string.tk_nano_probando)
            cortarPrueba?.invoke()
            cortarPrueba = ia.probar { informe ->
                if (isFinishing || isDestroyed) return@probar
                resultado.text = informeTelefono(informe, nombreEstado(informe.estado))
                mostrar(informe.estado)
            }
        }
        grupo.descripcion(R.string.tk_nano_probar_info)
        grupo.addView(resultado)
        val cajaDetalle = grupo.seccion(getString(R.string.tk_nano_detalle_titulo), "nano:detalle")
        cajaDetalle.descripcion(R.string.tk_nano_detalle_info)
        cajaDetalle.addView(detalle)
        mostrar(ia.estadoConocido())
        refrescarTelefono = { ia.refrescar { if (!isFinishing && !isDestroyed) mostrar(it) } }
    }

    private var totalDescarga = 0L

    /** 1.4.0 · Lo crudo de AICore en palabras: estado (FeatureStatus), modelo y último código de error de Android. */
    private fun lineasDetalle(lectura: LecturaTelefono?, codigo: Int?): List<String> = buildList {
        val crudo = lectura?.nombreCrudo()
        add(if (crudo != null) getString(R.string.tk_nano_detalle_estado, crudo) else getString(R.string.tk_nano_detalle_sin_estado))
        lectura?.modelo?.takeIf { it.isNotBlank() }?.let { add(getString(R.string.tk_nano_detalle_modelo, it.take(80))) }
        add(
            if (codigo != null) getString(R.string.tk_nano_detalle_codigo, codigo, LecturaTelefono.nombreCodigo(codigo))
            else getString(R.string.tk_nano_detalle_sin_codigo),
        )
    }

    private fun tamano(bytes: Long): String = android.text.format.Formatter.formatShortFileSize(this, bytes)

    /** El informe de «Probar» en palabras (sin texto de la persona: solo las frases fijas de prueba). */
    private fun informeTelefono(informe: IaTelefono.Informe, estado: String): String {
        fun cual(valor: Boolean?) = getString(
            when (valor) {
                true -> R.string.tk_nano_bien
                false -> R.string.tk_nano_mal
                null -> R.string.tk_nano_sin_probar
            },
        )
        val lineas = mutableListOf(getString(R.string.tk_nano_informe_estado, estado))
        if (informe.estado == EstadoTelefono.DISPONIBLE) {
            lineas += getString(R.string.tk_nano_informe_es, cual(informe.corrigioEspanol))
            lineas += getString(R.string.tk_nano_informe_en, cual(informe.corrigioIngles))
            lineas += getString(R.string.tk_nano_informe_traducir, cual(informe.tradujo))
        }
        lineas += getString(R.string.tk_nano_informe_tiempo, String.format(java.util.Locale.ROOT, "%.1f", informe.milisegundos / 1000.0))
        informe.motivo?.let { lineas += getString(R.string.tk_nano_informe_motivo, it.aviso.lowercase()) }
        lineas += lineasDetalle(informe.lectura, informe.codigoError) // 1.4.0: lo crudo de AICore, igual que en el detalle
        lineas += getString(
            R.string.tk_nano_informe_teclado,
            when {
                !informe.huboPedidoTeclado -> getString(R.string.tk_nano_teclado_nunca)
                informe.motivoTeclado == null -> getString(R.string.tk_nano_teclado_bien)
                else -> informe.motivoTeclado.aviso.lowercase()
            },
        )
        return lineas.joinToString("\n")
    }

    /**
     * v0.2.6 · Parte C: la tarjeta de ChatGPT, en la misma lista ordenable que los demás. Sin clave: se
     * conecta con «Sign in with ChatGPT» en el navegador. Los tokens nunca se muestran.
     */
    private fun tarjetaChatGpt(raiz: LinearLayout, indice: Int, total: Int) {
        val ajustes = app.ajustesNube
        val plan = app.planChatGpt
        val proveedor = ProveedorNube.CHATGPT
        val grupo = raiz.seccion("${indice + 1}. ${proveedor.visible}", "prov:" + proveedor.name)
        filaOrden(grupo, proveedor, indice, total)
        grupo.addView(CheckBox(this).apply {
            text = getString(R.string.tkn_usar_proveedor, "ChatGPT")
            minHeight = dp(48)
            interruptorProveedor(this, proveedor, getString(R.string.tkn_openai_chatgpt), listOf(getString(R.string.tkn_chatgpt_info)))
        })
        grupo.descripcion(R.string.tkn_chatgpt_info)
        // 1.2.0: el estado (conectado o no) va en la línea pequeña bajo el título: se ve con la tarjeta cerrada.
        val estado = texto("")
        val uso = texto("", 13f)
        grupo.addView(uso)
        val resultado = texto("", 14f, getColor(R.color.tka_dorado))
        fun mostrar() {
            val correo = plan.correo()
            estado.text = when {
                plan.esperando() -> getString(R.string.tkn_chatgpt_esperando)
                // v0.2.6: tras un «invalid_grant» se borran los tokens y aquí se pide volver a conectar.
                ajustes.reconectarPlan -> getString(R.string.tkn_chatgpt_reconectar)
                !plan.conectado() -> getString(R.string.tkn_chatgpt_sin_conectar)
                correo != null -> getString(R.string.tkn_chatgpt_conectado, correo)
                else -> getString(R.string.tkn_chatgpt_conectado_sin_correo)
            }
            uso.text = if (!plan.conectado()) "" else {
                val n = plan.respuestas5h()
                val base = resources.getQuantityString(R.plurals.tkn_chatgpt_uso, n, n)
                if (plan.enLimite()) base + " · " + getString(R.string.tkn_chatgpt_limite) else base
            }
            grupo.fijarResumen(estado.text)
            refrescarHablar?.invoke()
        }
        mostrar()
        refrescarPlan = ::mostrar
        grupo.accion(R.string.tkn_chatgpt_conectar, principal = true) {
            if (!ajustes.usarInternet) {
                resultado.text = getString(R.string.tkn_probar_apagado)
                return@accion
            }
            // 1.2.0 (revisión): conectar es la activación real de ChatGPT; antes, la ventana «¿Seguro?». Cancelar no conecta nada.
            val riesgos = listOf<CharSequence>(
                getString(R.string.tkn_seguro_proveedor, getString(R.string.tkn_openai_chatgpt)),
                getString(R.string.tkn_chatgpt_info),
            )
            confirmarActivacion(
                "ChatGPT", riesgos, alCancelar = {},
                encabezado = getString(R.string.tkn_seguro_conectar_chatgpt),
                boton = R.string.tkn_seguro_conectar_boton,
            ) {
                resultado.text = getString(R.string.tkn_chatgpt_abriendo)
                plan.conectar(this) { r ->
                    if (isFinishing || isDestroyed) return@conectar
                    resultado.text = r.fold(
                        { getString(R.string.tkn_chatgpt_listo) },
                        { it.message ?: getString(R.string.tkn_chatgpt_no_conecto) },
                    )
                    mostrar()
                }
                mostrar()
            }
        }
        grupo.accion(R.string.tkn_chatgpt_cancelar) {
            plan.cancelar()
            mostrar()
        }
        grupo.accion(R.string.tkn_chatgpt_desconectar) {
            plan.desconectar()
            resultado.text = getString(R.string.tkn_chatgpt_desconectado)
            mostrar()
        }
        val modelo = campo(getString(R.string.tkn_modelo, proveedor.modeloFabrica)).apply {
            val guardado = ajustes.modelo(proveedor)
            if (guardado != proveedor.modeloFabrica) setText(guardado)
        }
        // v0.2.7: «Modelo en uso» y «Ver mis modelos» (la lista de tu cuenta). Los tokens nunca se muestran ni van a registros.
        val enUso = texto(getString(R.string.tkn_modelo_en_uso, ajustes.modelo(proveedor)), 14f)
        grupo.addView(enUso)
        grupo.addView(modelo)
        grupo.accion(R.string.tkn_ver_modelos) {
            when {
                !ajustes.usarInternet -> resultado.text = getString(R.string.tkn_probar_apagado)
                !plan.conectado() -> resultado.text = getString(R.string.tkn_modelos_sin_conectar)
                else -> verModelos(resultado, enUso, modelo)
            }
        }
        grupo.accion(R.string.tkn_guardar) {
            resultado.text = getString(if (ajustes.fijarModelo(proveedor, modelo.text.toString())) R.string.tkn_voz_guardado else R.string.tkn_modelo_malo)
            enUso.text = getString(R.string.tkn_modelo_en_uso, ajustes.modelo(proveedor))
        }
        grupo.accion(R.string.tkn_probar) {
            if (!ajustes.usarInternet) {
                resultado.text = getString(R.string.tkn_probar_apagado)
                return@accion
            }
            resultado.text = getString(R.string.tkn_probando)
            app.nube.probar(proveedor) { motivo: Motivo? ->
                if (isFinishing || isDestroyed) return@probar
                resultado.text = if (motivo == null) getString(R.string.tkn_probar_bien)
                    else getString(R.string.tkn_probar_mal, motivo.aviso.lowercase())
                mostrar()
            }
        }
        grupo.addView(resultado)
    }

    /**
     * v0.2.7: pide a ChatGPT la lista de modelos de la cuenta (en otro hilo) y deja escoger uno. Solo se
     * guarda el nombre del modelo; si falla se queda el que había. Los errores se muestran sin datos de la cuenta.
     */
    private fun verModelos(resultado: TextView, enUso: TextView, campoModelo: EditText) {
        val ajustes = app.ajustesNube
        val proveedor = ProveedorNube.CHATGPT
        resultado.text = getString(R.string.tkn_modelos_buscando)
        kotlin.concurrent.thread(name = "titans-modelos", isDaemon = true) {
            val lista = try {
                Result.success(app.planChatGpt.plan.modelos())
            } catch (e: com.titanskeyboard.app.nube.PlanError) {
                Result.failure(e)
            } catch (_: Exception) {
                Result.failure(Exception(getString(R.string.tkn_modelos_error)))
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                val modelos = lista.getOrElse {
                    resultado.text = it.message ?: getString(R.string.tkn_modelos_error)
                    return@runOnUiThread
                }.filter { ProveedorNube.MODELO.matches(it.slug) }
                if (modelos.isEmpty()) {
                    resultado.text = getString(R.string.tkn_modelos_vacio)
                    return@runOnUiThread
                }
                resultado.text = ""
                val actual = ajustes.modelo(proveedor)
                val nombres = modelos.map { m ->
                    val nombre = if (m.nombre == m.slug) m.slug else m.nombre + " (" + m.slug + ")"
                    if (m.slug == actual) getString(R.string.tkn_modelo_marcado, nombre) else nombre
                }
                AlertDialog.Builder(this)
                    .setTitle(R.string.tkn_ver_modelos)
                    .setItems(nombres.toTypedArray()) { _, i ->
                        val ok = ajustes.fijarModelo(proveedor, modelos[i].slug)
                        resultado.text = getString(if (ok) R.string.tkn_voz_guardado else R.string.tkn_modelo_malo)
                        val ahora = ajustes.modelo(proveedor)
                        enUso.text = getString(R.string.tkn_modelo_en_uso, ahora)
                        campoModelo.setText(if (ahora != proveedor.modeloFabrica) ahora else "")
                    }
                    .setNegativeButton(R.string.tkn_modelos_cancelar, null)
                    .show()
            }
        }
    }

    /**
     * 1.4.0 · «Subir» y «Bajar» van en una fila que se ve siempre, con la tarjeta abierta o cerrada (dentro de
     * la tarjeta plegada no se veían). El número del título dice el lugar. Al mover, la pantalla
     * se rehace y la tarjeta movida queda en el mismo sitio de la pantalla ([anclarTarjeta]).
     */
    private fun filaOrden(grupo: LinearLayout, proveedor: ProveedorNube, indice: Int, total: Int) {
        if (total < 2) return
        val ajustes = app.ajustesNube
        val tarjeta = grupo.tarjetaDeSeccion()
        tarjetas[proveedor] = tarjeta
        val fila = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, dp(6))
        }
        fun mover(paso: Int) {
            val scroll = raizScroll
            movida = proveedor.name
            desfaseMovida = if (scroll != null) tarjeta.top - scroll.scrollY else 0
            ajustes.mover(proveedor, paso)
            recreate()
        }
        if (indice > 0) {
            fila.addView(botonOrden(R.string.tkn_subir) { mover(-1) }.apply {
                contentDescription = getString(R.string.tkn_subir_desc, proveedor.visible, indice + 1, total)
            })
        }
        if (indice < total - 1) {
            fila.addView(botonOrden(R.string.tkn_bajar) { mover(1) }.apply {
                contentDescription = getString(R.string.tkn_bajar_desc, proveedor.visible, indice + 1, total)
            })
        }
        grupo.agregarFijo(fila)
    }

    private val tarjetas = HashMap<ProveedorNube, View>()
    private var movida: String? = null
    private var desfaseMovida = 0
    private val raizScroll: android.widget.ScrollView?
        get() = tarjetas.values.firstOrNull()?.parent?.parent as? android.widget.ScrollView

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        movida?.let {
            outState.putString(ESTADO_MOVIDA, it)
            outState.putInt(ESTADO_DESFASE, desfaseMovida)
        }
    }

    /** 1.4.0: tras «Subir» o «Bajar», la tarjeta movida vuelve a quedar donde estaba en la pantalla. */
    private fun anclarTarjeta(guardado: Bundle?) {
        val nombre = guardado?.getString(ESTADO_MOVIDA) ?: return
        val proveedor = ProveedorNube.entries.find { it.name == nombre } ?: return
        val tarjeta = tarjetas[proveedor] ?: return
        val desfase = guardado.getInt(ESTADO_DESFASE)
        tarjeta.post {
            raizScroll?.scrollTo(0, (tarjeta.top - desfase).coerceAtLeast(0))
            tarjeta.sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_VIEW_FOCUSED)
        }
    }

    /** El aviso de privacidad: informa, no bloquea nada. Se muestra una sola vez. */
    private fun avisoPrimeraVez() {
        app.ajustesNube.avisoVisto = true
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(R.string.tkn_aviso_titulo)
            .setMessage(R.string.tkn_aviso)
            .setPositiveButton(R.string.tkn_entendido, null)
            // v1.0.3: después, el aviso para encender «Mejorar el corrector con IA» si quedó apagado por la migración.
            .setOnDismissListener { if (!isFinishing && app.ajustesNube.avisoPalabrasPendiente) avisoPalabras() }
            .show()
    }

    /**
     * v0.2.6 · Ya tenías claves o ChatGPT de antes y nunca encendiste «Usar Internet»: queda apagado y aquí
     * se ofrece encenderlo, una sola vez, después de leer el aviso.
     */
    private fun avisoParaEncender() {
        val ajustes = app.ajustesNube
        ajustes.avisoEncenderPendiente = false
        ajustes.avisoVisto = true
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(R.string.tkn_aviso_titulo)
            .setMessage(
                listOf(R.string.tkn_aviso_apagado, R.string.tkn_aviso, R.string.tkn_gratis_aviso, R.string.tkn_gasto_aviso)
                    .joinToString("\n\n") { getString(it) },
            )
            .setPositiveButton(R.string.tkn_encender) { _, _ ->
                ajustes.usarInternet = true
                usar?.fijarSinAviso(true)
                refrescarEstados()
            }
            .setNegativeButton(R.string.tkn_ahora_no, null)
            // v0.2.10 (revisión): si además falta avisar de la corrección del dictado, va justo después.
            .setOnDismissListener {
                if (isFinishing) return@setOnDismissListener
                if (ajustes.avisoCorregirPendiente) avisoCorregir() else if (ajustes.avisoPalabrasPendiente) avisoPalabras()
            }
            .show()
    }

    /**
     * v0.2.10 (revisión): quien ya usaba Internet o claves tiene «Corregir el dictado con IA» apagado hasta que
     * lo encienda aquí, después de leer qué sale (solo el texto dictado, nunca el audio).
     */
    private fun avisoCorregir() {
        val ajustes = app.ajustesNube
        ajustes.avisoCorregirPendiente = false
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(R.string.tkn_corregir_dictado)
            .setMessage(getString(R.string.tkn_corregir_aviso) + "\n\n" + getString(R.string.tkn_corregir_dictado_info))
            .setPositiveButton(R.string.tkn_encender) { _, _ ->
                ajustes.corregirDictado = true
                corregir?.fijarSinAviso(true)
            }
            .setNegativeButton(R.string.tkn_ahora_no, null)
            // v1.0.3: si además falta avisar de la ayuda al corrector, va justo después.
            .setOnDismissListener { if (ajustes.avisoPalabrasPendiente && !isFinishing) avisoPalabras() }
            .show()
    }

    /**
     * v1.0.3: quien ya usaba Internet o claves tiene «Mejorar el corrector con IA» apagado hasta que lo encienda aquí,
     * después de leer qué sale (la oración en curso, la palabra y las opciones; nunca el audio).
     */
    private fun avisoPalabras() {
        val ajustes = app.ajustesNube
        ajustes.avisoPalabrasPendiente = false
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(R.string.tkn_corregir_palabras)
            .setMessage(getString(R.string.tkn_corregir_palabras_aviso) + "\n\n" + getString(R.string.tkn_corregir_palabras_info))
            .setPositiveButton(R.string.tkn_encender) { _, _ ->
                ajustes.corregirPalabras = true
                palabras?.fijarSinAviso(true)
            }
            .setNegativeButton(R.string.tkn_ahora_no, null)
            .show()
    }

    /** v0.2.6 · «Voz mejorada» (apagada de fábrica): encenderla pide confirmar después de leer el aviso. */
    private fun vozMejorada(raiz: LinearLayout) {
        val ajustes = app.ajustesNube
        val grupo = raiz.seccion(getString(R.string.tkn_voz_titulo), "voz")
        grupo.descripcion(R.string.tkn_voz_info)
        val estado = texto("", 14f, getColor(R.color.tka_dorado))
        fun mostrarEstado() {
            estado.text = getString(
                when {
                    !ajustes.vozMejorada -> R.string.tkn_voz_estado_apagada
                    !ajustes.usarInternet -> R.string.tkn_voz_estado_sin_internet
                    !ajustes.activo(ProveedorNube.OPENROUTER) -> R.string.tkn_voz_estado_sin_openrouter
                    !app.clavesNube.hay(ProveedorNube.OPENROUTER) -> R.string.tkn_voz_estado_sin_clave
                    else -> R.string.tkn_voz_estado_lista
                },
            )
            grupo.fijarResumen(estado.text)
        }
        vozInterruptor = CheckBox(this).apply {
            setText(R.string.tkn_voz_usar)
            textSize = 17f
            minHeight = dp(52)
            // 1.2.0: la ventana de siempre («¿Seguro?», con tkn_voz_aviso) ahora sale con el ayudante común.
            interruptorDelicado(InterruptorDelicado.VOZ_MEJORADA, ajustes.vozMejorada) { valor ->
                ajustes.vozMejorada = valor
                mostrarEstado()
            }
        }
        grupo.addView(vozInterruptor)
        // 1.2.0: el estado de la voz va en la línea pequeña bajo el título.
        mostrarEstado()
        val modelo = campo(getString(R.string.tkn_voz_modelo, FormatoVoz.MODELO_FABRICA)).apply {
            if (ajustes.modeloVoz != FormatoVoz.MODELO_FABRICA) setText(ajustes.modeloVoz)
        }
        grupo.addView(modelo)
        val nombre = campo(getString(R.string.tkn_voz_nombre, FormatoVoz.VOZ_FABRICA)).apply {
            if (ajustes.nombreVoz != FormatoVoz.VOZ_FABRICA) setText(ajustes.nombreVoz)
        }
        grupo.addView(nombre)
        val resultado = texto("", 14f, getColor(R.color.tka_dorado))
        grupo.accion(R.string.tkn_guardar) {
            val avisos = mutableListOf<String>()
            val m = modelo.text.toString().trim()
            if (m.isEmpty() || ProveedorNube.MODELO.matches(m)) ajustes.modeloVoz = m else avisos += getString(R.string.tkn_modelo_malo)
            val v = nombre.text.toString().trim()
            if (v.isEmpty() || FormatoVoz.NOMBRE_VOZ.matches(v)) ajustes.nombreVoz = v else avisos += getString(R.string.tkn_voz_nombre_malo)
            resultado.text = avisos.ifEmpty { listOf(getString(R.string.tkn_voz_guardado)) }.joinToString("\n")
        }
        grupo.addView(resultado)
        refrescarVoz = ::mostrarEstado
    }

    private var vozInterruptor: CheckBox? = null
    private var refrescarVoz: (() -> Unit)? = null
    private var refrescarHablar: (() -> Unit)? = null
    private val refrescarTarjetas = mutableListOf<() -> Unit>()

    private fun refrescarEstados() {
        refrescarVoz?.invoke()
        refrescarHablar?.invoke()
        refrescarTarjetas.forEach { it() }
    }

    /**
     * 1.5.0 · «Hablar y buscar»: quién contesta en «Hablar con la IA», en su propio orden, y el único interruptor de «Buscar en
     * Internet». Van con la clave de su tarjeta (abajo); 1.5.0: o con su «Clave solo para buscar», opcional y plegada.
     */
    private fun hablarYBuscar(raiz: LinearLayout) {
        val ajustes = app.ajustesNube
        val grupo = raiz.seccion(getString(R.string.tkn_hablar_titulo), "hablar")
        grupo.descripcion(R.string.tkn_hablar_info)
        fun resumen() = grupo.fijarResumen(getString(if (ajustes.buscarInternet) R.string.tkn_hablar_busca_si else R.string.tkn_hablar_busca_no))
        grupo.addView(CheckBox(this).apply {
            setText(R.string.tkn_buscar)
            textSize = 17f
            minHeight = dp(52)
            interruptorDelicado(InterruptorDelicado.BUSCAR_INTERNET, ajustes.buscarInternet) { valor ->
                ajustes.buscarInternet = valor
                resumen()
            }
        })
        grupo.descripcion(R.string.tkn_buscar_info)
        val lista = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        grupo.addView(lista)
        // Se crean una sola vez: al mover o refrescar la lista no se pierde lo que se esté pegando.
        val propias = ProveedorNube.CON_CLAVE_BUSCAR.associateWith(::claveSoloParaBuscar)
        fun pintar(movido: ProveedorNube? = null) {
            lista.removeAllViews()
            val orden = ajustes.ordenHablar
            orden.forEachIndexed { i, proveedor ->
                val estado = getString(
                    when {
                        !ajustes.activo(proveedor) -> R.string.tkn_hablar_apagada
                        ajustes.listoHablar(proveedor, app.clavesNube, app.planChatGpt.conectado()) -> R.string.tkn_hablar_lista
                        proveedor == ProveedorNube.CHATGPT -> R.string.tkn_hablar_conectar
                        else -> R.string.tkn_clave_falta
                    },
                )
                lista.addView(texto("${i + 1}. ${proveedor.visible} · $estado", 15f, getColor(R.color.tka_texto)).apply { setPadding(0, dp(10), 0, 0) })
                val fila = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                fun boton(etiqueta: Int, descripcion: Int, paso: Int) = botonOrden(etiqueta) {
                    ajustes.moverHablar(proveedor, paso)
                    pintar(proveedor)
                }.apply { contentDescription = getString(descripcion, proveedor.visible, i + 1, orden.size) }
                if (i > 0) fila.addView(boton(R.string.tkn_subir, R.string.tkn_subir_desc, -1))
                if (i < orden.lastIndex) fila.addView(boton(R.string.tkn_bajar, R.string.tkn_bajar_desc, 1))
                lista.addView(fila)
                propias[proveedor]?.let { (vista, mostrarEstado) ->
                    mostrarEstado()
                    lista.addView(vista)
                }
                // La lista se rehace: el lector de pantalla se queda en la que se movió.
                if (proveedor == movido) fila.getChildAt(0)?.sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_VIEW_FOCUSED)
            }
        }
        resumen()
        pintar()
        refrescarHablar = { pintar() }
    }

    private fun tarjeta(raiz: LinearLayout, proveedor: ProveedorNube, indice: Int, total: Int) {
        val ajustes = app.ajustesNube
        val claves = app.clavesNube
        val grupo = raiz.seccion("${indice + 1}. ${proveedor.visible}", "prov:" + proveedor.name)
        filaOrden(grupo, proveedor, indice, total)
        grupo.addView(CheckBox(this).apply {
            text = getString(R.string.tkn_usar_proveedor, proveedor.visible)
            minHeight = dp(48)
            val extra = when (proveedor) {
                ProveedorNube.GEMINI -> listOf(getString(R.string.tkn_gemini_aviso))
                ProveedorNube.CLAUDE -> listOf(getString(R.string.tkn_claude_aviso))
                ProveedorNube.OPENAI -> listOf(getString(R.string.tkn_openai_aviso))
                else -> emptyList()
            }
            interruptorProveedor(this, proveedor, proveedor.visible, extra)
        })
        if (proveedor == ProveedorNube.GEMINI) grupo.descripcion(R.string.tkn_gemini_aviso)
        if (proveedor == ProveedorNube.CLAUDE) grupo.descripcion(R.string.tkn_claude_info)
        if (proveedor == ProveedorNube.OPENAI) grupo.descripcion(R.string.tkn_openai_info)
        val estado = texto("")
        fun mostrarEstado() {
            val mascara = claves.mascara(proveedor)
            estado.text = when {
                // 1.5.0: sin crédito o en su tope, se dice aquí hasta que vuelva a contestar (Claude y la OpenAI API).
                mascara != null && ajustes.sinSaldo(proveedor) != null ->
                    getString(R.string.tkn_clave_guardada, mascara) + " · " + ajustes.sinSaldo(proveedor)?.aviso
                mascara != null -> getString(R.string.tkn_clave_guardada, mascara)
                // Android perdió la llave (p. ej. tras restaurar el teléfono): la clave guardada ya no se lee.
                claves.ilegible(proveedor) -> getString(R.string.tkn_clave_ilegible)
                // 1.5.0: sin esta clave la IA no está apagada del todo: en «Hablar con la IA» sigue con la suya.
                claves.hay(proveedor, UsoClave.BUSCAR) -> getString(R.string.tkn_clave_falta_texto)
                else -> getString(R.string.tkn_clave_falta)
            }
            grupo.fijarResumen(estado.text)
        }
        // 1.2.0: «Clave guardada · …» o «Falta la clave» va en la línea pequeña bajo el título de la tarjeta.
        mostrarEstado()
        refrescarTarjetas += ::mostrarEstado
        val clave = campoClave()
        grupo.addView(clave)
        grupo.addView(texto(getString(R.string.tkn_clave_donde, proveedor.dondeClave), 13f))
        grupo.addView(texto(getString(R.string.tkn_portapapeles), 13f))
        val modelo = campo(getString(R.string.tkn_modelo, proveedor.modeloFabrica)).apply {
            val guardado = ajustes.modelo(proveedor)
            if (guardado != proveedor.modeloFabrica) setText(guardado)
        }
        grupo.addView(modelo)
        val cuenta = if (proveedor == ProveedorNube.CLOUDFLARE) {
            campo(getString(R.string.tkn_cuenta)).apply {
                setText(ajustes.cuentaCloudflare.orEmpty())
                grupo.addView(this)
            }
        } else null
        val resultado = texto("", 14f, getColor(R.color.tka_dorado))
        fun guardarTodo(nueva: String) {
            val avisos = mutableListOf<String>()
            if (nueva.isNotBlank()) {
                // Si Android no pudo cifrarla, se avisa sin cerrar la pantalla y sin mostrar la clave.
                when (claves.guardarClave(proveedor, nueva)) {
                    // v0.2.6: con la primera clave, el aviso de privacidad (si aún no se vio).
                    AlmacenClaves.Guardado.GUARDADA -> {
                        ajustes.anotarSaldo(proveedor, null) // quizá es otra cuenta
                        if (!ajustes.avisoVisto) avisoPrimeraVez()
                    }
                    AlmacenClaves.Guardado.MALA -> avisos += getString(R.string.tkn_clave_mala)
                    AlmacenClaves.Guardado.ERROR -> avisos += getString(R.string.tkn_clave_no_guardada)
                }
            }
            if (!ajustes.fijarModelo(proveedor, modelo.text.toString())) avisos += getString(R.string.tkn_modelo_malo)
            if (cuenta != null) {
                val valor = cuenta.text.toString().trim().lowercase()
                if (valor.isEmpty() || ProveedorNube.CUENTA_CF.matches(valor)) ajustes.cuentaCloudflare = valor
                else avisos += getString(R.string.tkn_cuenta_mala)
            }
            resultado.text = avisos.ifEmpty { listOf(getString(R.string.tkn_guardado)) }.joinToString("\n")
            mostrarEstado()
            refrescarEstados()
        }
        grupo.accion(R.string.tkn_guardar, principal = true) {
            val nueva = clave.text.toString()
            // Se borra del campo enseguida: la clave no se queda en pantalla.
            clave.text.clear()
            // 1.2.0 (revisión): cada clave nueva de Gemini pasa antes por «¿Seguro?» con el aviso de su cuota gratis.
            // Cancelar no guarda nada (ni la clave ni lo demás de la tarjeta).
            // 1.5.0: y cada clave nueva de Claude, porque es de pago (pegarla ya lo pone a contestar).
            if (proveedor == ProveedorNube.CLAUDE && nueva.isNotBlank()) {
                confirmarActivacion(
                    proveedor.visible,
                    listOf(getString(R.string.tkn_claude_aviso), getString(R.string.tkn_seguro_proveedor, proveedor.visible)),
                    alCancelar = { resultado.text = getString(R.string.tkn_clave_no_guardada_cancelar) },
                    encabezado = getString(R.string.tkn_seguro_clave_claude),
                    boton = R.string.tkn_guardar,
                ) { guardarTodo(nueva) }
            } else if (proveedor == ProveedorNube.OPENAI && nueva.isNotBlank()) { // 1.5.0: también de pago
                confirmarActivacion(
                    proveedor.visible,
                    listOf(getString(R.string.tkn_openai_aviso), getString(R.string.tkn_seguro_proveedor, proveedor.visible)),
                    alCancelar = { resultado.text = getString(R.string.tkn_clave_no_guardada_cancelar) },
                    encabezado = getString(R.string.tkn_seguro_clave_openai),
                    boton = R.string.tkn_guardar,
                ) { guardarTodo(nueva) }
            } else if (proveedor == ProveedorNube.GEMINI && nueva.isNotBlank()) {
                confirmarActivacion(
                    proveedor.visible,
                    listOf(getString(R.string.tkn_gemini_aviso), getString(R.string.tkn_gratis_aviso)),
                    alCancelar = { resultado.text = getString(R.string.tkn_clave_no_guardada_cancelar) },
                    encabezado = getString(R.string.tkn_seguro_clave_gemini),
                    boton = R.string.tkn_guardar,
                ) { guardarTodo(nueva) }
            } else {
                guardarTodo(nueva)
            }
        }
        grupo.accion(R.string.tkn_borrar_clave) {
            clave.text.clear()
            claves.borrar(proveedor)
            resultado.text = getString(R.string.tkn_clave_borrada)
            mostrarEstado()
            refrescarEstados()
        }
        grupo.accion(R.string.tkn_probar) {
            if (!ajustes.usarInternet) {
                resultado.text = getString(R.string.tkn_probar_apagado)
                return@accion
            }
            resultado.text = getString(R.string.tkn_probando)
            app.nube.probar(proveedor) { motivo: Motivo? ->
                if (isFinishing || isDestroyed) return@probar
                resultado.text = if (motivo == null) getString(R.string.tkn_probar_bien)
                    else getString(R.string.tkn_probar_mal, motivo.aviso.lowercase())
                mostrarEstado()
            }
        }
        grupo.addView(resultado)
    }

    /**
     * 1.5.0 · «Clave solo para buscar»: otra clave del mismo proveedor, solo para «Hablar y buscar». Va cifrada en el mismo
     * almacén y nunca se vuelve a mostrar completa. Siempre pide «¿Seguro?». Devuelve la vista y cómo refrescar su estado.
     */
    private fun claveSoloParaBuscar(proveedor: ProveedorNube): Pair<View, () -> Unit> {
        val ajustes = app.ajustesNube
        val claves = app.clavesNube
        val uso = UsoClave.BUSCAR
        val marco = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val caja = marco.seccion(getString(R.string.tkn_buscar_clave), "buscar:" + proveedor.name)
        caja.descripcion(R.string.tkn_buscar_clave_info)
        caja.descripcion(getString(R.string.tkn_clave_donde, proveedor.dondeClave))
        caja.descripcion(R.string.tkn_portapapeles)
        fun mostrarEstado() {
            val mascara = claves.mascara(proveedor, uso)
            val saldo = ajustes.sinSaldo(proveedor, uso)
            caja.fijarResumen(
                when {
                    mascara != null -> getString(R.string.tkn_clave_guardada, mascara) + saldo?.let { " · " + it.aviso }.orEmpty()
                    claves.ilegible(proveedor, uso) -> getString(R.string.tkn_clave_ilegible)
                    claves.hay(proveedor) -> getString(R.string.tkn_buscar_clave_misma)
                    else -> getString(R.string.tkn_buscar_clave_ninguna)
                },
            )
        }
        val clave = campoClave()
        caja.addView(clave)
        val resultado = texto("", 14f, getColor(R.color.tka_dorado))
        caja.accion(R.string.tkn_guardar, principal = true) {
            val nueva = clave.text.toString()
            clave.text.clear() // no se queda en pantalla
            if (nueva.isBlank()) {
                resultado.text = getString(R.string.tkn_clave_hint)
                return@accion
            }
            confirmarActivacion(
                proveedor.visible,
                listOf(getString(R.string.tkn_buscar_clave_aviso), getString(R.string.tkn_seguro_proveedor, proveedor.visible)),
                alCancelar = { resultado.text = getString(R.string.tkn_clave_no_guardada_cancelar) },
                encabezado = getString(R.string.tkn_seguro_clave_buscar, proveedor.visible),
                boton = R.string.tkn_guardar,
            ) {
                resultado.text = getString(
                    when (claves.guardarClave(proveedor, nueva, uso)) {
                        AlmacenClaves.Guardado.GUARDADA -> {
                            ajustes.anotarSaldo(proveedor, null, uso)
                            if (!ajustes.avisoVisto) avisoPrimeraVez()
                            R.string.tkn_guardado
                        }
                        AlmacenClaves.Guardado.MALA -> R.string.tkn_clave_mala
                        AlmacenClaves.Guardado.ERROR -> R.string.tkn_clave_no_guardada
                    },
                )
                refrescarEstados()
            }
        }
        caja.accion(R.string.tkn_borrar_clave) {
            clave.text.clear()
            claves.borrar(proveedor, uso)
            ajustes.anotarSaldo(proveedor, null, uso)
            resultado.text = getString(if (claves.hay(proveedor)) R.string.tkn_buscar_clave_borrada else R.string.tkn_clave_borrada)
            refrescarEstados()
        }
        caja.accion(R.string.tkn_probar) {
            if (!ajustes.usarInternet) {
                resultado.text = getString(R.string.tkn_probar_apagado)
                return@accion
            }
            resultado.text = getString(R.string.tkn_probando)
            app.nube.probar(proveedor, uso) { motivo: Motivo? ->
                if (isFinishing || isDestroyed) return@probar
                resultado.text = if (motivo == null) getString(R.string.tkn_probar_bien)
                    else getString(R.string.tkn_probar_mal, motivo.aviso.lowercase())
                mostrarEstado()
            }
        }
        caja.addView(resultado)
        return marco to ::mostrarEstado
    }

    /** El campo donde se pega una clave: de contraseña y sin autocompletar. */
    private fun campoClave() = campo(getString(R.string.tkn_clave_hint)).apply {
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        isLongClickable = true
    }

    private fun campo(pista: String) = EditText(this).apply {
        hint = pista
        isSingleLine = true
        textSize = 15f
        setTextColor(getColor(R.color.tka_texto))
        setHintTextColor(getColor(R.color.tka_secundario))
        minHeight = dp(48)
    }

    private fun botonOrden(etiqueta: Int, alPulsar: () -> Unit) =
        android.widget.Button(this).apply {
            setText(etiqueta)
            isAllCaps = false
            textSize = 15f
            setTextColor(getColor(R.color.tka_dorado))
            minHeight = dp(48)
            minimumHeight = dp(48)
            minWidth = dp(96)
            minimumWidth = dp(96)
            setBackgroundResource(android.R.drawable.list_selector_background)
            setOnClickListener { alPulsar() }
        }

    /**
     * 1.2.0 · «Usar Groq», «Usar Gemini»…: encenderlo pide «¿Seguro?» (a quién puede ir el texto y el aviso de los
     * modelos gratis; Gemini y ChatGPT suman el suyo). Apagarlo es un toque.
     */
    private fun interruptorProveedor(casilla: CheckBox, proveedor: ProveedorNube, nombre: String, extra: List<String>) {
        val ajustes = app.ajustesNube
        val tipo = InterruptorDelicado.PROVEEDOR
        val riesgos = listOf<CharSequence>(getString(R.string.tkn_seguro_proveedor, nombre)) +
            (if (proveedor == ProveedorNube.CLAUDE || proveedor == ProveedorNube.OPENAI) emptyList() else listOf(getString(R.string.tkn_gratis_aviso))) + extra
        casilla.interruptorDelicado(tipo, ajustes.activo(proveedor), getString(tipo.etiqueta, nombre), riesgos) { valor ->
            ajustes.activar(proveedor, valor)
            refrescarEstados()
        }
    }

    // ---------- 1.4.0 · Modelo propio del teléfono (Qwen2.5 con MediaPipe, descarga opcional) ----------

    private var cortarPruebaPropio: (() -> Unit)? = null
    private var oyentePropio: ((EstadoModeloPropio) -> Unit)? = null
    private val pedidasPropio by lazy { getSharedPreferences("titans_modelo_propio", MODE_PRIVATE) }

    /** La persona aceptó «¿Seguro?» y no tocó «Cancelar» ni «Borrar»: al volver aquí, la descarga sigue sola. */
    private fun descargaPropioPedida() = pedidasPropio.getBoolean("pedida", false)
    private fun pedirPropio(valor: Boolean) = pedidasPropio.edit().putBoolean("pedida", valor).apply()

    /**
     * En la misma lista ordenable (lugar 2 de fábrica, justo después de la IA del teléfono). Plegada: el estado va en la
     * línea pequeña y las explicaciones detrás del «?». Descargar y encender piden «¿Seguro?». Nada sale del teléfono.
     */
    private fun tarjetaModeloPropio(raiz: LinearLayout, indice: Int, total: Int) {
        val ajustes = app.ajustesNube
        val ia = app.iaModeloLocal
        val gestor = app.modeloPropio
        val proveedor = ProveedorNube.MODELO_LOCAL
        val cabe = app.modeloPropioCabe()
        val grupo = raiz.seccion("${indice + 1}. ${proveedor.visible}", "prov:" + proveedor.name)
        filaOrden(grupo, proveedor, indice, total)
        grupo.descripcion(R.string.tkm_info)
        grupo.descripcion(R.string.tkm_atribucion)
        if (!cabe) grupo.textoFijo(R.string.tkm_sin_memoria, 14f)
        val resultado = texto("", 14f, getColor(R.color.tka_dorado))
        val barra = android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            isIndeterminate = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO // el estado ya lo dice la línea de arriba
        }
        grupo.addView(barra, LinearLayout.LayoutParams(-1, dp(12)).apply { topMargin = dp(8) })
        val usar = CheckBox(this).apply {
            setText(R.string.tkm_usar)
            minHeight = dp(48)
            isChecked = ajustes.activo(proveedor)
        }
        grupo.addView(usar)
        lateinit var descargar: android.widget.Button
        lateinit var cancelar: android.widget.Button
        lateinit var borrar: android.widget.Button
        lateinit var probar: android.widget.Button
        fun pintar(estado: EstadoModeloPropio) {
            val resumen = when (estado) {
                EstadoModeloPropio.NoDescargado -> getString(R.string.tkm_estado_no)
                is EstadoModeloPropio.EnPausa -> getString(R.string.tkm_estado_pausa, estado.porcentaje)
                is EstadoModeloPropio.Descargando -> getString(R.string.tkm_estado_bajando, estado.porcentaje)
                is EstadoModeloPropio.Comprobando -> getString(R.string.tkm_estado_comprobando, estado.porcentaje)
                EstadoModeloPropio.Listo -> getString(if (ajustes.activo(proveedor)) R.string.tkm_estado_listo_uso else R.string.tkm_estado_listo_apagado)
                is EstadoModeloPropio.Error -> getString(R.string.tkm_estado_error, motivoPropio(estado.motivo))
            }
            val falloCarga = ia.ultimoFalloCarga?.takeIf { estado is EstadoModeloPropio.Listo }
            grupo.fijarResumen(if (falloCarga != null) resumen + " · " + falloCarga.aviso else resumen)
            val porcentaje = when (estado) {
                is EstadoModeloPropio.EnPausa -> estado.porcentaje
                is EstadoModeloPropio.Descargando -> estado.porcentaje
                is EstadoModeloPropio.Comprobando -> estado.porcentaje
                is EstadoModeloPropio.Error -> estado.porcentaje
                else -> 0
            }
            barra.progress = porcentaje
            barra.visibility = if (estado is EstadoModeloPropio.NoDescargado || estado is EstadoModeloPropio.Listo) View.GONE else View.VISIBLE
            usar.visibility = if (estado is EstadoModeloPropio.Listo) View.VISIBLE else View.GONE
            usar.isEnabled = cabe
            descargar.visibility = if (estado.trabajando || estado is EstadoModeloPropio.Listo || !cabe) View.GONE else View.VISIBLE
            descargar.setText(if (porcentaje > 0) R.string.tkm_seguir else R.string.tkm_descargar)
            cancelar.visibility = if (estado.trabajando) View.VISIBLE else View.GONE
            borrar.visibility = if (!estado.trabajando && (estado is EstadoModeloPropio.Listo || porcentaje > 0)) View.VISIBLE else View.GONE
            // 1.4.0: «Probar» solo con el interruptor encendido (encenderlo ya pidió su «¿Seguro?»).
            probar.visibility = if (estado is EstadoModeloPropio.Listo && cabe && ajustes.activo(proveedor)) View.VISIBLE else View.GONE
            // Mientras baja o se comprueba, la pantalla no se apaga (si se apaga, se pausa y sigue al volver).
            if (estado.trabajando) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (estado is EstadoModeloPropio.Listo || (estado is EstadoModeloPropio.Error && estado.motivo != MotivoDescarga.RED)) pedirPropio(false)
        }
        // Encenderlo pide «¿Seguro?» (memoria, calor, tiempos); apagarlo es un toque.
        usar.setOnCheckedChangeListener { casilla, valor ->
            if (!valor) {
                ajustes.activar(proveedor, false)
                ia.liberar()
                pintar(gestor.estado)
                return@setOnCheckedChangeListener
            }
            if (ajustes.activo(proveedor)) return@setOnCheckedChangeListener
            confirmarActivacion(
                proveedor.visible,
                listOf(getString(R.string.tkm_seguro_usar_privado), getString(R.string.tkm_seguro_usar_memoria), getString(R.string.tkm_seguro_usar_tiempo)),
                alCancelar = { (casilla as CheckBox).isChecked = false },
            ) {
                ajustes.activar(proveedor, true)
                pintar(gestor.estado)
            }
        }
        descargar = grupo.accion(R.string.tkm_descargar, principal = true) { confirmarDescargaPropio(gestor) }
        cancelar = grupo.accion(R.string.tkm_cancelar) {
            pedirPropio(false)
            gestor.pausar()
        }
        probar = grupo.accion(R.string.tkn_probar) {
            resultado.text = getString(R.string.tkm_probando)
            cortarPruebaPropio?.invoke()
            cortarPruebaPropio = ia.probar { informe ->
                if (isFinishing || isDestroyed) return@probar
                resultado.text = informePropio(informe)
                pintar(gestor.estado)
            }
        }
        grupo.descripcion(R.string.tkm_probar_info)
        borrar = grupo.accion(R.string.tkm_borrar) { confirmarBorrarPropio(gestor, usar, resultado) }
        grupo.addView(resultado)
        val oyente: (EstadoModeloPropio) -> Unit = { estado -> if (!isDestroyed) pintar(estado) }
        oyentePropio?.let { gestor.dejarDeObservar(it) }
        oyentePropio = oyente
        gestor.observar(oyente)
    }

    private fun motivoPropio(motivo: MotivoDescarga): String = when (motivo) {
        MotivoDescarga.RED -> getString(R.string.tkm_error_red)
        MotivoDescarga.SERVIDOR -> getString(R.string.tkm_error_servidor)
        MotivoDescarga.ESPACIO -> getString(R.string.tkm_error_espacio, app.modeloPropio.mbNecesarios())
        MotivoDescarga.HUELLA -> getString(R.string.tkm_error_huella)
    }

    private fun confirmarDescargaPropio(gestor: GestorModeloPropio) {
        if (!gestor.hayEspacio()) {
            gestor.descargar() // deja el error de espacio con los MB que faltan
            return
        }
        val riesgos = mutableListOf<CharSequence>(
            getString(R.string.tkm_seguro_tamano), getString(R.string.tkm_seguro_wifi),
            getString(R.string.tkm_seguro_privado), getString(R.string.tkm_seguro_pantalla),
        )
        if (bateriaBajaPropio()) riesgos += getString(R.string.tkm_seguro_bateria)
        confirmarActivacion(
            ProveedorNube.MODELO_LOCAL.visible, riesgos, alCancelar = {},
            encabezado = getString(R.string.tkm_seguro_encabezado), boton = R.string.tkm_descargar,
        ) {
            pedirPropio(true)
            gestor.descargar()
        }
    }

    private fun confirmarBorrarPropio(gestor: GestorModeloPropio, usar: CheckBox, resultado: TextView) {
        confirmarActivacion(
            ProveedorNube.MODELO_LOCAL.visible, listOf(getString(R.string.tkm_borrar_riesgo)), alCancelar = {},
            encabezado = getString(R.string.tkm_borrar_encabezado), boton = R.string.tkm_borrar,
        ) {
            pedirPropio(false)
            gestor.borrar(app::retirarModeloPropio) { hecho ->
                if (isDestroyed) return@borrar
                if (hecho) {
                    app.ajustesNube.activar(ProveedorNube.MODELO_LOCAL, false)
                    usar.isChecked = false
                }
                // En esta pantalla no se usan avisos flotantes: el resultado queda escrito en la tarjeta.
                resultado.setText(if (hecho) R.string.tkm_borrado else R.string.tkm_borrar_ocupado)
            }
        }
    }

    /** El informe de «Probar» en palabras (sin texto de la persona: solo las frases fijas de prueba). */
    private fun informePropio(informe: IaModeloLocal.Informe): String {
        fun cual(valor: Boolean?) = getString(
            when (valor) {
                true -> R.string.tk_nano_bien
                false -> R.string.tk_nano_mal
                null -> R.string.tk_nano_sin_probar
            },
        )
        fun segundos(ms: Long) = String.format(java.util.Locale.ROOT, "%.1f", ms / 1000.0)
        val lineas = mutableListOf<String>()
        if (informe.instalado) {
            lineas += getString(R.string.tk_nano_informe_es, cual(informe.corrigioEspanol))
            lineas += getString(R.string.tk_nano_informe_en, cual(informe.corrigioIngles))
            lineas += getString(R.string.tk_nano_informe_traducir, cual(informe.tradujo))
        }
        informe.cargaMs?.let { lineas += getString(R.string.tkm_informe_carga, segundos(it)) }
        lineas += getString(R.string.tk_nano_informe_tiempo, segundos(informe.milisegundos))
        informe.motivo?.let { lineas += getString(R.string.tk_nano_informe_motivo, it.aviso.lowercase()) }
        lineas += getString(
            R.string.tk_nano_informe_teclado,
            when {
                !informe.huboPedidoTeclado -> getString(R.string.tkm_teclado_nunca)
                informe.motivoTeclado == null -> getString(R.string.tk_nano_teclado_bien)
                else -> informe.motivoTeclado.aviso.lowercase()
            },
        )
        return lineas.joinToString("\n")
    }

    /** Batería bajo 20 % sin cargar, o el ahorro de batería encendido (sin permisos: el aviso fijo de Android). */
    private fun bateriaBajaPropio(): Boolean = try {
        val ahorro = getSystemService(android.os.PowerManager::class.java)?.isPowerSaveMode == true
        val datos = registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))
        val nivel = datos?.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val escala = datos?.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100) ?: 100
        val cargando = (datos?.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        ahorro || (!cargando && nivel >= 0 && escala > 0 && nivel * 100 / escala < 20)
    } catch (_: Throwable) {
        false
    }

    private companion object {
        const val ESTADO_MOVIDA = "tkn_movida"
        const val ESTADO_DESFASE = "tkn_movida_desfase"
    }
}
