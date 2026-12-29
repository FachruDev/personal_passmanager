package id.fch.brankas.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import id.fch.brankas.Biometric
import id.fch.brankas.R
import id.fch.brankas.core.Account
import id.fch.brankas.core.CardData
import id.fch.brankas.core.CustomField
import id.fch.brankas.core.DocumentKind
import id.fch.brankas.core.ItemType
import id.fch.brankas.core.KeyKind
import id.fch.brankas.core.VaultItem

@Composable
fun MainApp(tab: Tab, onTab: (Tab) -> Unit) {
    val ui = ui
    var practice by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        practice = Biometric.isEnabled(ui.activity) && System.currentTimeMillis() - ui.prefs.passwordTypedAt > PRACTICE_MS
    }
    BackHandler(ui.stack.size > 1) { ui.back() }
    BackHandler(ui.stack.size == 1 && tab != Tab.ACCOUNTS) { onTab(Tab.ACCOUNTS) }
    Box(Modifier.fillMaxSize()) {
        AnimatedContent(
            ui.stack.size to ui.stack.last(),
            transitionSpec = {
                val forward = targetState.first >= initialState.first
                (fadeIn(tween(260)) + slideInHorizontally(tween(460, easing = Glide)) { if (forward) it / 5 else -it / 5 }) togetherWith
                    (fadeOut(tween(140)) + slideOutHorizontally(tween(460, easing = Glide)) { if (forward) -it / 8 else it / 8 })
            },
            label = "screen",
        ) { (_, screen) ->
            when (screen) {
                Screen.Home -> Tabs(tab, onTab)
                is Screen.AccountLogins -> AccountScreen(screen.id)
                is Screen.Detail -> DetailScreen(screen.id)
                is Screen.Edit -> EditScreen(screen.item)
                Screen.Health -> HealthScreen()
                Screen.Trash -> TrashScreen()
                Screen.Import -> ImportScreen()
                Screen.ChangePassword -> ChangePasswordScreen()
                Screen.NewRecovery -> NewRecoveryScreen()
                Screen.MergeBackup -> MergeBackupScreen()
                Screen.Device -> DeviceScreen()
                Screen.Privacy -> PrivacyScreen()
                is Screen.Codes -> CodesScreen(screen.id)
                is Screen.ViewFile -> FileScreen(screen.itemId, screen.fileId)
            }
        }
        ToastHost(ui.toaster)
    }
    if (practice) PracticeSheet { practice = false }
}

@Composable
private fun Tabs(tab: Tab, onTab: (Tab) -> Unit) = Box(Modifier.fillMaxSize()) {
    var adding by remember { mutableStateOf(false) }
    AnimatedContent(
        tab, transitionSpec = { fadeIn(tween(280, 60)) togetherWith fadeOut(tween(100)) }, label = "tab",
    ) {
        when (it) {
            Tab.ACCOUNTS -> AccountsTab { adding = true }
            Tab.PERSONAL -> PersonalTab { adding = true }
            Tab.GENERATOR -> GeneratorTab()
            Tab.SETTINGS -> SettingsTab()
        }
    }
    NavIsland(tab, onTab) { adding = true }
    if (adding) AddSheet { adding = false }
}

