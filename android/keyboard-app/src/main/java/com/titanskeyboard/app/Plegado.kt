package com.titanskeyboard.app

/**
 * 1.2.0 · Ajustes plegados: las secciones vienen cerradas y las explicaciones
 * van detrás de un «?». Aquí está solo la lógica pura (sin vistas) para poder probarla.
 *
 * [EstadoPlegado] recuerda qué secciones y qué «?» están abiertos mientras la pantalla vive: en memoria y en
 * el estado guardado de la actividad (girar o plegar el Fold rehace la pantalla y vuelve a abrirlas). No se
 * guarda en el teléfono: al salir de Ajustes y volver, todo empieza cerrado otra vez.
 */
internal class EstadoPlegado {
    private val abiertas = linkedSetOf<String>()

    fun abierta(clave: String): Boolean = clave in abiertas

    /** Abre si estaba cerrada y cierra si estaba abierta. Devuelve el estado nuevo (true = abierta). */
    fun alternar(clave: String): Boolean {
        val abrir = clave !in abiertas
        fijar(clave, abrir)
        return abrir
    }

    fun fijar(clave: String, abierta: Boolean) {
        if (abierta) abiertas += clave else abiertas -= clave
    }

    fun guardar(): ArrayList<String> = ArrayList(abiertas)

    fun restaurar(guardadas: List<String>?) {
        abiertas.clear()
        guardadas?.filter { it.isNotBlank() }?.let { abiertas.addAll(it) }
    }
}

/**
 * Claves estables por pantalla: la misma sección recibe la misma clave cada vez que la pantalla se rehace,
 * aunque dos secciones tengan el mismo título (se numeran: «a», «a#2», «a#3»…).
 */
internal class ClavesPlegado {
    private val usadas = HashMap<String, Int>()

    /** La clave del «?» que va en el título de una sección. Nunca coincide con la de una opción ([ayudaOpcion]). */
    fun ayudaTitulo(seccion: String): String = unica("$seccion?titulo")

    /** La clave del «?» de una opción dentro de la sección (o de la pantalla, con «raiz»). */
    fun ayudaOpcion(seccion: String): String = unica("$seccion?opcion")

    fun unica(base: String): String {
        val n = (usadas[base] ?: 0) + 1
        usadas[base] = n
        return if (n == 1) base else "$base#$n"
    }
}

/**
 * 1.2.0 · Los interruptores de Ajustes que, al ENCENDERLOS, piden la ventana «¿Seguro?» con sus riesgos reales.
 * Apagar nunca pide confirmación. Los textos de riesgo son los que ya existían (los `*_info` y avisos):
 * [riesgos] lista los recursos que se muestran, en ese orden, debajo de «Vas a activar «…»».

 * Pública (no `internal`) solo porque la usa la base protegida [PantallaTeclado].
 * [pantallaPropia]: el Modo abierto no usa esta ventana, sino su pantalla completa de aviso (ModoAbiertoActivity).
 */
enum class InterruptorDelicado(
    val pantalla: String,
    val etiqueta: Int,
    val riesgos: List<Int>,
    val pantallaPropia: Boolean = false,
) {
    GUIA("Ajustes", R.string.tkv_guia, listOf(R.string.tkv_aviso)),
    MODO_ABIERTO(
        "Ajustes", R.string.tkv_modo_abierto,
        listOf(R.string.tkv_riesgo_intro, R.string.tkv_riesgo_1, R.string.tkv_riesgo_2, R.string.tkv_riesgo_3, R.string.tkv_riesgo_siempre),
        pantallaPropia = true,
    ),
    BURBUJA("Ajustes", R.string.tkv_burbuja, listOf(R.string.tkv_burbuja_info)),
    /** 1.3.0 · Oído vivo de la guía (modo live): micrófono abierto entre tareas durante la sesión. */
    ESCUCHA_VIVA("Ajustes", R.string.tkv_vivo, listOf(R.string.tkv_vivo_riesgo)),
    /** 1.5.0 · «Hablar con la IA»: el micrófono se vuelve a abrir solo después de cada respuesta. */
    MICROFONO_ABIERTO("Ajustes", R.string.tkh_abierto, listOf(R.string.tkh_abierto_riesgo)),
    AUTOLLENADO("Ajustes", R.string.tka_autollenado, listOf(R.string.tka_autollenado_info, R.string.tka_autollenado_portapapeles)),
    CAPTURAS("Ajustes", R.string.tka_capturas, listOf(R.string.tka_capturas_info)),
    USAR_INTERNET("Internet y claves", R.string.tkn_usar, listOf(R.string.tkn_aviso, R.string.tkn_gratis_aviso, R.string.tkn_gasto_aviso)),
    CORREGIR_DICTADO("Internet y claves", R.string.tkn_corregir_dictado, listOf(R.string.tkn_corregir_dictado_info)),
    CORREGIR_PALABRAS("Internet y claves", R.string.tkn_corregir_palabras, listOf(R.string.tkn_corregir_palabras_info)),

    /** «Usar Groq», «Usar Gemini»…: el nombre lo pone la pantalla; Gemini y ChatGPT suman su propio aviso. */
    PROVEEDOR("Internet y claves", R.string.tkn_usar_proveedor, listOf(R.string.tkn_seguro_proveedor, R.string.tkn_gratis_aviso)),
    /** 1.5.0 · «Hablar y buscar»: buscar en la web cuando se pide en «Hablar con la IA». Casi todas lo cobran y puede usar lo que se ve. */
    BUSCAR_INTERNET("Internet y claves", R.string.tkn_buscar, listOf(R.string.tkn_buscar_riesgo)),
    VOZ_MEJORADA("Internet y claves", R.string.tkn_voz_usar, listOf(R.string.tkn_voz_aviso)),
    ;

    companion object {
        /** Solo encender pide confirmación. */
        fun pideConfirmacion(encender: Boolean): Boolean = encender

        /**
         * El valor que queda guardado. Encender sin aceptar (Cancelar, tocar fuera, atrás, o plegar el teléfono
         * con la ventana abierta) deja el interruptor como estaba: apagado.
         */
        fun valorFinal(anterior: Boolean, pedido: Boolean, aceptado: Boolean): Boolean = when {
            !pedido -> false
            anterior -> true
            else -> aceptado
        }
    }
}
