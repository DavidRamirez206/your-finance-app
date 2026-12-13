package com.yourfinanceapp.rules.money

import com.yourfinanceapp.rules.RuleResult
import java.math.BigDecimal
import java.math.MathContext

/**
 * Evaluates what the user types in an amount field (FR-XCT-001, BR-XCT-001): numbers in the user's
 * number format, `+`, `−`/`-`, `×`/`*`, `÷`/`/` and parentheses, with the usual precedence.
 * The result is rounded half away from zero to two decimals (BR-XCT-003) and must lie within the
 * field's bounds; otherwise the field keeps its previous value.
 */
object AmountExpression {

    /** Bounds of the field; by default those of BR-TRX-001. */
    data class Bounds(val minMinor: Long = 1, val maxMinor: Long = Money.MAX_AMOUNT_MINOR)

    fun evaluate(
        text: String,
        format: NumberFormat,
        bounds: Bounds = Bounds(),
    ): RuleResult<Long> {
        val value = try {
            Parser(tokenize(text, format)).parseAll()
        } catch (e: ArithmeticException) {
            return RuleResult.rejected("BR-XCT-001", "division by zero")
        } catch (e: MalformedExpression) {
            return RuleResult.rejected("BR-XCT-001", "malformed expression: ${e.message}")
        }
        if (value.signum() < 0) return RuleResult.rejected("BR-XCT-001", "negative result")
        // A result larger than any amount never reaches the conversion to cents, which would overflow.
        if (value > Money.fromMinor(bounds.maxMinor)) return RuleResult.rejected("BR-XCT-001", "result above the maximum")
        val minor = Money.toMinor(value)
        return when {
            minor < bounds.minMinor -> RuleResult.rejected("BR-XCT-001", "result below the minimum")
            minor > bounds.maxMinor -> RuleResult.rejected("BR-XCT-001", "result above the maximum")
            else -> RuleResult.ok(minor)
        }
    }

    private class MalformedExpression(message: String) : Exception(message)

    private sealed interface Token {
        data class Number(val value: BigDecimal) : Token
        data class Operator(val symbol: Char) : Token
        data object Open : Token
        data object Close : Token
    }

    private fun tokenize(text: String, format: NumberFormat): List<Token> {
        val tokens = mutableListOf<Token>()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                c.isWhitespace() -> i++
                c.isDigit() || c == format.decimal -> {
                    val start = i
                    while (i < text.length && (text[i].isDigit() || text[i] == format.thousands || text[i] == format.decimal)) i++
                    val literal = text.substring(start, i)
                    val number = format.parse(literal) ?: throw MalformedExpression("bad number '$literal'")
                    if (number.scale() > Money.DECIMALS && literal.contains(format.decimal)) {
                        // More than two typed decimals is not an amount (BR-CUR-001).
                        throw MalformedExpression("more than two decimals in '$literal'")
                    }
                    tokens += Token.Number(number)
                }
                c == '+' -> { tokens += Token.Operator('+'); i++ }
                c == '-' || c == '−' -> { tokens += Token.Operator('-'); i++ }
                c == '*' || c == '×' || c == 'x' -> { tokens += Token.Operator('*'); i++ }
                c == '/' || c == '÷' -> { tokens += Token.Operator('/'); i++ }
                c == '(' -> { tokens += Token.Open; i++ }
                c == ')' -> { tokens += Token.Close; i++ }
                else -> throw MalformedExpression("unexpected '$c'")
            }
        }
        if (tokens.isEmpty()) throw MalformedExpression("empty")
        return tokens
    }

    /** Recursive descent: expression := term (('+'|'-') term)*, term := factor (('*'|'/') factor)*. */
    private class Parser(private val tokens: List<Token>) {
        private var position = 0
        private val context = MathContext.DECIMAL128

        fun parseAll(): BigDecimal {
            val value = expression()
            if (position != tokens.size) throw MalformedExpression("unexpected token at ${position + 1}")
            return value
        }

        private fun expression(): BigDecimal {
            var value = term()
            while (peekOperator('+') || peekOperator('-')) {
                val op = (tokens[position++] as Token.Operator).symbol
                val right = term()
                value = if (op == '+') value.add(right, context) else value.subtract(right, context)
            }
            return value
        }

        private fun term(): BigDecimal {
            var value = factor()
            while (peekOperator('*') || peekOperator('/')) {
                val op = (tokens[position++] as Token.Operator).symbol
                val right = factor()
                value = if (op == '*') value.multiply(right, context) else value.divide(right, context)
            }
            return value
        }

        private fun factor(): BigDecimal {
            val token = tokens.getOrNull(position++) ?: throw MalformedExpression("missing operand")
            return when (token) {
                is Token.Number -> token.value
                Token.Open -> {
                    val inner = expression()
                    if (tokens.getOrNull(position++) != Token.Close) throw MalformedExpression("unbalanced parentheses")
                    inner
                }
                Token.Close, is Token.Operator -> throw MalformedExpression("missing operand")
            }
        }

        private fun peekOperator(symbol: Char): Boolean =
            (tokens.getOrNull(position) as? Token.Operator)?.symbol == symbol
    }
}
