package com.raj.aimoviestudio

internal object SrtUtils {
    fun validate(content: String): String? {
        val blocks = content.trim().replace("\r\n", "\n").split(Regex("\n\\s*\n"))
            .filter { it.isNotBlank() }
        if (blocks.isEmpty()) return "No subtitle cues found."
        val timestamp = Regex("""^(\d{2}):(\d{2}):(\d{2}),(\d{3}) --> (\d{2}):(\d{2}):(\d{2}),(\d{3})$""")
        var previousEnd = -1L
        for ((index, block) in blocks.withIndex()) {
            val lines = block.lines()
            if (lines.size < 3 || lines[0].trim() != (index + 1).toString()) {
                return "Cue " + (index + 1) + ": expected sequential cue number, timestamp, and subtitle text."
            }
            val match = timestamp.matchEntire(lines[1].trim())
                ?: return "Cue " + (index + 1) + ": invalid timestamp format."
            val values = match.groupValues.drop(1).map { it.toLong() }
            if (values[1] > 59L || values[2] > 59L || values[5] > 59L || values[6] > 59L) {
                return "Cue " + (index + 1) + ": minutes and seconds must be between 00 and 59."
            }
            val start = ((values[0] * 60 + values[1]) * 60 + values[2]) * 1000 + values[3]
            val end = ((values[4] * 60 + values[5]) * 60 + values[6]) * 1000 + values[7]
            if (end <= start) return "Cue " + (index + 1) + ": end must be after start."
            if (start < previousEnd) return "Cue " + (index + 1) + ": cues overlap or are out of order."
            if (lines.drop(2).joinToString("").isBlank()) return "Cue " + (index + 1) + ": subtitle text is empty."
            previousEnd = end
        }
        return null
    }

    fun makeSrt(script: String): String {
        val lines = script.lines().map { it.trim() }.filter { it.isNotBlank() }
        var seconds = 0
        return lines.mapIndexed { index, line ->
            val start = seconds
            seconds += (line.length / 12).coerceIn(3, 8)
            "${index + 1}\n${srtTime(start)} --> ${srtTime(seconds)}\n$line\n"
        }.joinToString("\n")
    }

    private fun srtTime(totalSeconds: Int): String {
        val h = totalSeconds / 3600
        val m = (totalSeconds % 3600) / 60
        val sec = totalSeconds % 60
        return "%02d:%02d:%02d,000".format(h, m, sec)
    }
}
