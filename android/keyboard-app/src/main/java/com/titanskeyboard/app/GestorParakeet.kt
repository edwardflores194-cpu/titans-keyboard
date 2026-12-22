package com.titanskeyboard.app

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.URL
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutorService
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.HttpsURLConnection

/** 1.4.0 · Lo que muestra Ajustes de Parakeet. */
internal sealed class EstadoParakeet {
    object NoDescargado : EstadoParakeet()
    data class EnPausa(val porcentaje: Int) : EstadoParakeet()
    data class Descargando(val porcentaje: Int) : EstadoParakeet()
    /** Comprobando las huellas y sacando los archivos (no usa Internet). */
    data class Preparando(val porcentaje: Int) : EstadoParakeet()
    object Listo : EstadoParakeet()
    data class Error(val motivo: MotivoDescarga, val porcentaje: Int) : EstadoParakeet()

    val trabajando: Boolean get() = this is Descargando || this is Preparando

    companion object {
        /** El estado según lo que hay en el teléfono (sin trabajo en marcha ni error reciente). */
        fun deDisco(instalado: Boolean, parcialBytes: Long, total: Long): EstadoParakeet = when {
            instalado -> Listo
            parcialBytes > 0 -> EnPausa(ReglasDescarga.porcentaje(parcialBytes, total))
            else -> NoDescargado
        }
    }
}

/**
 * 1.4.0 · Descarga, comprobación y borrado de Parakeet. Vive en la app (no en la pantalla) para que girar o
 * plegar el teléfono no corte nada; la pantalla de Ajustes la arranca y la pausa (se descarga solo con Ajustes
 * abierto y sigue al volver). Un solo hilo ([ejecutor]): borrar siempre espera a que la descarga se detenga.
 *
 * Nada de la persona sale del teléfono: es un GET al paquete público, sin claves, cookies ni datos.
 * Los oyentes y [estado] se usan solo en el hilo principal ([principal]).
 */
internal class GestorParakeet(
    private val base: File,
    private val conector: ConectorDescarga,
    private val ejecutor: ExecutorService,
    private val principal: (Runnable) -> Unit,
    /** Bytes libres donde se guarda el modelo. */
    private val libre: () -> Long,
    /** Se llama en el hilo principal al quedar instalado o borrado (avisar al teclado). */
    private val alCambiarModelo: (instalado: Boolean) -> Unit = {},
    private val ediciones: List<ModeloParakeet.Edicion> = ModeloParakeet.EDICIONES,
    private val prefijo: String = "${ModeloParakeet.NOMBRE_PAQUETE}/",
) {
    @Volatile private var cancelado = false
    private var enMarcha = false
    private var error: EstadoParakeet.Error? = null
    private val oyentes = linkedSetOf<(EstadoParakeet) -> Unit>()

    var estado: EstadoParakeet = leerDisco()
        private set

    private val esperada get() = ediciones.first()

    private fun leerDisco(): EstadoParakeet = EstadoParakeet.deDisco(
        lista() != null, ModeloParakeet.parcial(base).let { if (it.isFile) it.length() else 0L }, esperada.paqueteBytes,
    )

    private fun lista(): File? = ModeloParakeet.lista(base, ediciones)

    fun observar(oyente: (EstadoParakeet) -> Unit) { oyentes += oyente; oyente(estado) }
    fun dejarDeObservar(oyente: (EstadoParakeet) -> Unit) { oyentes -= oyente }

    private fun fijar(nuevo: EstadoParakeet) {
        if (nuevo == estado) return
        estado = nuevo
        oyentes.toList().forEach { it(nuevo) }
    }

    private fun enPrincipal(accion: () -> Unit) = principal(Runnable(accion))

    /** Vuelve a mirar el disco (al abrir Ajustes). No borra un error reciente mientras no se haga otra cosa. */
    fun refrescar() {
        if (enMarcha) return
        fijar(error ?: leerDisco())
    }

    /** ¿Hay espacio para lo que falta? (lo que falta del paquete + el modelo sacado + 300 MB). */
    fun hayEspacio(): Boolean = ReglasDescarga.espacioSuficiente(libre(), bajado(), esperada)
    fun mbNecesarios(): Long = ReglasDescarga.mbNecesarios(bajado(), esperada)
    private fun bajado() = ModeloParakeet.parcial(base).let { if (it.isFile) it.length() else 0L }

    /**
     * Empieza o sigue la descarga (reanuda desde lo bajado). Devuelve false si ya estaba en marcha, si ya está
     * listo, o si no hay espacio (queda [MotivoDescarga.ESPACIO]).
     */
    fun descargar(): Boolean {
        if (enMarcha || estado is EstadoParakeet.Listo) return false
        if (!hayEspacio()) {
            error = EstadoParakeet.Error(MotivoDescarga.ESPACIO, ReglasDescarga.porcentaje(bajado(), esperada.paqueteBytes))
            fijar(error!!)
            return false
        }
        error = null
        cancelado = false
        enMarcha = true
        fijar(EstadoParakeet.Descargando(ReglasDescarga.porcentaje(bajado(), esperada.paqueteBytes)))
        ejecutor.execute { trabajar() }
        return true
    }

    private fun trabajar() {
        var ultimo = -1
        val final: EstadoParakeet = try {
            val parcial = ModeloParakeet.parcial(base)
            DescargadorPaquete(conector, ediciones).bajar(parcial, { cancelado }) { hecho, total ->
                val pct = ReglasDescarga.porcentaje(hecho, total)
                if (pct != ultimo) { ultimo = pct; enPrincipal { if (enMarcha && !cancelado) fijar(EstadoParakeet.Descargando(pct)) } }
            }
            ultimo = -1
            enPrincipal { if (enMarcha && !cancelado) fijar(EstadoParakeet.Preparando(0)) }
            ModeloParakeet.instalar(base, parcial, { cancelado }, { pct ->
                if (pct != ultimo) { ultimo = pct; enPrincipal { if (enMarcha && !cancelado) fijar(EstadoParakeet.Preparando(pct)) } }
            }, ediciones, prefijo)
            EstadoParakeet.Listo
        } catch (_: CancellationException) {
            leerDisco()
        } catch (fallo: Exception) {
            val pct = ReglasDescarga.porcentaje(bajado(), esperada.paqueteBytes)
            when {
                // «Cancelar» corta la conexión: lo que falle después no es un error, es la pausa pedida.
                cancelado -> leerDisco()
                fallo is ErrorDescarga -> EstadoParakeet.Error(fallo.motivo, pct)
                fallo is IOException -> EstadoParakeet.Error(MotivoDescarga.RED, pct)
                // Disco lleno a mitad, rename que falla…: espacio si de verdad falta; si no, servidor.
                else -> EstadoParakeet.Error(if (hayEspacio()) MotivoDescarga.SERVIDOR else MotivoDescarga.ESPACIO, pct)
            }
        }
        enPrincipal {
            enMarcha = false
            error = final as? EstadoParakeet.Error
            if (final is EstadoParakeet.Listo) alCambiarModelo(true)
            fijar(final)
        }
    }

    /** «Cancelar»: se detiene y deja lo bajado para seguir después (botón «Seguir descargando»). */
    fun pausar() {
        if (!enMarcha) return
        cancelado = true
        conector.cortar()
    }

    /**
     * «Borrar»: detiene lo que haya y borra el modelo, lo bajado y la preparación. [retirar] lo hace la app (espera
     * a que ningún dictado esté usando Parakeet); si un dictado lo usa, devuelve false y no se borra nada.
     * [alTerminar] recibe true si quedó borrado.
     */
    fun borrar(retirar: () -> Boolean, alTerminar: (Boolean) -> Unit) {
        pausar()
        ejecutor.execute {
            val hecho = try { retirar() } catch (_: Exception) { false }
            enPrincipal {
                error = null
                if (hecho) alCambiarModelo(false)
                fijar(leerDisco())
                alTerminar(hecho)
            }
        }
    }
}

