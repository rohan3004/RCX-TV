package com.rcx.tv.ui.main

import com.rcx.tv.data.Channel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChannelNumberPadTest {
    private fun ch(id: String, no: Int, source: String = "", dial: Int = 0) =
        Channel(id, id, "", "News", "", channelNumber = no, source = source, dialNumber = dial)

    @Test fun matchesShownNumber() {
        val list = listOf(ch("a", 1), ch("b", 2), ch("c", 3, source = "pl", dial = 7))
        assertEquals("b", findChannelByNumber(list, 2)?.id)
        assertEquals("c", findChannelByNumber(list, 7)?.id)
        assertNull(findChannelByNumber(list, 3))
        assertNull(findChannelByNumber(list, 0))
        assertNull(findChannelByNumber(emptyList(), 1))
    }

    @Test fun prefersTheGivenSourceOnClash() {
        val list = listOf(ch("jio", 5), ch("own", 0, source = "pl", dial = 5))
        assertEquals("jio", findChannelByNumber(list, 5)?.id)
        assertEquals("own", findChannelByNumber(list, 5, preferSource = "pl")?.id)
    }

    @Test fun matchesFourDigitNumbers() {
        val list = listOf(ch("a", 101), ch("b", 1001), ch("c", 9999))
        assertEquals("b", findChannelByNumber(list, 1001)?.id)
        assertEquals("c", findChannelByNumber(list, 9999)?.id)
        assertNull(findChannelByNumber(list, 1002))
    }

    @Test fun leadingZerosAreIgnored() {
        val list = listOf(ch("a", 101))
        assertEquals("a", findChannelByNumber(list, "0101".toInt())?.id)
        assertEquals("a", findChannelByNumber(list, "101".toInt())?.id)
    }

    @Test fun padCapsAtFourDigits() {
        var d = ""
        for (c in "12345") d = appendPadDigit(d, c)
        assertEquals("1234", d)
        assertEquals(4, MaxDigits)
        assertEquals("0101", appendPadDigit("010", '1'))
    }
}
