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
import com.titanskeyboard.keyboard.DiagnosticoSugerencias
import com.titanskeyboard.keyboard.MotivoSinSugerencia
import com.titanskeyboard.keyboard.ManoTeclado
import com.titanskeyboard.keyboard.ModoDictado
import com.titanskeyboard.keyboard.DesplazamientoTeclado
import com.titanskeyboard.keyboard.EstiloTeclado
import com.titanskeyboard.keyboard.TamanoAtajo
import com.titanskeyboard.keyboard.TamanoTeclas
import com.titanskeyboard.keyboard.MotorEspanol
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
            addView(opcion(AjustesBarra.PRIVADO, R.string.tka_modo_privado))
            descripcion(R.string.tka_modo_privado_info)
        }
        // 1.3.0: el estilo (que reemplaza a «Teclado dividido») y el tamaño de las teclas, cada uno plegado.
        seccionEstilo(ajustes, preferencias)
        seccionTamano(ajustes, preferencias)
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
        seccionDiagnostico(ajustes)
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
        seccionMotorEspanol(ajustes)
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
        seccionSesionGuia(ajustes)
        // 1.2.0: el tema es un estado, va en la línea pequeña (la sección no tiene nada que abrir).
        ajustes.seccion(R.string.tka_tema).fijarResumen(getString(R.string.tka_tema_actual))
        ajustes.seccion(R.string.tka_herramientas).descripcion(R.string.tka_herramientas_info)
    }

    override fun onResume() {
        super.onResume()
        refrescarDiagnostico()
        contarGifs()
        refrescarGuia()
    }

    override fun onDestroy() {
        discoGifs.shutdown()
        super.onDestroy()
    }

    // ---------- 1.3.0 · Estilo y tamaño del teclado ----------

    private fun nombreEstilo(estilo: EstiloTeclado): Int = when (estilo) {
        EstiloTeclado.AUTOMATICO -> R.string.tka_estilo_automatico
        EstiloTeclado.CLASICO -> R.string.tka_estilo_clasico
        EstiloTeclado.LIMPIO -> R.string.tka_estilo_limpio
        EstiloTeclado.SEPARADO -> R.string.tka_estilo_separado
        EstiloTeclado.ERGONOMICO -> R.string.tka_estilo_ergonomico
    }

    /**
     * Plegada, con la explicación detrás del «?». Sin «¿Seguro?»: cambiar de estilo no tiene riesgo y se
     * vuelve atrás con un toque. Si nunca se escogió, sale marcado lo que daba el ajuste viejo «Teclado dividido».
     */
    private fun seccionEstilo(ajustes: android.widget.LinearLayout, preferencias: android.content.SharedPreferences) {
        ajustes.seccion(R.string.tka_estilo).apply {
            descripcion(R.string.tka_estilo_info)
            val cuerpo = this
            val actual = EstiloTeclado.leer(preferencias)
            val grupo = RadioGroup(this@PreferenciasActivity)
            for (estilo in EstiloTeclado.entries) {
                val boton = RadioButton(this@PreferenciasActivity).apply {
                    id = View.generateViewId()
                    setText(nombreEstilo(estilo))
                    minHeight = dp(48)
                    setOnClickListener {
                        estilo.guardar(preferencias)
                        cuerpo.fijarResumen(getString(nombreEstilo(estilo)))
                    }
                }
                grupo.addView(boton)
                if (estilo == actual) grupo.check(boton.id)
            }
            addView(grupo)
            descripcion(R.string.tka_estilo_angosto_info)
            val tamano = { TamanoTeclas.leer(preferencias) }
            addView(CheckBox(this@PreferenciasActivity).apply {
                setText(R.string.tka_limpio_numeros)
                minHeight = dp(48)
                isChecked = tamano().limpioNumeros
                setOnCheckedChangeListener { _, valor -> tamano().copy(limpioNumeros = valor).guardar(preferencias) }
            })
            addView(CheckBox(this@PreferenciasActivity).apply {
                setText(R.string.tka_limpio_edicion)
                minHeight = dp(48)
                isChecked = tamano().limpioEdicion
                setOnCheckedChangeListener { _, valor -> tamano().copy(limpioEdicion = valor).guardar(preferencias) }
            })
            descripcion(R.string.tka_limpio_edicion_info)
            fijarResumen(getString(nombreEstilo(actual)))
        }
    }

    /** Plegada: Pequeño / Normal / Grande, Altura y Separación finas, y volver el teclado a su lugar. */
    private fun seccionTamano(ajustes: android.widget.LinearLayout, preferencias: android.content.SharedPreferences) {
        ajustes.seccion(R.string.tka_tamano).apply {
            descripcion(R.string.tka_tamano_info)
            val cuerpo = this
            var valores = TamanoTeclas.leer(preferencias)
            val atajos = RadioGroup(this@PreferenciasActivity).apply { orientation = RadioGroup.HORIZONTAL }
            val botones = TamanoAtajo.entries.associateWith { atajo ->
                RadioButton(this@PreferenciasActivity).apply {
                    id = View.generateViewId()
                    setText(when (atajo) {
                        TamanoAtajo.PEQUENO -> R.string.tka_tamano_pequeno
                        TamanoAtajo.NORMAL -> R.string.tka_tamano_normal
                        TamanoAtajo.GRANDE -> R.string.tka_tamano_grande
                    })
                    minHeight = dp(48)
                }.also { atajos.addView(it, RadioGroup.LayoutParams(0, -2, 1f)) }
            }
            val rotuloAltura = texto("", 15f).apply { setPadding(0, dp(10), 0, 0) }
            val altura = android.widget.SeekBar(this@PreferenciasActivity).apply {
                min = TamanoTeclas.ALTURA_MINIMA
                max = TamanoTeclas.ALTURA_MAXIMA
                minimumHeight = dp(48)
                contentDescription = getString(R.string.tka_tamano_altura, valores.altura)
            }
            val rotuloSeparacion = texto("", 15f).apply { setPadding(0, dp(10), 0, 0) }
            val separacion = android.widget.SeekBar(this@PreferenciasActivity).apply {
                min = TamanoTeclas.SEPARACION_MINIMA
                max = TamanoTeclas.SEPARACION_MAXIMA
                minimumHeight = dp(48)
            }
            fun pintar() {
                rotuloAltura.text = getString(R.string.tka_tamano_altura, valores.altura)
                rotuloSeparacion.text = getString(R.string.tka_tamano_separacion, valores.separacion)
                altura.contentDescription = rotuloAltura.text
                separacion.contentDescription = rotuloSeparacion.text
                val atajo = TamanoAtajo.de(valores.altura)
                if (atajo == null) atajos.clearCheck() else botones[atajo]?.let { if (!it.isChecked) atajos.check(it.id) }
                val nombre = when (atajo) {
                    TamanoAtajo.PEQUENO -> R.string.tka_tamano_pequeno
                    TamanoAtajo.NORMAL -> R.string.tka_tamano_normal
                    TamanoAtajo.GRANDE -> R.string.tka_tamano_grande
                    null -> R.string.tka_tamano_a_mano
                }
                cuerpo.fijarResumen(getString(R.string.tka_tamano_resumen, getString(nombre), valores.altura, valores.separacion))
            }
            fun guardar(nuevo: TamanoTeclas) {
                // Se relee lo guardado para no pisar las casillas de Limpio de la otra sección.
                valores = TamanoTeclas.leer(preferencias).copy(altura = nuevo.altura, separacion = nuevo.separacion)
                valores.guardar(preferencias)
                pintar()
            }
            botones.forEach { (atajo, boton) ->
                boton.setOnClickListener {
                    altura.progress = atajo.altura
                    guardar(valores.copy(altura = atajo.altura))
                }
            }
            altura.progress = valores.altura
            separacion.progress = valores.separacion
            // Mientras se arrastra solo cambia el rótulo; se guarda al soltar (así el teclado no se redibuja 50 veces).
            fun escuchar(barra: android.widget.SeekBar, cambio: (Int) -> TamanoTeclas) {
                barra.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                    private var tocando = false
                    override fun onProgressChanged(b: android.widget.SeekBar, valor: Int, usuario: Boolean) {
                        if (!usuario) return
                        // Con TalkBack o las flechas no hay «soltar»: se guarda en cada paso.
                        if (tocando) {
                            valores = cambio(valor)
                            pintar()
                        } else guardar(cambio(valor))
                    }
                    override fun onStartTrackingTouch(b: android.widget.SeekBar) { tocando = true }
                    override fun onStopTrackingTouch(b: android.widget.SeekBar) {
                        tocando = false
                        guardar(cambio(b.progress))
                    }
                })
            }
            escuchar(altura) { valores.copy(altura = it) }
            escuchar(separacion) { valores.copy(separacion = it) }
            addView(atajos)
            addView(rotuloAltura)
            addView(altura)
            addView(rotuloSeparacion)
            addView(separacion)
            accion(R.string.tka_altura_restablecer) {
                DesplazamientoTeclado.restablecerTodo(preferencias)
                android.widget.Toast.makeText(this@PreferenciasActivity, R.string.tka_altura_restablecida, android.widget.Toast.LENGTH_SHORT).show()
            }
            descripcion(R.string.tka_altura_restablecer_info)
            pintar()
        }
    }

    // ---------- 1.3.0 · Motor para español ----------

    /**
     * Plegada, con la explicación detrás del «?». La línea pequeña dice qué motor se usará en español con lo
     * guardado hoy (Canary solo si el teléfono tiene memoria de sobra). No pide «¿Seguro?»: no tiene riesgo
     * (todo sigue en el teléfono y se puede volver atrás con un toque).
     */
    private fun seccionMotorEspanol(ajustes: android.widget.LinearLayout) {
        ajustes.seccion(R.string.tka_motor_es).apply {
            descripcion(R.string.tka_motor_es_info)
            val cuerpo = this
            val memoria = MotorLocal.memoriaSuficiente(this@PreferenciasActivity)
            fun resumir(valor: MotorEspanol) {
                cuerpo.fijarResumen(getString(
                    if (valor == MotorEspanol.AUTOMATICO && memoria) R.string.tka_motor_es_ahora_canary
                    else R.string.tka_motor_es_ahora_local,
                ))
            }
            val grupo = RadioGroup(this@PreferenciasActivity)
            val actual = MotorEspanol.leer(this@PreferenciasActivity)
            for (valor in MotorEspanol.entries) {
                val boton = RadioButton(this@PreferenciasActivity).apply {
                    id = View.generateViewId()
                    setText(
                        if (valor == MotorEspanol.AUTOMATICO) R.string.tka_motor_es_auto
                        else R.string.tka_motor_es_local,
                    )
                    minHeight = dp(48)
                    setOnClickListener {
                        valor.guardar(this@PreferenciasActivity)
                        resumir(valor)
                    }
                }
                grupo.addView(boton)
                if (valor == actual) grupo.check(boton.id)
            }
            addView(grupo)
            if (!memoria) descripcion(R.string.tka_motor_es_sin_memoria)
            resumir(actual)
        }
    }

    // ---------- 1.3.0 · Diagnóstico de sugerencias ----------

    private var diagnosticoCuerpo: android.widget.LinearLayout? = null
    private var diagnosticoTexto: android.widget.TextView? = null

    /** Plegada: el resumen corto se ve con la sección cerrada; el detalle y «Borrar contadores», al abrirla. */
    private fun seccionDiagnostico(ajustes: android.widget.LinearLayout) {
        ajustes.seccion(R.string.tka_diag_seccion).apply {
            descripcion(R.string.tka_diag_info)
            diagnosticoCuerpo = this
            diagnosticoTexto = texto("", 15f).apply { setPadding(0, dp(6), 0, dp(8)) }.also { addView(it) }
            accion(R.string.tka_diag_borrar) {
                DiagnosticoSugerencias.de(this@PreferenciasActivity).borrar {
                    if (isDestroyed) return@borrar
                    refrescarDiagnostico()
                    android.widget.Toast.makeText(this@PreferenciasActivity, R.string.tka_diag_borrados, android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
        refrescarDiagnostico()
    }

    /** Los números se leen fuera del hilo principal y se pintan al llegar. */
    private fun refrescarDiagnostico() {
        if (diagnosticoCuerpo == null) return
        DiagnosticoSugerencias.de(this).filas { filas -> if (!isDestroyed) pintarDiagnostico(filas) }
    }

    private fun pintarDiagnostico(filas: List<DiagnosticoSugerencias.Fila>) {
        val cuerpo = diagnosticoCuerpo ?: return
        fun idioma(clave: String) = getString(if (clave == "en") R.string.tka_diag_en else R.string.tka_diag_es)
        val resumen = filas.groupBy { it.idioma }.map { (clave, lista) ->
            getString(R.string.tka_diag_resumen, idioma(clave), lista.firstOrNull { it.motivo == null }?.conteo ?: 0, lista.sumOf { it.conteo })
        }
        cuerpo.fijarResumen(if (resumen.isEmpty()) getString(R.string.tka_diag_vacio) else resumen.joinToString(" · "))
        diagnosticoTexto?.text = if (filas.isEmpty()) getString(R.string.tka_diag_vacio) else filas
            .sortedWith(compareBy<DiagnosticoSugerencias.Fila>({ it.idioma != "es" }, { it.motivo != null }).thenByDescending { it.conteo })
            .joinToString("\n") { getString(R.string.tka_diag_fila, idioma(it.idioma), getString(nombreMotivo(it.motivo)), it.conteo) }
    }

    private fun nombreMotivo(motivo: MotivoSinSugerencia?): Int = when (motivo) {
        null -> R.string.tka_diag_mostradas
        MotivoSinSugerencia.CAMPO_TIPO -> R.string.tka_diag_campo_tipo
        MotivoSinSugerencia.PISTA_SENSIBLE -> R.string.tka_diag_pista_sensible
        MotivoSinSugerencia.PRIVADO -> R.string.tka_diag_privado
        MotivoSinSugerencia.MEMORIA_SIN_LEER -> R.string.tka_diag_memoria
        MotivoSinSugerencia.MEMORIA_FALLO -> R.string.tka_diag_memoria_fallo
        MotivoSinSugerencia.APAGADAS -> R.string.tka_diag_apagadas
        MotivoSinSugerencia.SIN_TEXTO_APP -> R.string.tka_diag_sin_texto
        MotivoSinSugerencia.SELECCION_O_COMPOSICION -> R.string.tka_diag_seleccion
        MotivoSinSugerencia.SIGNO_PEGADO -> R.string.tka_diag_signo
        MotivoSinSugerencia.DICCIONARIO_CARGANDO -> R.string.tka_diag_cargando
        MotivoSinSugerencia.SIN_COINCIDENCIAS -> R.string.tka_diag_sin_coincidencias
        MotivoSinSugerencia.SIN_PAR_SIGUIENTE -> R.string.tka_diag_sin_par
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
            // v1.2.0 · Burbuja de la guía (apagada de fábrica); encenderla pide «¿Seguro?», apagarla es un toque.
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
     * 1.3.0 · Modo conversación de la guía: plegada, con lo que hace el atajo detrás del «?»,
     * la duración máxima de la sesión (5, 10 o 20 minutos) y los avisos sonoros. Sin «¿Seguro?»: no tiene riesgo
     * (los topes de seguridad de la guía no cambian; esto solo decide cuánto dura y si suena el pip).
     */
    private fun seccionSesionGuia(ajustes: android.widget.LinearLayout) {
        ajustes.seccion(R.string.tkv_sesion).apply {
            descripcion(R.string.tkv_sesion_info)
            val cuerpo = this
            fun resumir() = cuerpo.fijarResumen(getString(
                R.string.tkv_sesion_resumen, ajustesGuia.duracionSesionMin,
                getString(if (ajustesGuia.avisosSonoros) R.string.tkv_sesion_pip_si else R.string.tkv_sesion_pip_no),
            ) + " · " + getString(if (ajustesGuia.escuchaViva) R.string.tkv_vivo_si else R.string.tkv_vivo_no))
            // 1.3.0 · Oído vivo: APAGADO de fábrica (y tras actualizar); encenderlo abre «¿Seguro?» (micrófono abierto entre
            // tareas, punto verde, notificación y batería). Apagarlo es un toque y cierra una sesión viva abierta.
            val silencios = RadioGroup(this@PreferenciasActivity)
            // Revisión: con el interruptor apagado el selector de silencio se ve atenuado y no se toca.
            fun atenuar() {
                val activo = ajustesGuia.escuchaViva
                silencios.alpha = if (activo) 1f else 0.45f
                for (i in 0 until silencios.childCount) silencios.getChildAt(i).isEnabled = activo
            }
            addView(CheckBox(this@PreferenciasActivity).apply {
                setText(R.string.tkv_vivo)
                minHeight = dp(48)
                interruptorDelicado(InterruptorDelicado.ESCUCHA_VIVA, ajustesGuia.escuchaViva) { valor ->
                    ajustesGuia.escuchaViva = valor
                    if (valor) pedirAvisos()
                    atenuar()
                    resumir()
                }
            })
            descripcion(R.string.tkv_vivo_info)
            addView(texto(getString(R.string.tkv_vivo_silencio), 15f).apply { setPadding(0, dp(8), 0, dp(2)) })
            descripcion(R.string.tkv_vivo_silencio_info)
            for (segundos in com.titanskeyboard.keyboard.guia.SesionGuia.SILENCIOS_VIVO_S) {
                val boton = RadioButton(this@PreferenciasActivity).apply {
                    id = View.generateViewId()
                    text = getString(R.string.tkv_vivo_seg, segundos)
                    minHeight = dp(48)
                    setOnClickListener { ajustesGuia.silencioVivoSeg = segundos }
                }
                silencios.addView(boton)
                if (segundos == ajustesGuia.silencioVivoSeg) silencios.check(boton.id)
            }
            addView(silencios)
            atenuar()
            addView(texto(getString(R.string.tkv_sesion_duracion), 15f).apply { setPadding(0, dp(8), 0, dp(2)) })
            descripcion(R.string.tkv_sesion_duracion_info)
            val grupo = RadioGroup(this@PreferenciasActivity)
            for (minutos in com.titanskeyboard.keyboard.guia.SesionGuia.DURACIONES_MIN) {
                val boton = RadioButton(this@PreferenciasActivity).apply {
                    id = View.generateViewId()
                    text = getString(R.string.tkv_sesion_min, minutos)
                    minHeight = dp(48)
                    setOnClickListener {
                        ajustesGuia.duracionSesionMin = minutos
                        resumir()
                    }
                }
                grupo.addView(boton)
                if (minutos == ajustesGuia.duracionSesionMin) grupo.check(boton.id)
            }
            addView(grupo)
            addView(CheckBox(this@PreferenciasActivity).apply {
                setText(R.string.tkv_sesion_pips)
                minHeight = dp(48)
                isChecked = ajustesGuia.avisosSonoros
                setOnCheckedChangeListener { _, valor ->
                    ajustesGuia.avisosSonoros = valor
                    resumir()
                }
            })
            descripcion(R.string.tkv_sesion_pips_info)
            resumir()
        }
    }

    /**
     * 1.3.0 · Al encender «Escuchar entre tareas»: el micrófono (si falta) y, en Android 13+, el permiso de avisos, para
     * que la notificación «Guía escuchando» con «Parar» se vea. Si se niega, el oído vivo igual funciona (el aviso queda
     * en la lista de apps activas de Android) y el atajo o «ya» lo apagan.
     */
    private fun pedirAvisos() {
        val faltan = buildList {
            if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                add(android.Manifest.permission.RECORD_AUDIO)
            }
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU &&
                checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
            ) add(android.Manifest.permission.POST_NOTIFICATIONS)
        }
        if (faltan.isNotEmpty()) requestPermissions(faltan.toTypedArray(), PEDIR_AVISOS_VIVO)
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

/** 1.3.0 · Pedido de permisos al encender «Escuchar entre tareas» (micrófono y avisos). */
private const val PEDIR_AVISOS_VIVO = 4242
