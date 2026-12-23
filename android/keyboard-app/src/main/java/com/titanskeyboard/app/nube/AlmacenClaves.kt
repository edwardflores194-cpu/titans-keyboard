package com.titanskeyboard.app.nube

import android.annotation.SuppressLint
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Cifra y descifra bytes. En el teléfono: AES-GCM con una llave que vive en Android Keystore. */
interface Cifrador {
    fun cifrar(claro: ByteArray): ByteArray
    fun descifrar(datos: ByteArray): ByteArray
}

/** Un lugar privado de texto (en el teléfono: SharedPreferences privadas, excluidas de copias). */
interface Cajon {
    fun leer(nombre: String): String?
    fun guardar(nombre: String, valor: String?)
}

@SuppressLint("ApplySharedPref")
class CajonPreferencias(private val preferencias: SharedPreferences) : Cajon {
    override fun leer(nombre: String): String? = preferencias.getString(nombre, null)
    override fun guardar(nombre: String, valor: String?) {
        // commit (no apply): la clave queda escrita antes de decir «Guardada».
        preferencias.edit().apply { if (valor == null) remove(nombre) else putString(nombre, valor) }.commit()
    }
}

/**
 * 1.5.0 · Para qué es una clave. TEXTO: la de la tarjeta, la de siempre. BUSCAR: la opcional «Clave solo para buscar» de
 * «Hablar y buscar», para separar el gasto (y el tope que la persona ponga en la página del proveedor).
 */
enum class UsoClave { TEXTO, BUSCAR }

/**
 * v0.2.5 · Las claves de los proveedores. Solo se guardan cifradas; en claro existen únicamente en
 * memoria mientras dura un pedido. Nunca se muestran completas (solo [mascara]), nunca van a
 * registros ni a mensajes de error. Si Android pierde la llave (p. ej. tras restaurar el teléfono),
 * la clave guardada ya no se puede leer: ese proveedor no cuenta como listo y la pantalla y el panel
 * piden «Vuelve a pegar tus claves».
 */
class AlmacenClaves(private val cifrador: Cifrador, private val cajon: Cajon) {
    /** Resultado de guardar una clave. */
    enum class Guardado { GUARDADA, MALA, ERROR }

    /**
     * Para comprobar una sola vez si cada clave guardada se puede leer (la llave de Android sigue ahí).
     * Se recuerda por el dato cifrado, así que una clave nueva se vuelve a comprobar.
     */
    private val legibles = ConcurrentHashMap<String, Boolean>()

    fun guardar(proveedor: ProveedorNube, clave: String, uso: UsoClave = UsoClave.TEXTO): Boolean =
        guardarClave(proveedor, clave, uso) == Guardado.GUARDADA

    /**
     * Guarda la clave cifrada. MALA si no parece una clave; ERROR si Android no pudo cifrarla (p. ej. un
     * fallo del Keystore): no se cae la pantalla, no se guarda nada y la clave no aparece en ningún aviso.
     */
    fun guardarClave(proveedor: ProveedorNube, clave: String, uso: UsoClave = UsoClave.TEXTO): Guardado {
        if (uso == UsoClave.BUSCAR && proveedor !in ProveedorNube.CON_CLAVE_BUSCAR) return Guardado.MALA
        val limpia = clave.trim()
        if (!valida(limpia)) return Guardado.MALA
        val datos = try {
            cifrador.cifrar(limpia.toByteArray(Charsets.UTF_8))
        } catch (_: Exception) {
            return Guardado.ERROR
        }
        cajon.guardar(nombre(proveedor, uso), Base64.getEncoder().encodeToString(datos))
        legibles.clear()
        return Guardado.GUARDADA
    }

    /** v0.2.6: ¿hay alguna clave guardada? Solo mira si existe; no descifra nada. */
    fun hayAlguna(): Boolean = ProveedorNube.entries.any { p -> UsoClave.entries.any { guardada(p, it) } }

    /** 1.5.0: ¿hay algo guardado, se pueda leer o no? No descifra nada. */
    fun guardada(proveedor: ProveedorNube, uso: UsoClave): Boolean = cajon.leer(nombre(proveedor, uso)) != null

