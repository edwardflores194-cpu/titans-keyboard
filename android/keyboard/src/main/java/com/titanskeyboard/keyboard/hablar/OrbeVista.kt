package com.titanskeyboard.keyboard.hablar

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.annotation.TargetApi

/**
 * 1.5.0 · El orbe. Android 13 o posterior: [ShaderOrbe] en la gráfica del teléfono; antes (o si el teléfono no acepta el
 * shader), uno más sencillo con los mismos colores.
 *
 * Solo pide cuadros mientras está abierto y a la vista: al cerrar, esconder el teclado o apagar la pantalla se detiene. En
 * reposo va a la mitad de cuadros. Con las animaciones del sistema apagadas se queda quieto.
 */
@SuppressLint("ViewConstructor")
internal class OrbeVista(contexto: Context, private val nivelVoz: () -> Float?) : View(contexto) {
    private val densidad = resources.displayMetrics.density
    private val movimiento = MovimientoOrbe()
    private var abierto = false
    private var fase = FaseHablar.CERRADO
    private var nivelMicrofono = 0f
    private var antes = 0L
    private var cx = 0f
    private var cy = 0f
    private var base = 0f
    private var metaX = 0f
    private var metaY = 0f
    private var metaBase = 0f
    private val cuadro = Runnable { invalidate() }
    private val sencillo by lazy { DibujoSencillo(densidad) }
    private val shader: Dibujo? = if (Build.VERSION.SDK_INT >= 33) DibujoShader.crear() else null

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private val quieto: Boolean get() = !ValueAnimator.areAnimatorsEnabled()

    /** ¿El orbe pide cuadros ahora mismo? */
    val animando: Boolean get() = (abierto || movimiento.abre > 0f) && isShown && windowVisibility == VISIBLE && !quieto

    fun abrir() {
        abierto = true
        antes = 0L
        movimiento.nacer()
        cx = metaX
        cy = metaY
        base = metaBase
        invalidate()
    }

    fun cerrar() {
        abierto = false
        nivelMicrofono = 0f
        if (!animando) terminar() else invalidate()
    }

    fun fase(nueva: FaseHablar) {
        if (nueva == fase) return
        fase = nueva
        nivelMicrofono = 0f
        invalidate()
    }

    fun nivel(amplitud: Float) { nivelMicrofono = amplitud }

    /** Dónde va el centro y su radio (px). Con el orbe ya abierto se desliza hasta ahí. */
    fun colocar(x: Float, y: Float, radio: Float) {
        metaX = x
        metaY = y
        metaBase = radio
        if (base == 0f || !animando) {
            cx = x
            cy = y
            base = radio
        }
        invalidate()
    }

    private fun terminar() {
        removeCallbacks(cuadro)
        movimiento.quieto(abierto = false)
    }

    override fun onDraw(canvas: Canvas) {
        if (!abierto && movimiento.abre == 0f || metaBase <= 0f) return
        if (quieto) {
            movimiento.quieto(abierto)
            cx = metaX
            cy = metaY
            base = metaBase
        } else {
            val ahora = SystemClock.uptimeMillis()
            val dt = if (antes == 0L) .016f else (ahora - antes) / 1000f
            antes = ahora
            movimiento.avanzar(dt, abierto, fase, if (fase == FaseHablar.HABLANDO) nivelVoz() else nivelMicrofono)
            val paso = minOf(1f, dt.coerceAtMost(.05f) * 9f)
            cx += (metaX - cx) * paso
            cy += (metaY - cy) * paso
            base += (metaBase - base) * paso
        }
        // El shader solo existe en la gráfica: en un lienzo sin aceleración va el sencillo.
        (shader?.takeIf { canvas.isHardwareAccelerated } ?: sencillo).dibujar(canvas, cx, cy, movimiento.radio(base, quieto), base, movimiento, 2f / densidad)
        removeCallbacks(cuadro)
        if (!abierto && movimiento.abre == 0f) post { if (!abierto) terminar() }
        else if (animando) postDelayed(cuadro, if (fase == FaseHablar.LISTO && movimiento.abre > .98f) 33 else 15)
    }

    private fun revisar() {
        removeCallbacks(cuadro)
        antes = 0L
        if (animando) invalidate()
    }

    override fun onVisibilityChanged(cambiada: View, visibilidad: Int) {
        super.onVisibilityChanged(cambiada, visibilidad)
        revisar()
    }

    override fun onWindowVisibilityChanged(visibilidad: Int) {
        super.onWindowVisibilityChanged(visibilidad)
        revisar()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(cuadro)
        super.onDetachedFromWindow()
    }

