package com.titanskeyboard.keyboard

import android.app.Application
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * v0.2.7 · Lo que el teclado usa para sugerir: el diccionario grande, el motor «mi manera de escribir»
 * y la memoria personal de siempre. El texto escrito nunca se guarda entero ni sale del teléfono.
 */
internal class MotorPrediccion(private val contexto: Context) {
    val manera: AlmacenManera by lazy { AlmacenManera.de(contexto) }

    /** [personales] son las entradas de la memoria del usuario; [respaldo], lo de siempre si el diccionario aún carga. */
    fun completar(
        palabra: String,
        idioma: Idioma,
        correccion: String?,
        personales: List<String>,
        corregida: ResultadoCorreccion? = null,
        respaldo: () -> List<String>,
    ): List<String> {
        val diccionario = DiccionarioGrande.de(contexto, idioma)
        val delDiccionario = diccionario?.completar(palabra) ?: respaldo()
        val lista = Prediccion.completar(palabra, correccion, manera.completar(palabra), personales, delDiccionario)
        // v1.0.3: la corrección del corrector (sin Internet ni IA) entra como primera opción cuando hace falta.
        return Prediccion.conCorreccion(lista, corregida, palabra, correccion != null)
    }

    /**
     * v1.0.3 · Corrector de palabras mal escritas (sin Internet ni IA). Usa los dos diccionarios (para no
     * «corregir» palabras del otro idioma), las palabras propias del usuario y los pares de contexto.
     * Mientras los diccionarios cargan devuelve [ResultadoCorreccion.NADA].
     */
    fun corregir(palabra: String, anterior: String?, alInicio: Boolean, idioma: Idioma, personales: List<String>): ResultadoCorreccion {
        val lexicos = HashMap<String, LexicoCorrector>()
        for (i in Idioma.entries) DiccionarioGrande.corrector(contexto, i)?.let { lexicos[i.name.lowercase()] = it }
        if (lexicos[idioma.name.lowercase()] == null) return ResultadoCorreccion.NADA
        // Lo que está en la memoria personal del usuario nunca se corrige.
        if (personales.any { it.equals(palabra, ignoreCase = true) }) return ResultadoCorreccion(emptyList(), false, true)
        val propias = manera.propias()
        return CorrectorPalabras.corregir(
            palabra, anterior, idioma.name.lowercase(), lexicos, propias,
            pares = { a -> manera.siguientes(a) + SiguientesBase.para(a, idioma) },
            alInicioDeOracion = alInicio,
        )
    }

    fun siguientes(anterior: String, idioma: Idioma, mayuscula: Boolean): List<String> =
        Prediccion.siguientes(manera.siguientes(anterior), SiguientesBase.para(anterior, idioma), mayuscula)

    /** Carga el diccionario en segundo plano antes de la primera tecla. */
    fun precargar(idioma: Idioma) {
        DiccionarioGrande.de(contexto, idioma)
    }

    /**
     * 1.3.0 · Carga los dos diccionarios (es y en) en segundo plano, primero el del idioma en uso. Así cambiar de
     * idioma no deja la barra vacía mientras carga. [listo] corre en el hilo del diccionario cuando terminó lo pedido.
     */
    fun precargarTodos(primero: Idioma, listo: (() -> Unit)? = null) {
        DiccionarioGrande.de(contexto, primero)
        // 1.3.0 (revisión): [listo] va justo después del idioma en uso, sin esperar al otro.
        listo?.let { DiccionarioGrande.despues(it) }
        for (i in Idioma.entries) if (i != primero) DiccionarioGrande.de(contexto, i)
    }

    /** 1.3.0 · ¿Ya está cargado el diccionario grande de [idioma]? (para el diagnóstico). */
    fun diccionarioListo(idioma: Idioma): Boolean = DiccionarioGrande.listo(idioma)
}

/** Carga perezosa de `assets/diccionario/palabras-<idioma>.txt`, en un hilo aparte (nunca en la tecla). */
internal object DiccionarioGrande {
    private val cargados = ConcurrentHashMap<Idioma, LexicoGrande>()
    fun listo(idioma: Idioma): Boolean = cargados.containsKey(idioma)

    /** Solo para las pruebas: olvida lo cargado de [idioma]. */
    internal fun olvidarParaPruebas(idioma: Idioma) {
        cargados.remove(idioma); correctores.remove(idioma); pedidos.remove(idioma)
    }

    /** Corre [accion] en el hilo del diccionario, después de lo que ya estaba pedido. */
    fun despues(accion: () -> Unit) {
        hilo.execute { try { accion() } catch (_: Exception) { } }
    }

    /** v1.0.3: el índice del corrector se arma en este mismo hilo, justo después del diccionario. */
    private val correctores = ConcurrentHashMap<Idioma, LexicoCorrector>()
    private val pedidos = ConcurrentHashMap.newKeySet<Idioma>()
    private val hilo = Executors.newSingleThreadExecutor { r -> Thread(r, "titans-diccionario").apply { isDaemon = true } }

