package com.tari.android.wallet.data.contacts

import android.annotation.SuppressLint
import androidx.arch.core.executor.ArchTaskExecutor
import androidx.arch.core.executor.TaskExecutor
import com.tari.android.wallet.application.TariNavigator
import com.tari.android.wallet.data.sharedPrefs.CorePrefRepository
import com.tari.android.wallet.di.ApplicationComponent
import com.tari.android.wallet.di.DiContainer
import com.tari.android.wallet.ffi.FFIException
import com.tari.android.wallet.model.TariWalletAddress
import com.tari.android.wallet.ui.common.CommonViewModel
import com.tari.android.wallet.ui.screen.contactBook.add.AddContactViewModel
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import io.paperdb.Book
import io.paperdb.Paper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainCoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext

@SuppressLint("RestrictedApi")
class ContactsRepositoryAndAddContactTest {

    private val interactiveAddr = TariWalletAddress(
        network = TariWalletAddress.Network.MAINNET,
        features = listOf(TariWalletAddress.Feature.INTERACTIVE, TariWalletAddress.Feature.ONE_SIDED),
        networkEmoji = "🐢",
        featuresEmoji = "🔔",
        viewKeyEmojis = "🌊",
        spendKeyEmojis = "🔥💎🚀",
        checksumEmoji = "✅",
        fullBase58 = "base58_alice_interactive",
        fullEmojiId = "🐢🔔🌊🔥💎🚀✅",
        unknownAddress = false,
    )

    private val oneSidedVariantAddr = interactiveAddr.copy(
        features = listOf(TariWalletAddress.Feature.ONE_SIDED),
        featuresEmoji = "⚡",
        fullBase58 = "base58_alice_onesided",
        fullEmojiId = "🐢⚡🌊🔥💎🚀✅",
    )

    private val bobAddr = interactiveAddr.copy(
        spendKeyEmojis = "🍀🌟🎯",
        fullBase58 = "base58_bob",
        fullEmojiId = "🐢🔔🌊🍀🌟🎯✅",
    )

    @Before
    fun setUp() {
        ArchTaskExecutor.getInstance().setDelegate(object : TaskExecutor() {
            override fun executeOnDiskIO(runnable: Runnable) = runnable.run()
            override fun postToMainThread(runnable: Runnable) = runnable.run()
            override fun isMainThread(): Boolean = true
        })

        mockkObject(TariWalletAddress.Companion)
        val known = mapOf(
            interactiveAddr.fullBase58 to interactiveAddr,
            oneSidedVariantAddr.fullBase58 to oneSidedVariantAddr,
            bobAddr.fullBase58 to bobAddr,
        )
        every { TariWalletAddress.fromBase58(any()) } answers {
            val arg = firstArg<String>()
            known[arg] ?: throw FFIException(message = "Invalid base58: $arg")
        }
        every { TariWalletAddress.fromBase58OrNull(any()) } answers {
            known[firstArg<String>()]
        }
        every { TariWalletAddress.makeTariAddressOrNull(any()) } answers {
            known[firstArg<String>()]
        }
    }

    @After
    fun tearDown() {
        unmockkObject(TariWalletAddress.Companion)
        unmockkStatic(Paper::class)
        unmockkStatic(Dispatchers::class)
        ArchTaskExecutor.getInstance().setDelegate(null)
    }

    @Test
    fun `ContactsRepository updateContactInfo normalizes blank alias to null and deletes matching wallet address variant`() = runBlocking {
        val stored = mutableListOf(
            ContactsDb.ContactDto(alias = "Alice", walletAddressBase58 = interactiveAddr.fullBase58),
        )
        val contactsDb = mockk<ContactsDb> {
            coEvery { loadAllContacts() } answers { stored.toList() }
            coEvery { saveContacts(any()) } answers {
                stored.clear()
                stored.addAll(firstArg())
            }
            coEvery { deleteContact(any()) } answers {
                val target = firstArg<String>()
                stored.removeAll { it.walletAddressBase58 == target }
            }
            coEvery { upsertContact(any()) } answers {
                val dto = firstArg<ContactsDb.ContactDto>()
                val idx = stored.indexOfFirst { it.walletAddressBase58 == dto.walletAddressBase58 }
                if (idx != -1) stored[idx] = dto else stored.add(0, dto)
                stored.removeAll { it.alias.isBlank() }
            }
        }

        val repo = ContactsRepository(contactsDb, CoroutineScope(Dispatchers.Unconfined))
        assertEquals(1, repo.contactList.value.size)

        // Clearing alias with whitespace via the one-sided address variant of the same wallet
        val cleared = repo.updateContactInfo(Contact(walletAddress = oneSidedVariantAddr, alias = "Alice"), "   ")

        assertNull("Blank alias must normalize to null so UI falls back to wallet address", cleared.alias)
        assertTrue("Clearing alias on same TariWalletAddress must remove persisted contact", repo.contactList.value.isEmpty())
    }

