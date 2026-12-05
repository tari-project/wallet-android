package com.tari.android.wallet.model

import android.os.Parcelable
import com.tari.android.wallet.ffi.FFITariUtxo
import kotlinx.parcelize.Parcelize
import java.math.BigInteger

@Parcelize
data class TariUtxo(
    val commitment: String,
    val value: MicroTari,
    val minedHeight: Long,
    val timestamp: Long,
    val lockHeight: Long,
    val status: UtxoStatus,
) : Parcelable {

    constructor(ffiUtxo: FFITariUtxo) : this(
        commitment = ffiUtxo.commitment,
        value = MicroTari(BigInteger(java.lang.Long.toUnsignedString(ffiUtxo.value))),
        minedHeight = ffiUtxo.minedHeight,
        timestamp = ffiUtxo.minedTimestamp,
        lockHeight = ffiUtxo.lockHeight,
        status = UtxoStatus.fromValue(ffiUtxo.status.toInt() and 0xFF),
    )

    enum class UtxoStatus(val value: Int) {
        Unspent(0),
        Spent(1),
        EncumberedToBeReceived(2),
        EncumberedToBeSpent(3),
        Invalid(4),
        CancelledInbound(5),
        UnspentMinedUnconfirmed(6),
        ShortTermEncumberedToBeReceived(7),
        ShortTermEncumberedToBeSpent(8),
        SpentMinedUnconfirmed(9),
        AbandonedCoinbase(10),
        NotStored(11),
        Unknown(-1);

        companion object {
            fun fromValue(value: Int): UtxoStatus = entries.firstOrNull { it.value == value } ?: Unknown
        }
    }
}