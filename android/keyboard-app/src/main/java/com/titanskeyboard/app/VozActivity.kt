package com.titanskeyboard.app

import android.app.AlertDialog
import android.content.SharedPreferences
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import com.titanskeyboard.core.audio.CoordinadorAudio
import com.titanskeyboard.keyboard.Idioma
import com.titanskeyboard.keyboard.LectorLocal
import com.titanskeyboard.keyboard.ReglasVozTitans
import com.titanskeyboard.keyboard.VozLectura
import com.titanskeyboard.keyboard.VozTitans
import com.titanskeyboard.app.voz.FalloVoz
import java.io.IOException

/**
 * 1.4.0 · «Voz para Escuchar». 1.6.0: solo las cuatro voces Titans (Aria de fábrica), su velocidad, una muestra y las
 * licencias. La voz del teléfono ya no se escoge: entra sola si la Titans no puede. No usa la red.
 */
class VozActivity : PantallaTeclado() {
    private val preferencias by lazy { getSharedPreferences("titans_keyboard", MODE_PRIVATE) }
    private var lectorTitans: LectorLocal? = null
    private val titans get() = (application as? MotoresAplicacion)?.clienteVoz?.takeIf { it.disponibles() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        voces(montar(R.string.tk_voz_titulo))
    }

    override fun onStart() {
        super.onStart()
        preferencias.registerOnSharedPreferenceChangeListener(alCambiarAjustes)
        pintarTardanza()
    }

    override fun onStop() {
        preferencias.unregisterOnSharedPreferenceChangeListener(alCambiarAjustes)
        lectorTitans?.cerrar()
        super.onStop()
    }

    private fun voces(raiz: LinearLayout) {
        val grupo = raiz.seccion(R.string.tk_titans_titulo)
        // Una APK armada sin las voces (no van en el repositorio) lo dice en vez de quedarse en blanco.
        val guardada = ReglasVozTitans.elegida(this) ?: return grupo.fijarResumen(getString(R.string.tk_titans_sin_voces))
        grupo.descripcion(R.string.tk_titans_info)
        val opciones = RadioGroup(this)
        grupo.addView(opciones)
        val estado = texto("", 14f, getColor(R.color.tka_dorado)).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        fun rotulo(voz: VozTitans): String =
            getString(if (voz.mujer) R.string.tk_titans_mujer else R.string.tk_titans_hombre, voz.nombre)
        for (voz in VozTitans.entries) {
            val boton = RadioButton(this).apply {
                id = View.generateViewId()
                text = rotulo(voz)
                minHeight = dp(48)
                setOnClickListener {
                    ReglasVozTitans.guardar(this@VozActivity, voz)
                    grupo.fijarResumen(rotulo(voz))
                    muestraTitans(estado)
                }
            }
            opciones.addView(boton)
            if (voz == guardada) opciones.check(boton.id)
        }
        grupo.fijarResumen(rotulo(guardada))
        grupo.addView(ritmoTitans(estado))
        grupo.accion(R.string.tk_voz_muestra) { muestraTitans(estado) }
        grupo.addView(estado)
        grupo.addView(estadoCorto().also { tardanza = it })
        pintarTardanza()
        grupo.accion(R.string.tk_titans_licencias) { licencias() }
        abrirSeccion(grupo) // es lo único de la pantalla
    }

    /** 1.6.0 · «Normal» o «Rápido»: solo para las voces Titans, y se suma a la velocidad de lectura. */
    private fun ritmoTitans(estado: TextView): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(8), 0, 0)
        addView(texto(getString(R.string.tk_titans_ritmo), 14f))
        val opciones = RadioGroup(this@VozActivity).apply { orientation = RadioGroup.HORIZONTAL }
        addView(opciones)
        descripcion(R.string.tk_titans_ritmo_info)
        for (rapido in listOf(false, true)) {
            val boton = RadioButton(this@VozActivity).apply {
                id = View.generateViewId()
                setText(if (rapido) R.string.tk_titans_rapido else R.string.tk_titans_normal)
                minHeight = dp(48)
                setPadding(paddingLeft, 0, dp(20), 0)
                setOnClickListener {
                    preferencias.edit().putBoolean(VozTitans.CLAVE_RAPIDO, rapido).apply()
                    muestraTitans(estado)
                }
            }
            opciones.addView(boton)
            if (rapido == preferencias.getBoolean(VozTitans.CLAVE_RAPIDO, false)) opciones.check(boton.id)
        }
    }

    /** 1.6.0 · Cuánto tardó en empezar la última lectura (también las de «Escuchar» y «Hablar con la IA»). */
    private var tardanza: TextView? = null
    private val alCambiarAjustes = SharedPreferences.OnSharedPreferenceChangeListener { _, clave ->
        if (clave == VozTitans.CLAVE_TARDO || clave == VozTitans.CLAVE_PAUSA) pintarTardanza()
    }

    private fun pintarTardanza() {
        val ms = preferencias.getLong(VozTitans.CLAVE_TARDO, -1)
        tardanza?.apply {
            visibility = if (ms < 0) View.GONE else View.VISIBLE
            // 1.6.0 · Con la pausa entre el primer trozo y el segundo, si hubo dos.
            val pausa = preferencias.getLong(VozTitans.CLAVE_PAUSA, -1)
            text = if (pausa < 0) getString(R.string.tk_titans_tardo, ms / 1000f)
            else getString(R.string.tk_titans_tardo_pausa, ms / 1000f, pausa / 1000f)
        }
    }

    /** Lee una frase fija con la misma ruta que «Escuchar»: lo que se oye aquí es lo que se oirá. */
    private fun muestraTitans(estado: TextView) {
        lectorTitans?.cerrar()
        titans?.olvidarFallos()
        val este = LectorLocal(
            this, { !isFinishing && !CoordinadorAudio.compartido.ocupado() },
            evitarCorte = true,
            alConcluir = { ultimo -> if (!LectorLocal.termino(ultimo)) estado.text = ultimo },
            alVozTitans = { cual ->
                estado.text = when (cual) {
                    VozLectura.TITANS_PREPARANDO -> getString(R.string.tk_titans_preparando)
                    VozLectura.TITANS_FALLO -> motivoFallo()
                    else -> ""
                }
            },
        ) { }
        lectorTitans = este
        estado.text = ""
        este.abrir(getString(R.string.tk_titans_muestra_texto), Idioma.ES)
        // Sin memoria, ni se intenta: hay que decirlo.
        if (este.vozTitans == null) estado.setText(R.string.tk_titans_sin_memoria)
    }

    private fun motivoFallo() = getString(
        when (titans?.ultimoFallo) {
            FalloVoz.ESPACIO -> R.string.tk_titans_sin_espacio
            FalloVoz.MEMORIA -> R.string.tk_titans_sin_memoria
            else -> R.string.tk_titans_fallo
        },
    )

    private fun licencias() {
        val base = "neutts"
        val rutas = listOf("$base/LICENSE.txt", "$base/AVISOS.md") +
            assets.list("$base/licenses").orEmpty().sorted().map { "$base/licenses/$it" }
        val nombres = rutas.map { it.substringAfterLast('/').substringBeforeLast('.') }.toTypedArray()
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(R.string.tk_titans_licencias)
            .setItems(nombres) { _, i ->
                val contenido = try { assets.open(rutas[i]).bufferedReader().use { it.readText() } } catch (_: IOException) { return@setItems }
                AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                    .setTitle(nombres[i]).setMessage(contenido).setPositiveButton(R.string.tk_titans_cerrar, null).show()
            }
            .setNegativeButton(R.string.tk_titans_cerrar, null)
            .show()
    }
}
