package com.titanskeyboard.app

import android.content.Context
import java.io.File
import java.io.InputStream
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream

/**
 * 1.4.0 · Parakeet TDT 0.6B v3 INT8 (NVIDIA, licencia CC-BY-4.0; conversión de sherpa-onnx). Descarga opcional:
 * nunca va dentro de la APK.
 *
 * De dónde: el paquete `.tar.bz2` de las «releases» de sherpa-onnx en GitHub.
 * Todas las huellas de la edición actual se calcularon con el paquete bajado de ahí. El teléfono ya sabe abrir `.tar.bz2` con commons-compress (Nemotron, desde la 0.2.x).
 *
 * Ojo: sherpa-onnx volvió a subir este paquete el 13 dic. 2026 con otro `encoder` (cambió tamaño y huella). Por
 * eso hay una lista de [EDICIONES] conocidas: el tamaño total que manda el servidor dice cuál es, y todo se
 * comprueba con su SHA-256. Si sube otra edición, la descarga se detiene con «El archivo no coincide» y hay que
 * añadirla aquí en una versión nueva (nunca se acepta un archivo sin huella conocida).
 */
internal object ModeloParakeet {
    const val NOMBRE_PAQUETE = "sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8"
    const val URL = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/$NOMBRE_PAQUETE.tar.bz2"

    /** La página del modelo original (atribución de la licencia CC-BY-4.0). */
    const val PAGINA_MODELO = "https://huggingface.co/nvidia/parakeet-tdt-0.6b-v3"

    /** GitHub manda la descarga a su CDN con una dirección firmada que vence en ~1 h (por eso se pide de nuevo al reanudar). */
    val HOSTS_CDN = setOf("release-assets.githubusercontent.com", "objects.githubusercontent.com")

    /** Carpeta final (dentro de `noBackupFilesDir`: privada de la app y fuera de las copias de seguridad). */
    const val CARPETA = "parakeet-tdt-0.6b-v3-int8"
    const val PARCIAL = "parakeet-descarga.tar.bz2.parcial"
    private const val PREPARACION = "parakeet-en-preparacion"
    const val MARCA = "verificado.txt"

    data class Pieza(val nombre: String, val bytes: Long, val sha256: String)
    data class Edicion(val fecha: String, val paqueteBytes: Long, val paqueteSha256: String, val piezas: List<Pieza>) {
        val bytesModelo: Long get() = piezas.sumOf { it.bytes }
    }

    private val DECODER = Pieza("decoder.int8.onnx", 11_845_274L, "0222a86147299d4dee90edf95b6d13827edb42ad8b7c9cf0b2582f030937c0b5")
    private val JOINER = Pieza("joiner.int8.onnx", 6_355_277L, "cbd02f3696e9944970111fb439d9c3fd365a80374565f13f2b9c7007d253fc98")
    private val TOKENS = Pieza("tokens.txt", 93_939L, "d58544679ea4bc6ac563d1f545eb7d474bd6cfa467f0a6e2c1dc1c7d37e3c35d")

    /**
     * Medidas propias el 21 dic. 2026 (bajado de [URL], `sha256sum` del paquete y de cada archivo, y
     * probado con sherpa-onnx 1.13.8: transcribió bien `test_wavs/es.wav` y `en.wav` sin decirle el idioma).
     */
    val EDICION_2026_12_13 = Edicion(
        "2026-12-13", 488_251_891L, "a2bc508667e1016024d4a335627c1f3d866a0b9e70a2279fed299b18e756e3d1",
        listOf(
            Pieza("encoder.int8.onnx", 653_312_901L, "269c3819b33395c9a85b68afa6378d76cb52ccb2f38cb9e657285c23e0a1ebe8"),
            DECODER, JOINER, TOKENS,
        ),
    )

