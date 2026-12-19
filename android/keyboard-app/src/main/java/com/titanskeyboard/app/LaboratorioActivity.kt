package com.titanskeyboard.app

import android.Manifest
import android.app.AlertDialog
import android.app.KeyguardManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.system.Os
import android.system.OsConstants
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.titanskeyboard.core.audio.CoordinadorAudio
import com.titanskeyboard.keyboard.CapturasPantalla
import com.titanskeyboard.keyboard.MotorLocal
import java.util.concurrent.Executors
import org.json.JSONArray
import org.json.JSONObject

/** Una versión por combinación de muestra, referencia y ejecución. Solo se usa en el hilo de UI. */
internal class RegistroComparacion {
    private val mediciones = mutableListOf<MedicionVoz>()
    private val errores = mutableListOf<MotorLocal>()
    val resultados: List<MedicionVoz> get() = mediciones
    val fallos: List<MotorLocal> get() = errores
    val tieneDatos get() = mediciones.isNotEmpty() || errores.isNotEmpty()
    var version = 0L
        private set

    fun invalidar() {
        version++
        mediciones.clear()
        errores.clear()
    }

    fun recibir(turno: Long, motor: MotorLocal, datos: MedicionVoz?): Boolean {
        if (turno != version) return false
        if (datos == null) errores += motor else mediciones += datos
        return true
    }

    fun puedeExportar(turno: Long?) = turno == version && tieneDatos
}

/** Una sesión en primer plano. Ni la muestra ni la referencia entran en el estado de la actividad. */
class LaboratorioActivity : PantallaTeclado() {
    private val trabajo = Executors.newSingleThreadExecutor()
    private val app get() = application as MotoresAplicacion
    private val bloqueo by lazy { getSystemService(KeyguardManager::class.java) }
    private val controles = mutableListOf<View>()
    private val motores = linkedMapOf<MotorLocal, CheckBox>()
    private val registro = RegistroComparacion()
    private var exportacion: Long? = null
    private val pagina by lazy { Os.sysconf(OsConstants._SC_PAGESIZE) }
    private var muestra = ShortArray(0)
    private var ocupado = false
    private var cancelable = false
    private var grabando = false
    @Volatile private var terminar = false
    @Volatile private var cancelado = false
    @Volatile private var destruido = false

