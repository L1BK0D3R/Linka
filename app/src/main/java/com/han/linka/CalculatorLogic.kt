package com.han.linka

import kotlin.math.PI
import kotlin.math.E
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Pure calculator rules (v2.35): full calculator panel like
 * WMKeyboard's, beyond the suggestion-strip chip. Expression
 * evaluator: + − × ÷, % (percent), ^ power, √ square root,
 * parentheses, π/e, unary minus. Myanmar digits accepted.
 * Returns null for incomplete/invalid expressions (live preview
 * just stays blank while typing).
 */
object CalculatorLogic {

    fun normalizeDigits(expr: String): String {
        val sb = StringBuilder()
        for (c in expr) {
            sb.append(when (c) {
                in '၀'..'၉' -> '0' + (c - '၀')
                '×', 'x', 'X' -> '*'
                '÷' -> '/'
                '−', '–' -> '-'
                'π' -> 'π'
                else -> c
            })
        }
        return sb.toString()
    }

    fun evaluate(raw: String): Double? {
        val expr = normalizeDigits(raw).replace(" ", "")
        if (expr.isEmpty()) return null
        val parser = Parser(expr)
        val value = parser.parseExpression() ?: return null
        if (!parser.atEnd()) return null
        if (value.isNaN() || value.isInfinite()) return null
        return value
    }

    /** Display format: trim trailing zeros, group thousands. */
    fun format(value: Double): String {
        if (value == 0.0) return "0"
        val rounded = Math.round(value * 1e10) / 1e10
        val text = if (rounded == Math.floor(rounded) &&
            Math.abs(rounded) < 1e15) {
            rounded.toLong().toString()
        } else {
            String.format(java.util.Locale.US, "%.10f", rounded)
                .trimEnd('0').trimEnd('.')
        }
        val parts = text.split(".")
        val intPart = parts[0]
        val sign = if (intPart.startsWith("-")) "-" else ""
        val digits = intPart.removePrefix("-")
        val grouped = digits.reversed().chunked(3)
            .joinToString(",").reversed()
        return sign + grouped +
            if (parts.size > 1) "." + parts[1] else ""
    }

    fun preview(expr: String): String =
        evaluate(expr)?.let { format(it) } ?: ""

    /** History chip entry, e.g. "2+3 = 5". */
    fun historyEntry(expr: String, result: String): String =
        "$expr = $result"

    /**
     * Label for a history chip. Entries written before v2.59 could
     * contain a State object's toString ("com.han.linka.panels.
     * CalculatorPanel$State@….expr = 5") from a string-template
     * bug; the expression is lost in those, so show just the result.
     */
    fun historyLabel(entry: String): String =
        if (".expr = " in entry) {
            "= " + entry.substringAfterLast("= ").trim()
        } else entry

    /** Append a key token, keeping the expression sane. */
    fun appendKey(expr: String, key: String): String {
        if (expr.length > 80) return expr
        return when (key) {
            "C" -> ""
            "⌫" -> expr.dropLast(1)
            "+/-" -> negate(expr)
            "√" -> if (expr.isEmpty() || expr.last() in "+-×÷(^") {
                expr + "√("
            } else expr + "×√("
            "x²" -> if (expr.isEmpty()) expr else expr + "^2"
            "%" -> if (expr.isEmpty() || expr.last() in "+-×÷(^%") {
                expr
            } else expr + "%"
            "π" -> if (expr.isEmpty() || expr.last() in "+-×÷(^") {
                expr + "π"
            } else expr + "×π"
            "." -> {
                val lastNumber = expr.takeLastWhile {
                    it.isDigit() || it == '.' || it in '၀'..'၉'
                }
                if (lastNumber.contains('.')) expr else expr + "."
            }
            "+", "-", "×", "÷", "^" -> {
                if (expr.isEmpty()) {
                    if (key == "-") "-" else expr
                } else if (expr.last().toString() in
                    listOf("+", "-", "×", "÷", "^", "(")) {
                    // Replace trailing operator (but keep "(-").
                    if (expr.last() == '(' && key != "-") expr
                    else expr.dropLast(1) + key
                } else expr + key
            }
            "(" -> if (expr.isEmpty() || expr.last() in "+-×÷(^") {
                expr + "("
            } else expr + "×("
            ")" -> {
                val open = expr.count { it == '(' }
                val close = expr.count { it == ')' }
                if (open > close && expr.isNotEmpty() &&
                    expr.last() !in "+-×÷(^") expr + ")" else expr
            }
            else -> expr + key // digits
        }
    }

    private fun negate(expr: String): String {
        if (expr.isEmpty()) return "-"
        if (expr.startsWith("-(") && expr.endsWith(")")) {
            return expr.substring(2, expr.length - 1)
        }
        val value = evaluate(expr)
        return if (value != null && expr.none { it in "+×÷^(" }) {
            format(-value).replace(",", "")
        } else "-($expr)"
    }

    private class Parser(private val s: String) {
        private var i = 0
        fun atEnd(): Boolean = i >= s.length
        private fun peek(): Char? = s.getOrNull(i)

        fun parseExpression(): Double? {
            var value = parseTerm() ?: return null
            while (true) {
                when (peek()) {
                    '+' -> { i++; val r = parseTerm() ?: return null; value += r }
                    '-' -> { i++; val r = parseTerm() ?: return null; value -= r }
                    else -> return value
                }
            }
        }

        private fun parseTerm(): Double? {
            var value = parseFactor() ?: return null
            while (true) {
                when (peek()) {
                    '*' -> { i++; val r = parseFactor() ?: return null; value *= r }
                    '/' -> {
                        i++; val r = parseFactor() ?: return null
                        if (r == 0.0) return null
                        value /= r
                    }
                    else -> return value
                }
            }
        }

        private fun parseFactor(): Double? {
            var value = parseUnary() ?: return null
            while (peek() == '^') {
                i++
                val exp = parseUnary() ?: return null
                value = value.pow(exp)
            }
            return value
        }

        private fun parseUnary(): Double? {
            return when (peek()) {
                '-' -> { i++; parseUnary()?.let { -it } }
                '+' -> { i++; parseUnary() }
                '√' -> {
                    i++
                    val v = parseUnary() ?: return null
                    if (v < 0) null else sqrt(v)
                }
                else -> parsePostfix()
            }
        }

        private fun parsePostfix(): Double? {
            var value = parseAtom() ?: return null
            while (peek() == '%') {
                i++
                value /= 100.0
            }
            return value
        }

        private fun parseAtom(): Double? {
            return when (val c = peek()) {
                '(' -> {
                    i++
                    val v = parseExpression() ?: return null
                    if (peek() != ')') return null
                    i++
                    v
                }
                'π' -> { i++; PI }
                'e' -> { i++; E }
                else -> {
                    if (c == null || !(c.isDigit() || c == '.')) return null
                    val start = i
                    var dots = 0
                    while (i < s.length &&
                        (s[i].isDigit() || s[i] == '.')) {
                        if (s[i] == '.') dots++
                        i++
                    }
                    if (dots > 1) return null
                    s.substring(start, i).toDoubleOrNull()
                }
            }
        }
    }
}
