package id.fch.brankas.core

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VaultTest {
    private val fast = KdfParams(memoryKiB = 19 * 1024, iterations = 2, parallelism = 1)
    private val password = "kuda-laut naik sepeda 7"
    private val code = RecoveryKey.generate()
    private val data = VaultData(listOf(VaultItem(id = "a", name = "Bank", username = "fch", password = "rahasia-é-🔐")))

    @Test fun `opens with the right password only`() {
        val file = VaultCrypto.create(password, code, data, fast).encrypt()
        assertEquals(data, VaultCrypto.open(file, password).data)
        assertFailsWith<WrongPasswordException> { VaultCrypto.open(file, "$password ") }
        assertFailsWith<WrongPasswordException> { VaultCrypto.open(file, "") }
    }

    @Test fun `file does not contain readable text`() {
        val file = VaultCrypto.create(password, code, data, fast).encrypt().toString(Charsets.ISO_8859_1)
        listOf("Bank", "fch", "rahasia", "username", password).forEach { assertFalse(it in file) }
    }

    @Test fun `any changed byte is rejected`() {
        val file = VaultCrypto.create(password, code, data, fast).encrypt()
        for (i in file.indices) {
            val broken = file.copyOf().also { it[i] = (it[i].toInt() xor 1).toByte() }
            val error = runCatching { VaultCrypto.open(broken, password) }.exceptionOrNull()
            assertTrue(error is WrongPasswordException || error is CorruptVaultException, "byte $i: $error")
        }
        for (size in listOf(0, 3, 92, 170, file.size - 1)) {
            assertFailsWith<CorruptVaultException> { VaultCrypto.open(file.copyOf(size), password) }
        }
    }

    @Test fun `every save uses a new nonce`() {
        val vault = VaultCrypto.create(password, code, data, fast)
        val files = List(50) { vault.encrypt() }
        assertEquals(50, files.map { it.copyOfRange(169, 181).toList() }.toSet().size)
    }

    @Test fun `hardware key path opens the same vault and wipe disables it`() {
        val vault = VaultCrypto.create(password, code, data, fast)
        val file = vault.encrypt()
        assertEquals(data, VaultCrypto.openWithKey(file, vault.copyKey()).data)
        vault.wipe()
        assertContentEquals(ByteArray(32), vault.copyKey())
        assertFailsWith<CorruptVaultException> { VaultCrypto.openWithKey(file, ByteArray(32)) }
    }

    @Test fun `recovery key opens the vault and survives password changes`() {
        val old = VaultCrypto.create(password, code, data, fast)
        val byCode = VaultCrypto.openWithRecovery(old.encrypt(), code)
        assertEquals(data, byCode.data)
        val new = byCode.changePassword("password baru yang panjang")
        assertFalse(old.copyKey().contentEquals(new.copyKey()))
        val file = new.encrypt()
        assertFailsWith<WrongPasswordException> { VaultCrypto.open(file, password) }
        assertFailsWith<CorruptVaultException> { VaultCrypto.openWithKey(file, old.copyKey()) }
        assertEquals(data, VaultCrypto.open(file, "password baru yang panjang").data)
        assertEquals(data, VaultCrypto.openWithRecovery(file, code).data)
        assertFailsWith<WrongPasswordException> { VaultCrypto.openWithRecovery(file, RecoveryKey.generate()) }
        // One kind of secret must not work in the other's place.
        assertFailsWith<WrongPasswordException> { VaultCrypto.openWithRecovery(file, VaultCrypto.bytes("password baru yang panjang")) }
    }

    @Test fun `new recovery key replaces the old one`() {
        val vault = VaultCrypto.create(password, code, data, fast)
        val other = RecoveryKey.generate()
        assertFailsWith<WrongPasswordException> { vault.changeRecovery("salah", other) }
        val file = vault.changeRecovery(password, other).encrypt()
        assertEquals(data, VaultCrypto.openWithRecovery(file, other).data)
        assertEquals(data, VaultCrypto.open(file, password).data)
        assertFailsWith<WrongPasswordException> { VaultCrypto.openWithRecovery(file, code) }
    }

    @Test fun `any two of three recovery parts rebuild the key`() {
        repeat(100) {
            val secret = RecoveryKey.generate()
            val parts = RecoveryKey.split(secret)
            for (i in 0..2) for (j in 0..2) if (i != j) assertContentEquals(secret, RecoveryKey.combine(parts[i], parts[j]))
        }
        val parts = RecoveryKey.split(code)
        assertTrue(parts.all { it.length == 41 && RecoveryKey.isValidPart(it) }, parts.toString())
        assertContentEquals(code, RecoveryKey.combine(parts[0].lowercase().replace("-", " "), parts[2]))
        assertFailsWith<RecoveryKey.PartsDoNotMatch> { RecoveryKey.combine(parts[0], parts[0]) }
        assertFailsWith<RecoveryKey.PartsDoNotMatch> { RecoveryKey.combine(parts[0], RecoveryKey.split(code)[1]) }
        for (i in parts[1].indices.filter { parts[1][it] != '-' }) {
            val typo = parts[1].replaceRange(i, i + 1, if (parts[1][i] == 'A') "B" else "A")
            assertEquals(2, assertFailsWith<RecoveryKey.InvalidPart> { RecoveryKey.combine(parts[0], typo) }.position)
        }
        assertFailsWith<RecoveryKey.InvalidPart> { RecoveryKey.combine("", parts[0]) }
    }

    @Test fun `password typed as composed or decomposed characters is the same`() {
        val file = VaultCrypto.create("caf\u00e9 pagi hari", code, data, fast).encrypt()
        assertEquals(data, VaultCrypto.open(file, "cafe\u0301 pagi hari").data)
    }

    @Test fun `weak or absurd kdf settings are refused`() {
        assertFailsWith<IllegalArgumentException> { KdfParams(memoryKiB = 1024) }
        assertFailsWith<IllegalArgumentException> { KdfParams(memoryKiB = Int.MAX_VALUE) }
    }

    @Test fun `storage keeps previous file and recovers from damage`() {
        val dir = Files.createTempDirectory("vault").toFile()
        val storage = VaultStorage(dir)
        assertFalse(storage.exists)
        val first = VaultCrypto.create(password, code, data, fast)
        storage.write(first.encrypt())
        storage.write(first.with(VaultData()).encrypt())
        assertEquals(VaultData(), storage.open { VaultCrypto.open(it, password) }.data)
        File(dir, "vault.brankas").writeBytes(ByteArray(200))
        assertEquals(data, storage.open { VaultCrypto.open(it, password) }.data)
        assertFailsWith<WrongPasswordException> { storage.open { VaultCrypto.open(it, "x") } }
        storage.write(first.encrypt(), forgetPrevious = true)
        assertEquals(listOf("vault.brankas"), dir.list()!!.toList())
    }

    @Test fun `history, trash and merge`() {
        var d = VaultData().upsert(VaultItem(id = "x", password = "1"), 10)
        for (n in 2..9) d = d.upsert(d.items[0].copy(password = "$n"), 10L * n)
        assertEquals(listOf("8", "7", "6", "5", "4"), d.items[0].history.map { it.password })
        assertEquals(10, d.items[0].createdAt)
        val trashed = d.trash("x", 1000)
        assertTrue(trashed.active.isEmpty())
        assertEquals(1, trashed.purgeTrash(1000 + VaultData.TRASH_KEEP_MS - 1).items.size)
        assertEquals(0, trashed.purgeTrash(1000 + VaultData.TRASH_KEEP_MS).items.size)
        assertEquals("9", trashed.restore("x", 2000).active[0].password)
        val merged = d.merge(VaultData(listOf(VaultItem(id = "x", password = "old", updatedAt = 1), VaultItem(id = "y"))))
        assertEquals(listOf("9", ""), merged.items.map { it.password })
        assertEquals("new", d.merge(VaultData(listOf(VaultItem(id = "x", password = "new", updatedAt = 999)))).items[0].password)
    }

    @Test fun `write sample for the recovery script`() {
        System.getenv("BRANKAS_SAMPLE")?.let {
            File(it).writeBytes(VaultCrypto.create(password, code, data).encrypt())
            File("$it.parts").writeText(RecoveryKey.split(code).joinToString("\n"))
        }
    }
}
