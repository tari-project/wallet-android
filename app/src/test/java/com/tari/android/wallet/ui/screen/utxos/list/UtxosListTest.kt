package com.tari.android.wallet.ui.screen.utxos.list

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.appcompat.widget.AppCompatCheckBox
import androidx.appcompat.widget.AppCompatImageView
import androidx.arch.core.executor.ArchTaskExecutor
import androidx.arch.core.executor.TaskExecutor
import androidx.cardview.widget.CardView
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.content.ContextCompat
import com.tari.android.wallet.data.baseNode.BaseNodeStateHandler
import com.tari.android.wallet.application.walletManager.WalletManager
import com.tari.android.wallet.application.walletManager.WalletState
import com.tari.android.wallet.databinding.ItemUtxosTileBinding
import com.tari.android.wallet.di.ApplicationComponent
import com.tari.android.wallet.di.DiContainer
import com.tari.android.wallet.ffi.FFITariUtxo
import com.tari.android.wallet.ffi.FFIWallet
import com.tari.android.wallet.model.MicroTari
import com.tari.android.wallet.model.TariBaseNodeState
import com.tari.android.wallet.model.TariUtxo
import com.tari.android.wallet.model.TariVector
import com.tari.android.wallet.ui.common.CommonViewModel
import com.tari.android.wallet.ui.common.domain.PaletteManager
import com.tari.android.wallet.ui.common.recyclerView.DefaultDiffCallback
import com.tari.android.wallet.ui.component.tari.TariTextView
import com.tari.android.wallet.ui.screen.utxos.list.adapters.UtxosTileListViewHolder
import com.tari.android.wallet.ui.screen.utxos.list.adapters.UtxosViewHolderItem
import com.tari.android.wallet.ui.screen.utxos.list.controllers.ScreenState
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.math.BigInteger
import java.util.Locale
import kotlin.coroutines.CoroutineContext

@SuppressLint("RestrictedApi")
class UtxosListTest {

    private lateinit var originalLocale: Locale

    private object ImmediateMainDispatcher : MainCoroutineDispatcher() {
        override val immediate: MainCoroutineDispatcher
            get() = this

