package com.example.videomerge

data class Cue(val startMs: Long, val endMs: Long, val text: String)

object Srt {
    private val timeRe = Regex(
        "(\\d+):(\\d{2}):(\\d{2})[,.](\\d{1,3})\\s*-->\\s*(\\d+):(\\d{2}):(\\d{2})[,.](\\d{1,3})"
    )

    private fun ms(h: String, m: String, s: String, f: String): Long {
        val frac = f.padEnd(3, '0').take(3).toLong()
        return ((h.toLong() * 60 + m.toLong()) * 60 + s.toLong()) * 1000 + frac
    }

    fun parse(raw: String): List<Cue> {
        val text = raw.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
        val out = mutableListOf<Cue>()
        for (block in text.split(Regex("\n\\s*\n"))) {
            val lines = block.trim().split("\n")
            val ti = lines.indexOfFirst { it.contains("-->") }
            if (ti < 0) continue
            val m = timeRe.find(lines[ti]) ?: continue
            val g = m.groupValues
            val body = lines.drop(ti + 1).joinToString("\n")
                .replace(Regex("<[^>]+>"), "")
                .replace(Regex("\\{[^}]*\\}"), "")
                .trim()
            if (body.isEmpty()) continue
            out += Cue(ms(g[1], g[2], g[3], g[4]), ms(g[5], g[6], g[7], g[8]), body)
        }
        return out.sortedBy { it.startMs }
    }
}
