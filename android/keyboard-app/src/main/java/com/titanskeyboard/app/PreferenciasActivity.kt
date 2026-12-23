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
import com.titanskeyboard.keyboard.DisenoTeclado
import com.titanskeyboard.keyboard.EstiloPorPantalla
import com.titanskeyboard.keyboard.EstiloTeclado
import com.titanskeyboard.keyboard.OpcionEstilo
import com.titanskeyboard.keyboard.TamanoAtajo
import com.titanskeyboard.keyboard.TamanoTeclas
import com.titanskeyboard.keyboard.DeteccionIdiomaVoz
import com.titanskeyboard.keyboard.MotorEspanol
import com.titanskeyboard.keyboard.MotorLocal
import com.titanskeyboard.keyboard.guia.AjustesGuia
import com.titanskeyboard.keyboard.hablar.AjustesHablar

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
        // 1.5.0: un estilo para la pantalla abierta y otro para el teléfono cerrado.
        seccionEstilo(ajustes, preferencias, abierta = true)
        seccionEstilo(ajustes, preferencias, abierta = false)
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
        seccionDetectarIdioma(ajustes) // 1.4.0
        seccionParakeet(ajustes) // 1.4.0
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
        // 1.4.0 · «Voz para Escuchar»: escoger la voz local, escuchar una muestra e instalar voces de Android.
        ajustes.seccion(R.string.tk_voz_seccion).apply {
            descripcion(R.string.tk_voz_seccion_info)
            accion(R.string.tk_voz_abrir) { startActivity(Intent(this@PreferenciasActivity, VozActivity::class.java)) }
        }
        ajustes.seccion(R.string.tkn_seccion).apply {
            descripcion(R.string.tkn_seccion_info)
            accion(R.string.tkn_abrir) { startActivity(Intent(this@PreferenciasActivity, InternetActivity::class.java)) }
        }
        seccionHablar(ajustes, preferencias) // 1.5.0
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
        oyenteParakeet?.let { app?.parakeet?.dejarDeObservar(it) }
        oyenteParakeet = null
        super.onDestroy()
    }

    // 1.4.0: la descarga de Parakeet solo corre con esta pantalla a la vista; al volver, sigue donde quedó.
    override fun onStart() {
        super.onStart()
        val gestor = app?.parakeet ?: return
        gestor.refrescar()
        val estado = gestor.estado
        if (ReglasDescarga.sigueSola(
                descargaPedida(), estado.trabajando, estado is EstadoParakeet.Listo,
                (estado as? EstadoParakeet.Error)?.motivo, ReglasDescarga.redMedida(this),
            )
        ) gestor.descargar()
    }

    override fun onStop() {
        // Girar o plegar el teléfono rehace la pantalla: ahí no se pausa.
        if (!isChangingConfigurations) app?.parakeet?.pausar()
        super.onStop()
    }

    // ---------- 1.3.0 · Estilo y tamaño del teclado ----------

    /** En los estilos nuevos, la letra o el número del lienzo va delante: «K · …», «2 · …». */
    private fun nombreEstilo(estilo: OpcionEstilo): String = when (estilo) {
        is DisenoTeclado -> getString(R.string.tka_diseno_nombre, estilo.marca, getString(nombreDiseno(estilo)))
        is EstiloTeclado -> getString(when (estilo) {
            EstiloTeclado.AUTOMATICO -> R.string.tka_estilo_automatico
            EstiloTeclado.CLASICO -> R.string.tka_estilo_clasico
            EstiloTeclado.LIMPIO -> R.string.tka_estilo_limpio
            EstiloTeclado.SEPARADO -> R.string.tka_estilo_separado
            EstiloTeclado.ERGONOMICO -> R.string.tka_estilo_ergonomico
        })
    }

    private fun nombreDiseno(diseno: DisenoTeclado): Int = when (diseno) {
        DisenoTeclado.ABIERTO_A -> R.string.tka_diseno_a
        DisenoTeclado.ABIERTO_B -> R.string.tka_diseno_b
        DisenoTeclado.ABIERTO_C -> R.string.tka_diseno_c
        DisenoTeclado.ABIERTO_D -> R.string.tka_diseno_d
        DisenoTeclado.ABIERTO_E -> R.string.tka_diseno_e
        DisenoTeclado.ABIERTO_F -> R.string.tka_diseno_f
        DisenoTeclado.ABIERTO_G -> R.string.tka_diseno_g
        DisenoTeclado.ABIERTO_H -> R.string.tka_diseno_h
        DisenoTeclado.ABIERTO_I -> R.string.tka_diseno_i
        DisenoTeclado.ABIERTO_J -> R.string.tka_diseno_j
        DisenoTeclado.ABIERTO_K -> R.string.tka_diseno_k
        DisenoTeclado.ABIERTO_M -> R.string.tka_diseno_m
        DisenoTeclado.CERRADO_1 -> R.string.tka_diseno_1
        DisenoTeclado.CERRADO_2 -> R.string.tka_diseno_2
        DisenoTeclado.CERRADO_3 -> R.string.tka_diseno_3
        DisenoTeclado.CERRADO_4 -> R.string.tka_diseno_4
        DisenoTeclado.CERRADO_5 -> R.string.tka_diseno_5
        DisenoTeclado.CERRADO_6 -> R.string.tka_diseno_6
        DisenoTeclado.CERRADO_7 -> R.string.tka_diseno_7
    }

    /**
     * Plegada, con la explicación detrás del «?». Sin «¿Seguro?»: cambiar de estilo no tiene riesgo y se
     * vuelve atrás con un toque. Si nunca se escogió aquí, sale marcado el estilo que ya se usaba.
     */
    private fun seccionEstilo(ajustes: android.widget.LinearLayout, preferencias: android.content.SharedPreferences, abierta: Boolean) {
        ajustes.seccion(if (abierta) R.string.tka_estilo_abierto else R.string.tka_estilo_cerrado).apply {
            descripcion(if (abierta) R.string.tka_estilo_abierto_info else R.string.tka_estilo_cerrado_info)
            val cuerpo = this
            // Con el teléfono cerrado un dividido de la 1.3.0 se dibuja como Limpio: esa es la opción que sale marcada.
            val actual = EstiloPorPantalla.leer(preferencias, abierta).let {
                if (it in EstiloPorPantalla.opciones(abierta)) it else EstiloTeclado.LIMPIO
            }
            val grupo = RadioGroup(this@PreferenciasActivity)
            for (estilo in EstiloPorPantalla.opciones(abierta)) {
                val boton = RadioButton(this@PreferenciasActivity).apply {
                    id = View.generateViewId()
                    text = nombreEstilo(estilo)
                    minHeight = dp(48)
                    setOnClickListener {
                        EstiloPorPantalla.guardar(preferencias, abierta, estilo)
                        cuerpo.fijarResumen(nombreEstilo(estilo))
                    }
                }
                grupo.addView(boton)
                if (estilo == actual) grupo.check(boton.id)
            }
            addView(grupo)
            fijarResumen(nombreEstilo(actual))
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
                // Se relee lo guardado para no pisar las casillas de las filas (abajo).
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
            fun casilla(rotulo: Int, leer: (TamanoTeclas) -> Boolean, poner: TamanoTeclas.(Boolean) -> TamanoTeclas) =
                addView(CheckBox(this@PreferenciasActivity).apply {
                    setText(rotulo)
                    minHeight = dp(48)
                    isChecked = leer(TamanoTeclas.leer(preferencias))
                    setOnCheckedChangeListener { _, valor -> TamanoTeclas.leer(preferencias).poner(valor).guardar(preferencias) }
                })
            casilla(R.string.tka_diseno_numeros, { it.disenoNumeros }) { copy(disenoNumeros = it) }
            casilla(R.string.tka_limpio_numeros, { it.limpioNumeros }) { copy(limpioNumeros = it) }
            casilla(R.string.tka_limpio_edicion, { it.limpioEdicion }) { copy(limpioEdicion = it) }
            descripcion(R.string.tka_limpio_edicion_info)
            accion(R.string.tka_altura_restablecer) {
                DesplazamientoTeclado.restablecerTodo(preferencias)
                android.widget.Toast.makeText(this@PreferenciasActivity, R.string.tka_altura_restablecida, android.widget.Toast.LENGTH_SHORT).show()
            }
            descripcion(R.string.tka_altura_restablecer_info)
            pintar()
        }
    }

    // ---------- 1.5.0 · Hablar con la IA ----------

    /** Plegada, con la explicación detrás del «?». «Micrófono abierto» viene apagado y encenderlo pide «¿Seguro?». */
    private fun seccionHablar(ajustes: android.widget.LinearLayout, preferencias: android.content.SharedPreferences) {
        ajustes.seccion(R.string.tkh_seccion).apply {
            descripcion(R.string.tkh_seccion_info)
            val cuerpo = this
            fun resumir() = cuerpo.fijarResumen(getString(
                if (AjustesHablar.microfonoAbierto(preferencias)) R.string.tkh_abierto_si else R.string.tkh_abierto_no))
            addView(CheckBox(this@PreferenciasActivity).apply {
                setText(R.string.tkh_abierto)
                minHeight = dp(48)
                interruptorDelicado(InterruptorDelicado.MICROFONO_ABIERTO, AjustesHablar.microfonoAbierto(preferencias)) { valor ->
                    AjustesHablar.guardar(preferencias, valor)
                    resumir()
                }
            })
            descripcion(R.string.tkh_abierto_info)
            resumir()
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

    // ---------- 1.4.0 · Detectar idioma al dictar ----------

    /**
     * Plegada, con la explicación detrás del «?». Sin «¿Seguro?»: no tiene riesgo (todo queda en el teléfono y
     * apagarlo es un toque). La línea pequeña dice si hoy puede funcionar en este teléfono.
     */
    private fun seccionDetectarIdioma(ajustes: android.widget.LinearLayout) {
        val preferencias = getSharedPreferences("titans_keyboard", MODE_PRIVATE)
        ajustes.seccion(R.string.tk_detecta_titulo).apply {
            descripcion(R.string.tk_detecta_info)
            val cuerpo = this
            val memoria = MotorLocal.memoriaSuficiente(this@PreferenciasActivity)
            val hayDetector = (application as? MotoresAplicacion)?.detectaIdioma() == true
            fun resumir(encendido: Boolean) {
                cuerpo.fijarResumen(getString(when {
                    !encendido -> R.string.tk_detecta_apagado
                    !hayDetector -> R.string.tk_detecta_sin_biblioteca
                    !memoria -> R.string.tk_detecta_sin_memoria
                    else -> R.string.tk_detecta_encendido
                }))
            }
            val actual = DeteccionIdiomaVoz.activa(preferencias)
            addView(CheckBox(this@PreferenciasActivity).apply {
                setText(R.string.tk_detecta_interruptor)
                minHeight = dp(48)
                isChecked = actual
                setOnCheckedChangeListener { _, valor ->
                    preferencias.edit().putBoolean(DeteccionIdiomaVoz.CLAVE, valor).apply()
                    resumir(valor)
                }
            })
            resumir(actual)
        }
    }

    // ---------- 1.4.0 · Parakeet (motor de dictado opcional, descargable) ----------

    private val app get() = application as? MotoresAplicacion
    private var oyenteParakeet: ((EstadoParakeet) -> Unit)? = null
    private val pedidas by lazy { getSharedPreferences("titans_parakeet", MODE_PRIVATE) }

    /** La persona aceptó «¿Seguro?» y no tocó «Cancelar» ni «Borrar»: al volver a Ajustes, la descarga sigue sola. */
    private fun descargaPedida() = pedidas.getBoolean("pedida", false)
    private fun pedir(valor: Boolean) = pedidas.edit().putBoolean("pedida", valor).apply()

    /**
     * Plegada, con la explicación y la atribución detrás del «?». Descargar pide «¿Seguro?» (Internet, tamaño, Wi-Fi);
     * no usa el interruptor «Usar Internet» de la IA: es un permiso aparte. Borrar también pregunta.
     */
    private fun seccionParakeet(ajustes: android.widget.LinearLayout) {
        val gestor = app?.parakeet ?: return
        val preferencias = getSharedPreferences("titans_keyboard", MODE_PRIVATE)
        val cabe = app?.parakeetCabe() == true
        ajustes.seccion(R.string.tkp_titulo).apply {
            descripcion(R.string.tkp_info)
            descripcion(R.string.tkp_atribucion)
            val cuerpo = this
            if (!cabe) textoFijo(R.string.tkp_sin_memoria, 14f)
            val barra = android.widget.ProgressBar(this@PreferenciasActivity, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100
                isIndeterminate = false
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO // el estado ya lo dice la línea de arriba
            }
            addView(barra, android.widget.LinearLayout.LayoutParams(-1, dp(12)).apply { topMargin = dp(8) })
            val usar = CheckBox(this@PreferenciasActivity).apply {
                setText(R.string.tkp_usar)
                minHeight = dp(48)
                isChecked = preferencias.getBoolean(com.titanskeyboard.keyboard.MotorLocal.CLAVE_PARAKEET, false)
                setOnCheckedChangeListener { _, valor ->
                    preferencias.edit().putBoolean(com.titanskeyboard.keyboard.MotorLocal.CLAVE_PARAKEET, valor).apply()
                    pintarParakeet(cuerpo, gestor.estado)
                }
            }
            addView(usar)
            val descargar = accion(R.string.tkp_descargar, principal = true) { confirmarDescarga(gestor) }
            val cancelar = accion(R.string.tkp_cancelar) {
                pedir(false)
                gestor.pausar()
            }
            val borrar = accion(R.string.tkp_borrar) { confirmarBorrar(gestor) }
            vistasParakeet = VistasParakeet(barra, usar, descargar, cancelar, borrar, cabe)
            val oyente: (EstadoParakeet) -> Unit = { estado -> pintarParakeet(cuerpo, estado) }
            oyenteParakeet = oyente
            gestor.observar(oyente)
        }
    }

    private class VistasParakeet(
        val barra: android.widget.ProgressBar, val usar: CheckBox, val descargar: android.widget.Button,
        val cancelar: android.widget.Button, val borrar: android.widget.Button, val cabe: Boolean,
    )
    private var vistasParakeet: VistasParakeet? = null

    private fun pintarParakeet(cuerpo: android.widget.LinearLayout, estado: EstadoParakeet) {
        val vistas = vistasParakeet ?: return
        val enUso = getSharedPreferences("titans_keyboard", MODE_PRIVATE)
            .getBoolean(com.titanskeyboard.keyboard.MotorLocal.CLAVE_PARAKEET, false) && vistas.cabe
        val resumen = when (estado) {
            EstadoParakeet.NoDescargado -> getString(R.string.tkp_estado_no)
            is EstadoParakeet.EnPausa -> getString(R.string.tkp_estado_pausa, estado.porcentaje)
            is EstadoParakeet.Descargando -> getString(R.string.tkp_estado_bajando, estado.porcentaje)
            is EstadoParakeet.Preparando -> getString(R.string.tkp_estado_preparando, estado.porcentaje)
            EstadoParakeet.Listo -> getString(if (enUso) R.string.tkp_estado_listo_uso else R.string.tkp_estado_listo_apagado)
            is EstadoParakeet.Error -> getString(R.string.tkp_estado_error, motivoParakeet(estado.motivo))
        }
        cuerpo.fijarResumen(resumen)
        val porcentaje = when (estado) {
            is EstadoParakeet.EnPausa -> estado.porcentaje
            is EstadoParakeet.Descargando -> estado.porcentaje
            is EstadoParakeet.Preparando -> estado.porcentaje
            is EstadoParakeet.Error -> estado.porcentaje
            else -> 0
        }
        vistas.barra.progress = porcentaje
        vistas.barra.visibility = if (estado is EstadoParakeet.NoDescargado || estado is EstadoParakeet.Listo) View.GONE else View.VISIBLE
        val hayAlgo = estado is EstadoParakeet.Listo || porcentaje > 0
        val guardado = getSharedPreferences("titans_keyboard", MODE_PRIVATE)
            .getBoolean(com.titanskeyboard.keyboard.MotorLocal.CLAVE_PARAKEET, false)
        if (vistas.usar.isChecked != guardado) vistas.usar.isChecked = guardado // recién instalado se enciende solo
        vistas.usar.visibility = if (estado is EstadoParakeet.Listo) View.VISIBLE else View.GONE
        vistas.usar.isEnabled = vistas.cabe
        vistas.descargar.visibility = if (estado.trabajando || estado is EstadoParakeet.Listo || !vistas.cabe) View.GONE else View.VISIBLE
        vistas.descargar.setText(if (porcentaje > 0) R.string.tkp_seguir else R.string.tkp_descargar)
        vistas.cancelar.visibility = if (estado.trabajando) View.VISIBLE else View.GONE
        vistas.borrar.visibility = if (!estado.trabajando && hayAlgo) View.VISIBLE else View.GONE
        // Mientras baja o se comprueba, la pantalla no se apaga (si se apaga, se pausa y sigue al volver).
        if (estado.trabajando) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (estado is EstadoParakeet.Listo || (estado is EstadoParakeet.Error && estado.motivo != MotivoDescarga.RED)) pedir(false)
    }

    private fun motivoParakeet(motivo: MotivoDescarga): String = when (motivo) {
        MotivoDescarga.RED -> getString(R.string.tkp_error_red)
        MotivoDescarga.SERVIDOR -> getString(R.string.tkp_error_servidor)
        MotivoDescarga.ESPACIO -> getString(R.string.tkp_error_espacio, app?.parakeet?.mbNecesarios() ?: 0L)
        MotivoDescarga.HUELLA -> getString(R.string.tkp_error_huella)
    }

    private fun confirmarDescarga(gestor: GestorParakeet) {
        if (!gestor.hayEspacio()) {
            gestor.descargar() // deja el error de espacio con los MB que faltan
            return
        }
        val riesgos = mutableListOf<CharSequence>(
            getString(R.string.tkp_seguro_tamano), getString(R.string.tkp_seguro_wifi),
            getString(R.string.tkp_seguro_privado), getString(R.string.tkp_seguro_pantalla),
        )
        if (bateriaBaja()) riesgos += getString(R.string.tkp_seguro_bateria)
        confirmarActivacion(
            getString(R.string.tkp_titulo), riesgos, alCancelar = {},
            encabezado = getString(R.string.tkp_seguro_encabezado), boton = R.string.tkp_descargar,
        ) {
            pedir(true)
            gestor.descargar()
        }
    }

    private fun confirmarBorrar(gestor: GestorParakeet) {
        confirmarActivacion(
            getString(R.string.tkp_titulo), listOf(getString(R.string.tkp_borrar_riesgo)), alCancelar = {},
            encabezado = getString(R.string.tkp_borrar_encabezado), boton = R.string.tkp_borrar,
        ) {
            pedir(false)
            val retirar = app ?: return@confirmarActivacion
            gestor.borrar(retirar::retirarParakeet) { hecho ->
                if (isDestroyed) return@borrar
                if (hecho) vistasParakeet?.usar?.isChecked = false
                android.widget.Toast.makeText(
                    this, if (hecho) R.string.tkp_borrado else R.string.tkp_borrar_ocupado, android.widget.Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    /** Batería bajo 20 % sin cargar, o el ahorro de batería encendido (sin permisos: el aviso fijo de Android). */
    private fun bateriaBaja(): Boolean = try {
        val ahorro = getSystemService(android.os.PowerManager::class.java)?.isPowerSaveMode == true
        val datos = registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val nivel = datos?.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val escala = datos?.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100) ?: 100
        val cargando = (datos?.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        ahorro || (!cargando && nivel >= 0 && escala > 0 && nivel * 100 / escala < 20)
    } catch (_: Throwable) {
        false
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
