package com.titanskeyboard.keyboard

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.view.View

class AjustesTecladoActivity : Activity() {
    private lateinit var permiso: Button
    private lateinit var diagnostico: DiagnosticoHaptico
    private lateinit var datosHapticos: TextView
    private lateinit var resultadoHaptico: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(36), dp(24), dp(24))
            setBackgroundColor(NEGRO)
        }
        val autonomos = resources.getBoolean(R.bool.tk_ajustes_autonomos)
        panel.addView(TextView(this).apply {
            setText(if (autonomos) R.string.tk_haptica else R.string.tk_nombre)
            textSize = 26f
            setTextColor(DORADO)
        })
        if (!autonomos) agregarPermisosIntegrados(panel)
        val preferencias = PreferenciasTeclas(this)
        val respuesta = RespuestaTeclas(this)
        val opciones = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        val etiquetas = listOf(R.string.tk_haptica_off, R.string.tk_haptica_suave, R.string.tk_haptica_media, R.string.tk_haptica_firme)
        val niveles = NivelHaptico.entries.zip(etiquetas).associate { (nivel, etiqueta) ->
            val radio = RadioButton(this).apply {
                id = View.generateViewId()
                setText(etiqueta)
                setTextColor(BLANCO)
                buttonTintList = android.content.res.ColorStateList(
                    arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                    intArrayOf(DORADO, BLANCO),
                )
                minHeight = dp(48)
                isHapticFeedbackEnabled = false
            }
            opciones.addView(radio)
            radio.id to nivel
        }
        opciones.check(niveles.entries.first { it.value == preferencias.nivel }.key)
        opciones.setOnCheckedChangeListener { _, seleccionado ->
            val nivel = niveles[seleccionado] ?: return@setOnCheckedChangeListener
            preferencias.nivel = nivel
            respuesta.refrescar()
            respuesta.pulsar()
        }
        panel.addView(opciones)
        agregarPruebaHaptica(panel)
        agregarCorrector(panel)
        setContentView(ScrollView(this).apply {
            setFillViewport(true)
            addView(panel)
        })
    }

    /** v1.0.3: encender o apagar el corrector de palabras (encendido de fábrica). */
    private fun agregarCorrector(panel: LinearLayout) {
        val preferencias = getSharedPreferences("titans_keyboard", MODE_PRIVATE)
        panel.addView(CheckBox(this).apply {
            setText(R.string.tk_corrector)
            setTextColor(BLANCO)
            textSize = 17f
            minHeight = dp(48)
            buttonTintList = android.content.res.ColorStateList.valueOf(DORADO)
            isChecked = AjustesCorrector.encendido(preferencias)
            setOnCheckedChangeListener { _, valor -> AjustesCorrector.guardar(preferencias, valor) }
            setPadding(paddingLeft, dp(20), paddingRight, paddingBottom)
        })
        panel.addView(TextView(this).apply {
            setText(R.string.tk_corrector_info)
            setTextColor(BLANCO)
            setPadding(0, dp(4), 0, dp(12))
        })
    }

    private fun agregarPermisosIntegrados(panel: LinearLayout) {
        panel.addView(TextView(this).apply {
            setText(R.string.tk_permiso_info)
            setTextColor(BLANCO)
            setPadding(0, dp(16), 0, dp(20))
        })
        fun opcion(texto: Int, alTocar: () -> Unit) = Button(this).apply {
            setText(texto)
            setOnClickListener { alTocar() }
            panel.addView(this)
        }
        opcion(R.string.tk_habilitar) { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
        opcion(R.string.tk_elegir) { getSystemService(InputMethodManager::class.java).showInputMethodPicker() }
        permiso = opcion(R.string.tk_permiso) { requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), MICROFONO) }
        panel.addView(TextView(this).apply {
            setText(R.string.tk_haptica)
            setTextColor(BLANCO)
            setPadding(0, dp(20), 0, dp(4))
        })
    }

    private fun agregarPruebaHaptica(panel: LinearLayout) {
        diagnostico = DiagnosticoHaptico(this)
        val pruebas = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        val abrir = Button(this).apply {
            setText(R.string.tk_prueba_haptica)
            isHapticFeedbackEnabled = false
            stateDescription = getString(R.string.tk_prueba_plegada)
            setOnClickListener {
                val mostrar = pruebas.visibility != View.VISIBLE
                pruebas.visibility = if (mostrar) View.VISIBLE else View.GONE
                stateDescription = getString(if (mostrar) R.string.tk_prueba_abierta else R.string.tk_prueba_plegada)
                if (mostrar) actualizarDiagnostico()
            }
        }
        panel.addView(abrir)
        panel.addView(pruebas)
        datosHapticos = TextView(this).apply {
            setTextColor(BLANCO)
            setPadding(0, dp(12), 0, dp(8))
        }
        pruebas.addView(datosHapticos)
        fun prueba(titulo: Int, ruta: RutaHaptica) = Button(this).apply {
            setText(titulo)
            isHapticFeedbackEnabled = false
            setOnClickListener { mostrarResultado(diagnostico.probar(ruta, pruebas, actualizarDiagnostico())) }
        }
        pruebas.addView(prueba(R.string.tk_prueba_nativa, RutaHaptica.NATIVA))
        pruebas.addView(prueba(R.string.tk_prueba_referencia, RutaHaptica.REFERENCIA))
        resultadoHaptico = TextView(this).apply {
            setText(R.string.tk_prueba_instruccion)
            setTextColor(BLANCO)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            setPadding(0, dp(8), 0, dp(8))
        }
        pruebas.addView(resultadoHaptico)
    }

    private fun actualizarDiagnostico(): EstadoHaptico = diagnostico.estado().also { estado ->
        fun capacidad(valor: Boolean) = getString(if (valor) R.string.tk_prueba_si else R.string.tk_prueba_no)
        val tactil = when (estado.ajusteTactil) {
            true -> R.string.tk_prueba_activado
            false -> R.string.tk_prueba_desactivado
            null -> R.string.tk_prueba_desconocido
        }
        datosHapticos.text = getString(
            R.string.tk_prueba_datos, Build.MODEL, Build.VERSION.RELEASE, getString(tactil),
            capacidad(estado.motorDisponible), capacidad(estado.controlaAmplitud), capacidad(estado.admiteTick),
            capacidad(estado.permisoVibracion),
        )
    }

    private fun mostrarResultado(resultado: ResultadoPruebaHaptica) {
        resultadoHaptico.setText(when (resultado) {
            ResultadoPruebaHaptica.AJUSTE_DESACTIVADO -> R.string.tk_prueba_sistema_off
            ResultadoPruebaHaptica.AJUSTE_DESCONOCIDO -> R.string.tk_prueba_sistema_ignorado
            ResultadoPruebaHaptica.SIN_MOTOR -> R.string.tk_prueba_sin_motor
            ResultadoPruebaHaptica.SIN_PERMISO -> R.string.tk_prueba_sin_permiso
            ResultadoPruebaHaptica.NATIVA_ACEPTADA -> R.string.tk_prueba_nativa_aceptada
            ResultadoPruebaHaptica.NATIVA_NO_ACEPTADA -> R.string.tk_prueba_nativa_rechazada
            ResultadoPruebaHaptica.REFERENCIA_SOLICITADA -> R.string.tk_prueba_referencia_solicitada
        })
    }

    override fun onResume() {
        super.onResume()
        actualizarPermiso()
        actualizarDiagnostico()
        resultadoHaptico.setText(R.string.tk_prueba_instruccion)
    }

    override fun onRequestPermissionsResult(codigo: Int, permisos: Array<out String>, resultados: IntArray) {
        super.onRequestPermissionsResult(codigo, permisos, resultados)
        if (codigo == MICROFONO) actualizarPermiso()
    }

    private fun actualizarPermiso() {
        if (!::permiso.isInitialized) return
        val permitido = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        permiso.setText(if (permitido) R.string.tk_permiso_ok else R.string.tk_permiso)
        permiso.isEnabled = !permitido
    }

    private fun dp(valor: Int) = (valor * resources.displayMetrics.density + .5f).toInt()

    private companion object { const val MICROFONO = 1 }
}
