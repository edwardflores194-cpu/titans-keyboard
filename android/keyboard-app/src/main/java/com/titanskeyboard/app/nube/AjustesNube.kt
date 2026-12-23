package com.titanskeyboard.app.nube

/**
 * Ajustes de Internet (sin claves: esas van cifradas en [AlmacenClaves]).
 * «Usar Internet» viene ENCENDIDO solo para quien nunca tocó nada y no tiene ninguna clave ni
 * ChatGPT conectado (sin claves no sale nada: no hay proveedor listo y se usan las reglas locales). Quien
 * ya tenía claves o tokens guardados de antes y nunca lo encendió queda APAGADO ([migrar], por
 * seguridad). Quien lo apagó a propósito sigue apagado.
 * «Voz mejorada» viene apagada. Se guardan en un archivo privado aparte («titans_nube»), excluido de las
 * copias de seguridad como el resto de la app.
 */
class AjustesNube(private val cajon: Cajon) {
    /**
     * «1» encendido, «0» apagado a propósito, sin guardar = nunca lo tocó (encendido).
     * Ojo con la v0.2.5: ahí apagar borraba el valor y encender exigía aceptar el aviso («aviso_aceptado»).
     * Así que «sin guardar» + «aviso_aceptado» es alguien de la v0.2.5 que lo apagó: sigue apagado.
     */
    var usarInternet: Boolean
        get() = when (cajon.leer("usar_internet")) {
            "1" -> true
            "0" -> false
            else -> cajon.leer("aviso_aceptado") != "1"
        }
        set(valor) = cajon.guardar("usar_internet", if (valor) "1" else "0")

    /**
     * v0.2.6 · Migración de una sola vez, al abrir la app y antes de usar nada. Si nunca se guardó
     * «Usar Internet» y ya hay claves o tokens de ChatGPT guardados (p. ej. alguien de la v0.2.5 que pegó
     * claves sin encender Internet o que canceló el aviso), se guarda «0» (apagado) y la pantalla de
     * Internet muestra el aviso con la opción de encender. Sin datos guardados no cambia nada.
     */
    fun migrar(hayClavesOTokens: Boolean) {
        if (cajon.leer("migrado_026") == "1") return
        if (cajon.leer("usar_internet") == null && hayClavesOTokens) {
            cajon.guardar("usar_internet", "0")
            // Quien ya aceptó el aviso en la v0.2.5 y luego apagó no necesita que se le insista.
            if (cajon.leer("aviso_aceptado") != "1") cajon.guardar("aviso_encender", "1")
        }
        cajon.guardar("migrado_026", "1")
    }

    /** v0.2.6: tras la migración, al entrar a «Internet y claves» se ofrece encender (una vez). */
    var avisoEncenderPendiente: Boolean
        get() = cajon.leer("aviso_encender") == "1"
        set(valor) = cajon.guardar("aviso_encender", if (valor) "1" else null)

    /** v0.2.6: el aviso de privacidad ya se mostró (al entrar a la pantalla o al pegar la primera clave). */
    var avisoVisto: Boolean
        get() = cajon.leer("aviso_visto") == "1" || cajon.leer("aviso_aceptado") == "1"
        set(valor) = cajon.guardar("aviso_visto", if (valor) "1" else null)

    /**
     * v0.2.6 · «Voz mejorada» para «Escuchar lo copiado»: apagada de fábrica (lo copiado puede ser
     * sensible). Solo se usa con «Usar Internet» encendido y clave de OpenRouter guardada.
     */
    var vozMejorada: Boolean
        get() = cajon.leer("voz_mejorada") == "1"
        set(valor) = cajon.guardar("voz_mejorada", if (valor) "1" else null)

    /**
     * 1.5.0 · «Buscar en Internet» en «Hablar con la IA», para cualquiera de «Hablar y buscar». Viene apagada: casi todas la
     * cobran y puede usar lo que se ve en la pantalla. Encenderlo pide «¿Seguro?».
     */
    var buscarInternet: Boolean
        get() = cajon.leer("buscar_hablar") == "1"
        set(valor) = cajon.guardar("buscar_hablar", if (valor) "1" else null)

