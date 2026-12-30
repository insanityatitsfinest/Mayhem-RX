package com.rflab.radio.rec

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/** Compact JSON, keys in the order they are given. Enough for the side files and the track. */
internal fun json(v: Any?): String = StringBuilder().also { put(it, v) }.toString()

private fun put(s: StringBuilder, v: Any?) {
    when (v) {
        null -> s.append("null")
        is String -> {
            s.append('"')
            for (c in v) when {
                c == '"' || c == '\\' -> s.append('\\').append(c)
                c < ' ' || c > '~' -> s.append("\\u").append(c.code.toString(16).padStart(4, '0'))
                else -> s.append(c)
            }
            s.append('"')
        }
        is Map<*, *> -> {
            s.append('{')
            v.entries.forEachIndexed { i, e -> if (i > 0) s.append(','); put(s, e.key.toString()); s.append(':'); put(s, e.value) }
            s.append('}')
        }
        is List<*> -> {
            s.append('[')
            v.forEachIndexed { i, e -> if (i > 0) s.append(','); put(s, e) }
            s.append(']')
        }
        else -> s.append(v.toString())
    }
}

/** Up to four decimals and no trailing zeros, rounded as Python's f"{x:.4f}" does it. */
internal fun short4(x: Double): String {
    val t = BigDecimal(x).setScale(4, RoundingMode.HALF_EVEN).toPlainString()
    return t.trimEnd('0').trimEnd('.')
}

/** Python's f"{rate:g}" for a sample rate. */
internal fun rateG(rate: Int): String {
    if (rate < 1_000_000) return rate.toString()
    val b = BigDecimal(rate).round(MathContext(6, RoundingMode.HALF_EVEN))
    val e = b.precision() - b.scale() - 1
    return b.movePointLeft(e).stripTrailingZeros().toPlainString() + "e+" + e.toString().padStart(2, '0')
}