/** Floating navigation: a pill for the four places and a separate button for adding. */
@Composable
private fun BoxScope.NavIsland(tab: Tab, onTab: (Tab) -> Unit, onAdd: () -> Unit) = Row(
    // Content fades out behind the island instead of colliding with it.
    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
        .background(Brush.verticalGradient(listOf(palette.ground.copy(alpha = 0f), palette.ground.copy(alpha = 0.94f))))
        .navigationBarsPadding().padding(top = 26.dp, bottom = 14.dp),
    Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
) {
    // On a narrow phone with large text the label would push the add button off the screen.
    val roomy = LocalConfiguration.current.screenWidthDp / LocalDensity.current.fontScale >= 290
    val soft = Color(0x3D16202B)
    Row(
        Modifier.shadow(22.dp, CircleShape, ambientColor = soft, spotColor = soft).clip(CircleShape).background(palette.core).padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        listOf(
            Triple(Tab.ACCOUNTS, R.drawable.ic_wallet, "Akun"),
            Triple(Tab.PERSONAL, R.drawable.ic_identification_card, "Data"),
            Triple(Tab.GENERATOR, R.drawable.ic_dice_five, "Acak"),
            Triple(Tab.SETTINGS, R.drawable.ic_gear_six, "Atur"),
        ).forEach { (id, icon, label) ->
            val on = id == tab
            Row(
                Modifier.clip(CircleShape).background(if (on) palette.ink else Color.Transparent)
                    .selectable(on, role = Role.Tab) { onTab(id) }.semantics { contentDescription = label }
                    .height(50.dp).padding(horizontal = if (roomy) 14.dp else 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(icon, null, color = if (on) palette.ground else palette.ink, size = 23.dp)
                AnimatedVisibility(
                    on && roomy, enter = expandHorizontally(spring(0.8f, Spring.StiffnessMediumLow)) + fadeIn(), exit = shrinkHorizontally(tween(180)) + fadeOut(tween(80)),
                ) { T(label, Modifier.padding(start = 8.dp), Type.strong, palette.ground, 1) }
            }
        }
    }
    RoundButton(
        R.drawable.ic_plus, "Tambah",
        Modifier.shadow(22.dp, CircleShape, ambientColor = soft, spotColor = soft).size(62.dp),
        back = palette.accent, color = palette.onAccent, onClick = onAdd,
    )
}

@Composable
private fun SearchField(query: String, onChange: (String) -> Unit) = Field(
    "Cari", query, onChange, Modifier.padding(bottom = 18.dp), hint = "Nama, username, atau situs",
    trailing = { if (query.isNotEmpty()) Glyph(R.drawable.ic_x, "Hapus pencarian") { onChange("") } else Box(Modifier.padding(12.dp)) { Icon(R.drawable.ic_magnifying_glass, null, color = palette.muted, size = 22.dp) } },
)

@Composable
private fun AccountsTab(onAdd: () -> Unit) {
    val ui = ui
    val data = ui.session.data
    var query by remember { mutableStateOf("") }
    Page("Akun", bottom = 120.dp, actions = { RoundButton(R.drawable.ic_lock_simple, "Kunci sekarang") { ui.session.lock() } }) {
        if (ui.session.saveFailed) Box(Modifier.padding(bottom = 16.dp)) {
            Notice("Perubahan terakhir belum tersimpan karena memori HP penuh. Kosongkan sedikit ruang, lalu coba simpan lagi.", color = palette.danger, action = "Coba simpan lagi") { ui.session.update { this } }
        }
        if (data.active.isEmpty() && data.accounts.isEmpty()) {
            Empty("Mulai dari akun utama Anda", "Tambahkan akun seperti fch1@gmail.com. Semua login yang memakai akun itu berkumpul di sana, terpisah dari akun lain.", "Tambah akun atau login", onAdd)
            QuietButton("Impor dari Bitwarden atau Chrome", Modifier.padding(6.dp, 4.dp), R.drawable.ic_download_simple) { ui.open(Screen.Import) }
            return@Page
        }
        SearchField(query) { query = it }
        if (query.isNotBlank()) {
            val found = data.active.filter { item -> item.matchesSearch(query, data.accounts.find { it.id == item.accountId }?.label) }
            if (found.isEmpty()) Empty("Tidak ada yang cocok", "Coba kata lain, atau sebagian dari nama situsnya.") else ItemList(found, showOwner = true)
            return@Page
        }
        if (ui.session.weakPassword) Box(Modifier.padding(bottom = 18.dp)) {
            Notice("Master password Anda masih mudah ditebak oleh orang yang berhasil mengambil file backup. Ganti dengan yang lebih panjang.", color = palette.danger, action = "Ganti master password") { ui.open(Screen.ChangePassword) }
        }
        BackupReminder()
        val loose = data.logins(null)
        val stack = data.accounts.map<Account, Account?> { it } + if (loose.isNotEmpty()) listOf(null) else emptyList()
        AccountStack(stack)
    }
}

/** Accounts as cards in a wallet. Each strip shows its name; the front card shows what is inside. */
@Composable
private fun AccountStack(accounts: List<Account?>) {
    val ui = ui
    val data = ui.session.data
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy((-72).dp)) {
        accounts.forEachIndexed { i, account ->
            val tone = accountTone(if (account == null) -1 else data.accounts.indexOf(account))
            val logins = data.logins(account?.id)
            val shape = RoundedCornerShape(30.dp)
            Column(
                Modifier.fillMaxWidth().press { ui.open(Screen.AccountLogins(account?.id)) }
                    .shadow(16.dp, shape, ambientColor = Color(0x4D16202B), spotColor = Color(0x4D16202B))
                    .clip(shape).background(tone.back).height(172.dp).padding(24.dp, 22.dp),
                Arrangement.SpaceBetween,
            ) {
                Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f)) {
                        T(account?.label ?: "Tanpa akun", style = Type.title, color = tone.ink, maxLines = 1)
                        T(if (logins.isEmpty()) "Belum ada login" else "${logins.size} login", style = Type.small, color = tone.ink.copy(alpha = 0.85f))
                    }
                    Icon(R.drawable.ic_caret_right, null, color = tone.ink, size = 20.dp)
                }
                if (i == accounts.lastIndex) {
                    T(logins.sortedByDescending { it.updatedAt }.take(4).joinToString(", ") { it.title() }, color = tone.ink, maxLines = 2)
                }
            }
        }
    }
}

