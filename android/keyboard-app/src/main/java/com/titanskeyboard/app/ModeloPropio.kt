package com.titanskeyboard.app

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutorService

/**
 * 1.4.0 · «Modelo propio del teléfono»: Qwen2.5-1.5B-Instruct en formato `.task` de MediaPipe (litert-community en
 * Hugging Face, licencia Apache-2.0, repositorio sin registro). Descarga opcional desde Ajustes: nunca va en la APK.
 * Lo corre MediaPipe LLM Inference dentro del teléfono (ver nube/IaModeloLocal.kt); el texto nunca sale.
 *
 * [SHA256] y [BYTES] se confirmaron con el archivo real: un teléfono lo descargó completo, la comprobación estricta de
 * [DescargadorModeloPropio] lo aceptó y el modelo respondió. En una PC se pueden volver a comprobar con
 * `scripts/modelo-propio-sha256.ps1`. Un archivo con otro tamaño u otra huella se rechaza y se borra: nunca se usa.
 */
internal object ModeloPropio {
    const val NOMBRE = "Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv1280.task"
    /**
     * Revisión fija del repositorio (commit), para que el archivo no cambie por debajo. El script de la PC baja
     * exactamente esta dirección.
     */
    const val REVISION = "60257f9f1d00ca1f24cc5ce3b829b4139be1ca2b"
    const val URL = "https://huggingface.co/litert-community/Qwen2.5-1.5B-Instruct/resolve/$REVISION/$NOMBRE"
    const val PAGINA = "https://huggingface.co/litert-community/Qwen2.5-1.5B-Instruct"

    /** Tamaño exacto en bytes (≈ 1.6 GB). */
    const val BYTES = 1_597_913_616L

    /** SHA-256 del archivo. */
    const val SHA256 = "8d867a7c93a6acf2892f08e0174e2f6f351ad256b7e3cfb6d6cd9c89794b42e0"

    /**
     * La huella fijada ya se comprobó con el archivo real. Es solo informativo: no afloja nada, la comprobación de
     * tamaño y SHA-256 se hace siempre. Si se cambia de archivo, vuelve a `false` hasta comprobarlo.
     */
    const val HUELLA_CONFIRMADA = true

    /** Carpeta dentro de `noBackupFilesDir` (privada y fuera de las copias de seguridad). */
    const val CARPETA = "modelo-propio"
    const val FINAL = "qwen2.5-1.5b-instruct-q8.task"
    const val PARCIAL = "qwen-descarga.task.parcial"
    /** 1.4.0: la huella comprobada se guarda junto al modelo y se vuelve a mirar en [archivo]. */
    const val MARCA_HUELLA = "huella-verificada.txt"
    /** 1.4.0: existe mientras el motor está abriendo el modelo; si sobrevive a un reinicio, algo se cayó. */
    const val MARCA_ABRIENDO = "abriendo.marca"

    /** Margen libre que debe quedar además de lo que falta bajar. */
    const val MARGEN_BYTES = 300L * 1024 * 1024

    /** Lo que se espera bajar (en las pruebas, un archivo pequeño de mentira). */
    data class Esperado(val url: String, val bytes: Long, val sha256: String)

    val ESPERADO = Esperado(URL, BYTES, SHA256)

    fun carpeta(base: File) = File(base, CARPETA)
    fun final(base: File) = File(carpeta(base), FINAL)
    fun parcial(base: File) = File(carpeta(base), PARCIAL)

    fun marcaHuella(base: File) = File(carpeta(base), MARCA_HUELLA)
    fun marcaAbriendo(base: File) = File(carpeta(base), MARCA_ABRIENDO)

