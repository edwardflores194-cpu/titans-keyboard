package com.titanskeyboard.app

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.CheckBox
import android.widget.RadioButton
import com.titanskeyboard.keyboard.ModoEscritura
import com.titanskeyboard.keyboard.MemoriaActivity
import android.widget.RadioGroup
import com.titanskeyboard.keyboard.AjustesAutollenado
import com.titanskeyboard.keyboard.AjustesBarra
import com.titanskeyboard.keyboard.AjustesTecladoActivity
import com.titanskeyboard.keyboard.CapturasPantalla
import com.titanskeyboard.keyboard.ManoTeclado
import com.titanskeyboard.keyboard.ModoDictado
import com.titanskeyboard.keyboard.ModoDividido
import com.titanskeyboard.keyboard.MotorLocal
import com.titanskeyboard.keyboard.guia.AjustesGuia

class PreferenciasActivity : PantallaTeclado() {
    private var seccionGifs: android.widget.LinearLayout? = null
    private val discoGifs = java.util.concurrent.Executors.newSingleThreadExecutor()
    // v0.2.12 · Guía de pantalla y Modo abierto.
    private val ajustesGuia by lazy { AjustesGuia(this) }
    private var guiaCasilla: CheckBox? = null
    private var guiaEstado: android.widget.TextView? = null
    private var abiertoCasilla: CheckBox? = null
    private var abiertoEstado: android.widget.TextView? = null
    private var seccionGuiaCuerpo: android.widget.LinearLayout? = null
    private var refrescandoGuia = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ajustes = montar(R.string.tka_ajustes)
        val preferencias = getSharedPreferences("titans_keyboard", MODE_PRIVATE)
        fun opcion(clave: String, etiqueta: Int) = CheckBox(this).apply {
            setText(etiqueta)
            minHeight = dp(48)
            isChecked = preferencias.getBoolean(clave, false)
            setOnCheckedChangeListener { _, valor -> preferencias.edit().putBoolean(clave, valor).apply() }
        }
        // v0.2.8: «Cambiar teclado», «Pantalla grande» y «Modo privado» salieron de las filas del teclado.
        ajustes.seccion(R.string.tka_teclado_seccion).apply {
            descripcion(R.string.tka_teclado_info)
            accion(R.string.tka_cambiar_teclado) { gestorTeclados.showInputMethodPicker() }
            descripcion(R.string.tka_cambiar_teclado_info)
            addView(opcion(AjustesBarra.PANTALLA_GRANDE, R.string.tka_pantalla_grande))
            descripcion(R.string.tka_pantalla_grande_info)
            // v0.2.10 · Parte 2: teclado dividido (Automático de fábrica, Siempre o Nunca).
            addView(texto(getString(R.string.tka_dividido), 16f, getColor(R.color.tka_texto)).apply {
                setPadding(0, dp(10), 0, 0)
                isAccessibilityHeading = true
            })
            val divisiones = RadioGroup(this@PreferenciasActivity)
            val dividido = ModoDividido.leer(preferencias)
            for (modo in ModoDividido.entries) {
                val boton = RadioButton(this@PreferenciasActivity).apply {
                    id = View.generateViewId()
                    setText(when (modo) {
                        ModoDividido.AUTOMATICO -> R.string.tka_dividido_automatico
                        ModoDividido.SIEMPRE -> R.string.tka_dividido_siempre
                        ModoDividido.NUNCA -> R.string.tka_dividido_nunca
                    })
                    minHeight = dp(48)
                    setOnClickListener { modo.guardar(preferencias) }
                }
                divisiones.addView(boton)
                if (modo == dividido) divisiones.check(boton.id)
            }
            addView(divisiones)
            descripcion(R.string.tka_dividido_info)
            addView(opcion(AjustesBarra.PRIVADO, R.string.tka_modo_privado))
            descripcion(R.string.tka_modo_privado_info)
        }
        ajustes.seccion(R.string.tka_escritura).apply {
            descripcion(R.string.tka_escritura_info)
            val grupo = RadioGroup(this@PreferenciasActivity)
            val elegido = preferencias.getString("redaccion", ModoEscritura.NATURAL.name)
            for (modo in ModoEscritura.entries) {
                val boton = RadioButton(this@PreferenciasActivity).apply {
                    id = View.generateViewId()
                    setText(when (modo) {
                        ModoEscritura.NATURAL -> R.string.tka_natural
                        ModoEscritura.INTELIGENTE -> R.string.tka_inteligente
                        ModoEscritura.PROFESIONAL -> R.string.tka_profesional
                    })
                    minHeight = dp(48)
                    setOnClickListener { preferencias.edit().putString("redaccion", modo.name).apply() }
                }
                grupo.addView(boton)
                if (modo.name == elegido) grupo.check(boton.id)
            }
            addView(grupo)
            addView(opcion("puntuar", R.string.tka_puntuar))
            accion(R.string.tka_memoria) { startActivity(Intent(this@PreferenciasActivity, MemoriaActivity::class.java)) }
            // v0.2.7 · «Mi manera de escribir»: lo aprendido solo en el teléfono, con apagar y borrar.
            accion(com.titanskeyboard.keyboard.R.string.tk_manera_titulo) {
                startActivity(Intent(this@PreferenciasActivity, com.titanskeyboard.keyboard.ManeraActivity::class.java))
            }
            // v0.2.7 · Frases rápidas: correo, firma y respuestas que se repiten (solo en el teléfono, cifradas).
            accion(com.titanskeyboard.keyboard.R.string.tk_frases_titulo) {
                startActivity(Intent(this@PreferenciasActivity, com.titanskeyboard.keyboard.FrasesActivity::class.java))
            }
        }
        // v0.2.9 · «Mis GIFs»: guardados solo en el teléfono (carpeta privada, sin Internet ni copia de seguridad).
        ajustes.seccion(R.string.tkg_seccion).apply {
            descripcion(R.string.tkg_seccion_info)
            descripcion(R.string.tkg_seccion_mp4)
            // 1.2.0: la cantidad de GIFs va en la línea pequeña bajo el título (se ve con la sección cerrada).
            seccionGifs = this
            accion(R.string.tkg_agregar_titulo) { startActivity(Intent(this@PreferenciasActivity, AgregarGifActivity::class.java)) }
            accion(R.string.tkg_quitar_todos) { confirmarQuitarGifs() }
        }
        ajustes.seccion(R.string.tka_haptica).apply {
            descripcion(R.string.tka_haptica_info)
            accion(R.string.tka_haptica_abrir) {
                startActivity(Intent(this@PreferenciasActivity, AjustesTecladoActivity::class.java))
            }
        }
        ajustes.seccion(R.string.tka_idioma).apply {
            descripcion(R.string.tka_idioma_info)
            accion(R.string.tka_idioma_abrir) {
                val ime = gestorTeclados.inputMethodList.firstOrNull { it.packageName == packageName }
                val android = Intent(Settings.ACTION_INPUT_METHOD_SUBTYPE_SETTINGS)
                if (ime != null) android.putExtra(Settings.EXTRA_INPUT_METHOD_ID, ime.id)
                abrirAndroid(android)
            }
        }
        ajustes.seccion(R.string.tka_dictado).apply {
            descripcion(R.string.tka_dictado_info)
            val modos = RadioGroup(this@PreferenciasActivity)
            val preferido = ModoDictado.leer(this@PreferenciasActivity)
            for (modo in ModoDictado.entries) {
                val opcion = RadioButton(this@PreferenciasActivity).apply {
                    id = View.generateViewId()
                    setText(if (modo == ModoDictado.DIRECTO) R.string.tka_dictado_directo else R.string.tka_dictado_revision)
                    minHeight = dp(48)
                    setOnClickListener { modo.guardar(this@PreferenciasActivity) }
                }
                modos.addView(opcion)
                if (modo == preferido) modos.check(opcion.id)
            }
            addView(modos)
            descripcion(R.string.tka_dictado_modos)
            addView(opcion("bluetooth", R.string.tka_bluetooth))
            addView(opcion("ruido", R.string.tka_ruido))
            accion(R.string.tka_permisos_android) { permisosAndroid() }
        }
        ajustes.seccion(R.string.tka_motor_local).apply {
            // M-3 (v0.2.1): en teléfonos de páginas de 16 KiB, Vosk se ve pero no se puede escoger.
            val pagina = MotorLocal.pagina()
            val voskDisponible = MotorLocal.seleccionable(MotorLocal.VOSK, pagina)
            val elegido = MotorLocal.leer(this@PreferenciasActivity)
            if (!voskDisponible) {
                // 1.2.0: si tenías Vosk escogido, el aviso queda a la vista (hay que tocar otro motor); si no, detrás del «?».
                if (elegido == MotorLocal.VOSK) fijarResumen(getString(R.string.tka_vosk_guardado_no_disponible))
                else descripcion(R.string.tka_vosk_no_disponible)
            }
            val motores = RadioGroup(this@PreferenciasActivity)
            val etiquetas = linkedMapOf(
                MotorLocal.VOSK to if (voskDisponible) R.string.tka_motor_vosk else R.string.tka_motor_vosk_no_disponible,
                MotorLocal.WHISPER to R.string.tka_motor_whisper,
                MotorLocal.CANARY to R.string.tka_motor_canary,
            )
            if (ModeloNemotron.instalado(this@PreferenciasActivity)) etiquetas[MotorLocal.NEMOTRON] = R.string.lab_nemotron
            val opciones = etiquetas.map { (motor, etiqueta) ->
                val opcion = RadioButton(this@PreferenciasActivity).apply {
                    id = View.generateViewId()
                    setText(etiqueta)
                    minHeight = dp(48)
                    // Una elección guardada se conserva marcada, pero no se puede volver a escoger.
                    isEnabled = MotorLocal.seleccionable(motor, pagina)
                }
                motores.addView(opcion)
                if (motor == elegido) motores.check(opcion.id)
                opcion.id to motor
            }.toMap()
            motores.setOnCheckedChangeListener { _, id -> opciones[id]?.guardar(this@PreferenciasActivity) }
            addView(motores)
            descripcion(R.string.tka_motor_info)
        }
        ajustes.seccion(R.string.tka_mano).apply {
            descripcion(R.string.tka_mano_info)
            val grupo = RadioGroup(this@PreferenciasActivity)
            val actual = ManoTeclado.leer(preferencias)
            for (mano in ManoTeclado.entries) {
                val boton = RadioButton(this@PreferenciasActivity).apply {
                    id = View.generateViewId()
                    setText(if (mano == ManoTeclado.DERECHA) R.string.tka_mano_derecha else R.string.tka_mano_izquierda)
                    minHeight = dp(48)
                    setOnClickListener { mano.guardar(preferencias) }
                }
                grupo.addView(boton)
                if (mano == actual) grupo.check(boton.id)
            }
            addView(grupo)
        }
        ajustes.seccion(R.string.tka_privacidad).apply {
            descripcion(R.string.tka_privacidad_info)
            // 1.2.0: encender pide «¿Seguro?» con sus riesgos; apagar es un toque.
            addView(CheckBox(this@PreferenciasActivity).apply {
                setText(R.string.tka_capturas)
                minHeight = dp(48)
                interruptorDelicado(InterruptorDelicado.CAPTURAS, CapturasPantalla.permitidas(preferencias)) { valor ->
                    CapturasPantalla.guardar(preferencias, valor)
                }
            })
            descripcion(R.string.tka_capturas_info)
            // 1.2.0 · Autocompletar de contraseñas y códigos (encendido de fábrica) y atajo al gestor de Android.
            addView(CheckBox(this@PreferenciasActivity).apply {
                setText(R.string.tka_autollenado)
                minHeight = dp(48)
                interruptorDelicado(InterruptorDelicado.AUTOLLENADO, AjustesAutollenado.encendido(preferencias)) { valor ->
                    AjustesAutollenado.guardar(preferencias, valor)
                }
            })
            descripcion(R.string.tka_autollenado_info)
            accion(R.string.tka_autollenado_gestor) { elegirGestor() }
        }
        // v0.2.5: Internet para IA y Traducir, con sus claves. v0.2.6: «Voz mejorada» para Escuchar lo copiado.
        ajustes.seccion(R.string.tkn_seccion).apply {
            descripcion(R.string.tkn_seccion_info)
            accion(R.string.tkn_abrir) { startActivity(Intent(this@PreferenciasActivity, InternetActivity::class.java)) }
        }
        seccionGuia(ajustes)
        // 1.2.0: el tema es un estado, va en la línea pequeña (la sección no tiene nada que abrir).
        ajustes.seccion(R.string.tka_tema).fijarResumen(getString(R.string.tka_tema_actual))
        ajustes.seccion(R.string.tka_herramientas).descripcion(R.string.tka_herramientas_info)
    }

    override fun onResume() {
        super.onResume()
        contarGifs()
        refrescarGuia()
    }

    override fun onDestroy() {
        discoGifs.shutdown()
        super.onDestroy()
    }

    /**
     * v0.2.12 · Guía de pantalla: el interruptor de la app (y el aviso de la primera vez), el atajo a
     * Accesibilidad de Android (el servicio lo enciende el usuario a mano) y el Modo abierto (apagado de
     * fábrica; encenderlo pasa por la pantalla de aviso [ModoAbiertoActivity]; apagarlo es un toque).
     */
    private fun seccionGuia(ajustes: android.widget.LinearLayout) {
        ajustes.seccion(R.string.tkv_seccion).apply {
            seccionGuiaCuerpo = this
            descripcion(R.string.tkv_seccion_info)
            guiaCasilla = CheckBox(this@PreferenciasActivity).apply {
                setText(R.string.tkv_guia)
                minHeight = dp(48)
                setOnCheckedChangeListener { _, valor ->
                    if (refrescandoGuia) return@setOnCheckedChangeListener
                    if (valor) encenderGuia() else {
                        ajustesGuia.guiaEncendida = false
                        refrescarGuia()
                    }
                }
            }
            addView(guiaCasilla)
            guiaEstado = estadoCorto()
            addView(guiaEstado)
            accion(R.string.tkv_abrir_accesibilidad) { abrirAccesibilidad() }
            descripcion(R.string.tkv_abrir_accesibilidad_info)
            abiertoCasilla = CheckBox(this@PreferenciasActivity).apply {
                setText(R.string.tkv_modo_abierto)
                minHeight = dp(48)
                filterTouchesWhenObscured = true
                setOnCheckedChangeListener { _, valor ->
                    if (refrescandoGuia) return@setOnCheckedChangeListener
                    if (valor) {
                        refrescarGuia() // sigue apagado hasta aceptar el aviso
                        startActivity(Intent(this@PreferenciasActivity, ModoAbiertoActivity::class.java))
                    } else {
                        ajustesGuia.apagarModoAbierto()
                        android.widget.Toast.makeText(this@PreferenciasActivity, R.string.tkv_apagado, android.widget.Toast.LENGTH_SHORT).show()
                        refrescarGuia()
                    }
                }
            }
            addView(abiertoCasilla)
            descripcion(R.string.tkv_modo_abierto_info)
            abiertoEstado = estadoCorto()
            addView(abiertoEstado)
            // v1.2.0 · Burbuja de la guía (encendida de fábrica); encenderla pide «¿Seguro?», apagarla es un toque.
            addView(CheckBox(this@PreferenciasActivity).apply {
                setText(R.string.tkv_burbuja)
                minHeight = dp(48)
                interruptorDelicado(InterruptorDelicado.BURBUJA, ajustesGuia.burbujaGuia) { valor -> ajustesGuia.burbujaGuia = valor }
            })
            descripcion(R.string.tkv_burbuja_info)
        }
        refrescarGuia()
    }

    /**
     * 1.2.0: el aviso de la guía sale CADA vez que se enciende (antes solo la primera). Hasta aceptar, la casilla
     * sigue apagada; Cancelar (o tocar fuera) la deja como estaba.
     */
    private fun encenderGuia() {
        refrescarGuia() // sigue apagada hasta aceptar
        val tipo = InterruptorDelicado.GUIA
        confirmarActivacion(getString(tipo.etiqueta), tipo.riesgos.map { getString(it) }, alCancelar = { refrescarGuia() }) {
            ajustesGuia.avisoGuiaVisto = true
            ajustesGuia.guiaEncendida = true
            refrescarGuia()
            if (!AjustesGuia.servicioActivo(this)) abrirAccesibilidad()
        }
    }

    /**
     * 1.2.0 · Abre la pantalla de Android donde se escoge el gestor de contraseñas. En Android 14 o más nuevo es
     * «Contraseñas, llaves de acceso y autocompletar» (ACTION_CREDENTIAL_PROVIDER). En versiones anteriores, o si
     * el teléfono no tiene esa pantalla, se abren los Ajustes de Android (la explicación dice dónde buscar).
     * La constante se publicó en el SDK 35, pero es un texto fijo («android.settings.CREDENTIAL_PROVIDER»); si
     * un Android 14 no la reconoce, salta ActivityNotFoundException y se abren los Ajustes.
     */
    @android.annotation.SuppressLint("InlinedApi")
    private fun elegirGestor() {
        val ajustes = Intent(Settings.ACTION_SETTINGS)
        if (android.os.Build.VERSION.SDK_INT < 34) return abrirAndroid(ajustes)
        try {
            startActivity(Intent(Settings.ACTION_CREDENTIAL_PROVIDER))
        } catch (_: android.content.ActivityNotFoundException) {
            abrirAndroid(ajustes)
        } catch (_: SecurityException) {
            abrirAndroid(ajustes)
        }
    }

    private fun abrirAccesibilidad() = abrirAndroid(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))

    private fun refrescarGuia() {
        val casilla = guiaCasilla ?: return
        refrescandoGuia = true
        try {
            val activo = AjustesGuia.servicioActivo(this)
            casilla.isChecked = ajustesGuia.guiaEncendida && activo
            guiaEstado?.setText(if (activo) R.string.tkv_estado_activo else R.string.tkv_estado_inactivo)
            val abierto = ajustesGuia.modoAbierto(AjustesGuia.versionApp(this))
            abiertoCasilla?.isChecked = abierto
            abiertoEstado?.setText(if (abierto) R.string.tkv_modo_abierto_activo else R.string.tkv_modo_seguro_activo)
            // 1.2.0 · Estado corto bajo el título (se ve con la sección cerrada): «Guía: activa · Modo seguro».
            seccionGuiaCuerpo?.fijarResumen(getString(
                R.string.tkv_corto,
                getString(if (casilla.isChecked) R.string.tkv_corto_activa else R.string.tkv_corto_inactiva),
                getString(if (abierto) R.string.tkv_corto_abierto else R.string.tkv_corto_seguro),
            ))
        } finally {
            refrescandoGuia = false
        }
    }

    private fun contarGifs() {
        val almacen = com.titanskeyboard.keyboard.AlmacenGifs.de(applicationContext)
        discoGifs.execute {
            val total = almacen.cantidad()
            runOnUiThread {
                if (!isDestroyed) seccionGifs?.fijarResumen(getString(R.string.tkg_cantidad, total, com.titanskeyboard.keyboard.ReglasGifs.MAX_GIFS))
            }
        }
    }

    private fun confirmarQuitarGifs() {
        android.app.AlertDialog.Builder(this)
            .setMessage(R.string.tkg_quitar_todos_aviso)
            .setNegativeButton(R.string.tkg_cancelar, null)
            .setPositiveButton(R.string.tkg_quitar) { _, _ ->
                val almacen = com.titanskeyboard.keyboard.AlmacenGifs.de(applicationContext)
                discoGifs.execute {
                    almacen.quitarTodos()
                    runOnUiThread {
                        android.widget.Toast.makeText(this, R.string.tkg_quitados, android.widget.Toast.LENGTH_SHORT).show()
                        contarGifs()
                    }
                }
            }
            .show()
    }
}
