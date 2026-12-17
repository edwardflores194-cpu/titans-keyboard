package com.titanskeyboard.keyboard

import java.text.Normalizer
import java.util.Locale

/**
 * v0.2.7 · Emojis (Constructor 1). Lista propia y compacta: los emojis son caracteres de Unicode (no
 * llevan licencia aparte) y las palabras clave en español las escribimos nosotros; no se usan datos de
 * CLDR ni ninguna dependencia nueva. Cada línea: «emoji|palabras clave» y «|t» si admite tono de piel.
 */
internal enum class CategoriaEmoji(private val es: String, val datos: String, private val en: String) {
    CARAS("Caras", """
😀|feliz sonrisa contento alegre
😃|feliz sonrisa alegre
😄|feliz risa sonrisa alegre
😁|sonrisa dientes feliz
😆|risa carcajada jaja
😅|risa sudor nervios uf
🤣|carcajada risa jaja muerto de risa
😂|risa lagrimas jaja llorar de risa
🙂|sonrisa leve bien
🙃|al reves ironia
😉|guiño ojo complice
😊|sonrisa sonrojado feliz timido
😇|angel inocente aureola
🥰|amor enamorado corazones cariño
😍|enamorado amor corazon me encanta
🤩|estrellas asombro wow increible
😘|beso amor cariño
😗|beso
😚|beso cariño
😋|rico delicioso sabroso comida
😛|lengua broma
😜|guiño lengua loco broma
🤪|loco chiflado
😝|lengua broma
🤑|dinero plata billete
🤗|abrazo
🤭|risa tapada ups
🤫|silencio secreto
🤔|pensar pensando duda hmm
🤐|boca cerrada callado secreto
🤨|ceja sospecha duda
😐|neutral serio
😑|sin expresion meh
😶|callado sin palabras
😏|picaro sonrisa
😒|aburrido molesto fastidio
🙄|fastidio que pesado ojos
😬|mueca incomodo nervios
😌|aliviado tranquilo paz
😔|triste pensativo decepcionado
😪|sueño cansado
🤤|baba antojo
😴|dormir sueño
😷|mascarilla enfermo
🤒|fiebre enfermo
🤕|herido golpe
🤢|asco nauseas
🤮|vomito asco
🤧|estornudo gripe resfriado
🥵|calor sofocado
🥶|frio congelado
😵|mareado
🤯|mente explota impactado
🤠|vaquero
🥳|fiesta celebrar cumpleaños
😎|gafas genial cool
🤓|nerd lentes estudioso
🧐|monoculo examinar
😕|confundido
😟|preocupado
🙁|triste
😮|sorpresa
😯|asombrado
😲|asombro shock
😳|sonrojado avergonzado
🥺|suplica por favor ojitos
😨|miedo susto
😰|ansiedad miedo
😥|triste aliviado
😢|llorar lagrima triste
😭|llanto llorar triste
😱|grito miedo terror
😖|frustrado
😞|decepcionado triste
😓|sudor cansado
😩|cansado agotado
😫|agotado harto
🥱|bostezo aburrido sueño
😤|enojado orgullo
😡|enojado furioso rabia
😠|enojado molesto
🤬|groserias furioso
😈|diablo travieso
💀|calavera muerto me muero
💩|caca
🤡|payaso
👻|fantasma
👽|extraterrestre alien
🤖|robot
""", "Faces"),
    GESTOS("Gestos", """
👋|hola adios saludo mano|t
✋|mano alto para|t
👌|ok perfecto bien|t
🤌|que quieres italiano|t
🤏|poquito pequeño|t
✌️|paz victoria dos|t
🤞|suerte dedos cruzados ojala|t
🤟|te quiero|t
🤘|rock|t
🤙|llamame llamar|t
👈|izquierda señalar|t
👉|derecha señalar|t
👆|arriba señalar|t
👇|abajo señalar|t
☝️|uno atencion|t
👍|bien ok si me gusta pulgar arriba|t
👎|mal no pulgar abajo|t
✊|puño fuerza|t
👊|puño golpe chocala|t
👏|aplausos felicidades bravo|t
🙌|celebrar manos arriba aleluya|t
👐|manos abiertas|t
🤲|manos juntas|t
🤝|acuerdo trato apreton de manos
🙏|gracias por favor rezar orar bendiciones amen|t
✍️|escribir firmar|t
💪|fuerza musculo fuerte animo|t
👀|ojos mirar
👂|oreja escuchar|t
🧠|cerebro mente inteligente
👶|bebe|t
🧒|niño niña|t
👦|niño|t
👧|niña|t
🧑|persona|t
👨|hombre|t
👩|mujer|t
👴|abuelo anciano|t
👵|abuela anciana|t
👮|policia|t
👷|obrero construccion trabajador|t
🧑‍💻|programador computadora trabajo|t
🧑‍🍳|cocinero chef|t
🤷|no se encogerse de hombros|t
🤦|que tonto facepalm|t
🙋|levantar mano yo|t
🙇|reverencia perdon|t
🏃|correr|t
🚶|caminar|t
💃|bailar baile fiesta|t
🕺|bailar|t
👪|familia
💑|pareja amor
""", "Gestures"),
    CORAZONES("Corazones", """
❤️|corazon rojo amor te quiero
🧡|corazon naranja
💛|corazon amarillo amistad
💚|corazon verde
💙|corazon azul
💜|corazon morado
🖤|corazon negro
🤍|corazon blanco
🤎|corazon marron cafe
💔|corazon roto desamor
❣️|corazon
💕|corazones amor
💞|corazones
💓|corazon latiendo
💗|corazon creciendo
💖|corazon brillante
💘|flechado cupido
💝|corazon regalo
💋|beso labios
💌|carta de amor
🌹|rosa flor amor
💐|ramo flores
🔥|fuego candela caliente
✨|brillo destellos magia
⭐|estrella
🌟|estrella brillante
💯|cien perfecto
🎉|fiesta celebracion felicidades confeti
🎊|confeti celebracion
🎂|pastel cumpleaños bizcocho torta
🎁|regalo
🎈|globo fiesta
🥂|brindis copas salud
🍾|champan celebrar
""", "Hearts"),
    ANIMALES("Animales", """
🐶|perro
🐱|gato
🐭|raton
🐰|conejo
🦊|zorro
🐻|oso
🐼|panda
🐯|tigre
🦁|leon
🐮|vaca
🐷|cerdo puerco
🐸|rana sapo
🐵|mono
🙈|no ver mono
🙉|no oir mono
🙊|no hablar mono
🐔|gallina pollo
🐧|pinguino
🐦|pajaro
🦅|aguila
🦉|buho
🐴|caballo
🦄|unicornio
🐝|abeja
🦋|mariposa
🐢|tortuga
🐍|serpiente culebra
🐙|pulpo
🐟|pez pescado
🐬|delfin
🐳|ballena
🦈|tiburon
🌸|flor cerezo
🌺|flor
🌻|girasol flor
🌷|tulipan flor
🌳|arbol
🌴|palmera playa
🌵|cactus
🍀|trebol suerte
🍁|hoja otoño
☀️|sol calor dia
🌙|luna noche
☁️|nube nublado
🌧️|lluvia
⛈️|tormenta
❄️|nieve frio
🌈|arcoiris
🌊|ola mar playa
⚡|rayo energia
""", "Animals"),
    COMIDA("Comida", """
🍎|manzana
🍌|guineo platano banana
🍇|uvas
🍓|fresa
🍉|sandia patilla
🍍|piña
🥭|mango
🥑|aguacate
🍅|tomate
🌶️|chile picante aji
🌽|maiz elote
🥔|papa patata
🍞|pan
🧀|queso
🥚|huevo
🍳|desayuno huevo frito
🥓|tocineta bacon
🍗|pollo
🍖|carne
🍔|hamburguesa
🍟|papas fritas
🍕|pizza
🌭|hot dog perro caliente
🌮|taco
🌯|burrito
🥗|ensalada
🍝|pasta espagueti
🍜|sopa ramen
🍣|sushi
🍚|arroz
🍰|pastel postre
🍦|helado
🍩|dona
🍪|galleta
🍫|chocolate
🍬|dulce caramelo
☕|cafe cafecito
🍵|te
🧃|jugo
🥤|refresco soda
🍺|cerveza
🍷|vino
🍹|coctel trago
🥛|leche
💧|agua gota
""", "Food"),
    VIAJES("Viajes", """
⚽|futbol pelota
🏀|baloncesto basket
⚾|beisbol pelota
🏈|futbol americano
🎾|tenis
🏆|trofeo campeon ganador
🥇|medalla oro primero
🎮|videojuego juego
🎵|musica nota
🎶|musica canciones
🎤|microfono cantar
🎧|audifonos musica
🎬|pelicula cine
📷|camara foto
🚗|carro auto coche
🚕|taxi uber
🚌|bus guagua autobus
🚚|camion entrega
🚲|bicicleta
🏍️|moto motocicleta
✈️|avion viaje vuelo
🚀|cohete
🏠|casa hogar
🏢|oficina edificio
🏥|hospital
🏦|banco
🏫|escuela
⛪|iglesia
🗽|nueva york estatua libertad
🏖️|playa vacaciones
⛰️|montaña
🌎|mundo tierra
📍|ubicacion lugar aqui
🗺️|mapa
⛽|gasolina gasolinera
🚦|semaforo
""", "Travel"),
    OBJETOS("Objetos", """
📱|celular telefono movil
💻|computadora laptop
⌨️|teclado
🖥️|pantalla computadora
🖨️|impresora
📞|llamada telefono
☎️|telefono
📧|correo email
✉️|sobre carta correo
📩|mensaje recibido
📝|nota escribir apuntes
📄|documento hoja
📋|lista portapapeles
📅|calendario fecha cita
⏰|alarma despertador
⌚|reloj hora
⏳|espera tiempo
💰|dinero bolsa
💵|dolares billete dinero
💳|tarjeta pago
🧾|recibo factura
📈|sube grafica crecimiento
📉|baja grafica
📊|grafica barras
💼|maletin trabajo negocio
📁|carpeta
📌|fijar chincheta
📎|clip adjunto
✂️|tijeras cortar
🔑|llave
🔒|candado seguro
🔔|campana aviso
💡|idea bombillo
🔋|bateria
🔌|enchufe
🛒|carrito compras
🎓|graduacion
📚|libros estudiar
✏️|lapiz
🔧|herramienta arreglar
🔨|martillo
🧰|caja de herramientas
🚪|puerta
🛏️|cama
💊|pastilla medicina
🩺|doctor medico
""", "Objects"),
    SIMBOLOS("Símbolos", """
✅|listo hecho check
✔️|visto bueno
❌|no error equis
⚠️|advertencia cuidado
⛔|prohibido
🚫|prohibido no
❓|pregunta
❗|importante exclamacion
‼️|exclamacion
➡️|derecha flecha
⬅️|izquierda flecha
⬆️|arriba flecha
⬇️|abajo flecha
🔄|repetir actualizar
➕|mas sumar
➖|menos restar
🆗|ok
🆕|nuevo
🆓|gratis
💲|dolar precio
🔴|rojo circulo
🟢|verde circulo
🔵|azul circulo
🟡|amarillo circulo
♻️|reciclar
🔜|pronto
💤|dormir
💬|mensaje chat
🇺🇸|estados unidos usa bandera
🇵🇷|puerto rico bandera
🇲🇽|mexico bandera
🇩🇴|republica dominicana bandera
🇨🇴|colombia bandera
🇻🇪|venezuela bandera
🇪🇸|españa bandera
🇨🇺|cuba bandera
🇬🇹|guatemala bandera
🇸🇻|el salvador bandera
🇭🇳|honduras bandera
""", "Symbols");