    /**
     * El archivo listo para usar, o null. Solo cuenta si tiene el tamaño esperado Y junto a él está la huella que se
     * comprobó al instalarlo, igual a la esperada (un modelo de otra versión del teclado no se usa sin volver a comprobar).
     */
    fun archivo(base: File, esperado: Esperado = ESPERADO): File? {
        val modelo = final(base)
        if (!modelo.isFile || modelo.length() != esperado.bytes) return null
        val huella = try {
            marcaHuella(base).takeIf { it.isFile && it.length() < 200 }?.readText()?.trim()
        } catch (_: Exception) {
            null
        }
        return modelo.takeIf { huella == esperado.sha256 }
    }

    fun instalado(base: File, esperado: Esperado = ESPERADO) = archivo(base, esperado) != null

    /** Borra el modelo y lo bajado a medias. Devuelve true si no quedó nada. */
    fun borrarTodo(base: File): Boolean = carpeta(base).let { !it.exists() || it.deleteRecursively() }

    /**
     * Las direcciones que se pueden abrir: la del modelo y, como redirección, las de Hugging Face y su CDN
     * (`*.hf.co`, `*.huggingface.co`), siempre por HTTPS al puerto 443, sin usuario ni contraseña y sin «..».
     * La integridad la da el SHA-256: esto es una defensa más.
     */
    fun direccionPermitida(url: String?, esperado: Esperado = ESPERADO): Boolean = try {
        val u = URI(requireNotNull(url))
        val host = u.host?.lowercase().orEmpty()
        url == esperado.url || (
            u.scheme == "https" && u.rawUserInfo == null && (u.port == -1 || u.port == 443) &&
                !(u.rawPath ?: "").contains("..") &&
                (host == "huggingface.co" || host.endsWith(".huggingface.co") || host.endsWith(".hf.co"))
            )
    } catch (_: Exception) {
        false
    }

    /** ¿Cabe lo que falta bajar más el margen? (el archivo se renombra, no se descomprime). */
    fun espacioSuficiente(libre: Long, yaBajado: Long, esperado: Esperado = ESPERADO): Boolean =
        libre >= (esperado.bytes - yaBajado).coerceAtLeast(0) + MARGEN_BYTES

    fun mbNecesarios(yaBajado: Long, esperado: Esperado = ESPERADO): Long =
        ((esperado.bytes - yaBajado).coerceAtLeast(0) + MARGEN_BYTES) / (1024 * 1024)
}

/** 1.4.0 · Lo que muestra la tarjeta del modelo propio. */
internal sealed class EstadoModeloPropio {
    object NoDescargado : EstadoModeloPropio()
    data class EnPausa(val porcentaje: Int) : EstadoModeloPropio()
    data class Descargando(val porcentaje: Int) : EstadoModeloPropio()
    /** Comprobando el SHA-256 (no usa Internet). */
    data class Comprobando(val porcentaje: Int) : EstadoModeloPropio()
    object Listo : EstadoModeloPropio()
    data class Error(val motivo: MotivoDescarga, val porcentaje: Int) : EstadoModeloPropio()

    val trabajando: Boolean get() = this is Descargando || this is Comprobando

    companion object {
        fun deDisco(instalado: Boolean, parcialBytes: Long, total: Long): EstadoModeloPropio = when {
            instalado -> Listo
            parcialBytes > 0 -> EnPausa(ReglasDescarga.porcentaje(parcialBytes, total))
            else -> NoDescargado
        }
    }
}

/**
 * 1.4.0 · Baja el modelo a [ModeloPropio.parcial] (reanudable con `Range`), sigue como mucho [MAX_SALTOS]
 * redirecciones permitidas ([ModeloPropio.direccionPermitida]), y luego [instalar] comprueba tamaño y SHA-256 y lo
 * publica con un solo rename. Si la huella no coincide, borra lo bajado y lanza [MotivoDescarga.HUELLA].
 */