    @Test
    fun `ContactsRepository refreshContactList skips corrupted base58 records without losing valid contacts`() = runBlocking {
        val contactsDb = mockk<ContactsDb> {
            coEvery { loadAllContacts() } returns listOf(
                ContactsDb.ContactDto(alias = "Alice", walletAddressBase58 = interactiveAddr.fullBase58),
                ContactsDb.ContactDto(alias = "BrokenLegacy", walletAddressBase58 = "corrupted_base58_entry"),
                ContactsDb.ContactDto(alias = "Bob", walletAddressBase58 = bobAddr.fullBase58),
            )
        }

        val repo = ContactsRepository(contactsDb, CoroutineScope(Dispatchers.Unconfined))

        assertEquals(listOf("Alice", "Bob"), repo.contactList.value.map { it.alias })
    }

    @Test
    fun `ContactsDb upsertContact serializes concurrent updates without losing contacts`() = runBlocking {
        var persisted: List<ContactsDb.ContactDto> = emptyList()
        val book = mockk<Book> {
            every { read<List<ContactsDb.ContactDto>>("contacts_db") } answers {
                val snapshot = persisted.toList()
                Thread.sleep(5)
                snapshot
            }
            every { write("contacts_db", any<List<ContactsDb.ContactDto>>()) } answers {
                Thread.sleep(2)
                persisted = secondArg<List<ContactsDb.ContactDto>>().toList()
                this@mockk
            }
        }
        mockkStatic(Paper::class)
        every { Paper.book() } returns book

        val db = ContactsDb()
        val pool = Executors.newFixedThreadPool(6)
        val dispatcher = pool.asCoroutineDispatcher()
        try {
            (1..10).map { i ->
                async(dispatcher) {
                    db.upsertContact(ContactsDb.ContactDto(alias = "User $i", walletAddressBase58 = "addr_$i"))
                }
            }.awaitAll()

            assertEquals(10, db.loadAllContacts().size)
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun `AddContactViewModel saveContact dispatches navigation on Main dispatcher`() {
        val ioExecutor = Executors.newSingleThreadExecutor { r -> Thread(r, "test-io-worker") }
        val mainThreadValues = ThreadLocal.withInitial { false }
        val mainExecutor = Executors.newSingleThreadExecutor { r ->
            Thread({
                mainThreadValues.set(true)
                r.run()
            }, "test-main-ui")
        }

        val testMainDispatcher = object : MainCoroutineDispatcher() {
            override val immediate: MainCoroutineDispatcher
                get() = this

            override fun isDispatchNeeded(context: CoroutineContext): Boolean = mainThreadValues.get() != true

            override fun dispatch(context: CoroutineContext, block: Runnable) {
                mainExecutor.execute(block)
            }
        }

        try {
            mockkStatic(Dispatchers::class)
            every { Dispatchers.Main } returns testMainDispatcher
            every { Dispatchers.IO } returns ioExecutor.asCoroutineDispatcher()

            val navLatch = CountDownLatch(1)
            var navigatedOnMain = false
            val navigator = mockk<TariNavigator>(relaxed = true) {
                every { navigateSequence(*anyVararg()) } answers {
                    navigatedOnMain = mainThreadValues.get() == true
                    navLatch.countDown()
                }
            }
            val contactsRepo = mockk<ContactsRepository>(relaxed = true)
            val corePrefs = mockk<CorePrefRepository>(relaxed = true) {
                every { walletAddress } returns bobAddr
            }

            DiContainer.appComponent = mockk<ApplicationComponent>(relaxed = true) {
                every { inject(any<CommonViewModel>()) } answers {
                    val vm = firstArg<CommonViewModel>()
                    vm.permissionManager = mockk(relaxed = true)
                    vm.resourceManager = mockk(relaxed = true)
                    vm.networkRepository = mockk(relaxed = true)
                    vm.tariSettingsSharedRepository = mockk(relaxed = true)
                    vm.tariNavigator = navigator
                    vm.sharedPrefsRepository = corePrefs
                    vm.securityPrefRepository = mockk(relaxed = true)
                    vm.walletManager = mockk(relaxed = true)
                    vm.dialogManager = mockk(relaxed = true)
                    vm.deeplinkManager = mockk(relaxed = true)
                }
                every { inject(any<AddContactViewModel>()) } answers {
                    val vm = firstArg<AddContactViewModel>()
                    vm.contactsRepository = contactsRepo
                    vm.corePrefRepository = corePrefs
                }
            }

            val viewModel = AddContactViewModel()
            viewModel.onAliasChange("Alice")
            viewModel.onAddressChange(interactiveAddr.fullBase58)
            viewModel.saveContact()

            assertTrue("Expected navigateSequence to be invoked", navLatch.await(5, TimeUnit.SECONDS))
            assertTrue("Expected navigateSequence to run on Dispatchers.Main, not Dispatchers.IO", navigatedOnMain)
        } finally {
            ioExecutor.shutdownNow()
            mainExecutor.shutdownNow()
        }
    }
}