    /**
     * 1.5.0 · Con qué clave va este proveedor en «Hablar y buscar»: la suya si la tiene; si no, la de su tarjeta. Una clave de
     * buscar que ya no se puede leer sigue contando: no se gasta de la otra sin que la persona lo sepa.
     */
    fun usoHablar(proveedor: ProveedorNube): UsoClave = if (guardada(proveedor, UsoClave.BUSCAR)) UsoClave.BUSCAR else UsoClave.TEXTO

    fun leer(proveedor: ProveedorNube, uso: UsoClave = UsoClave.TEXTO): String? {
        val guardado = cajon.leer(nombre(proveedor, uso)) ?: return null
        val clave = descifrar(guardado)
        legibles[nombre(proveedor, uso) + "\n" + guardado] = clave != null
        return clave
    }

    private fun descifrar(guardado: String): String? = try {
        String(cifrador.descifrar(Base64.getDecoder().decode(guardado)), Charsets.UTF_8).ifBlank { null }
    } catch (_: Exception) {
        null
    }

    /** Hay una clave guardada y se puede leer (se comprueba una vez y se recuerda; rápido para mirarlo a menudo). */
    fun hay(proveedor: ProveedorNube, uso: UsoClave = UsoClave.TEXTO): Boolean = legible(proveedor, uso) == true

    /** Hay una clave guardada, pero ya no se puede leer (Android perdió la llave): hay que volver a pegarla. */
    fun ilegible(proveedor: ProveedorNube, uso: UsoClave = UsoClave.TEXTO): Boolean = legible(proveedor, uso) == false

    /** null: no hay clave guardada. */
    private fun legible(proveedor: ProveedorNube, uso: UsoClave): Boolean? {
        val guardado = cajon.leer(nombre(proveedor, uso)) ?: return null
        return legibles.getOrPut(nombre(proveedor, uso) + "\n" + guardado) { descifrar(guardado) != null }
    }

    fun borrar(proveedor: ProveedorNube, uso: UsoClave = UsoClave.TEXTO) {
        cajon.guardar(nombre(proveedor, uso), null)
        legibles.clear()
    }

    /** «•••• abcd» (las 4 últimas letras), o null si no hay clave. */
    fun mascara(proveedor: ProveedorNube, uso: UsoClave = UsoClave.TEXTO): String? {
        val clave = leer(proveedor, uso) ?: return null
        return if (clave.length >= 16) "•••• " + clave.takeLast(4) else "••••"
    }

    private fun nombre(proveedor: ProveedorNube, uso: UsoClave) =
        (if (uso == UsoClave.BUSCAR) "clave_buscar_" else "clave_") + proveedor.name.lowercase()

    companion object {
        /** Una clave: sin espacios ni saltos, de 8 a 512 caracteres visibles. */
        fun valida(clave: String): Boolean = clave.length in 8..512 && clave.all { it in '!'..'~' }
    }
}

/** AES-256-GCM con la llave en Android Keystore (no se puede sacar del teléfono). */
class CifradorKeystore(private val alias: String = "titans_teclado_claves") : Cifrador {
    private fun llave(): SecretKey {
        val almacen = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (almacen.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generador = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generador.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generador.generateKey()
    }

    override fun cifrar(claro: ByteArray): ByteArray {
        val cifra = Cipher.getInstance("AES/GCM/NoPadding")
        cifra.init(Cipher.ENCRYPT_MODE, llave())
        val iv = cifra.iv
        val datos = cifra.doFinal(claro)
        return byteArrayOf(iv.size.toByte()) + iv + datos
    }

    override fun descifrar(datos: ByteArray): ByteArray {
        val largo = datos[0].toInt()
        require(largo in 12..16 && datos.size > 1 + largo) { "Datos no válidos" }
        val cifra = Cipher.getInstance("AES/GCM/NoPadding")
        cifra.init(Cipher.DECRYPT_MODE, llave(), GCMParameterSpec(128, datos, 1, largo))
        return cifra.doFinal(datos, 1 + largo, datos.size - 1 - largo)
    }
}