    /** La edición anterior del mismo paquete (hoy el servidor ya manda la nueva; se acepta por si una copia vieja sigue en la CDN). */
    val EDICION_ANTERIOR = Edicion(
        "anterior", 487_211_443L, "1495e91b59d7fc53ddca91f3431758ec99f8fa253fdb0e1e851be0f72b14b0f9",
        listOf(
            Pieza("encoder.int8.onnx", 652_282_294L, "1afbe69c1ffdabee94755f42e4daf1d93549131a3da11356bda84fcef0f2c479"),
            DECODER, JOINER, TOKENS,
        ),
    )

    val EDICIONES = listOf(EDICION_2026_12_13, EDICION_ANTERIOR)

    /** La edición más nueva: la que se espera y la que se usa para calcular el espacio. */
    val ESPERADA get() = EDICIONES.first()

    fun edicionPorTamano(total: Long): Edicion? = EDICIONES.firstOrNull { it.paqueteBytes == total }
    fun edicionPorHuella(sha: String): Edicion? = EDICIONES.firstOrNull { it.paqueteSha256 == sha }

    fun carpeta(base: File) = File(base, CARPETA)
    fun parcial(base: File) = File(base, PARCIAL)

    /** Las rutas de los cuatro archivos, solo si el modelo está completo (marca y tamaños); si no, null. */
    fun lista(base: File, ediciones: List<Edicion> = EDICIONES): File? {
        val carpeta = carpeta(base)
        val edicion = edicionInstalada(carpeta, ediciones) ?: return null
        return carpeta.takeIf { edicion.piezas.all { File(carpeta, it.nombre).length() == it.bytes } }
    }

    fun instalado(base: File): Boolean = lista(base) != null

    /** La marca la escribe la instalación al final, tras comprobar el SHA-256 de cada archivo. */
    private fun edicionInstalada(carpeta: File, ediciones: List<Edicion>): Edicion? = try {
        val marca = File(carpeta, MARCA)
        if (!marca.isFile || marca.length() > 1024) null
        else marca.readText().trim().let { sha -> ediciones.firstOrNull { it.paqueteSha256 == sha } }
    } catch (_: Exception) {
        null
    }

    fun instalado(contexto: Context) = instalado(contexto.noBackupFilesDir)
    fun lista(contexto: Context) = lista(contexto.noBackupFilesDir)

    /** Borra el modelo, la descarga a medias y la preparación. Devuelve true si no quedó nada. */
    fun borrarTodo(base: File): Boolean {
        val a = carpeta(base).let { !it.exists() || it.deleteRecursively() }
        val b = parcial(base).let { !it.exists() || it.delete() }
        val c = File(base, PREPARACION).let { !it.exists() || it.deleteRecursively() }
        return a && b && c
    }

