package io.github.ninock.pocketlauncher.core.search

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * The value of an arithmetic expression typed into search, and how to show it: [decimalComma] when the user wrote
 * decimals with a comma (as in Greek and French), so the result is shown the same way.
 */
data class Calculation(val value: Double, val decimalComma: Boolean) {
    /** The result for the search row: up to 12 significant digits, without trailing zeros. */
    fun formatted(): String {
        val rounded = BigDecimal(value).round(MathContext(SIGNIFICANT_DIGITS, RoundingMode.HALF_EVEN)).stripTrailingZeros()
        val magnitude = rounded.precision() - rounded.scale() - 1
        val text = if (rounded.signum() == 0) "0" else if (magnitude in -6..14) rounded.toPlainString() else rounded.toString()
        return if (decimalComma) text.replace('.', ',') else text
    }
}

/**
 * [text] evaluated as arithmetic, or null when it isn't an expression with at least one operator (a bare number shows
 * no result row), or when its value isn't a finite number (division by zero, say).
 *
 * Supported: decimals with a point or a comma; `+`, `-` (or `−`), `*` (or `×`, `·`, `x`), `/` (or `÷`), `^` (right
 * associative, binding tighter than a leading minus, so -2^2 is -4), parentheses, and `%`. A percentage added to or
 * taken from something is a share of it, as on a calculator: 200 + 10% is 220; anywhere else 10% is 0.1. Spaces are
 * ignored; there are no thousands separators.
 *
 * It is bounded, since anything can be pasted into search: more than [MAX_TOKENS] tokens, or more than [MAX_NESTING]
 * levels of parentheses, signs and powers inside one another, isn't taken as an expression.
 */
fun calculate(text: String): Calculation? {
    val tokens = tokenize(text) ?: return null
    if (tokens.none { it is Token.Op && it.binary || it == Token.Percent }) return null
    val parser = Parser(tokens)
    val value = try {
        parser.expression().value.also { if (!parser.atEnd()) return null }
    } catch (_: ParseError) {
        return null
    }
    if (!value.isFinite()) return null
    val comma = tokens.any { it is Token.Number && it.comma }
    return Calculation(if (value == 0.0) 0.0 else value, comma)
}

private sealed interface Token {
    data class Number(val value: Double, val comma: Boolean) : Token

    /** [symbol] is one of + - * / ^; [binary] is set once the tokenizer knows it stands between two operands. */
    data class Op(val symbol: Char, val binary: Boolean) : Token

    data object Open : Token

    data object Close : Token

    data object Percent : Token
}

private fun tokenize(text: String): List<Token>? {
    val out = ArrayList<Token>()
    var i = 0
    // Too long to be a sum someone typed: stop before building it.
    fun full() = out.size > MAX_TOKENS
    // Whether the token before could end an operand (a number, a closing parenthesis, a percent sign).
    fun afterOperand() = out.lastOrNull().let { it is Token.Number || it == Token.Close || it == Token.Percent }
    while (i < text.length) {
        val c = text[i]
        when {
            c.isWhitespace() -> i++
            c.isDigit() || ((c == '.' || c == ',') && i + 1 < text.length && text[i + 1].isDigit()) -> {
                val start = i
                var separator: Char? = null
                while (i < text.length && (text[i].isDigit() || text[i] == '.' || text[i] == ',')) {
                    if (!text[i].isDigit()) {
                        if (separator != null) return null
                        separator = text[i]
                    }
                    i++
                }
                val number = text.substring(start, i)
                if (number.last() == '.' || number.last() == ',') return null
                val value = number.replace(',', '.').toDoubleOrNull() ?: return null
                out += Token.Number(value, separator == ',')
                if (full()) return null
            }
            else -> {
                val symbol = when (c) {
                    '+' -> '+'
                    '-', '−' -> '-'
                    '*', '×', '·', 'x', 'X' -> '*'
                    '/', '÷' -> '/'
                    '^' -> '^'
                    else -> null
                }
                when {
                    symbol != null -> {
                        // x and X stand for "times" only between operands, never as a sign.
                        if (symbol == '*' && (c == 'x' || c == 'X') && !afterOperand()) return null
                        out += Token.Op(symbol, binary = afterOperand())
                    }
                    c == '(' -> out += Token.Open
                    c == ')' -> out += Token.Close
                    c == '%' -> out += Token.Percent
                    else -> return null
                }
                if (full()) return null
                i++
            }
        }
    }
    return out
}

private class ParseError : Exception()

/** A value, and whether it was written as a bare percentage ("10%"), for the share rule of + and -. */
private class Value(val value: Double, val percentage: Boolean = false)

private class Parser(private val tokens: List<Token>) {
    private var at = 0

    // How many unary() calls are running, one inside another: one per level of parentheses, signs and powers.
    private var depth = 0

    fun atEnd() = at == tokens.size

    private fun peek(): Token? = tokens.getOrNull(at)

    private fun next(): Token = tokens.getOrNull(at++) ?: throw ParseError()

    fun expression(): Value {
        var left = term().value
        while (true) {
            val op = peek() as? Token.Op ?: break
            if (op.symbol != '+' && op.symbol != '-') break
            at++
            val right = term()
            val amount = if (right.percentage) left * right.value else right.value
            left = if (op.symbol == '+') left + amount else left - amount
        }
        return Value(left)
    }

    private fun term(): Value {
        var left = unary()
        while (true) {
            val op = peek() as? Token.Op ?: break
            if (op.symbol != '*' && op.symbol != '/') break
            at++
            val right = unary().value
            if (op.symbol == '/' && right == 0.0) throw ParseError()
            left = Value(if (op.symbol == '*') left.value * right else left.value / right)
        }
        return left
    }

    private fun unary(): Value {
        // The outermost level, plus at most MAX_NESTING inside it.
        if (depth > MAX_NESTING) throw ParseError()
        depth++
        try {
            val op = peek() as? Token.Op
            if (op != null && (op.symbol == '-' || op.symbol == '+')) {
                at++
                val inner = unary()
                return Value(if (op.symbol == '-') -inner.value else inner.value)
            }
            return power()
        } finally {
            depth--
        }
    }

    private fun power(): Value {
        val base = postfix()
        val op = peek() as? Token.Op
        if (op != null && op.symbol == '^') {
            at++
            return Value(Math.pow(base.value, unary().value))
        }
        return base
    }

    private fun postfix(): Value {
        val value = primary()
        if (peek() == Token.Percent) {
            at++
            return Value(value / 100.0, percentage = true)
        }
        return Value(value)
    }

    private fun primary(): Double = when (val token = next()) {
        is Token.Number -> token.value
        Token.Open -> expression().value.also { if (next() != Token.Close) throw ParseError() }
        else -> throw ParseError()
    }
}

private const val SIGNIFICANT_DIGITS = 12

/** The most tokens (numbers, operators, parentheses) an expression may have. */
const val MAX_TOKENS = 256

/** The most levels of parentheses, signs and powers an expression may nest. */
const val MAX_NESTING = 64