@Composable
private fun BackupReminder() {
    val ui = ui
    val now = System.currentTimeMillis()
    if (ui.session.data.active.size < 3 || now - ui.prefs.backupAt < 30L * 24 * 60 * 60 * 1000) return
    val backup = rememberBackup()
    Box(Modifier.padding(bottom = 18.dp)) {
        Notice(
            if (ui.prefs.backupAt == 0L) "Belum ada backup. Kalau HP ini hilang, isinya ikut hilang." else "Backup terakhir sudah lebih dari sebulan.",
            R.drawable.ic_floppy_disk, palette.accent, "Buat backup", backup,
        )
    }
}

@Composable
private fun AccountScreen(id: String?) {
    val ui = ui
    val data = ui.session.data
    val account = data.accounts.find { it.id == id }
    val index = data.accounts.indexOf(account)
    var editing by remember { mutableStateOf(false) }
    val logins = data.logins(account?.id)
    Page("", ui::back, actions = {
        if (account != null) RoundButton(R.drawable.ic_pencil_simple, "Ubah akun") { editing = true }
        RoundButton(R.drawable.ic_plus, "Tambah login") { ui.open(Screen.Edit(VaultItem(accountId = account?.id))) }
    }) {
        val tone = accountTone(index)
        Tray(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 20.dp)) {
            Column(Modifier.fillMaxWidth().background(tone.back).padding(22.dp, 24.dp), Arrangement.spacedBy(6.dp)) {
                T(account?.label ?: "Tanpa akun", style = Type.title, color = tone.ink)
                T(if (logins.isEmpty()) "Belum ada login" else "${logins.size} login", style = Type.small, color = tone.ink.copy(alpha = 0.85f))
            }
        }
        if (logins.isEmpty()) Empty("Belum ada login di sini", "Simpan login yang didaftarkan dengan akun ini.", "Tambah login") { ui.open(Screen.Edit(VaultItem(accountId = account?.id))) }
        else ItemList(logins)
    }
    if (editing && account != null) AccountSheet(account) { editing = false }
}

