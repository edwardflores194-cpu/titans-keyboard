package com.titanskeyboard.keyboard.guia

import android.accessibilityservice.AccessibilityService
import android.content.SharedPreferences
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView
import com.titanskeyboard.keyboard.Interfaz
import com.titanskeyboard.keyboard.R

/**
 * v0.2.12 · Guía de pantalla · Servicio de Accesibilidad. Lo enciende el usuario a mano en Ajustes de
 * Android → Accesibilidad → Titans Keyboard · Guía de pantalla (la app solo abre esa pantalla).
 *
 * - Lee la ventana activa SOLO cuando la guía lo pide ([leer]); nunca en segundo plano, nada a disco ni a registros.
 * - Los eventos de cambio de pantalla solo se pasan a [PuenteGuia.alCambiarPantalla] si la guía está guiando,
 *   y solo con el nombre del paquete (sin contenido).
 * - 1.2.0 · Actúa SOLO cuando la guía lo pide ([actuar]): abre apps con el lanzador, Atrás e Inicio
 *   (performGlobalAction), desplaza (ACTION_SCROLL_FORWARD/BACKWARD del nodo desplazable) y toca con ACTION_CLICK
 *   el nodo que la guía ya leyó y marcó. Sin gestos, sin coordenadas, sin capturas (canPerformGestures sigue en
 *   false). Es la segunda llave: vuelve a mirar [PoliticaAcciones] con el nodo fresco y el modo actual.
 * - ACTION_SET_TEXT solo para una dirección web o búsqueda ([escribirDireccion]) que la guía ya aprobó.
 * - Con el Modo abierto encendido muestra siempre un distintivo «Modo abierto activo» (capa de
 *   Accesibilidad que no recibe toques), para que no se olvide.
 */
class GuiaAccesibilidad : AccessibilityService(), FuentePantalla {
    private val principal = Handler(Looper.getMainLooper())
    private val ajustes by lazy { AjustesGuia(this) }
    private val version by lazy { AjustesGuia.versionApp(this) }
    private var distintivo: View? = null
    private var ultimoContenido = 0L

    /** La última lectura (solo en memoria, para resaltar o escribir por índice). */
    @Volatile private var ultima: LectorPantalla.Lectura? = null

    private val oyenteAjustes = SharedPreferences.OnSharedPreferenceChangeListener { _, clave ->
        if (clave == null || clave in AjustesGuia.CLAVES_MODO) principal.post(::refrescarDistintivo)
        if (clave == null || clave in AjustesGuia.CLAVES_BURBUJA) principal.post(::refrescarBurbuja) // 1.2.0
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        Interfaz.actualizar(this)
        PuenteGuia.fuente = this
        getSharedPreferences(AjustesGuia.ARCHIVO, MODE_PRIVATE).registerOnSharedPreferenceChangeListener(oyenteAjustes)
        refrescarDistintivo()
        conectarAtajo() // 1.2.0
    }

