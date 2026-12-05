package com.tari.android.wallet.data.contacts

import com.tari.android.wallet.di.ApplicationScope
import com.tari.android.wallet.model.TariWalletAddress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ContactsRepository @Inject constructor(
    private val contactsDb: ContactsDb,
    @param:ApplicationScope private val applicationScope: CoroutineScope,
) {
    private val _contactList: MutableStateFlow<List<Contact>> = MutableStateFlow(emptyList())
    val contactList = _contactList.asStateFlow()

    init {
        applicationScope.launch {
            refreshContactList()
        }
    }

    /**
     * Update contact info or add a new contact if it does not exist
     */
    suspend fun updateContactInfo(
        contactToUpdate: Contact,
        alias: String?,
    ): Contact {
        val normalizedAlias = alias?.trim()?.takeIf { it.isNotEmpty() }
        val newContact = contactToUpdate.copy(alias = normalizedAlias)

        if (normalizedAlias == null) {
            deleteMatchingContacts(contactToUpdate.walletAddress)
        } else {
            deleteVariantContacts(contactToUpdate.walletAddress)
            contactsDb.upsertContact(
                ContactsDb.ContactDto(
                    alias = normalizedAlias,
                    walletAddressBase58 = contactToUpdate.walletAddress.fullBase58,
                ),
            )
        }

        refreshContactList()

        return newContact
    }

    suspend fun addContact(contact: Contact) {
        deleteVariantContacts(contact.walletAddress)
        contactsDb.upsertContact(
            ContactsDb.ContactDto(
                alias = contact.alias?.trim().orEmpty(),
                walletAddressBase58 = contact.walletAddress.fullBase58,
            ),
        )
        refreshContactList()
    }

    suspend fun addContactList(contacts: List<Contact>) {
        contacts.forEach { deleteVariantContacts(it.walletAddress) }
        contactsDb.upsertContactList(contacts.map { contact ->
            ContactsDb.ContactDto(
                alias = contact.alias?.trim().orEmpty(),
                walletAddressBase58 = contact.walletAddress.fullBase58,
            )
        })
        refreshContactList()
    }

    suspend fun deleteContact(contact: Contact) {
        deleteMatchingContacts(contact.walletAddress)
        refreshContactList()
    }

    fun findOrCreateContact(address: TariWalletAddress): Contact =
        contactList.value.firstOrNull { it.walletAddress == address } ?: Contact(walletAddress = address)

    private suspend fun deleteMatchingContacts(targetAddress: TariWalletAddress) {
        contactsDb.deleteContact(targetAddress.fullBase58)
        contactsDb.loadAllContacts()
            .filter { dto ->
                dto.walletAddressBase58 != targetAddress.fullBase58 &&
                        runCatching { TariWalletAddress.fromBase58(dto.walletAddressBase58) }.getOrNull() == targetAddress
            }
            .forEach { dto -> contactsDb.deleteContact(dto.walletAddressBase58) }
    }

    private suspend fun deleteVariantContacts(targetAddress: TariWalletAddress) {
        contactsDb.loadAllContacts()
            .filter { dto ->
                dto.walletAddressBase58 != targetAddress.fullBase58 &&
                        runCatching { TariWalletAddress.fromBase58(dto.walletAddressBase58) }.getOrNull() == targetAddress
            }
            .forEach { dto -> contactsDb.deleteContact(dto.walletAddressBase58) }
    }

    private suspend fun refreshContactList() {
        _contactList.value = contactsDb.loadAllContacts().mapNotNull { contactDto ->
            val walletAddress = runCatching { TariWalletAddress.fromBase58(contactDto.walletAddressBase58) }.getOrNull()
                ?: return@mapNotNull null
            Contact(
                alias = contactDto.alias.trim().takeIf { it.isNotEmpty() },
                walletAddress = walletAddress,
            )
        }
    }
}