    /**
     * «Corregir el dictado con IA»: ENCENDIDO de fábrica, pero solo actúa con
     * «Usar Internet» encendido y algún proveedor con clave o ChatGPT conectado (sin claves no sale nada).
     * «1» encendido, «0» apagado a propósito, sin guardar = de fábrica (encendido). Lo guardado se respeta.
     */
    var corregirDictado: Boolean
        get() = cajon.leer("corregir_dictado") != "0"
        set(valor) = cajon.guardar("corregir_dictado", if (valor) "1" else "0")

    /**
     * v0.2.10 (revisión) · Migración de una sola vez para «Corregir el dictado con IA». Quien ya tenía claves o
     * ChatGPT guardados, o ya había visto o aceptado el aviso de Internet, y nunca guardó este interruptor, NO
     * empieza a enviar sus dictados sin enterarse: queda apagado («0») y «Internet y claves» le muestra un aviso
     * con «Encender». Una instalación nueva sin nada guardado sigue con el valor de fábrica (encendido; sin
     * Internet ni claves no sale nada). Un valor guardado («1» o «0») se respeta siempre.
     */
    fun migrar0210(hayClavesOTokens: Boolean) {
        if (cajon.leer("migrado_0210") == "1") return
        if (cajon.leer("corregir_dictado") == null && (hayClavesOTokens || avisoVisto)) {
            cajon.guardar("corregir_dictado", "0")
            cajon.guardar("aviso_corregir", "1")
        }
        cajon.guardar("migrado_0210", "1")
    }

    /**
     * v1.0.3 · «Mejorar el corrector con IA»: de fábrica según [PALABRAS_DE_FABRICA] (ENCENDIDO, decisión de
     * producto del 18 dic. 2026); solo actúa con «Usar Internet» encendido y algún proveedor con clave o ChatGPT conectado.
     * «1» encendido, «0» apagado a propósito, sin guardar = el valor de fábrica. Lo guardado se respeta siempre.
     */
    var corregirPalabras: Boolean
        get() = when (cajon.leer("corregir_palabras")) {
            "1" -> true
            "0" -> false
            else -> PALABRAS_DE_FABRICA
        }
        set(valor) = cajon.guardar("corregir_palabras", if (valor) "1" else "0")

    /**
     * v1.0.3 · Una sola vez, para quien nunca guardó este interruptor:
     * - Apagado de fábrica ([PALABRAS_DE_FABRICA] falso): «Internet y claves» muestra una vez el aviso con «Encender».
     * - Encendido de fábrica: igual que [migrar0210], quien ya tenía claves o ChatGPT, o ya vio el aviso de Internet,
     *   NO empieza a enviar oraciones sin enterarse: queda apagado y con el aviso. Una instalación nueva queda encendida.
     */
    fun migrarPalabras(hayClavesOTokens: Boolean) {
        if (cajon.leer("migrado_palabras") == "1") return
        if (cajon.leer("corregir_palabras") == null) {
            if (!PALABRAS_DE_FABRICA) {
                cajon.guardar("aviso_palabras", "1")
            } else if (hayClavesOTokens || avisoVisto) {
                cajon.guardar("corregir_palabras", "0")
                cajon.guardar("aviso_palabras", "1")
            }
        }
        cajon.guardar("migrado_palabras", "1")
    }

    /** v1.0.3: tras la migración, al entrar a «Internet y claves» se ofrece encender la ayuda al corrector (una vez). */
    var avisoPalabrasPendiente: Boolean
        get() = cajon.leer("aviso_palabras") == "1"
        set(valor) = cajon.guardar("aviso_palabras", if (valor) "1" else null)

