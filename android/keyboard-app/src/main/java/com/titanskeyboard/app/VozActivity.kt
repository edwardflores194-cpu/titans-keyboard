package com.titanskeyboard.app

import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import android.view.View
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import com.titanskeyboard.keyboard.Idioma
import com.titanskeyboard.keyboard.VozInstalada
import java.util.Locale

/**
 * 1.4.0 · «Voz para Escuchar»: escoger la voz local del teléfono con que lee «Escuchar» (por idioma), con
 * «Escuchar muestra» e «Instalar voz». Guarda la elegida donde la lee LectorLocal («titans_keyboard», `voz_ES`
 * y `voz_EN`); «La del sistema» borra la elección. Solo voces instaladas sin Internet; no usa la red.
 * Plegada: cada idioma es una sección cerrada y la explicación va detrás del «?». Sin riesgo: no pide «¿Seguro?».
 */
class VozActivity : PantallaTeclado() {
    private var lector: TextToSpeech? = null
    private var listo = false
    private val preferencias by lazy { getSharedPreferences("titans_keyboard", MODE_PRIVATE) }
    private val pintores = mutableListOf<() -> Unit>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // El lector se crea antes de dibujar; avisa por el hilo principal, después de onCreate.
        lector = TextToSpeech(applicationContext) { codigo ->
            mainExecutor.execute {
                if (isFinishing || isDestroyed) return@execute
                listo = codigo == TextToSpeech.SUCCESS
                if (!listo) {
                    lector?.shutdown()
                    lector = null
                }
                pintores.forEach { it() }
            }
        }
        val raiz = montar(R.string.tk_voz_titulo)
        // 1.4.0: sin párrafo fijo arriba; la sección de Ajustes y el «?» de cada idioma ya lo explican.
        for (idioma in listOf(Idioma.ES, Idioma.EN)) seccionIdioma(raiz, idioma)
        raiz.seccion(com.titanskeyboard.keyboard.R.string.tk_voz_instalar).apply {
            accion(com.titanskeyboard.keyboard.R.string.tk_voz_instalar, principal = true) { instalar(this) }
        }
    }

    override fun onResume() {
        super.onResume()
        // Al volver de instalar una voz, la lista se vuelve a leer.
        if (listo) pintores.forEach { it() }
    }

    override fun onDestroy() {
        lector?.stop()
        lector?.shutdown()
        lector = null
        super.onDestroy()
    }

    private fun seccionIdioma(raiz: LinearLayout, idioma: Idioma) {
        val titulo = getString(if (idioma == Idioma.ES) R.string.tk_voz_espanol else R.string.tk_voz_ingles)
        val grupo = raiz.seccion(titulo, "voz:" + idioma.name)
        grupo.descripcion(R.string.tk_voz_voces_info)
        val opciones = RadioGroup(this)
        grupo.addView(opciones)
        val estado = texto("", 14f, getColor(R.color.tka_dorado))
        grupo.accion(R.string.tk_voz_muestra) { muestra(idioma, estado) }
        grupo.accion(com.titanskeyboard.keyboard.R.string.tk_voz_instalar) { instalar(grupo) }
        grupo.addView(estado)
        fun pintar() {
            opciones.removeAllViews()
            if (!listo) {
                estado.text = if (lector == null) getString(R.string.tk_voz_sin_lector) else getString(R.string.tk_voz_buscando)
                grupo.fijarResumen(estado.text)
                return
            }
            val voces = vocesLocales(idioma)
            val guardada = preferencias.getString(VozInstalada.clave(idioma), null)?.takeIf { n -> voces.any { it.name == n } }
            val sistema = RadioButton(this).apply {
                id = View.generateViewId()
                setText(R.string.tk_voz_sistema)
                minHeight = dp(48)
                setOnClickListener { elegir(idioma, null, estado, grupo) }
            }
            opciones.addView(sistema)
            if (guardada == null) opciones.check(sistema.id)
            for (voz in voces) {
                val boton = RadioButton(this).apply {
                    id = View.generateViewId()
                    text = nombreVoz(voz)
                    minHeight = dp(48)
                    setOnClickListener { elegir(idioma, voz.name, estado, grupo) }
                }
                opciones.addView(boton)
                if (voz.name == guardada) opciones.check(boton.id)
            }
            estado.text = if (voces.isEmpty()) getString(R.string.tk_voz_ninguna) else ""
            grupo.fijarResumen(
                when {
                    voces.isEmpty() -> getString(R.string.tk_voz_ninguna)
                    guardada == null -> getString(R.string.tk_voz_sistema)
                    else -> nombreVoz(voces.first { it.name == guardada })
                },
            )
        }
        pintores += ::pintar
        pintar()
    }

    /** Las voces locales e instaladas del idioma (mismo filtro que LectorLocal). */
    private fun vocesLocales(idioma: Idioma): List<Voice> {
        val todas = try { lector?.voices.orEmpty() } catch (_: RuntimeException) { emptySet() }
        val opciones = todas.associateBy {
            VozInstalada.Opcion(
                it.name, it.locale.language, it.locale.country, it.isNetworkConnectionRequired,
                TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED in it.features.orEmpty(),
            )
        }
        return VozInstalada.locales(opciones.keys, idioma).mapNotNull { opciones[it] }
    }

    /** «Español (Estados Unidos) · es-us-x-esd-local»: el país en palabras y el nombre técnico para distinguirlas. */
    private fun nombreVoz(voz: Voice): String {
        val pais = voz.locale.getDisplayName(Locale.getDefault()).replaceFirstChar { it.titlecase(Locale.getDefault()) }
        return "$pais · ${voz.name}"
    }

    private fun elegir(idioma: Idioma, nombre: String?, estado: TextView, grupo: LinearLayout) {
        preferencias.edit().apply {
            if (nombre == null) remove(VozInstalada.clave(idioma)) else putString(VozInstalada.clave(idioma), nombre)
        }.apply()
        pintores.forEach { it() }
        estado.text = getString(R.string.tk_voz_guardada)
        muestra(idioma, estado)
    }

    /** Lee una frase fija con la voz guardada (o la del sistema). Nunca lee texto de la persona. */
    private fun muestra(idioma: Idioma, estado: TextView) {
        val motor = lector
        if (motor == null || !listo) {
            estado.text = getString(R.string.tk_voz_sin_lector)
            return
        }
        val voces = vocesLocales(idioma)
        if (voces.isEmpty()) {
            estado.text = getString(R.string.tk_voz_ninguna)
            return
        }
        val guardada = preferencias.getString(VozInstalada.clave(idioma), null)
        val voz = voces.find { it.name == guardada }
        try {
            if (voz != null) motor.voice = voz else motor.language = Locale(idioma.name.lowercase())
            motor.speak(
                getString(if (idioma == Idioma.ES) R.string.tk_voz_muestra_es else R.string.tk_voz_muestra_en),
                TextToSpeech.QUEUE_FLUSH, null, "muestra",
            )
        } catch (_: RuntimeException) {
            estado.text = getString(R.string.tk_voz_sin_lector)
        }
    }

    private fun instalar(grupo: LinearLayout) {
        if (!VozInstalada.abrirInstalar(this)) {
            grupo.addView(texto(getString(R.string.tk_voz_no_abrio), 14f, getColor(R.color.tka_dorado)))
        }
    }
}