    /**
     * Comprueba el paquete bajado ([paquete], tamaño y SHA-256 de una [EDICIONES] conocida), saca SOLO los cuatro
     * archivos con su nombre exacto (nunca usa rutas del TAR para escribir), comprueba tamaño y SHA-256 de cada uno,
     * escribe la [MARCA] y publica la carpeta en un solo rename. Si algo no coincide, borra el paquete y lanza
     * [ErrorDescarga] con [MotivoDescarga.HUELLA]. El paquete se borra siempre al terminar (bien o mal).
     */
    fun instalar(
        base: File, paquete: File, cancelado: () -> Boolean = { false }, avance: (Int) -> Unit = {},
        ediciones: List<Edicion> = EDICIONES, prefijo: String = "$NOMBRE_PAQUETE/",
    ) {
        val temporal = File(base, PREPARACION)
        // Cancelar mientras se comprueba no borra lo bajado (se vuelve a comprobar al seguir); un error, sí.
        var borrarPaquete = true
        try {
            val edicion = ediciones.firstOrNull { it.paqueteBytes == paquete.length() }
                ?: throw ErrorDescarga(MotivoDescarga.HUELLA)
            if (temporal.exists()) check(temporal.deleteRecursively())
            check(temporal.mkdirs())
            val total = edicion.paqueteBytes + edicion.bytesModelo
            var hechos = 0L
            var ultimo = -1
            fun sumar(n: Int) {
                hechos += n
                val pct = (hechos * 100 / total).toInt().coerceIn(0, 100)
                if (pct != ultimo) { ultimo = pct; avance(pct) }
            }
            val huella = paquete.inputStream().buffered().use { huella(it, edicion.paqueteBytes, cancelado, ::sumar) }
            if (huella != edicion.paqueteSha256) throw ErrorDescarga(MotivoDescarga.HUELLA)
            val pendientes = edicion.piezas.associateBy { prefijo + it.nombre }.toMutableMap()
            paquete.inputStream().buffered().use { fuente ->
                TarArchiveInputStream(BZip2CompressorInputStream(fuente)).use { tar ->
                    while (pendientes.isNotEmpty()) {
                        val dato = tar.nextEntry ?: throw ErrorDescarga(MotivoDescarga.HUELLA)
                        val pieza = pendientes[dato.name] ?: continue
                        if (!dato.isFile || dato.size != pieza.bytes) throw ErrorDescarga(MotivoDescarga.HUELLA)
                        copiarVerificado(tar, File(temporal, pieza.nombre), pieza, cancelado, ::sumar)
                        pendientes.remove(dato.name)
                    }
                }
            }
            File(temporal, MARCA).writeText(edicion.paqueteSha256)
            val destino = carpeta(base)
            if (destino.exists()) check(destino.deleteRecursively())
            Files.move(temporal.toPath(), destino.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } catch (error: CancellationException) {
            borrarPaquete = false
            throw error
        } finally {
            if (borrarPaquete) paquete.delete()
            if (temporal.exists()) temporal.deleteRecursively()
        }
    }

    /** SHA-256 en minúsculas de lo que salga de [fuente] (exactamente [tamano] bytes; si no, HUELLA). */
    internal fun huella(fuente: InputStream, tamano: Long, cancelado: () -> Boolean = { false }, avance: (Int) -> Unit = {}): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val bloque = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            if (cancelado()) throw CancellationException()
            val n = fuente.read(bloque)
            if (n < 0) break
            total += n
            if (total > tamano) throw ErrorDescarga(MotivoDescarga.HUELLA)
            digest.update(bloque, 0, n)
            avance(n)
        }
        if (total != tamano) throw ErrorDescarga(MotivoDescarga.HUELLA)
        return hex(digest.digest())
    }

    private fun copiarVerificado(fuente: InputStream, destino: File, pieza: Pieza, cancelado: () -> Boolean, avance: (Int) -> Unit) {
        val digest = MessageDigest.getInstance("SHA-256")
        val bloque = ByteArray(64 * 1024)
        var total = 0L
        destino.outputStream().buffered().use { salida ->
            while (true) {
                if (cancelado()) throw CancellationException()
                val n = fuente.read(bloque)
                if (n < 0) break
                total += n
                if (total > pieza.bytes) throw ErrorDescarga(MotivoDescarga.HUELLA)
                digest.update(bloque, 0, n)
                salida.write(bloque, 0, n)
                avance(n)
            }
        }
        if (total != pieza.bytes || hex(digest.digest()) != pieza.sha256) throw ErrorDescarga(MotivoDescarga.HUELLA)
    }

    internal fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it.toInt() and 255) }
}

/** 1.4.0 · Por qué se detuvo la descarga de Parakeet (lo que ve la persona; nunca se registra nada). */
internal enum class MotivoDescarga { RED, SERVIDOR, ESPACIO, HUELLA }

internal class ErrorDescarga(val motivo: MotivoDescarga) : Exception(motivo.name)

/**
 * 1.4.0 · Reglas puras de la descarga (sin red ni Android), para poder probarlas.
 */
internal object ReglasDescarga {
    /** Margen libre que debe quedar además de lo que falta bajar y del modelo ya sacado. */
    const val MARGEN_BYTES = 300L * 1024 * 1024

    /** Solo la dirección exacta del paquete en GitHub. */
    fun inicioPermitido(url: String): Boolean = url == ModeloParakeet.URL