    /** v0.2.10 (revisión): tras la migración, al entrar a «Internet y claves» se ofrece encender la corrección (una vez). */
    var avisoCorregirPendiente: Boolean
        get() = cajon.leer("aviso_corregir") == "1"
        set(valor) = cajon.guardar("aviso_corregir", if (valor) "1" else null)

    /** Modelo de voz de OpenRouter (vacío = el de fábrica). */
    var modeloVoz: String
        get() = cajon.leer("voz_modelo")?.takeIf { ProveedorNube.MODELO.matches(it) } ?: FormatoVoz.MODELO_FABRICA
        set(valor) {
            val limpio = valor.trim()
            if (limpio.isNotEmpty() && !ProveedorNube.MODELO.matches(limpio)) return // no válido: se queda el anterior
            cajon.guardar("voz_modelo", limpio.takeIf { it.isNotEmpty() && it != FormatoVoz.MODELO_FABRICA })
        }

    /** Nombre de la voz (vacío = la de fábrica). */
    var nombreVoz: String
        get() = cajon.leer("voz_nombre")?.takeIf { FormatoVoz.NOMBRE_VOZ.matches(it) } ?: FormatoVoz.VOZ_FABRICA
        set(valor) {
            val limpio = valor.trim()
            if (limpio.isNotEmpty() && !FormatoVoz.NOMBRE_VOZ.matches(limpio)) return // no válido: se queda el anterior
            cajon.guardar("voz_nombre", limpio.takeIf { it.isNotEmpty() && it != FormatoVoz.VOZ_FABRICA })
        }

    /**
     * 1.4.0, una sola vez: quien ya tenía claves o ChatGPT conectado y nunca reordenó la lista no
     * queda con la IA del teléfono de primera: va al final. Una instalación nueva sin claves la deja de primera.
     */
    fun migrarTelefono(hayClavesOTokens: Boolean) {
        if (cajon.leer("migrado_1_4_0") == "1") return
        if (cajon.leer("orden") == null && hayClavesOTokens) {
            // 1.4.0: sin el modelo propio en lo guardado: [orden] lo pone justo después de la IA del teléfono.
            orden = ProveedorNube.ORDEN_FABRICA.filterNot { it == ProveedorNube.TELEFONO || it == ProveedorNube.MODELO_LOCAL } +
                ProveedorNube.TELEFONO
        }
        cajon.guardar("migrado_1_4_0", "1")
    }

    var orden: List<ProveedorNube>
        get() {
            val guardado = cajon.leer("orden")?.split(',')
                ?.mapNotNull { nombre -> ProveedorNube.entries.find { it.name == nombre } }?.distinct().orEmpty()
            // Lo que falte (p. ej. un proveedor nuevo) va al final, en el orden de fábrica.
            // 1.4.0: salvo el modelo propio, que va justo después de la IA del teléfono (lugar 2 de fábrica); el resto
            // del orden guardado no se toca. Si la IA del teléfono quedó al final (quien ya usaba Internet, ver
            // [migrarTelefono]), el modelo propio va justo antes de ella: los dos del teléfono, después de Internet.
            // 1.5.0: y Claude, que entra DE PRIMERO. Al mover cualquiera se guarda la lista completa, así
            // que desde ahí se respeta el lugar que tenga.
            val faltan = ProveedorNube.ORDEN_FABRICA.filterNot { it in guardado || it == ProveedorNube.CLAUDE || it == ProveedorNube.OPENAI }
            val lista = (guardado + faltan.filterNot { it == ProveedorNube.MODELO_LOCAL }).toMutableList()
            if (ProveedorNube.MODELO_LOCAL in faltan) {
                val telefono = lista.indexOf(ProveedorNube.TELEFONO)
                val lugar = when {
                    telefono < 0 -> lista.size
                    telefono == lista.lastIndex && telefono > 0 -> telefono
                    else -> telefono + 1
                }
                lista.add(lugar, ProveedorNube.MODELO_LOCAL)
            }
            if (ProveedorNube.CLAUDE !in lista) lista.add(0, ProveedorNube.CLAUDE)
            if (ProveedorNube.OPENAI !in lista) lista.add(ProveedorNube.OPENAI) // 1.5.0: siempre al final
            return lista
        }
        set(valor) = cajon.guardar("orden", valor.distinct().joinToString(",") { it.name })

