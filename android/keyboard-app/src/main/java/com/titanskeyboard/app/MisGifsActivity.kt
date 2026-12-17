package com.titanskeyboard.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import com.titanskeyboard.keyboard.AjustesBarra
import com.titanskeyboard.keyboard.AlmacenGifs
import com.titanskeyboard.keyboard.AvisoGifs
import com.titanskeyboard.keyboard.AvisosGifs
import com.titanskeyboard.keyboard.ImportacionGifs
import com.titanskeyboard.keyboard.ReglasGifs
import com.titanskeyboard.keyboard.ResultadoGif
import com.titanskeyboard.keyboard.ResumenGifs
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * v0.2.9 · Pantalla pequeña y visible «Guardando en Mis GIFs…» con «Cancelar» (también «Atrás»). La copia
 * corre aparte ([ImportarGifs]) y no depende de esta instancia; la actividad no se rehace al girar o plegar
 * un plegable (configChanges en el manifiesto) y, si Android la restaura de todos modos, se cierra sola.
 * Se queda abierta mientras copia: así el permiso de lectura que dio la otra app sigue vivo.
 */
abstract class GuardarGifBase : Activity() {
    private var tarea: ImportarGifs.Tarea? = null
    private lateinit var mensaje: TextView

    protected fun montar(texto: Int) {
        setFinishOnTouchOutside(false)
        val dp = resources.displayMetrics.density
        fun px(valor: Int) = (valor * dp + .5f).toInt()
        val columna = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(24), px(20), px(24), px(12))
            minimumWidth = px(280)
        }
        val fila = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        fila.addView(ProgressBar(this).apply { isIndeterminate = true }, LinearLayout.LayoutParams(px(32), px(32)))
        mensaje = TextView(this).apply {
            setText(texto)
            textSize = 16f
            setTextColor(getColor(R.color.tka_texto))
            setPadding(px(16), 0, 0, 0)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        fila.addView(mensaje, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        columna.addView(fila)
        columna.addView(Button(this).apply {
            setText(R.string.tkg_cancelar)
            isAllCaps = false
            setTextColor(getColor(R.color.tka_dorado))
            background = null
            minHeight = px(48)
            setOnClickListener { cancelar() }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.END
            topMargin = px(8)
        })
        setContentView(columna)
    }

    /** Empieza a copiar; al terminar (bien, cancelado o agotado) avisa y cierra esta pantalla si sigue viva. */
    protected fun guardar(uris: List<Uri>) {
        val app = applicationContext
        val privado = AjustesBarra.privado(app.getSharedPreferences("titans_keyboard", MODE_PRIVATE))
        if (uris.isEmpty() || privado) {
            Toast.makeText(app, if (privado) R.string.tkg_privado else R.string.tkg_nada, Toast.LENGTH_LONG).show()
            finish()
            return
        }
        mensaje.setText(R.string.tkg_guardando)
        tarea = ImportarGifs.iniciar(app, uris) { if (!isDestroyed && !isFinishing) finish() }
    }

    private fun cancelar() {
        val actual = tarea
        if (actual == null) finish() else ImportarGifs.cancelar(applicationContext, actual)
    }

    @Deprecated("Activity de la plataforma, sin AndroidX.")
    override fun onBackPressed() = cancelar()

    override fun onDestroy() {
        // Si Android cierra la pantalla, la copia no sigue sola: se cancela y se avisa.
        tarea?.let { actual ->
            actual.alTerminar = null
            if (!actual.terminada) ImportarGifs.cancelar(applicationContext, actual)
        }
        tarea = null
        super.onDestroy()
    }
}

/**
 * v0.2.9 · «Mis GIFs (Titans)» en el menú Compartir de Android: WhatsApp, Messenger, Mensajes, la Galería o
 * Archivos le pasan el GIF (o el video mp4 corto en que WhatsApp lo convierte) y aquí se copia a la carpeta
 * privada de la app. No baja nada de Internet, no sigue enlaces y solo lee direcciones content:// de otra app.
 */
class CompartirGifActivity : GuardarGifBase() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Restaurada por Android (la copia anterior ya avisó o se canceló en onDestroy): se cierra.
        if (savedInstanceState != null) {
            finish()
            return
        }
        montar(R.string.tkg_guardando)
        guardar(ImportarGifs.desdeCompartir(this, intent))
    }
}

/**
 * v0.2.9 · Botón «Agregar GIF» del teclado y de Ajustes: abre el selector de archivos del sistema (sin pedir
 * permisos de almacenamiento) y guarda lo escogido, uno o varios, con la misma pantalla «Guardando…».
 */
class AgregarGifActivity : GuardarGifBase() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        montar(R.string.tkg_abriendo_selector)
        // Restaurada por Android: el resultado del selector llega a esta instancia; no se vuelve a abrir.
        if (savedInstanceState != null) return
        val escoger = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/gif", "image/webp", "video/mp4"))
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        try {
            @Suppress("DEPRECATION") // Activity de la plataforma, sin AndroidX.
            startActivityForResult(escoger, ESCOGER)
        } catch (_: android.content.ActivityNotFoundException) {
            Toast.makeText(applicationContext, R.string.tkg_sin_selector, Toast.LENGTH_LONG).show()
            finish()
        }
    }

    @Deprecated("Activity de la plataforma, sin AndroidX.")
    override fun onActivityResult(codigo: Int, resultado: Int, datos: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(codigo, resultado, datos)
        if (codigo != ESCOGER) return
        if (resultado != RESULT_OK || datos == null) {
            finish()
            return
        }
        val uris = buildList {
            datos.data?.let(::add)
            val clip = datos.clipData
            if (clip != null) for (i in 0 until clip.itemCount) clip.getItemAt(i).uri?.let(::add)
        }
        guardar(ImportarGifs.filtrar(this, uris))
    }

    private companion object { const val ESCOGER = 7 }
}

