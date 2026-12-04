package pe.edu.esan.sportpro.data.model

// US-015 · JSON mínimo en Kotlin puro (sin Android ni librerías nuevas), para que la entrada al modelo y la lectura
// de su respuesta se puedan probar con JUnit (org.json de Android no funciona en las pruebas unitarias).
// Objetos -> Map<String, Any?>, listas -> List<Any?>, números -> Double, true/false -> Boolean, null -> null.
internal object SummaryJson {

    // ---------------------------------------------------------------- Escribir

    fun write(value: Any?): String = StringBuilder().also { append(it, value) }.toString()

    private fun append(out: StringBuilder, value: Any?) {
        when (value) {
            null -> out.append("null")
            is String -> appendString(out, value)
            is Boolean -> out.append(value)
            is Int, is Long -> out.append(value)
            is Number -> out.append(value.toDouble())
            is Map<*, *> -> {
                out.append('{')
                value.entries.forEachIndexed { i, (k, v) ->
                    if (i > 0) out.append(',')
                    appendString(out, k.toString())
                    out.append(':')
                    append(out, v)
                }
                out.append('}')
            }
            is List<*> -> {
                out.append('[')
                value.forEachIndexed { i, v ->
                    if (i > 0) out.append(',')
                    append(out, v)
                }
                out.append(']')
            }
            else -> appendString(out, value.toString())
        }
    }

    private fun appendString(out: StringBuilder, s: String) {
        out.append('"')
        s.forEach { c ->
            when (c) {
                '"' -> out.append("\\\"")
                '\\' -> out.append("\\\\")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                else -> if (c < ' ') out.append("\\u%04x".format(c.code)) else out.append(c)
            }
        }
        out.append('"')
    }

    // ---------------------------------------------------------------- Leer

    // Falla si el texto no es JSON válido (o sobra texto al final)
    fun parse(text: String): Result<Any?> = try {
        val p = Parser(text)
        val value = p.readValue()
        p.skipSpaces()
        if (p.pos != text.length) Result.failure(IllegalArgumentException("sobra texto"))
        else Result.success(value)
    } catch (e: Exception) {
        Result.failure(e)
    }

    private class Parser(val s: String) {
        var pos = 0

        fun skipSpaces() {
            while (pos < s.length && s[pos].isWhitespace()) pos++
        }

        fun readValue(): Any? {
            skipSpaces()
            if (pos >= s.length) throw IllegalArgumentException("fin inesperado")
            return when (val c = s[pos]) {
                '{' -> readObject()
                '[' -> readArray()
                '"' -> readString()
                't' -> readWord("true", true)
                'f' -> readWord("false", false)
                'n' -> readWord("null", null)
                else -> if (c == '-' || c.isDigit()) readNumber() else throw IllegalArgumentException("carácter $c")
            }
        }

        private fun readWord(word: String, value: Any?): Any? {
            if (!s.startsWith(word, pos)) throw IllegalArgumentException("se esperaba $word")
            pos += word.length
            return value
        }

        private fun readNumber(): Double {
            val start = pos
            if (s[pos] == '-') pos++
            while (pos < s.length && (s[pos].isDigit() || s[pos] in ".eE+-")) pos++
            return s.substring(start, pos).toDouble()
        }

        private fun readString(): String {
            pos++ // comilla de apertura
            val out = StringBuilder()
            while (true) {
                if (pos >= s.length) throw IllegalArgumentException("texto sin cerrar")
                val c = s[pos++]
                when (c) {
                    '"' -> return out.toString()
                    '\\' -> {
                        val e = s[pos++]
                        when (e) {
                            '"', '\\', '/' -> out.append(e)
                            'n' -> out.append('\n')
                            'r' -> out.append('\r')
                            't' -> out.append('\t')
                            'b' -> out.append('\b')
                            'f' -> out.append('\u000C')
                            'u' -> {
                                out.append(s.substring(pos, pos + 4).toInt(16).toChar())
                                pos += 4
                            }
                            else -> throw IllegalArgumentException("escape \\$e")
                        }
                    }
                    else -> out.append(c)
                }
            }
        }

        private fun readArray(): List<Any?> {
            pos++
            val list = mutableListOf<Any?>()
            skipSpaces()
            if (s[pos] == ']') { pos++; return list }
            while (true) {
                list.add(readValue())
                skipSpaces()
                when (s[pos++]) {
                    ',' -> continue
                    ']' -> return list
                    else -> throw IllegalArgumentException("se esperaba , o ]")
                }
            }
        }

        private fun readObject(): Map<String, Any?> {
            pos++
            val map = linkedMapOf<String, Any?>()
            skipSpaces()
            if (s[pos] == '}') { pos++; return map }
            while (true) {
                skipSpaces()
                if (s[pos] != '"') throw IllegalArgumentException("se esperaba un nombre")
                val key = readString()
                skipSpaces()
                if (s[pos++] != ':') throw IllegalArgumentException("se esperaba :")
                map[key] = readValue()
                skipSpaces()
                when (s[pos++]) {
                    ',' -> continue
                    '}' -> return map
                    else -> throw IllegalArgumentException("se esperaba , o }")
                }
            }
        }
    }
}