    override fun onAccessibilityEvent(evento: AccessibilityEvent?) {
        val oyente = PuenteGuia.alCambiarPantalla ?: return // sin guía activa no se hace nada con los eventos
        evento ?: return
        val paquete = evento.packageName?.toString().orEmpty()
        if (paquete == packageName) return // el propio teclado (sus ventanas) no cuenta como cambio de pantalla
        when (evento.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                ultimoContenido = SystemClock.uptimeMillis()
                oyente(paquete)
            }
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                val ahora = SystemClock.uptimeMillis()
                if (ahora - ultimoContenido < ESPERA_CONTENIDO_MS) return
                ultimoContenido = ahora
                oyente(paquete)
            }
            else -> Unit // el servicio solo pide estos dos tipos de evento
        }
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        desconectar()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        desconectar()
        super.onDestroy()
    }

    private fun desconectar() {
        desconectarAtajo() // 1.2.0
        if (PuenteGuia.fuente === this) PuenteGuia.fuente = null
        ultima = null
        runCatching { getSharedPreferences(AjustesGuia.ARCHIVO, MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(oyenteAjustes) }
        principal.post {
            runCatching { PuenteGuia.dibujo?.quitar() }
            quitarDistintivo()
        }
    }

    // ---- FuentePantalla ----

    override fun leer(): ResultadoLectura = leerInterno(guardar = true)

    /** 1.2.0 · «Lee mi pantalla»/«Tradúcelo»: no reemplaza la lectura de la guía (el índice que espera el «sí»). */
    override fun leerParaMostrar(): ResultadoLectura = leerInterno(guardar = false)

    private fun leerInterno(guardar: Boolean): ResultadoLectura {
        if (guardar) ultima = null
        if (!ajustes.guiaEncendida) return ResultadoLectura.Bloqueada(MotivoBloqueo.GUIA_APAGADA)
        val abierto = ajustes.modoAbierto(version)
        val raiz = try {
            rootInActiveWindow
        } catch (_: RuntimeException) {
            null
        } ?: return ResultadoLectura.Bloqueada(MotivoBloqueo.SIN_VENTANA)
        val paquete = raiz.packageName?.toString().orEmpty()
        when (PoliticaPantalla.ventana(paquete, abierto, packageName, ajustes.paquetesExtra)) {
            PoliticaPantalla.Decision.LEER -> Unit
            PoliticaPantalla.Decision.APP_SENSIBLE -> return ResultadoLectura.Bloqueada(MotivoBloqueo.APP_SENSIBLE)
            PoliticaPantalla.Decision.SISTEMA_O_CLAVES -> return ResultadoLectura.Bloqueada(MotivoBloqueo.SISTEMA_O_CLAVES)
            PoliticaPantalla.Decision.PROPIA_APP -> return ResultadoLectura.Bloqueada(MotivoBloqueo.PROPIA_APP)
        }
        val lectura = try {
            LectorPantalla.extraer(LectorPantalla.NodoAndroid(raiz), abierto)
        } catch (_: RuntimeException) {
            return ResultadoLectura.Bloqueada(MotivoBloqueo.SIN_VENTANA) // la ventana cambió mientras se leía
        }
        if (guardar) ultima = lectura
        return ResultadoLectura.Texto(lectura.elementos, paquete, lectura.recortado, abierto)
    }

    override fun resaltar(indice: Int) {
        val elemento = ultima?.elementos?.getOrNull(indice) ?: return
        principal.post {
            val dibujo = PuenteGuia.dibujo ?: return@post
            runCatching { dibujo.mostrar(this, elemento.limites) }
        }
    }

    override fun quitarResalte() {
        principal.post { runCatching { PuenteGuia.dibujo?.quitar() } }
    }

    override fun escribirDireccion(indice: Int, texto: String): Boolean {
        val lectura = ultima ?: return false
        val elemento = lectura.elementos.getOrNull(indice) ?: return false
        if (!elemento.esCampo) return false
        val nodo = (lectura.nodos.getOrNull(indice) as? LectorPantalla.NodoAndroid)?.real ?: return false
        return try {
            if (!nodo.refresh()) return false
            val pistas = listOfNotNull(nodo.hintText?.toString(), nodo.contentDescription?.toString()).joinToString(" ")
            val campo = PoliticaPantalla.campo(nodo.isPassword, pistas, modoAbierto = false) // siempre con la regla segura
            if (!PoliticaPantalla.escrituraPermitida(texto, campo, nodo.isEditable)) return false
            val argumentos = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, texto.trim())
            }
            nodo.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, argumentos)
        } catch (_: RuntimeException) {
            false
        }
    }

    // ---- 1.2.0 · Actuar ----

    override fun actuar(accion: AccionPantalla, confirmado: Boolean): ResultadoAccion {
        if (!ajustes.guiaEncendida) return ResultadoAccion.SIN_SERVICIO
        if (EnlaceGuia.bloqueado(this) || EnlaceGuia.privado(this)) return ResultadoAccion.BLOQUEADA
        return try {
            when (accion) {
                AccionPantalla.Atras -> resultado(performGlobalAction(GLOBAL_ACTION_BACK))
                AccionPantalla.Inicio -> resultado(performGlobalAction(GLOBAL_ACTION_HOME))
                is AccionPantalla.AbrirApp -> abrirApp(accion, confirmado)
                is AccionPantalla.Desplazar -> desplazar(accion.abajo)
                is AccionPantalla.Tocar -> tocar(accion, confirmado)
                is AccionPantalla.Enviar -> enviar(accion)
            }
        } catch (_: RuntimeException) {
            ResultadoAccion.NO_SE_PUDO
        }
    }

    private fun resultado(hecho: Boolean) = if (hecho) ResultadoAccion.HECHO else ResultadoAccion.NO_SE_PUDO

    /**
     * Una app que se puede abrir: [componente] y [perfil] solo cuando viene de LauncherApps (para abrirla en otro
     * perfil, como el de trabajo o Dual Messenger).
     */
    private class Lanzable(val app: AppInstalada, val componente: android.content.ComponentName?, val perfil: android.os.UserHandle?)

    /**
     * Apps del lanzador. 1.3.0: se leen CADA vez que se pide una app (antes se guardaban 10 minutos y una app
     * recién puesta o cambiada podía no estar). Con LauncherApps se ven también las de otros perfiles de la persona
     * (trabajo, Dual Messenger) si Android lo deja; si no, la lista de siempre (PackageManager). Da igual en qué
     * carpeta, página o barra esté el ícono. Solo en memoria, fuera del hilo principal.
     */
    private fun appsLanzador(): List<Lanzable> {
        val lista = ArrayList<Lanzable>()
        val yo = android.os.Process.myUserHandle()
        try {
            val lanzador = getSystemService(android.content.pm.LauncherApps::class.java)
            for (perfil in lanzador?.profiles.orEmpty()) {
                if (lanzador == null) break
                val actividades = try { lanzador.getActivityList(null, perfil) } catch (_: RuntimeException) { continue }
                val principal = perfil == yo
                for (a in actividades.orEmpty()) {
                    val componente = a.componentName ?: continue
                    lista += Lanzable(AppInstalada(a.label?.toString().orEmpty(), componente.packageName, otroPerfil = !principal),
                        componente, if (principal) null else perfil)
                }
            }
        } catch (_: RuntimeException) {
            lista.clear()
        }
        if (lista.none { !it.app.otroPerfil }) {
            // Respaldo: la lista de siempre del perfil principal.
            val pm = packageManager
            val intento = android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_LAUNCHER)
            try {
                for (info in pm.queryIntentActivities(intento, 0)) {
                    lista += Lanzable(AppInstalada(info.loadLabel(pm)?.toString().orEmpty(), info.activityInfo?.packageName.orEmpty()), null, null)
                }
            } catch (_: RuntimeException) {
                Unit
            }
        }
        return lista
    }

    /**
     * Con el lanzador: solo apps que se ven en la pantalla de apps (en cualquier carpeta o página), nunca este
     * teclado. No toca nada dentro. Si la pidió la IA y es de dinero, del sistema o de contraseñas, hace falta el «sí»
     * ([PoliticaAcciones.abrir]). 1.3.0: si no la encuentra, dice cuántas apps vio y las 3 más parecidas.
     */
    private fun abrirApp(accion: AccionPantalla.AbrirApp, confirmado: Boolean): ResultadoAccion {
        val lanzables = appsLanzador()
        val apps = lanzables.map { it.app }
        val extra = ajustes.paquetesExtra
        val (app, puntos) = when (val eleccion = BuscarApp.elegir(accion.nombre, apps, packageName)) {
            is BuscarApp.Eleccion.Una -> eleccion.app to eleccion.puntos
            // Varias apps encajan igual («insta»): se pregunta cuál (sin decir en voz alta las delicadas).
            is BuscarApp.Eleccion.Empate -> return ResultadoAccion(ResultadoAccion.Estado.NO_ENCONTRADA,
                parecidas = eleccion.apps.filterNot { BuscarApp.delicada(it, extra) }
                    .map { OcultarDatos.limpiar(it.etiqueta).take(BuscarApp.MAXIMO_NOMBRE) }.distinct(),
                appsVistas = apps.count { it.paquete != packageName }, empate = true)
            BuscarApp.Eleccion.Ninguna -> return ResultadoAccion(ResultadoAccion.Estado.NO_ENCONTRADA,
                parecidas = BuscarApp.parecidas(accion.nombre, apps, packageName, extra = extra),
                appsVistas = apps.count { it.paquete != packageName })
        }
        val elegida = lanzables.first { it.app === app }
        // Un nombre solo parecido que cae en una app delicada pide el «sí», aunque lo haya dicho la persona.
        val veredicto = PoliticaAcciones.peor(PoliticaAcciones.abrir(app.paquete, accion.porIA, extra),
            if (BuscarApp.pideSi(puntos, app, extra)) PoliticaAcciones.Veredicto(PoliticaAcciones.Permiso.PREGUNTAR, PoliticaAcciones.Motivo.DELICADO)
            else PoliticaAcciones.Veredicto(PoliticaAcciones.Permiso.LIBRE, PoliticaAcciones.Motivo.NINGUNO))
        when (veredicto.permiso) {
            PoliticaAcciones.Permiso.BLOQUEADO -> return ResultadoAccion.BLOQUEADA
            PoliticaAcciones.Permiso.PREGUNTAR -> if (!confirmado) return ResultadoAccion(ResultadoAccion.Estado.FALTA_SI, app.etiqueta)
            PoliticaAcciones.Permiso.LIBRE -> Unit
        }
        if (elegida.perfil != null && elegida.componente != null) {
            // Otro perfil de la persona: se abre con LauncherApps (la misma regla de arriba ya se miró con su paquete).
            val lanzador = getSystemService(android.content.pm.LauncherApps::class.java) ?: return ResultadoAccion.NO_SE_PUDO
            lanzador.startMainActivity(elegida.componente, elegida.perfil, null, null)
            return ResultadoAccion(ResultadoAccion.Estado.HECHO, app.etiqueta)
        }
        val intent = packageManager.getLaunchIntentForPackage(app.paquete) ?: return ResultadoAccion.NO_ENCONTRADA
        intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        startActivity(intent)
        return ResultadoAccion(ResultadoAccion.Estado.HECHO, app.etiqueta)
    }

    /**
     * 1.3.0 · «Buscar» con la tecla del teclado (ACTION_IME_ENTER) en el campo de dirección o búsqueda de la última
     * lectura DE LA GUÍA, donde la guía acaba de escribir. Segunda llave ([Revalidar.enviar]) con el nodo y la pantalla
     * frescos. No relee la lectura guardada (así el botón «Buscar» de respaldo sigue con los mismos números).
     */
    private fun enviar(accion: AccionPantalla.Enviar): ResultadoAccion {
        val lectura = ultima ?: return ResultadoAccion.NO_SE_PUDO
        val anterior = lectura.elementos.getOrNull(accion.indice) ?: return ResultadoAccion.NO_SE_PUDO
        if (!anterior.esCampo) return ResultadoAccion.NO_SE_PUDO
        val nodo = (lectura.nodos.getOrNull(accion.indice) as? LectorPantalla.NodoAndroid)?.real ?: return ResultadoAccion.NO_SE_PUDO
        if (!nodo.refresh() || !nodo.isVisibleToUser) return ResultadoAccion.NO_SE_PUDO
        val abierto = ajustes.modoAbierto(version)
        val raiz = rootInActiveWindow ?: return ResultadoAccion.NO_SE_PUDO
        val paquete = raiz.packageName?.toString().orEmpty()
        val fresca = LectorPantalla.extraer(LectorPantalla.NodoAndroid(raiz), abierto).elementos.map { it.visible() }
        // Solo el rótulo (pista y descripción), nunca lo que el campo tiene escrito.
        val pistas = listOfNotNull(EscrituraWeb.rotuloDeCampo(anterior.texto), nodo.hintText?.toString(),
            nodo.contentDescription?.toString()).joinToString(" ")
        val estado = Revalidar.enviar(
            esperado = accion.texto,
            enCampo = nodo.text?.toString(),
            editable = nodo.isEditable,
            contrasena = nodo.isPassword,
            pistas = pistas,
            ventana = PoliticaPantalla.ventana(paquete, abierto, packageName, ajustes.paquetesExtra),
            pantallaFresca = fresca,
            contexto = ContextoPantalla(paquete, abierto, ajustes.paquetesExtra, delicadoPregunta = PuenteGuia.delicadoPregunta),
        )
        if (estado != ResultadoAccion.Estado.HECHO) return ResultadoAccion(estado)
        // La tecla «Buscar» solo la ofrece un campo con el foco: se le da primero (no toca nada más).
        if (!nodo.isFocused) {
            nodo.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            nodo.refresh()
        }
        val tecla = AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER
        if (nodo.actionList.none { it.id == tecla.id }) return ResultadoAccion.NO_SE_PUDO
        return resultado(nodo.performAction(tecla.id))
    }

    /**
     * El contenedor desplazable más grande de la ventana activa, prefiriendo uno VERTICAL (una lista) a uno
     * horizontal (un carrusel). Solo si la app se puede tocar. Fuera del hilo principal.
     */
    private fun desplazar(abajo: Boolean): ResultadoAccion {
        val raiz = rootInActiveWindow ?: return ResultadoAccion.NO_SE_PUDO
        val contexto = ContextoPantalla(raiz.packageName?.toString().orEmpty(), ajustes.modoAbierto(version), ajustes.paquetesExtra)
        if (PoliticaAcciones.desplazar(contexto).permiso != PoliticaAcciones.Permiso.LIBRE) return ResultadoAccion.BLOQUEADA
        var vertical: AccessibilityNodeInfo? = null
        var areaVertical = 0
        var cualquiera: AccessibilityNodeInfo? = null
        var areaCualquiera = 0
        val pendientes = ArrayDeque<AccessibilityNodeInfo>().apply { add(raiz) }
        var vistos = 0
        val caja = android.graphics.Rect()
        while (pendientes.isNotEmpty() && vistos < LectorPantalla.MAX_NODOS) {
            val nodo = pendientes.removeFirst()
            vistos++
            if (!nodo.isVisibleToUser) continue
            if (nodo.isScrollable) {
                nodo.getBoundsInScreen(caja)
                val a = caja.width() * caja.height()
                if (a > areaCualquiera) { areaCualquiera = a; cualquiera = nodo }
                if (esVertical(nodo, caja) && a > areaVertical) { areaVertical = a; vertical = nodo }
            }
            for (i in 0 until nodo.childCount) nodo.getChild(i)?.let(pendientes::add)
        }
        val objetivo = vertical ?: cualquiera ?: return ResultadoAccion.NO_SE_PUDO
        val accion = if (abajo) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        return resultado(objetivo.performAction(accion))
    }

    private fun esVertical(nodo: AccessibilityNodeInfo, caja: android.graphics.Rect): Boolean {
        if (nodo.className?.toString()?.contains("Horizontal", ignoreCase = true) == true) return false
        val coleccion = nodo.collectionInfo
        if (coleccion != null && coleccion.rowCount == 1 && coleccion.columnCount > 1) return false
        val acciones = nodo.actionList
        if (acciones.contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN) ||
            acciones.contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP)) return true
        if (acciones.contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_LEFT) ||
            acciones.contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_RIGHT)) return false
        return caja.height() >= caja.width() / 2
    }

    /**
     * ACTION_CLICK sobre el nodo [Tocar.indice] de la última lectura DE LA GUÍA. Segunda llave ([Revalidar.tocar]):
     * el nodo fresco debe decir exactamente lo anunciado o confirmado y estar en el mismo lugar; la política se
     * mira con la pantalla FRESCA (claves, pagos, diálogos) y también con el texto del nodo que recibe el clic (si es
     * un padre). Fuera del hilo principal.
     */
    private fun tocar(accion: AccionPantalla.Tocar, confirmado: Boolean): ResultadoAccion {
        val lectura = ultima ?: return ResultadoAccion.NO_SE_PUDO
        val anterior = lectura.elementos.getOrNull(accion.indice) ?: return ResultadoAccion.NO_SE_PUDO
        val nodo = (lectura.nodos.getOrNull(accion.indice) as? LectorPantalla.NodoAndroid)?.real ?: return ResultadoAccion.NO_SE_PUDO
        if (!nodo.refresh() || !nodo.isVisibleToUser) return ResultadoAccion.NO_SE_PUDO
        val abierto = ajustes.modoAbierto(version)
        val raiz = rootInActiveWindow ?: return ResultadoAccion.NO_SE_PUDO
        val paquete = raiz.packageName?.toString().orEmpty()
        if (PoliticaPantalla.ventana(paquete, abierto, packageName, ajustes.paquetesExtra) != PoliticaPantalla.Decision.LEER) {
            return ResultadoAccion.BLOQUEADA
        }
        val fresca = LectorPantalla.extraer(LectorPantalla.NodoAndroid(raiz), abierto).elementos
        val limitesAhora = android.graphics.Rect().also(nodo::getBoundsInScreen).let(Limites::de)
        val propio = LectorPantalla.extraer(LectorPantalla.NodoAndroid(nodo), abierto).elementos.firstOrNull()
        // El mismo elemento dentro de la pantalla fresca (para que la política no lo cuente como «otro»).
        val enFresca = fresca.firstOrNull { it.texto == propio?.texto && it.limites == limitesAhora }
        val fresco = propio?.visible()?.copy(indice = enFresca?.indice ?: -1)
        // El propio nodo o, si no se puede tocar, el primer padre que sí (hasta 4 niveles).
        var objetivo: AccessibilityNodeInfo? = nodo
        var nivel = 0
        while (objetivo != null && !objetivo.isClickable && nivel < 4) {
            objetivo = objetivo.parent
            nivel++
        }
        val destino = objetivo?.takeIf { it.isClickable && it.isEnabled } ?: return ResultadoAccion.NO_SE_PUDO
        val textoDestino = if (destino == nodo) null else {
            LectorPantalla.extraer(LectorPantalla.NodoAndroid(destino), abierto).elementos.firstOrNull()?.texto
        }
        val estado = Revalidar.tocar(
            esperado = accion.texto,
            anterior = anterior.texto,
            fresco = fresco,
            limitesAntes = anterior.limites,
            limitesAhora = limitesAhora,
            destino = textoDestino,
            contrasena = nodo.isPassword || destino.isPassword,
            pantallaFresca = fresca.map { it.visible() },
            contexto = ContextoPantalla(paquete, abierto, ajustes.paquetesExtra, delicadoPregunta = PuenteGuia.delicadoPregunta),
            confirmado = confirmado,
        )
        if (estado != ResultadoAccion.Estado.HECHO) return ResultadoAccion(estado)
        return resultado(destino.performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }

    // ---- Distintivo «Modo abierto activo» ----

    private fun refrescarDistintivo() {
        if (ajustes.guiaEncendida && ajustes.modoAbierto(version)) mostrarDistintivo() else quitarDistintivo()
    }

    private fun mostrarDistintivo() {
        if (distintivo != null) return
        val gestor = getSystemService(WindowManager::class.java) ?: return
        val densidad = resources.displayMetrics.density
        val vista = TextView(this).apply {
            setText(R.string.tk_guia_distintivo)
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFF15120C.toInt())
            val px = (8 * densidad).toInt()
            setPadding(px, px / 3, px, px / 3)
            background = GradientDrawable().apply {
                setColor(0xE6D8B46A.toInt())
                cornerRadius = 10 * densidad
            }
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val parametros = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = (34 * densidad).toInt()
        }
        try {
            gestor.addView(vista, parametros)
            distintivo = vista
        } catch (_: RuntimeException) {
            distintivo = null
        }
    }

    private fun quitarDistintivo() {
        val vista = distintivo ?: return
        distintivo = null
        runCatching { getSystemService(WindowManager::class.java)?.removeView(vista) }
    }

    // ---- 1.2.0 · Atajo de Accesibilidad, menú dorado y burbuja de la guía ----

    private var conectado = false
    private var burbuja: BurbujaGuia? = null
    private var menu: MenuDorado? = null
    private val oyenteEstado: () -> Unit = { principal.post(::refrescarBurbuja) }

    private val atajo = object : android.accessibilityservice.AccessibilityButtonController.AccessibilityButtonCallback() {
        override fun onClicked(controlador: android.accessibilityservice.AccessibilityButtonController) = alAtajo()
    }

    /** Pantalla apagada o bloqueada: fuera burbuja y menú. Al desbloquear vuelve la burbuja (si toca). */
    private val pantalla = object : android.content.BroadcastReceiver() {
        override fun onReceive(contexto: android.content.Context, intent: android.content.Intent?) {
            when (intent?.action) {
                android.content.Intent.ACTION_SCREEN_OFF -> {
                    menu?.cerrar()
                    burbuja?.quitar()
                    ControlGuia.siExiste()?.pantallaApagada() // 1.3.0: la sesión de la guía se apaga
                }
                android.content.Intent.ACTION_USER_PRESENT, android.content.Intent.ACTION_SCREEN_ON -> refrescarBurbuja()
                // 1.3.0 · La lista de apps para «abre X» se lee cada vez (LauncherApps): ya no hace falta oír los paquetes.
            }
        }
    }
    private var receptoresPuestos = false

    private fun ponerReceptores() {
        if (receptoresPuestos) return
        try {
            registerReceiver(pantalla, android.content.IntentFilter().apply {
                addAction(android.content.Intent.ACTION_SCREEN_OFF)
                addAction(android.content.Intent.ACTION_SCREEN_ON)
                addAction(android.content.Intent.ACTION_USER_PRESENT)
            }, noExportado())
            receptoresPuestos = true
        } catch (_: RuntimeException) {
            runCatching { unregisterReceiver(pantalla) }
        }
    }

    /** Solo avisos del sistema, nunca de otras apps (la marca existe desde Android 13). */
    private fun noExportado(): Int =
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) RECEIVER_NOT_EXPORTED else 0

    private fun quitarReceptores() {
        if (!receptoresPuestos) return
        receptoresPuestos = false
        runCatching { unregisterReceiver(pantalla) }
    }

    /** Plegar o desplegar el Fold: la burbuja se recoloca según la fracción guardada. */
    override fun onConfigurationChanged(nueva: android.content.res.Configuration) {
        super.onConfigurationChanged(nueva)
        principal.post { burbuja?.recolocar() }
    }

    private fun conectarAtajo() {
        conectado = true
        ponerReceptores()
        runCatching { accessibilityButtonController.registerAccessibilityButtonCallback(atajo, principal) }
        EnlaceGuia.observar(oyenteEstado)
        refrescarBurbuja()
    }

    private fun desconectarAtajo() {
        conectado = false
        quitarReceptores()
        runCatching { accessibilityButtonController.unregisterAccessibilityButtonCallback(atajo) }
        EnlaceGuia.dejarDeObservar(oyenteEstado)
        principal.post {
            burbuja?.quitar()
            burbuja = null
            menu?.cerrar()
            menu = null
        }
    }

    /**
     * El atajo de Accesibilidad (o un toque a la burbuja): abre el menú dorado. Lo decide [ReglasAtajo]
     * (teléfono bloqueado: nada; guía apagada: solo un aviso).
     */
    fun alAtajo() {
        if (!conectado) return
        if (EnlaceGuia.bloqueado(this)) return // con el teléfono bloqueado no se abre nada
        if (menu?.abierto == true) {
            menu?.cerrar()
            return
        }
        // 1.2.0 · Con una guía activa el atajo (o la burbuja) la corta al instante; si espera un «sí», menú con «Sí».
        ControlGuia.siExiste()?.let { control ->
            val pregunta = control.bucle.preguntaActual
            if (pregunta != null) {
                abrirMenu(listOf(MenuDorado.Opcion.SI, MenuDorado.Opcion.PARAR), pregunta)
                return
            }
            // 1.3.0 · Con la ventanita, si la guía espera a la persona el atajo es para hablar; si piensa o actúa (o el
            // oído vivo está abierto), lo corta al instante (ver AtajoEnSesion).
            when (AtajoEnSesion.de(control.sesionActiva, control.bucle.activa,
                control.bucle.esperaPersona, control.sesion.fase, viva = control.sesion.viva)) {
                AtajoEnSesion.Que.HABLAR -> {
                    if (EnlaceGuia.privado(this)) EnlaceGuia.aviso(this, EnlaceGuia.avisoPrivado(this)) else escucharMeta()
                    return
                }
                AtajoEnSesion.Que.CORTAR -> {
                    control.cortarConAtajo()
                    return
                }
                AtajoEnSesion.Que.NADA -> Unit
            }
        }
        EnlaceGuia.alAtajo(this, menu = { abrirMenu() }, vivo = { empezarVivo() })
    }

    /**
     * 1.3.0 · Con «Escuchar entre tareas»: abre la sesión con el oído vivo. El servicio en primer plano
     * (micrófono) se arranca desde una ventanita invisible que se cierra al instante: así Android lo cuenta como
     * iniciado por la persona y deja usar el micrófono con la app de fondo.
     */
    private fun empezarVivo() {
        if (EnlaceGuia.privado(this)) {
            EnlaceGuia.aviso(this, EnlaceGuia.avisoPrivado(this))
            return
        }
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            EnlaceGuia.aviso(this, com.titanskeyboard.keyboard.Interfaz.t(
                "Para escucharte, permite el micrófono a Titans Keyboard en sus Ajustes.",
                "To hear you, allow the microphone for Titans Keyboard in its settings.",
            ))
            return
        }
        val control = ControlGuia.de(this)
        if (!control.empezarViva()) return
        try {
            startActivity(android.content.Intent(this, ArranqueOidoVivoActivity::class.java)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_NO_ANIMATION))
        } catch (_: RuntimeException) {
            control.cerrarViva(CierreSesion.SIN_MICROFONO)
        }
    }

    /** El oyente que cierra el menú «Sí, tócalo» en cuanto la guía deja de esperar ese «sí». */
    private var vigiaSi: ((ControlGuia.Vista) -> Unit)? = null

    private fun quitarVigiaSi() {
        vigiaSi?.let { ControlGuia.siExiste()?.dejarDeObservar(it) }
        vigiaSi = null
    }

    private fun abrirMenu(opciones: List<MenuDorado.Opcion> = MenuDorado.NORMAL, pregunta: Long? = null) {
        if (!conectado || EnlaceGuia.bloqueado(this)) return
        val actual = menu ?: MenuDorado(this).also { menu = it }
        quitarVigiaSi()
        if (pregunta != null) {
            val vigia: (ControlGuia.Vista) -> Unit = {
                if (ControlGuia.siExiste()?.bucle?.preguntaActual != pregunta) {
                    principal.post {
                        menu?.cerrar()
                        quitarVigiaSi()
                    }
                }
            }
            vigiaSi = vigia
            ControlGuia.de(this).observar(vigia)
        }
        actual.mostrar(opciones) { opcion ->
            quitarVigiaSi()
            val control = ControlGuia.de(this)
            if (!ReglasAtajo.menuPermitido(opcion, EnlaceGuia.privado(this))) {
                // Modo privado: «Guíame» y «Tradúcelo» usan la IA o la nube; solo un aviso.
                EnlaceGuia.aviso(this, EnlaceGuia.avisoPrivado(this))
                return@mostrar
            }
            when (opcion) {
                MenuDorado.Opcion.GUIAME -> escucharMeta()
                MenuDorado.Opcion.LEER -> control.leerPantalla()
                MenuDorado.Opcion.TRADUCIR -> control.traducirPantalla()
                MenuDorado.Opcion.SI -> control.confirmar(true, pregunta)
                MenuDorado.Opcion.PARAR -> {
                    control.parar()
                    control.callar()
                }
            }
        }
    }

    /** «Guíame» desde el menú: una ventanita que escucha la meta con el dictado local del teclado. */
    private fun escucharMeta() {
        try {
            startActivity(android.content.Intent(this, EscucharMetaActivity::class.java)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_NO_ANIMATION))
        } catch (_: RuntimeException) {
            ControlGuia.de(this).avisoPanel(com.titanskeyboard.keyboard.Interfaz.t(
                "No pude abrir el micrófono para escuchar tu meta.", "I couldn’t open the microphone to hear your goal."))
        }
    }

    private fun refrescarBurbuja() {
        val ver = ReglasBurbuja.visible(
            guiaEncendida = ajustes.guiaEncendida,
            servicioConectado = conectado,
            burbujaEncendida = ajustes.burbujaGuia,
            tecladoVisible = EnlaceGuia.tecladoVisible,
            bloqueado = EnlaceGuia.bloqueado(this),
        )
        if (!ver) {
            burbuja?.quitar()
            return
        }
        val actual = burbuja ?: BurbujaGuia(this, ajustes) { alAtajo() }.also { burbuja = it }
        actual.mostrar()
        actual.escuchando = EnlaceGuia.escuchando
    }

    private companion object {
        const val ESPERA_CONTENIDO_MS = 700L
    }
}
