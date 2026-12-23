package com.titanskeyboard.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import kotlin.math.roundToInt

/**
 * 1.5.0 · El tablero de los estilos nuevos: pone cada tecla donde dice [TableroCalculado], con su giro, y reparte los
 * dedos él mismo. Cada dedo que baja va a la tecla que se ve debajo o, en un hueco, a la más cercana; desde ahí esa
 * tecla recibe su propio gesto completo (bajar, mover, soltar) en sus coordenadas, así que las pulsaciones largas,
 * el arrastre del espacio y la repetición de borrar son los mismos de siempre.
 */
@SuppressLint("ViewConstructor") // La crea TecladoVista.
internal class TableroTeclas(contexto: Context, calculado: TableroCalculado) : ViewGroup(contexto) {
    private val densidad = resources.displayMetrics.density
    var calculado = calculado
        private set

    private class Dedo(val indice: Int, val vista: View, val bajada: Long, val corrigeX: Float, val corrigeY: Float)
    private val dedos = mutableMapOf<Int, Dedo>()

    init {
        clipChildren = false
        clipToPadding = false
    }

    /** Las vistas van en el mismo orden que [TableroCalculado.teclas]. */
    fun recolocar(nuevo: TableroCalculado) {
        calculado = nuevo
        requestLayout()
    }

    override fun shouldDelayChildPressedState() = false

    override fun onMeasure(ancho: Int, alto: Int) {
        for (i in 0 until childCount) {
            val t = calculado.teclas.getOrNull(i) ?: continue
            getChildAt(i).measure(
                MeasureSpec.makeMeasureSpec(px(t.ancho), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(px(t.alto), MeasureSpec.EXACTLY))
        }
        setMeasuredDimension(resolveSize(px(calculado.ancho), ancho), px(calculado.alto))
    }

    override fun onLayout(cambio: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val dx = sobrante()
        for (i in 0 until childCount) {
            val tecla = calculado.teclas.getOrNull(i) ?: continue
            val vista = getChildAt(i)
            val x = (tecla.cx * densidad + dx - vista.measuredWidth / 2f).roundToInt()
            val y = (tecla.cy * densidad - vista.measuredHeight / 2f).roundToInt()
            vista.layout(x, y, x + vista.measuredWidth, y + vista.measuredHeight)
            vista.pivotX = vista.measuredWidth / 2f
            vista.pivotY = vista.measuredHeight / 2f
            vista.rotation = tecla.grados
        }
    }

    private fun sobrante() = (width - calculado.ancho * densidad) / 2f

    override fun onInterceptTouchEvent(evento: MotionEvent) = true

    @SuppressLint("ClickableViewAccessibility") // Las teclas conservan su propio clic accesible.
    override fun onTouchEvent(evento: MotionEvent): Boolean {
        when (evento.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cancelarDedos(evento)
                bajar(evento, 0)
            }
            MotionEvent.ACTION_POINTER_DOWN -> bajar(evento, evento.actionIndex)
            MotionEvent.ACTION_MOVE -> for (i in 0 until evento.pointerCount) {
                dedos[evento.getPointerId(i)]?.let { enviar(evento, i, it, MotionEvent.ACTION_MOVE) }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val i = evento.actionIndex
                // Android 13+: un dedo que el sistema descarta (la palma) no escribe.
                val descartado = android.os.Build.VERSION.SDK_INT >= 33 && evento.flags and MotionEvent.FLAG_CANCELED != 0
                dedos.remove(evento.getPointerId(i))?.let {
                    enviar(evento, i, it, if (descartado) MotionEvent.ACTION_CANCEL else MotionEvent.ACTION_UP)
                }
                if (evento.actionMasked == MotionEvent.ACTION_UP) cancelarDedos(evento)
            }
            MotionEvent.ACTION_CANCEL -> cancelarDedos(evento)
        }
        return true
    }

    private fun bajar(evento: MotionEvent, i: Int) {
        val x = (evento.getX(i) - sobrante()) / densidad
        val y = evento.getY(i) / densidad
        val indice = calculado.tocada(x, y) ?: return
        val vista = getChildAt(indice) ?: return
        // Dos dedos rápidos en la misma tecla («ll»): se suelta el primero, así cuentan los dos.
        dedos.entries.firstOrNull { it.value.vista === vista }?.let { (id, anterior) ->
            dedos.remove(id)
            val j = evento.findPointerIndex(id)
            if (j >= 0) enviar(evento, j, anterior, MotionEvent.ACTION_UP)
        }
        if (vista.parent !== this) return
        // En un hueco o en el borde, el gesto empieza un poco adentro de la tecla (ver TableroCalculado.apoyo).
        val (lx, ly) = local(evento, i, indice)
        val (ax, ay) = calculado.apoyo(indice, x, y)
        val dedo = Dedo(indice, vista, evento.eventTime, ax * densidad - lx, ay * densidad - ly)
        dedos[evento.getPointerId(i)] = dedo
        enviar(evento, i, dedo, MotionEvent.ACTION_DOWN)
    }

    private fun local(evento: MotionEvent, i: Int, indice: Int): Pair<Float, Float> {
        val (x, y) = calculado.teclas[indice].aLocal((evento.getX(i) - sobrante()) / densidad, evento.getY(i) / densidad)
        return x * densidad to y * densidad
    }

    private fun enviar(evento: MotionEvent, i: Int, dedo: Dedo, accion: Int) {
        val (x, y) = if (dedo.indice in calculado.teclas.indices) local(evento, i, dedo.indice) else 0f to 0f
        val propiedades = MotionEvent.PointerProperties().also { evento.getPointerProperties(i, it) }
        val punto = MotionEvent.PointerCoords().also {
            evento.getPointerCoords(i, it)
            it.x = x + dedo.corrigeX
            it.y = y + dedo.corrigeY
        }
        val propio = MotionEvent.obtain(dedo.bajada, evento.eventTime, accion, 1, arrayOf(propiedades), arrayOf(punto),
            evento.metaState, evento.buttonState, evento.xPrecision, evento.yPrecision, evento.deviceId, evento.edgeFlags,
            evento.source, evento.flags)
        try { dedo.vista.dispatchTouchEvent(propio) } finally { propio.recycle() }
    }

    private fun cancelarDedos(evento: MotionEvent) {
        val pendientes = dedos.toMap()
        dedos.clear()
        for ((id, dedo) in pendientes) {
            val i = evento.findPointerIndex(id).coerceAtLeast(0)
            enviar(evento, i, dedo, MotionEvent.ACTION_CANCEL)
        }
    }

    private fun px(dp: Float) = (dp * densidad).roundToInt()
}
