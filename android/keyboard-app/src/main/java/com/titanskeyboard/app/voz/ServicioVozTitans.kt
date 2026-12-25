package com.titanskeyboard.app.voz

import android.app.Service
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.SystemClock
import com.titanskeyboard.keyboard.ReglasVozTitans
import titans.voz.Motor
import titans.voz.SinEspacio
import java.io.BufferedOutputStream
import java.io.DataOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * 1.6.0 · Las voces Titans, en su propio proceso («:voz»): si el modelo falla o el teléfono se queda sin memoria, se cierra
 * esto y no el teclado. No exportado. Recibe el texto en memoria, devuelve el audio por un tubo y no guarda ni registra
 * nada. No usa la red.
 */
class ServicioVozTitans : Service() {
    private val buzon = Messenger(Handler(Looper.getMainLooper()) { recibir(it); true })

    override fun onBind(intent: Intent?): IBinder = buzon.binder

    private fun recibir(mensaje: Message) {
        val datos = mensaje.data ?: return
        val id = datos.getLong(ID)
        when (mensaje.what) {
            CANCELAR -> Taller.cancelar(id)
            DECIR -> {
                @Suppress("DEPRECATION") val tubo = datos.getParcelable<ParcelFileDescriptor>(TUBO) ?: return
                val texto = datos.getString(TEXTO)
                val voz = datos.getString(VOZ)
                if (texto.isNullOrEmpty() || voz == null) return tubo.close()
                Taller.decir(applicationContext, id, texto, voz, datos.getInt(NUMERO), tubo)
            }
        }
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW || level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
            level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND
        ) Taller.soltar(siLibre = true)
    }

    /** El teclado ya no la necesita (unos minutos sin leer, o empezó un dictado). */
    override fun onDestroy() {
        Taller.soltar(siLibre = false)
        super.onDestroy()
    }

    /** El motor y su único hilo. Es del proceso, no del servicio: aunque el servicio se rehaga, nunca hay dos. */
    private object Taller {
        private val hilo = Executors.newSingleThreadExecutor { Thread(it, "titans-voz").apply { isDaemon = true } }
        private val cancelados: MutableSet<Long> = ConcurrentHashMap.newKeySet()
        private val enCola: MutableSet<Long> = ConcurrentHashMap.newKeySet()
        private val esperando = AtomicInteger()
        private var motor: Motor? = null // solo en [hilo]

        fun cancelar(id: Long) { if (id in enCola) cancelados += id }

        fun soltar(siLibre: Boolean) {
            if (siLibre && esperando.get() > 0) return
            if (!siLibre) cancelados += enCola
            hilo.execute { if (!siLibre || esperando.get() == 0) motor?.cerrar() }
        }

        fun decir(contexto: Context, id: Long, texto: String, voz: String, numero: Int, tubo: ParcelFileDescriptor) {
            enCola += id
            esperando.incrementAndGet()
            hilo.execute {
                try {
                    crear(contexto, id, texto, voz, numero, tubo)
                } finally {
                    esperando.decrementAndGet()
                    enCola -= id
                    cancelados -= id
                }
            }
        }

        private fun crear(contexto: Context, id: Long, texto: String, voz: String, numero: Int, tubo: ParcelFileDescriptor) {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY)
            try {
                DataOutputStream(BufferedOutputStream(ParcelFileDescriptor.AutoCloseOutputStream(tubo), 64 * 1024)).use { sale ->
                    if (id in cancelados) return
                    sale.writeInt(Process.myPid())
                    sale.flush()
                    var ultimo = SystemClock.elapsedRealtime()
                    var roto = false
                    // Cada segundo, «sigo trabajando»: así el teclado distingue un teléfono lento de uno trabado.
                    val sigue = {
                        val ahora = SystemClock.elapsedRealtime()
                        if (ahora - ultimo >= LATIDO_MS) {
                            ultimo = ahora
                            try { sale.writeInt(0); sale.flush() } catch (_: IOException) { roto = true }
                        }
                        !roto && id !in cancelados
                    }
                    val fallo = try {
                        val m = motor ?: Motor(contexto).also { motor = it }
                        if (!m.abierto && !ReglasVozTitans.hayMemoria(contexto)) FalloVoz.MEMORIA.codigo
                        else {
                            TramasVoz.audio(sale, m.decir(texto, voz, numero, sigue) ?: return)
                            return TramasVoz.fin(sale, m.creadoMs)
                        }
                    } catch (_: SinEspacio) {
                        FalloVoz.ESPACIO.codigo
                    } catch (_: OutOfMemoryError) {
                        motor?.cerrar()
                        FalloVoz.MEMORIA.codigo
                    } catch (_: Throwable) {
                        FalloVoz.MOTOR.codigo
                    }
                    sale.writeInt(fallo)
                }
            } catch (_: IOException) {
                // El teclado ya no escucha.
            }
        }
    }

    companion object {
        internal const val DECIR = 1
        internal const val CANCELAR = 2
        internal const val ID = "id"
        internal const val TEXTO = "texto"
        internal const val VOZ = "voz"
        internal const val NUMERO = "numero"
        internal const val TUBO = "tubo"
        private const val LATIDO_MS = 1_000L
    }
}