    /**
     * La única redirección aceptada: de github.com a su CDN de descargas, por HTTPS al puerto 443, sin usuario
     * ni contraseña en la dirección y sin «..» en la ruta. La CDN usa parámetros firmados (`?sp=…&sig=…`): se aceptan.
     */
    fun redireccionPermitida(url: String?): Boolean = try {
        val u = URI(requireNotNull(url))
        u.scheme == "https" && u.rawUserInfo == null && (u.port == -1 || u.port == 443) &&
            u.host?.lowercase() in ModeloParakeet.HOSTS_CDN && !(u.rawPath ?: "").contains("..")
    } catch (_: Exception) {
        false
    }

    /** ¿Cabe? Lo que falta del paquete + el modelo sacado (el paquete se borra después) + 300 MB de margen. */
    fun espacioSuficiente(libre: Long, yaBajado: Long, edicion: ModeloParakeet.Edicion = ModeloParakeet.ESPERADA): Boolean =
        libre >= (edicion.paqueteBytes - yaBajado).coerceAtLeast(0) + edicion.bytesModelo + MARGEN_BYTES

    /** Espacio que hace falta, en MB, para decirlo en el aviso. */
    fun mbNecesarios(yaBajado: Long, edicion: ModeloParakeet.Edicion = ModeloParakeet.ESPERADA): Long =
        ((edicion.paqueteBytes - yaBajado).coerceAtLeast(0) + edicion.bytesModelo + MARGEN_BYTES) / (1024 * 1024)

    data class Plan(val desde: Long, val total: Long)

    /**
     * Qué hacer con la respuesta de la CDN. [pedido] es desde qué byte se pidió (0 = desde el principio).
     * - 206 con `Content-Range: bytes N-…/T` y N == [pedido]: seguir desde N.
     * - 200: el servidor manda todo desde cero (se vacía lo que había).
     * - Cualquier otra cosa: SERVIDOR. El total T debe ser el de una edición conocida (si no, HUELLA).
     */
    fun interpretar(
        codigo: Int, contentRange: String?, contentLength: Long, pedido: Long,
        ediciones: List<ModeloParakeet.Edicion> = ModeloParakeet.EDICIONES,
    ): Plan {
        val plan = when (codigo) {
            200 -> if (contentLength > 0) Plan(0, contentLength) else throw ErrorDescarga(MotivoDescarga.SERVIDOR)
            206 -> {
                val m = Regex("""bytes (\d+)-(\d+)/(\d+)""").matchEntire(contentRange?.trim() ?: "")
                    ?: throw ErrorDescarga(MotivoDescarga.SERVIDOR)
                val (inicio, fin, total) = m.destructured
                if (inicio.toLong() != pedido || fin.toLong() != total.toLong() - 1) throw ErrorDescarga(MotivoDescarga.SERVIDOR)
                Plan(pedido, total.toLong())
            }
            else -> throw ErrorDescarga(MotivoDescarga.SERVIDOR)
        }
        if (ediciones.none { it.paqueteBytes == plan.total }) throw ErrorDescarga(MotivoDescarga.HUELLA)
        return plan
    }

    /**
     * 1.4.0 · Al volver a la pantalla, ¿la descarga sigue sola? Solo si la persona la pidió y la pausa no fue por un
     * error que no sea de red, y nunca con una conexión de uso medido (datos del celular): ahí se queda en pausa y
     * «Seguir descargando» vuelve a pasar por la ventana «¿Seguro?», que avisa del gasto.
     */
    fun sigueSola(pedida: Boolean, trabajando: Boolean, listo: Boolean, error: MotivoDescarga?, medida: Boolean): Boolean =
        pedida && !trabajando && !listo && (error == null || error == MotivoDescarga.RED) && !medida

    /** ¿La red de ahora es de uso medido? Si no se puede saber, se trata como medida (no baja nada sola). */
    fun redMedida(contexto: Context): Boolean = try {
        contexto.getSystemService(android.net.ConnectivityManager::class.java).isActiveNetworkMetered
    } catch (_: RuntimeException) {
        true
    }