    fun mover(proveedor: ProveedorNube, paso: Int) {
        orden = movido(orden, proveedor, paso) ?: return
    }

    private fun movido(orden: List<ProveedorNube>, proveedor: ProveedorNube, paso: Int): List<ProveedorNube>? {
        val lista = orden.toMutableList()
        val desde = lista.indexOf(proveedor)
        val hasta = (desde + paso).coerceIn(0, lista.lastIndex)
        if (desde < 0 || desde == hasta) return null
        lista.removeAt(desde)
        lista.add(hasta, proveedor)
        return lista
    }

    /**
     * 1.5.0 · El orden de «Hablar y buscar»: aparte de [orden] y solo con las que pueden buscar. El modelo y el interruptor de
     * cada una son los mismos de su tarjeta; la clave también, salvo que tenga su «Clave solo para buscar» (1.5.0).
     */
    var ordenHablar: List<ProveedorNube>
        get() {
            val guardado = cajon.leer("orden_hablar")?.split(',')
                ?.mapNotNull { nombre -> ProveedorNube.BUSCADORES.find { it.name == nombre } }?.distinct().orEmpty()
            return guardado + (ProveedorNube.BUSCADORES - guardado.toSet())
        }
        private set(valor) = cajon.guardar("orden_hablar", valor.joinToString(",") { it.name })

    fun moverHablar(proveedor: ProveedorNube, paso: Int) {
        ordenHablar = movido(ordenHablar, proveedor, paso) ?: return
    }

    /** «Hablar y buscar», sin leer claves: ¿está encendido y con la clave que le toca ahí (o ChatGPT conectado)? */
    fun listoHablar(proveedor: ProveedorNube, claves: AlmacenClaves, planConectado: Boolean): Boolean =
        activo(proveedor) && if (proveedor == ProveedorNube.CHATGPT) planConectado else claves.hay(proveedor, claves.usoHablar(proveedor))

    /**
     * Interruptor propio de cada proveedor (encendido de fábrica; sin clave no se usa igual).
     * 1.4.0: las dos IAs que corren en el teléfono (la de Android y el modelo propio) son nuevas y vienen APAGADAS de
     * fábrica: solo «1» las enciende.
     */
    fun activo(proveedor: ProveedorNube): Boolean {
        val guardado = cajon.leer("activo_" + proveedor.name.lowercase())
        return if (!proveedor.porInternet) guardado == "1" else guardado != "0"
    }

    fun activar(proveedor: ProveedorNube, valor: Boolean) = cajon.guardar(
        "activo_" + proveedor.name.lowercase(),
        if (!proveedor.porInternet) (if (valor) "1" else null) else (if (valor) null else "0"),
    )

    fun modelo(proveedor: ProveedorNube): String =
        cajon.leer("modelo_" + proveedor.name.lowercase())?.takeIf { ProveedorNube.MODELO.matches(it) }
            ?: proveedor.modeloFabrica

    /** Guarda el modelo; vacío vuelve al de fábrica. Devuelve falso si el nombre no es válido. */
    fun fijarModelo(proveedor: ProveedorNube, modelo: String): Boolean {
        val limpio = modelo.trim()
        if (limpio.isEmpty() || limpio == proveedor.modeloFabrica) {
            cajon.guardar("modelo_" + proveedor.name.lowercase(), null)
            return true
        }
        if (!ProveedorNube.MODELO.matches(limpio)) return false
        cajon.guardar("modelo_" + proveedor.name.lowercase(), limpio)
        return true
    }

