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
import com.titanskeyboard.app.nube.FormatoVoz
import com.titanskeyboard.app.nube.Motivo
import com.titanskeyboard.app.nube.ProveedorNube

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
                refrescarVoz?.invoke()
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
        // 1.2.0: un subtítulo para que la explicación del orden tenga dónde poner su «?».
        raiz.addView(texto(getString(R.string.tkn_proveedores), 17f, getColor(R.color.tka_texto), titulo = true).apply {
            setPadding(0, dp(20), 0, 0)
            minHeight = dp(48)
        })
        raiz.descripcion(R.string.tkn_orden)
        val orden = ajustes.orden
        orden.forEachIndexed { indice, proveedor ->
            if (proveedor == ProveedorNube.CHATGPT) tarjetaChatGpt(raiz, indice, orden.size)
            else tarjeta(raiz, proveedor, indice, orden.size)
        }
    }

    override fun onResume() {
        super.onResume()
        refrescarPlan?.invoke()
        refrescarVoz?.invoke()
    }

    override fun onDestroy() {
        // Si se cierra la pantalla esperando al navegador, el servidor de un solo uso se cierra.
        if (isFinishing) app.planChatGpt.cancelar()
        super.onDestroy()
    }

    private var refrescarPlan: (() -> Unit)? = null

    /**
     * v0.2.6 · Parte C: la tarjeta de ChatGPT, en la misma lista ordenable que los demás. Sin clave: se
     * conecta con «Sign in with ChatGPT» en el navegador. Los tokens nunca se muestran.
     */
    private fun tarjetaChatGpt(raiz: LinearLayout, indice: Int, total: Int) {
        val ajustes = app.ajustesNube
        val plan = app.planChatGpt
        val proveedor = ProveedorNube.CHATGPT
        val grupo = raiz.seccion("${indice + 1}. ${proveedor.visible}", "prov:" + proveedor.name)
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
        filaOrden(grupo, proveedor, indice, total)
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

    private fun filaOrden(grupo: LinearLayout, proveedor: ProveedorNube, indice: Int, total: Int) {
        val ajustes = app.ajustesNube
        val fila = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fila.addView(texto(getString(R.string.tkn_posicion, indice + 1, total), 14f))
        if (indice > 0) fila.addView(botonOrden(R.string.tkn_subir) { ajustes.mover(proveedor, -1); recreate() })
        if (indice < total - 1) fila.addView(botonOrden(R.string.tkn_bajar) { ajustes.mover(proveedor, 1); recreate() })
        grupo.addView(fila)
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
                refrescarVoz?.invoke()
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

    private fun tarjeta(raiz: LinearLayout, proveedor: ProveedorNube, indice: Int, total: Int) {
        val ajustes = app.ajustesNube
        val claves = app.clavesNube
        val grupo = raiz.seccion("${indice + 1}. ${proveedor.visible}", "prov:" + proveedor.name)
        grupo.addView(CheckBox(this).apply {
            text = getString(R.string.tkn_usar_proveedor, proveedor.visible)
            minHeight = dp(48)
            val extra = if (proveedor == ProveedorNube.GEMINI) listOf(getString(R.string.tkn_gemini_aviso)) else emptyList()
            interruptorProveedor(this, proveedor, proveedor.visible, extra)
        })
        if (proveedor == ProveedorNube.GEMINI) grupo.descripcion(R.string.tkn_gemini_aviso)
        val estado = texto("")
        fun mostrarEstado() {
            val mascara = claves.mascara(proveedor)
            estado.text = when {
                mascara != null -> getString(R.string.tkn_clave_guardada, mascara)
                // Android perdió la llave (p. ej. tras restaurar el teléfono): la clave guardada ya no se lee.
                claves.ilegible(proveedor) -> getString(R.string.tkn_clave_ilegible)
                else -> getString(R.string.tkn_clave_falta)
            }
            grupo.fijarResumen(estado.text)
        }
        // 1.2.0: «Clave guardada · …» o «Falta la clave» va en la línea pequeña bajo el título de la tarjeta.
        mostrarEstado()
        val clave = campo(getString(R.string.tkn_clave_hint)).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            isLongClickable = true
        }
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
                    AlmacenClaves.Guardado.GUARDADA -> if (!ajustes.avisoVisto) avisoPrimeraVez()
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
            refrescarVoz?.invoke()
        }
        grupo.accion(R.string.tkn_guardar, principal = true) {
            val nueva = clave.text.toString()
            // Se borra del campo enseguida: la clave no se queda en pantalla.
            clave.text.clear()
            // 1.2.0 (revisión): cada clave nueva de Gemini pasa antes por «¿Seguro?» con el aviso de su cuota gratis.
            // Cancelar no guarda nada (ni la clave ni lo demás de la tarjeta).
            if (proveedor == ProveedorNube.GEMINI && nueva.isNotBlank()) {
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
            refrescarVoz?.invoke()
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
            }
        }
        filaOrden(grupo, proveedor, indice, total)
        grupo.addView(resultado)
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
            setTextColor(getColor(R.color.tka_texto))
            minHeight = dp(48)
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
        val riesgos = listOf<CharSequence>(getString(R.string.tkn_seguro_proveedor, nombre), getString(R.string.tkn_gratis_aviso)) + extra
        casilla.interruptorDelicado(tipo, ajustes.activo(proveedor), getString(tipo.etiqueta, nombre), riesgos) { valor ->
            ajustes.activar(proveedor, valor)
            refrescarVoz?.invoke()
        }
    }
}
