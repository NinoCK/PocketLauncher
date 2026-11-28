package io.github.ninock.pocketlauncher.core.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CalculatorTest {
    private fun value(text: String): Double? = calculate(text)?.value

    private fun shown(text: String): String? = calculate(text)?.formatted()

    @Test fun theFourOperations_withPrecedence_andParentheses() {
        assertEquals(7.0, value("1+2*3"))
        assertEquals(9.0, value("(1+2)*3"))
        assertEquals(2.5, value("5/2"))
        assertEquals(-1.0, value("2 - 3"))
        assertEquals(1.0, value("10-3-6"))
        assertEquals(2.0, value("8/2/2"))
        assertEquals(20.0, value("((2+3))*(4)"))
    }

    @Test fun theOtherSymbols_phonesType() {
        assertEquals(6.0, value("2×3"))
        assertEquals(6.0, value("2x3"))
        assertEquals(6.0, value("2·3"))
        assertEquals(4.0, value("8÷2"))
        assertEquals(1.0, value("3−2"))
    }

    @Test fun powers_areRightAssociative_andBindTighterThanASign() {
        assertEquals(512.0, value("2^3^2"))
        assertEquals(-4.0, value("-2^2"))
        assertEquals(4.0, value("(-2)^2"))
        assertEquals(0.5, value("2^-1"))
    }

    @Test fun signs() {
        assertEquals(5.0, value("3--2"))
        assertEquals(-6.0, value("-2*3"))
        assertEquals(1.0, value("+3-2"))
    }

    @Test fun percentages_areSharesWhenAddedOrTaken_elseHundredths() {
        assertEquals(220.0, value("200+10%"))
        assertEquals(180.0, value("200-10%"))
        assertEquals(20.0, value("200*10%"))
        assertEquals(0.5, value("50%"))
        assertEquals(15.0, value("50% * 30"))
    }

    @Test fun decimals_withAPointOrAComma_shownTheSameWay() {
        assertEquals(3.5, value("1.5+2"))
        assertEquals(3.5, value("1,5+2"))
        assertEquals("3,5", shown("1,5+2"))
        assertEquals("3.5", shown("1.5+2"))
        assertEquals(0.75, value(".5+.25"))
        assertNull("two separators in one number", calculate("1.000,5+1"))
    }

    @Test fun results_areRoundedToTwelveDigits_withoutTrailingZeros() {
        assertEquals("0.3", shown("0.1+0.2"))
        assertEquals("0.333333333333", shown("1/3"))
        assertEquals("4", shown("2+2"))
        assertEquals("0", shown("2-2"))
        assertEquals("-0.5", shown("1-1.5"))
        assertEquals("1E+20", shown("10^20"))
        assertEquals("123456789012", shown("123456789012*1"))
    }

    @Test fun notArithmetic_givesNoResult() {
        assertNull("a bare number", calculate("42"))
        assertNull("a signed number", calculate("-5"))
        assertNull("a number in parentheses", calculate("(5)"))
        assertNull("words", calculate("maps"))
        assertNull("a word with a letter x", calculate("xbox"))
        assertNull("x as a sign", calculate("x2"))
        assertNull("unfinished", calculate("2+"))
        assertNull("unfinished decimal", calculate("1.+2"))
        assertNull("unbalanced", calculate("(2+3"))
        assertNull("unbalanced", calculate("2+3)"))
        assertNull("implicit product", calculate("2(3)"))
        assertNull("blank", calculate("  "))
        assertNull("mixed with text", calculate("2+2 apples"))
    }

    @Test fun nesting_isBoundedAtSixtyFourLevels() {
        assertEquals(1.0, value("1*" + "(".repeat(MAX_NESTING) + "1" + ")".repeat(MAX_NESTING)))
        assertNull(calculate("1*" + "(".repeat(MAX_NESTING + 1) + "1" + ")".repeat(MAX_NESTING + 1)))
        assertEquals(6.0, value("1+" + "-".repeat(MAX_NESTING) + "5"))
        assertNull(calculate("1+" + "-".repeat(MAX_NESTING + 1) + "5"))
        assertNull(calculate("2" + "^2".repeat(MAX_NESTING + 1)))
    }

    @Test fun aPastedFlood_isNotAnExpression_andNeverOverflowsTheStack() {
        // A few thousand open parentheses used to recurse once each.
        assertNull(calculate("1+" + "(".repeat(5_000)))
        assertNull(calculate("1+" + "-".repeat(50_000) + "1"))
        assertNull(calculate("(".repeat(100_000) + "1" + ")".repeat(100_000)))
    }

    @Test fun tokens_areBoundedAtTwoHundredFiftySix() {
        // "1" and 127 "+1"s: 255 tokens.
        assertEquals(128.0, value("1" + "+1".repeat(127)))
        // "-1" and 127 "+1"s: 256 tokens, the most there may be.
        assertEquals(126.0, value("-1" + "+1".repeat(127)))
        assertNull("257 tokens", calculate("1" + "+1".repeat(128)))
        assertNull(calculate("1" + "+1".repeat(100_000)))
    }

    @Test fun nonFiniteResults_giveNoResult() {
        assertNull(calculate("1/0"))
        assertNull(calculate("0/0"))
        assertNull(calculate("10^400"))
    }
}
