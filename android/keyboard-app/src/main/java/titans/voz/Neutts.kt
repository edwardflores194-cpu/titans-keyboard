package titans.voz

import android.content.Context
import org.json.JSONArray
import java.io.File
import java.io.IOException
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

// 1.6.0 · El puente con NeuTTS. El paquete, [Neutts] y [Oido] no se pueden cambiar de nombre: la
// biblioteca nativa ya compilada los busca así. Aquí no hay altavoz ni pantalla: solo crea el audio, en el proceso «:voz».

const val HZ_VOZ = 24000

/** Lo que recibe el audio a medida que nace. Devuelve false para parar. */
fun interface Oido { fun llega(x: FloatArray): Boolean }

/** Las funciones nativas de libtitansneutts.so. */
object Neutts {
    external fun abrir(modelo: String, sonido: String, datos: String): Long
    external fun voz(modelo: Long, archivo: String, dice: ByteArray, idioma: String): Long
    external fun hablar(modelo: Long, voz: Long, texto: ByteArray, idioma: String, semilla: Long, oido: Oido)
    external fun cerrarVoz(voz: Long)
    external fun cerrar(modelo: Long)
    external fun informes(): Int
}

/** No hay sitio para sacar el modelo de la APK. */
class SinEspacio : IOException()

private class VozLocal(val nombre: String, val archivo: String, val dice: String, val quiebre: Double)

/**
 * 1.6.0 · Los dos primeros trozos se quedan con la primera toma: del primero se espera el arranque, y el segundo tiene que estar
 * listo antes de que ese, que es corto, termine.
 */
internal fun admiteOtraToma(numero: Int) = numero >= 2

/** ¿Vale la pena otra toma? Solo si salió quebrada y el teléfono crea al menos 4 veces más rápido de lo que se habla. */
internal fun repetir(quiebre: Double, limite: Double, segundosDeVoz: Double, segundosDeCrear: Double) =
    quiebre > limite && segundosDeVoz >= 4 * segundosDeCrear

/**
 * El modelo quita lo que va entre corchetes. Aquí se cambian por paréntesis antes de partir, para que no se pierda nada de
 * lo que la persona quiere oír.
 */
fun trozosParaLeer(texto: String): List<String> = trozos(texto.replace('[', '(').replace(']', ')'))

/**
 * Parte el texto para el modelo, que dice hasta 30 s cada vez. Junta frases seguidas: suenan mas ligadas que una por una.
 *
 * 1.6.0 · El primer trozo es corto ([PRIMERO_MINIMO] letras o poco mas, cortado en una pausa del texto) para empezar a hablar
 * pronto. Los siguientes crecen de a poco: mientras suena uno hay tiempo de crear el que sigue y no queda un silencio en
 * medio. Nunca se pierde ni se parte una palabra.
 *
 * 1.6.0 · Antes crecían al doble y el segundo tardaba en crearse más de lo que duraba el primero. Ahora cada uno mide como mucho
 * lo que el primero más una parte ([HOLGURA]) de todo lo dicho hasta ahí, que es lo que el teléfono lleva adelantado: sale
 * cerca de 1,4 veces el anterior, y un trozo que quedó corto no obliga a que los demás también lo sean.
 */
fun trozos(texto: String, junto: Int = 230, tope: Int = 330): List<String> {
    val cola = ArrayDeque(
        texto.replace(Regex("\\[[^]]*]"), " ").replace(Regex("[ \\t]+"), " ").split(Regex("\\s*\\n+\\s*"))
            .flatMap(::frases).map { it.trim() }.filter(::seLee).map(::conFinal),
    )
    if (cola.isEmpty()) return emptyList()
    val r = ArrayList<String>()
    r += primero(cola, tope)
    while (cola.isNotEmpty()) {
        val largo = (r[0].length + HOLGURA * r.sumOf { it.length }).toInt().coerceIn(SEGUNDO_MINIMO, tope)
        var trozo = cola.removeFirst()
        if (trozo.length > largo) {
            val c = corte(trozo, largo)
            val resto = trozo.substring(c).trim()
            // Lo que queda no se deja en una o dos palabras sueltas, si cabe entero.
            if (resto.length >= RESTO_MINIMO || trozo.length > tope) {
                r += conComa(trozo.substring(0, c))
                if (seLee(resto)) cola.addFirst(resto)
                continue
            }
        }
        while (cola.isNotEmpty() && trozo.length + cola.first().length < minOf(largo, junto)) trozo += " " + cola.removeFirst()
        r += trozo
    }
    return r
}

