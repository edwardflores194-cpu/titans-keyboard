package com.titanskeyboard.keyboard.guia

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import com.titanskeyboard.core.audio.CoordinadorAudio
import com.titanskeyboard.keyboard.CapturaDictado
import com.titanskeyboard.keyboard.ControlDictado
import com.titanskeyboard.keyboard.EventosDictado
import com.titanskeyboard.keyboard.Interfaz
import com.titanskeyboard.keyboard.MotorLocal
import com.titanskeyboard.keyboard.MotorOcupadoException
import com.titanskeyboard.keyboard.MotoresLocales
import com.titanskeyboard.keyboard.OrdenDictado
import com.titanskeyboard.keyboard.R
import com.titanskeyboard.keyboard.ReconocedorPcm
import com.titanskeyboard.keyboard.SegmentoDictado
import com.titanskeyboard.keyboard.VoskDictado
import java.util.concurrent.Executors

/**
 * 1.3.0 · El motor de voz de la guía: el MISMO del dictado del teclado (Vosk, o Canary / Whisper / «Motor para
 * español» si la persona los escogió, con su respaldo y el mismo criterio de memoria). Sin Internet; no guarda audio.
 */
internal object MotorDeGuia {
    fun abrir(contexto: Context): ReconocedorPcm {
        val app = contexto.applicationContext
        val proveedor = app as? MotoresLocales
        val idioma = if (Interfaz.ingles) "en" else "es"
        val elegido = MotorLocal.efectivo(
            if (proveedor == null) MotorLocal.VOSK else MotorLocal.leer(contexto), idioma,
            proveedor != null && MotorLocal.memoriaSuficiente(contexto), proveedor != null,
        )
        if (elegido == MotorLocal.VOSK || proveedor == null) return VoskDictado.abrir(app)
        return try {
            proveedor.abrir(elegido, idioma)
        } catch (error: Throwable) {
            val respaldo = MotorLocal.respaldo(elegido, idioma, MotorLocal.pagina())
            if (error is MotorOcupadoException || respaldo == null) throw error
            if (respaldo == MotorLocal.VOSK) VoskDictado.abrir(app) else proveedor.abrir(respaldo, idioma)
        }
    }
}

/**
 * 1.3.0 · Ventanita invisible que solo arranca el servicio y se cierra (sin dibujar nada). Android deja usar el
 * micrófono a un servicio en primer plano solo si se arrancó con la app a la vista: este instante lo es.
 */
class ArranqueOidoVivoActivity : Activity() {
    override fun onCreate(estado: Bundle?) {
        super.onCreate(estado)
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    override fun onResume() {
        super.onResume()
        val control = ControlGuia.siExiste()
        if (control != null && control.sesion.activa && control.sesion.viva) {
            try {
                ServicioOidoVivo.arrancar(this, control.sesion.numero)
            } catch (_: RuntimeException) {
                control.cerrarViva(CierreSesion.SIN_MICROFONO)
            }
        }
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }
}

/**
 * 1.3.0 · El oído vivo: servicio en primer plano (tipo micrófono) que existe SOLO durante una sesión live de la guía.
 * Notificación fija «Guía escuchando» con «Parar». Abre el micrófono solo cuando [OidoVivo] lo dice (la guía
 * espera que hables y el teléfono no está hablando), con el mismo dictado local del teclado. Lo oído va a
 * [ControlGuia.oyoVivo], que aplica las reglas de siempre. No exportado; START_NOT_STICKY (si el sistema lo mata no se
 * vuelve a abrir solo: la sesión se apaga). Todo lo que decide vive en el hilo principal.
 */
class ServicioOidoVivo : Service() {
    private val principal = Handler(Looper.getMainLooper())
    private val hilo = Executors.newSingleThreadExecutor()
    private val eco = PausaEco(SystemClock::elapsedRealtime)
    private val fallos = FallosMicrofono()

    private var vivo = false
    private var detenido = false
    private var pedido = false
    /** 1.3.0 (revisión) · El número de la sesión de este servicio: uno atrasado nunca toca una sesión nueva. */
    private var miSesion = -1
    /** El número de la grabación propia que está sonando (para saber si Android la silenció). */
    private var miGrabacion: Int? = null
    private var silenciada = false
    private var silencioDigital: SilencioDigital? = null
    private var sinMicrofonoDeFondo = false
    private val ceder: () -> Boolean = {
        if (turnoAbierto) {
            cerrarTurno()
            true
        } else false
    }

