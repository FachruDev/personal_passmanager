package id.fch.brankas.core

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
enum class ItemType { LOGIN, DOCUMENT, CARD, NOTE }

/** The owner of a set of logins, such as fch1@gmail.com. Logins of different accounts are never mixed. */
@Serializable
data class Account(
    val id: String = UUID.randomUUID().toString(),
    val label: String,
    val updatedAt: Long = 0,
)

/** Personal documents and the fields each one starts with. */
@Serializable
enum class DocumentKind(val fields: List<String>) {
    KTP(listOf("NIK", "Nama", "Tempat, tanggal lahir", "Jenis kelamin", "Golongan darah", "Alamat", "RT/RW", "Kelurahan/Desa", "Kecamatan", "Agama", "Status perkawinan", "Pekerjaan", "Berlaku hingga")),
    KK(listOf("Nomor KK", "Kepala keluarga", "Alamat", "RT/RW", "Kelurahan/Desa", "Kecamatan", "Kabupaten/Kota", "Kode pos", "Anggota keluarga")),
    NPWP(listOf("NPWP", "Nama", "NIK", "Alamat", "KPP", "Tanggal terdaftar")),
    SIM(listOf("Nomor SIM", "Golongan", "Nama", "Alamat", "Berlaku hingga")),
    PASPOR(listOf("Nomor paspor", "Nama", "Tempat, tanggal lahir", "Tanggal terbit", "Berlaku hingga", "Kantor penerbit")),
    BPJS(listOf("Nomor BPJS", "Nama", "Jenis", "Faskes tingkat 1")),
    AKTA(listOf("Nomor akta", "Nama", "Tempat, tanggal lahir", "Nama ayah", "Nama ibu")),
    REKENING(listOf("Bank", "Nomor rekening", "Atas nama", "Cabang")),
    KENDARAAN(listOf("Nomor polisi", "Merek dan tipe", "Nomor rangka", "Nomor mesin", "Nomor BPKB", "Pajak berlaku hingga")),
    LAINNYA(listOf("Nomor", "Nama")),
}

@Serializable
data class CustomField(val name: String, val value: String, val hidden: Boolean = false)

@Serializable
data class CardData(
    val holder: String = "",
    val number: String = "",
    val expiry: String = "",
    val cvv: String = "",
    val pin: String = "",
)

@Serializable
data class OldPassword(val password: String, val replacedAt: Long)

@Serializable
data class VaultItem(
    val id: String = UUID.randomUUID().toString(),
    val type: ItemType = ItemType.LOGIN,
    val name: String = "",
    val username: String = "",
    val password: String = "",
    val uris: List<String> = emptyList(),
    val totp: String = "",
    val notes: String = "",
    val card: CardData? = null,
    val fields: List<CustomField> = emptyList(),
    val accountId: String? = null,
    val document: DocumentKind? = null,
    val favorite: Boolean = false,
    val history: List<OldPassword> = emptyList(),
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
    val deletedAt: Long? = null,
)

