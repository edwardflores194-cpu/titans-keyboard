package com.titanskeyboard.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** 1.5.0: los estilos A a M y 1 a 7. Que nada se corte ni se tape y que el toque caiga en la tecla que se ve. */
class EstilosNuevosTest {
    private val abiertos = DisenoTeclado.entries.filter { it.abierto }
    private val cerrados = DisenoTeclado.entries.filter { !it.abierto }
    private val pantallasAbiertas = listOf(600 to 960, 673 to 841, 700 to 700, 720 to 1280, 841 to 620, 900 to 640, 900 to 1000, 930 to 740,
        915 to 380, 780 to 360, 1280 to 800)
    private val pantallasCerradas = listOf(320 to 568, 344 to 882, 360 to 640, 390 to 760, 412 to 915, 480 to 800, 560 to 380, 599 to 900)
    private val tamanos = listOf(TamanoTeclas(), TamanoTeclas(altura = 88), TamanoTeclas(altura = 115), TamanoTeclas(80, 50),
        TamanoTeclas(130, 150), TamanoTeclas(130, 50), TamanoTeclas(disenoNumeros = true), TamanoTeclas(130, 150, disenoNumeros = true))

    private fun filas(idioma: Idioma = Idioma.ES, simbolos: Boolean = false) = Teclas().apply {
        elegirIdioma(idioma)
        if (simbolos != this.simbolos) cambiarSimbolos()
    }.filasBase()

    private fun hacer(d: DisenoTeclado, pantalla: Pair<Int, Int>, tamano: TamanoTeclas = TamanoTeclas(), crecer: Int = 0,
                      idioma: Idioma = Idioma.ES, simbolos: Boolean = false) =
        TableroCalculado.calcular(d, pantalla.first - 12f, pantalla.second, tamano, filas(idioma, simbolos), simbolos, crecer)

    private fun cadaCaso(crecer: List<Int> = listOf(0, 60, 160), ver: (String, Pair<Int, Int>, TableroCalculado) -> Unit) {
        for (d in DisenoTeclado.entries) for (p in if (d.abierto) pantallasAbiertas else pantallasCerradas) for (t in tamanos)
            for (c in crecer) for ((idioma, simbolos) in listOf(Idioma.ES to false, Idioma.EN to false, Idioma.ES to true))
                ver("${d.marca} $p $t crecer=$c $idioma simbolos=$simbolos", p, hacer(d, p, t, c, idioma, simbolos))
    }

    @Test fun nadaSeSaleDeLaPantalla() = cadaCaso { caso, _, t ->
        for (k in t.teclas) for ((x, y) in k.esquinas()) {
            assertTrue("$caso ${k.pieza} x=$x de ${t.ancho}", x >= -.05f && x <= t.ancho + .05f)
            assertTrue("$caso ${k.pieza} y=$y de ${t.alto}", y >= -.05f && y <= t.alto + .05f)
        }
    }

    @Test fun ningunaTeclaTapaAOtra() = cadaCaso { caso, _, t ->
        for (i in t.teclas.indices) for (j in 0 until i) {
            val encima = penetracion(t.teclas[i], t.teclas[j])
            assertTrue("$caso ${t.teclas[i]} tapa ${t.teclas[j]} por $encima", encima < .3f)
        }
    }

    @Test fun lasTeclasSiguenSiendoTocables() = cadaCaso { caso, p, t ->
        // Con la pantalla en vertical, ninguna letra queda diminuta.
        if (p.second > 500) for (k in t.teclas) assertTrue("$caso $k", k.ancho >= 20f && k.alto >= 20f)
        assertTrue(caso, t.teclas.all { it.ancho > 14f && it.alto > 14f })
    }

    @Test fun elToqueCaeEnLaTeclaQueSeVe() = cadaCaso(listOf(0, 100)) { caso, _, t ->
        t.teclas.forEachIndexed { i, k ->
            assertEquals(caso, i, t.tocada(k.cx, k.cy))
            // También cerca de cada esquina girada (por dentro).
            for ((x, y) in k.esquinas()) assertEquals("$caso $k", i, t.tocada(k.cx + (x - k.cx) * .93f, k.cy + (y - k.cy) * .93f))
        }
    }

