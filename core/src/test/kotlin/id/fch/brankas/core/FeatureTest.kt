package id.fch.brankas.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FeatureTest {
    // RFC 6238 appendix B
    @Test fun `totp matches the rfc vectors`() {
        val sha1 = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"
        val sha256 = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQGEZA"
        val sha512 = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQGEZDGNA"
        fun code(secret: String, alg: String, t: Long) =
            Totp.parse("otpauth://totp/A%20B:me?secret=$secret&algorithm=$alg&digits=8&issuer=A")!!.code(t)
        assertEquals("94287082", code(sha1, "SHA1", 59))
        assertEquals("46119246", code(sha256, "SHA256", 59))
        assertEquals("90693936", code(sha512, "SHA512", 59))
        assertEquals("65353130", code(sha1, "SHA1", 20000000000))
        assertEquals("287082", Totp.parse("gezd gnbv gy3t qojq gezd gnbv gy3t qojq")!!.code(59))
        assertEquals(1, Totp.parse(sha1)!!.secondsLeft(59))
    }

    @Test fun `bad totp secrets are refused`() {
        listOf("", "abc", "bukan rahasia 189", "otpauth://hotp/x?secret=GEZDGNBVGY3TQOJQ", "otpauth://totp/x")
            .forEach { assertNull(Totp.parse(it), it) }
    }

    @Test fun `generated passwords follow the options`() {
        repeat(300) {
            val p = Generator.password(PasswordOptions(length = 8))
            assertEquals(8, p.length)
            assertTrue(p.any(Char::isUpperCase) && p.any(Char::isLowerCase) && p.any(Char::isDigit))
            assertTrue(p.any { !it.isLetterOrDigit() } && p.none { it in "Il1O0o" })
        }
        assertTrue(Generator.password(PasswordOptions(30, false, false, true, false)).all(Char::isDigit))
        assertEquals(7776, Generator.words.toSet().size)
        assertEquals(5, Generator.passphrase(5, " ").split(" ").size)
    }

    @Test fun `strength and health`() {
        assertFalse(Strength.goodMaster("password1234"))
        assertFalse(Strength.goodMaster("aaaaaaaaaaaaaaaa"))
        repeat(200) { Generator.passphrase(4, " ").let { assertTrue(Strength.goodMaster(it), it) } }
        // Passed the old rule. One graphics card gets through these in days or less.
        listOf("sayangkamu2024", "jakartaindonesia1945", "nasigorengayam", "Bandung12345!").forEach { assertFalse(Strength.goodMaster(it), it) }
        val strong = Generator.password(PasswordOptions())
        val health = VaultData(
            listOf(
                VaultItem(name = "a", password = "123456"), VaultItem(name = "b", password = strong),
                VaultItem(name = "c", password = strong), VaultItem(name = "d", password = "123456", deletedAt = 1),
            ),
        ).health()
        assertEquals(listOf("a"), health.weak.map { it.name })
        assertEquals(listOf(listOf("b", "c")), health.reused.map { g -> g.map { it.name } })
    }

    @Test fun `sites match by exact host or below it`() {
        val item = VaultItem(uris = listOf("https://www.tokopedia.com/login", "androidapp://com.tokopedia.tkpd"))
        fun web(host: String) = SiteMatch.matches(item, host, "com.android.chrome")
        assertTrue(web("tokopedia.com"))
        assertTrue(web("accounts.tokopedia.com"))
        listOf("tokopedia.com.evil.site", "eviltokopedia.com", "com", "t0kopedia.com", "").forEach { assertFalse(web(it), it) }
        assertTrue(SiteMatch.matches(item, null, "com.tokopedia.tkpd"))
        assertFalse(SiteMatch.matches(item, null, "com.tokopedia.tkpd.fake"))
        assertFalse(SiteMatch.matches(item, "evil.site", "com.tokopedia.tkpd"))
        assertFalse(SiteMatch.matches(VaultItem(uris = listOf("com", "1.1")), "9.1.1.com", null))
        assertFalse(SiteMatch.matches(VaultItem(uris = listOf("")), "", null))
    }

    @Test fun `imports bitwarden json and round trips through export`() {
        val json = """{"encrypted":false,"folders":[{"id":"f1","name":"Kerja"}],"items":[
          {"type":1,"name":"GitHub","notes":null,"favorite":true,"folderId":"f1","fields":[{"name":"kode","value":"9","type":1}],
           "login":{"username":"u","password":"p","totp":"GEZDGNBVGY3TQOJQ","uris":[{"match":null,"uri":"https://github.com"}]}},
          {"type":2,"name":"Catatan","notes":"isi","secureNote":{"type":0}},
          {"type":3,"name":"Kartu","card":{"cardholderName":"F","number":"4111","expMonth":"4","expYear":"2029","code":"123","brand":"Visa"}},
          {"type":4,"name":"KTP","identity":{"firstName":"F","ssn":null}},
          {"type":5,"name":"Server","sshKey":{"privateKey":"P","publicKey":"U","keyFingerprint":"S"}}]}"""
        val imported = Transfer.import(json, 5)
        val items = imported.map { it.item }
        assertEquals(listOf(ItemType.LOGIN, ItemType.NOTE, ItemType.CARD, ItemType.NOTE, ItemType.KEY), items.map { it.type })
        assertEquals("Kerja", imported[0].folder)
        assertTrue(items[0].fields.single().hidden)
        assertEquals("04/29", assertNotNull(items[2].card).expiry)
        assertEquals("firstName", items[3].fields.single().name)
        assertEquals(KeyKind.SSH, items[4].key)
        assertEquals(CustomField("Kunci privat", "P", true), items[4].fields[0])
        // Bitwarden's own SSH type needs a valid key, so these leave as a note with fields.
        val simple = items.dropLast(1)
        val again = Transfer.import(Transfer.toBitwardenJson(VaultData(simple)), 5)
        assertEquals(simple.map { it.copy(id = "") }, again.map { it.item.copy(id = "") })
        assertEquals(4, VaultData(simple).addImported(again, null, 5).items.size)
    }

    @Test fun `accounts keep logins apart`() {
        fun login(name: String, user: String, folder: String = "") =
            ImportedItem(VaultItem(name = name, username = user), folder)
        val data = VaultData().addImported(
            listOf(
                login("Netflix", "fch1@gmail.com"), login("Netflix", "fch2@gmail.com"),
                login("Forum", "FCH1@gmail.com"), login("Game", "ryu", "fch2@gmail.com"), login("Wifi", "admin", "Rumah"),
            ),
            null, 1,
        )
        assertEquals(listOf("fch1@gmail.com", "fch2@gmail.com"), data.accounts.map { it.label })
        val (one, two) = data.accounts.map { it.id }
        assertEquals(listOf("Netflix", "Forum"), data.logins(one).map { it.name })
        assertEquals(listOf("Netflix", "Game"), data.logins(two).map { it.name })
        assertEquals(listOf("Wifi"), data.logins(null).map { it.name })
        assertEquals(CustomField("Folder", "Rumah"), data.logins(null)[0].fields.single())
        // Exporting to Bitwarden and back keeps the same separation.
        val back = VaultData().addImported(Transfer.import(Transfer.toBitwardenJson(data), 2), null, 2)
        assertEquals(2, back.logins(back.accounts.first { it.label == "fch2@gmail.com" }.id).size)
        val removed = data.removeAccount(one, 9)
        assertEquals(5, removed.active.size)
        assertEquals(3, removed.logins(null).size)
        assertEquals(1, VaultData().addImported(listOf(login("a", "z@z.id")), "acc", 1).items.count { it.accountId == "acc" })
    }

    @Test fun `imports csv with quotes and line breaks`() {
        val csv = "\uFEFFname,url,username,password,note\r\nToko,https://toko.id/a,saya,\"a,\"\"b\"\"\",\"baris 1\nbaris 2\"\r\n,https://x.co.id,u,p,\r\n"
        val items = Transfer.import(csv, 1).map { it.item }
        assertEquals(listOf("a,\"b\"", "p"), items.map { it.password })
        assertEquals("baris 1\nbaris 2", items[0].notes)
        assertEquals("x.co.id", items[1].name)
    }

    @Test fun `explains files it cannot import`() {
        fun reason(text: String) = assertFailsWith<ImportException> { Transfer.import(text, 1) }.reason
        assertEquals(ImportException.Reason.ENCRYPTED_EXPORT, reason("""{"encrypted":true,"data":"x"}"""))
        assertEquals(ImportException.Reason.UNKNOWN_FORMAT, reason("halo dunia"))
        assertEquals(ImportException.Reason.UNKNOWN_FORMAT, reason("{rusak"))
        assertEquals(ImportException.Reason.EMPTY, reason("name,url,username,password\n"))
    }

    @Test fun `finds backup codes in downloaded files`() {
        val github = List(16) { "a%04d-b%04d".format(it, it) }
        assertEquals(github, BackupCodes.find(github.joinToString("\n", postfix = "\n")))
        val google = """
            SAVE YOUR BACKUP CODES
            Keep these backup codes somewhere safe but accessible.

            1. 1234 5678     6. 6234 5678
            2. 2234 5678     7. 7234 5678
            3. 3234 5678     8. 8234 5678
            4. 4234 5678     9. 9234 5678
            5. 5234 5678    10. 0234 5678

            (fch1@gmail.com)

            * You can only use each backup code once.
            * Need more? Visit https://g.co/2sv
            * These codes were generated on: Dec 29, 2026.
        """.trimIndent()
        assertEquals(10, BackupCodes.find(google).size)
        assertTrue("0234 5678" in BackupCodes.find(google) && "6234 5678" in BackupCodes.find(google))
        // A code can happen to have no digit at all.
        val discord = "These are your Discord backup codes for account ryu@contoh.id. Keep them safe!\n\n* a1b2-c3d4\n* 9xyz-kk21\n* abcd-efgh\n"
        assertEquals(listOf("a1b2-c3d4", "9xyz-kk21", "abcd-efgh"), BackupCodes.find(discord))
        assertEquals(listOf("12345678", "23456789"), BackupCodes.find("12345678 23456789"))
        assertEquals(listOf("a1b20-c3d40", "zz99-yy88"), BackupCodes.find("a1b20-c3d40\nzz99-yy88\n"))
        assertEquals(listOf("ABCDE-FGHJK-LMNPQ-RSTUV-WXYZ2"), BackupCodes.find("Your new code is\r\nABCDE-FGHJK-LMNPQ-RSTUV-WXYZ2\r\n"))
        listOf("", "halo dunia", "Simpan file ini baik-baik ya", "dibuat 2026-12-29 pukul 10").forEach { assertEquals(emptyList(), BackupCodes.find(it), it) }
    }

    @Test fun `used codes stay used when the list is edited`() {
        val item = VaultItem(backupCodes = listOf(BackupCode("a1", 7), BackupCode("b2")))
        assertEquals(listOf(BackupCode("a1", 7), BackupCode("c3")), item.withCodes(BackupCodes.lines(" a1 \n\nc3\nc3")).backupCodes)
        val exported = Transfer.import(Transfer.toBitwardenJson(VaultData(listOf(item))), 1).single().item.fields
        assertEquals(listOf("Kode cadangan, terpakai" to "a1", "Kode cadangan" to "b2"), exported.map { it.name to it.value })
        assertTrue(exported.all { it.hidden })
    }

    @Test fun `stored files keep their bytes`() {
        for (size in 0..5) {
            val bytes = ByteArray(size) { (200 + it).toByte() }
            val file = StoredFile.of("x", bytes)
            assertEquals(size, file.size)
            assertTrue(bytes.contentEquals(file.bytes()))
        }
    }
}
