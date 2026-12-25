package com.titanskeyboard.app.voz

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.RemoteException
import android.os.SystemClock
import com.titanskeyboard.keyboard.AudioVoz
import com.titanskeyboard.keyboard.CancelarNube
import com.titanskeyboard.keyboard.ReglasVozTitans
import com.titanskeyboard.keyboard.VocesTitans
import com.titanskeyboard.keyboard.VozTitans
import titans.voz.HZ_VOZ
import titans.voz.Motor
import java.io.DataInputStream
import java.io.IOException
import java.util.concurrent.Executors

/**
 * 1.6.0 · El lado del teclado de las voces Titans: enlaza con [ServicioVozTitans], le pasa cada trozo y recoge el audio.
 * Si aquel proceso muere, falla o se queda trabado, el trozo termina en null y sigue la voz del teléfono.
 * Todo en el hilo principal, menos la lectura de cada tubo.
 */
internal class ClienteVozTitans(private val app: Context) : VocesTitans {
    private class Pedido(
        val id: Long, val voz: VozTitans, val texto: String, val numero: Int, val alTerminar: (AudioVoz?) -> Unit,
    ) { var enviado = false }

    private val principal = Handler(Looper.getMainLooper())
    private val lectores by lazy { Executors.newCachedThreadPool { Thread(it, "titans-voz-tubo").apply { isDaemon = true } } }
    private val pausa = PausaPorFallos(SystemClock::elapsedRealtime)
    private val pedidos = LinkedHashMap<Long, Pedido>()
    private var enlace: Enlace? = null
    private var siguiente = SystemClock.elapsedRealtimeNanos()
    /** Última señal del otro proceso. En tiempo despierto: si el teléfono se duerme, nadie está trabado. */
    @Volatile private var avance = 0L
    @Volatile private var proceso = 0
    private var ociosaDesde = 0L
    /**
     * Sin leer nada: se suelta a los [OCIO_MS], o antes si falta memoria. Desde Android 14 el sistema casi no avisa
     * (onTrimMemory) a una app en uso, así que se pregunta cada tanto, como con el modelo propio.
     */
    private val porOcio = object : Runnable {
        override fun run() {
            if (pedidos.isNotEmpty() || enlace == null) return
            if (SystemClock.elapsedRealtime() - ociosaDesde >= OCIO_MS || ReglasVozTitans.faltaMemoria(app)) desligar()
            else principal.postDelayed(this, MIRAR_MEMORIA_MS)
        }
    }
    private val vigia = object : Runnable {
        override fun run() {
            if (pedidos.isEmpty()) return
            if (SystemClock.uptimeMillis() - avance > TRABADO_MS) return trabado()
            principal.postDelayed(this, VIGILAR_MS)
        }
    }

    private val traeVoces by lazy {
        try { app.assets.list(Motor.CARPETA).orEmpty().contains("voces.json") } catch (_: IOException) { false }
    }

    /** Por qué falló la última vez (para decirlo en Ajustes), o null. */
    val ultimoFallo: FalloVoz? get() = pausa.ultimo

    fun olvidarFallos() = pausa.olvidar()

    override fun disponibles() = traeVoces

    override fun puede() = traeVoces && !pausa.enPausa && (enlace?.buzon != null || ReglasVozTitans.hayMemoria(app))

    override fun partir(texto: String) = titans.voz.trozosParaLeer(texto)

    override fun acelerar(audio: AudioVoz, velocidad: Float) =
        AudioVoz(TramasVoz.bytes(titans.voz.acelerar(TramasVoz.muestras(audio.pcm), velocidad)), audio.frecuencia, audio.canales)

    override fun pedir(voz: VozTitans, texto: String, numero: Int, alTerminar: (AudioVoz?) -> Unit): CancelarNube {
        val pedido = Pedido(siguiente++, voz, texto, numero, alTerminar)
        principal.removeCallbacks(porOcio)
        if (pedidos.isEmpty()) {
            avance = SystemClock.uptimeMillis()
            principal.removeCallbacks(vigia)
            principal.postDelayed(vigia, VIGILAR_MS)
        }
        pedidos[pedido.id] = pedido
        val e = enlace ?: enlazar()
        if (e == null) principal.post { terminar(pedido.id, null, FalloVoz.MOTOR) } else e.buzon?.let { enviar(it, pedido) }
        return CancelarNube { cancelar(pedido) }
    }

    override fun soltar() {
        principal.removeCallbacks(porOcio)
        desligar()
    }

    /** Falta memoria: solo si no está leyendo (soltarlo a media frase no ayudaría). */
    fun soltarSiLibre() { if (pedidos.isEmpty()) soltar() }

