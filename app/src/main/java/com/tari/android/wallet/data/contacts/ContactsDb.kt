package com.tari.android.wallet.data.contacts

import com.tari.android.wallet.model.Base58
import io.paperdb.Paper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

private const val CONTACTS_DB_KEY = "contacts_db"

@Singleton
class ContactsDb @Inject constructor() {

    private val mutex = Mutex()

    suspend fun loadAllContacts(): List<ContactDto> = withContext(Dispatchers.IO) {
        mutex.withLock { readContactsUnlocked() }
    }

    suspend fun saveContacts(contacts: List<ContactDto>) = withContext(Dispatchers.IO) {
        mutex.withLock { writeContactsUnlocked(contacts) }
    }

    suspend fun upsertContact(contact: ContactDto) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val contacts = readContactsUnlocked().toMutableList()
            val existingContactIndex = contacts.indexOfFirst { it.walletAddressBase58 == contact.walletAddressBase58 }
            if (existingContactIndex != -1) {
                contacts[existingContactIndex] = contact
            } else {
                contacts.add(0, contact)
            }
            writeContactsUnlocked(contacts.filter { it.alias.isNotBlank() })
        }
    }

    suspend fun upsertContactList(contacts: List<ContactDto>) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val allContacts = readContactsUnlocked().toMutableList()
            contacts.forEach { contact ->
                val existingContactIndex = allContacts.indexOfFirst { it.walletAddressBase58 == contact.walletAddressBase58 }
                if (existingContactIndex != -1) {
                    allContacts[existingContactIndex] = contact
                } else {
                    allContacts.add(0, contact)
                }
            }
            writeContactsUnlocked(allContacts.filter { it.alias.isNotBlank() })
        }
    }

    suspend fun deleteContact(walletAddressBase58: Base58) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val contacts = readContactsUnlocked().toMutableList()
            contacts.removeAll { it.walletAddressBase58 == walletAddressBase58 }
            writeContactsUnlocked(contacts)
        }
    }

    private fun readContactsUnlocked(): List<ContactDto> = Paper.book().read(CONTACTS_DB_KEY) ?: emptyList()

    private fun writeContactsUnlocked(contacts: List<ContactDto>) {
        Paper.book().write(CONTACTS_DB_KEY, contacts)
    }

    data class ContactDto(
        val alias: String,
        val walletAddressBase58: Base58,
    )
}