internal class DescargadorModeloPropio(
    private val conector: ConectorDescarga,
    private val esperado: ModeloPropio.Esperado = ModeloPropio.ESPERADO,
) {
    fun bajar(parcial: File, cancelado: () -> Boolean, progreso: (Long, Long) -> Unit) {
        parcial.parentFile?.mkdirs()
        var desde = if (parcial.isFile) parcial.length() else 0L
        if (desde == esperado.bytes) return // ya completo (p. ej. se cortó justo al comprobar)
        if (desde > esperado.bytes) { parcial.delete(); desde = 0 }
        if (cancelado()) throw CancellationException()
        try {
            bajarDesde(parcial, desde, cancelado, progreso)
        } catch (error: ErrorDescarga) {
            // 1.4.0: si el servidor manda otro archivo (otro total, otra huella o bytes de más), lo bajado
            // no sirve: se borra para no reanudar encima de algo ajeno.
            if (error.motivo == MotivoDescarga.HUELLA) parcial.delete()
            throw error
        }
    }

    private fun bajarDesde(parcial: File, inicial: Long, cancelado: () -> Boolean, progreso: (Long, Long) -> Unit) {
        val desde = inicial
        var url = esperado.url
        var respuesta = conector.abrir(url, desde)
        // 1.4.0: la primera respuesta de huggingface.co (la redirección) dice la huella y el tamaño del
        // archivo enlazado. Si no son los esperados, se para ANTES de bajar 1,6 GB. Si no vienen, sigue y la huella se
        // comprueba al final igual.
        if (!enlazadoCoincide(respuesta)) {
            respuesta.close()
            throw ErrorDescarga(MotivoDescarga.HUELLA)
        }
        var saltos = 0
        while (respuesta.codigo in REDIRECCIONES) {
            val destino = respuesta.cabecera("Location")
            respuesta.close()
            val siguiente = try { URI(url).resolve(requireNotNull(destino)).toString() } catch (_: Exception) { null }
            if (++saltos > MAX_SALTOS || !ModeloPropio.direccionPermitida(siguiente, esperado)) {
                throw ErrorDescarga(MotivoDescarga.SERVIDOR)
            }
            if (cancelado()) throw CancellationException()
            url = checkNotNull(siguiente)
            respuesta = conector.abrir(url, desde)
        }
        respuesta.use { r ->
            if (r.codigo == 416) { parcial.delete(); throw ErrorDescarga(MotivoDescarga.SERVIDOR) }
            val inicio = when (r.codigo) {
                200 -> 0L
                206 -> {
                    val m = Regex("""bytes (\d+)-(\d+)/(\d+)""").matchEntire(r.cabecera("Content-Range")?.trim() ?: "")
                        ?: throw ErrorDescarga(MotivoDescarga.SERVIDOR)
                    val (a, b, total) = m.destructured
                    if (a.toLong() != desde || b.toLong() != total.toLong() - 1) throw ErrorDescarga(MotivoDescarga.SERVIDOR)
                    if (total.toLong() != esperado.bytes) throw ErrorDescarga(MotivoDescarga.HUELLA)
                    desde
                }
                else -> throw ErrorDescarga(MotivoDescarga.SERVIDOR)
            }
            // Con 200 el servidor manda todo: el largo debe ser el esperado (si no, no es nuestro archivo).
            if (r.codigo == 200 && r.largo > 0 && r.largo != esperado.bytes) throw ErrorDescarga(MotivoDescarga.HUELLA)
            var bajado = inicio
            FileOutputStream(parcial, inicio > 0).use { salida ->
                val bloque = ByteArray(64 * 1024)
                progreso(bajado, esperado.bytes)
                while (true) {
                    if (cancelado()) throw CancellationException()
                    val n = try { r.cuerpo.read(bloque) } catch (_: IOException) {
                        if (cancelado()) throw CancellationException()
                        throw ErrorDescarga(MotivoDescarga.RED)
                    }
                    if (n < 0) break
                    if (bajado + n > esperado.bytes) throw ErrorDescarga(MotivoDescarga.HUELLA)
                    salida.write(bloque, 0, n)
                    bajado += n
                    progreso(bajado, esperado.bytes)
                }
                salida.fd.sync()
            }
            if (bajado != esperado.bytes) throw ErrorDescarga(MotivoDescarga.RED)
        }
    }

    /** ¿Las cabeceras `X-Linked-Etag` y `X-Linked-Size` (si vienen) dicen lo esperado? */
    internal fun enlazadoCoincide(respuesta: RespuestaDescarga): Boolean {
        val tamano = respuesta.cabecera("X-Linked-Size")?.trim()
        if (tamano != null && tamano.toLongOrNull() != esperado.bytes) return false
        val etiqueta = respuesta.cabecera("X-Linked-Etag")?.trim()?.removePrefix("W/")?.trim('"')?.lowercase()
        // Hugging Face pone el SHA-256 del archivo como etiqueta; si trae otra cosa (no 64 cifras), no se usa.
        if (etiqueta != null && Regex("[0-9a-f]{64}").matches(etiqueta) && etiqueta != esperado.sha256) return false
        return true
    }

    /**
     * Comprueba el SHA-256 de [parcial] y lo publica en [final] con un solo rename. Si no coincide (o el tamaño no es
     * el esperado), BORRA lo bajado y lanza [MotivoDescarga.HUELLA]. Cancelar a mitad deja lo bajado.
     */
    fun instalar(parcial: File, final: File, cancelado: () -> Boolean = { false }, avance: (Int) -> Unit = {}) {
        var borrar = true
        try {
            if (!parcial.isFile || parcial.length() != esperado.bytes) throw ErrorDescarga(MotivoDescarga.HUELLA)
            var hechos = 0L
            var ultimo = -1
            val huella = parcial.inputStream().buffered().use {
                ModeloParakeet.huella(it, esperado.bytes, cancelado) { n ->
                    hechos += n
                    val pct = ReglasDescarga.porcentaje(hechos, esperado.bytes)
                    if (pct != ultimo) { ultimo = pct; avance(pct) }
                }
            }
            if (huella != esperado.sha256) throw ErrorDescarga(MotivoDescarga.HUELLA)
            if (final.exists()) check(final.delete())
            // 1.4.0: la huella comprobada queda junto al modelo (antes del rename: sin ella no cuenta).
            File(final.parentFile, ModeloPropio.MARCA_HUELLA).writeText(esperado.sha256)
            Files.move(parcial.toPath(), final.toPath(), StandardCopyOption.ATOMIC_MOVE)
            borrar = false
        } catch (error: CancellationException) {
            borrar = false
            throw error
        } finally {
            if (borrar) parcial.delete()
        }
    }

    private companion object {
        val REDIRECCIONES = setOf(301, 302, 303, 307, 308)
        const val MAX_SALTOS = 3
    }
}

