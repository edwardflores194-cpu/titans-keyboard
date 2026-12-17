package com.titanskeyboard.keyboard

import android.content.Context
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * v0.2.9 · «Mis GIFs». Los GIF que el usuario guarda (desde el menú Compartir de Android o con «Agregar GIF»)
 * viven solo en la carpeta privada de la app (`noBackupFilesDir/mis-gifs`): nunca en la galería, nunca en
 * el almacenamiento compartido, sin copia de seguridad y sin Internet. El tipo se decide por los bytes del
 * archivo (no por el nombre ni por el tipo que declara la otra app) y el nombre lo genera la app con la
 * huella SHA-256 del contenido, así nunca entra el nombre original en la ruta y el mismo GIF no se repite.
 */
enum class TipoGif(val mime: String, val extension: String) {
    GIF("image/gif", "gif"),
    WEBP("image/webp", "webp"),
    /** WhatsApp y otras apps convierten los GIF a video mp4 corto al compartirlos. */
    MP4("video/mp4", "mp4"),
}

object ReglasGifs {
    /** Tope por archivo: 10 MB. */
    const val MAX_BYTES = 10L * 1024 * 1024
    /** Tope de GIF guardados. */
    const val MAX_GIFS = 200
    /** Tope de archivos por cada vez que se comparte o se escoge (el resto se ignora). */
    const val MAX_POR_VEZ = 20
    /** Bytes del principio que bastan para reconocer el tipo. */
    const val CABECERA = 32
    const val CARPETA = "mis-gifs"
    /** Actividad de Titans Keyboard (keyboard-app) con el selector de archivos del sistema. */
    const val ACTIVIDAD_AGREGAR = "com.titanskeyboard.app.AgregarGifActivity"

    /** Marcas de mp4 que se aceptan (sin QuickTime, HEIC ni 3GP: esos no son un GIF convertido). */
    private val MARCAS_MP4 = setOf(
        "isom", "iso2", "iso3", "iso4", "iso5", "iso6", "iso8", "iso9",
        "mp41", "mp42", "avc1", "mp4v", "M4V ", "dash", "MSNV",
    )
    private val NOMBRE = Regex("^g[0-9a-f]{32}\\.(gif|webp|mp4)$")

    /** Reconoce el tipo solo por los bytes. Devuelve null si no es GIF, WebP animado ni mp4. */
    fun detectar(cabecera: ByteArray, largo: Int = cabecera.size): TipoGif? {
        val n = minOf(largo, cabecera.size)
        fun ascii(desde: Int, hasta: Int): String? =
            if (n < hasta) null else String(cabecera, desde, hasta - desde, Charsets.ISO_8859_1)
        val inicio = ascii(0, 6)
        if (inicio == "GIF87a" || inicio == "GIF89a") return TipoGif.GIF
        // WebP animado: RIFF····WEBP, luego el bloque VP8X con la marca de animación (bit 0x02 del byte 20).
        if (ascii(0, 4) == "RIFF" && ascii(8, 12) == "WEBP" && ascii(12, 16) == "VP8X" && n > 20 &&
            cabecera[20].toInt() and 0x02 != 0) return TipoGif.WEBP
        // mp4: caja «ftyp» al principio, de tamaño razonable, con una marca de mp4 conocida.
        if (ascii(4, 8) == "ftyp") {
            val tamano = ((cabecera[0].toLong() and 0xFF) shl 24) or ((cabecera[1].toLong() and 0xFF) shl 16) or
                ((cabecera[2].toLong() and 0xFF) shl 8) or (cabecera[3].toLong() and 0xFF)
            val marca = ascii(8, 12)
            if (tamano in 16..4096 && marca in MARCAS_MP4) return TipoGif.MP4
        }
        return null
    }

    /** Nombre generado por la app: «g» + 32 caracteres de la huella + extensión del tipo real. */
    fun nombre(huellaHex: String, tipo: TipoGif): String {
        require(huellaHex.length >= 32 && huellaHex.all { it in '0'..'9' || it in 'a'..'f' })
        return "g${huellaHex.take(32)}.${tipo.extension}"
    }

    /** Solo los nombres que la app genera son válidos (nada de «..», barras ni nombres de otra app). */
    fun tipoDeNombre(nombre: String?): TipoGif? {
        if (nombre == null || !NOMBRE.matches(nombre)) return null
        return TipoGif.entries.first { nombre.endsWith(".${it.extension}") }
    }

    /**
     * La pestaña GIF y el envío: nunca en contraseñas, PIN, tarjetas ni campos sensibles, nunca en modo privado
     * ni con el teléfono bloqueado, y solo si la app trae «Mis GIFs» (el proveedor de archivos).
     */
    fun mostrar(permiteAyudas: Boolean, privado: Boolean, bloqueado: Boolean, disponible: Boolean): Boolean =
        disponible && permiteAyudas && !privado && !bloqueado