    /** Porcentaje (0–100) de lo bajado. */
    fun porcentaje(bajado: Long, total: Long): Int = if (total <= 0) 0 else (bajado * 100 / total).toInt().coerceIn(0, 100)
}

/** 1.4.0 · Una respuesta HTTP abierta (GET). Se cierra siempre. */
internal interface RespuestaDescarga : AutoCloseable {
    val codigo: Int
    fun cabecera(nombre: String): String?
    val largo: Long
    val cuerpo: InputStream
    override fun close()
}

/** 1.4.0 · Abre un GET sin seguir redirecciones; [desde] > 0 pide `Range: bytes=desde-`. */
internal fun interface ConectorDescarga {
    fun abrir(url: String, desde: Long): RespuestaDescarga

    /** Corta la conexión abierta (desde otro hilo) para que «Cancelar» no espere los plazos. */
    fun cortar() {}
}

/**
 * 1.4.0 · Baja el paquete a [parcial] (se le añade al final: reanudable). Sigue como mucho UNA redirección, solo
 * de github.com a la CDN ([ReglasDescarga.redireccionPermitida]). Si [cancelado] pasa a verdadero, se detiene con
 * [CancellationException] y deja lo bajado para seguir después. Devuelve la edición que mandó el servidor.
 */
internal class DescargadorPaquete(
    private val conector: ConectorDescarga,
    private val ediciones: List<ModeloParakeet.Edicion> = ModeloParakeet.EDICIONES,
) {
    private fun porTamano(total: Long) = ediciones.firstOrNull { it.paqueteBytes == total }

    fun bajar(parcial: File, cancelado: () -> Boolean, progreso: (Long, Long) -> Unit): ModeloParakeet.Edicion {
        var desde = if (parcial.isFile) parcial.length() else 0L
        // Ya completo de una edición conocida (p. ej. se cortó justo al verificar): no se vuelve a pedir.
        porTamano(desde)?.let { return it }
        if (desde > ediciones.maxOf { it.paqueteBytes }) { parcial.delete(); desde = 0 }
        if (cancelado()) throw CancellationException()
        val primera = conector.abrir(ModeloParakeet.URL, desde)
        val respuesta = if (primera.codigo in REDIRECCIONES) {
            val destino = primera.cabecera("Location")
            primera.close()
            if (!ReglasDescarga.redireccionPermitida(destino)) throw ErrorDescarga(MotivoDescarga.SERVIDOR)
            if (cancelado()) throw CancellationException()
            conector.abrir(checkNotNull(destino), desde)
        } else primera
        respuesta.use { r ->
            if (r.codigo in REDIRECCIONES) throw ErrorDescarga(MotivoDescarga.SERVIDOR)
            // 416: lo pedido ya no existe (el servidor cambió el paquete): se empieza de cero la próxima vez.
            if (r.codigo == 416) { parcial.delete(); throw ErrorDescarga(MotivoDescarga.SERVIDOR) }
            val plan = ReglasDescarga.interpretar(r.codigo, r.cabecera("Content-Range"), r.largo, desde, ediciones)
            val edicion = checkNotNull(porTamano(plan.total))
            var bajado = plan.desde
            java.io.FileOutputStream(parcial, plan.desde > 0).use { salida ->
                val bloque = ByteArray(64 * 1024)
                progreso(bajado, plan.total)
                while (true) {
                    if (cancelado()) throw CancellationException()
                    val n = try { r.cuerpo.read(bloque) } catch (error: java.io.IOException) {
                        if (cancelado()) throw CancellationException()
                        throw ErrorDescarga(MotivoDescarga.RED)
                    }
                    if (n < 0) break
                    if (bajado + n > plan.total) throw ErrorDescarga(MotivoDescarga.SERVIDOR)
                    salida.write(bloque, 0, n)
                    bajado += n
                    progreso(bajado, plan.total)
                }
                salida.fd.sync()
            }
            if (bajado != plan.total) throw ErrorDescarga(MotivoDescarga.RED)
            return edicion
        }
    }

    private companion object { val REDIRECCIONES = setOf(301, 302, 303, 307, 308) }
}