    internal interface Dibujo {
        fun dibujar(canvas: Canvas, x: Float, y: Float, radio: Float, base: Float, m: MovimientoOrbe, punto: Float)
    }

    @TargetApi(33)
    private class DibujoShader(private val programa: RuntimeShader) : Dibujo {
        private val pincel = Paint().apply { shader = programa }

        override fun dibujar(canvas: Canvas, x: Float, y: Float, radio: Float, base: Float, m: MovimientoOrbe, punto: Float) {
            programa.setFloatUniform("centro", x, y)
            programa.setFloatUniform("R", radio)
            programa.setFloatUniform("base", base)
            programa.setFloatUniform("t", m.t)
            programa.setFloatUniform("flujo", m.flujo)
            programa.setFloatUniform("voz", m.voz)
            programa.setFloatUniform("abre", m.abre)
            programa.setFloatUniform("punto", punto)
            val lado = base * ShaderOrbe.ALCANCE
            canvas.drawRect(x - lado, y - lado, x + lado, y + lado, pincel)
        }

        companion object {
            /** null si el teléfono no acepta el shader: entonces va el sencillo. */
            fun crear(): Dibujo? = try { DibujoShader(RuntimeShader(ShaderOrbe.AGSL)) } catch (_: RuntimeException) { null }
        }
    }

    /** Android 12 y 12L: esfera dorada con halo, brillo y tres cintas que giran. */
    internal class DibujoSencillo(private val densidad: Float) : Dibujo {
        private val relleno = Paint(Paint.ANTI_ALIAS_FLAG)
        private val cinta = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val camino = Path()
        private val recorte = Path()
        private var radioListo = -1f
        private var halo: Shader? = null
        private var esfera: Shader? = null
        private var brillo: Shader? = null

        /** Los degradados se hacen una vez para un radio de referencia; cada cuadro solo se escala el lienzo. */
        private fun preparar(r: Float) {
            if (r == radioListo) return
            radioListo = r
            halo = RadialGradient(0f, 0f, r * 1.6f, intArrayOf(0x99FFCC7A.toInt(), 0x55FFCC7A, 0), floatArrayOf(.6f, .68f, 1f), Shader.TileMode.CLAMP)
            esfera = RadialGradient(-r * .3f, -r * .36f, r * 1.4f,
                intArrayOf(0xFFFFE9C2.toInt(), 0xFFD9B377.toInt(), 0xFF8A6233.toInt(), 0xFFF2D49A.toInt()), floatArrayOf(0f, .4f, .82f, 1f), Shader.TileMode.CLAMP)
            brillo = RadialGradient(-r * .46f, -r * .52f, r * .4f, intArrayOf(0x99FFFFFF.toInt(), 0), null, Shader.TileMode.CLAMP)
            recorte.rewind()
            recorte.addCircle(0f, 0f, r, Path.Direction.CW)
        }

        override fun dibujar(canvas: Canvas, x: Float, y: Float, radio: Float, base: Float, m: MovimientoOrbe, punto: Float) {
            if (radio <= 1f || base <= 1f) return
            preparar(base)
            val r = base
            canvas.save()
            canvas.translate(x, y)
            canvas.scale(radio / base, radio / base)
            relleno.shader = halo
            relleno.alpha = (130 + 125 * m.voz).toInt().coerceAtMost(255)
            canvas.drawCircle(0f, 0f, r * 1.6f, relleno)
            relleno.alpha = 255
            relleno.shader = esfera
            canvas.drawCircle(0f, 0f, r, relleno)
            canvas.save()
            canvas.clipPath(recorte)
            for (i in 0 until 3) {
                val giro = m.flujo * (14f + 5f * i) * (if (i == 1) -1 else 1) + i * 120f
                canvas.save()
                canvas.rotate(giro)
                val o = r * (.16f + .05f * kotlin.math.sin(m.flujo * .5f + i))
                camino.rewind()
                camino.moveTo(-r * 1.05f, o)
                camino.cubicTo(-r * .4f, -r * .75f + o, r * .3f, r * .8f - o, r * 1.05f, -o)
                cinta.strokeWidth = r * .2f
                cinta.color = 0x40FFF0CC
                canvas.drawPath(camino, cinta)
                cinta.strokeWidth = maxOf(r * .035f, densidad)
                cinta.color = 0xB3FFF3D4.toInt()
                canvas.drawPath(camino, cinta)
                canvas.restore()
            }
            canvas.restore()
            relleno.shader = brillo
            canvas.drawCircle(0f, 0f, r, relleno)
            relleno.shader = null
            cinta.strokeWidth = r * .03f
            cinta.color = Color.argb(200, 255, 238, 200)
            canvas.drawCircle(0f, 0f, r * .985f, cinta)
            canvas.restore()
        }
    }
}
