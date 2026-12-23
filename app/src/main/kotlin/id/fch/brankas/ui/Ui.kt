package id.fch.brankas.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.staticCompositionLocalOf
import id.fch.brankas.Biometric
import id.fch.brankas.Clipboard
import id.fch.brankas.app
import id.fch.brankas.core.CorruptVaultException
import id.fch.brankas.core.DocumentKind
import id.fch.brankas.core.ItemType
import id.fch.brankas.core.RecoveryKey
import id.fch.brankas.core.VaultItem
import id.fch.brankas.core.WrongPasswordException
import kotlinx.coroutines.CancellationException

sealed interface Screen {
    data object Home : Screen
    data class AccountLogins(val id: String?) : Screen
    data class Detail(val id: String) : Screen
    data class Edit(val item: VaultItem) : Screen
    data object Health : Screen
    data object Trash : Screen
    data object Import : Screen
    data object ChangePassword : Screen
    data object NewRecovery : Screen
    data object MergeBackup : Screen
}

enum class Tab { ACCOUNTS, PERSONAL, GENERATOR, SETTINGS }

/** What every screen needs: the vault, navigation, and things only the activity can do. */
class Ui(val activity: Activity) {
    val app = activity.app
    val session = app.session
    val prefs = app.prefs
    val toaster = Toaster()
    val stack = mutableStateListOf<Screen>(Screen.Home)

    fun open(screen: Screen) { stack += screen }
    fun back() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
    fun replace(screen: Screen) { stack[stack.lastIndex] = screen }
    fun reset() { stack.clear(); stack += Screen.Home }

    fun copy(text: String, what: String, secret: Boolean = true) {
        Clipboard.copy(activity, text, secret)
        toaster.show(if (secret) "$what disalin, terhapus dalam 30 detik" else "$what disalin")
    }

    fun share(text: String) {
        app.expectReturn()
        activity.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
    }

    fun write(uri: Uri, bytes: ByteArray): Boolean = runCatching {
        // "wt" also shortens an existing longer file. The copy is read back before it is called a backup.
        activity.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(bytes) }
        activity.contentResolver.openInputStream(uri)!!.use { it.readBytes() }.contentEquals(bytes)
    }.getOrDefault(false)

    fun read(uri: Uri): ByteArray? = runCatching {
        activity.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
    }.getOrNull()

    fun <I> pick(launcher: ManagedActivityResultLauncher<I, *>, input: I) {
        app.expectReturn()
        runCatching { launcher.launch(input) }.onFailure { toaster.show("HP ini tidak punya aplikasi pemilih file") }
    }

    fun enableFingerprint(done: (Boolean) -> Unit = {}) {
        val key = session.vault?.copyKey() ?: return
        Biometric.enable(activity, key) { problem ->
            if (problem == Biometric.Problem.FAILED) toaster.show("Sidik jari belum bisa diaktifkan. Pastikan sudah terdaftar di pengaturan HP.")
            done(problem == null)
        }
    }
}

val LocalUi = staticCompositionLocalOf<Ui> { error("No Ui") }
val ui: Ui @Composable get() = LocalUi.current

/** Runs [work] and returns a message for the person when it fails. */
suspend fun explain(work: suspend () -> Unit): String? = try {
    work()
    null
} catch (e: CancellationException) {
    throw e
} catch (e: WrongPasswordException) {
    "Tidak cocok. Periksa lagi yang diketik."
} catch (e: RecoveryKey.InvalidPart) {
    "Bagian ${if (e.position == 1) "pertama" else "kedua"} salah ketik."
} catch (e: RecoveryKey.PartsDoNotMatch) {
    "Kedua bagian ini bukan pasangan. Pakai dua bagian berbeda dari kunci yang sama."
} catch (e: CorruptVaultException) {
    "File ini rusak atau bukan file Brankas."
} catch (e: OutOfMemoryError) {
    "Memori HP tidak cukup. Tutup aplikasi lain lalu coba lagi."
} catch (e: java.io.IOException) {
    "File tidak bisa ditulis. Periksa sisa memori HP."
}

fun DocumentKind.label(): String = when (this) {
    DocumentKind.PASPOR -> "Paspor"
    DocumentKind.AKTA -> "Akta lahir"
    DocumentKind.REKENING -> "Rekening bank"
    DocumentKind.KENDARAAN -> "Kendaraan"
    DocumentKind.LAINNYA -> "Lainnya"
    else -> name
}

fun VaultItem.kindLabel(): String = when (type) {
    ItemType.LOGIN -> "Login"
    ItemType.DOCUMENT -> document?.label() ?: "Dokumen"
    ItemType.CARD -> "Kartu"
    ItemType.NOTE -> "Catatan"
}

fun VaultItem.title(): String = name.ifBlank { username.ifBlank { kindLabel() } }

fun hidden(text: String): String = if (text.length <= 4) "••••" else "•••• " + text.takeLast(4)

fun VaultItem.matchesSearch(query: String, account: String?): Boolean {
    val text = listOf(name, username, notes, account.orEmpty()) + uris + fields.filter { !it.hidden }.map { it.value }
    return query.lowercase().split(' ').filter(String::isNotEmpty).all { word -> text.any { word in it.lowercase() } }
}