    /**
     * ¿El campo acepta este tipo? Lo dice la app con EditorInfo.contentMimeTypes (puede usar comodines, por
     * ejemplo «image» con asterisco). Sin lista, el campo no acepta contenido: solo texto.
     */
    fun acepta(mimesCampo: Array<String>?, mime: String): Boolean {
        if (mimesCampo.isNullOrEmpty()) return false
        val (tipo, subtipo) = partes(mime) ?: return false
        return mimesCampo.any { declarado ->
            val (t, s) = partes(declarado) ?: return@any false
            (t == "*" || t == tipo) && (s == "*" || s == subtipo)
        }
    }

    /**
     * v0.2.9 (revisión) · ¿Se acepta leer este archivo compartido? Solo «content://» de otra app: nunca file://,
     * http ni otros esquemas, y nunca un proveedor del propio paquete (así otra app no puede usar a Titans
     * Keyboard para copiar sus propios archivos privados: el «ayudante confundido»). [dueno] dice de qué
     * paquete es el proveedor (null si no se sabe; los propios siempre se saben).
     */
    fun origenPermitido(esquema: String?, autoridad: String?, paquete: String, dueno: () -> String?): Boolean {
        if (esquema?.lowercase() != "content") return false
        val limpia = autoridad?.trim()?.lowercase().orEmpty()
        if (limpia.isEmpty() || '@' in limpia) return false // «usuario@autoridad»: otro perfil del teléfono
        val propio = paquete.lowercase()
        if (limpia == propio || limpia.startsWith("$propio.")) return false
        return dueno() != paquete
    }

    /** Lo compartido, ya filtrado: solo orígenes permitidos, sin repetir y con el tope por vez. */
    fun <T> filtrarOrigenes(uris: List<T>, partes: (T) -> Pair<String?, String?>, paquete: String,
                            dueno: (String) -> String?): List<T> =
        uris.filter { uri ->
            val (esquema, autoridad) = partes(uri)
            origenPermitido(esquema, autoridad, paquete) { autoridad?.let(dueno) }
        }.distinct().take(MAX_POR_VEZ)

    /** Proveedor de Mis GIFs: solo «content://<propia>/g/<nombre generado>»; cualquier otra cosa, null. */
    fun nombreDeRuta(autoridad: String?, autoridadPropia: String, segmentos: List<String>): String? {
        if (autoridad != autoridadPropia || segmentos.size != 2 || segmentos[0] != "g") return null
        return segmentos[1].takeIf { tipoDeNombre(it) != null }
    }

    /** El proveedor solo abre en lectura: «r» exacto (ni «rw», ni «w», ni «rwt»). */
    fun modoPermitido(modo: String?): Boolean = modo == "r"

    enum class MotivoNoEnvio { NO_AHORA, NOMBRE, NO_ACEPTA, NO_ACEPTA_VIDEO }

    /**
     * ¿Por qué no se envía? null = se puede. [permitido]: la pestaña GIF se permite aquí (ver [mostrar]: nunca en
     * contraseñas, PIN, campos sensibles, modo privado ni bloqueado). [ocupado]: revisión o dictado en marcha.
     */
    fun motivoNoEnvio(permitido: Boolean, ocupado: Boolean, nombre: String, tipo: TipoGif,
                      mimesCampo: Array<String>?): MotivoNoEnvio? = when {
        !permitido || ocupado -> MotivoNoEnvio.NO_AHORA
        tipoDeNombre(nombre) != tipo -> MotivoNoEnvio.NOMBRE
        !acepta(mimesCampo, tipo.mime) -> if (tipo == TipoGif.MP4) MotivoNoEnvio.NO_ACEPTA_VIDEO else MotivoNoEnvio.NO_ACEPTA
        else -> null
    }

    private fun partes(mime: String): Pair<String, String>? {
        val limpio = mime.substringBefore(';').trim().lowercase()
        val barra = limpio.indexOf('/')
        if (barra <= 0 || barra == limpio.length - 1) return null
        return limpio.substring(0, barra) to limpio.substring(barra + 1)
    }
}

data class GifGuardado(val nombre: String, val tipo: TipoGif, val bytes: Long, val fecha: Long)

enum class ResultadoGif { GUARDADO, YA_ESTABA, MUY_GRANDE, NO_ES_GIF, LLENO, PRIVADO, CANCELADO, ERROR }

/** Cuenta lo que pasó al guardar varios a la vez, para el aviso corto. */
data class ResumenGifs(val resultados: List<ResultadoGif>) {
    val guardados get() = resultados.count { it == ResultadoGif.GUARDADO }
    val yaEstaban get() = resultados.count { it == ResultadoGif.YA_ESTABA }
    val fallidos get() = resultados.count { it != ResultadoGif.GUARDADO && it != ResultadoGif.YA_ESTABA }
    /** El motivo de rechazo más frecuente (para decirlo en el aviso), o null si no hubo rechazos. */
    val motivo: ResultadoGif? get() = resultados
        .filter { it != ResultadoGif.GUARDADO && it != ResultadoGif.YA_ESTABA }
        .groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
}