    @Test fun entreTeclasNoHayHuecosMuertos() {
        for (d in DisenoTeclado.entries) for (p in if (d.abierto) pantallasAbiertas else pantallasCerradas) {
            val t = hacer(d, p)
            // Entre cada tecla y la siguiente de su fila (misma mitad), todo punto del camino escribe una de las dos o una vecina.
            for (i in 1 until t.teclas.size) {
                val a = t.teclas[i - 1]
                val b = t.teclas[i]
                if (a.pieza == null || b.pieza == null || a.fila != b.fila || abs(a.cx - b.cx) > 130) continue
                for (paso in 0..20) assertNotNull("${d.marca} $p", t.tocada(a.cx + (b.cx - a.cx) * paso / 20f, a.cy + (b.cy - a.cy) * paso / 20f))
            }
        }
    }

    /** Revisión: con el toque en el hueco o en el borde, un temblor de 6 dp no saca el dedo (Espacio, Borrar e Intro lo cancelarían). */
    @Test fun unToqueEnElBordeAguantaElTemblorDelDedo() = cadaCaso(listOf(0)) { caso, _, t ->
        t.teclas.forEachIndexed { i, k ->
            for ((ex, ey) in k.esquinas()) for (parte in listOf(.98f, 1f, 1.1f)) {
                val (x, y) = t.apoyo(i, k.cx + (ex - k.cx) * parte, k.cy + (ey - k.cy) * parte)
                assertTrue("$caso $k $x,$y", x >= 6f && x <= k.ancho - 6f && y >= 6f && y <= k.alto - 6f)
            }
            // Un toque en el medio no se mueve.
            val (x, y) = t.apoyo(i, k.cx, k.cy)
            assertEquals(k.ancho / 2, x, .01f)
            assertEquals(k.alto / 2, y, .01f)
        }
    }

    @Test fun aLocalDeshaceElGiro() {
        val k = TeclaColocada(null, AccionTeclado.IA, 0, 100f, 50f, 40f, 20f, 30f)
        val esperadas = listOf(0f to 0f, 40f to 0f, 40f to 20f, 0f to 20f)
        k.esquinas().zip(esperadas).forEach { (real, esperada) ->
            val (x, y) = k.aLocal(real.first, real.second)
            assertEquals(esperada.first, x, .01f)
            assertEquals(esperada.second, y, .01f)
        }
        assertEquals(0f, k.distancia(100f, 50f), 0f)
    }

    @Test fun lejosDeTodoNoEscribe() {
        val t = hacer(DisenoTeclado.ABIERTO_I, 1280 to 800)
        assertNull(t.tocada(t.ancho / 2 + 70, t.alto / 2))
    }

    @Test fun estanTodasLasTeclasYElCentroEnSuOrden() {
        for (d in DisenoTeclado.entries) for (simbolos in listOf(false, true)) {
            val p = if (d.abierto) 673 to 841 else 412 to 915
            val piezas = hacer(d, p, simbolos = simbolos).teclas
            val signos = piezas.mapNotNull { (it.pieza as? PiezaDividida.Letra)?.texto }
            val pedidas = filas(simbolos = simbolos).let { if (simbolos) it else it.drop(1) }.flatten()
            assertEquals(d.marca, pedidas.sorted(), signos.sorted())
            assertEquals(1, piezas.count { it.pieza is PiezaDividida.Borrar })
            assertEquals(1, piezas.count { it.pieza is PiezaDividida.Intro })
            assertEquals(1, piezas.count { it.pieza is PiezaDividida.Simbolos })
            assertEquals(1, piezas.count { it.pieza is PiezaDividida.Globo })
            assertEquals(1, piezas.count { it.pieza is PiezaDividida.Coma })
            assertEquals(if (simbolos) 0 else 1, piezas.count { it.pieza is PiezaDividida.Mayuscula })
            assertEquals(if (d.abierto) 2 else 1, piezas.count { it.pieza is PiezaDividida.Espacio })
            // 1.5.0: los cuatro de siempre, en su orden, y «Hablar con la IA» justo encima del micrófono.
            val centro = listOf(AccionTeclado.IA, AccionTeclado.EMOJI, AccionTeclado.ESCUCHAR, AccionTeclado.HABLAR, AccionTeclado.DICTAR)
            assertEquals(d.marca, if (d.abierto) centro else emptyList<AccionTeclado>(), piezas.mapNotNull { it.herramienta })
        }
    }