    private lateinit var estado: TextView
    private lateinit var duracion: TextView
    private lateinit var modelo: TextView
    private lateinit var referencia: EditText
    private lateinit var ingles: CheckBox
    private lateinit var grabar: Button
    private lateinit var lanzar: Button
    private lateinit var cancelar: Button
    private lateinit var exportar: Button
    private lateinit var descargar: Button
    private lateinit var importar: Button
    private lateinit var eliminar: Button
    private lateinit var informe: LinearLayout
    private lateinit var zonaMuestra: LinearLayout
    private lateinit var zonaMotores: LinearLayout
    private lateinit var zonaModelos: LinearLayout
    private lateinit var banda: LinearLayout
    private lateinit var zonaResultados: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CapturasPantalla.aplicar(window, this)
        val columna = montar(R.string.tka_laboratorio)
        columna.descripcion(R.string.lab_comparar_info)
        zonaMuestra = columna.seccion(R.string.lab_muestra).apply {
            duracion = texto("").also { addView(it) }
            grabar = accion(R.string.lab_grabar, true) {
                when {
                    grabando -> {
                        terminar = true
                        actualizar()
                    }
                    microfonoPermitido() -> iniciarGrabacion()
                    else -> requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), MICRO)
                }
            }
            controles += accion(R.string.lab_abrir) { documento(WAV) }
            referencia = EditText(this@LaboratorioActivity).apply {
                setHint(R.string.lab_referencia)
                minHeight = dp(56)
                setTextColor(getColor(R.color.tka_texto))
                setHintTextColor(getColor(R.color.tka_secundario))
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
                isSaveEnabled = false
                filters = arrayOf(InputFilter.LengthFilter(2000))
            }
            addView(referencia)
            controles += referencia
            controles += accion(R.string.lab_vaciar) {
                reemplazar(ShortArray(0))
                estado.text = ""
                actualizar()
            }
        }
        zonaMotores = columna.seccion(R.string.lab_motores).apply {
            addView(texto(getString(R.string.lab_pagina, pagina / 1024)))
            if (pagina > 4096) descripcion(R.string.lab_vosk_compatibilidad)
            motores[MotorLocal.VOSK] = opcion(R.string.lab_vosk, pagina <= 4096)
            motores[MotorLocal.WHISPER] = opcion(R.string.lab_whisper, true)
            motores[MotorLocal.CANARY] = opcion(R.string.lab_canary, true)
            motores[MotorLocal.NEMOTRON] = opcion(R.string.lab_nemotron, false)
            ingles = opcion(R.string.lab_idioma, false)
            descripcion(R.string.lab_detalle)
            lanzar = accion(R.string.lab_ejecutar, true) { comparar() }
        }
        banda = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            cancelar = accion(R.string.lab_cancelar) { cancelarTrabajo() }
            estado = texto("").apply {
                accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
                setPadding(0, dp(10), 0, 0)
            }
            addView(estado)
        }
        zonaMotores.addView(banda)
        zonaResultados = columna.seccion(R.string.lab_resultados).apply {
            descripcion(R.string.lab_medicion_info)
            informe = LinearLayout(this@LaboratorioActivity).apply { orientation = LinearLayout.VERTICAL }
            addView(informe)
            exportar = accion(R.string.lab_exportar) {
                exportacion = registro.version
                documento(JSON)
            }
        }
        zonaModelos = columna.seccion(R.string.lab_modelos).apply {
            descripcion(R.string.lab_modelos_info)
            modelo = texto("").also { addView(it) }
            descargar = accion(R.string.lab_descargar) {
                abrirAndroid(Intent(Intent.ACTION_VIEW, Uri.parse(ModeloNemotron.URL)))
            }
            importar = accion(R.string.lab_importar) { documento(MODELO) }
            eliminar = accion(R.string.lab_eliminar) {
                AlertDialog.Builder(this@LaboratorioActivity)
                    .setMessage(R.string.lab_confirmar)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.lab_eliminar) { _, _ ->
                        ejecutar(R.string.lab_error_eliminar, R.string.lab_eliminado, admiteCancelacion = false) {
                            app.retirarNemotron()
                        }
                    }.show()
            }
            controles.addAll(listOf(descargar, importar, eliminar))
        }
        referencia.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                val habiaDatos = registro.tieneDatos
                invalidarResultados()
                if (habiaDatos && !ocupado) {
                    estado.setText(R.string.lab_referencia_editada)
                    actualizar()
                }
            }
        })
        actualizar()
    }

    private fun LinearLayout.opcion(etiqueta: Int, marcada: Boolean): CheckBox =
        CheckBox(this@LaboratorioActivity).apply {
            setText(etiqueta)
            setTextColor(getColor(R.color.tka_texto))
            textSize = 16f
            minHeight = dp(48)
            isChecked = marcada
            setOnCheckedChangeListener { _, _ -> actualizar() }
            controles += this
            this@opcion.addView(this)
        }

    private fun actualizar() {
        val instalado = ModeloNemotron.instalado(this)
        modelo.setText(if (instalado) R.string.lab_instalado else R.string.lab_descarga_info)
        motores.getValue(MotorLocal.NEMOTRON).visibility = if (instalado) View.VISIBLE else View.GONE
        eliminar.visibility = if (instalado) View.VISIBLE else View.GONE
        descargar.visibility = if (instalado) View.GONE else View.VISIBLE
        importar.visibility = descargar.visibility
        controles.forEach { it.isEnabled = !ocupado }
        grabar.setText(if (grabando) R.string.lab_detener else R.string.lab_grabar)
        grabar.isEnabled = !ocupado || grabando && !terminar && !cancelado
        cancelar.visibility = if (ocupado && cancelable) View.VISIBLE else View.GONE
        cancelar.isEnabled = !cancelado
        lanzar.isEnabled = !ocupado && muestra.isNotEmpty() && seleccion().isNotEmpty()
        exportar.isEnabled = !ocupado && registro.tieneDatos
        listOf(grabar, lanzar, exportar).forEach { it.alpha = if (it.isEnabled) 1f else .5f }
        duracion.text = if (muestra.isEmpty()) getString(R.string.lab_sin_muestra)
            else getString(R.string.lab_lista, muestra.size.toDouble() / FRECUENCIA_LAB)
    }

    private fun seleccion() = motores.filterValues { it.visibility == View.VISIBLE && it.isChecked }.keys.toList()

    private fun reemplazar(audio: ShortArray) {
        // Es válido preparar la referencia antes de grabar la primera muestra.
        val limpiarReferencia = muestra.isNotEmpty() || audio.isEmpty()
        muestra.fill(0)
        muestra = audio
        invalidarResultados()
        if (limpiarReferencia) referencia.text.clear()
    }

    private fun invalidarResultados() {
        registro.invalidar()
        exportacion = null
        informe.removeAllViews()
    }

    private fun recibir(audio: ShortArray) {
        mainExecutor.execute {
            if (!destruido && !cancelado) reemplazar(audio) else audio.fill(0)
        }
    }

    private fun notificar(accion: () -> Unit) {
        mainExecutor.execute {
            if (!destruido && !cancelado) accion()
        }
    }

    private fun vigente() = !cancelado && !destruido && !bloqueo.isDeviceLocked

    private fun ejecutar(
        error: Int, exito: Int? = null, grabacion: Boolean = false,
        admiteCancelacion: Boolean = true, tarea: () -> Unit,
    ) {
        if (ocupado || destruido) return
        ocupado = true
        cancelable = admiteCancelacion
        grabando = grabacion
        cancelado = false
        terminar = false
        val zona = when (error) {
            R.string.lab_error_wav, R.string.lab_error_audio -> zonaMuestra
            R.string.lab_error_modelo, R.string.lab_error_eliminar -> zonaModelos
            else -> zonaMotores
        }
        (banda.parent as? LinearLayout)?.removeView(banda)
        zona.addView(banda, if (grabacion) zona.indexOfChild(grabar) + 1 else zona.childCount)
        // 1.2.0: las secciones vienen plegadas; la que está trabajando se abre para que se vea el progreso.
        abrirSeccion(zona)
        estado.setText(R.string.lab_operacion)
        banda.post {
            banda.requestRectangleOnScreen(android.graphics.Rect(0, 0, banda.width, banda.height))
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        actualizar()
        trabajo.execute {
            var mensaje = exito
            try {
                check(vigente())
                tarea()
            } catch (_: Exception) {
                mensaje = error
            } catch (_: LinkageError) {
                mensaje = error
            } finally {
                mainExecutor.execute {
                    if (!destruido) {
                        ocupado = false
                        grabando = false
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        estado.text = if (cancelado) getString(R.string.lab_cancelado)
                            else mensaje?.let { getString(it) }.orEmpty()
                        actualizar()
                    }
                }
            }
        }
    }

    private fun cancelarTrabajo() {
        if (!ocupado || !cancelable) return
        cancelado = true
        estado.setText(R.string.lab_cancelando)
        actualizar()
    }

    private fun conAudio(accion: (CoordinadorAudio.Turno) -> Unit) {
        val turno = checkNotNull(CoordinadorAudio.compartido.reservar(CoordinadorAudio.Uso.TECLADO))
        turno.use {
            check(turno.tomar() && vigente())
            accion(turno)
        }
    }

    private fun iniciarGrabacion() {
        ejecutar(R.string.lab_error_audio, grabacion = true) {
            conAudio { turno ->
                val audio = grabarMuestra(app, { terminar || !vigente() || !turno.puedeContinuar() }) { segundos ->
                    notificar { estado.text = getString(R.string.lab_grabando, segundos) }
                }
                if (!vigente() || !turno.puedeContinuar()) {
                    audio.fill(0)
                    error("Grabación interrumpida")
                }
                recibir(audio)
            }
        }
    }

    private fun comparar() {
        val elegidos = seleccion()
        val frase = referencia.text.toString()
        val idioma = if (ingles.isChecked) "en" else "es"
        val pcm = muestra.copyOf()
        invalidarResultados()
        val turnoInforme = registro.version
        ejecutar(R.string.lab_error_comparar, R.string.lab_fin) {
            try {
                conAudio { turno ->
                    val activo = { vigente() && turno.puedeContinuar() }
                    for ((indice, motor) in elegidos.withIndex()) {
                        check(activo())
                        notificar {
                            estado.text = getString(R.string.lab_midiendo, indice + 1, elegidos.size, motores.getValue(motor).text)
                        }
                        val datos = try {
                            medirVoz(app, motor, idioma, pcm, frase, activo)
                        } catch (_: Exception) {
                            null
                        } catch (_: LinkageError) {
                            null
                        }
                        check(activo())
                        notificar {
                            if (registro.recibir(turnoInforme, motor, datos)) mostrar(motor, datos)
                        }
                    }
                }
            } finally {
                pcm.fill(0)
            }
        }
    }

    private fun mostrar(motor: MotorLocal, datos: MedicionVoz?) {
        abrirSeccion(zonaResultados)
        val titulo = motores.getValue(motor).text
        val etiqueta = if (datos != null && (motor == MotorLocal.WHISPER || motor == MotorLocal.CANARY)) {
            getString(R.string.lab_motor_idioma, titulo, datos.idioma.uppercase())
        } else titulo
        informe.addView(texto(etiqueta, 16f, getColor(R.color.tka_dorado), true).apply {
            setPadding(0, dp(14), 0, dp(4))
        })
        if (datos == null) {
            informe.textoFijo(R.string.lab_fallo_motor)
            return
        }
        informe.addView(texto(datos.transcripcion.ifBlank { getString(R.string.lab_resultado_vacio) },
            16f, getColor(R.color.tka_texto)))
        fun tiempo(ms: Long?, alFinal: Boolean = false) = if (ms == null) getString(R.string.lab_sin_dato)
            else getString(if (alFinal) R.string.lab_al_final else R.string.lab_ms, ms)
        informe.addView(texto(getString(
            R.string.lab_latencia, tiempo(datos.primerParcialMs),
            tiempo(datos.primerConfirmadoMs, datos.confirmacionAlCerrar == true), datos.cargaMs,
            datos.cierreMs, datos.cpuMs, datos.pssKiB / 1024.0,
        )))
        datos.wer?.let { informe.addView(texto(getString(R.string.lab_wer, 100 * it))) }
    }

    private fun documento(tipo: Int) {
        val intent = if (tipo == JSON) Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            type = "application/json"
            putExtra(Intent.EXTRA_TITLE, "titans-voz-" + System.currentTimeMillis() + ".json")
        } else Intent(Intent.ACTION_OPEN_DOCUMENT).apply { type = "*/*" }
        try {
            startActivityForResult(intent.addCategory(Intent.CATEGORY_OPENABLE), tipo)
        } catch (_: ActivityNotFoundException) {
            estado.setText(R.string.tka_ajuste_no_disponible)
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val solicitud = exportacion
        if (requestCode == JSON) exportacion = null
        if (resultCode != RESULT_OK || ocupado) return
        val uri = data?.data?.takeIf { it.scheme == "content" } ?: return
        when (requestCode) {
            WAV -> ejecutar(R.string.lab_error_wav) {
                recibir(checkNotNull(contentResolver.openInputStream(uri)).use(::leerWavLaboratorio))
            }
            MODELO -> ejecutar(R.string.lab_error_modelo) {
                checkNotNull(contentResolver.openInputStream(uri)).use { entrada ->
                    ModeloNemotron.importar(app, entrada) { porcentaje ->
                        check(vigente())
                        notificar { estado.text = getString(R.string.lab_progreso, porcentaje) }
                    }
                }
            }
            JSON -> {
                if (!registro.puedeExportar(solicitud)) {
                    estado.setText(R.string.lab_error_exportar)
                    return
                }
                val documento = JSONObject().apply {
                    put("esquema", "titans-voz/1")
                    put("version", packageManager.getPackageInfo(packageName, 0).versionName)
                    put("pagina_bytes", pagina)
                    put("api_android", android.os.Build.VERSION.SDK_INT)
                    put("frecuencia_hz", FRECUENCIA_LAB)
                    put("latencia_observada_por_app", true)
                    put("bloque_audio_ms", 100)
                    put("duracion_ms", muestra.size * 1000L / FRECUENCIA_LAB)
                    put("resultados", JSONArray(registro.resultados.map { it.metricas() }))
                    put("motores_fallidos", JSONArray(registro.fallos.map { it.name }))
                }.toString(2)
                ejecutar(R.string.lab_error_exportar, R.string.lab_guardado, admiteCancelacion = false) {
                    checkNotNull(contentResolver.openOutputStream(uri, "wt")).use {
                        it.write(documento.toByteArray())
                    }
                }
            }
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == MICRO) {
            if (microfonoPermitido()) iniciarGrabacion() else estado.setText(R.string.lab_error_audio)
        }
    }

    override fun onResume() {
        super.onResume()
        CapturasPantalla.aplicar(window, this)
    }

    override fun onPause() {
        cancelarTrabajo()
        super.onPause()
    }

    override fun onDestroy() {
        destruido = true
        if (cancelable) trabajo.shutdownNow() else trabajo.shutdown()
        muestra.fill(0)
        registro.invalidar()
        super.onDestroy()
    }

    private companion object {
        const val WAV = 31
        const val MODELO = 32
        const val JSON = 33
        const val MICRO = 34
    }
}