internal object ImportarGifs {
    /** Tope de tiempo de una importación (todas las copias de una vez). */
    const val TOPE_MS = 20_000L
    private val hilos = Executors.newCachedThreadPool()
    private val reloj = Executors.newSingleThreadScheduledExecutor()

    class Tarea internal constructor(val importacion: ImportacionGifs) {
        private val avisada = AtomicBoolean(false)
        @Volatile var alTerminar: (() -> Unit)? = null
        @Volatile internal var vigilante: ScheduledFuture<*>? = null
        val terminada get() = avisada.get()
        internal fun marcar() = avisada.compareAndSet(false, true)
    }

    /** Lo compartido: EXTRA_STREAM (uno o varios) y el ClipData, ya filtrado (ver [filtrar]). */
    fun desdeCompartir(contexto: Context, intent: Intent?): List<Uri> {
        intent ?: return emptyList()
        if (intent.action != Intent.ACTION_SEND && intent.action != Intent.ACTION_SEND_MULTIPLE) return emptyList()
        val uris = ArrayList<Uri>()
        val nuevo = android.os.Build.VERSION.SDK_INT >= 33
        if (intent.action == Intent.ACTION_SEND) {
            @Suppress("DEPRECATION")
            val uno = if (nuevo) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            else intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
            uno?.let(uris::add)
        } else {
            @Suppress("DEPRECATION")
            val varios = if (nuevo) intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
            else intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
            varios?.let(uris::addAll)
        }
        intent.clipData?.let { clip -> for (i in 0 until clip.itemCount) clip.getItemAt(i).uri?.let(uris::add) }
        return filtrar(contexto, uris)
    }

    /** Solo content:// de otra app (nunca file://, nunca un proveedor de Titans Keyboard), sin repetir, con tope. */
    fun filtrar(contexto: Context, uris: List<Uri>): List<Uri> =
        ReglasGifs.filtrarOrigenes(uris, { it.scheme to it.authority }, contexto.packageName) { autoridad ->
            contexto.packageManager.resolveContentProvider(autoridad, 0)?.packageName
        }

    fun iniciar(app: Context, uris: List<Uri>, alTerminar: () -> Unit): Tarea {
        val resolver = app.contentResolver
        val importacion = ImportacionGifs(AlmacenGifs.de(app), uris.map { uri -> { resolver.openInputStream(uri) } })
        val tarea = Tarea(importacion).also { it.alTerminar = alTerminar }
        tarea.vigilante = reloj.schedule({
            importacion.detener(ImportacionGifs.Fin.AGOTADA)
            avisar(app, tarea, app.getString(R.string.tkg_agotado))
        }, TOPE_MS, TimeUnit.MILLISECONDS)
        hilos.execute {
            val resumen = importacion.ejecutar()
            avisar(app, tarea, mensaje(app, resumen, importacion.fin))
        }
        return tarea
    }

    fun cancelar(app: Context, tarea: Tarea) {
        tarea.importacion.detener(ImportacionGifs.Fin.CANCELADA)
        avisar(app, tarea, app.getString(R.string.tkg_cancelado))
    }

    /** Un solo aviso por tarea (lo que llegue primero: fin, cancelar o tiempo agotado). */
    private fun avisar(app: Context, tarea: Tarea, texto: String) {
        app.mainExecutor.execute {
            if (!tarea.marcar()) return@execute
            tarea.vigilante?.cancel(false)
            Toast.makeText(app, texto, Toast.LENGTH_LONG).show()
            tarea.alTerminar?.invoke()
            tarea.alTerminar = null
        }
    }

    private fun mensaje(contexto: Context, resumen: ResumenGifs, fin: ImportacionGifs.Fin): String {
        val motivo = resumen.motivo?.let { contexto.getString(motivo(it)) }
        return when (AvisosGifs.de(resumen, fin)) {
            AvisoGifs.GUARDADO_UNO -> contexto.getString(R.string.tkg_guardado)
            AvisoGifs.GUARDADOS -> contexto.getString(R.string.tkg_guardados, resumen.guardados)
            AvisoGifs.YA_ESTABA -> contexto.getString(R.string.tkg_ya_estaba)
            AvisoGifs.NO_GUARDADO -> contexto.getString(R.string.tkg_no_guardado, motivo)
            AvisoGifs.MIXTO -> contexto.getString(R.string.tkg_mixto, resumen.guardados, resumen.fallidos, motivo)
            AvisoGifs.CANCELADO -> contexto.getString(R.string.tkg_cancelado)
            AvisoGifs.AGOTADO -> contexto.getString(R.string.tkg_agotado)
            AvisoGifs.NADA -> contexto.getString(R.string.tkg_nada)
        }
    }

    private fun motivo(resultado: ResultadoGif): Int = when (resultado) {
        ResultadoGif.MUY_GRANDE -> R.string.tkg_motivo_grande
        ResultadoGif.NO_ES_GIF -> R.string.tkg_motivo_tipo
        ResultadoGif.LLENO -> R.string.tkg_motivo_lleno
        ResultadoGif.PRIVADO -> R.string.tkg_privado
        ResultadoGif.CANCELADO -> R.string.tkg_motivo_cancelado
        else -> R.string.tkg_motivo_leer
    }
}