    /** Hay un turno decidido (con su pip en camino o grabando). */
    private var turnoAbierto = false
    /** El hilo de captura está trabajando (para contar las grabaciones ajenas). */
    private var capturando = false
    private var generacion = 0
    private var control: ControlDictado? = null
    private var escucha: EscuchaMeta? = null
    /** El próximo turno da su pip (venía de estar cerrado por voz, pensando o actuando). */
    private var conPip = true

    private val audio by lazy { getSystemService(AudioManager::class.java) }

    private val grabaciones = object : AudioManager.AudioRecordingCallback() {
        override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>?) {
            revisarOtras(configs.orEmpty())
        }
    }
    private var grabacionesPuestas = false

    private val vigia = object : Runnable {
        override fun run() {
            if (detenido) return
            mirar()
            if (!detenido) principal.postDelayed(this, OidoVivo.VIGIA_MS)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACCION_PARAR) {
            // «Parar» de la notificación: corta al instante, sin decir nada (y nunca abre el micrófono).
            pedido = true
            ControlGuia.siExiste()?.cortarConAtajo()
            detenerse()
            return START_NOT_STICKY
        }
        // Primero la notificación (Android lo exige en pocos segundos tras startForegroundService).
        if (!vivo) {
            try {
                startForeground(NOTIFICACION, notificacion(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } catch (_: RuntimeException) {
                // ForegroundServiceStartNotAllowedException, SecurityException…: sin micrófono no hay sesión viva.
                pedido = true
                ControlGuia.siExiste()?.cerrarViva(CierreSesion.SIN_MICROFONO)
                stopSelf()
                return START_NOT_STICKY
            }
        }
        val guia = ControlGuia.siExiste()
        val numero = intent?.getIntExtra(EXTRA_SESION, -1) ?: -1
        if (guia == null || !guia.sesion.activa || !guia.sesion.viva || (!vivo && numero != guia.sesion.numero)) {
            pedido = true
            detenerse()
            return START_NOT_STICKY
        }
        if (!vivo) {
            vivo = true
            miSesion = numero
            guia.servicioArrancado = numero
            guia.cederMicrofono = ceder
            ponerGrabaciones()
            principal.post(vigia)
        }
        return START_NOT_STICKY
    }

    /** Cada [OidoVivo.VIGIA_MS]: ¿abrir, mantener o cerrar el turno? */
    private fun mirar() {
        val guia = ControlGuia.siExiste() ?: return detenerse()
        if (guia.sesion.numero != miSesion) return detenerse() // la sesión de este servicio ya terminó
        val libre = eco.libre(guia.vozOcupada)
        when (guia.pasoOidoVivo(turnoAbierto, libre)) {
            OidoVivo.Paso.TERMINAR -> detenerse()
            OidoVivo.Paso.CERRAR_TURNO -> {
                cerrarTurno()
                conPip = true
            }
            OidoVivo.Paso.ESPERAR -> if (!turnoAbierto) conPip = true
            OidoVivo.Paso.ABRIR -> abrirTurno(guia)
            OidoVivo.Paso.MANTENER -> revisarTurno()
        }
    }

    private fun abrirTurno(guia: ControlGuia) {
        if (turnoAbierto) return
        turnoAbierto = true
        val esta = ++generacion
        val pip = conPip && AjustesGuia(this).avisosSonoros
        conPip = false
        if (pip) PipGuia.agudo()
        principal.postDelayed({
            if (esta == generacion && turnoAbierto && !detenido) capturar(esta, guia)
        }, if (pip) OidoVivo.TRAS_PIP_MS else 0L)
    }

    private fun capturar(esta: Int, guia: ControlGuia) {
        val turno = CoordinadorAudio.compartido.reservar(CoordinadorAudio.Uso.TECLADO)
        if (turno == null) {
            // El dictado del teclado tiene el micrófono: se vuelve a mirar en la siguiente vuelta, sin pip.
            turnoAbierto = false
            return
        }
        val nuevo = ControlDictado()
        control = nuevo
        val oido = EscuchaMeta(SystemClock.elapsedRealtime(), sinVozMs = OidoVivo.TURNO_SIN_VOZ_MS, maximoDesdeVoz = true)
        escucha = oido
        val digital = SilencioDigital()
        silencioDigital = digital
        silenciada = false
        miGrabacion = null
        capturando = true
        EnlaceGuia.escuchando = true
        guia.oidoVivoAbierto()
        val app = applicationContext
        val eventos = object : EventosDictado {
            override fun inicio(desde: Long) = Unit
            override fun sesionAudio(id: Int) {
                principal.post { if (escucha === oido) miGrabacion = id }
            }
            override fun nivel(amplitud: Float) {
                principal.post {
                    // Solo ceros exactos al empezar: Android no dio el micrófono con la app de fondo.
                    if (escucha === oido && silencioDigital === digital && digital.nivel(amplitud, SystemClock.elapsedRealtime())) {
                        sinMicrofonoDeFondo = true
                        cerrarTurno()
                    }
                }
            }
            override fun parcial(texto: String) {
                principal.post { if (escucha === oido) oido.parcial(texto, SystemClock.elapsedRealtime()) }
            }
            override fun confirmar(segmento: SegmentoDictado) {
                principal.post { if (escucha === oido) oido.confirmado(segmento.texto, SystemClock.elapsedRealtime()) }
            }
        }
        try {
            hilo.execute {
                var completo = false
                try {
                    val hasta = SystemClock.elapsedRealtime() + 2_000
                    while (nuevo.actual == OrdenDictado.CAPTURAR) {
                        if (turno.tomar()) {
                            completo = CapturaDictado(app).capturar(nuevo, turno::puedeContinuar, eventos) { MotorDeGuia.abrir(app) }
                            break
                        }
                        if (!turno.sigueReservado() || SystemClock.elapsedRealtime() >= hasta) break
                        Thread.sleep(25)
                    }
                } catch (_: Throwable) {
                    // Un error del motor nunca tumba el teclado; sin registros.
                } finally {
                    try { turno.close() } catch (_: Throwable) { }
                    principal.post { alTerminarTurno(esta, nuevo, oido, completo) }
                }
            }
        } catch (_: RuntimeException) {
            // El hilo ya se cerró (el servicio se está deteniendo).
            turno.close()
            alTerminarTurno(esta, nuevo, oido, false)
        }
    }

    /** Mientras graba: una pausa tras hablar termina el turno (lo oído va a la guía). */
    private fun revisarTurno() {
        val oido = escucha ?: return
        val actual = control ?: return
        when (oido.revisar(SystemClock.elapsedRealtime())) {
            EscuchaMeta.Accion.SEGUIR -> Unit
            EscuchaMeta.Accion.TERMINAR -> actual.finalizar()
            EscuchaMeta.Accion.CANCELAR -> actual.cancelar() // nada oído en mucho rato: se reabre sin pip
        }
    }

    /** Corta el turno YA y tira lo oído (la voz empezó, la guía piensa o actúa, o se cierra todo). */
    private fun cerrarTurno() {
        generacion++
        val actual = control
        if (actual != null) actual.cancelar() else turnoAbierto = false
    }

    private fun alTerminarTurno(esta: Int, ctrl: ControlDictado, oido: EscuchaMeta, completo: Boolean) {
        if (control === ctrl) control = null
        if (escucha === oido) escucha = null
        silencioDigital = null
        miGrabacion = null
        val fueSilenciada = silenciada
        silenciada = false
        capturando = false
        turnoAbierto = false
        EnlaceGuia.escuchando = false
        if (detenido) return
        val guia = ControlGuia.siExiste() ?: return
        if (sinMicrofonoDeFondo) return guia.cerrarViva(CierreSesion.MICROFONO_DE_FONDO)
        if (fueSilenciada) return guia.cerrarViva(CierreSesion.OTRO_MICROFONO)
        if (ctrl.actual == OrdenDictado.CANCELAR) {
            // Lo cerramos nosotros (voz, pensar, silencio largo): nada de lo oído se usa.
            if (esta != generacion) conPip = true
            return
        }
        val texto = oido.texto.trim()
        if (completo) {
            fallos.bien()
            if (texto.isNotBlank()) {
                if (AjustesGuia(this).avisosSonoros) PipGuia.grave() // te oí
                conPip = true
                guia.oyoVivo(texto, oido.empezo ?: SystemClock.elapsedRealtime())
            }
            return
        }
        // Sin terminar bien (bloqueo, llamada, permiso, ruta perdida, otra app silenció la nuestra): no se usa nada.
        if (guia.pasoOidoVivo(turnoAbierto = false, vozLibre = false) == OidoVivo.Paso.TERMINAR) return detenerse()
        if (fallos.fallo()) guia.cerrarViva(CierreSesion.SIN_MICROFONO)
    }

    /**
     * Revisión: solo cuenta que Android silencie NUESTRA grabación (otra app con prioridad tomó el micrófono). Una
     * grabación ajena que no nos afecta (sistema, un asistente de voz, el teclado) no cierra nada.
     */
    private fun revisarOtras(configs: List<AudioRecordingConfiguration>) {
        if (detenido || !capturando) return
        val mia = miGrabacion ?: return
        val nuestraSilenciada = configs.any {
            runCatching { it.clientAudioSessionId == mia && it.isClientSilenced }.getOrDefault(false)
        }
        if (OtroMicrofono.de(ajenas = 0, silenciada = nuestraSilenciada)) {
            silenciada = true
            cerrarTurno()
        }
    }

    private fun ponerGrabaciones() {
        if (grabacionesPuestas) return
        grabacionesPuestas = runCatching { audio?.registerAudioRecordingCallback(grabaciones, principal) }.isSuccess
    }

    private fun quitarGrabaciones() {
        if (!grabacionesPuestas) return
        grabacionesPuestas = false
        runCatching { audio?.unregisterAudioRecordingCallback(grabaciones) }
    }

    private fun detenerse() {
        if (detenido) return
        pedido = true
        detenido = true
        principal.removeCallbacks(vigia)
        cerrarTurno()
        quitarGrabaciones()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        detenido = true
        principal.removeCallbacks(vigia)
        control?.cancelar()
        quitarGrabaciones()
        EnlaceGuia.escuchando = false
        hilo.shutdown()
        // Si nadie lo pidió (el sistema lo detuvo), la sesión se apaga y la capa se quita; solo si sigue siendo la suya.
        val guia = ControlGuia.siExiste()
        if (guia != null) {
            if (guia.cederMicrofono === ceder) guia.cederMicrofono = null
            OidoVivo.alDestruirServicio(guia.sesion.activa, guia.sesion.viva, pedido, mismaSesion = guia.sesion.numero == miSesion)
                ?.let { guia.cerrarViva(it) }
        }
        super.onDestroy()
    }

    private fun notificacion(): Notification {
        val gestor = getSystemService(NotificationManager::class.java)
        gestor?.createNotificationChannel(NotificationChannel(
            CANAL, getString(R.string.tkg_vivo_canal), NotificationManager.IMPORTANCE_LOW,
        ).apply {
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        })
        val parar = PendingIntent.getService(
            this, 1, Intent(this, ServicioOidoVivo::class.java).setAction(ACCION_PARAR),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Builder(this, CANAL)
            .setSmallIcon(R.drawable.tk_guia_atajo)
            .setContentTitle(getString(R.string.tkg_vivo_titulo))
            .setContentText(getString(R.string.tkg_vivo_texto))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(Notification.Action.Builder(null, getString(R.string.tkg_vivo_parar), parar).build())
            .build()
    }

    companion object {
        private const val CANAL = "guia_escuchando"
        private const val NOTIFICACION = 4207
        private const val ACCION_PARAR = "com.titanskeyboard.keyboard.guia.PARAR_OIDO_VIVO"
        private const val EXTRA_SESION = "sesion"

        fun arrancar(contexto: Context, numero: Int) {
            contexto.startForegroundService(Intent(contexto, ServicioOidoVivo::class.java).putExtra(EXTRA_SESION, numero))
        }

        /** Se llama en TODO cierre de sesión: si no corría, no pasa nada. */
        fun detener(contexto: Context) {
            runCatching { contexto.stopService(Intent(contexto, ServicioOidoVivo::class.java)) }
        }
    }
}