/** Un saludo completo («Hola, buenas tardes.») se dice solo antes que partir la frase que sigue por donde no hay pausa. */
private const val FRASE_MINIMA = 18
/** Menos letras que estas sonarian a palabra suelta. */
private const val PRIMERO_MINIMO = 25
/** Hasta aqui se espera una coma o un punto; si no hay, se corta en un espacio. */
private const val PRIMERO_MAXIMO = 80
private const val SEGUNDO_MINIMO = 45
/** Con esto, un teléfono que crea la voz en 0,7 veces lo que dura (o menos) no deja silencios. */
private const val HOLGURA = .4
private const val RESTO_MINIMO = 12

private fun seLee(s: String) = s.any { it.isLetterOrDigit() }
private fun conFinal(s: String) = if (s.last() in ".!?…") s else s.trimEnd(',', ';', ':', ' ') + "."
private fun conComa(s: String) = s.trim(',', ';', ':', ' ', '—', '–') + "," // con coma: la idea sigue

/** «Sr.», «EE.»…: ese punto no termina la frase. */
private val abreviatura = Regex("(?:^|[ (¿¡])(?:sr|sra|srta|sres|srs|dr|dra|dres|lic|ing|prof|ud|uds|vd|vds|av|avda|ave|blvd|apto|apt|" +
    "ee|uu|núm|nro|tel|pág|págs|art|ej|mr|mrs|ms|\\p{L})\\.$", RegexOption.IGNORE_CASE)

/** Las frases de un renglón. Lo que sigue a una abreviatura es la misma frase: «apto. 3» no se separa. */
private fun frases(renglon: String): List<String> {
    val r = ArrayList<String>()
    for (f in renglon.split(Regex("(?<=[.!?…])\\s+"))) {
        val antes = r.lastOrNull()
        if (antes != null && abreviatura.containsMatchIn(antes)) r[r.size - 1] = "$antes $f" else r += f
    }
    return r
}

/** Saca de [cola] lo primero que se va a decir y deja ahi lo demas. */
private fun primero(cola: ArrayDeque<String>, tope: Int): String {
    var junto = ""
    while (cola.isNotEmpty()) {
        val frase = cola.removeFirst()
        val desde = if (junto.isEmpty()) 0 else junto.length + 1
        junto = if (junto.isEmpty()) frase else "$junto $frase"
        // Solo dentro de la frase que se acaba de sumar: las de antes eran demasiado cortas.
        val c = pausaPronta(junto, maxOf(desde, PRIMERO_MINIMO)) ?: if (junto.length > PRIMERO_MAXIMO) {
            if (desde > FRASE_MINIMA && !abreviatura.containsMatchIn(junto.substring(0, desde - 1))) {
                cola.addFirst(frase)
                return junto.substring(0, desde - 1)
            }
            espacioNatural(junto, PRIMERO_MINIMO, PRIMERO_MAXIMO - 10) ?: junto.indexOf(' ', PRIMERO_MAXIMO - 10).takeIf { it in 1..tope }
        } else null
        if (c != null) {
            val resto = junto.substring(c).trim(' ', '—', '–')
            if (seLee(resto)) cola.addFirst(resto)
            return conComa(junto.substring(0, c))
        }
        if (junto.length > tope) {
            // Una sola «palabra» enorme (un enlace): ahí no hay más remedio que partirla.
            val fin = corte(junto, tope)
            junto.substring(fin).trim().takeIf(::seLee)?.let(cola::addFirst)
            return junto.substring(0, fin)
        }
        if (junto.length >= PRIMERO_MINIMO && !abreviatura.containsMatchIn(junto)) return junto
    }
    return junto
}

/** La primera coma o pausa parecida desde [minimo], o null si queda lejos o dejaria casi nada detras. */
private fun pausaPronta(s: String, minimo: Int): Int? =
    (minimo..minOf(PRIMERO_MAXIMO, s.length - RESTO_MINIMO)).firstOrNull { c ->
        s[c] == ' ' && (s[c - 1] in ",;:" || s[c + 1] == '(' || s[c + 1] in "—–")
    }