    @Test fun hablarConLaIaSaleDelCentroSiNoCabeYNoCambiaAlEstirar() { // 1.5.0
        for (d in DisenoTeclado.entries.filter { it.abierto }) for (p in listOf(673 to 841, 932 to 704, 915 to 380, 780 to 360, 600 to 960)) {
            fun centro(crecer: Int) = hacer(d, p, crecer = crecer).teclas.filter { it.herramienta != null }
            val normal = centro(0)
            assertTrue("${d.marca} $p", normal.map { it.herramienta }.minus(AccionTeclado.HABLAR) == TecladoDividido.CENTRO)
            if (normal.size == 5) assertTrue("${d.marca} $p ${normal[0].ancho}", normal[0].ancho >= TecladoDividido.LADO_MINIMO_CON_HABLAR_DP - .1f)
            for (crecer in listOf(12, 60, 140)) assertEquals("${d.marca} $p", normal.size, centro(crecer).size)
        }
        assertEquals(4, hacer(DisenoTeclado.ABIERTO_K, 780 to 360).teclas.count { it.herramienta != null })
        // Si no está en el centro, está arriba; nunca en los dos ni en ninguno.
        for (centro in listOf(TecladoDividido.CENTRO, TecladoDividido.centro(300f)))
            assertEquals(AccionTeclado.HABLAR !in centro, GeometriaTeclado.herramientaArriba(AccionTeclado.HABLAR, true, centro))
        assertTrue(GeometriaTeclado.herramientaArriba(AccionTeclado.HABLAR, false, emptyList()))
    }

    @Test fun laFilaDeNumerosVieneApagadaYSeEnciende() {
        for (d in DisenoTeclado.entries) {
            val p = if (d.abierto) 673 to 841 else 412 to 915
            fun numeros(t: TamanoTeclas) = hacer(d, p, t).teclas.count { (it.pieza as? PiezaDividida.Letra)?.texto?.first()?.isDigit() == true }
            assertEquals(0, numeros(TamanoTeclas()))
            assertEquals(10, numeros(TamanoTeclas(disenoNumeros = true)))
        }
        val prefs = PreferenciasDePrueba()
        assertFalse(TamanoTeclas.leer(prefs).disenoNumeros)
        TamanoTeclas(disenoNumeros = true).guardar(prefs)
        assertTrue(TamanoTeclas.leer(prefs).disenoNumeros)
    }

    @Test fun alCrecerLasTeclasSonMasAltasYLaDeAbajoSigueAbajo() {
        for (d in DisenoTeclado.entries) {
            val p = if (d.abierto) 673 to 841 else 412 to 915
            val normal = hacer(d, p)
            val alto = hacer(d, p, crecer = 100)
            assertTrue("${d.marca} ${normal.alto} ${alto.alto}", alto.alto - normal.alto in 80f..125f)
            val letra = { t: TableroCalculado -> t.teclas.first { it.pieza is PiezaDividida.Letra }.alto }
            assertEquals(d.marca, letra(normal) + 25f, letra(alto), .6f)
            val aire = { t: TableroCalculado -> t.alto - t.teclas.filter { it.pieza != null }.maxOf { k -> k.esquinas().maxOf { it.second } } }
            assertEquals(d.marca, aire(normal), aire(alto), .1f)
        }
    }

    @Test fun noPasanDeLaMitadDeLaPantalla() = cadaCaso(listOf(0)) { caso, p, t ->
        assertTrue("$caso alto=${t.alto}", t.alto <= p.second * .5f + 1)
    }

    @Test fun conElLienzoSalenLasMedidasDelLienzo() {
        val a = hacer(DisenoTeclado.ABIERTO_A, 900 to 1000).teclas
        assertEquals(8f, a.first().grados, .01f)
        assertEquals(52f, a.first().alto, .01f)
        val arco = hacer(DisenoTeclado.ABIERTO_B, 900 to 1000).teclas.first { (it.pieza as? PiezaDividida.Letra)?.texto == "t" }
        assertTrue("${arco.grados}", arco.grados in 14f..18.5f)
        val uno = hacer(DisenoTeclado.CERRADO_1, 390 to 760).teclas.first()
        assertEquals(34.2f, uno.ancho, .1f)
        assertEquals(48f, uno.alto, .01f)
        assertTrue(hacer(DisenoTeclado.CERRADO_6, 390 to 760).teclas.filter { it.pieza is PiezaDividida.Letra }.all { abs(it.ancho - it.alto) < .1f })
        assertTrue(hacer(DisenoTeclado.ABIERTO_J, 673 to 841).teclas.filter { it.pieza is PiezaDividida.Letra }.all { abs(it.ancho - it.alto) < .1f })
    }

    // ---------- Cuál se usa ----------

