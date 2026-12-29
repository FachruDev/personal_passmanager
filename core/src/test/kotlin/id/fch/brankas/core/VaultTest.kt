package id.fch.brankas.core

import java.io.File
import java.nio.file.Files
import java.util.Base64
import javax.crypto.Cipher
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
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
        for (size in listOf(0, 3, 16, 92, 170, 202, file.size - 1)) {
            assertFailsWith<CorruptVaultException> { VaultCrypto.open(file.copyOf(size), password) }
        }
    }

    @Test fun `every save uses a new nonce`() {
        val vault = VaultCrypto.create(password, code, data, fast)
        val files = List(50) { vault.encrypt() }
        assertEquals(50, files.map { it.copyOfRange(201, 213).toList() }.toSet().size)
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

    /** Made by version 1.0 with its default settings. */
    private fun oldFile(name: String) = VaultTest::class.java.getResourceAsStream("/version-1/$name")!!.readBytes()

    @Test fun `files from version 1 open and become version 2`() {
        val file = oldFile("sample.brankas")
        val parts = oldFile("sample.parts").decodeToString().lines()
        val recovery = RecoveryKey.combine(parts[2], parts[0])
        val old = VaultCrypto.open(file, password)
        assertEquals(data, old.data)
        assertTrue(old.outdated)
        assertEquals(data, VaultCrypto.openWithRecovery(file, recovery).data)
        assertEquals(data, VaultCrypto.openWithKey(file, old.copyKey()).data)
        // Until the password is typed, saving keeps the old version and stays readable both ways.
        val saved = old.with(VaultData()).encrypt()
        assertEquals(1, saved[4])
        assertEquals(VaultData(), VaultCrypto.open(saved, password).data)
        assertEquals(VaultData(), VaultCrypto.openWithRecovery(saved, recovery).data)

        assertFailsWith<WrongPasswordException> { old.upgrade("salah") }
        val new = old.upgrade(password)
        val upgraded = new.encrypt()
        assertEquals(2, upgraded[4])
        assertFalse(VaultCrypto.open(upgraded, password).outdated)
        assertEquals(data, VaultCrypto.openWithRecovery(upgraded, recovery).data)
        // The fingerprint holds the vault key, so that must survive the upgrade.
        assertEquals(data, VaultCrypto.openWithKey(upgraded, old.copyKey()).data)
        old.wipe()
        assertEquals(data, VaultCrypto.open(new.encrypt(), password).data)

        val changed = VaultCrypto.openWithRecovery(file, recovery).changePassword("password baru yang panjang").encrypt()
        assertEquals(2, changed[4])
        assertEquals(data, VaultCrypto.openWithRecovery(changed, recovery).data)
    }

    @Test fun `files from version 1 point 1 of the app still open`() {
        val file = VaultTest::class.java.getResourceAsStream("/version-2/sample.brankas")!!.readBytes()
        val opened = VaultCrypto.open(file, password)
        assertFalse(opened.outdated)
        assertEquals(data, opened.data)
        val item = data.items[0].copy(backupCodes = listOf(BackupCode("a1b2", 5)), files = listOf(StoredFile.of("kode.txt", byteArrayOf(1, -2, 3))))
        val saved = opened.with(VaultData(listOf(item))).encrypt()
        assertEquals(listOf(item), VaultCrypto.open(saved, password).data.items)
        val parts = VaultTest::class.java.getResourceAsStream("/version-2/sample.parts")!!.readBytes().decodeToString().lines()
        assertEquals(listOf(item), VaultCrypto.openWithRecovery(saved, RecoveryKey.combine(parts[0], parts[2])).data.items)
    }

    @Test fun `opening an old backup reveals nothing that opens newer files`() {
        val first = VaultCrypto.create(password, code, data, fast)
        val next = first.changePassword("password baru yang panjang")
        val old = first.encrypt()
        val key = VaultCrypto.unwrap(old.copyOf(201), VaultCrypto.bytes(password))
        val plain = VaultCrypto.gcm(Cipher.DECRYPT_MODE, key, old.copyOfRange(201, 213), old.copyOf(201), old.copyOfRange(213, old.size))
        val payload = VaultCrypto.json.decodeFromString(Payload.serializer(), plain.decodeToString())
        assertNull(payload.recoveryKey)
        val public = Base64.getDecoder().decode(payload.recoveryPublic)
        val file = next.encrypt()
        assertFailsWith<CorruptVaultException> { VaultCrypto.openWithKey(file, key.copyOf()) }
        assertFailsWith<CorruptVaultException> { VaultCrypto.openWithKey(file, public) }
        assertFailsWith<WrongPasswordException> { VaultCrypto.openWithRecovery(file, public) }
    }

    @Test fun `any changed byte of the recovery slot is rejected`() {
        val file = VaultCrypto.create(password, code, data, fast).encrypt()
        for (i in 93 until 201) {
            val broken = file.copyOf().also { it[i] = (it[i].toInt() xor 1).toByte() }
            val error = runCatching { VaultCrypto.openWithRecovery(broken, code) }.exceptionOrNull()
            assertTrue(error is WrongPasswordException || error is CorruptVaultException, "byte $i: $error")
        }
        val zero = file.copyOf().also { it.fill(0, 109, 141) }
        assertFailsWith<WrongPasswordException> { VaultCrypto.openWithRecovery(zero, code) }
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
            val item = data.items[0].copy(backupCodes = listOf(BackupCode("a1b2-c3d4")), files = listOf(StoredFile.of("../kode.txt", "a1b2-c3d4".toByteArray())))
            File(it).writeBytes(VaultCrypto.create(password, code, VaultData(listOf(item))).encrypt())
            File("$it.parts").writeText(RecoveryKey.split(code).joinToString("\n"))
        }
    }
}
