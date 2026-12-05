/**
 * Copyright 2020 The Tari Project
 *
 * Redistribution and use in source and binary forms, with or
 * without modification, are permitted provided that the
 * following conditions are met:
 *
 * 1. Redistributions of source code must retain the above copyright notice,
 * this list of conditions and the following disclaimer.
 *
 * 2. Redistributions in binary form must reproduce the above
 * copyright notice, this list of conditions and the following disclaimer in the
 * documentation and/or other materials provided with the distribution.
 *
 * 3. Neither the name of the copyright holder nor the names of
 * its contributors may be used to endorse or promote products
 * derived from this software without specific prior written permission.
 *
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND
 * CONTRIBUTORS "AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES,
 * INCLUDING, BUT NOT LIMITED TO, THE IMPLIED WARRANTIES
 * OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE
 * DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT HOLDER OR
 * CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL,
 * SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT
 * NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES;
 * LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION)
 * HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN
 * CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE
 * OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS
 * SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
 */
package com.tari.android.wallet.util.extension

import com.tari.android.wallet.model.MicroTari
import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode

private val GROUPED_SPACE_AMOUNT_REGEX = Regex("^\\d{1,3}([ \\u00A0\\u202F]\\d{3})+(?:[.,]\\d+)?$")
private val GROUPED_COMMA_ONLY_REGEX = Regex("^\\d{1,3}(,\\d{3}){2,}$")
private val GROUPED_WITH_DOT_DECIMAL_REGEX = Regex("^\\d{1,3}(,\\d{3})+(\\.\\d+)?$")
private val GROUPED_WITH_COMMA_DECIMAL_REGEX = Regex("^\\d{1,3}(\\.\\d{3})+(,\\d+)?$")
private val VALID_TARI_DECIMAL_REGEX = Regex("^\\d+(\\.\\d{1,6})?$")

fun String.parseToBigInteger(): BigInteger = runCatching { BigInteger(this) }.getOrNull() ?: BigInteger.ZERO

// Converts an amount string if formatted as a decimal (e.g. "1.23", "1,234.56", or "1.234,56") to a MicroTari object.
fun String.toMicroTariOrNull(): MicroTari? = runCatching {
    normalizeDecimalAmount()
        ?.takeIf { VALID_TARI_DECIMAL_REGEX.matches(it) }
        ?.toBigDecimal()
        ?.multiply(MicroTari.precisionValue)
        ?.toBigIntegerExact()
        ?.toMicroTari()
}.getOrNull()

fun BigDecimal.toMicroTari() = this.multiply(MicroTari.precisionValue).setScale(0, RoundingMode.HALF_UP).toBigInteger().toMicroTari()

fun Int.toMicroTari() = BigInteger.valueOf(this.toLong()).toMicroTari()

fun Long.toMicroTari() = BigInteger.valueOf(this).toMicroTari()

fun BigInteger.toMicroTari() = MicroTari(this)

fun Byte.flag(bitmask: Byte): Boolean = (this.toInt() and bitmask.toInt()) == bitmask.toInt()

private fun String.normalizeDecimalAmount(): String? {
    val trimmed = this.trim()
    if (trimmed.isEmpty()) return null

    return when {
        GROUPED_SPACE_AMOUNT_REGEX.matches(trimmed) -> {
            trimmed.replace(" ", "")
                .replace("\u00A0", "")
                .replace("\u202F", "")
                .replace(",", ".")
        }

        trimmed.contains(',') && trimmed.contains('.') -> {
            if (trimmed.lastIndexOf('.') > trimmed.lastIndexOf(',')) {
                if (GROUPED_WITH_DOT_DECIMAL_REGEX.matches(trimmed)) trimmed.replace(",", "") else null
            } else {
                if (GROUPED_WITH_COMMA_DECIMAL_REGEX.matches(trimmed)) trimmed.replace(".", "").replace(",", ".") else null
            }
        }

        GROUPED_COMMA_ONLY_REGEX.matches(trimmed) -> trimmed.replace(",", "")

        else -> trimmed.replace(",", ".")
    }
}