    /** Account ID de Cloudflare (32 letras y cifras, sin espacios). */
    var cuentaCloudflare: String?
        get() = cajon.leer("cuenta_cf")
        set(valor) = cajon.guardar("cuenta_cf", valor?.trim()?.lowercase()?.ifEmpty { null })

    /**
     * Los proveedores que se van a probar, en orden: encendidos, con clave y (Cloudflare) con cuenta
     * válida; ChatGPT solo si está conectado ([planConectado]). Un proveedor sin clave o sin conexión no
     * entra en la lista: se salta sin gastar turno. La clave se lee aquí y solo vive en memoria mientras
     * dura el pedido.
     */
    fun listos(
        claves: AlmacenClaves, planConectado: Boolean = false, telefono: Boolean = false,
        /** 1.4.0: el modelo propio entra solo si [local] (su interruptor, descargado y el pedido lo permite). */
        local: Boolean = false,
    ): List<ConfigProveedor> =
        orden.filter(::activo).mapNotNull { proveedor ->
            if (proveedor == ProveedorNube.MODELO_LOCAL) {
                return@mapNotNull if (local) ConfigProveedor(proveedor, "", proveedor.modeloFabrica) else null
            }
            // 1.4.0: la IA del teléfono no lleva clave; entra solo si [telefono] (su interruptor y el pedido lo permiten).
            if (proveedor == ProveedorNube.TELEFONO) {
                return@mapNotNull if (telefono) ConfigProveedor(proveedor, "", proveedor.modeloFabrica) else null
            }
            if (proveedor == ProveedorNube.CHATGPT) {
                return@mapNotNull if (planConectado) ConfigProveedor(proveedor, "", modelo(proveedor)) else null
            }
            val clave = claves.leer(proveedor) ?: return@mapNotNull null
            val cuenta = if (proveedor == ProveedorNube.CLOUDFLARE) cuentaCloudflare else null
            if (proveedor.direccion(cuenta) == null) return@mapNotNull null
            ConfigProveedor(proveedor, clave, modelo(proveedor), cuenta)
        }

    /**
     * «Hablar con la IA»: primero las de «Hablar y buscar», en su orden y con la clave que les toca; después, las de «Texto» en
     * el suyo. 1.5.0: un proveedor con dos claves sale dos veces, la segunda con la de su tarjeta (si es la misma clave, no).
     */
    fun listosCharla(
        claves: AlmacenClaves, planConectado: Boolean = false, telefono: Boolean = false, local: Boolean = false,
    ): List<ConfigProveedor> {
        val hablar = ordenHablar.filter(::activo).mapNotNull { proveedor ->
            if (proveedor == ProveedorNube.CHATGPT) {
                return@mapNotNull if (planConectado) ConfigProveedor(proveedor, "", modelo(proveedor)) else null
            }
            val uso = claves.usoHablar(proveedor)
            claves.leer(proveedor, uso)?.let { ConfigProveedor(proveedor, it, modelo(proveedor), uso = uso) }
        }
        return hablar + listos(claves, planConectado, telefono, local)
            .filterNot { texto -> hablar.any { it.proveedor == texto.proveedor && it.clave == texto.clave } }
    }

    /** Sin leer claves: ¿hay algún proveedor encendido con clave guardada (o ChatGPT conectado)? */
    fun hayListos(claves: AlmacenClaves, planConectado: Boolean = false): Boolean = orden.any { proveedor ->
        // 1.4.0: solo los de Internet (la IA del teléfono tiene su propia cuenta en NubeTeclado).
        proveedor.porInternet && activo(proveedor) && if (proveedor == ProveedorNube.CHATGPT) planConectado else claves.hay(proveedor) &&
            proveedor.direccion(if (proveedor == ProveedorNube.CLOUDFLARE) cuentaCloudflare else null) != null
    }

