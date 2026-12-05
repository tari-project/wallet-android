package com.tari.android.wallet.ui.screen.pinCode

import android.annotation.SuppressLint
import androidx.arch.core.executor.ArchTaskExecutor
import androidx.arch.core.executor.TaskExecutor
import com.tari.android.wallet.R
import com.tari.android.wallet.application.Navigation
import com.tari.android.wallet.application.TariNavigator
import com.tari.android.wallet.data.sharedPrefs.security.LoginAttemptList
import com.tari.android.wallet.data.sharedPrefs.security.SecurityPrefRepository
import com.tari.android.wallet.di.ApplicationComponent
import com.tari.android.wallet.di.DiContainer
import com.tari.android.wallet.ui.common.CommonViewModel
import com.tari.android.wallet.ui.common.domain.ResourceManager
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainCoroutineDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import kotlin.coroutines.CoroutineContext

@SuppressLint("RestrictedApi")
class EnterPinCodeViewModelTest {

    private var savedPin: String? = null
    private val navigator = mockk<TariNavigator>(relaxed = true)
    private val securityPrefs = mockk<SecurityPrefRepository>(relaxed = true) {
        every { attempts } returns LoginAttemptList()
        every { pinCode } answers { savedPin }
        every { pinCode = any() } answers { savedPin = firstArg() }
    }
    private val resourceManager = mockk<ResourceManager>(relaxed = true) {
        every { getString(R.string.pin_code_error_message) } returns "Wrong passcode"
    }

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
        savedPin = null

        ArchTaskExecutor.getInstance().setDelegate(object : TaskExecutor() {
            override fun executeOnDiskIO(runnable: Runnable) = runnable.run()
            override fun postToMainThread(runnable: Runnable) = runnable.run()
            override fun isMainThread(): Boolean = true
        })

        mockkStatic(Dispatchers::class)
        every { Dispatchers.Main } returns ImmediateMainDispatcher
        every { Dispatchers.IO } returns Dispatchers.Unconfined

        DiContainer.appComponent = mockk<ApplicationComponent>(relaxed = true) {
            every { inject(any<CommonViewModel>()) } answers {
                val vm = firstArg<CommonViewModel>()
                vm.permissionManager = mockk(relaxed = true)
                vm.resourceManager = resourceManager
                vm.networkRepository = mockk(relaxed = true)
                vm.tariSettingsSharedRepository = mockk(relaxed = true)
                vm.tariNavigator = navigator
                vm.sharedPrefsRepository = mockk(relaxed = true)
                vm.securityPrefRepository = securityPrefs
                vm.walletManager = mockk(relaxed = true)
                vm.dialogManager = mockk(relaxed = true)
                vm.deeplinkManager = mockk(relaxed = true)
            }
            every { inject(any<EnterPinCodeViewModel>()) } returns Unit
        }
    }

    @After
    fun tearDown() {
        unmockkStatic(Dispatchers::class)
        ArchTaskExecutor.getInstance().setDelegate(null)
    }

    @Test
    fun `mismatched passcode on CreateConfirm sets inline error without navigating back and allows immediate retry`() {
        val viewModel = EnterPinCodeViewModel()
        viewModel.init(PinCodeScreenBehavior.CreateConfirm, stashedPin = "123456")

        "123455".forEach { viewModel.addNum(it.toString()) }

        assertNull("Mismatch must not emit backPressed (which triggers onboarding cancel dialog)", viewModel.backPressed.value)
        assertEquals("Wrong passcode", viewModel.errorMessage.value)
        assertNull(savedPin)
        verify(exactly = 0) { navigator.navigate(Navigation.Auth.BackAfterAuth) }

        // User can immediately re-enter the matching 6-digit passcode
        "123456".forEach { viewModel.addNum(it.toString()) }

        assertEquals("", viewModel.errorMessage.value)
        assertEquals("123456", savedPin)
        verify(exactly = 1) { navigator.navigate(Navigation.Auth.BackAfterAuth) }
    }

    @Test
    fun `mismatched passcode on ChangeNewConfirm sets inline error without navigating back and allows immediate retry`() {
        val viewModel = EnterPinCodeViewModel()
        viewModel.init(PinCodeScreenBehavior.ChangeNewConfirm, stashedPin = "654321")

        "654320".forEach { viewModel.addNum(it.toString()) }

        assertNull(viewModel.backPressed.value)
        assertEquals("Wrong passcode", viewModel.errorMessage.value)
        assertNull(savedPin)

        "654321".forEach { viewModel.addNum(it.toString()) }

        assertEquals("654321", savedPin)
        verify(exactly = 1) { navigator.navigate(Navigation.Auth.BackAfterAuth) }
    }
}
