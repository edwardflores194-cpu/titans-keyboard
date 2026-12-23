package com.titanskeyboard.keyboard

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.CursorAnchorInfo
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.InputMethodSubtype
import com.titanskeyboard.core.audio.CoordinadorAudio
import java.util.concurrent.Executors

/** v0.2.10: idioma de las teclas que escogió la persona («ES» o «EN»); sin guardar = el del teléfono. */
internal const val IDIOMA_TECLAS = "idioma_teclas"

class TitansInputMethodService : InputMethodService() {
    internal val teclas = Teclas()
    private val editor = EditorActivo()
    private val sesion = SesionDictado()
    private val worker = Executors.newSingleThreadExecutor()
    private val observacionCursor = Executors.newSingleThreadExecutor()
    private val motor: CapturaDictado by lazy { CapturaDictado(applicationContext) }
    private var politica = PoliticaEditor(false, false)
    private var vista: TecladoVista? = null
    private var visible = false
    private var ampliado = false
    private var privado = false
    /** v0.2.8: «Pantalla grande» de Ajustes (fila Todo, Copiar, Pegar… con las teclas a la vista). */
    private var pantallaGrande = false
    /** v0.2.8: Pantalla grande y Modo privado se cambian en Ajustes; el teclado los sigue al momento. */
    private val cambiosAjustes = android.content.SharedPreferences.OnSharedPreferenceChangeListener { prefs, clave ->
        // v0.2.10/1.3.0 (revisión): escoger motor en Ajustes vuelve a darle una oportunidad a Canary.
        if (MotorLocal.reintentaCanary(clave)) canaryFalloSesion = false
        // 1.4.0: encender Parakeet o volver a descargarlo le da otra oportunidad si falló al cargar.
        if (MotorLocal.reintentaParakeet(clave)) parakeetFalloSesion = false
        when (clave) {
            AjustesBarra.PRIVADO -> {
                val nuevo = AjustesBarra.privado(prefs)
                if (nuevo != privado) aplicarPrivado(nuevo)
            }
            AjustesBarra.PANTALLA_GRANDE -> {
                pantallaGrande = AjustesBarra.pantallaGrande(prefs)
                presentar()
            }
            // v0.2.10 · Parte 2: «Teclado dividido» cambiado en Ajustes; se redibujan solo las teclas.
            // 1.3.0: también el estilo nuevo y el tamaño de las teclas.
            // 1.5.0: y el estilo de cada pantalla (abierta y cerrada).
            ModoDividido.CLAVE, EstiloTeclado.CLAVE, in EstiloPorPantalla.CLAVES, in TamanoTeclas.CLAVES -> {
                vista?.dibujarTeclas()
                presentar()
            }
            // 1.3.0: «Restablecer altura» en Ajustes (o lo que guardó la barrita, que ya está aplicado).
            in DesplazamientoTeclado.CLAVES -> {
                vista?.aplicarDesplazamiento()
                presentar()
            }
            // 1.2.0: apagar «Autocompletar de contraseñas y códigos» quita al momento lo que hubiera en la barra.
            AjustesAutollenado.CLAVE -> if (!AjustesAutollenado.encendido(prefs)) olvidarAutollenado()
        }
    }
    private var aviso: Int? = null
    private var turnoDictado: SesionDictado.Captura? = null
    private var cursorObservado: InputConnection? = null
    private var cursorFuera = false
    /** Campo abierto ahora (solo su configuración, nunca su texto). Sirve para reconocer reinicios (I-1). */
    private var campo: CampoEditor? = null
    private var tipoCampo = 0
    private var opcionesCampo = 0
    internal var generacionEditor = 0L
        private set
    internal var generacionGesto = 0L
        private set
    private fun cambiarDestino() {
        generacionGesto++
        vista?.limpiarGestos()
        descartarSugerencias()
    }
    internal val multilinea: Boolean get() = politica.multilínea
    private val preferencias by lazy { getSharedPreferences("titans_keyboard", MODE_PRIVATE) }
    /** v0.2.10 · Parte 2: Automático (de fábrica), Siempre o Nunca. */
    internal val modoDividido: ModoDividido get() = ModoDividido.leer(preferencias)
    /** 1.3.0: estilo del teclado (lee el ajuste viejo si nunca se escogió) y tamaño de las teclas. */
    /** 1.5.0: el que toca para este ancho (pantalla abierta o teléfono cerrado). */
    internal fun estiloTeclado(anchoDp: Int): OpcionEstilo =
        EstiloPorPantalla.leer(preferencias, EstiloPorPantalla.esAbierta(anchoDp, resources.configuration.screenHeightDp))
    internal val tamanoTeclas: TamanoTeclas get() = TamanoTeclas.leer(preferencias)
    internal fun desplazamiento(postura: DesplazamientoTeclado.Postura): Int = DesplazamientoTeclado.leer(preferencias, postura)
    internal fun guardarDesplazamiento(postura: DesplazamientoTeclado.Postura, valor: Int) {
        if (DesplazamientoTeclado.leer(preferencias, postura) != valor) DesplazamientoTeclado.guardar(preferencias, postura, valor)
    }
    private var navegacionDeFabrica: Int? = null

    /** 1.5.0: con un estilo de otro color, la franja de gestos de abajo lleva el mismo fondo que el teclado. */
    @Suppress("DEPRECATION")
    internal fun pintarNavegacion(paleta: Paleta) {
        val ventana = window?.window ?: return
        val claro = android.graphics.Color.luminance(paleta.fondo) > .5f
        if (paleta == Paleta.FABRICA) ventana.navigationBarColor = navegacionDeFabrica ?: return
        else {
            if (navegacionDeFabrica == null) navegacionDeFabrica = ventana.navigationBarColor
            ventana.navigationBarColor = paleta.fondo
        }
        val barras = android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        ventana.insetsController?.setSystemBarsAppearance(if (claro) barras else 0, barras)
    }
    /** 1.3.0: en Limpio «Pantalla grande» no muestra la fila de editar salvo que se pida en Ajustes. */
    private val pantallaGrandeEfectiva: Boolean get() = pantallaGrande && vista?.permiteFilaEditar() != false
    private val memoria by lazy { MemoriaEscritura.de(applicationContext) }
    private var permiteSugerencias = false
    private var versionSugerencias = 0L
    private var actual: PalabraActual? = null
    private var opciones = emptyList<String>()
    private var destinoRevision: DestinoRevision? = null
    private var idiomaCaptura = Idioma.ES
    private var modoEscritura = ModoEscritura.NATURAL
    internal var bluetooth = false
        private set
    /** 1.4.0: se está grabando, pero el motor tarda en cargar (se dice en vez de «Grabando»). */
    internal var motorCargando = false
        private set
    /** v0.2.2: mano con la que el usuario sostiene el teléfono (Insertar a ese lado). */
    internal var mano = ManoTeclado.DERECHA
        private set
    /** v0.2.3 · A: el dictado esconde las teclas hasta Insertar, Cancelar o Cerrar. */
    internal var vozSinTeclas = false
        private set

    /**
     * v0.2.4: «Escuchar» sin selección lee lo copiado sin teclas. El texto solo vive aquí y en la
     * zona de voz mientras se lee; al terminar o al tocar Parar se borra y vuelven las teclas.
     * Nunca se guarda ni se escribe en registros.
     */
    internal var leyendoCopiado = false
        private set
    internal var textoEnLectura = ""
        private set
    /** v0.2.6: qué voz suena en la lectura de lo copiado («Voz mejorada» o «Voz del teléfono»). */
    internal var vozEnLectura: VozLectura? = null
        private set
    private var lectorCopiado: LectorCopiado? = null

    /** Empieza a leer lo copiado: esconde las teclas y muestra el texto en grande con «Parar». */
    private fun leerCopiado(texto: String, idioma: Idioma) {
        soltarLectura()
        cambiarDestino()
        aviso = null
        ampliado = false
        destinoRevision = null
        leyendoCopiado = true
        textoEnLectura = texto
        vozEnLectura = null
        presentar()
        val lector = lectorCopiado ?: crearLectorCopiado().also { lectorCopiado = it }
        lector.abrir(texto, idioma)
    }

    /**
     * v0.2.6: la voz del teléfono de siempre y, si la app la tiene encendida y con clave, la «Voz
     * mejorada». Cualquier fallo de la voz mejorada cae a la del teléfono sin perder la lectura.
     */
    private fun crearLectorCopiado(): LectorCopiado {
        val permitido = { leyendoCopiado && revisionPermitida() }
        val telefono = LectorLocal(this, permitido, ::lecturaConcluida, seguirConAvisoCorto = true) { }
        return LectorCopiado(
            voz = { ReglasVozMejorada.de(this) },
            telefono = object : LectorDeTexto {
                override fun abrir(texto: String, idioma: Idioma) = telefono.abrir(texto, idioma)
                override fun cerrar() = telefono.cerrar()
            },
            reproductor = ReproductorPcm(this),
            permitido = permitido,
            alConcluir = ::lecturaConcluida,
            alVoz = { cual ->
                if (leyendoCopiado) {
                    vozEnLectura = cual
                    presentar()
                }
            },
        )
    }

    /** Botón «Parar»: se calla, borra el texto y vuelven las teclas. */
    internal fun pararLectura() {
        if (!leyendoCopiado) return
        soltarLectura()
        presentar()
    }

    /** La lectura acabó sola (terminó, falló o otra app tomó el audio): lo mismo que Parar, con aviso. */
    private fun lecturaConcluida(ultimo: String) {
        if (!leyendoCopiado) return
        val fin = FinLectura.de(ultimo)
        soltarLectura()
        aviso = when (fin) {
            FinLectura.TERMINADA -> null
            FinLectura.PAUSA -> R.string.tk_lectura_pausa
            FinLectura.OCUPADO -> R.string.tk_lectura_ocupado
            // 1.4.0: si falta la voz, lo dice claro («No hay voz en español instalada») con «Instalar voz».
            FinLectura.FALLO -> VozInstalada.aviso(ultimo)
        }
        presentar()
    }

    /** Detiene la voz, suelta el foco de audio y borra el texto (sin redibujar). */
    private fun soltarLectura() {
        val estaba = leyendoCopiado
        leyendoCopiado = false
        textoEnLectura = ""
        vozEnLectura = null
        if (estaba) lectorCopiado?.cerrar()
    }

    /** Botón «Teclado»: vuelven las teclas sin perder el texto dictado ni el borrador. */
    internal fun mostrarTeclas() {
        // v0.2.8: también devuelve las teclas de una Revisión que se amplió sola (Escuchar o Responder en pantalla baja).
        if (!ModoVoz.puedeDevolverTeclas(vozSinTeclas, enRevision, ampliado)) return
        vozSinTeclas = false
        ampliado = false
        presentar()
    }
    /**
     * 1.3.0: la regla está en [ReglaSugerencias]. Si la memoria cifrada no se pudo leer (Keystore), las
     * sugerencias siguen con el diccionario grande y los pares base, sin la memoria personal y sin aprender.
     */
    private val bloqueoSugerencias: MotivoSinSugerencia?
        get() = ReglaSugerencias.bloqueo(permiteSugerencias, politica.permiteDictado, privado, memoria.estadoSugerencias)
    internal val mostrarSugerencias get() = avanzado && bloqueoSugerencias == null

    /** 1.3.0 · «Diagnóstico de sugerencias»: solo números por idioma y motivo, nunca texto. */
    private val diagnosticoSugerencias by lazy { DiagnosticoSugerencias.de(applicationContext) }

    /** El último motivo anotado (null = salieron sugerencias o no hubo nada que anotar). */
    private var ultimoMotivo: MotivoSinSugerencia? = null

    /** 1.3.0 (revisión): nunca se cuenta por tecla en contraseñas, campos privados ni modo privado. */
    private val politicaDiagnostico = PoliticaDiagnostico()

    private fun anotar(motivo: MotivoSinSugerencia?) {
        ultimoMotivo = motivo
        if (avanzado && politicaDiagnostico.debeAnotar(motivo, generacionEditor)) diagnosticoSugerencias.anotar(teclas.idioma, motivo)
    }

    /** Por qué [palabraEnCursor] no dio palabra (null = el cursor simplemente no está tras una palabra). */
    private var motivoCursor: MotivoSinSugerencia? = null
    private val enRevision get() = vista?.revision?.activo == true
    private val avanzado by lazy { resources.getBoolean(R.bool.tk_dictado_avanzado) }