/**
 * 1.4.0 · Descarga, comprobación y borrado del modelo propio, igual que [GestorParakeet]: vive en la app (girar o
 * plegar no corta nada), un solo hilo, y la pantalla la arranca y la pausa (baja solo con la pantalla abierta y
 * sigue al volver). Es un GET al archivo público, sin claves, cookies ni datos de la persona.
 * Los oyentes y [estado] se usan solo en el hilo principal.
 */
internal class GestorModeloPropio(
    private val base: File,
    private val conector: ConectorDescarga,
    private val ejecutor: ExecutorService,
    private val principal: (Runnable) -> Unit,
    private val libre: () -> Long,
    private val alCambiarModelo: (instalado: Boolean) -> Unit = {},
    private val esperado: ModeloPropio.Esperado = ModeloPropio.ESPERADO,
) {
    @Volatile private var cancelado = false
    private var enMarcha = false
    private var error: EstadoModeloPropio.Error? = null
    private val oyentes = linkedSetOf<(EstadoModeloPropio) -> Unit>()

    var estado: EstadoModeloPropio = leerDisco()
        private set

    private fun bajado() = ModeloPropio.parcial(base).let { if (it.isFile) it.length() else 0L }

    private fun leerDisco(): EstadoModeloPropio =
        EstadoModeloPropio.deDisco(ModeloPropio.instalado(base, esperado), bajado(), esperado.bytes)

    fun observar(oyente: (EstadoModeloPropio) -> Unit) { oyentes += oyente; oyente(estado) }
    fun dejarDeObservar(oyente: (EstadoModeloPropio) -> Unit) { oyentes -= oyente }

    private fun fijar(nuevo: EstadoModeloPropio) {
        if (nuevo == estado) return
        estado = nuevo
        oyentes.toList().forEach { it(nuevo) }
    }

    private fun enPrincipal(accion: () -> Unit) = principal(Runnable(accion))

    fun refrescar() {
        if (enMarcha) return
        fijar(error ?: leerDisco())
    }

    fun hayEspacio(): Boolean = ModeloPropio.espacioSuficiente(libre(), bajado(), esperado)
    fun mbNecesarios(): Long = ModeloPropio.mbNecesarios(bajado(), esperado)

    /** Empieza o sigue. false si ya estaba en marcha, si ya está listo o si no hay espacio (queda el error). */
    fun descargar(): Boolean {
        if (enMarcha || estado is EstadoModeloPropio.Listo) return false
        if (!hayEspacio()) {
            error = EstadoModeloPropio.Error(MotivoDescarga.ESPACIO, ReglasDescarga.porcentaje(bajado(), esperado.bytes))
            fijar(error!!)
            return false
        }
        error = null
        cancelado = false
        enMarcha = true
        fijar(EstadoModeloPropio.Descargando(ReglasDescarga.porcentaje(bajado(), esperado.bytes)))
        ejecutor.execute { trabajar() }
        return true
    }

    private fun trabajar() {
        var ultimo = -1
        val final: EstadoModeloPropio = try {
            val parcial = ModeloPropio.parcial(base)
            val descargador = DescargadorModeloPropio(conector, esperado)
            descargador.bajar(parcial, { cancelado }) { hecho, total ->
                val pct = ReglasDescarga.porcentaje(hecho, total)
                if (pct != ultimo) { ultimo = pct; enPrincipal { if (enMarcha && !cancelado) fijar(EstadoModeloPropio.Descargando(pct)) } }
            }
            ultimo = -1
            enPrincipal { if (enMarcha && !cancelado) fijar(EstadoModeloPropio.Comprobando(0)) }
            descargador.instalar(parcial, ModeloPropio.final(base), { cancelado }) { pct ->
                if (pct != ultimo) { ultimo = pct; enPrincipal { if (enMarcha && !cancelado) fijar(EstadoModeloPropio.Comprobando(pct)) } }
            }
            EstadoModeloPropio.Listo
        } catch (_: CancellationException) {
            leerDisco()
        } catch (fallo: Exception) {
            val pct = ReglasDescarga.porcentaje(bajado(), esperado.bytes)
            when {
                cancelado -> leerDisco()
                fallo is ErrorDescarga -> EstadoModeloPropio.Error(fallo.motivo, pct)
                fallo is IOException -> EstadoModeloPropio.Error(MotivoDescarga.RED, pct)
                else -> EstadoModeloPropio.Error(if (hayEspacio()) MotivoDescarga.SERVIDOR else MotivoDescarga.ESPACIO, pct)
            }
        }
        enPrincipal {
            enMarcha = false
            error = final as? EstadoModeloPropio.Error
            if (final is EstadoModeloPropio.Listo) alCambiarModelo(true)
            fijar(final)
        }
    }

    /** «Cancelar»: se detiene y deja lo bajado para seguir después. */
    fun pausar() {
        if (!enMarcha) return
        cancelado = true
        conector.cortar()
    }

    /**
     * «Borrar»: detiene la descarga y borra el modelo y lo bajado. [retirar] lo hace la app (suelta el modelo de la
     * memoria; si lo está usando, devuelve false y no se borra nada).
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