    /** v0.2.10: nombre del grupo en el idioma de las pantallas. */
    val etiqueta: String get() = Interfaz.t(es, en)
}

internal data class Emoji(val base: String, val palabras: List<String>, val categoria: CategoriaEmoji, val tono: Boolean)

/** Tono de piel: el modificador de Fitzpatrick de Unicode (U+1F3FB a U+1F3FF) o ninguno (amarillo). */
internal enum class TonoPiel(val modificador: String?, private val es: String, private val en: String) {
    NINGUNO(null, "Amarillo", "Yellow"),
    CLARO("\uD83C\uDFFB", "Claro", "Light"),
    MEDIO_CLARO("\uD83C\uDFFC", "Medio claro", "Medium-light"),
    MEDIO("\uD83C\uDFFD", "Medio", "Medium"),
    MEDIO_OSCURO("\uD83C\uDFFE", "Medio oscuro", "Medium-dark"),
    OSCURO("\uD83C\uDFFF", "Oscuro", "Dark");

    val etiqueta: String get() = Interfaz.t(es, en)

    fun siguiente(): TonoPiel = entries[(ordinal + 1) % entries.size]

    companion object {
        fun de(valor: String?): TonoPiel = entries.find { it.name == valor } ?: NINGUNO
    }
}

internal object CatalogoEmojis {
    const val MAX_RESULTADOS = 48
    const val MIN_BUSQUEDA = 2

