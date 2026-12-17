package com.titanskeyboard.app

import android.content.Context
import com.titanskeyboard.keyboard.MotorLocal
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import java.util.concurrent.locks.ReentrantLock
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream

/** El modelo se publica en un solo rename, una vez verificados el archivo y los cuatro pesos. */
internal object ModeloNemotron {
    const val VERSION = "sherpa-onnx-nemotron-3.5-asr-streaming-0.6b-560ms-int8-2026-06-11"
    const val URL = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/$VERSION.tar.bz2"
    private const val BYTES = 475271763L
    private const val SHA = "c6bf5e0df765f9d5b43bc9e0536d4b4b3e7d40bdf5ecf13e45f134c51c05ae3a"
    private val archivos = mapOf(
        "decoder.int8.onnx" to (14978075L to "19f9c98fc6d0a2c33a65a43b36fdb2e914c26c0aa9764be3aebc502a1e982fb0"),
        "encoder.int8.onnx" to (657601403L to "012e9321373af99021415e0b0eb3ec827b4be3153be6f30d9b448fe65e896e68"),
        "joiner.int8.onnx" to (9504438L to "4101c7c679a0bc30483794b27a059e34e79232aa2068d78d51231a22c8b0d7ce"),
        "tokens.txt" to (131440L to "729cc103155bafa785f9cd45746cd41cabe97eab7182fc04d594129587958f8a"),
    )
    private val acceso = ReentrantLock()

    private fun carpeta(contexto: Context) = File(contexto.noBackupFilesDir, VERSION)

    fun instalado(contexto: Context): Boolean = completo(carpeta(contexto))

    private fun completo(base: File) = archivos.all { (nombre, control) ->
        File(base, nombre).length() == control.first
    }

    private inline fun <T> exclusivo(accion: () -> T): T {
        check(acceso.tryLock())
        return try { accion() } finally { acceso.unlock() }
    }

    fun <T> abrir(contexto: Context, cargar: (File) -> T): T = exclusivo {
        val base = carpeta(contexto)
        check(completo(base))
        cargar(base)
    }

    fun eliminar(contexto: Context) = exclusivo {
        val destino = carpeta(contexto)
        if (MotorLocal.leer(contexto) == MotorLocal.NEMOTRON) MotorLocal.predeterminado().guardar(contexto)
        check(destino.deleteRecursively())
    }

    fun importar(contexto: Context, entrada: InputStream, porcentaje: (Int) -> Unit) = exclusivo {
        instalar(contexto.noBackupFilesDir, entrada, porcentaje)
    }

    internal fun instalar(base: File, entrada: InputStream, porcentaje: (Int) -> Unit) {
        val destino = File(base, VERSION)
        check(!completo(destino))
        val temporal = File(base, "nemotron-en-preparacion")
        if (temporal.exists()) check(temporal.deleteRecursively())
        check(temporal.mkdir())
        try {
            val paquete = File(temporal, "modelo.tar.bz2")
            val salida = File(temporal, "pesos")
            check(salida.mkdir())
            var procesados = 0L
            var ultimo = -1
            val total = BYTES + archivos.values.sumOf { it.first }
            fun avance(bytes: Int) {
                procesados += bytes
                val actual = (procesados * 100 / total).toInt()
                if (actual != ultimo) {
                    porcentaje(actual)
                    ultimo = actual
                }
            }
            copiarVerificado(entrada, paquete, BYTES, SHA, ::avance)
            // Solo se descomprime el paquete exacto verificado. Nunca se usan rutas del TAR para escribir.
            val pendientes = archivos.toMutableMap()
            paquete.inputStream().buffered().use { fuente ->
                TarArchiveInputStream(BZip2CompressorInputStream(fuente)).use { tar ->
                    while (pendientes.isNotEmpty()) {
                        val dato = requireNotNull(tar.nextEntry)
                        val nombre = pendientes.keys.firstOrNull { dato.name == "$VERSION/$it" } ?: continue
                        val (tamano, huella) = pendientes.getValue(nombre)
                        require(dato.isFile && dato.size == tamano)
                        copiarVerificado(tar, File(salida, nombre), tamano, huella, ::avance)
                        pendientes.remove(nombre)
                    }
                }
            }
            if (Thread.currentThread().isInterrupted) throw CancellationException()
            check(completo(salida))
            if (destino.exists()) check(destino.deleteRecursively())
            Files.move(salida.toPath(), destino.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } finally {
            temporal.deleteRecursively()
        }
    }

    private fun copiarVerificado(
        fuente: InputStream, destino: File, tamano: Long, sha: String, avance: (Int) -> Unit,
    ) {
        val digest = MessageDigest.getInstance("SHA-256")
        val bloque = ByteArray(64 * 1024)
        var total = 0L
        destino.outputStream().use { salida ->
            while (true) {
                if (Thread.currentThread().isInterrupted) throw CancellationException()
                val leidos = fuente.read(bloque)
                if (leidos < 0) break
                require(leidos > 0 && total + leidos <= tamano)
                digest.update(bloque, 0, leidos)
                salida.write(bloque, 0, leidos)
                total += leidos
                avance(leidos)
            }
        }
        require(total == tamano && digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) } == sha)
    }
}