/** Donde se toma aire al hablar sin comas: antes de «que», «y», «porque»… */
private val enlaces = setOf("y", "e", "o", "u", "ni", "pero", "porque", "que", "si", "cuando", "como", "donde", "aunque", "para")
/** Con estas no se termina un trozo: piden la palabra que sigue. */
private val abiertas = enlaces + setOf("a", "al", "ante", "con", "de", "del", "desde", "en", "entre", "hasta", "por", "sin", "sobre", "el", "la", "los",
    "las", "lo", "un", "una", "unos", "unas", "mi", "mis", "tu", "tus", "su", "sus", "se", "me", "te", "le", "les", "nos", "no", "muy", "más")

/** El «a. m.» (o «am») de una hora. */
private val hora = Regex("[ap]\\.? ?m\\b", RegexOption.IGNORE_CASE)
/** «8 | am», «302 | 555», «50 | %», «$ | 500»: ahí no se corta. */
private fun parteCifra(s: String, i: Int) =
    s[i - 1] == '$' || (s[i - 1].isDigit() && (s[i + 1].isDigit() || s[i + 1] == '%' || hora.matchesAt(s, i + 1)))

/** El mejor espacio para cortar entre [desde] y [hasta], o null si no hay ninguno. */
private fun espacioNatural(s: String, desde: Int, hasta: Int): Int? {
    fun palabraEn(i: Int) = s.substring(i).takeWhile { it.isLetterOrDigit() }.lowercase()
    fun palabraAntes(i: Int) = s.substring(0, i).takeLastWhile { it.isLetterOrDigit() }.lowercase()
    val espacios = (desde..minOf(hasta, s.length - RESTO_MINIMO)).filter { s[it] == ' ' && !parteCifra(s, it) }
    val buenos = espacios.filter { palabraAntes(it) !in abiertas && !abreviatura.containsMatchIn(s.substring(0, it)) }
    return buenos.lastOrNull { palabraEn(it + 1) in enlaces } ?: buenos.lastOrNull()
        ?: espacios.lastOrNull { !abreviatura.containsMatchIn(s.substring(0, it)) }
}

/** Donde partir una frase que no cabe en [largo]: en su ultima coma, si no queda muy atras; si no, en el mejor espacio. */
private fun corte(s: String, largo: Int): Int {
    // En los trozos cortos, la coma no puede dejar casi nada: el que sigue no tendría tiempo de crearse.
    val pausa = (largo - 1 downTo maxOf(largo / 3, minOf(PRIMERO_MINIMO, largo - 1))).firstOrNull { s[it] == ' ' && s[it - 1] in ",;:" }
    val espacio = pausa ?: espacioNatural(s, largo / 2, largo - 1) ?: espacioNatural(s, RESTO_MINIMO, largo - 1)
        ?: espacioNatural(s, largo, 330) ?: s.lastIndexOf(' ', largo - 1).takeIf { it > 0 } ?: s.indexOf(' ', largo).takeIf { it in 1..330 }
    return espacio ?: minOf(largo.coerceAtLeast(330), s.length)
}

/**
 * Cuanto se quiebra la voz justo antes de las pausas, de 0 a 100. Busca momentos con voz donde el tono se pierde o cae de golpe.
 * Las eses y efes no cuentan. En una voz grave es normal que salga alto: por eso cada voz trae su limite.
 */