@Composable
fun AccountSheet(account: Account?, onSaved: (Account) -> Unit = {}, onClose: () -> Unit) {
    val ui = ui
    var label by remember { mutableStateOf(account?.label.orEmpty()) }
    var deleting by remember { mutableStateOf(false) }
    val taken = ui.session.data.accounts.any { it.id != account?.id && it.label.equals(label.trim(), ignoreCase = true) }
    Sheet(onClose) {
        if (deleting && account != null) {
            T("Hapus akun ini?", style = Type.title)
            T("Login di dalamnya tidak ikut terhapus. Semuanya pindah ke \"Tanpa akun\".", color = palette.muted)
            PrimaryButton("Hapus akun", icon = R.drawable.ic_trash, color = palette.danger) {
                onClose()
                ui.back()
                ui.session.update { removeAccount(account.id, it) }
            }
            QuietButton("Batal", Modifier.fillMaxWidth()) { deleting = false }
            return@Sheet
        }
        T(if (account == null) "Akun baru" else "Ubah akun", style = Type.title)
        Field(
            "Nama akun", label, { label = it }, hint = "fch1@gmail.com",
            type = androidx.compose.ui.text.input.KeyboardType.Email, problem = if (taken) "Akun ini sudah ada." else null,
        )
        PrimaryButton("Simpan akun", icon = R.drawable.ic_check, enabled = label.isNotBlank() && !taken) {
            val next = account?.copy(label = label.trim()) ?: Account(label = label.trim())
            ui.session.update { saveAccount(next, it) }
            onSaved(next)
            onClose()
        }
        if (account != null) QuietButton("Hapus akun", Modifier.fillMaxWidth(), R.drawable.ic_trash, palette.danger) { deleting = true }
    }
}

@Composable
private fun PersonalTab(onAdd: () -> Unit) {
    val ui = ui
    val items = ui.session.data.active.filter { it.type != ItemType.LOGIN }
    Page("Data pribadi", bottom = 120.dp) {
        if (items.isEmpty()) {
            Empty("Belum ada data", "Simpan nomor KTP, KK, NPWP, SIM, paspor, rekening, atau kartu supaya mudah disalin saat dibutuhkan.", "Tambah data", onAdd)
            return@Page
        }
        val documents = items.filter { it.type == ItemType.DOCUMENT }.sortedBy { it.document }
        Column(Modifier, Arrangement.spacedBy(12.dp)) {
            documents.forEach { DocumentCard(it) }
            items.filter { it.type == ItemType.CARD }.forEach { DocumentCard(it) }
        }
        val keys = items.filter { it.type == ItemType.KEY }
        if (keys.isNotEmpty()) {
            T("Kunci", Modifier.padding(6.dp, if (keys.size == items.size) 0.dp else 28.dp, 6.dp, 12.dp), Type.title)
            ItemList(keys)
        }
        val notes = items.filter { it.type == ItemType.NOTE }
        if (notes.isNotEmpty()) {
            T("Catatan", Modifier.padding(6.dp, 28.dp, 6.dp, 12.dp), Type.title)
            ItemList(notes)
        }
    }
}

@Composable
private fun DocumentCard(item: VaultItem) {
    val ui = ui
    val card = item.type == ItemType.CARD
    val tone = if (card) cardTone else documentTone(item.document)
    val number = if (card) item.card?.number.orEmpty() else item.fields.firstOrNull { it.value.isNotEmpty() && it.name == item.document?.fields?.first() }?.value.orEmpty()
    Tray(Modifier.fillMaxWidth().press { ui.open(Screen.Detail(item.id)) }) {
        Row(Modifier.fillMaxWidth().background(tone.back).padding(start = 22.dp, end = 6.dp, top = 18.dp, bottom = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                T(item.kindLabel(), style = Type.title, color = tone.ink)
                T(item.name, color = tone.ink, maxLines = 1)
                if (number.isNotEmpty()) T(hidden(number), Modifier.padding(top = 10.dp), Type.secret, tone.ink)
            }
            if (number.isNotEmpty()) Glyph(R.drawable.ic_copy, "Salin nomor", tone.ink) { ui.copy(number, "Nomor") }
        }
    }
}

