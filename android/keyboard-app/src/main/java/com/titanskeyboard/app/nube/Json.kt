package com.titanskeyboard.app.nube

/**
 * JSON mínimo y propio (v0.2.5), para no depender de org.json, que en las pruebas sin teléfono no
 * funciona. Solo lo necesario: escribir el pedido y leer la respuesta del modelo.
 */
internal object Json {
    fun texto(valor: String): String = buildString(valor.length + 2) {
        append('"')
        for (c in valor) {
            when (c) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                else -> if (c < ' ' || c == ' ' || c == ' ') append("\\u%04x".format(c.code)) else append(c)
            }
        }
        append('"')
    }

    /** Lee un documento JSON: Map, List, String, Double, Boolean o null. Lanza si está mal formado. */
    fun leer(entrada: String): Any? {
        val lector = Lector(entrada)
        val valor = lector.valor(0)
        lector.espacios()
        require(lector.pos == entrada.length) { "JSON con sobrante" }
        return valor
    }

    /** 1.5.0 · El valor de [campo] del objeto de afuera, tal como vino (letra por letra), para devolverlo sin tocarlo. */
    fun crudo(entrada: String, campo: String): String? = try { Lector(entrada).crudo(campo) } catch (_: RuntimeException) { null }

    private class Lector(val s: String) {
        var pos = 0

        fun espacios() {
            while (pos < s.length && s[pos] in " \t\r\n") pos++
        }

        fun valor(nivel: Int): Any? {
            require(nivel < 64) { "JSON demasiado anidado" }
            espacios()
            require(pos < s.length) { "JSON incompleto" }
            return when (val c = s[pos]) {
                '{' -> objeto(nivel)
                '[' -> lista(nivel)
                '"' -> cadena()
                't' -> palabra("true", true)
                'f' -> palabra("false", false)
                'n' -> palabra("null", null)
                else -> if (c == '-' || c.isDigit()) numero() else throw IllegalArgumentException("JSON no válido")
            }
        }

        fun crudo(campo: String): String? {
            espacios()
            require(s[pos++] == '{') { "JSON no válido" }
            while (true) {
                espacios()
                if (s[pos] != '"') return null
                val clave = cadena()
                espacios()
                require(s[pos++] == ':') { "JSON no válido" }
                espacios()
                val inicio = pos
                valor(1)
                if (clave == campo) return s.substring(inicio, pos)
                espacios()
                if (s[pos++] != ',') return null
            }
        }

        private fun palabra(p: String, valor: Any?): Any? {
            require(s.startsWith(p, pos)) { "JSON no válido" }
            pos += p.length
            return valor
        }

        private fun numero(): Double {
            val inicio = pos
            while (pos < s.length && (s[pos].isDigit() || s[pos] in "+-.eE")) pos++
            return s.substring(inicio, pos).toDouble()
        }

        private fun objeto(nivel: Int): Map<String, Any?> {
            pos++
            val mapa = LinkedHashMap<String, Any?>()
            espacios()
            if (pos < s.length && s[pos] == '}') { pos++; return mapa }
            while (true) {
                espacios()
                require(pos < s.length && s[pos] == '"') { "JSON no válido" }
                val clave = cadena()
                espacios()
                require(pos < s.length && s[pos] == ':') { "JSON no válido" }
                pos++
                mapa[clave] = valor(nivel + 1)
                espacios()
                require(pos < s.length) { "JSON incompleto" }
                when (s[pos++]) {
                    ',' -> continue
                    '}' -> return mapa
                    else -> throw IllegalArgumentException("JSON no válido")
                }
            }
        }

        private fun lista(nivel: Int): List<Any?> {
            pos++
            val lista = ArrayList<Any?>()
            espacios()
            if (pos < s.length && s[pos] == ']') { pos++; return lista }
            while (true) {
                lista.add(valor(nivel + 1))
                espacios()
                require(pos < s.length) { "JSON incompleto" }
                when (s[pos++]) {
                    ',' -> continue
                    ']' -> return lista
                    else -> throw IllegalArgumentException("JSON no válido")
                }
            }
        }

        private fun cadena(): String {
            pos++
            val sb = StringBuilder()
            while (true) {
                require(pos < s.length) { "JSON incompleto" }
                val c = s[pos++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        require(pos < s.length) { "JSON incompleto" }
                        when (val e = s[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                require(pos + 4 <= s.length) { "JSON incompleto" }
                                sb.append(s.substring(pos, pos + 4).toInt(16).toChar())
                                pos += 4
                            }
                            else -> throw IllegalArgumentException("Escape no válido: $e")
                        }
                    }
                    else -> sb.append(c)
                }
            }
        }
    }
}