    fun de(contexto: Context, idioma: Idioma): LexicoGrande? {
        val app = contexto.applicationContext
        return pedir(idioma) {
            val nombre = "diccionario/palabras-" + idioma.name.lowercase() + ".txt"
            app.assets.open(nombre).use { it.readBytes() }.decodeToString()
        }
    }

    /** 1.3.0 · Igual que [de], con la lectura aparte (así se prueba sin teléfono). */
    internal fun pedir(idioma: Idioma, leer: () -> String): LexicoGrande? {
        cargados[idioma]?.let { return it }
        if (pedidos.add(idioma)) {
            hilo.execute {
                try {
                    val texto = leer()
                    cargados[idioma] = LexicoGrande.desdeTexto(texto)
                    try { correctores[idioma] = LexicoCorrector.desdeTexto(texto) } catch (_: Throwable) { } // sin índice: sin corrector
                } catch (_: Exception) {
                    // Sin diccionario se sigue con la lista corta de siempre; se puede reintentar luego.
                    pedidos.remove(idioma)
                }
            }
        }
        return null
    }

    /** v1.0.3: el índice del corrector de [idioma] si ya está listo (si no, pide cargarlo y devuelve null). */
    fun corrector(contexto: Context, idioma: Idioma): LexicoCorrector? {
        correctores[idioma]?.let { return it }
        de(contexto, idioma)
        return correctores[idioma]
    }
}

/**
 * Guarda el motor «mi manera de escribir» cifrado (AES-GCM con una llave de Android Keystore que nunca sale
 * del teléfono), en `noBackupFilesDir` (fuera de la copia de seguridad), sin Internet y sin registros.
 * Todo pasa en un solo hilo, así un borrado nunca se cruza con un guardado. Se guarda unos segundos
 * después del último cambio, no en cada tecla.
 */