    /**
     * 1.5.0 · Claude no contestó por dinero ([Motivo.SALDO] o [Motivo.TOPE_GASTO]); null si la última vez contestó. La tarjeta
     * lo dice mientras siga así, y el teclado lo avisa una sola vez.
     */
    var claudeSinSaldo: Motivo?
        get() = listOf(Motivo.SALDO, Motivo.TOPE_GASTO).find { it.name == cajon.leer("claude_sin_saldo") }
        set(valor) = cajon.guardar("claude_sin_saldo", valor?.name)

    /** 1.5.0 · Lo mismo para la API de OpenAI. */
    private var openAiSinSaldo: Motivo?
        get() = listOf(Motivo.OPENAI_SALDO, Motivo.OPENAI_TOPE).find { it.name == cajon.leer("openai_sin_saldo") }
        set(valor) = cajon.guardar("openai_sin_saldo", valor?.name)

    /** 1.5.0: de la de buscar se anota cualquier fallo de la clave, en las cuatro. Cada clave lleva su cuenta; que una se quede sin crédito no toca a la otra. */
    fun sinSaldo(proveedor: ProveedorNube, uso: UsoClave = UsoClave.TEXTO): Motivo? = when {
        uso == UsoClave.BUSCAR -> Motivo.ANOTA_BUSCAR.find { it.name == cajon.leer(saldoBuscar(proveedor)) }
        proveedor == ProveedorNube.CLAUDE -> claudeSinSaldo
        proveedor == ProveedorNube.OPENAI -> openAiSinSaldo
        else -> null
    }

    private fun saldoBuscar(proveedor: ProveedorNube) = proveedor.name.lowercase() + "_sin_saldo_buscar"

    /** Anota [motivo] solo si habla de dinero (de la clave de buscar: [Motivo.ANOTA_BUSCAR]); null dice que ya contestó. */
    fun anotarSaldo(proveedor: ProveedorNube, motivo: Motivo?, uso: UsoClave = UsoClave.TEXTO) {
        if (uso == UsoClave.BUSCAR) {
            if (motivo == null || motivo in Motivo.ANOTA_BUSCAR) cajon.guardar(saldoBuscar(proveedor), motivo?.name)
            return
        }
        if (motivo != null && motivo !in DE_DINERO) return
        if (proveedor == ProveedorNube.CLAUDE) claudeSinSaldo = motivo
        if (proveedor == ProveedorNube.OPENAI) openAiSinSaldo = motivo
    }

    /** v0.2.6 · ChatGPT: respuestas en las últimas 5 horas (contador propio) y cuándo llegó al límite. */
    var usosPlan: List<Long>
        get() = cajon.leer("chatgpt_usos")?.split(',')?.mapNotNull { it.toLongOrNull() }.orEmpty()
        set(valor) = cajon.guardar("chatgpt_usos", valor.joinToString(",").ifEmpty { null })

    var limitePlan: Long
        get() = cajon.leer("chatgpt_limite")?.toLongOrNull() ?: 0
        set(valor) = cajon.guardar("chatgpt_limite", if (valor > 0) valor.toString() else null)

    var reconectarPlan: Boolean
        get() = cajon.leer("chatgpt_reconectar") == "1"
        set(valor) = cajon.guardar("chatgpt_reconectar", if (valor) "1" else null)

    companion object {
        /** Se acabó el dinero o llegó a su tope: se avisa una vez y su tarjeta lo sigue diciendo. */
        val DE_DINERO = setOf(Motivo.SALDO, Motivo.TOPE_GASTO, Motivo.OPENAI_SALDO, Motivo.OPENAI_TOPE)
        /**
         * v1.0.3 · Valor de fábrica de «Mejorar el corrector con IA»: ENCENDIDO (decisión de producto, 18 dic. 2026). Sin Internet o sin
         * clave no sale nada. Quien ya tenía claves o vio el aviso empieza apagado con el aviso único ([migrarPalabras]).
         * Cambiarlo es solo esta constante (y ajustar PRIVACY.md 2b, docs/word-correction.md y tkn_corregir_palabras_*).
         */
        const val PALABRAS_DE_FABRICA = true
    }
}