    private fun enviar(buzon: Messenger, pedido: Pedido) {
        val tubo = try { ParcelFileDescriptor.createPipe() } catch (_: IOException) {
            principal.post { terminar(pedido.id, null, FalloVoz.MOTOR) }
            return
        }
        pedido.enviado = true
        val entra = tubo[0]
        try {
            buzon.send(Message.obtain(null, ServicioVozTitans.DECIR).apply {
                data = Bundle().apply {
                    putLong(ServicioVozTitans.ID, pedido.id)
                    putString(ServicioVozTitans.VOZ, pedido.voz.id)
                    putString(ServicioVozTitans.TEXTO, pedido.texto)
                    putInt(ServicioVozTitans.NUMERO, pedido.numero)
                    putParcelable(ServicioVozTitans.TUBO, tubo[1])
                }
            })
        } catch (_: RemoteException) {
            // El tubo se cierra abajo y el lector lo verá vacío: cuenta como fallo.
        } finally {
            // La copia que viajó es otra. Con esta abierta no se notaría si el proceso muere.
            try { tubo[1].close() } catch (_: IOException) { }
        }
        lectores.execute {
            val r = try {
                DataInputStream(ParcelFileDescriptor.AutoCloseInputStream(entra).buffered(64 * 1024)).use { d ->
                    TramasVoz.leer(d, { proceso = it }, { avance = SystemClock.uptimeMillis() })
                }
            } catch (_: IOException) {
                TramasVoz.Resultado.Fallo(FalloVoz.MOTOR)
            } catch (_: OutOfMemoryError) {
                TramasVoz.Resultado.Fallo(FalloVoz.MEMORIA)
            }
            principal.post {
                when (r) {
                    is TramasVoz.Resultado.Audio -> terminar(pedido.id, AudioVoz(r.pcm, HZ_VOZ, 1, r.creadoMs), null)
                    is TramasVoz.Resultado.Fallo -> terminar(pedido.id, null, r.motivo)
                }
            }
        }
    }

    private fun terminar(id: Long, audio: AudioVoz?, fallo: FalloVoz?) {
        val pedido = pedidos.remove(id) ?: return // cancelado
        if (fallo == null) pausa.bien() else pausa.fallo(fallo)
        if (pedidos.isEmpty()) ocio()
        pedido.alTerminar(audio)
    }

    private fun cancelar(pedido: Pedido) {
        if (pedidos.remove(pedido.id) == null) return
        if (pedido.enviado) try {
            enlace?.buzon?.send(Message.obtain(null, ServicioVozTitans.CANCELAR).apply {
                data = Bundle().apply { putLong(ServicioVozTitans.ID, pedido.id) }
            })
        } catch (_: RemoteException) { }
        if (pedidos.isEmpty()) ocio()
    }

    private fun ocio() {
        principal.removeCallbacks(vigia)
        principal.removeCallbacks(porOcio)
        ociosaDesde = SystemClock.elapsedRealtime()
        principal.postDelayed(porOcio, MIRAR_MEMORIA_MS)
    }

    private fun trabado() {
        val cual = proceso
        proceso = 0
        desligar()
        // Mismo dueño: Android deja cerrarlo. Al cerrarse, sus tubos se acaban solos.
        if (cual != 0 && cual != Process.myPid()) Process.killProcess(cual)
        pedidos.keys.toList().forEach { terminar(it, null, FalloVoz.MOTOR) }
    }

    private fun enlazar(): Enlace? {
        val nuevo = Enlace()
        enlace = nuevo
        val bien = try {
            app.bindService(Intent(app, ServicioVozTitans::class.java), nuevo, Context.BIND_AUTO_CREATE)
        } catch (_: RuntimeException) {
            false
        }
        if (!bien) desligar()
        return enlace
    }

    private fun desligar() {
        val e = enlace ?: return
        enlace = null
        try { app.unbindService(e) } catch (_: IllegalArgumentException) { }
    }

    private inner class Enlace : ServiceConnection {
        var buzon: Messenger? = null

        override fun onServiceConnected(nombre: ComponentName?, binder: IBinder) {
            if (enlace !== this) return
            val b = Messenger(binder)
            buzon = b
            avance = SystemClock.uptimeMillis()
            pedidos.values.filter { !it.enviado }.forEach { enviar(b, it) }
        }

        override fun onServiceDisconnected(nombre: ComponentName?) = caido()
        override fun onBindingDied(nombre: ComponentName?) = caido()
        override fun onNullBinding(nombre: ComponentName?) = caido()

        /** Murió: no se deja que Android lo levante solo. Lo enviado termina al cerrarse su tubo; lo demás, ya. */
        private fun caido() {
            if (enlace !== this) return
            proceso = 0
            desligar()
            pedidos.values.filter { !it.enviado }.map { it.id }.forEach { terminar(it, null, FalloVoz.MOTOR) }
        }
    }

    private companion object {
        /** Sin leer nada, el modelo se suelta. 1.6.0: 10 minutos (antes 3), para no volver a abrirlo entre mensaje y mensaje. */
        const val OCIO_MS = 10 * 60_000L
        const val MIRAR_MEMORIA_MS = 20_000L
        /** Sin una sola señal del otro proceso (manda una por segundo; abrir el modelo no manda). */
        const val TRABADO_MS = 25_000L
        const val VIGILAR_MS = 3_000L
    }
}