/** Carpeta privada de «Mis GIFs». Todo su trabajo es de disco: llamarla fuera del hilo principal. */
class AlmacenGifs(val carpeta: File) {
    private val azar = SecureRandom()

    fun lista(): List<GifGuardado> {
        val archivos = carpeta.listFiles() ?: return emptyList()
        return archivos.mapNotNull { archivo ->
            val tipo = ReglasGifs.tipoDeNombre(archivo.name) ?: return@mapNotNull null
            if (!archivo.isFile) return@mapNotNull null
            GifGuardado(archivo.name, tipo, archivo.length(), archivo.lastModified())
        }.sortedWith(compareByDescending<GifGuardado> { it.fecha }.thenBy { it.nombre })
    }

    fun cantidad(): Int = lista().size

    /** El archivo de un GIF guardado, solo si el nombre es uno generado por la app y está dentro de la carpeta. */
    fun archivo(nombre: String?): File? {
        ReglasGifs.tipoDeNombre(nombre) ?: return null
        val archivo = File(carpeta, nombre!!)
        val dentro = try { archivo.canonicalFile.parentFile == carpeta.canonicalFile } catch (_: IOException) { false }
        return archivo.takeIf { dentro && it.isFile }
    }

    /** La ruta de un nombre generado por la app, sin tocar el disco (para pedir la miniatura en segundo plano). */
    fun ruta(nombre: String): File {
        requireNotNull(ReglasGifs.tipoDeNombre(nombre)) { "Nombre no generado por la app" }
        return File(carpeta, nombre)
    }

    /**
     * Copia lo que entra a un temporal mientras cuenta los bytes y calcula la huella; corta al pasar de 10 MB.
     * Luego decide por los bytes si es GIF, WebP animado o mp4, y lo guarda con el nombre generado.
     */
    fun guardar(entrada: InputStream, seguir: () -> Boolean = { true }): ResultadoGif = synchronized(CANDADO) {
        if (!carpeta.isDirectory && !carpeta.mkdirs()) return ResultadoGif.ERROR
        val temporal = File(carpeta, ".tmp-" + java.lang.Long.toHexString(azar.nextLong()))
        try {
            val huella = MessageDigest.getInstance("SHA-256")
            val cabecera = ByteArray(ReglasGifs.CABECERA)
            var enCabecera = 0
            var total = 0L
            temporal.outputStream().use { salida ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val leidos = entrada.read(buffer)
                    if (leidos < 0) break
                    if (!seguir()) return ResultadoGif.CANCELADO // se canceló o se agotó el tiempo
                    total += leidos
                    if (total > ReglasGifs.MAX_BYTES) return ResultadoGif.MUY_GRANDE
                    if (enCabecera < cabecera.size) {
                        val copiar = minOf(leidos, cabecera.size - enCabecera)
                        System.arraycopy(buffer, 0, cabecera, enCabecera, copiar)
                        enCabecera += copiar
                    }
                    huella.update(buffer, 0, leidos)
                    salida.write(buffer, 0, leidos)
                }
            }
            if (!seguir()) return ResultadoGif.CANCELADO
            val tipo = ReglasGifs.detectar(cabecera, enCabecera) ?: return ResultadoGif.NO_ES_GIF
            val hex = huella.digest().joinToString("") { "%02x".format(it.toInt() and 0xFF) }
            val destino = File(carpeta, ReglasGifs.nombre(hex, tipo))
            if (destino.exists()) {
                destino.setLastModified(System.currentTimeMillis()) // vuelve a salir primero
                return ResultadoGif.YA_ESTABA
            }
            if (cantidad() >= ReglasGifs.MAX_GIFS) return ResultadoGif.LLENO
            return if (temporal.renameTo(destino)) ResultadoGif.GUARDADO else ResultadoGif.ERROR
        } catch (_: IOException) {
            return ResultadoGif.ERROR
        } catch (_: SecurityException) {
            return ResultadoGif.ERROR
        } finally {
            temporal.delete()
        }
    }

    fun quitar(nombre: String): Boolean = synchronized(CANDADO) { archivo(nombre)?.delete() == true }

    fun quitarTodos(): Int = synchronized(CANDADO) {
        val nombres = lista().map { it.nombre }
        nombres.count { archivo(it)?.delete() == true }.also {
            // Restos de copias cortadas (temporales) también se van.
            carpeta.listFiles()?.filter { it.name.startsWith(".tmp-") }?.forEach { it.delete() }
        }
    }

    companion object {
        private val CANDADO = Any()
        fun de(contexto: Context): AlmacenGifs = AlmacenGifs(File(contexto.noBackupFilesDir, ReglasGifs.CARPETA))
    }
}