fun quiebre(y: FloatArray): Double {
    val x = FloatArray(y.size / 3) { (y[it * 3] + y[it * 3 + 1] + y[it * 3 + 2]) / 3 } // a 8 kHz
    val h = 80; val w = 320; val n = (x.size - w - 200) / h
    if (n < 20) return 0.0
    val e = FloatArray(n) { i -> var s = 0f; for (k in i * h until i * h + w) s += x[k] * x[k]; sqrt(s / w) }
    val umbral = .04f * e.sortedArray()[(n * .95).toInt()]
    val suena = BooleanArray(n) { e[it] > umbral }
    val vocal = BooleanArray(n) { i -> var c = 0; for (k in i * h + 1 until i * h + w) if ((x[k] >= 0) != (x[k - 1] >= 0)) c++; suena[i] && c < .24 * (w - 1) }
    val firme = FloatArray(n); val largo = IntArray(n); val q = FloatArray(160)
    for (i in 0 until n) if (vocal[i]) {
        val a = i * h; var ea = 0f; for (k in 0 until w) ea += x[a + k] * x[a + k]
        var mejor = 0f
        for (j in 18 until 160) { var s = 0f; var eb = 0f; for (k in 0 until w) { val b = x[a + j + k]; s += x[a + k] * b; eb += b * b }; q[j] = s / sqrt(ea * eb + 1e-9f); mejor = max(mejor, q[j]) }
        firme[i] = mejor; largo[i] = (18 until 160).first { q[it] >= .9f * mejor || it == 159 }
    }
    val buenos = (0 until n).filter { vocal[it] && firme[it] > .7f }.map { largo[it] }.sorted()
    val medio = if (buenos.isEmpty()) 60 else buenos[buenos.size / 2]
    var total = 0; var roto = 0
    for (j in 0 until n) if (suena[j] && (j + 1..min(j + 12, n - 1)).none { suena[it] }) for (k in max(0, j - 30)..j) if (vocal[k]) { total++; if (firme[k] < .6f || largo[k] > 1.6 * medio) roto++ }
    return 100.0 * roto / max(total, 1)
}

/** Mas rapida o lenta sin cambiar el tono: quita o repite trocitos de 20 ms donde la onda encaja mejor. No desordena la voz. */
fun acelerar(x: FloatArray, v: Float): FloatArray {
    val w = HZ_VOZ / 25; val h = w / 2; val busca = HZ_VOZ / 80
    if (v == 1f || x.size < w * 4) return x
    val r = FloatArray((x.size / v).toInt()); val hann = FloatArray(w) { (.5 - .5 * cos(2 * PI * it / w)).toFloat() }
    for (k in 0 until h) r[k] = x[k] * (1 - hann[k]) // el arranque no tiene trozo anterior
    var sale = 0; var antes = 0
    while (sale + w <= r.size) {
        val ideal = (sale * v).toInt(); var a = ideal
        if (sale > 0) {
            // El trozo que seguiria de forma natural al anterior: se busca el mas parecido cerca del sitio que toca.
            val sigue = antes + h; var mejor = -Float.MAX_VALUE
            if (sigue + w <= x.size) for (c in max(0, ideal - busca)..min(ideal + busca, x.size - w)) {
                var s = 0f; var e = 1e-6f; var k = 0
                while (k < w) { s += x[sigue + k] * x[c + k]; e += x[c + k] * x[c + k]; k += 2 }
                val z = s / sqrt(e); if (z > mejor) { mejor = z; a = c }
            }
        }
        a = a.coerceIn(0, x.size - w)
        for (k in 0 until w) r[sale + k] += x[a + k] * hann[k]
        antes = a; sale += h
    }
    return r.copyOf(min(r.size, sale + h))
}

/** El modelo abierto. Todo aquí dentro, siempre desde un mismo hilo que no sea el principal. No usa la red. */
class Motor(private val c: Context) {
    private val voces: List<VozLocal> by lazy {
        val a = JSONArray(c.assets.open("$CARPETA/voces.json").bufferedReader().use { it.readText() })
        List(a.length()) { i -> a.getJSONObject(i).let { VozLocal(it.getString("nombre"), it.getString("archivo"), it.getString("dice"), it.getDouble("quiebre")) } }
    }
    private var modelo = 0L
    private val abiertas = HashMap<String, Long>()
    val abierto get() = modelo != 0L
    /** 1.6.0 · Milisegundos que costó crear el último audio, sin contar abrir el modelo ni la voz. */
    var creadoMs = 0L
        private set

