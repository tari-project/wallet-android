package com.tari.android.wallet.util.extension

import androidx.compose.ui.text.AnnotatedString
import com.tari.android.wallet.application.walletManager.WalletConfig
import com.tari.android.wallet.model.MicroTari
import com.tari.android.wallet.ui.compose.components.AmountVisualTransformation
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.math.BigDecimal
import java.math.BigInteger
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.Executors

class AmountParsingAndFormattingTest {

    private lateinit var originalLocale: Locale

    @Before
    fun setUp() {
        originalLocale = Locale.getDefault()
        Locale.setDefault(Locale.US)
    }

    @After
    fun tearDown() {
        Locale.setDefault(originalLocale)
    }

    @Test
    fun `toMicroTariOrNull parses grouped and whitespace-padded amounts across dot and comma locales`() {
        assertEquals(MicroTari(BigInteger.valueOf(1_234_560_000L)), "1,234.56".toMicroTariOrNull())
        assertEquals(MicroTari(BigInteger.valueOf(1_234_560_000L)), "1.234,56".toMicroTariOrNull())
        assertEquals(MicroTari(BigInteger.valueOf(1_234_560_000L)), "1\u00A0234,56".toMicroTariOrNull())
        assertEquals(MicroTari(BigInteger.valueOf(1_000_000_000_000L)), "1,000,000".toMicroTariOrNull())
        assertEquals(MicroTari(BigInteger.valueOf(12_500_000L)), " 12.5 ".toMicroTariOrNull())
        assertEquals(MicroTari(BigInteger.valueOf(12_340_000L)), "12,34".toMicroTariOrNull())
        assertNull("1.2.3".toMicroTariOrNull())
        assertNull("12,34.5".toMicroTariOrNull())
    }

    @Test
    fun `toMicroTariOrNull rejects sub-MicroTari precision instead of truncating fractional digits`() {
        assertNull("1.1234569".toMicroTariOrNull())
        assertNull("0.0000009".toMicroTariOrNull())
        assertEquals(MicroTari(BigInteger.valueOf(1_123_456L)), "1.123456".toMicroTariOrNull())
        assertEquals(MicroTari(BigInteger.valueOf(1L)), "0.000001".toMicroTariOrNull())
    }

    @Test
    fun `WalletConfig formatters are thread-safe under concurrent formatting and honor current locale`() {
        assertNotSame(WalletConfig.amountFormatter, WalletConfig.amountFormatter)
        assertNotSame(WalletConfig.balanceFormatter, WalletConfig.balanceFormatter)

        Locale.setDefault(Locale.GERMANY)
        assertEquals("1.234,56", WalletConfig.amountFormatter.format(BigDecimal("1234.56")))
        Locale.setDefault(Locale.US)
        assertEquals("1,234.56", WalletConfig.amountFormatter.format(BigDecimal("1234.56")))

        val samples = listOf(
            BigDecimal("12345.678901") to "12,345.678901",
            BigDecimal("0.000213") to "0.000213",
            BigDecimal("999999.5") to "999,999.5",
            BigDecimal("42") to "42",
        )
        val pool = Executors.newFixedThreadPool(8)
        try {
            val tasks = (0 until 16).map { worker ->
                Callable {
                    repeat(200) { iter ->
                        val (value, expected) = samples[(worker + iter) % samples.size]
                        assertEquals(expected, WalletConfig.amountFormatter.format(value))
                    }
                }
            }
            pool.invokeAll(tasks).forEach { it.get() }
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun `AmountVisualTransformation maps mid-string cursor offsets monotonically and avoids grouping collision in dot-grouping locales`() {
        val transformation = AmountVisualTransformation()

        Locale.setDefault(Locale.US)
        val usResult = transformation.filter(AnnotatedString("1234567.89"))
        assertEquals("1,234,567.89", usResult.text.text)
        assertEquals(0, usResult.offsetMapping.originalToTransformed(0))
        assertEquals(1, usResult.offsetMapping.originalToTransformed(1))
        assertEquals(9, usResult.offsetMapping.originalToTransformed(7))
        assertEquals(12, usResult.offsetMapping.originalToTransformed(10))
        assertEquals(0, usResult.offsetMapping.transformedToOriginal(0))
        assertEquals(1, usResult.offsetMapping.transformedToOriginal(2))
        assertEquals(7, usResult.offsetMapping.transformedToOriginal(9))
        assertEquals(10, usResult.offsetMapping.transformedToOriginal(12))

        // Leading zeros and >Long.MAX_VALUE integer parts must be preserved without collapsing or dropping separators
        val leadingZeros = transformation.filter(AnnotatedString("00.5"))
        assertEquals("00.5", leadingZeros.text.text)
        assertEquals(0, leadingZeros.offsetMapping.originalToTransformed(0))
        assertEquals(2, leadingZeros.offsetMapping.originalToTransformed(2))

        val hugeInt = transformation.filter(AnnotatedString("12345678901234567890.5"))
        assertEquals("12,345,678,901,234,567,890.5", hugeInt.text.text)

        // Locale with '.' grouping separator must not emit two '.' separators when input uses '.' decimal
        Locale.setDefault(Locale.GERMANY)
        val deResult = transformation.filter(AnnotatedString("1234.56"))
        assertEquals("1,234.56", deResult.text.text)
    }
}