    @Test fun quienYaTeniaUnEstiloLoConserva() {
        val prefs = PreferenciasDePrueba()
        assertEquals(EstiloTeclado.AUTOMATICO, EstiloPorPantalla.leer(prefs, true))
        EstiloTeclado.ERGONOMICO.guardar(prefs)
        assertEquals(EstiloTeclado.ERGONOMICO, EstiloPorPantalla.leer(prefs, true))
        assertEquals(EstiloTeclado.ERGONOMICO, EstiloPorPantalla.leer(prefs, false))
    }

    @Test fun abiertoYCerradoSeEscogenAparte() {
        val prefs = PreferenciasDePrueba()
        EstiloTeclado.LIMPIO.guardar(prefs)
        EstiloPorPantalla.guardar(prefs, true, DisenoTeclado.ABIERTO_K)
        assertEquals(DisenoTeclado.ABIERTO_K, EstiloPorPantalla.leer(prefs, true))
        assertEquals(EstiloTeclado.LIMPIO, EstiloPorPantalla.leer(prefs, false))
        EstiloPorPantalla.guardar(prefs, false, DisenoTeclado.CERRADO_2)
        assertEquals(DisenoTeclado.CERRADO_2, EstiloPorPantalla.leer(prefs, false))
        assertEquals(DisenoTeclado.ABIERTO_K, EstiloPorPantalla.leer(prefs, true))
        // Se puede volver a uno de los de antes, y lo de la 1.3.0 no se tocó.
        EstiloPorPantalla.guardar(prefs, true, EstiloTeclado.CLASICO)
        assertEquals(EstiloTeclado.CLASICO, EstiloPorPantalla.leer(prefs, true))
        assertEquals("LIMPIO", prefs.getString(EstiloTeclado.CLAVE, null))
    }

    @Test fun unValorRaroODeLaOtraListaNoSeUsa() {
        assertEquals(EstiloTeclado.LIMPIO, EstiloPorPantalla.de("CERRADO_1", true, EstiloTeclado.LIMPIO))
        assertEquals(EstiloTeclado.LIMPIO, EstiloPorPantalla.de("ABIERTO_Z", false, EstiloTeclado.LIMPIO))
        assertTrue(EstiloPorPantalla.esAbierta(600))
        assertFalse(EstiloPorPantalla.esAbierta(599))
    }

    @Test fun lasMarcasSonLasDelLienzo() {
        assertEquals(listOf("A", "B", "C", "D", "E", "F", "G", "H", "I", "J", "K", "M"), abiertos.map { it.marca })
        assertEquals((1..7).map(Int::toString), cerrados.map { it.marca })
        assertEquals(17, EstiloPorPantalla.opciones(true).size)
        assertEquals(10, EstiloPorPantalla.opciones(false).size)
    }

    @Test fun losColoresSeLeen() {
        for (d in DisenoTeclado.entries) {
            val p = d.paleta
            for (fondo in listOf(p.tecla, p.funcion)) assertTrue("${d.marca} ${contraste(p.texto, fondo)}", contraste(p.texto, fondo) >= 4.5)
            assertTrue("${d.marca} intro", contraste(p.sobreAcento, p.acento) >= 4.5)
            assertTrue("${d.marca} barra", contraste(p.texto, p.fondo) >= 4.5 && contraste(p.acento, p.fondo) >= 4.5)
        }
    }

    private fun contraste(a: Int, b: Int): Double {
        fun luz(c: Int) = listOf(16 to .2126, 8 to .7152, 0 to .0722).sumOf { (corre, peso) ->
            val v = (c ushr corre and 0xFF) / 255.0
            peso * if (v <= .03928) v / 12.92 else Math.pow((v + .055) / 1.055, 2.4)
        }
        val (x, y) = luz(a) to luz(b)
        return (maxOf(x, y) + .05) / (minOf(x, y) + .05)
    }

    /** Cuánto se mete un rectángulo girado en otro (0 o menos: no se tocan), por ejes separadores. */
    private fun penetracion(a: TeclaColocada, b: TeclaColocada): Float {
        var menor = Float.MAX_VALUE
        for (grados in listOf(a.grados, a.grados + 90, b.grados, b.grados + 90)) {
            val r = Math.toRadians(grados.toDouble())
            val pa = a.esquinas().map { (x, y) -> (x * Math.cos(r) + y * Math.sin(r)).toFloat() }
            val pb = b.esquinas().map { (x, y) -> (x * Math.cos(r) + y * Math.sin(r)).toFloat() }
            menor = minOf(menor, minOf(pa.max(), pb.max()) - maxOf(pa.min(), pb.min()))
        }
        return menor
    }
}
