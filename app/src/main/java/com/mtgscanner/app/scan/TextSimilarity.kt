package com.mtgscanner.app.scan

/** Lower-case letters and spaces only, so OCR noise like punctuation doesn't count as a difference. */
fun normaliseName(s: String): String =
    s.lowercase().filter { it.isLetter() || it == ' ' }.replace(Regex("\\s+"), " ").trim()

/** 1.0 = identical, 0.0 = nothing in common (edit distance based). */
fun similarity(a: String, b: String): Double {
    if (a.isEmpty() && b.isEmpty()) return 1.0
    return 1.0 - levenshtein(a, b).toDouble() / maxOf(a.length, b.length)
}

private fun levenshtein(a: String, b: String): Int {
    var prev = IntArray(b.length + 1) { it }
    for (i in 1..a.length) {
        val cur = IntArray(b.length + 1)
        cur[0] = i
        for (j in 1..b.length) {
            val cost = if (a[i - 1] == b[j - 1]) 0 else 1
            cur[j] = minOf(cur[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost)
        }
        prev = cur
    }
    return prev[b.length]
}