    val todos: List<Emoji> by lazy {
        CategoriaEmoji.entries.flatMap { categoria ->
            categoria.datos.lines().map(String::trim).filter(String::isNotEmpty).map { linea ->
                val partes = linea.split('|')
                Emoji(partes[0], normalizar(partes[1]).split(' ').filter(String::isNotEmpty), categoria,
                    partes.getOrNull(2) == "t")
            }
        }
    }

    /** Todas las formas válidas (con y sin tono): lo único que se acepta al leer «Recientes». */
    private val conocidos: Set<String> by lazy {
        todos.flatMapTo(HashSet()) { emoji -> TonoPiel.entries.map { conTono(emoji, it) } }
    }

    fun de(categoria: CategoriaEmoji): List<Emoji> = todos.filter { it.categoria == categoria }

    fun conocido(texto: String): Boolean = texto in conocidos

    /** v0.2.9: la primera palabra clave de un emoji (con o sin tono) para el lector de pantalla. */
    private val descripciones: Map<String, String> by lazy {
        HashMap<String, String>().also { mapa ->
            for (emoji in todos) for (tono in TonoPiel.entries) {
                mapa.putIfAbsent(conTono(emoji, tono), emoji.palabras.firstOrNull() ?: emoji.base)
            }
        }
    }