@Composable
fun ItemList(items: List<VaultItem>, showOwner: Boolean = false, onPick: ((VaultItem) -> Unit)? = null) {
    val ui = ui
    val data = ui.session.data
    Tray(Modifier.fillMaxWidth()) {
        items.sortedWith(compareByDescending<VaultItem> { it.favorite }.thenBy { it.title().lowercase() }).forEachIndexed { i, item ->
            if (i > 0) Line()
            val owner = data.accounts.indexOfFirst { it.id == item.accountId }
            val tone = if (item.type == ItemType.LOGIN) accountTone(owner) else if (item.type == ItemType.DOCUMENT) documentTone(item.document) else cardTone
            Row(
                Modifier.fillMaxWidth().press { if (onPick != null) onPick(item) else ui.open(Screen.Detail(item.id)) }
                    .heightIn(min = 72.dp).padding(start = 16.dp, end = 6.dp),
                Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
            ) {
                Box(Modifier.size(42.dp).clip(RoundedCornerShape(14.dp)).background(tone.back), Alignment.Center) {
                    T(item.title().take(1).uppercase(), style = Type.strong, color = tone.ink)
                }
                Column(Modifier.weight(1f)) {
                    T(item.title(), style = Type.strong, maxLines = 1)
                    val label = data.accounts.getOrNull(owner)?.label
                    val detail = when {
                        item.type != ItemType.LOGIN -> item.kindLabel()
                        showOwner && label != null && label != item.username -> listOf(item.username, "di $label").filter(String::isNotEmpty).joinToString(" ")
                        else -> item.username
                    }
                    if (detail.isNotEmpty()) T(detail, style = Type.small, color = palette.muted, maxLines = 1)
                }
                if (item.favorite) Icon(R.drawable.ic_star_fill, "Favorit", color = palette.accent, size = 18.dp)
                if (onPick == null && item.password.isNotEmpty()) Glyph(R.drawable.ic_copy, "Salin password ${item.title()}") { ui.copy(item.password, "Password") }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddSheet(onClose: () -> Unit) {
    val ui = ui
    var account by remember { mutableStateOf(false) }
    if (account) return AccountSheet(null, { ui.open(Screen.AccountLogins(it.id)) }, onClose)
    fun edit(item: VaultItem) { onClose(); ui.open(Screen.Edit(item)) }
    Sheet(onClose) {
        T("Tambah", style = Type.title)
        Tray(Modifier.fillMaxWidth()) {
            ActionRow(R.drawable.ic_key, "Login", "Username dan password sebuah situs atau aplikasi") { edit(VaultItem()) }
            Line()
            ActionRow(R.drawable.ic_user_circle_plus, "Akun", "Pemilik kumpulan login, misalnya fch1@gmail.com") { account = true }
            Line()
            ActionRow(R.drawable.ic_list_checks, "Kode cadangan", "Dari file atau teks yang diberikan sebuah layanan") { onClose(); ui.open(Screen.Codes(null)) }
            Line()
            ActionRow(R.drawable.ic_credit_card, "Kartu", "Debit atau kredit") { edit(VaultItem(type = ItemType.CARD, card = CardData())) }
            Line()
            ActionRow(R.drawable.ic_note, "Catatan", "Teks rahasia apa saja") { edit(VaultItem(type = ItemType.NOTE)) }
        }
        T("Data pribadi", Modifier.padding(top = 6.dp), Type.strong)
        FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
            DocumentKind.entries.forEach { kind ->
                Chip(kind.label(), false) {
                    edit(VaultItem(type = ItemType.DOCUMENT, document = kind, fields = kind.fields.map { CustomField(it, "") }))
                }
            }
        }
        T("Kunci lain", Modifier.padding(top = 6.dp), Type.strong)
        FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
            KeyKind.entries.forEach { kind ->
                Chip(kind.label(), false) {
                    edit(VaultItem(type = ItemType.KEY, key = kind, fields = kind.fields.map { (name, hidden) -> CustomField(name, "", hidden) }))
                }
            }
        }
    }
}
