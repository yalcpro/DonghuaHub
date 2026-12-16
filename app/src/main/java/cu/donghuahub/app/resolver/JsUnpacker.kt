package cu.donghuahub.app.resolver

/** Desempaqueta JS ofuscado con el empaquetador clásico `eval(function(p,a,c,k,e,d){...})`. */
object JsUnpacker {
    private val argsRe = Regex(
        """\}\('(.*)',\s*(\d+|\[\]),\s*(\d+),\s*'(.*?)'\.split\('\|'\)""",
        RegexOption.DOT_MATCHES_ALL,
    )

    private fun baseN(c: Int, radix: Int): String {
        val head = if (c < radix) "" else baseN(c / radix, radix)
        val r = c % radix
        return head + if (r > 35) (r + 29).toChar().toString() else r.toString(36)
    }

    fun unpackAll(src: String): String {
        if (!src.contains("eval(function(p,a,c,k,e,")) return ""
        val out = StringBuilder()
        for (m in argsRe.findAll(src)) {
            try {
                val payload = m.groupValues[1].replace("\\'", "'").replace("\\\\", "\\")
                val radix = m.groupValues[2].toIntOrNull() ?: 62
                val count = m.groupValues[3].toInt()
                val symtab = m.groupValues[4].split('|')
                val map = HashMap<String, String>(count * 2)
                for (c in 0 until count) {
                    val key = baseN(c, radix)
                    map[key] = symtab.getOrNull(c)?.takeIf { it.isNotEmpty() } ?: key
                }
                out.append(payload.replace(Regex("\\b\\w+\\b")) { map[it.value] ?: it.value }).append('\n')
            } catch (e: Exception) {
                // ignora bloques que no se puedan desempaquetar
            }
        }
        return out.toString()
    }
}