    private val apagar = object : android.content.BroadcastReceiver() {
        override fun onReceive(contexto: android.content.Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) cerrarEditor()
        }
    }

    override fun onCreate() {
        super.onCreate()
        // 1.3.0 · «Insértalo» por voz en la guía = el botón «Insertar» del panel (mismas reglas).
        com.titanskeyboard.keyboard.guia.ControlGuia.insertador = insertadorGuia
        val filtro = android.content.IntentFilter(Intent.ACTION_SCREEN_OFF)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(apagar, filtro, RECEIVER_NOT_EXPORTED)
        else registerReceiver(apagar, filtro)
        privado = AjustesBarra.privado(preferencias)
        pantallaGrande = AjustesBarra.pantallaGrande(preferencias)
        preferencias.registerOnSharedPreferenceChangeListener(cambiosAjustes)
        // v0.2.10: pantallas en el idioma del teléfono y teclas en el idioma escogido o, si no, en el del teléfono.
        Interfaz.actualizar(this)
        teclas.elegirIdioma(Idioma.inicial(preferencias.getString(IDIOMA_TECLAS, null), Interfaz.lenguaDe(this)))
    }

    override fun onConfigurationChanged(nueva: android.content.res.Configuration) {
        super.onConfigurationChanged(nueva)
        Interfaz.actualizar(this)
    }

    /** v0.2.10: la persona escogió idioma (tecla o selector de Android): se recuerda y se respeta. */
    private fun guardarIdiomaTeclas() {
        preferencias.edit().putString(IDIOMA_TECLAS, teclas.idioma.name).apply()
    }

    override fun onCreateInputView(): View {
        // v0.2.4: si la vista se rehace (giro o plegado de un plegable) a media lectura, se detiene y vuelven
        // las teclas; así nunca queda voz sonando sin texto en pantalla ni teclas escondidas sin lectura.
        soltarLectura()
        vista?.revision?.cerrar()
        vista?.limpiarGestos()
        respuesta.olvidar() // v0.2.7 (corrección): al girar o plegar, «Responder» no queda esperando
        tecleada.reiniciar() // v0.2.7 (corrección): la palabra en curso se vuelve a empezar
        // 1.2.0: las sugerencias del gestor infladas para la vista vieja no se pasan a la nueva; el chip se vuelve a mirar.
        turnoGestor++
        vista?.mostrarGestor(emptyList())
        quitarChip()
        if (hablando) charla.cerrar() // 1.5.0: al girar o plegar no queda voz ni micrófono sin orbe a la vista
        return TecladoVista(this, this).also {
            vista = it
            if (visible) {
                revisarCodigoCopiado()
                mostrarGuardada() // revisión 1.2.0: al plegar o desplegar vuelven las sugerencias del gestor
            }
            presentar()
        }
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    /** 1.5.0: al arrastrar la barrita la ventana lleva arriba una franja transparente que no es teclado. */
    override fun onComputeInsets(insets: Insets) {
        super.onComputeInsets(insets)
        val reserva = vista?.reserva ?: 0
        if (reserva > 0) {
            insets.contentTopInsets += reserva
            insets.visibleTopInsets += reserva
        }
    }

    override fun onStartInput(info: EditorInfo?, restarting: Boolean) {
        when (transicion(info, restarting)) {
            TransicionCampo.NUEVO -> cerrarEditor()
            TransicionCampo.REINICIO_DUDOSO -> soltarDictado()
            TransicionCampo.REINICIO_MISMO -> Unit
        }
        super.onStartInput(info, restarting)
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        val paso = transicion(info, restarting)
        if (paso != TransicionCampo.NUEVO && visible && info != null) {
            super.onStartInputView(info, restarting)
            reiniciarMismoCampo(info, paso)
            return
        }
        cerrarEditor()
        super.onStartInputView(info, restarting)
        mano = ManoTeclado.leer(preferencias)
        visible = info != null && currentInputConnection != null
        val tipo = info?.inputType ?: 0
        val pistas = pistasDe(info)
        politica = PoliticaEditor.de(tipo, info?.imeOptions ?: 0, pistas)
        tipoCampo = tipo
        opcionesCampo = info?.imeOptions ?: 0
        campo = if (visible) campoDe(info) else null
        permiteSugerencias = tipo and android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS == 0 &&
            tipo and android.text.InputType.TYPE_MASK_VARIATION in setOf(
                android.text.InputType.TYPE_TEXT_VARIATION_NORMAL, android.text.InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE,
                android.text.InputType.TYPE_TEXT_VARIATION_LONG_MESSAGE, android.text.InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT,
            )
        if (avanzado && politica.permiteDictado && !privado) {
            val id = generacionEditor
            memoria.consultar {
                if (id == generacionEditor && vigente()) {
                    presentar()
                    // 1.3.0: si la barra quedó vacía porque la memoria aún se leía, se vuelve a sugerir.
                    if (ReglaSugerencias.rellenarAlCargar(ultimoMotivo, MotivoSinSugerencia.MEMORIA_SIN_LEER)) sugerir()
                }
            }
            precargarDiccionarios() // 1.3.0: los dos idiomas en segundo plano (antes solo el que estaba en uso)
        }
        editor.abrir(currentInputConnection, info?.initialSelStart ?: -1, info?.initialSelEnd ?: -1)
        vista?.refrescarHaptica()
        vista?.dibujarTeclas()
        // v0.2.8: si la app no deja leer el texto, se usa lo que el campo pidió al abrirse (initialCapsMode).
        revisarMayuscula(respaldo = (info?.initialCapsMode ?: 0) != 0) {
            info?.getInitialTextBeforeCursor(MayusculaAutomatica.LECTURA, 0) ?: leerAntesDelCursor()
        }
        // 1.2.0: con el teclado a la vista en un campo permitido se mira una vez si hay un código recién copiado.
        if (visible) {
            escucharPortapapeles()
            revisarCodigoCopiado()
            // Revisión 1.2.0: una respuesta del gestor para este mismo campo (llegó antes de abrirlo, o se volvió
            // a abrir al plegar) se muestra; si es de otro campo, se olvida.
            if (guardada?.first == claveCampo()) mostrarGuardada() else olvidarGestor()
        }
        presentar()
    }

    /** Pistas del campo: texto de ayuda, etiqueta y nombre o id del campo (nunca lo escrito). */
    private fun pistasDe(info: EditorInfo?): String =
        listOfNotNull(info?.hintText, info?.label, info?.fieldName).joinToString(" ")

    private fun campoDe(info: EditorInfo?): CampoEditor? {
        info ?: return null
        val pistas = pistasDe(info)
        return CampoEditor(
            paquete = info.packageName,
            idCampo = info.fieldId,
            tipo = info.inputType,
            opciones = info.imeOptions,
            pistas = pistas,
            sensible = !PoliticaEditor.de(info.inputType, info.imeOptions, pistas).permiteDictado,
        )
    }

    private fun transicion(info: EditorInfo?, restarting: Boolean): TransicionCampo {
        val continuo = info != null && editor.cursorContinuo(info.initialSelStart, info.initialSelEnd)
        return TransicionCampo.decidir(campo, campoDe(info), restarting, continuo, editor.escrituraReciente())
    }

    /**
     * I-1: la app reinició el mismo campo. Se renueva la conexión sin subir generacionGesto, así la
     * tecla que el dedo está pulsando sí se escribe. En un reinicio dudoso se sueltan antes el dictado
     * y los borradores (podría ser otro campo de la misma página).
     */
    private fun reiniciarMismoCampo(info: EditorInfo, paso: TransicionCampo) {
        if (paso == TransicionCampo.REINICIO_DUDOSO) soltarDictado()
        val conexion = currentInputConnection
        visible = conexion != null
        editor.reconectar(conexion, info.initialSelStart, info.initialSelEnd)
        campo = campoDe(info)
        if (cursorObservado != null) {
            dejarDeObservarCursor()
            if (sesion.anclaDirecta != null) observarCursor(conexion)
        }
        descartarSugerencias()
        revisarMayuscula()
        presentar()
    }

    /**
     * Reinicio dudoso (R-1 y R-2): puede ser otro campo de la misma página. Se cancela todo lo que podría
     * caer ahí: la tecla en curso, la variante abierta, el borrado repetido (cambiarDestino sube
     * generacionGesto), el dictado, los borradores y la revisión. No se redibuja el teclado.
     */
    private fun soltarDictado() {
        generacionEditor++
        cancelar()
    }

    /** mayúscula al empezar oración, solo donde se permite escribir con ayudas (nunca en secretos). */
    private fun revisarMayuscula(respaldo: Boolean = false, leer: () -> CharSequence? = ::leerAntesDelCursor) {
        if (!vigente() || enRevision) return
        val activa = politica.permiteDictado && !privado && MayusculaAutomatica.aplica(tipoCampo, respaldo, leer)
        if (teclas.mayusculaAutomatica(activa)) vista?.actualizarMayusculas()
    }

    private fun leerAntesDelCursor(): CharSequence? {
        if (editor.seleccion || editor.composicion) return null
        return try { currentInputConnection?.getTextBeforeCursor(MayusculaAutomatica.LECTURA, 0) }
        catch (_: RuntimeException) { null }
    }

    override fun onFinishInputView(fin: Boolean) {
        if (avanzado) diagnosticoSugerencias.guardar() // 1.3.0: solo números
        cerrarEditor()
        super.onFinishInputView(fin)
    }

    override fun onFinishInput() {
        cerrarEditor()
        super.onFinishInput()
    }

    override fun onWindowHidden() {
        cerrarEditor()
        olvidarGestor() // 1.2.0: oculto, la respuesta guardada del gestor se borra
        com.titanskeyboard.keyboard.guia.EnlaceGuia.tecladoVisible = false // 1.2.0: vuelve la burbuja
        super.onWindowHidden()
    }

    /** 1.2.0 · Con el teclado a la vista la burbuja de la guía se esconde (nunca tapa las teclas). */
    override fun onWindowShown() {
        super.onWindowShown()
        com.titanskeyboard.keyboard.guia.EnlaceGuia.tecladoVisible = true
    }

    override fun onUnbindInput() {
        cerrarEditor()
        olvidarGestor() // 1.2.0
        super.onUnbindInput()
    }

    override fun onDestroy() {
        com.titanskeyboard.keyboard.guia.EnlaceGuia.tecladoVisible = false // 1.2.0
        if (com.titanskeyboard.keyboard.guia.ControlGuia.insertador === insertadorGuia) {
            com.titanskeyboard.keyboard.guia.ControlGuia.insertador = null
        }
        unregisterReceiver(apagar)
        preferencias.unregisterOnSharedPreferenceChangeListener(cambiosAjustes)
        cerrarEditor()
        olvidarGestor() // 1.2.0
        vista = null
        worker.shutdown()
        lecturaCharla.shutdown()
        observacionCursor.shutdown()
        super.onDestroy()
    }

    override fun onUpdateSelection(oldStart: Int, oldEnd: Int, newStart: Int, newEnd: Int, candStart: Int, candEnd: Int) {
        super.onUpdateSelection(oldStart, oldEnd, newStart, newEnd, candStart, candEnd)
        if (!vigente()) return
        val composicion = candStart >= 0 || candEnd >= 0
        // v0.2.7 (corrección): el cursor se movió por algo que no es una tecla (un toque en otro lado,
        // pegar, la app): la palabra en curso ya no es solo de teclas.
        if (composicion || !editor.cursorContinuo(newStart, newEnd) && !editor.escrituraReciente()) tecleada.reiniciar()
        // v1.0.3 (revisión): un toque en otro lado (no una escritura del teclado) anula el deshacer pendiente,
        // aunque después se vuelva al mismo punto.
        if (sesionCorrector.hayPendiente && (composicion || !editor.cursorContinuo(newStart, newEnd) && !editor.escrituraReciente())) {
            sesionCorrector.olvidarPendiente()
        }
        editor.actualizaSeleccion(newStart, newEnd, composicion)
        // v0.2.2 (I-3): si el cursor se movió fuera de la palabra que el teclado espera, se vuelve a
        // mirar dónde está; sin palabra en curso, la fila vuelve a los iconos (nunca se queda escondida).
        val propio = actual?.let { newStart == it.fin && newEnd == newStart && !composicion } == true
        if (BarraSugerencias.revisarCursor(palabraEnCurso || actual != null, propio)) sugerir()
        val ancla = sesion.anclaDirecta ?: return
        if (composicion || !ancla.aceptarSeleccion(oldStart, oldEnd, newStart, newEnd)) interrumpirDirecto()
    }

    override fun onUpdateCursorAnchorInfo(info: CursorAnchorInfo) {
        super.onUpdateCursorAnchorInfo(info)
        val ancla = sesion.anclaDirecta ?: return
        if (cursorObservado == null || cursorObservado !== currentInputConnection || !vigente() ||
            info.selectionStart != info.selectionEnd || !ancla.corresponde(info.selectionEnd)
        ) return
        val marcas = info.insertionMarkerFlags
        val fuera = info.insertionMarkerHorizontal.isFinite() &&
            marcas and CursorAnchorInfo.FLAG_HAS_INVISIBLE_REGION != 0 &&
            marcas and CursorAnchorInfo.FLAG_HAS_VISIBLE_REGION == 0
        if (fuera == cursorFuera) return
        cursorFuera = fuera
        presentar()
    }

    override fun onCurrentInputMethodSubtypeChanged(subtipo: InputMethodSubtype?) {
        super.onCurrentInputMethodSubtypeChanged(subtipo)
        val idioma = subtipo?.languageTag.orEmpty()
        if (idioma.isNotEmpty()) {
            teclas.elegirIdioma(if (idioma.startsWith("es")) Idioma.ES else Idioma.EN)
            guardarIdiomaTeclas()
            if (avanzado) precargarDiccionarios()
        }
        vista?.dibujarTeclas()
    }

    internal fun cambiarIdioma() {
        descartarSugerencias(); teclas.cambiarIdioma(); guardarIdiomaTeclas(); vista?.dibujarTeclas()
        if (avanzado) precargarDiccionarios() // 1.3.0
    }

    /**
     * 1.3.0 · Carga en segundo plano los diccionarios de los dos idiomas (primero el que está en uso). Si una tecla
     * llegó mientras cargaba y la barra quedó vacía por eso, al terminar se vuelve a sugerir.
     */
    private fun precargarDiccionarios() {
        val id = generacionEditor
        prediccion.precargarTodos(teclas.idioma) {
            vista?.post {
                if (id == generacionEditor && vigente() &&
                    ReglaSugerencias.rellenarAlCargar(ultimoMotivo, MotivoSinSugerencia.DICCIONARIO_CARGANDO)
                ) sugerir()
            }
        }
    }
    internal fun selectorAndroid() { getSystemService(InputMethodManager::class.java).showInputMethodPicker() }
    internal fun abrirAjustes() {
        cancelar()
        startActivity(Intent().setClassName(packageName, getString(R.string.tk_actividad_ajustes))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
    internal fun bloquearMayusculas() { teclas.bloquearMayusculas(); vista?.actualizarMayusculas() }
    internal fun mayusculas() { teclas.cambiarMayusculas(); vista?.actualizarMayusculas() }
    internal fun simbolos() { teclas.cambiarSimbolos(); vista?.dibujarTeclas() }
    /** 1.4.0: el panel entró o salió de Traducir; se vuelve a pintar la barra (el micrófono se enciende o se apaga). */
    internal fun traducirCambio() = presentar()

    internal fun expandirLectura() {
        if (resources.configuration.screenHeightDp < 500 && !ampliado) alternarPanel()
    }
    internal fun alternarPanel() {
        if (leyendoCopiado) return
        if (sesion.estado == SesionDictado.Estado.LISTO && !enRevision && !revisionPermitida()) return
        ampliado = !ampliado
        presentar()
    }

    internal fun editarCampo(accion: Int) {
        if (!revisionPermitida() || enRevision || !AjustesBarra.ampliadoVisible(ampliado, pantallaGrandeEfectiva, false)) return
        descartarSugerencias()
        val aplicada = try { currentInputConnection?.performContextMenuAction(accion) == true }
            catch (_: RuntimeException) { false }
        aviso = if (aplicada) null else R.string.tk_edicion_no_disponible
        presentar()
    }
    /** v0.2.8: el escudo salió de la fila; se cambia en Ajustes o manteniendo pulsado el engranaje. */
    internal fun alternarPrivado() {
        // v0.2.8 (revisión): el atajo del engranaje no corta una Revisión abierta (Ajustes sí puede cambiarlo).
        if (enRevision) return
        aplicarPrivado(!privado)
        preferencias.edit().putBoolean(AjustesBarra.PRIVADO, privado).apply()
    }
    internal val enPrivado: Boolean get() = privado
    // 1.2.0: en Modo privado tampoco hay autocompletar ni chip del código (limpiarAutollenado).
    private fun aplicarPrivado(nuevo: Boolean) { cancelar(); correctorIA.olvidar(); if (nuevo) { guia?.parar(); olvidarAutollenado() }; privado = nuevo; revisarMayuscula(); presentar() }

    // v0.2.7 · Constructor 1: emojis, estilo en un toque y frases rápidas (PanelEmojis.kt, EstiloRapido.kt, FrasesRapidas.kt).
    internal fun refrescarTeclado() = presentar()
    internal fun alternarEmojis() {
        if (leyendoCopiado || enRevision || sesion.estado != SesionDictado.Estado.LISTO) return
        descartarSugerencias()
        vista?.emojis?.alternar()
        presentar()
    }
    internal fun insertarEmoji(texto: String) = escribir(texto)
    /** Los emojis recientes solo se recuerdan donde el campo permite ayudas (nunca en secretos ni en privado). */
    internal fun recordarEmojis(): Boolean = politica.permiteDictado && !privado
    /** Frases rápidas: nunca en contraseñas, PIN, tarjetas, campos sensibles, modo privado ni con el teléfono bloqueado. */
    internal fun frasesPermitidas(): Boolean = vigente() && ReglasFrases.ofrecer(politica.permiteDictado, privado,
        getSystemService(android.app.KeyguardManager::class.java).isDeviceLocked)
    /** Solo con un toque en la frase; se vuelve a comprobar el campo justo antes de escribir. */
    internal fun insertarFrase(texto: String): Boolean {
        if (texto.isEmpty() || !frasesPermitidas() || enRevision || sesion.estado != SesionDictado.Estado.LISTO) return false
        descartarSugerencias()
        tecleada.reiniciar() // v0.2.7 (corrección): una frase no se aprende
        val escrito = editor.insertar(currentInputConnection, texto)
        if (escrito) revisarMayuscula()
        return escrito
    }
    // v0.2.9 · «Mis GIFs»: guardados solo en el teléfono; se envían con commitContent si el campo los acepta.
    private val gifsDisponibles by lazy { ProveedorGifs.disponible(this) }
    /** Pestaña GIF: nunca en contraseñas, PIN, tarjetas, campos sensibles, modo privado ni con el teléfono bloqueado. */
    internal fun gifsPermitidos(): Boolean = vigente() && ReglasGifs.mostrar(politica.permiteDictado, privado,
        getSystemService(android.app.KeyguardManager::class.java).isDeviceLocked, gifsDisponibles)
    /** Envía un GIF guardado al campo. Devuelve null si salió, o el texto del motivo si no. */
    internal fun enviarGif(nombre: String, tipo: TipoGif): Int? {
        val motivo = ReglasGifs.motivoNoEnvio(gifsPermitidos(), enRevision || sesion.estado != SesionDictado.Estado.LISTO,
            nombre, tipo, currentInputEditorInfo?.contentMimeTypes)
        when (motivo) {
            null -> Unit
            ReglasGifs.MotivoNoEnvio.NO_AHORA -> return R.string.tk_gifs_no_ahora
            ReglasGifs.MotivoNoEnvio.NOMBRE -> return R.string.tk_gifs_fallo
            ReglasGifs.MotivoNoEnvio.NO_ACEPTA -> return R.string.tk_gifs_no_acepta
            ReglasGifs.MotivoNoEnvio.NO_ACEPTA_VIDEO -> return R.string.tk_gifs_no_acepta_video
        }
        descartarSugerencias()
        val contenido = android.view.inputmethod.InputContentInfo(ProveedorGifs.uri(this, nombre),
            android.content.ClipDescription(getString(R.string.tk_gifs_titulo), arrayOf(tipo.mime)))
        val enviado = try {
            currentInputConnection?.commitContent(contenido,
                android.view.inputmethod.InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, null) == true
        } catch (_: RuntimeException) { false }
        return if (enviado) null else R.string.tk_gifs_fallo
    }
    /** «Agregar GIF»: abre el selector de archivos del sistema (actividad de Titans Keyboard, sin permisos). */
    internal fun abrirAgregarGif() {
        val intent = Intent().setClassName(this, ReglasGifs.ACTIVIDAD_AGREGAR).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (packageManager.resolveActivity(intent, 0) == null) return
        vista?.emojis?.cerrar()
        cancelar()
        startActivity(intent)
    }
    internal fun abrirFrases() {
        vista?.emojis?.cerrar()
        cancelar()
        startActivity(Intent(this, FrasesActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
    internal fun estiloActivo(): ModoEscritura = EstiloRapido.leer(preferencias)
    internal fun cambiarEstilo() {
        EstiloRapido.avanzar(preferencias)
        presentar()
    }

    internal fun revisionPermitida() = avanzado && dictadoPermitido() && sesion.estado == SesionDictado.Estado.LISTO

    private fun seleccionActual(): DestinoRevision? {
        val conexion = currentInputConnection ?: return null
        val texto = try { conexion.getSelectedText(0)?.toString().orEmpty() } catch (_: RuntimeException) { return null }
        if (texto.isNotEmpty() != editor.seleccion || texto.length > 12_000 || editor.composicion) return null
        val rango = editor.rango
        if (texto.isNotEmpty() && (rango == null || rango.last - rango.first != texto.length)) return null
        return DestinoRevision(texto, rango)
    }

    internal fun revisar(accion: AccionTeclado) {
        if (!revisionPermitida() || leyendoCopiado || hablando) return // 1.5.0: nada se abre encima de la charla
        val panel = vista?.revision ?: return
        if (enRevision) {
            panel.actuar(accion)
            return
        }
        val id = generacionEditor
        val valor = seleccionActual()
        if (id != generacionEditor || !revisionPermitida()) return
        if (valor == null) {
            aviso = R.string.tk_seleccion_invalida
            presentar()
            return
        }
        // v0.2.3 · C1: Escuchar sin selección lee lo copiado (solo al tocar, nada se guarda).
        var texto = valor.texto
        var mensaje: Int? = null
        if (accion == AccionTeclado.ESCUCHAR && texto.isEmpty()) {
            val (copiado, sensible) = textoCopiado()
            when (val lectura = LecturaCopiada.decidir(copiado, sensible)) {
                is LecturaCopiada.Resultado.Leer -> {
                    texto = lectura.texto
                    mensaje = R.string.tk_escuchar_copiado
                }
                LecturaCopiada.Resultado.SinTexto -> mensaje = R.string.tk_escuchar_sin_copia
                LecturaCopiada.Resultado.Sensible -> mensaje = R.string.tk_escuchar_copia_sensible
                LecturaCopiada.Resultado.Largo -> mensaje = R.string.tk_escuchar_copia_larga
            }
            if (texto.isEmpty()) {
                aviso = mensaje
                presentar()
                return
            }
        }
        if (id != generacionEditor || !revisionPermitida()) return
        // v0.2.4: lo copiado se lee sin teclas ni panel (sin Insertar); lo seleccionado sigue igual.
        if (mensaje == R.string.tk_escuchar_copiado) {
            leerCopiado(texto, DetectorIdioma.de(texto, teclas.idioma))
            return
        }
        cambiarDestino()
        aviso = mensaje
        ampliado = false
        destinoRevision = valor
        // lo copiado se lee con la voz de su idioma (se adivina); lo seleccionado, con la del teclado.
        val idioma = if (mensaje == R.string.tk_escuchar_copiado) DetectorIdioma.de(texto, teclas.idioma) else teclas.idioma
        panel.abrir(texto, accion, ModoEscritura.NATURAL, false, idioma)
        presentar()
    }

    /** Lee el portapapeles solo en este momento. Solo texto: no abre archivos ni enlaces de otras apps. */
    private fun textoCopiado(): Pair<CharSequence?, Boolean> {
        val gestor = getSystemService(android.content.ClipboardManager::class.java) ?: return null to false
        val clip = try { gestor.primaryClip } catch (_: RuntimeException) { null } ?: return null to false
        val extras = clip.description?.extras
        // Valor de ClipDescription.EXTRA_IS_SENSITIVE (Android 13); muchas apps lo ponen en contraseñas.
        val sensible = extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true
        val texto = if (clip.itemCount > 0) clip.getItemAt(0)?.text else null
        return texto to sensible
    }

    /**
     * 1.4.0 · ¿Se puede aprender de lo que se corrigió en la Revisión? Igual que las reglas de la Memoria en el
     * dictado: teclado avanzado, campo con sugerencias (no contraseña, PIN, tarjeta ni sensible), Revisión permitida
     * (campo vigente, sin modo privado ni teléfono bloqueado). Los interruptores los mira la Memoria.
     */
    internal fun puedeAprenderDictado(): Boolean = avanzado && permiteSugerencias && !privado && revisionPermitida()

    internal fun aprenderDeRevision(original: String, crudo: String, final: String, idioma: String) =
        memoria.aprenderDeRevision(original, crudo, final, idioma)

    internal fun insertarRevision(texto: String): Boolean {
        val id = generacionEditor
        if (!enRevision || !revisionPermitida() || texto.isBlank() || destinoRevision == null || destinoRevision != seleccionActual() ||
            id != generacionEditor || !revisionPermitida()
        ) return false
        if (!editor.insertar(currentInputConnection, texto)) return false
        cancelar()
        return true
    }

    // ---------- 1.1.0 · Guía de pantalla: solo se añade; la guía vive en guia/ ----------

    /** La guía, solo si alguien ya la usó (abrir el teclado no la crea). */
    private val guia: com.titanskeyboard.keyboard.guia.ControlGuia?
        get() = com.titanskeyboard.keyboard.guia.ControlGuia.siExiste()

    /** Mantener pulsado ✨ IA: «Guíame», «Lee mi pantalla», «Tradúcelo» (y «Parar la guía» si está guiando). */
    internal fun menuGuia(ancla: android.view.View) {
        val control = com.titanskeyboard.keyboard.guia.ControlGuia.de(this)
        val panel = vista?.guia ?: return
        panel.enganchar()
        android.widget.PopupMenu(this, ancla).apply {
            menu.add(0, 1, 1, R.string.tkg_menu_guiame)
            menu.add(0, 2, 2, R.string.tkg_menu_leer)
            menu.add(0, 3, 3, R.string.tkg_menu_traducir)
            if (control.bucle.activa) menu.add(0, 4, 4, R.string.tkg_menu_parar)
            setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    1 -> if (privado) avisoGuia(R.string.tkg_guia_privado) else panel.conAviso { guiarPorVoz() }
                    2 -> control.leerPantalla()
                    3 -> if (privado) avisoGuia(R.string.tkg_guia_privado) else panel.conAviso { control.traducirPantalla() }
                    4 -> control.parar()
                }
                true
            }
            show()
        }
    }

    private fun avisoGuia(mensaje: Int) {
        aviso = mensaje
        presentar()
    }

    /**
     * «Guíame»: abre el dictado de siempre para escuchar la meta (igual que «Dictar respuesta»). Solo el dictado que
     * arranca este toque se toma como meta; si no arranca, no queda nada esperando.
     */
    private fun guiarPorVoz() {
        val control = com.titanskeyboard.keyboard.guia.ControlGuia.de(this)
        if (enRevision) cancelar()
        val antes = turnoDictado
        control.esperarMeta()
        microfono()
        val nuevo = turnoDictado
        if (nuevo != null && nuevo !== antes) {
            control.dictadoArranco(nuevo)
            aviso = R.string.tkg_di_meta
            presentar()
        } else {
            control.dictadoArranco(null)
            avisoGuia(R.string.tkg_sin_microfono)
        }
    }

    /** 1.3.0 · El mismo «Insertar», para la voz de la guía (se guarda una sola instancia para poder soltarla). */
    private val insertadorGuia: (String) -> Boolean = { texto -> insertarDeGuia(texto) }

    /** «Insertar» del panel de la guía: con las mismas reglas que la Revisión (nunca en contraseñas ni en privado). */
    internal fun insertarDeGuia(texto: String): Boolean {
        if (!revisionPermitida() || enRevision || leyendoCopiado || texto.isBlank()) return false
        val conexion = currentInputConnection ?: return false
        return try { conexion.commitText(texto, 1) } catch (_: RuntimeException) { false }
    }


    // ---------- v1.0.3 · Corrector de palabras (sin Internet ni IA) ----------

    /** La última autocorrección (para deshacerla con ⌫) y las palabras que no se vuelven a corregir en este campo. */
    internal val sesionCorrector = SesionCorrector()

    /**
     * Solo donde hay sugerencias (nunca contraseñas, PIN, correos, enlaces, números, campos privados, modo
     * privado ni incógnito), con el ajuste encendido y sin selección ni texto en composición.
     */
    private fun puedeCorregir(): Boolean = AjustesCorrector.encendido(preferencias) && mostrarSugerencias && !enRevision &&
        revisionPermitida() && !leyendoCopiado && !editor.seleccion && !editor.composicion &&
        !PoliticaAprendizaje.pistaSinAprender(campo?.pistas.orEmpty()) // v1.0.3 (revisión): ni usuario ni preguntas de seguridad

    /** Lo que propone el corrector para [palabra] (con la palabra anterior como contexto), o null. */
    private fun corregirEnCursor(palabra: PalabraActual): ResultadoCorreccion? {
        if (!puedeCorregir()) return null
        val antes = try { currentInputConnection?.getTextBeforeCursor(64, 0) } catch (_: RuntimeException) { null } ?: return null
        val escrita = ExtraerPalabras.alSeparar("$antes ") ?: return null
        if (escrita.palabra != palabra.texto) return null
        val idioma = teclas.idioma
        return try {
            prediccion.corregir(palabra.texto, escrita.anterior, escrita.alInicio, idioma, memoria.personales(palabra.texto, idioma.name.lowercase()))
        } catch (_: RuntimeException) { null }
    }

    /**
     * Al dar espacio: si el corrector está muy seguro, cambia la palabra y escribe el espacio en un solo paso
     * (sin texto duplicado). Nunca en campos de usuario o nombre, ni con una palabra que el usuario ya deshizo.
     */
    private fun autocorregirAlEspacio(conexion: InputConnection?): Boolean {
        if (conexion == null || !puedeCorregir() || PoliticaAprendizaje.pistaSinAprender(campo?.pistas.orEmpty())) return false
        val palabra = palabraEnCursor() ?: return false
        if (sesionCorrector.bloqueada(palabra.texto)) return false
        val resultado = corregirEnCursor(palabra) ?: return false
        val nueva = resultado.mejor?.palabra?.takeIf { resultado.segura && it != palabra.texto } ?: return false
        // v1.0.3 (revisión): si la IA puso otra palabra primera en la barra, no se cambia sola (lo que se ve es lo que se escribe).
        if (primeraDeIA != null && primeraDeIA != nueva) return false
        val id = generacionEditor
        var seleccionada = false // v1.0.3 (revisión): si algo falla con la palabra seleccionada, el cursor vuelve
        conexion.beginBatchEdit()
        try {
            if (!conexion.setSelection(palabra.inicio, palabra.fin)) return false
            seleccionada = true
            editor.actualizaSeleccion(palabra.inicio, palabra.fin) // v1.0.3 (revisión): la continuidad parte del inicio real
            if (conexion.getSelectedText(0)?.toString() != palabra.texto || id != generacionEditor || !editor.coincide(conexion) ||
                !editor.insertar(conexion, "$nueva ")
            ) {
                // Se deja el cursor donde estaba, para que el espacio normal no reemplace la palabra.
                if (id == generacionEditor && editor.coincide(conexion)) {
                    conexion.setSelection(palabra.fin, palabra.fin)
                    editor.actualizaSeleccion(palabra.fin, palabra.fin)
                }
                return false
            }
            seleccionada = false
            sesionCorrector.corregida(palabra.texto, nueva, " ", palabra.inicio + nueva.length + 1)
            tecleada.reemplazar(nueva) // se aprende la palabra bien escrita (si es una sola palabra)
            return true
        } catch (_: RuntimeException) {
            if (seleccionada) devolverCursor(conexion, id, palabra.fin)
            return false // el anfitrión puede cerrar el editor entre las comprobaciones
        } finally {
            conexion.endBatchEdit()
        }
    }

    /**
     * v1.0.3 (revisión): algo falló (o lanzó una excepción) con la palabra seleccionada: el cursor vuelve a [pos] para que
     * la palabra no quede seleccionada y la siguiente tecla no la reemplace. Protegido: el anfitrión puede haberse cerrado.
     */
    private fun devolverCursor(conexion: InputConnection, id: Long, pos: Int) {
        try {
            if (id == generacionEditor && editor.coincide(conexion)) {
                conexion.setSelection(pos, pos)
                editor.actualizaSeleccion(pos, pos)
            }
        } catch (_: RuntimeException) {
        }
    }

    /** ⌫ justo después de autocorregir: vuelve a lo tecleado (sin el espacio) y no la corrige más en este campo. */
    private fun deshacerCorreccion(): Boolean {
        val conexion = currentInputConnection ?: return false
        if (editor.seleccion || editor.composicion || !editor.coincide(conexion)) return false
        val id = generacionEditor
        val zona = try { conexion.getSurroundingText(64, 0, 0) } catch (_: RuntimeException) { null } ?: return false
        val pos = zona.selectionStart
        if (pos != zona.selectionEnd || pos !in 0..zona.text.length || zona.offset < 0) return false
        val cursor = zona.offset + pos
        val cambio = sesionCorrector.deshacer(cursor, zona.text.subSequence(0, pos)) ?: return false
        var seleccionada = false // v1.0.3 (revisión)
        conexion.beginBatchEdit()
        try {
            if (!conexion.setSelection(cursor - cambio.borrar, cursor)) return false
            seleccionada = true
            editor.actualizaSeleccion(cursor - cambio.borrar, cursor) // v1.0.3 (revisión)
            if (conexion.getSelectedText(0)?.length != cambio.borrar || id != generacionEditor || !editor.coincide(conexion) ||
                !editor.insertar(conexion, cambio.escribir)
            ) {
                if (id == generacionEditor && editor.coincide(conexion)) {
                    conexion.setSelection(cursor, cursor)
                    editor.actualizaSeleccion(cursor, cursor)
                }
                return false
            }
            seleccionada = false
            tecleada.reemplazar(cambio.escribir)
            return true
        } catch (_: RuntimeException) {
            if (seleccionada) devolverCursor(conexion, id, cursor)
            return false
        } finally {
            conexion.endBatchEdit()
        }
    }

    /** La fila con sugerencias se queda mientras haya una palabra en curso, aunque no haya coincidencias. */
    private var palabraEnCurso = false

    /** Espacio, signo, cambio de campo o de idioma: la fila vuelve a los iconos. */
    private fun descartarSugerencias() {
        versionSugerencias++
        cortarIA() // v1.0.3
        opciones = emptyList()
        actual = null
        palabraEnCurso = false
        vista?.sugerir(opciones, false)
    }

    private fun palabraEnCursor(): PalabraActual? {
        motivoCursor = null
        if (!mostrarSugerencias || enRevision || !revisionPermitida()) return null
        if (editor.seleccion || editor.composicion) {
            motivoCursor = MotivoSinSugerencia.SELECCION_O_COMPOSICION
            return null
        }
        val conexion = currentInputConnection ?: return null
        val zona = try { conexion.getSurroundingText(41, 1, 0) } catch (_: RuntimeException) { null }
        if (zona == null) {
            motivoCursor = MotivoSinSugerencia.SIN_TEXTO_APP
            return null
        }
        val pos = zona.selectionStart
        if (pos != zona.selectionEnd) {
            motivoCursor = MotivoSinSugerencia.SELECCION_O_COMPOSICION
            return null
        }
        if (pos !in 1..zona.text.length || zona.offset < 0) return null
        val antes = zona.text.subSequence(0, pos).toString()
        val palabra = PalabraActual.obtener(antes, zona.text.getOrNull(pos), zona.offset + pos)
        // 1.3.0 (diagnóstico): solo la palabra pegada a un apóstrofo o un guion («don't», «e-mail»).
        if (palabra == null && PalabraActual.pegadaASigno(antes, zona.text.getOrNull(pos))) motivoCursor = MotivoSinSugerencia.SIGNO_PEGADO
        return palabra
    }

    private fun sugerir() {
        // v0.2.2: en cada tecla se invalidan las opciones, pero la fila no se vacía hasta tener la
        // respuesta nueva; así los iconos y las sugerencias no parpadean al escribir rápido. Un toque
        // sobre una sugerencia vieja no hace nada, porque opciones queda vacía.
        versionSugerencias++
        cortarIA() // v1.0.3
        opciones = emptyList()
        actual = null
        if (!mostrarSugerencias || enRevision) {
            if (avanzado && !enRevision) bloqueoSugerencias?.let { anotar(it) }
            palabraEnCurso = false
            vista?.sugerir(opciones, false)
            return
        }
        val turno = versionSugerencias
        vista?.postDelayed({
            if (turno != versionSugerencias) return@postDelayed
            val palabra = palabraEnCursor()
            if (palabra == null) {
                // v0.2.7: tras «palabra + espacio», la palabra que suele seguir (si hay alguna).
                val siguientes = siguientesEnCursor()
                // 1.3.0 (diagnóstico): solo se anota si había algo que sugerir y no salió.
                when {
                    motivoCursor != null -> anotar(motivoCursor)
                    siguientes.isNotEmpty() -> anotar(null)
                    anteriorConsultado -> anotar(MotivoSinSugerencia.SIN_PAR_SIGUIENTE)
                    else -> ultimoMotivo = null
                }
                opciones = siguientes
                palabraEnCurso = siguientes.isNotEmpty()
                vista?.sugerir(siguientes, siguientes.isNotEmpty())
                return@postDelayed
            }
            if (turno != versionSugerencias) return@postDelayed
            val idioma = teclas.idioma.name.lowercase()
            actual = palabra
            // v0.2.7: corrección guardada, «mi manera de escribir», memoria personal y diccionario grande (máx. 3).
            val guardada = memoria.correccion(palabra.texto, idioma)
            val corregida = corregirEnCursor(palabra) // v1.0.3: corrector de palabras sin Internet ni IA
            opciones = prediccion.completar(
                palabra.texto, teclas.idioma, guardada, memoria.personales(palabra.texto, idioma),
                corregida,
            ) { memoria.sugerencias(palabra.texto, idioma) }
            palabraEnCurso = true
            anotar(if (opciones.isNotEmpty()) null else ReglaSugerencias.sinOpciones(prediccion.diccionarioListo(teclas.idioma)))
            vista?.sugerir(opciones, true)
            mejorarConIA(turno, palabra, corregida, guardada != null) // v1.0.3: la IA solo reordena la barra, si llega a tiempo
        }, 65)
    }

    // ---------- v1.0.3 · Constructor 2: la IA ayuda al corrector (opcional) ----------

    /**
     * Con «Usar Internet», una clave y «Mejorar el corrector con IA» encendidos, la IA reordena las sugerencias del
     * corrector según la oración en curso. La autocorrección al dar espacio nunca la espera ni la usa.
     */
    private val correctorIA by lazy {
        val principal = android.os.Handler(android.os.Looper.getMainLooper())
        CorrectorConIA({ ReglasNube.de(this) }, { puedeCorregir() }, { ms, accion ->
            val tarea = Runnable { accion() }
            principal.postDelayed(tarea, ms)
            CancelarNube { principal.removeCallbacks(tarea) }
        })
    }

    /** La palabra que la IA puso primera en la barra para la palabra en curso (null si no cambió nada). */
    private var primeraDeIA: String? = null

    /** La pregunta a la IA que espera la pausa tras la última tecla. */
    private var pausaIA: Runnable? = null

    /** Corta la pausa y el pedido en curso (otra tecla, espacio, cambio de campo…). */
    private fun cortarIA() {
        primeraDeIA = null
        pausaIA?.let { vista?.removeCallbacks(it) }
        pausaIA = null
        correctorIA.cancelar()
    }

    /**
     * Solo para una palabra mal escrita con propuestas del motor local, sin corrección guardada y sin opciones que la
     * completen (si algo la completa, la persona sigue escribiendo). Pregunta tras una pausa y, si la respuesta llega
     * con la misma palabra en curso, vuelve a dibujar la barra.
     */
    private fun mejorarConIA(turno: Long, palabra: PalabraActual, corregida: ResultadoCorreccion?, guardada: Boolean) {
        val candidatos = corregida?.candidatos?.map { it.palabra }.orEmpty()
        if (corregida == null || corregida.palabraValida || candidatos.isEmpty() || guardada) return
        val prefijo = LexicoCorrector.plegar(palabra.texto)
        if (opciones.any { it.length > palabra.texto.length && LexicoCorrector.plegar(it).startsWith(prefijo) }) return
        val antes = try {
            currentInputConnection?.getTextBeforeCursor(ReglasCorrectorIA.MAXIMO_FRASE + 40, 0)?.toString()
        } catch (_: RuntimeException) { null } ?: return
        val idioma = teclas.idioma
        val tarea = Runnable {
            pausaIA = null
            if (turno != versionSugerencias || actual?.texto != palabra.texto) return@Runnable
            correctorIA.mejorar(palabra.texto, candidatos, antes, idioma) { mejor ->
                if (turno != versionSugerencias || actual?.texto != palabra.texto) return@mejorar
                opciones = (mejor + opciones).distinctBy { it.lowercase() }.take(Prediccion.MAXIMO)
                primeraDeIA = opciones.firstOrNull()
                vista?.sugerir(opciones, true)
            }
        }
        pausaIA = tarea
        vista?.postDelayed(tarea, ReglasCorrectorIA.PAUSA_TECLAS_MS)
    }

    // ---------- v0.2.7 · Constructor 2: autocompletar, «mi manera de escribir» y Responder ----------

    /** Diccionario grande, motor «mi manera de escribir» (cifrado, solo en el teléfono) y memoria personal. */
    private val prediccion by lazy { MotorPrediccion(applicationContext) }

    /** Dónde estaba el cursor al ofrecer «la palabra que sigue» (para no escribirla en otro lado). */
    private var siguienteEn = -1

    /** 1.3.0 (diagnóstico): true si [siguientesEnCursor] encontró una palabra anterior y buscó qué sigue. */
    private var anteriorConsultado = false

    /** v0.2.7: tras «palabra + espacio», lo que suele seguir (pares del usuario primero, luego los comunes). */
    private fun siguientesEnCursor(): List<String> {
        siguienteEn = -1
        anteriorConsultado = false
        if (!mostrarSugerencias || enRevision || !revisionPermitida() || editor.seleccion || editor.composicion) return emptyList()
        val conexion = currentInputConnection ?: return emptyList()
        val zona = try { conexion.getSurroundingText(40, 1, 0) } catch (_: RuntimeException) { null } ?: return emptyList()
        val pos = zona.selectionStart
        if (pos != zona.selectionEnd || pos !in 2..zona.text.length || zona.offset < 0) return emptyList()
        if (zona.text.getOrNull(pos)?.isLetterOrDigit() == true) return emptyList()
        val anterior = ExtraerPalabras.anteriorParaSiguiente(zona.text.subSequence(0, pos)) ?: return emptyList()
        anteriorConsultado = true
        val lista = prediccion.siguientes(anterior, teclas.idioma, mayuscula = false)
        if (lista.isNotEmpty()) siguienteEn = zona.offset + pos
        return lista
    }

    /** Escribe la palabra que sigue y un espacio, solo si el cursor sigue donde se ofreció. */
    private fun aceptarSiguiente(valor: String) {
        val id = generacionEditor
        val esperado = siguienteEn
        val conexion = currentInputConnection ?: return
        versionSugerencias++
        opciones = emptyList()
        siguienteEn = -1
        palabraEnCurso = true
        vista?.sugerir(opciones, true)
        try {
            if (!revisionPermitida() || !editor.coincide(conexion) || editor.seleccion || editor.composicion) return
            val zona = conexion.getSurroundingText(40, 1, 0) ?: return
            if (zona.selectionStart != zona.selectionEnd || zona.offset + zona.selectionStart != esperado || id != generacionEditor) return
            val anterior = ExtraerPalabras.anteriorParaSiguiente(zona.text.subSequence(0, zona.selectionStart))
            tecleada.reiniciar() // v0.2.7 (corrección): este par ya se cuenta aquí abajo
            if (editor.insertar(conexion, "$valor ")) {
                if (anterior != null && puedeAprender()) prediccion.manera.registrar(ExtraerPalabras.Escrita(valor, anterior, false))
                revisarMayuscula()
            }
        } catch (_: RuntimeException) {
            // El anfitrión puede cerrar el editor entre las comprobaciones.
        } finally {
            sugerir()
        }
    }

    /** Solo donde se permite: nunca contraseñas, PIN, correos, enlaces, números, campos privados ni incógnito. */
    private fun puedeAprender(): Boolean = avanzado && dictadoPermitido() && !leyendoCopiado &&
        PoliticaAprendizaje.puede(tipoCampo, opcionesCampo, campo?.pistas.orEmpty(), privado, prediccion.manera.encendido)

    /**
     * v0.2.7 (corrección): la palabra que el usuario va formando con las teclas en esta sesión. Al separar
     * solo se aprende si coincide con la palabra antes del cursor: nunca lo pegado ni lo dictado.
     */
    private val tecleada = PalabraTecleada()

    /** v0.2.7: tras un espacio o un signo, cuenta la palabra terminada (lo escrito no se guarda entero). */
    private fun aprenderAlSeparar() {
        if (!puedeAprender() || editor.seleccion || editor.composicion) {
            tecleada.reiniciar()
            return
        }
        val antes = try { currentInputConnection?.getTextBeforeCursor(64, 0) } catch (_: RuntimeException) { null }
        tecleada.tomar(antes?.let { ExtraerPalabras.alSeparar(it) })?.let { prediccion.manera.registrar(it) }
    }

    /** v0.2.7 · Responder: el estado vive solo en memoria y se olvida al cancelar, insertar o cambiar de campo. */
    internal val respuesta = AsistenteRespuesta()

    /** v0.2.7 · Responder: mira lo copiado solo en este toque (igual que «Escuchar»); nunca lo envía. */
    internal fun copiadoParaResponder(): LecturaCopiada.Resultado? {
        if (!revisionPermitida()) return null
        val (copiado, sensible) = textoCopiado()
        return LecturaCopiada.decidir(copiado, sensible)
    }

    /** v0.2.7 · Responder: cierra la revisión (sin escribir nada) y abre el dictado para la idea de la respuesta. */
    /** 1.4.0 · Dictar en Traducir con el micrófono del teclado: va solo al panel y vuelve a Traducir. */
    private class DictadoTraducir(
        val captura: SesionDictado.Captura, val previo: String, val idioma: Idioma,
        /** 1.4.0: el campo donde empezó; el texto previo nunca vuelve en otro campo u otra app. */
        val editor: Long,
    )
    private var dictadoTraducir: DictadoTraducir? = null
    private var pidiendoParaTraducir = false

    /**
     * 1.4.0 · Dictar dentro de Traducir (lo llama [microfono] cuando el panel está en Traducir; ya no hay botón
     * «Hablar»). Se cierra el panel (como en «Dictar respuesta»), se dicta SIEMPRE a la
     * Revisión (nunca directo al campo) y, al terminar, el panel vuelve en Traducir con lo que había más lo dictado.
     * Si el dictado no arranca, el panel vuelve tal como estaba.
     */
    private fun dictarParaTraducir() {
        val panel = vista?.revision ?: return
        if (!revisionPermitida()) return
        val previo = panel.textoActual
        val idiomaPrevio = panel.idiomaActual
        cancelar()
        val antes = turnoDictado
        pidiendoParaTraducir = true
        try { microfono() } finally { pidiendoParaTraducir = false }
        val nuevo = turnoDictado
        if (nuevo != null && nuevo !== antes) {
            dictadoTraducir = DictadoTraducir(nuevo, previo, idiomaPrevio, generacionEditor)
        } else {
            dictadoTraducir = null
            volverATraducir(previo, idiomaPrevio, dictado = false)
        }
    }

    private fun volverATraducir(texto: String, idioma: Idioma, dictado: Boolean) {
        if (!revisionPermitida()) return
        val panel = vista?.revision ?: return
        if (!panel.activo) panel.abrir(texto, null, ModoEscritura.NATURAL, false, idioma)
        panel.abrirTraducir(dictado)
        ampliado = true
        presentar()
    }

    internal fun dictarRespuesta() {
        if (!revisionPermitida() || !respuesta.esperandoIdea()) return
        val guardado = respuesta.copiar()
        cancelar()
        respuesta.restaurar(guardado)
        val antes = turnoDictado
        microfono()
        // v0.2.7 (corrección): solo el dictado que arrancó este toque puede preparar la respuesta. Si no
        // arrancó (sin permiso, micrófono ocupado, otro dictado a medias), no queda nada esperando.
        val nuevo = turnoDictado
        if (nuevo != null && nuevo !== antes) respuesta.alDictar(nuevo) else respuesta.olvidar()
    }

    internal fun aceptarSugerencia(indice: Int) {
        val valor = opciones.getOrNull(indice) ?: return
        sesionCorrector.olvidarPendiente() // v1.0.3
        if (actual == null && siguienteEn >= 0) {
            aceptarSiguiente(valor)
            return
        }
        val palabra = actual ?: return
        val id = generacionEditor
        val conexion = currentInputConnection ?: return
        if (palabra != palabraEnCursor() || generacionEditor != id || !editor.coincide(conexion)) return
        // v0.2.2 (I-3): la fila sigue en modo sugerencias (sin opciones activas) para que un segundo
        // toque no caiga en un icono; se vuelve a mirar la palabra al terminar.
        versionSugerencias++
        opciones = emptyList()
        actual = null
        palabraEnCurso = true
        vista?.sugerir(opciones, true)
        val idioma = teclas.idioma.name.lowercase()
        var seleccionada = false // v1.0.3 (revisión)
        conexion.beginBatchEdit()
        try {
            if (!conexion.setSelection(palabra.inicio, palabra.fin)) return
            seleccionada = true
            if (conexion.getSelectedText(0)?.toString() != palabra.texto || id != generacionEditor ||
                !revisionPermitida() || !editor.coincide(conexion)
            ) {
                if (id == generacionEditor && editor.coincide(conexion)) conexion.setSelection(palabra.fin, palabra.fin)
                return
            }
            val escrito = editor.insertar(conexion, valor)
            seleccionada = false
            if (escrito) {
                tecleada.reemplazar(valor) // v0.2.7 (corrección): la sugerencia tocada cuenta como tecleada
                memoria.aceptar(valor, idioma)
                revisarMayuscula()
            }
        } catch (_: RuntimeException) {
            // El anfitrión puede cerrar el editor entre las dos comprobaciones.
            if (seleccionada) devolverCursor(conexion, id, palabra.fin) // v1.0.3 (revisión)
        } finally {
            conexion.endBatchEdit()
            sugerir()
        }
    }

    internal fun escribir(texto: String) {
        if (vista?.emojis?.escribirBusqueda(texto) == true) return // v0.2.7: buscar emojis, nunca al campo
        if (enRevision) {
            if (revisionPermitida()) {
                vista?.revision?.escribir(texto)
                if (texto.any(Char::isLetter) && teclas.escribioLetra()) vista?.actualizarMayusculas()
            }
            return
        }
        interrumpirDirecto()
        if (codigoChip != null) quitarChip() // 1.2.0: al escribir a mano, el chip del código se va
        val conexion = currentInputConnection
        sesionCorrector.olvidarPendiente() // v1.0.3: el retroceso solo deshace justo después de corregir
        // v1.0.3: al dar espacio, si el corrector está muy seguro, la palabra se cambia y el espacio va con ella.
        val corregida = texto == " " && visible && autocorregirAlEspacio(conexion)
        if (visible && (corregida || editor.insertar(conexion, texto))) {
            if (texto.any(Char::isLetter) && teclas.escribioLetra()) vista?.actualizarMayusculas()
            if (texto.all(Char::isLetter)) tecleada.escribio(texto) // v0.2.7 (corrección): solo teclas
            if (!BarraSugerencias.sigueLaPalabra(texto)) aprenderAlSeparar() // v0.2.7: «mi manera de escribir»
            else if (!texto.all(Char::isLetter)) tecleada.reiniciar()
            // v0.2.7: tras un espacio se ofrece la palabra que suele seguir.
            if (BarraSugerencias.sigueLaPalabra(texto) || texto == " ") sugerir() else descartarSugerencias()
            if (texto.lastOrNull()?.isWhitespace() == true) revisarMayuscula()
        }
    }

    internal fun borrar() {
        if (vista?.emojis?.borrarBusqueda() == true) return // v0.2.7: borra en la búsqueda de emojis
        interrumpirDirecto()
        if (codigoChip != null) quitarChip() // 1.2.0
        if (enRevision) {
            if (revisionPermitida()) vista?.revision?.borrar()
        } else if (vigente()) {
            // v1.0.3: ⌫ justo después de una autocorrección la deshace (queda lo que se tecleó).
            if (sesionCorrector.hayPendiente && deshacerCorreccion()) {
                sugerir()
                revisarMayuscula()
                return
            }
            sesionCorrector.olvidarPendiente()
            // v0.2.7 (corrección): ⌫ quita la última letra de la palabra en curso; con selección se empieza de nuevo.
            if (editor.seleccion || editor.composicion) tecleada.reiniciar() else tecleada.borroUna()
            editor.borrar(currentInputConnection)
            sugerir()
            revisarMayuscula()
        }
    }

    internal fun mover(derecha: Boolean) {
        interrumpirDirecto()
        descartarSugerencias()
        sesionCorrector.olvidarPendiente() // v1.0.3
        if (enRevision) {
            if (revisionPermitida()) vista?.revision?.mover(derecha)
        } else if (vigente()) {
            tecleada.reiniciar() // v0.2.7 (corrección): mover el cursor corta la palabra en curso
            editor.mover(currentInputConnection, derecha)
            revisarMayuscula()
        }
    }

    /**
     * Buscar, Ir y Siguiente se ejecutan al tocar ↵. Enviar nunca. Mientras se dicta se conserva
     * lo de antes (salto de línea o esconder el teclado), para no actuar sobre el campo a medias.
     */
    internal fun decisionIntro(enRevision: Boolean): DecisionIntro {
        val decision = DecisionIntro.de(tipoCampo, opcionesCampo, enRevision)
        if (decision is DecisionIntro.AccionDelCampo && sesion.estado != SesionDictado.Estado.LISTO) {
            return DecisionIntro.Ocultar
        }
        return decision
    }

    internal fun intro() {
        if (vista?.emojis?.terminarBusqueda() == true) return // v0.2.7: ↵ termina la búsqueda de emojis
        if (!vigente()) return
        val decision = decisionIntro(enRevision)
        if (decision is DecisionIntro.AccionDelCampo) {
            interrumpirDirecto()
            descartarSugerencias()
        }
        val aplicada = DecisionIntro.aplicar(decision, currentInputConnection, ::escribir) { requestHideSelf(0) }
        if (!aplicada) {
            aviso = R.string.tk_accion_rechazada
            presentar()
        }
    }

    /** 1.5.0: el motor de dictado que toca ahora (lo usan el dictado y «Hablar con la IA»). */
    private class EleccionMotor(
        val proveedor: MotoresLocales?, val idioma: String, val seleccionado: MotorLocal, val base: MotorLocal, val detectar: Boolean,
    )

    private fun elegirMotor(): EleccionMotor {
        val proveedor = applicationContext as? MotoresLocales
        val idioma = if (teclas.idioma == Idioma.ES) "es" else "en"
        // v0.2.10: Vosk solo entiende español; con el teclado en inglés se abre un motor que sí entiende inglés.
        val base = MotorLocal.efectivo(
            if (proveedor == null) MotorLocal.VOSK else MotorLocal.leer(this), idioma,
            proveedor != null && MotorLocal.memoriaSuficiente(this), proveedor != null,
            MotorEspanol.leer(this),
        )
        // 1.4.0 · Parakeet (descarga opcional): si está listo y encendido, va primero en español y en inglés;
        // si no abre, se sigue con [base] (el de siempre). Con Parakeet no se usa el detector de idioma.
        val seleccionado = MotorLocal.conParakeet(base, !parakeetFalloSesion && proveedor?.parakeetActivo() == true)
        // 1.4.0 · «Detectar idioma al dictar»: con Canary, el primer tramo de voz decide español o inglés.
        val detectar = DeteccionIdiomaVoz.aplica(
            DeteccionIdiomaVoz.activa(preferencias), proveedor?.detectaIdioma() == true, seleccionado,
            proveedor != null && MotorLocal.memoriaSuficiente(this),
        )
        return EleccionMotor(proveedor, idioma, seleccionado, base, detectar)
    }

    // ---------- 1.5.0 · Hablar con la IA ----------

    private val sobreVoz = com.titanskeyboard.keyboard.hablar.SobreVoz(SystemClock::elapsedRealtime)
    /** El hilo que lee la pantalla para la charla (son llamadas a Android; nunca en el principal). */
    private val lecturaCharla = Executors.newSingleThreadExecutor()
    private var charlaCreada = false
    private val charla by lazy {
        charlaCreada = true
        crearCharla()
    }
    private val hablando: Boolean get() = charlaCreada && charla.abierta
    internal fun volumenVoz(): Float? = sobreVoz.nivel()

    private fun crearCharla(): com.titanskeyboard.keyboard.hablar.ConversacionHablar {
        lateinit var nueva: com.titanskeyboard.keyboard.hablar.ConversacionHablar
        val oido = com.titanskeyboard.keyboard.hablar.OidoHablar(
            app = applicationContext,
            trabajo = worker,
            idiomaTeclas = { teclas.idioma },
            motor = { alDetectar ->
                val e = elegirMotor();
                { abrirMotor(IntentoMotor(e.seleccionado, e.base), e.proveedor, e.idioma, if (e.detectar) alDetectar else null) }
            },
            corregir = { texto, idioma -> if (permiteSugerencias) memoria.corregirDictado(texto, idioma.name.lowercase()) else texto },
            alNivel = { vista?.hablar?.orbe?.nivel(it) },
            alCallar = { nueva.dejoDeHablar() },
        )
        nueva = com.titanskeyboard.keyboard.hablar.ConversacionHablar(
            oido = oido,
            voz = com.titanskeyboard.keyboard.hablar.VozHablar(this, sobreVoz),
            pantalla = com.titanskeyboard.keyboard.hablar.PantallaHablar(this, lecturaCharla),
            ayuda = { ReglasNube.de(this) },
            permitido = { revisionPermitida() && permisoMicrofono() },
            microfonoAbierto = { com.titanskeyboard.keyboard.hablar.AjustesHablar.microfonoAbierto(preferencias) },
            insertar = ::insertarTextoHablar,
            idiomaTeclas = { teclas.idioma },
            programar = { ms, accion ->
                val tarea = Runnable { accion() }
                principal.postDelayed(tarea, ms)
                CancelarNube { principal.removeCallbacks(tarea) }
            },
            alCambiar = { nuevaVista ->
                vista?.hablar?.presentar(nuevaVista)
                vista?.mostrarHablar(nuevaVista.fase != com.titanskeyboard.keyboard.hablar.FaseHablar.CERRADO)
                // Al cerrarse, la ventana vuelve a sus reglas de siempre (capturas, botones).
                if (nuevaVista.fase == com.titanskeyboard.keyboard.hablar.FaseHablar.CERRADO) presentar()
            },
            fecha = { idioma ->
                java.text.DateFormat.getDateInstance(java.text.DateFormat.FULL,
                    if (idioma == Idioma.EN) java.util.Locale.US else java.util.Locale("es", "US")).format(java.util.Date())
            },
        )
        return nueva
    }

    /** Botón «Hablar con la IA»: bajan las teclas, nace el orbe y se abre un turno de micrófono. */
    internal fun hablarConIA() {
        if (hablando || !revisionPermitida() || enRevision || leyendoCopiado || turnoDictado != null) return
        if (!permisoMicrofono()) {
            abrirAjustes()
            return
        }
        // Nunca dos voces ni dos oídos: si la guía de pantalla está en marcha, se para.
        guia?.let { if (it.bucle.activa || it.sesionActiva) it.parar() }
        cancelar()
        vista?.emojis?.cerrar()
        presentar()
        charla.abrir()
        presentar()
    }

    internal fun tocarOrbe() { if (hablando) charla.tocarOrbe() }
    internal fun insertarDeHablar() { if (hablando) charla.insertarBorrador() }
    internal fun usarMisPalabras() { if (hablando) charla.usarMisPalabras() }
    internal fun mirarDeHablar() { if (hablando) charla.mirar() }

    /** 1.5.0 · Una fuente, solo porque la persona la tocó: se abre en su navegador (y la charla se cierra al cambiar de app). */
    internal fun abrirFuente(url: String) {
        if (!hablando || !revisionPermitida()) return
        val segura = com.titanskeyboard.keyboard.hablar.FuenteWeb.de(null, url)?.url ?: return
        try {
            startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(segura)).addCategory(Intent.CATEGORY_BROWSABLE)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: RuntimeException) { // sin navegador, o Android no dejó abrirla
            android.widget.Toast.makeText(this, R.string.tkh_sin_navegador, android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    internal fun cerrarHablar() {
        if (hablando) charla.cerrar()
    }

    /** «Insertar» de la charla: con las reglas de la Revisión (campo vigente, nunca en contraseñas ni en privado). Nunca envía. */
    private fun insertarTextoHablar(texto: String): Boolean {
        if (!hablando || !revisionPermitida() || texto.isBlank() || seleccionActual() == null) return false
        tecleada.reiniciar() // no es algo tecleado: no se aprende
        if (!editor.insertar(currentInputConnection, texto)) return false
        revisarMayuscula()
        return true
    }

    internal fun microfono() {
        if (hablando) return // 1.5.0: un solo micrófono a la vez (las teclas están escondidas)
        // v0.2.4: no se dicta mientras se lee lo copiado; el toque solo detiene la lectura.
        if (leyendoCopiado) {
            pararLectura()
            return
        }
        if (!dictadoPermitido()) return
        if (enRevision) {
            // 1.4.0 · En la pantalla Traducir, el micrófono de siempre dicta hacia el panel. En la Revisión normal sigue sin hacer nada, como antes.
            if (FlujoTraducir.microfonoEnRevision(vista?.revision?.modoTraducir == true, revisionPermitida())) dictarParaTraducir()
            return
        }
        if (sesion.estado == SesionDictado.Estado.PREPARANDO || sesion.estado == SesionDictado.Estado.GRABANDO) {
            sesion.finalizar()
            presentar()
            return
        }
        if (sesion.estado != SesionDictado.Estado.LISTO || turnoDictado != null) return
        if (!permisoMicrofono()) {
            abrirAjustes()
            return
        }
        // 1.3.0 · Si el oído vivo de la guía tiene el micrófono, lo suelta y se pausa mientras dictas; se reintenta una
        // vez en un instante (cuando ya lo soltó). Lo dictado nunca se toma como meta nueva de la guía.
        if (!reintentoMicrofonoGuia && com.titanskeyboard.keyboard.guia.ControlGuia.siExiste()?.tecladoPideMicrofono() == true) {
            reintentoMicrofonoGuia = true
            principal.postDelayed({ microfono(); reintentoMicrofonoGuia = false }, ESPERA_OIDO_VIVO_MS)
            return
        }
        cambiarDestino()
        bluetooth = false
        idiomaCaptura = teclas.idioma
        modoEscritura = ModoEscritura.entries.find { it.name == preferencias.getString("redaccion", null) }
            ?: ModoEscritura.NATURAL
        // v0.2.7 · Responder: la idea dictada siempre va a la revisión (nunca directo al campo).
        // 0.2.12 · Guía de pantalla: la meta o una orden («continúa», «para») nunca se escriben directo en el campo.
        val pedido = if (avanzado && !respuesta.esperandoIdea() && modoEscritura == ModoEscritura.NATURAL && !preferencias.getBoolean("puntuar", false) &&
            guia?.quiereVoz() != true && !pidiendoParaTraducir) {
            ModoDictado.leer(this)
        } else ModoDictado.REVISION
        val original = generacionEditor
        val conexion = currentInputConnection
        val cursor = if (pedido == ModoDictado.DIRECTO) editor.cursorDictado(conexion) else null
        if (original != generacionEditor || !dictadoPermitido() || !editor.coincide(conexion)) return
        val origen = if (avanzado && cursor == null) seleccionActual() else DestinoRevision("", null)
        if (original != generacionEditor || !dictadoPermitido()) return
        if (origen == null) {
            aviso = R.string.tk_seleccion_invalida
            presentar()
            return
        }
        destinoRevision = origen
        val ancla = cursor?.let { AnclaDictado(it.posicion) }
        val modo = if (ancla != null) ModoDictado.DIRECTO else ModoDictado.REVISION
        val captura = sesion.iniciar(permitido = true, modo = modo, ancla = ancla) ?: return
        aviso = if (pedido != modo) R.string.tk_dictado_revision_campo else null
        val turno = CoordinadorAudio.compartido.reservar(CoordinadorAudio.Uso.TECLADO)
        if (turno == null) {
            sesion.invalidar()
            aviso = R.string.tk_ocupado
        } else {
            if (avanzado) {
                ampliado = true
                vozSinTeclas = true
            }
            turnoDictado = captura
            val motorElegido = elegirMotor()
            worker.execute {
                capturar(captura, turno, motorElegido.proveedor, motorElegido.seleccionado, motorElegido.idioma,
                    motorElegido.detectar, motorElegido.base)
            }
            if (ancla != null) observarCursor(conexion)
        }
        presentar()
    }

    internal fun cancelar() {
        if (hablando) charla.cerrar() // 1.5.0: cambiar de campo, esconder el teclado o apagar la pantalla corta la charla
        respuesta.olvidar() // v0.2.7 · Responder: nada queda esperando
        tecleada.reiniciar() // v0.2.7 (corrección): cambiar de campo o insertar corta la palabra en curso
        soltarLectura()
        cambiarDestino()
        destinoRevision = null
        ampliado = false
        vista?.revision?.cerrar()
        sesion.invalidar()
        dejarDeObservarCursor()
        aviso = null
        presentar()
    }

    internal fun insertarBorrador() {
        if (!dictadoPermitido()) {
            cancelar()
            return
        }
        aviso = if (sesion.insertar(editor.destino(currentInputConnection))) null else R.string.tk_no_insertado
        presentar()
    }

    private fun capturar(
        captura: SesionDictado.Captura,
        turno: CoordinadorAudio.Turno,
        proveedor: MotoresLocales?,
        seleccionado: MotorLocal,
        idioma: String,
        detectar: Boolean = false,
        base: MotorLocal = seleccionado,
    ) {
        // R-4: preparado antes de empezar, para no necesitar memoria nueva si falta memoria al final.
        val liberarBoton = Runnable {
            if (turnoDictado === captura) {
                turnoDictado = null
                presentar()
            }
        }
        var ocupado = false
        var completo = false
        var fallo: Throwable? = null
        val intento = IntentoMotor(seleccionado, base)
        val control = captura.control
        try {
            val hasta = SystemClock.elapsedRealtime() + 2_000
            while (control.actual == OrdenDictado.CAPTURAR) {
                if (turno.tomar()) {
                    completo = motor.capturar(control, turno::puedeContinuar, eventosDe(captura)) {
                        abrirMotor(intento, proveedor, idioma, if (detectar) { d -> alDetectarIdioma(captura, d) } else null)
                            .also { prepararCorreccion(captura) }
                    }
                    break
                }
                if (!turno.sigueReservado() || SystemClock.elapsedRealtime() >= hasta) {
                    ocupado = true
                    break
                }
                Thread.sleep(25)
            }
        } catch (error: Throwable) {
            // también OutOfMemoryError, LinkageError y UnsatisfiedLinkError. Un error sin atrapar en
            // este hilo cerraría el teclado. El contenido y los errores nunca se escriben en logs.
            fallo = error
        } finally {
            try { turno.close() } catch (_: Throwable) { }
            FinCaptura.avisar(mainExecutor::execute, liberarBoton) {
                avisarFin(captura, ocupado, completo, fallo, intento)
            }
        }
    }

    /**
     * v0.2.10: abre el motor; si Canary no abre (memoria, biblioteca…), prueba su respaldo (Vosk, o Whisper
     * en inglés y en teléfonos de 16 KiB) para que el dictado no se quede sin funcionar. «Motor ocupado» no
     * cambia de motor: es otro aviso.
     */
    private fun abrirMotor(
        intento: IntentoMotor, proveedor: MotoresLocales?, idioma: String, alDetectar: ((Idioma) -> Unit)? = null,
    ): ReconocedorPcm {
        // 1.4.0 · Parakeet primero (si está listo). La app revisa la memoria libre y el modelo antes de cargarlo;
        // si no abre, se sigue con el motor de siempre ([IntentoMotor.base]) y el aviso lo dice en una línea.
        if (intento.elegido == MotorLocal.PARAKEET && proveedor != null) {
            intento.probado = MotorLocal.PARAKEET
            try {
                return proveedor.abrir(MotorLocal.PARAKEET, idioma)
            } catch (error: Throwable) {
                val fallo = FalloParakeet.de(error) ?: throw error
                intento.parakeetFallo = fallo
                // Un modelo que no carga no se reintenta en cada dictado (sí al tocar Parakeet en Ajustes).
                if (fallo == FalloParakeet.MODELO) parakeetFalloSesion = true
            }
        }
        val elegido = if (intento.elegido == MotorLocal.PARAKEET) intento.base else intento.elegido
        val pagina = MotorLocal.pagina()
        // v0.2.10 (revisión): si Canary ya falló en esta sesión del teclado, se va directo a su respaldo.
        // 1.3.0: el motor guardado en «Motor local» es el respaldo de Canary en español (p. ej. Whisper).
        val guardado = if (proveedor == null) null else MotorLocal.leer(applicationContext)
        val motor = MotorLocal.aAbrir(elegido, canaryFalloSesion, idioma, pagina, guardado)
        if (motor != elegido) intento.canaryFallo = true
        intento.probado = motor
        if (motor == MotorLocal.VOSK) return VoskDictado.abrir(applicationContext)
        val app = checkNotNull(proveedor)
        return try {
            // 1.4.0: el respaldo de Canary (si falla) abre como siempre, sin detectar.
            if (alDetectar != null && motor == MotorLocal.CANARY) app.abrirDetectando(motor, idioma, alDetectar) else app.abrir(motor, idioma)
        } catch (error: Throwable) {
            val respaldo = MotorLocal.trasFallo(error, motor, idioma, pagina, guardado) ?: throw error
            canaryFalloSesion = true
            intento.canaryFallo = true
            intento.probado = respaldo
            if (respaldo == MotorLocal.VOSK) VoskDictado.abrir(applicationContext) else app.abrir(respaldo, idioma)
        }
    }

    /**
     * 1.4.0 · El motor de dictado ya abrió: la app puede ir abriendo la IA que corregirá este dictado. Va DESPUÉS del
     * motor (no a la vez) para no juntar dos cargas pesadas, y así la memoria libre se mira con el motor ya cargado.
     * Solo si el dictado va a la Revisión normal, que es la única que corrige sola (no Directo, Responder, Traducir ni
     * la guía), y con las mismas reglas de privacidad de siempre: [dictadoPermitido]. No lleva texto ni audio.
     */
    private fun prepararCorreccion(captura: SesionDictado.Captura) = mainExecutor.execute {
        if (sesion.esActual(captura) && avanzado && captura.modo == ModoDictado.REVISION && dictadoPermitido() &&
            !respuesta.esDictadoDe(captura) && dictadoTraducir?.captura !== captura && guia?.quiereVoz() != true
        ) ReglasNube.de(this)?.prepararCorreccionDictado()
    }

    /**
     * 1.4.0 · El detector decidió el idioma del dictado. Sirve para corregir en el idioma hablado (Memoria y la
     * Revisión). Solo si ese dictado sigue siendo el actual; nunca se guarda.
     */
    private fun alDetectarIdioma(captura: SesionDictado.Captura, detectado: Idioma) {
        mainExecutor.execute { if (sesion.esActual(captura)) idiomaCaptura = detectado }
    }

    /** v0.2.10 (revisión): Canary no abrió en esta sesión del teclado (se olvida al reiniciar o al escoger motor). */
    @Volatile private var canaryFalloSesion = false

    /** 1.4.0: Parakeet no cargó en esta sesión del teclado (se olvida al reiniciar o al tocar Parakeet en Ajustes). */
    @Volatile private var parakeetFalloSesion = false

    /** Siempre devuelve el botón de dictar a su estado normal, aunque el motor haya fallado. */
    private fun avisarFin(
        captura: SesionDictado.Captura, ocupado: Boolean, completo: Boolean, fallo: Throwable?, intento: IntentoMotor,
    ) {
        val control = captura.control
        val causa = FalloDictado.de(fallo, intento.culpable, MotorLocal.pagina())
        val avisoMotor = AvisoMotor.de(causa, intento.culpable, intento.canaryYRespaldo)
        // 1.4.0: Parakeet no abrió y se dictó con otro motor (una línea corta; lo dictado sigue en la Revisión).
        val avisoParakeet = FalloParakeet.aviso(intento.parakeetFallo, intento.culpable)
        mainExecutor.execute {
            if (turnoDictado === captura) turnoDictado = null
            // v0.2.7 (corrección): era el dictado de «Dictar respuesta»; si no llega a la revisión con
            // texto (vacío, error, interrumpido), se olvida todo para que un dictado normal nunca se envíe.
            val deRespuesta = respuesta.esDictadoDe(captura)
            var llevoRespuesta = false
            // 1.4.0 · Era el dictado de Traducir (con el micrófono del teclado): vuelve a Traducir pase lo que pase.
            val paraTraducir = dictadoTraducir?.takeIf { it.captura === captura }
            if (paraTraducir != null) dictadoTraducir = null
            var volvioTraducir = false
            if (sesion.esActual(captura)) {
                dejarDeObservarCursor()
                if (dictadoPermitido() && permisoMicrofono()) {
                    val detuvoAntesDeGrabar = control.actual == OrdenDictado.FINALIZAR && sesion.inicioGrabacion == null
                    val fin = sesion.terminado(captura, completo, recuperar = avanzado && vista != null)
                    val recuperado = fin == SesionDictado.Fin.RECUPERADO
                    if (avanzado && (fin == SesionDictado.Fin.BORRADOR || recuperado) && vista != null) {
                        cambiarDestino()
                        val texto = sesion.texto
                        val crudo = sesion.textoCrudo
                        sesion.invalidar()
                        ampliado = false
                        llevoRespuesta = deRespuesta && texto.isNotBlank()
                        // 0.2.12 · Guía de pantalla: la meta de «Guíame» o una orden de la guía no abren la Revisión.
                        // 1.4.0: la misma regla (mismo campo y Revisión permitida) en los dos caminos.
                        if (paraTraducir != null && FlujoTraducir.puedeVolver(paraTraducir.editor, generacionEditor, revisionPermitida())) {
                            // Lo dictado se junta con lo que había; sin corrección automática (el paso es «Corregir»).
                            val junto = listOf(paraTraducir.previo.trim(), texto.trim()).filter(String::isNotEmpty).joinToString(" ")
                            vista?.revision?.abrir(junto, null, ModoEscritura.NATURAL, false, idiomaCaptura)
                            vista?.revision?.abrirTraducir(dictado = true)
                            ampliado = true
                            volvioTraducir = true
                        } else if (!deRespuesta && guia?.tomarDictado(captura, texto) == true) {
                            destinoRevision = null
                        } else vista?.revision?.abrir(
                            texto, null, modoEscritura, preferencias.getBoolean("puntuar", false), idiomaCaptura, crudo,
                            dictado = captura,
                        )
                    } else if (fin != SesionDictado.Fin.BORRADOR) {
                        destinoRevision = null
                        ampliado = false
                    }
                    aviso = when {
                        avisoMotor != null -> avisoMotor
                        recuperado -> R.string.tk_recuperado
                        ocupado -> R.string.tk_ocupado
                        fin == SesionDictado.Fin.SIN_TEXTO ||
                            detuvoAntesDeGrabar && fin == SesionDictado.Fin.INTERRUMPIDO -> R.string.tk_sin_texto
                        fin == SesionDictado.Fin.INTERRUMPIDO -> R.string.tk_interrumpido
                        else -> avisoParakeet
                    }
                } else invalidarConAviso()
            }
            if (deRespuesta && !llevoRespuesta) respuesta.olvidar()
            if (paraTraducir != null && !volvioTraducir &&
                FlujoTraducir.puedeVolver(paraTraducir.editor, generacionEditor, revisionPermitida())
            ) volverATraducir(paraTraducir.previo, paraTraducir.idioma, dictado = true)
            guia?.finDictado(captura) // 0.2.12: un «Guíame» sin texto no deja nada esperando
            presentar()
        }
    }

    private fun eventosDe(captura: SesionDictado.Captura) = object : EventosDictado {
        override fun ruta(bluetooth: Boolean) = actualizar(captura) {
            this@TitansInputMethodService.bluetooth = bluetooth
        }

        override fun inicio(desde: Long) = actualizar(captura) {
            aviso = null
            motorCargando = false
            sesion.graba(captura, desde)
        }

        override fun motorCargando(cargando: Boolean) = actualizar(captura) {
            this@TitansInputMethodService.motorCargando = cargando
        }

        override fun parcial(texto: String) = actualizar(captura) { sesion.parcial(captura, texto) }

        override fun confirmar(segmento: SegmentoDictado) = actualizar(captura) {
            val valor = if (avanzado && permiteSugerencias) {
                segmento.copy(texto = memoria.corregirDictado(segmento.texto, idiomaCaptura.name.lowercase()))
            } else segmento
            if (!sesion.confirmar(captura, valor) { insertarSegmento(captura, it) }) invalidarConAviso()
        }

        override fun nivel(amplitud: Float) {
            if (!avanzado) return
            mainExecutor.execute {
                if (sesion.esActual(captura) && sesion.estado == SesionDictado.Estado.GRABANDO) {
                    vista?.nivelDictado(amplitud)
                }
            }
        }
    }

    private fun insertarSegmento(captura: SesionDictado.Captura, texto: String): Boolean {
        tecleada.reiniciar() // v0.2.7 (corrección): lo dictado nunca se aprende
        val ancla = captura.ancla ?: return false
        val conexion = currentInputConnection
        val cursor = editor.cursorDictado(conexion)
        if (!sesion.esActual(captura) || !dictadoPermitido() || !permisoMicrofono() ||
            !editor.coincide(conexion)
        ) return false
        val destino = editor.destino(conexion) ?: return false
        return try { ancla.insertar(cursor, texto, destino) } catch (_: RuntimeException) { false }
    }

    private fun interrumpirDirecto() {
        if (sesion.anclaDirecta == null) return
        invalidarConAviso()
        presentar()
    }

    private fun invalidarConAviso() {
        destinoRevision = null
        ampliado = false
        val directo = sesion.anclaDirecta != null
        sesion.invalidar()
        dejarDeObservarCursor()
        aviso = if (directo) R.string.tk_dictado_directo_interrumpido else R.string.tk_interrumpido
    }

    private fun observarCursor(conexion: InputConnection?) {
        if (conexion == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        cursorObservado = conexion
        observacionCursor.execute {
            try {
                conexion.requestCursorUpdates(
                    InputConnection.CURSOR_UPDATE_IMMEDIATE or InputConnection.CURSOR_UPDATE_MONITOR,
                    InputConnection.CURSOR_UPDATE_FILTER_INSERTION_MARKER,
                )
            } catch (_: RuntimeException) {
                // La observación es opcional y no interviene en la inserción.
            }
        }
    }

    private fun dejarDeObservarCursor() {
        val anterior = cursorObservado
        cursorObservado = null
        cursorFuera = false
        if (anterior != null) observacionCursor.execute {
            try { anterior.requestCursorUpdates(0) } catch (_: RuntimeException) { }
        }
    }

    private fun permisoMicrofono() =
        checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun actualizar(captura: SesionDictado.Captura, cambio: () -> Unit) {
        mainExecutor.execute {
            if (!sesion.esActual(captura)) return@execute
            if (dictadoPermitido() && permisoMicrofono()) cambio() else invalidarConAviso()
            presentar()
        }
    }

    private fun vigente() = visible && editor.coincide(currentInputConnection)
    private fun dictadoPermitido() = vigente() && politica.permiteDictado && !privado &&
        !getSystemService(android.app.KeyguardManager::class.java).isDeviceLocked

    private fun cerrarEditor() {
        generacionEditor++
        dictadoTraducir = null // 1.4.0: lo de Traducir no pasa a otro campo
        visible = false
        campo = null
        tipoCampo = 0
        opcionesCampo = 0
        politica = PoliticaEditor(false, false)
        editor.abrir(null, -1, -1)
        sesionCorrector.reiniciar() // v1.0.3: la lista de «no corregir» y el deshacer viven solo en este campo
        correctorIA.olvidar() // v1.0.3 (revisión): las oraciones recordadas no pasan a otro campo
        vista?.emojis?.cerrar() // v0.2.7: al cambiar de campo se cierra el panel y se olvidan las frases en memoria
        dejarDeEscucharPortapapeles() // 1.2.0
        limpiarAutollenado() // 1.2.0: al cambiar de campo u ocultar el teclado se van el chip y las sugerencias del gestor
        cancelar()
    }

    // ───────── 1.2.0 · Autocompletar de contraseñas y códigos ─────────

    /**
     * Campo (app y número de campo, nunca su texto) para el que se pidió autocompletar. Android puede pedirlo
     * entre onStartInput y onStartInputView, así que se compara el campo y no la generación: una respuesta que
     * llega para otro campo, o con el teclado oculto, se descarta.
     */
    private var pedidoAutollenado: Pair<String?, Int>? = null
    /** Sube al limpiar: una inflación que llega tarde (de una respuesta vieja) no se muestra. */
    private var turnoGestor = 0L
    /** El código del chip. Solo vive aquí y en el botón; nunca en preferencias, memoria, registros ni IA. */
    private var codigoChip: String? = null
    private var turnoChip = 0L
    private val principal by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }
    /** 1.3.0 · El dictado ya pidió el micrófono al oído vivo de la guía (un solo reintento). */
    private var reintentoMicrofonoGuia = false
    private val ESPERA_OIDO_VIVO_MS = 450L
    private val vencerChip = Runnable { quitarChip() }
    private var escuchandoPortapapeles = false
    private val cambioPortapapeles = android.content.ClipboardManager.OnPrimaryClipChangedListener {
        // Solo se escucha con el teclado visible; aun así se vuelve a comprobar antes de leer.
        if (vigente()) {
            revisarCodigoCopiado()
            presentar()
        }
    }

    private fun estadoAutollenado() = ReglasAutollenado.Estado(
        encendido = AjustesAutollenado.encendido(preferencias),
        privado = privado,
        visible = vigente(),
        bloqueado = getSystemService(android.app.KeyguardManager::class.java)?.isDeviceLocked != false,
    )

    private fun chipPermitido() = ReglasAutollenado.chipCodigo(estadoAutollenado(), tipoCampo, campo?.pistas.orEmpty())

    /**
     * Revisión 1.2.0: última respuesta válida del gestor, por app y número de campo. Solo en memoria (son objetos
     * de Android que dibuja el gestor; el teclado no ve sus datos). Sirve para volver a dibujarla al plegar o
     * desplegar el Fold y para una respuesta que llegó antes de abrir el campo. Se borra al cambiar de campo,
     * ocultar el teclado, encender el Modo privado o apagar el ajuste.
     */
    private var guardada: Pair<Pair<String?, Int>, List<android.view.inputmethod.InlineSuggestion>>? = null

    private fun claveCampo(): Pair<String?, Int>? = campo?.let { it.paquete to it.idCampo }

    /** Quita el chip del código y las sugerencias del gestor de la barra (sin borrar nada del campo). */
    private fun limpiarAutollenado() {
        turnoGestor++
        vista?.mostrarGestor(emptyList())
        quitarChip()
    }

    /** Olvida la respuesta guardada del gestor y quita sus sugerencias de la barra. */
    private fun olvidarGestor() {
        guardada = null
        turnoGestor++
        vista?.mostrarGestor(emptyList())
    }

    /** Lo anterior y además el chip: Modo privado o ajuste apagado. */
    private fun olvidarAutollenado() {
        olvidarGestor()
        limpiarAutollenado()
    }

    private fun quitarChip() {
        turnoChip++
        codigoChip = null
        principal.removeCallbacks(vencerChip)
        vista?.mostrarCodigo(null)
    }

    private fun escucharPortapapeles() {
        if (escuchandoPortapapeles) return
        val gestor = getSystemService(android.content.ClipboardManager::class.java) ?: return
        gestor.addPrimaryClipChangedListener(cambioPortapapeles)
        escuchandoPortapapeles = true
    }

    private fun dejarDeEscucharPortapapeles() {
        if (!escuchandoPortapapeles) return
        getSystemService(android.content.ClipboardManager::class.java)?.removePrimaryClipChangedListener(cambioPortapapeles)
        escuchandoPortapapeles = false
    }

    /**
     * Mira si lo último copiado es un código de verificación de hace 2 minutos o menos. Primero solo la
     * descripción (hora y marca de privado); el texto se lee únicamente si pasa eso. Nunca se guarda ni se registra.
     */
    private fun revisarCodigoCopiado() {
        quitarChip()
        if (!chipPermitido()) return
        val gestor = getSystemService(android.content.ClipboardManager::class.java) ?: return
        val (codigo, restante) = PortapapelesCodigo.leer(gestor, System.currentTimeMillis(), SystemClock.elapsedRealtime()) ?: return
        codigoChip = codigo
        vista?.mostrarCodigo(getString(R.string.tk_pegar_codigo, codigo))
        principal.postDelayed(vencerChip, restante.coerceAtLeast(1L))
    }

    /** Toque en «Pegar 123456»: lo escribe en el campo (sin Enter) y el chip se va. */
    internal fun pegarCodigo() {
        val codigo = codigoChip ?: return
        val permitido = chipPermitido() && !enRevision
        quitarChip()
        if (!permitido) return
        if (editor.insertar(currentInputConnection, codigo)) descartarSugerencias()
        presentar()
    }

    /**
     * Android pide al teclado cómo quiere las sugerencias del gestor de contraseñas. Se piden solo donde las
     * reglas lo permiten; si no, null y Android usa su menú de siempre. El teclado nunca ve usuario ni contraseña.
     */
    override fun onCreateInlineSuggestionsRequest(uiExtras: android.os.Bundle): android.view.inputmethod.InlineSuggestionsRequest? {
        val vistaActual = vista ?: return null
        val info = currentInputEditorInfo ?: return null
        // Aquí todavía puede no estar abierto el campo (visible llega con onStartInputView): se miran el ajuste, el
        // Modo privado, el bloqueo y el tipo del campo; la respuesta vuelve a comprobarlo todo con el campo abierto.
        val estado = estadoAutollenado().copy(visible = true)
        if (!ReglasAutollenado.sugerenciasGestor(estado, info.inputType)) return null
        val alto = vistaActual.altoSugerenciaGestor()
        val spec = android.widget.inline.InlinePresentationSpec.Builder(
            android.util.Size(vistaActual.anchoMinimoSugerencia(), alto),
            android.util.Size(vistaActual.anchoMaximoSugerencia(), alto),
        ).setStyle(estiloGestor()).build()
        pedidoAutollenado = info.packageName to info.fieldId
        return android.view.inputmethod.InlineSuggestionsRequest.Builder(listOf(spec))
            .setMaxSuggestionCount(EstiloAutollenado.MAXIMO)
            .build()
    }

    /** Estilo versión 1 de androidx.autofill escrito a mano (ver [EstiloAutollenado]): fondo de tecla y letra clara. */
    private fun estiloGestor(): android.os.Bundle {
        fun vista(fondo: Int) = android.os.Bundle().apply {
            putBoolean(EstiloAutollenado.VISTA, true)
            putInt(EstiloAutollenado.FONDO, fondo)
        }
        fun texto(color: Int) = android.os.Bundle().apply {
            putBoolean(EstiloAutollenado.TEXTO, true)
            putInt(EstiloAutollenado.COLOR_TEXTO, color)
        }
        val v1 = android.os.Bundle().apply {
            putBoolean(EstiloAutollenado.ESTILO_V1, true)
            putBundle(EstiloAutollenado.ESTILO_CHIP, vista(0xFF302B27.toInt()))
            putBundle(EstiloAutollenado.ESTILO_TITULO, texto(BLANCO))
            putBundle(EstiloAutollenado.ESTILO_SUBTITULO, texto(DORADO))
        }
        return android.os.Bundle().apply {
            putStringArrayList(EstiloAutollenado.CLAVE_VERSIONES, arrayListOf(EstiloAutollenado.VERSION_1))
            putBundle(EstiloAutollenado.VERSION_1, v1)
        }
    }

    /**
     * Respuesta del gestor: cada sugerencia la infla y dibuja el propio gestor. Vacía, para otro campo o fuera de
     * las reglas: se descarta. Si llega antes de que el teclado abra el campo pedido, queda guardada y se muestra
     * al abrirlo (revisión 1.2.0). Las inflaciones de un turno viejo no se muestran.
     */
    override fun onInlineSuggestionsResponse(response: android.view.inputmethod.InlineSuggestionsResponse): Boolean {
        val pedido = pedidoAutollenado
        val lista = response.inlineSuggestions
        val abierto = claveCampo()
        val reglas = ReglasAutollenado.sugerenciasGestor(estadoAutollenado().copy(visible = true),
            if (abierto != null) tipoCampo else currentInputEditorInfo?.inputType ?: 0)
        if (pedido == null || lista.isEmpty() || !reglas || (abierto != null && abierto != pedido)) {
            olvidarGestor()
            presentar()
            return false
        }
        guardada = pedido to lista
        if (abierto == null) return true // llegó antes de abrir el campo: se muestra en onStartInputView
        mostrarGuardada()
        return true
    }

    /** Infla la respuesta guardada si es de este campo y las reglas lo permiten (vista nueva o campo recién abierto). */
    private fun mostrarGuardada() {
        val (clave, lista) = guardada ?: return
        if (clave != claveCampo() || vista == null ||
            !ReglasAutollenado.sugerenciasGestor(estadoAutollenado(), tipoCampo)
        ) return
        turnoGestor++
        val turno = turnoGestor
        // Las fijas (p. ej. el ícono del gestor) van primero, como en otros teclados.
        val ordenadas = lista.sortedByDescending { it.info.isPinned }
        val infladas = arrayOfNulls<View>(ordenadas.size)
        var faltan = ordenadas.size
        fun valida() = turno == turnoGestor && clave == claveCampo() &&
            ReglasAutollenado.sugerenciasGestor(estadoAutollenado(), tipoCampo)
        fun listo() {
            faltan--
            if (faltan > 0 || !valida()) return
            vista?.mostrarGestor(infladas.filterNotNull())
            presentar()
        }
        val tamano = android.util.Size(
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
        )
        for ((indice, sugerencia) in ordenadas.withIndex()) {
            if (turno != turnoGestor) return // otro turno empezó: no se infla nada más
            try {
                sugerencia.inflate(this, tamano, mainExecutor) { inflada ->
                    if (turno == turnoGestor) infladas[indice] = inflada else soltar(inflada)
                    listo()
                }
            } catch (_: RuntimeException) {
                listo()
            }
        }
    }

    /**
     * Suelta una sugerencia inflada que ya no se va a mostrar. Android no da una forma pública de liberar la
     * superficie remota del gestor: se quita de su padre y se deja de escuchar su superficie, así queda sin
     * referencias y el sistema la libera.
     */
    private fun soltar(inflada: android.widget.inline.InlineContentView?) {
        inflada ?: return
        inflada.setSurfaceControlCallback(null)
        (inflada.parent as? android.view.ViewGroup)?.removeView(inflada)
    }

    private fun presentar() {
        // v0.2.4: la lectura de lo copiado solo sigue si está permitida aquí y hay texto; si no, se detiene.
        if (leyendoCopiado && !ModoVoz.sigueLeyendo(true, revisionPermitida(), textoEnLectura.isNotEmpty())) soltarLectura()
        // 1.5.0: si el campo o el Modo privado dejan de permitirla, la charla se corta ya, no en el paso siguiente.
        if (hablando && !revisionPermitida()) charla.cerrar()
        // Sin dictado ni revisión, las teclas siempre vuelven (nunca se quedan escondidas).
        vozSinTeclas = ModoVoz.sigueSinTeclas(vozSinTeclas, sesion.estado == SesionDictado.Estado.LISTO, enRevision)
        val ventana = window?.window
        val protegido = CapturasPantalla.tecladoProtegido(
            visible = visible,
            permitidas = CapturasPantalla.permitidas(preferencias),
            campoSensible = !politica.permiteDictado,
            privadoManual = privado,
            enRevision = enRevision || leyendoCopiado || hablando || vista?.emojis?.mostrandoPrivado == true,
            dictando = sesion.estado != SesionDictado.Estado.LISTO,
        )
        if (protegido) ventana?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else ventana?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val liberando = turnoDictado != null && sesion.estado == SesionDictado.Estado.LISTO
        vista?.presentar(sesion, !politica.permiteDictado, privado,
            AjustesBarra.ampliadoVisible(ampliado, pantallaGrandeEfectiva, enRevision), aviso, avanzado, liberando, cursorFuera)
    }
}