        override fun isDispatchNeeded(context: CoroutineContext): Boolean = false

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            block.run()
        }
    }

    @Before
    fun setUp() {
        originalLocale = Locale.getDefault()
        Locale.setDefault(Locale.US)

        ArchTaskExecutor.getInstance().setDelegate(object : TaskExecutor() {
            override fun executeOnDiskIO(runnable: Runnable) = runnable.run()
            override fun postToMainThread(runnable: Runnable) = runnable.run()
            override fun isMainThread(): Boolean = true
        })

        mockkStatic(Dispatchers::class)
        every { Dispatchers.Main } returns ImmediateMainDispatcher
        every { Dispatchers.IO } returns Dispatchers.Unconfined

        mockkStatic(Color::class)
        every { Color.valueOf(any<Int>()) } returns mockk(relaxed = true)
        every { Color.valueOf(any<Float>(), any<Float>(), any<Float>()) } returns mockk(relaxed = true)

        mockkStatic(ContextCompat::class)
        every { ContextCompat.getDrawable(any(), any()) } returns mockk<GradientDrawable>(relaxed = true)

        mockkStatic(TypedValue::class)
        every { TypedValue.applyDimension(any(), any(), any()) } answers { secondArg() }

        mockkObject(PaletteManager)
        every { PaletteManager.getTextHeading(any()) } returns 0
        every { PaletteManager.getNeutralSecondary(any()) } returns 0
    }

    @After
    fun tearDown() {
        unmockkObject(PaletteManager)
        unmockkStatic(TypedValue::class)
        unmockkStatic(ContextCompat::class)
        unmockkStatic(Color::class)
        unmockkStatic(Dispatchers::class)
        ArchTaskExecutor.getInstance().setDelegate(null)
        Locale.setDefault(originalLocale)
    }

    private fun createTileHolder(): Triple<UtxosTileListViewHolder, () -> String, () -> String> {
        var amountRendered = ""
        var decimalRendered = ""
        val context = mockk<Context>(relaxed = true)
        val layoutParams = mockk<ViewGroup.LayoutParams>(relaxed = true)
        val rootView = mockk<FrameLayout>(relaxed = true) {
            every { this@mockk.context } returns context
            every { this@mockk.layoutParams } returns layoutParams
        }
        val amountView = mockk<TariTextView>(relaxed = true) {
            every { text = any() } answers { amountRendered = firstArg<CharSequence>().toString() }
        }
        val decimalView = mockk<TariTextView>(relaxed = true) {
            every { text = any() } answers { decimalRendered = firstArg<CharSequence>().toString() }
        }

        val ctor = ItemUtxosTileBinding::class.java.declaredConstructors.single().apply {
            isAccessible = true
        }
        val binding = ctor.newInstance(
            rootView,
            amountView,
            mockk<LinearLayout>(relaxed = true),
            decimalView,
            mockk<AppCompatImageView>(relaxed = true),
            mockk<AppCompatCheckBox>(relaxed = true),
            mockk<ConstraintLayout>(relaxed = true),
            mockk<TariTextView>(relaxed = true),
            mockk<FrameLayout>(relaxed = true),
            rootView,
            mockk<CardView>(relaxed = true),
            mockk<AppCompatImageView>(relaxed = true),
        ) as ItemUtxosTileBinding

        return Triple(UtxosTileListViewHolder(binding), { amountRendered }, { decimalRendered })
    }

    @Test
    fun `tile view holder binds integer UTXO without crashing and splits decimal at locale separator`() {
        val (holder, amountText, decimalText) = createTileHolder()

        // Whole-number UTXO < 1000 XTM (formats as "10" with no decimal or grouping separator)
        val tenTariUtxo = TariUtxo(
            commitment = "08aa11",
            value = MicroTari(BigInteger.valueOf(10_000_000L)),
            minedHeight = 100L,
            timestamp = 1_700_000_000_000L,
            lockHeight = 0L,
            status = TariUtxo.UtxoStatus.Unspent,
        )
        holder.bind(UtxosViewHolderItem(tenTariUtxo, 200L))
        assertEquals("10", amountText())
        assertEquals("", decimalText())

        // Whole-number UTXO >= 1000 XTM (formats as "1,000" in US locale — comma is grouping, NOT decimal!)
        val thousandTariUtxo = tenTariUtxo.copy(
            commitment = "08aa22",
            value = MicroTari(BigInteger.valueOf(1_000_000_000L)),
        )
        holder.bind(UtxosViewHolderItem(thousandTariUtxo, 200L))
        assertEquals("1,000", amountText())
        assertEquals("", decimalText())

        // Fractional UTXO >= 1000 XTM in US locale ("1,234.56")
        val groupedDecimalUtxo = tenTariUtxo.copy(
            commitment = "08aa33",
            value = MicroTari(BigInteger.valueOf(1_234_560_000L)),
        )
        holder.bind(UtxosViewHolderItem(groupedDecimalUtxo, 200L))
        assertEquals("1,234", amountText())
        assertEquals(".56", decimalText())

        // Fractional UTXO >= 1000 XTM in German locale ("1.234,56")
        Locale.setDefault(Locale.GERMANY)
        holder.bind(UtxosViewHolderItem(groupedDecimalUtxo, 200L))
        assertEquals("1.234", amountText())
        assertEquals(",56", decimalText())
    }

    @Test
    fun `diff callback distinguishes UTXO items with equal amounts by commitment`() {
        val utxoA = TariUtxo(
            commitment = "08commitment_first",
            value = MicroTari(BigInteger.valueOf(5_000_000L)),
            minedHeight = 100L,
            timestamp = 1_700_000_000_000L,
            lockHeight = 0L,
            status = TariUtxo.UtxoStatus.Unspent,
        )
        val utxoB = utxoA.copy(commitment = "08commitment_second")

        val itemA = UtxosViewHolderItem(utxoA, 200L)
        val itemB = UtxosViewHolderItem(utxoB, 200L)
        val diffCallback = DefaultDiffCallback<UtxosViewHolderItem>()

        assertFalse(diffCallback.areItemsTheSame(itemA, itemB))
    }

    @Test
    fun `unsigned u64 lock height value and unknown status are handled safely`() {
        // lockHeight = u64::MAX (18446744073709551615 -> -1L in signed jlong) must remain immature & non-selectable
        val maxLockedUtxo = TariUtxo(
            commitment = "08locked",
            value = MicroTari(BigInteger.valueOf(2_500_000L)),
            minedHeight = 995L,
            timestamp = 1_700_000_000_000L,
            lockHeight = -1L,
            status = TariUtxo.UtxoStatus.Unspent,
        )
        val lockedItem = UtxosViewHolderItem(maxLockedUtxo, networkBlockHeight = 1_000L)
        assertTrue(lockedItem.immature)
        assertFalse(lockedItem.selectable)

        // Unknown FFI OutputStatus byte and unsigned u64 value (> Long.MAX_VALUE) must not throw or turn negative
        assertNotNull(TariUtxo.UtxoStatus.fromValue(99))
        val ffiUtxo = mockk<FFITariUtxo>(relaxed = true) {
            every { commitment } returns "08large"
            every { value } returns -2L // u64::MAX - 1 = 18446744073709551614
            every { minedHeight } returns 10L
            every { minedTimestamp } returns 1_700_000_000_000L
            every { lockHeight } returns -1L
            every { status } returns 99.toByte()
        }
        val mapped = TariUtxo(ffiUtxo)
        assertEquals(BigInteger("18446744073709551614"), mapped.value.value)
    }

    @Test
    fun `view model initializes injected dependencies before loading UTXOs and calculates non-zero tile height for zero-amount outputs`() {
        val zeroUtxo = TariUtxo(
            commitment = "08zero",
            value = MicroTari(BigInteger.ZERO),
            minedHeight = 50L,
            timestamp = 1_700_000_000_000L,
            lockHeight = 0L,
            status = TariUtxo.UtxoStatus.Unspent,
        )
        val ffiWallet = mockk<FFIWallet>(relaxed = true) {
            every { getAllUtxos() } returns TariVector(
                len = 1L,
                cap = 1L,
                itemsList = listOf(zeroUtxo),
                longs = emptyList(),
            )
        }
        val walletStateFlow = MutableStateFlow<WalletState>(WalletState.Running)
        val walletManager = mockk<WalletManager>(relaxed = true) {
            every { walletState } returns walletStateFlow
            every { walletInstance } returns ffiWallet
            every { requireWalletInstance } returns ffiWallet
        }
        val baseNodeState = TariBaseNodeState(heightOfLongestChain = BigInteger.valueOf(500L))
        val baseNodeStateHandler = mockk<BaseNodeStateHandler>(relaxed = true) {
            every { this@mockk.baseNodeState } returns MutableStateFlow(baseNodeState)
        }

        DiContainer.appComponent = mockk<ApplicationComponent>(relaxed = true) {
            every { inject(any<CommonViewModel>()) } answers {
                val vm = firstArg<CommonViewModel>()
                vm.permissionManager = mockk(relaxed = true)
                vm.resourceManager = mockk(relaxed = true) {
                    every { getDimen(any()) } returns 8f
                }
                vm.networkRepository = mockk(relaxed = true)
                vm.tariSettingsSharedRepository = mockk(relaxed = true)
                vm.tariNavigator = mockk(relaxed = true)
                vm.sharedPrefsRepository = mockk(relaxed = true)
                vm.securityPrefRepository = mockk(relaxed = true)
                vm.walletManager = walletManager
                vm.dialogManager = mockk(relaxed = true)
                vm.deeplinkManager = mockk(relaxed = true)
            }
            every { inject(any<UtxosListViewModel>()) } answers {
                val vm = firstArg<UtxosListViewModel>()
                vm.baseNodeStateHandler = baseNodeStateHandler
            }
        }

        val viewModel = UtxosListViewModel()
        viewModel.sortingMediator.observeForever {}

        assertEquals(ScreenState.Data, viewModel.screenState.value)
        assertEquals(1, viewModel.textList.value?.size)
        assertEquals(UtxosViewHolderItem.MIN_TILE_HEIGHT.toInt(), viewModel.textList.value?.single()?.height)
    }
}