/**
 * 1.4.0 · El GET real: solo HTTPS, solo las direcciones de [ReglasDescarga], sin seguir redirecciones solo, sin
 * caché, sin cookies ni datos de la persona, y sin escribir nada en registros. 15 s para conectar y 30 s sin datos.
 */
internal class ConectorHttps(
    /** 1.4.0 · Qué direcciones se pueden abrir (de fábrica, las de Parakeet; el modelo propio pasa las suyas). */
    private val permitida: (String) -> Boolean = { ReglasDescarga.inicioPermitido(it) || ReglasDescarga.redireccionPermitida(it) },
) : ConectorDescarga {
    private val actual = AtomicReference<HttpsURLConnection?>()

    override fun abrir(url: String, desde: Long): RespuestaDescarga {
        if (!permitida(url)) {
            throw ErrorDescarga(MotivoDescarga.SERVIDOR)
        }
        val conexion = try {
            URL(url).openConnection() as? HttpsURLConnection
        } catch (_: IOException) {
            null
        } ?: throw ErrorDescarga(MotivoDescarga.SERVIDOR)
        actual.set(conexion)
        val codigo = try {
            conexion.instanceFollowRedirects = false
            conexion.useCaches = false
            conexion.connectTimeout = 15_000
            conexion.readTimeout = 30_000
            conexion.requestMethod = "GET"
            conexion.setRequestProperty("Accept-Encoding", "identity")
            conexion.setRequestProperty("User-Agent", "TitansKeyboard")
            if (desde > 0) conexion.setRequestProperty("Range", "bytes=$desde-")
            conexion.responseCode
        } catch (_: IOException) {
            conexion.disconnect()
            actual.compareAndSet(conexion, null)
            throw ErrorDescarga(MotivoDescarga.RED)
        }
        return object : RespuestaDescarga {
            override val codigo = codigo
            override fun cabecera(nombre: String): String? = conexion.getHeaderField(nombre)
            override val largo: Long = conexion.contentLengthLong
            override val cuerpo: InputStream by lazy {
                try { conexion.inputStream } catch (_: IOException) { throw ErrorDescarga(MotivoDescarga.RED) }
            }
            override fun close() {
                conexion.disconnect()
                actual.compareAndSet(conexion, null)
            }
        }
    }

    override fun cortar() {
        actual.get()?.disconnect()
    }
}