@Serializable
data class VaultData(
    val items: List<VaultItem> = emptyList(),
    val accounts: List<Account> = emptyList(),
) {

    val active: List<VaultItem> get() = items.filter { it.deletedAt == null }
    val trashed: List<VaultItem> get() = items.filter { it.deletedAt != null }

    /** Adds or replaces an item. A replaced password is kept in the item's history. */
    fun upsert(item: VaultItem, now: Long): VaultData {
        val previous = items.find { it.id == item.id }
            ?: return copy(items = items + item.copy(createdAt = now, updatedAt = now))
        val history = if (previous.password.isNotEmpty() && previous.password != item.password) {
            (listOf(OldPassword(previous.password, now)) + previous.history).take(MAX_HISTORY)
        } else {
            previous.history
        }
        val next = item.copy(createdAt = previous.createdAt, updatedAt = now, history = history)
        return copy(items = items.map { if (it.id == item.id) next else it })
    }

    fun trash(id: String, now: Long) = change(id) { it.copy(deletedAt = now, updatedAt = now) }

    fun restore(id: String, now: Long) = change(id) { it.copy(deletedAt = null, updatedAt = now) }

    fun deleteForever(id: String) = copy(items = items.filter { it.id != id })

    fun purgeTrash(now: Long) =
        copy(items = items.filter { it.deletedAt == null || now - it.deletedAt < TRASH_KEEP_MS })

    /** Combines two vaults. When both hold the same item, the one changed last wins. */
    fun merge(other: VaultData): VaultData {
        val byId = LinkedHashMap<String, VaultItem>()
        items.forEach { byId[it.id] = it }
        other.items.forEach { incoming ->
            val mine = byId[incoming.id]
            if (mine == null || incoming.updatedAt > mine.updatedAt) byId[incoming.id] = incoming
        }
        val accountsById = LinkedHashMap<String, Account>()
        accounts.forEach { accountsById[it.id] = it }
        other.accounts.forEach { incoming ->
            val mine = accountsById[incoming.id]
            if (mine == null || incoming.updatedAt > mine.updatedAt) accountsById[incoming.id] = incoming
        }
        return VaultData(byId.values.toList(), accountsById.values.toList())
    }

    fun logins(accountId: String?): List<VaultItem> = active.filter {
        it.type == ItemType.LOGIN && (it.accountId?.takeIf { id -> accounts.any { a -> a.id == id } }) == accountId
    }

    fun saveAccount(account: Account, now: Long): VaultData {
        val next = account.copy(label = account.label.trim(), updatedAt = now)
        return if (accounts.any { it.id == account.id }) {
            copy(accounts = accounts.map { if (it.id == account.id) next else it })
        } else {
            copy(accounts = accounts + next)
        }
    }

    /** Removes the account only. Its logins stay, listed without an account. */
    fun removeAccount(id: String, now: Long) = copy(
        accounts = accounts.filter { it.id != id },
        items = items.map { if (it.accountId == id) it.copy(accountId = null, updatedAt = now) else it },
    )

    /**
     * Adds imported items, skipping those already here. With [accountId] every login goes to that
     * account. Without it, each login goes to the account named by its folder or its login email.
     */
    fun addImported(incoming: List<ImportedItem>, accountId: String?, now: Long): VaultData {
        val known = active.mapTo(HashSet()) { it.fingerprint() }
        val fresh = incoming.filter { known.add(it.item.fingerprint()) }
        val owners = accounts.toMutableList()
        fun ownerOf(entry: ImportedItem): String? {
            val email = listOf(entry.folder, entry.item.username).map(String::trim).find(EMAIL::matches) ?: return null
            val existing = owners.find { it.label.equals(email, ignoreCase = true) }
            return (existing ?: Account(label = email.lowercase(), updatedAt = now).also(owners::add)).id
        }
        val added = fresh.map { entry ->
            val item = entry.item
            val fields = if (entry.folder.isBlank() || EMAIL.matches(entry.folder.trim())) item.fields
            else item.fields + CustomField("Folder", entry.folder)
            item.copy(
                fields = fields,
                accountId = if (item.type == ItemType.LOGIN) accountId ?: ownerOf(entry) else null,
            )
        }
        return copy(items = items + added, accounts = owners)
    }

    private fun VaultItem.fingerprint() =
        listOf(type, name, username, password, uris, notes, card, totp)

    private fun change(id: String, block: (VaultItem) -> VaultItem) =
        copy(items = items.map { if (it.id == id) block(it) else it })

    companion object {
        private val EMAIL = Regex("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")
        const val MAX_HISTORY = 5
        const val TRASH_KEEP_MS = 30L * 24 * 60 * 60 * 1000
    }
}

/** An item read from another app's export, with the folder it was in there. */
data class ImportedItem(val item: VaultItem, val folder: String = "")
