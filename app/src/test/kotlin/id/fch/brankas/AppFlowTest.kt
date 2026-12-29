package id.fch.brankas

import android.app.Activity
import android.app.assist.AssistStructure
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import com.github.takahirom.roborazzi.captureScreenRoboImage
import id.fch.brankas.core.Account
import id.fch.brankas.core.CardData
import id.fch.brankas.core.CustomField
import id.fch.brankas.core.DocumentKind
import id.fch.brankas.core.ItemType
import id.fch.brankas.core.KeyKind
import id.fch.brankas.core.RecoveryKey
import id.fch.brankas.core.StoredFile
import id.fch.brankas.core.VaultCrypto
import id.fch.brankas.core.VaultItem
import id.fch.brankas.ui.Pictures
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class AppFlowTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val password = "kopi susu di teras sore"
    private val session get() = rule.activity.app.session

    private fun shot(name: String) {
        rule.waitForIdle()
        captureScreenRoboImage("build/shots/$name.png")
    }

    private fun tap(text: String) = rule.onNodeWithText(text).performScrollTo().performClick()
    private fun press(label: String) = rule.onNodeWithContentDescription(label).performClick()
    private fun field(label: String) = rule.onNode(
        hasSetTextAction() and SemanticsMatcher("label $label") {
            it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(label) == true
        },
    )
    private fun type(label: String, text: String) = field(label).run { performScrollTo(); performTextInput(text) }
    private fun waitFor(text: String, substring: Boolean = false) =
        rule.waitUntil(20_000) { rule.onAllNodesWithText(text, substring).fetchSemanticsNodes().isNotEmpty() }

    /** Walks through the setup and returns the recovery parts as shown on screen. */
    private fun setUp(shots: Boolean = false): List<String> {
        if (shots) shot("01-mulai")
        tap("Buat brankas baru")
        type("Master password", "password1234")
        type("Ketik sekali lagi", "password1234")
        tap("Lanjut")
        rule.onNodeWithText("Masih mudah ditebak. Tambahkan satu atau dua kata lagi.").assertExists()
        listOf("Master password", "Ketik sekali lagi").forEach { field(it).performTextClearance(); type(it, password) }
        if (shots) shot("02-master-password")
        tap("Lanjut")
        waitFor("Bagian 1")
        val parts = rule.onAllNodes(SemanticsMatcher("part") { node -> node.config.getOrNull(SemanticsProperties.Text)?.any { it.text.matches(Regex("[123]-[A-Z0-9 \n]{30,}")) } == true })
            .fetchSemanticsNodes().map { it.config[SemanticsProperties.Text].first().text }
        assertEquals(3, parts.size)
        if (shots) shot("03-kunci-pemulihan")
        rule.onNodeWithText("Buat brankas").assertIsNotEnabled()
        for (i in 0..2) rule.onAllNodes(isToggleable())[i].performScrollTo().performClick()
        val asked = (1..3).first { n -> rule.onAllNodesWithText("Ketik 4 karakter terakhir dari bagian $n").fetchSemanticsNodes().isNotEmpty() }
        type("Ketik 4 karakter terakhir dari bagian $asked", "XXXX")
        tap("Buat brankas")
        rule.onNodeWithText("Belum sama dengan bagian $asked di atas.").assertExists()
        field("Ketik 4 karakter terakhir dari bagian $asked").performTextClearance()
        type("Ketik 4 karakter terakhir dari bagian $asked", parts[asked - 1].takeLast(4))
        tap("Buat brankas")
        rule.waitUntil(20_000) { session.vault != null }
        waitFor("Aktifkan sidik jari")
        if (shots) shot("03b-sidik-jari")
        tap("Nanti saja")
        waitFor("Mulai dari akun utama Anda")
        return parts
    }

    private fun fill() = rule.runOnUiThread {
        val one = Account(label = "fch1@gmail.com")
        val two = Account(label = "fch2@gmail.com")
        val work = Account(label = "kerja@contoh.co.id")
        session.update { now -> listOf(one, two, work).fold(this) { d, a -> d.saveAccount(a, now) } }
        fun login(name: String, user: String, pass: String, a: Account?, site: String = "", star: Boolean = false, totp: String = "") = VaultItem(
            name = name, username = user, password = pass, accountId = a?.id, uris = listOf("https://$site"), favorite = star, totp = totp,
        )
        listOf(
            login("Tokopedia", "fch1@gmail.com", "rT7#kq9!vLx2Pz&w", one, "tokopedia.com", true),
            login("Netflix", "fch1@gmail.com", "aP4%mm2^Kd8*Ue6s", one, "netflix.com"),
            login("GitHub", "fch-satu", "Zx9!Qe3@Wr5#Ty7u", one, "github.com", totp = "GEZDGNBVGY3TQOJQ"),
            login("Netflix", "fch2@gmail.com", "netflix123", two, "netflix.com"),
            login("Steam", "ryu", "netflix123", two, "steampowered.com"),
            login("Slack", "kerja@contoh.co.id", "Hn6&Jm4*Bv2(Cx1)", work, "slack.com"),
            login("Wifi rumah", "", "Gt5^Fr4%De3\$Sw2#", null),
            VaultItem(type = ItemType.DOCUMENT, name = "Milik saya", document = DocumentKind.KTP, fields = listOf(CustomField("NIK", "3201010101900001"), CustomField("Nama", "Contoh Nama"), CustomField("Alamat", "Jl. Contoh 1"))),
            VaultItem(type = ItemType.DOCUMENT, name = "Keluarga", document = DocumentKind.KK, fields = listOf(CustomField("Nomor KK", "3201010101100002"))),
            VaultItem(type = ItemType.DOCUMENT, name = "Milik saya", document = DocumentKind.NPWP, fields = listOf(CustomField("NPWP", "091234567890123"))),
            VaultItem(type = ItemType.CARD, name = "Debit harian", card = CardData("CONTOH NAMA", "4111111111111111", "04/29", "123", "123456")),
            VaultItem(type = ItemType.NOTE, name = "Kode loker", notes = "Loker 12, kode 4471"),
        ).forEach { item -> session.update { upsert(item, it) } }
    }

    @Test fun `set up, forget the password, recover with two parts`() {
        assertTrue(rule.activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
        val parts = setUp()
        rule.runOnUiThread { session.update { upsert(VaultItem(id = "x", name = "Tetap ada", password = "p"), it) } }
        waitFor("Tanpa akun")
        press("Kunci sekarang")
        waitFor("Brankas terkunci")
        assertNull(session.vault)
        type("Master password", "salah total")
        tap("Buka")
        waitFor("Tidak cocok. Periksa lagi yang diketik.")
        shot("05-terkunci")
        tap("Lupa password")
        waitFor("Lupa master password")
        shot("06-lupa-password")
        rule.onNodeWithText("Pakai kunci pemulihan").performClick()
        type("Bagian pertama", parts[2])
        type("Bagian kedua", parts[2])
        tap("Buka")
        rule.waitForIdle()
        rule.onNodeWithText("Kedua bagian ini bukan pasangan", substring = true).assertExists()
        field("Bagian kedua").performTextClearance()
        type("Bagian kedua", parts[0])
        tap("Buka")
        waitFor("Buat master password baru")
        val fresh = "master password baru saya 88"
        type("Master password", fresh)
        type("Ketik sekali lagi", fresh)
        tap("Simpan password baru")
        waitFor("Tanpa akun")
        val file = File(rule.activity.filesDir, "vault.brankas").readBytes()
        assertEquals("Tetap ada", VaultCrypto.open(file, fresh).data.items.single().name)
        assertNotNull(runCatching { VaultCrypto.open(file, password) }.exceptionOrNull())
        // Reopen with the new password through the screen.
        press("Kunci sekarang")
        waitFor("Brankas terkunci")
        type("Master password", fresh)
        tap("Buka")
        waitFor("Tanpa akun")
    }

    @Test fun `a vault from version 1 is upgraded when the password is typed`() {
        val directory = rule.activity.filesDir
        fun sample(name: String) = File("../core/src/test/resources/version-1/$name")
        rule.activityRule.scenario.close()
        listOf("vault.brankas", "vault.previous").forEach { sample("sample.brankas").copyTo(File(directory, it)) }
        val fresh = Session(directory)
        fun run(work: suspend () -> Unit) {
            var done = false
            CoroutineScope(Dispatchers.Main).launch { work(); done = true }
            rule.waitUntil(20_000) { shadowOf(Looper.getMainLooper()).idle(); done }
        }
        val parts = sample("sample.parts").readLines()
        run { fresh.unlock("kuda-laut naik sepeda 7") }
        assertFalse(fresh.vault!!.outdated)
        assertEquals("Bank", fresh.data.items.single().name)
        val file = File(directory, "vault.brankas").readBytes()
        assertEquals(2, file[4].toInt())
        assertFalse(File(directory, "vault.previous").exists())
        assertEquals("Bank", VaultCrypto.openWithRecovery(file, RecoveryKey.combine(parts[0], parts[1])).data.items.single().name)
        run { fresh.lock(); fresh.unlock("kuda-laut naik sepeda 7") }
        assertEquals("Bank", fresh.data.items.single().name)

        // An old backup restored on a new phone.
        val phone = File(directory, "baru").apply { mkdir() }
        val restored = Session(phone)
        run { restored.adoptBackup(sample("sample.brankas").readBytes(), "kuda-laut naik sepeda 7", null) }
        assertEquals(2, File(phone, "vault.brankas").readBytes()[4].toInt())
        assertFalse(restored.weakPassword)
        // The old rule let this one through, so a restored backup can still have it.
        val weak = File(directory, "lemah").apply { mkdir() }
        val easy = Session(weak)
        run { easy.adoptBackup(VaultCrypto.create("Bandung12345!", RecoveryKey.generate()).encrypt(), "Bandung12345!", null) }
        assertTrue(easy.weakPassword)
        val other = File(directory, "lain").apply { mkdir() }
        val recovered = Session(other)
        run { recovered.adoptBackup(sample("sample.brankas").readBytes(), null, RecoveryKey.combine(parts[2], parts[1])) }
        assertTrue(recovered.needsNewPassword)
        run { recovered.changePassword("password pengganti 123") }
        assertEquals("Bank", VaultCrypto.open(File(other, "vault.brankas").readBytes(), "password pengganti 123").data.items.single().name)
    }

    @Test fun `typing stays out of the keyboard's memory and other password managers`() {
        tap("Buat brankas baru")
        field("Master password").performClick()
        rule.waitForIdle()
        val info = EditorInfo()
        fun views(view: View): List<View> = listOf(view) + (view as? ViewGroup)?.let { group -> (0 until group.childCount).flatMap { views(group.getChildAt(it)) } }.orEmpty()
        assertNotNull(views(rule.activity.window.decorView).single(View::onCheckIsTextEditor).onCreateInputConnection(info))
        assertTrue(info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0)
        val structure = AssistStructure::class.java.getDeclaredConstructor(Activity::class.java, Boolean::class.java, Int::class.java)
            .apply { isAccessible = true }.newInstance(rule.activity, true, 0)
        fun inputs(node: AssistStructure.ViewNode): Int =
            (if (node.autofillType == View.AUTOFILL_TYPE_TEXT) 1 else 0) + (0 until node.childCount).sumOf { inputs(node.getChildAt(it)) }
        assertEquals(0, (0 until structure.windowNodeCount).sumOf { inputs(structure.getWindowNodeAt(it).rootViewNode) })
    }

    @Test fun `accounts stay apart, items can be added, copied, trashed`() {
        setUp(shots = true)
        shot("04-kosong")
        fill()
        waitFor("fch2@gmail.com")
        shot("10-akun")
        rule.onNodeWithText("fch1@gmail.com").performClick()
        waitFor("GitHub")
        rule.onNodeWithText("Steam").assertDoesNotExist()
        rule.onNodeWithText("Slack").assertDoesNotExist()
        shot("11-isi-akun")
        rule.onNodeWithText("GitHub").performClick()
        waitFor("fch-satu")
        rule.onNodeWithText("Zx9!Qe3@Wr5#Ty7u").assertDoesNotExist()
        shot("12-detail")
        press("Tampilkan Password")
        rule.onNodeWithText("Zx9!Qe3@Wr5#Ty7u").assertExists()
        rule.onAllNodesWithText("Password").onFirst().performClick()
        val clipboard = rule.activity.getSystemService(ClipboardManager::class.java)
        assertEquals("Zx9!Qe3@Wr5#Ty7u", clipboard.primaryClip!!.getItemAt(0).text.toString())
        Clipboard.clear(rule.activity)
        assertFalse(clipboard.hasPrimaryClip())
        press("Hapus")
        rule.onNodeWithText("Hapus GitHub?").assertExists()
        rule.onAllNodesWithText("Hapus").onLast().performClick()
        rule.waitUntil { session.data.trashed.size == 1 }
        waitFor("Netflix")
        press("Tambah login")
        waitFor("Tambah login")
        type("Nama", "Shopee")
        type("Username atau email", "fch1@gmail.com")
        press("Buat password acak")
        waitFor("Pakai password ini")
        shot("13-password-acak")
        rule.onNodeWithText("Pakai password ini").performScrollTo().performClick()
        type("Situs, satu per baris", "https://shopee.co.id\nshopee.com")
        shot("14-tambah-login")
        tap("Simpan")
        rule.waitUntil { session.data.active.any { it.name == "Shopee" } }
        val saved = session.data.active.single { it.name == "Shopee" }
        assertEquals(20, saved.password.length)
        assertEquals(listOf("https://shopee.co.id", "shopee.com"), saved.uris)
        assertEquals("fch1@gmail.com", session.data.accounts.single { it.id == saved.accountId }.label)
    }

    @Test fun `personal data, generator and settings`() {
        setUp()
        fill()
        waitFor("fch2@gmail.com")
        press("Data")
        waitFor("KTP")
        shot("20-data-pribadi")
        rule.onNodeWithText("KTP").performClick()
        waitFor("3201010101900001")
        shot("21-ktp")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        press("Tambah")
        waitFor("Paspor")
        shot("22-tambah")
        rule.onNodeWithText("Paspor").performScrollTo().performClick()
        waitFor("Tambah paspor")
        type("Nomor paspor", "X1234567")
        shot("23-tambah-paspor")
        tap("Simpan")
        rule.waitUntil { session.data.active.any { it.document == DocumentKind.PASPOR } }
        waitFor("X1234567")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        press("Acak")
        shot("24-generator")
        press("Atur")
        waitFor("Isi otomatis")
        shot("25-atur")
        tap("Periksa password")
        waitFor("Dipakai berulang")
        shot("26-periksa")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        waitFor("Isi otomatis")
        rule.onNodeWithText("Kebijakan privasi").performScrollTo()
        repeat(2) { rule.onRoot().performTouchInput { swipeUp() } } // clear of the tab bar
        shot("26b-atur-bawah")
        rule.onNodeWithText("Kebijakan privasi").performClick()
        waitFor("Data yang dikumpulkan")
        shot("27-privasi")
    }

    /** Answers the file picker that is open now, as if the person chose a file with this content. */
    private fun choose(name: String, bytes: ByteArray) {
        val uri = Uri.parse("content://berkas/$name")
        rule.waitForIdle()
        rule.runOnUiThread {
            val asked = shadowOf(rule.activity).nextStartedActivityForResult
            shadowOf(rule.activity.contentResolver).registerInputStreamSupplier(uri) { bytes.inputStream() }
            shadowOf(rule.activity).receiveResult(asked.intent, Activity.RESULT_OK, Intent().setData(uri))
        }
    }

    private fun onDisk() = VaultCrypto.open(File(rule.activity.filesDir, "vault.brankas").readBytes(), password).data

    @Test fun `backup codes and files go into the vault`() {
        setUp()
        fill()
        waitFor("fch2@gmail.com")
        press("Tambah")
        shot("50-tambah")
        tap("Kode cadangan")
        waitFor("Ambil dari file")
        tap("Ambil dari file")
        val download = "Simpan kode ini. Dibuat 2026-12-29\n\n" + (0..9).joinToString("\n") { "a1b2$it-c3d4$it" }
        choose("github-recovery-codes.txt", download.toByteArray())
        waitFor("10 kode")
        rule.onNodeWithText("Simpan").assertIsNotEnabled()
        tap("Pilih login")
        waitFor("Kode ini untuk login mana?")
        rule.onAllNodesWithText("GitHub").onLast().performScrollTo().performClick()
        rule.waitForIdle()
        shot("51-kode-cadangan")
        tap("Simpan")
        waitFor("Tersimpan. Hapus file aslinya?")
        val stored = onDisk().items.single { it.name == "GitHub" }
        assertEquals("a1b20-c3d40", stored.backupCodes.first().code)
        assertEquals(download, stored.files.single().bytes().decodeToString())
        shot("52-hapus-asli")
        rule.onNodeWithText("Biarkan").performClick()
        waitFor("Sisa 10 dari 10")
        rule.onNodeWithText("a1b20-c3d40").assertDoesNotExist()
        rule.onNodeWithContentDescription("Tampilkan kode").performScrollTo().performClick()
        rule.onNodeWithText("a1b20-c3d40").assertExists()
        rule.onNodeWithContentDescription("Tandai kode 1 terpakai").performScrollTo().performClick()
        waitFor("Sisa 9 dari 10")
        shot("53-detail-kode")
        // New codes from the service replace the old list, and what was already used stays marked.
        tap("Ubah kode cadangan")
        waitFor("Kode, satu per baris")
        field("Kode, satu per baris").performTextClearance()
        type("Kode, satu per baris", "a1b20-c3d40\nzz99-yy88")
        tap("Simpan")
        waitFor("Sisa 1 dari 2")
        tap("github-recovery-codes.txt")
        waitFor("di GitHub", substring = true)
        rule.onNodeWithText("Dibuat 2026-12-29", substring = true).assertExists()
        shot("54-file")
        press("Hapus file")
        rule.onAllNodesWithText("Hapus").onLast().performClick()
        rule.waitUntil(20_000) { session.data.active.single { it.name == "GitHub" }.files.isEmpty() }
    }

    @Test fun `large photos are shrunk and other large files refused`() {
        setUp()
        fill()
        waitFor("fch2@gmail.com")
        press("Data")
        waitFor("KTP")
        rule.onNodeWithText("KTP").performClick()
        waitFor("Lampirkan file")
        val random = java.util.Random(1)
        val photo = Bitmap.createBitmap(IntArray(3000 * 1500) { if (it % 5 == 0) random.nextInt() or (0xFF shl 24) else (0xFF shl 24) or (it % 3000) / 12 * 0x010101 }, 3000, 1500, Bitmap.Config.ARGB_8888)
        val bytes = ByteArrayOutputStream().also { photo.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        assertTrue("${bytes.size}", bytes.size > StoredFile.MAX_BYTES)
        tap("Lampirkan file")
        choose("ktp.png", bytes)
        waitFor("Tersimpan. Hapus file aslinya?")
        rule.onNodeWithText("Biarkan").performClick()
        val file = onDisk().items.single { it.document == DocumentKind.KTP }.files.single()
        assertEquals("ktp.jpg", file.name)
        assertEquals(2400, Pictures.decode(file.bytes(), 9999)!!.width)
        tap("ktp.jpg")
        rule.waitUntil(20_000) { rule.onAllNodes(SemanticsMatcher("picture") { it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains("ktp.jpg") == true }).fetchSemanticsNodes().isNotEmpty() }
        shot("55-foto")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        waitFor("Lampirkan file")
        tap("Lampirkan file")
        choose("besar.zip", ByteArray(StoredFile.MAX_BYTES + 1))
        waitFor("File ini terlalu besar. Batasnya 2 MB per file.")
        assertEquals(1, session.data.active.single { it.document == DocumentKind.KTP }.files.size)
    }

    @Test fun `other keys and the phone check`() {
        val device = rule.activity
        Settings.Secure.putString(device.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, "com.pencuri/.Layanan:com.pencuri/.Dua")
        setUp()
        press("Tambah")
        tap("Kunci API")
        waitFor("Tambah kunci API")
        type("Nama", "OpenWeather")
        type("Kunci API", "sk-rahasia-1")
        shot("56-kunci")
        tap("Simpan")
        rule.waitUntil(20_000) { session.data.active.any { it.key == KeyKind.API } }
        waitFor("Kunci API")
        rule.onNodeWithText("sk-rahasia-1").assertDoesNotExist()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        press("Tambah")
        tap("Kunci SSH")
        waitFor("Tambah kunci SSH")
        type("Kunci privat", "BARIS-SATU\nBARIS-DUA")
        assertTrue(field("Kunci privat").fetchSemanticsNode().config[SemanticsProperties.EditableText].text.all { it == '•' })
        tap("Simpan")
        rule.waitUntil(20_000) { session.data.active.any { it.key == KeyKind.SSH && it.fields[0].value == "BARIS-SATU\nBARIS-DUA" } }
        waitFor("Kunci privat")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        press("Data")
        waitFor("OpenWeather")
        press("Atur")
        waitFor("Periksa keamanan HP")
        tap("Periksa keamanan HP")
        waitFor("Ada aplikasi yang boleh membaca layar")
        rule.onNodeWithText("com.pencuri memakai izin", substring = true).assertExists()
        shot("57-keamanan-hp")
        assertEquals(13L, DeviceCheck.patchAge("2025-11-05", LocalDate.parse("2026-12-29")))
        assertNull(DeviceCheck.patchAge("", LocalDate.parse("2026-12-29")))
    }

    @Test fun `apps with accessibility access cannot look inside`() {
        fun all(view: View): List<View> = listOf(view) + (view as? ViewGroup)?.let { group -> (0 until group.childCount).flatMap { all(group.getChildAt(it)) } }.orEmpty()
        rule.waitForIdle()
        assertTrue(all(rule.activity.window.decorView).all { it.isAccessibilityDataSensitive })
    }

    @Test @Config(qualifiers = "w400dp-h860dp-night-xhdpi")
    fun `dark theme`() {
        setUp()
        fill()
        waitFor("fch2@gmail.com")
        shot("30-gelap-akun")
        press("Data")
        waitFor("KTP")
        shot("31-gelap-data")
        press("Atur")
        waitFor("Isi otomatis")
        shot("32-gelap-atur")
    }

    @Test @Config(qualifiers = "w320dp-h640dp-xhdpi", fontScale = 1.5f)
    fun `small phone with large text`() {
        setUp()
        fill()
        waitFor("fch2@gmail.com")
        shot("40-kecil-akun")
        press("Acak")
        shot("41-kecil-generator")
    }
}