    fun descripcion(texto: String): String = descripciones[texto] ?: texto

    /** Pone el tono justo después del primer carácter (quita el selector de variación U+FE0F si lo hay). */
    fun conTono(emoji: Emoji, tono: TonoPiel): String {
        val modificador = tono.modificador
        if (!emoji.tono || modificador == null) return emoji.base
        val primero = emoji.base.offsetByCodePoints(0, 1)
        var resto = emoji.base.substring(primero)
        if (resto.startsWith("\uFE0F")) resto = resto.substring(1)
        return emoji.base.substring(0, primero) + modificador + resto
    }

    fun normalizar(texto: String): String =
        Normalizer.normalize(texto, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
            .lowercase(Locale.ROOT).replace(Regex("[^a-z0-9ñ ]+"), " ").replace(Regex(" +"), " ").trim()

    /**
     * Búsqueda por palabra en español: cada palabra escrita debe ser el comienzo de alguna palabra clave
     * («cora» encuentra «corazón»). Primero las coincidencias completas; luego el orden del catálogo.
     */
    fun buscar(consulta: String): List<Emoji> {
        val partes = normalizar(consulta).split(' ').filter(String::isNotEmpty)
        if (partes.sumOf { it.length } < MIN_BUSQUEDA) return emptyList()
        return todos.asSequence()
            .filter { emoji -> partes.all { parte -> emoji.palabras.any { it.startsWith(parte) } } }
            .map { emoji -> emoji to partes.count { parte -> parte in emoji.palabras } }
            .sortedByDescending { it.second }
            .map { it.first }
            .distinctBy { it.base }
            .take(MAX_RESULTADOS)
            .toList()
    }
}

/**
 * «Recientes»: los últimos emojis usados, el más nuevo primero, sin repetir y con tope. Solo se aceptan
 * emojis del catálogo (con o sin tono), así nunca se guarda texto escrito por la persona.
 */
internal object EmojisRecientes {
    const val MAX = 24
    private const val SEPARADOR = '\u001F'

    fun usar(lista: List<String>, emoji: String): List<String> {
        if (!CatalogoEmojis.conocido(emoji)) return lista
        return (listOf(emoji) + lista.filter { it != emoji }).take(MAX)
    }

    fun guardar(lista: List<String>): String = lista.take(MAX).joinToString(SEPARADOR.toString())

    fun leer(valor: String?): List<String> =
        valor.orEmpty().split(SEPARADOR).filter(CatalogoEmojis::conocido).distinct().take(MAX)
}