class AlmacenManera private constructor(private val app: Application) {
    private val disco = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "titans-manera").apply { isDaemon = true } }
    private val archivo = AtomicFile(File(app.noBackupFilesDir, "manera-v1.bin"))
    private val preferencias = app.getSharedPreferences("titans_keyboard", Context.MODE_PRIVATE)
    @Volatile private var modelo: ManeraDeEscribir? = null
    @Volatile private var noSePudoLeer = false
    private var pendiente: ScheduledFuture<*>? = null

    init {
        if (encendido) disco.execute { cargar() }
    }

    /** De fábrica encendido (aprende solo); se apaga en su pantalla. */
    val encendido: Boolean get() = preferencias.getBoolean(CLAVE_ENCENDIDO, true)

    internal fun registrar(escrita: ExtraerPalabras.Escrita) {
        if (!encendido) return
        disco.execute {
            if (!encendido) return@execute
            val m = cargar() ?: return@execute
            val cambio = synchronized(m) { m.registrar(escrita.palabra, escrita.anterior, escrita.alInicio, hoy()) }
            if (cambio) programarGuardado()
        }
    }

    internal fun completar(prefijo: String): List<String> {
        if (!encendido) return emptyList()
        val m = modelo ?: return emptyList()
        return synchronized(m) { m.completar(prefijo) }
    }

    internal fun siguientes(anterior: String): List<String> {
        if (!encendido) return emptyList()
        val m = modelo ?: return emptyList()
        return synchronized(m) { m.siguientes(anterior) }
    }

    /**
     * v1.0.3: las palabras aprendidas (las que llegaron al umbral), para que el corrector no las toque y
     * las proponga. Se arma de nuevo como mucho cada [CADA_PROPIAS_MS] y se reutiliza la misma lista.
     */
    @Volatile private var propiasCache: Pair<Long, Set<String>> = 0L to emptySet()

    internal fun propias(): Set<String> {
        if (!encendido) return emptySet()
        val m = modelo ?: return emptySet()
        val ahora = System.currentTimeMillis()
        val (cuando, lista) = propiasCache
        if (ahora - cuando < CADA_PROPIAS_MS) return lista
        val nueva = synchronized(m) { m.aprendidas().mapTo(HashSet()) { it.forma } }
        propiasCache = ahora to nueva
        return nueva
    }

    /** Lo que ve la pantalla: copia de las palabras aprendidas (no los pares). */
    internal class Vista(
        val encendido: Boolean,
        val palabras: List<ManeraDeEscribir.Palabra>,
        val enObservacion: Int,
        val pares: Int,
        val error: Boolean,
    )

    internal fun consultar(recibir: (Vista) -> Unit) {
        disco.execute {
            val m = cargar()
            val vista = if (m == null) Vista(encendido, emptyList(), 0, 0, true)
                else synchronized(m) { Vista(encendido, m.aprendidas(), m.enObservacion(), m.cantidadPares, false) }
            app.mainExecutor.execute { recibir(vista) }
        }
    }

    internal fun olvidar(palabra: String, listo: (Boolean) -> Unit) {
        disco.execute {
            val m = cargar()
            val ok = try {
                if (m != null && synchronized(m) { m.olvidar(palabra) }) guardarAhora()
                m != null
            } catch (_: Exception) { false }
            app.mainExecutor.execute { listo(ok) }
        }
    }

    /** «Borrar todo lo aprendido»: borra el archivo y la llave. Lo que aún no se había guardado, también. */
    internal fun borrarTodo(listo: (Boolean) -> Unit) {
        disco.execute {
            val ok = try {
                pendiente?.cancel(false)
                pendiente = null
                modelo?.let { synchronized(it) { it.borrarTodo() } }
                modelo = ManeraDeEscribir()
                noSePudoLeer = false
                archivo.delete()
                check(!archivo.baseFile.exists())
                almacen().deleteEntry(ALIAS)
                true
            } catch (_: Exception) { false }
            app.mainExecutor.execute { listo(ok) }
        }
    }

    /** Apagado: no se aprende ni se sugiere nada aprendido. Lo pendiente (aprendido mientras estaba encendido) se guarda ya. */
    internal fun encender(valor: Boolean, listo: () -> Unit) {
        preferencias.edit().putBoolean(CLAVE_ENCENDIDO, valor).commit()
        disco.execute {
            if (pendiente != null) {
                pendiente?.cancel(false)
                pendiente = null
                try { guardarAhora() } catch (_: Exception) { }
            }
            if (valor) cargar()
            app.mainExecutor.execute(listo)
        }
    }

    private fun cargar(): ManeraDeEscribir? {
        modelo?.let { return it }
        if (noSePudoLeer) return null
        return try {
            leer().also { modelo = it }
        } catch (_: Exception) {
            // Un fallo de Keystore no autoriza a reemplazar lo guardado por una lista vacía.
            noSePudoLeer = true
            null
        }
    }

    private fun programarGuardado() {
        pendiente?.cancel(false)
        pendiente = disco.schedule({
            pendiente = null
            try { guardarAhora() } catch (_: Exception) { }
        }, ESPERA_GUARDAR_MS, TimeUnit.MILLISECONDS)
    }

    private fun leer(): ManeraDeEscribir {
        val bytes = try {
            archivo.readFully()
        } catch (error: java.io.FileNotFoundException) {
            if (archivo.baseFile.exists()) throw error
            return ManeraDeEscribir()
        }
        require(bytes.size in (IV + 16)..MAXIMO_BYTES)
        val cifrador = Cipher.getInstance(CIFRADO)
        val clave = almacen().getKey(ALIAS, null) as SecretKey
        cifrador.init(Cipher.DECRYPT_MODE, clave, GCMParameterSpec(128, bytes, 0, IV))
        val claro = cifrador.doFinal(bytes, IV, bytes.size - IV)
        return try { ManeraDeEscribir.desdeTexto(claro.decodeToString()) } finally { claro.fill(0) }
    }

    private fun guardarAhora() {
        val m = modelo ?: return
        val claro = synchronized(m) { m.aTexto() }.encodeToByteArray()
        val cifrador = Cipher.getInstance(CIFRADO)
        val cifrado = try {
            val clave = almacen().getKey(ALIAS, null) as? SecretKey ?: generarClave()
            cifrador.init(Cipher.ENCRYPT_MODE, clave)
            check(cifrador.iv.size == IV)
            cifrador.doFinal(claro)
        } finally {
            claro.fill(0)
        }
        val salida = archivo.startWrite()
        try {
            salida.write(cifrador.iv)
            salida.write(cifrado)
            archivo.finishWrite(salida)
        } catch (error: Exception) {
            archivo.failWrite(salida)
            throw error
        }
    }

    private fun almacen() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun generarClave(): SecretKey {
        val generador = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generador.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build(),
        )
        return generador.generateKey()
    }

    private fun hoy(): Int = (System.currentTimeMillis() / 86_400_000L).toInt()

    companion object {
        const val CLAVE_ENCENDIDO = "manera.aprender"
        private const val ALIAS = "titans.teclado.manera.v1"
        private const val CIFRADO = "AES/GCM/NoPadding"
        private const val IV = 12
        private const val MAXIMO_BYTES = 1_000_000
        private const val ESPERA_GUARDAR_MS = 4_000L
        private const val CADA_PROPIAS_MS = 30_000L
        @Volatile private var compartida: AlmacenManera? = null

        fun de(contexto: Context): AlmacenManera =
            compartida ?: synchronized(this) {
                compartida ?: AlmacenManera(contexto.applicationContext as Application).also { compartida = it }
            }
    }
}