    /**
     * El modelo necesita archivos normales: la primera vez se sacan de la APK (y otra vez si cambian). Se copian en una
     * carpeta aparte y solo al final toma su nombre: una copia a medias nunca se usa. [vive] avisa que sigue trabajando.
     */
    private fun preparar(vive: () -> Unit): File {
        val base = File(c.noBackupFilesDir, CARPETA); val sello = File(base, "listo")
        val version = c.assets.open("$CARPETA/sello.txt").bufferedReader().use { it.readText().trim() }
        if (sello.isFile && sello.readText() == version) return base
        base.deleteRecursively()
        val nueva = File(c.noBackupFilesDir, "$CARPETA.nueva"); nueva.deleteRecursively()
        if (c.noBackupFilesDir.usableSpace < ESPACIO) throw SinEspacio()
        try {
            for (n in c.assets.list(CARPETA).orEmpty()) if (n.endsWith(".mtv") || n == "modelo" || n == "neutts-data") copiar("$CARPETA/$n", File(nueva, n), vive)
            File(nueva, "listo").writeText(version)
            if (!nueva.renameTo(base)) throw IOException()
        } catch (e: IOException) {
            nueva.deleteRecursively()
            throw if (c.noBackupFilesDir.usableSpace < ESPACIO / 4) SinEspacio() else e
        }
        return base
    }

    private fun copiar(de: String, a: File, vive: () -> Unit) {
        val dentro = c.assets.list(de).orEmpty()
        if (dentro.isNotEmpty()) { for (n in dentro) copiar("$de/$n", File(a, n), vive); return }
        a.parentFile?.mkdirs()
        c.assets.open(de).use { i ->
            a.outputStream().use { o ->
                val b = ByteArray(1 shl 18)
                while (true) { val n = i.read(b); if (n < 0) break; o.write(b, 0, n); vive() }
                o.fd.sync()
            }
        }
    }

    private fun abrir(vive: () -> Unit): File {
        val base = preparar(vive)
        if (modelo == 0L) {
            // Sin informes de uso: también antes de cargar la biblioteca, por si alguna versión los trajera encendidos.
            android.system.Os.setenv("NEUTTS_TELEMETRY", "0", true); android.system.Os.setenv("DO_NOT_TRACK", "1", true)
            System.loadLibrary("neutts"); System.loadLibrary("titansneutts")
            val m = Neutts.abrir("$base/modelo/neutts-backbone-q8_0.gguf", "$base/modelo/neutts-decoder-q8_0.gguf", "$base/neutts-data")
            check(m != 0L)
            if (Neutts.informes() != 0) { Neutts.cerrar(m); error("informes") }
            modelo = m
        }
        return base
    }

    /**
     * El audio de [texto] (el trozo [numero] de la lectura), o null si se cortó. [sigue] se llama a menudo: dice que está
     * vivo y devuelve false para parar.
     */
    fun decir(texto: String, nombre: String, numero: Int, sigue: () -> Boolean): FloatArray? {
        val v = voces.first { it.nombre.equals(nombre, ignoreCase = true) }
        val base = abrir { sigue() }
        val h = abiertas.getOrPut(v.nombre) { Neutts.voz(modelo, "$base/${v.archivo}", v.dice.toByteArray(), "es").also { check(it != 0L) } }
        var elegida: FloatArray? = null; var menos = Double.MAX_VALUE; var crear = 0.0; var muestras = 0L
        // A veces una toma sale con la voz quebrada al final de una palabra: se repite y se queda la mejor.
        for (toma in 0 until 3) {
            if (!sigue()) return null
            val a = System.nanoTime(); val partes = ArrayList<FloatArray>(); var cortada = false
            Neutts.hablar(modelo, h, texto.toByteArray(), "es", 7L + numero + 100 * toma) { x -> partes += x; sigue().also { if (!it) cortada = true } }
            if (cortada) return null
            val x = FloatArray(partes.sumOf { it.size }); var i = 0; for (p in partes) { p.copyInto(x, i); i += p.size }
            crear += (System.nanoTime() - a) / 1e9; muestras += x.size
            creadoMs = (crear * 1000).toLong()
            if (!admiteOtraToma(numero)) return x
            val q = quiebre(x)
            if (q < menos) { menos = q; elegida = x }
            if (!repetir(q, v.quiebre, muestras.toDouble() / HZ_VOZ, crear)) break
        }
        return elegida
    }

    fun cerrar() { abiertas.values.forEach(Neutts::cerrarVoz); abiertas.clear(); if (modelo != 0L) Neutts.cerrar(modelo); modelo = 0L }

    companion object {
        const val CARPETA = "neutts"
        /** 79 MB de archivos y un margen. */
        private const val ESPACIO = 150L * 1024 * 1024
    }
}
