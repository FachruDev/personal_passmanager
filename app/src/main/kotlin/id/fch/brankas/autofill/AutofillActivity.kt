package id.fch.brankas.autofill

import android.content.Intent
import android.os.Bundle
import android.view.autofill.AutofillId
import android.view.autofill.AutofillManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import id.fch.brankas.R
import id.fch.brankas.app
import id.fch.brankas.core.Generator
import id.fch.brankas.core.ItemType
import id.fch.brankas.core.PasswordOptions
import id.fch.brankas.core.SiteMatch
import id.fch.brankas.core.VaultItem
import id.fch.brankas.protectWindow
import id.fch.brankas.ui.BrankasTheme
import id.fch.brankas.ui.Empty
import id.fch.brankas.ui.Field
import id.fch.brankas.ui.ItemForm
import id.fch.brankas.ui.ItemList
import id.fch.brankas.ui.LocalUi
import id.fch.brankas.ui.Notice
import id.fch.brankas.ui.Page
import id.fch.brankas.ui.PrimaryButton
import id.fch.brankas.ui.QuietButton
import id.fch.brankas.ui.Sheet
import id.fch.brankas.ui.T
import id.fch.brankas.ui.ToastHost
import id.fch.brankas.ui.Type
import id.fch.brankas.ui.Ui
import id.fch.brankas.ui.VaultGate
import id.fch.brankas.ui.matchesSearch
import id.fch.brankas.ui.palette
import id.fch.brankas.ui.title

/** Opens over another app, to choose a login for it or to save one that was just typed there. */
class AutofillActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        protectWindow()
        enableEdgeToEdge()
        val ui = Ui(this)
        val saving = if (intent.hasExtra(PACKAGE)) null else pendingSave.also { pendingSave = null }
        if (!intent.hasExtra(PACKAGE) && saving == null) return finish()
        setContent {
            BrankasTheme {
                CompositionLocalProvider(LocalUi provides ui) {
                    VaultGate {
                        Box(Modifier.fillMaxSize()) {
                            if (saving != null) SaveScreen(ui, saving) else PickScreen(ui)
                            ToastHost(ui.toaster)
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun PickScreen(ui: Ui) {
        val host = intent.getStringExtra(HOST)
        val caller = intent.getStringExtra(PACKAGE)
        val insecure = intent.getBooleanExtra(INSECURE, false)
        val unknown = intent.getBooleanExtra(UNKNOWN, false)
        val data = ui.session.data
        val logins = data.active.filter { it.type == ItemType.LOGIN }
        val fitting = if (unknown) emptyList() else logins.filter { SiteMatch.matches(it, host, caller) }
        val address = host?.let { "https://$it" } ?: SiteMatch.appUri(caller.orEmpty())
        var query by remember { mutableStateOf("") }
        var asking by remember { mutableStateOf<VaultItem?>(null) }
        var creating by remember { mutableStateOf(false) }

        if (creating) {
            BackHandler { creating = false }
            val draft = remember {
                VaultItem(name = host?.let(SiteMatch::host).orEmpty(), password = Generator.password(PasswordOptions()), uris = if (unknown) emptyList() else listOf(address))
            }
            Page("Login baru", { creating = false }) {
                ItemForm(draft, "Simpan dan isi") { item -> ui.session.update { upsert(item, it) }; fill(item) }
            }
            return
        }
        Page("Isi login", { finish() }) {
            T("Untuk ${host ?: caller}", Modifier.padding(6.dp, 0.dp, 6.dp, 18.dp), color = palette.muted)
            Column(Modifier, Arrangement.spacedBy(16.dp)) {
                if (insecure) Notice("Situs ini tidak memakai koneksi aman (HTTPS). Password yang diisi bisa terbaca di jaringan.", color = palette.danger)
                if (unknown) Notice("Brankas tidak bisa memastikan situs apa yang sedang dibuka di aplikasi ini. Periksa sendiri alamatnya sebelum mengisi.", color = palette.danger)
                if (fitting.isNotEmpty() && query.isBlank()) ItemList(fitting, showOwner = true) { fill(it) }
                Field("Cari login lain", query, { query = it }, hint = "Nama, username, atau akun")
                val found = when {
                    query.isNotBlank() -> logins.filter { item -> item.matchesSearch(query, data.accounts.find { it.id == item.accountId }?.label) }
                    fitting.isEmpty() -> logins
                    else -> emptyList()
                }
                if (found.isNotEmpty()) ItemList(found, showOwner = true) { if (it in fitting) fill(it) else asking = it }
                else if (query.isNotBlank()) Empty("Tidak ada yang cocok", "Coba kata lain atau buat login baru.")
                QuietButton("Buat login baru", Modifier.fillMaxWidth(), R.drawable.ic_plus) { creating = true }
            }
        }
        asking?.let { item ->
            Sheet({ asking = null }) {
                T("Isi ${item.title()} di sini?", style = Type.title)
                if (unknown) {
                    T("Pastikan alamat situsnya benar dan bukan situs tiruan.", color = palette.muted)
                    PrimaryButton("Isi", icon = R.drawable.ic_check) { fill(item) }
                } else {
                    T("Login ini belum terhubung dengan ${host ?: caller}. Pastikan alamatnya benar dan bukan situs tiruan.", color = palette.muted)
                    PrimaryButton("Isi dan ingat", icon = R.drawable.ic_check) {
                        ui.session.update { upsert(item.copy(uris = item.uris + address), it) }
                        fill(item)
                    }
                    QuietButton("Isi sekali ini saja", Modifier.fillMaxWidth()) { fill(item) }
                }
            }
        }
    }

    @Composable
    private fun SaveScreen(ui: Ui, typed: VaultItem) {
        val existing = remember {
            ui.session.data.active.firstOrNull { item ->
                item.type == ItemType.LOGIN && item.username.equals(typed.username, ignoreCase = true) && typed.uris.any { it in item.uris || sameSite(item, it) }
            }
        }
        val start = remember {
            existing?.copy(password = typed.password)
                ?: typed.copy(accountId = ui.session.data.accounts.find { it.label.equals(typed.username, ignoreCase = true) }?.id)
        }
        Page(if (existing == null) "Simpan login ini?" else "Perbarui password?", { finish() }) {
            ItemForm(start, if (existing == null) "Simpan" else "Perbarui") { item ->
                ui.session.update { upsert(item, it) }
                finish()
            }
        }
    }

    private fun sameSite(item: VaultItem, address: String) =
        if (address.startsWith("androidapp://")) SiteMatch.matches(item, null, address.removePrefix("androidapp://"))
        else SiteMatch.matches(item, SiteMatch.host(address), null)

    private fun fill(item: VaultItem) {
        @Suppress("DEPRECATION")
        fun id(name: String): AutofillId? = intent.getParcelableExtra(name)
        val dataset = AutofillReply.dataset(this, id(USERNAME), id(PASSWORD), item, item.title(), item.username)
        if (dataset != null) setResult(RESULT_OK, Intent().putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT, dataset))
        finish()
    }

    companion object {
        const val USERNAME = "username"
        const val PASSWORD = "password"
        const val PACKAGE = "package"
        const val HOST = "host"
        const val INSECURE = "insecure"
        const val UNKNOWN = "unknown"

        /** A login typed in another app, waiting for the person to confirm saving it. */
        var pendingSave: VaultItem? = null
    }
}
