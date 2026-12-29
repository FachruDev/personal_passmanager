package id.fch.brankas.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import id.fch.brankas.R
import id.fch.brankas.core.CardData
import id.fch.brankas.core.CustomField
import id.fch.brankas.core.ItemType
import id.fch.brankas.core.KeyKind
import id.fch.brankas.core.Totp
import id.fch.brankas.core.VaultItem
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/** Fields whose contents rarely fit on one line. */
private val LONG = setOf("Alamat", "Anggota keluarga", "Kunci privat", "Kunci publik", "Frasa pemulihan", "Kunci pemulihan")

private val indonesia = Locale.forLanguageTag("id-ID")
fun date(ms: Long): String = DateFormat.getDateInstance(DateFormat.LONG, indonesia).format(Date(ms))

/** One value of an item. Tapping it copies. */
@Composable
internal fun Value(label: String, value: String, secret: Boolean = false, style: TextStyle = Type.body) {
    val ui = ui
    var shown by remember(value) { mutableStateOf(!secret) }
    Row(
        Modifier.fillMaxWidth().press(label = "Salin $label") { ui.copy(value, label) }.heightIn(min = 68.dp).padding(start = 18.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = 12.dp)) {
            T(label, style = Type.small, color = palette.muted)
            T(if (shown) value else "••••••••••", style = if (secret) Type.secret else style)
        }
        if (secret) Glyph(if (shown) R.drawable.ic_eye_slash else R.drawable.ic_eye, if (shown) "Sembunyikan $label" else "Tampilkan $label") { shown = !shown }
        Glyph(R.drawable.ic_copy, "Salin $label") { ui.copy(value, label) }
    }
}

@Composable
private fun OneTimeCode(secret: String) {
    val totp = remember(secret) { Totp.parse(secret) } ?: return Value("Kunci 2FA", secret, true)
    var now by remember { mutableLongStateOf(System.currentTimeMillis() / 1000) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis() / 1000; delay(1000 - System.currentTimeMillis() % 1000) } }
    val ui = ui
    val code = totp.code(now)
    Row(
        Modifier.fillMaxWidth().press(label = "Salin kode") { ui.copy(code, "Kode") }.heightIn(min = 76.dp).padding(start = 18.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = 12.dp)) {
            T("Kode verifikasi, berganti dalam ${totp.secondsLeft(now)} detik", style = Type.small, color = palette.muted)
            T(code.chunked(3).joinToString(" "), style = Type.secretLarge)
        }
        Glyph(R.drawable.ic_copy, "Salin kode") { ui.copy(code, "Kode") }
    }
}

@Composable
fun DetailScreen(id: String) {
    val ui = ui
    val data = ui.session.data
    val item = data.active.find { it.id == id } ?: return
    val owner = data.accounts.indexOfFirst { it.id == item.accountId }
    var deleting by remember { mutableStateOf(false) }
    var history by remember { mutableStateOf(false) }
    val tone = when (item.type) {
        ItemType.LOGIN -> accountTone(owner)
        ItemType.DOCUMENT -> documentTone(item.document)
        else -> cardTone
    }
    Page("", ui::back, actions = {
        RoundButton(if (item.favorite) R.drawable.ic_star_fill else R.drawable.ic_star, if (item.favorite) "Hapus dari favorit" else "Jadikan favorit", color = if (item.favorite) palette.accent else palette.ink) {
            ui.session.update { upsert(item.copy(favorite = !item.favorite), it) }
        }
        RoundButton(R.drawable.ic_trash, "Hapus") { deleting = true }
        RoundButton(R.drawable.ic_pencil_simple, "Ubah") { ui.open(Screen.Edit(item)) }
    }) {
        val rows = buildList<@Composable () -> Unit> {
            if (item.username.isNotEmpty()) add { Value("Username", item.username) }
            if (item.password.isNotEmpty()) add { Value("Password", item.password, true) }
            if (item.totp.isNotEmpty()) add { OneTimeCode(item.totp) }
            item.card?.let { card ->
                if (card.number.isNotEmpty()) add { Value("Nomor kartu", card.number, true) }
                if (card.holder.isNotEmpty()) add { Value("Nama di kartu", card.holder) }
                if (card.expiry.isNotEmpty()) add { Value("Berlaku sampai", card.expiry) }
                if (card.cvv.isNotEmpty()) add { Value("CVV", card.cvv, true) }
                if (card.pin.isNotEmpty()) add { Value("PIN", card.pin, true) }
            }
            item.fields.filter { it.value.isNotEmpty() }.forEach { add { Value(it.name.ifBlank { "Tambahan" }, it.value, it.hidden) } }
            item.uris.forEach { uri -> add { if (uri.startsWith("androidapp://")) Value("Aplikasi", uri.removePrefix("androidapp://")) else Value("Situs", uri) } }
            if (item.notes.isNotEmpty()) add { Value("Catatan", item.notes) }
        }
        Tray(Modifier.fillMaxWidth().padding(top = 18.dp)) {
            Column(Modifier.fillMaxWidth().background(tone.back).padding(22.dp, 26.dp), Arrangement.spacedBy(4.dp)) {
                val document = item.type == ItemType.DOCUMENT
                T(if (document) item.kindLabel() else item.title(), style = Type.title, color = tone.ink)
                T(if (item.type == ItemType.LOGIN) data.accounts.getOrNull(owner)?.label ?: "Tanpa akun" else if (document) item.name else item.kindLabel(), style = Type.small, color = tone.ink.copy(alpha = 0.85f))
            }
            rows.forEachIndexed { i, row -> if (i > 0) Line(); row() }
            if (rows.isEmpty()) T("Belum diisi. Ketuk ikon pensil untuk melengkapi.", Modifier.padding(18.dp), color = palette.muted)
        }
        if (item.backupCodes.isNotEmpty()) CodesTray(item)
        if (item.files.isNotEmpty()) FilesTray(item)
        Column(Modifier.padding(6.dp, 18.dp), Arrangement.spacedBy(12.dp)) {
            if (item.type == ItemType.LOGIN) QuietButton(if (item.backupCodes.isEmpty()) "Simpan kode cadangan" else "Ubah kode cadangan", icon = R.drawable.ic_list_checks) { ui.open(Screen.Codes(item.id)) }
            AttachButton(item)
            T("Terakhir diubah ${date(item.updatedAt)}", style = Type.small, color = palette.muted)
            if (item.history.isNotEmpty()) QuietButton(if (history) "Sembunyikan password lama" else "Lihat password lama", icon = R.drawable.ic_clock) { history = !history }
        }
        if (history) Tray(Modifier.fillMaxWidth()) {
            item.history.forEachIndexed { i, old -> if (i > 0) Line(); Value("Diganti ${date(old.replacedAt)}", old.password, true) }
        }
    }
    if (deleting) ConfirmSheet("Hapus ${item.title()}?", "Masih bisa dikembalikan dari Sampah selama 30 hari.", "Hapus", { deleting = false }) {
        ui.back()
        ui.session.update { trash(item.id, it) }
        ui.toaster.show("Dipindahkan ke Sampah")
    }
}

@Composable
fun EditScreen(start: VaultItem) {
    val ui = ui
    val isNew = ui.session.data.items.none { it.id == start.id }
    val title = (if (isNew) "Tambah " else "Ubah ") + start.kindLabel().let { if (it.substringBefore(' ').drop(1).any(Char::isUpperCase)) it else it.replaceFirstChar(Char::lowercase) }
    var leaving by remember { mutableStateOf(false) }
    var changed by remember { mutableStateOf(false) }
    fun leave() { if (changed) leaving = true else ui.back() }
    BackHandler { leave() }
    Page(title, ::leave) {
        ItemForm(start, "Simpan", { changed = it }) { item ->
            ui.session.update { upsert(item, it) }
            if (isNew) ui.replace(Screen.Detail(item.id)) else ui.back()
            ui.toaster.show("Tersimpan")
        }
    }
    if (leaving) ConfirmSheet("Buang perubahan?", "Yang baru Anda ketik di halaman ini belum disimpan.", "Buang", { leaving = false }) { ui.back() }
}

@Composable
fun ItemForm(start: VaultItem, action: String, onChanged: (Boolean) -> Unit = {}, save: (VaultItem) -> Unit) {
    val ui = ui
    var item by remember { mutableStateOf(start) }
    var sites by remember { mutableStateOf(start.uris.joinToString("\n")) }
    var generating by remember { mutableStateOf(false) }
    var newAccount by remember { mutableStateOf(false) }
    fun change(next: VaultItem) { item = next; onChanged(next != start) }

    Column(Modifier, Arrangement.spacedBy(16.dp)) {
        Field(
            if (item.type == ItemType.DOCUMENT) "Label" else "Nama", item.name, { change(item.copy(name = it)) },
            hint = when (item.type) { ItemType.LOGIN -> "Tokopedia"; ItemType.DOCUMENT -> "Milik saya"; ItemType.CARD -> "BCA debit"; ItemType.NOTE -> "Judul"; ItemType.KEY -> if (item.key == KeyKind.WIFI) "Rumah" else "Laptop kerja" },
            capitals = KeyboardCapitalization.Sentences,
        )
        if (item.type == ItemType.LOGIN) {
            Column(Modifier, Arrangement.spacedBy(8.dp)) {
                T("Akun", Modifier.padding(start = 6.dp), Type.small, palette.muted)
                Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                    ui.session.data.accounts.forEach { a -> Chip(a.label, item.accountId == a.id) { change(item.copy(accountId = a.id, username = item.username.ifEmpty { a.label })) } }
                    Chip("Tanpa akun", item.accountId == null) { change(item.copy(accountId = null)) }
                    QuietButton("Akun baru", icon = R.drawable.ic_plus) { newAccount = true }
                }
            }
            Field("Username atau email", item.username, { change(item.copy(username = it)) }, type = KeyboardType.Email)
            Field(
                "Password", item.password, { change(item.copy(password = it)) }, secret = true,
                trailing = { Glyph(R.drawable.ic_dice_five, "Buat password acak", palette.accent) { generating = true } },
            )
            Field("Situs, satu per baris", sites, { sites = it; onChanged(true) }, lines = 2, hint = "https://tokopedia.com", type = KeyboardType.Uri)
            Field(
                "Kunci 2FA, kalau ada", item.totp, { change(item.copy(totp = it)) }, mono = true,
                problem = if (item.totp.isNotBlank() && Totp.parse(item.totp) == null) "Kunci ini belum bisa menghasilkan kode." else null,
            )
        }
        if (item.type == ItemType.CARD) {
            val card = item.card ?: CardData()
            Field("Nomor kartu", card.number, { change(item.copy(card = card.copy(number = it))) }, mono = true, type = KeyboardType.Number)
            Field("Nama di kartu", card.holder, { change(item.copy(card = card.copy(holder = it))) }, capitals = KeyboardCapitalization.Characters)
            Row(Modifier, Arrangement.spacedBy(12.dp)) {
                Field("Berlaku sampai", card.expiry, { change(item.copy(card = card.copy(expiry = it))) }, Modifier.weight(1f), hint = "04/29")
                Field("CVV", card.cvv, { change(item.copy(card = card.copy(cvv = it))) }, Modifier.weight(1f), secret = true)
            }
            Field("PIN", card.pin, { change(item.copy(card = card.copy(pin = it))) }, secret = true)
        }
        val template = item.document?.fields ?: item.key?.fields?.map { it.first }.orEmpty()
        if (item.key == KeyKind.RECOVERY) T("Untuk kunci dari layanan lain, misalnya BitLocker atau Apple. Kunci pemulihan Brankas sendiri harus disimpan di luar Brankas.", Modifier.padding(horizontal = 6.dp), Type.small, palette.muted)
        item.fields.forEachIndexed { i, field ->
            fun set(next: CustomField?) = change(item.copy(fields = item.fields.toMutableList().apply { if (next == null) removeAt(i) else set(i, next) }))
            if (field.name in template) {
                val lines = if (field.name in LONG) 3 else 1
                val key = item.type == ItemType.KEY
                Field(
                    field.name, field.value, { set(field.copy(value = it)) }, lines = lines, secret = field.hidden && lines == 1, mono = key && lines > 1,
                    capitals = if (key) KeyboardCapitalization.None else KeyboardCapitalization.Words,
                )
            } else {
                Column(Modifier, Arrangement.spacedBy(8.dp)) {
                    Field("Nama kolom", field.name, { set(field.copy(name = it)) }, trailing = { Glyph(R.drawable.ic_trash, "Hapus kolom") { set(null) } })
                    Field("Isi", field.value, { set(field.copy(value = it)) }, secret = field.hidden)
                    SwitchRow("Sembunyikan isinya", null, field.hidden) { set(field.copy(hidden = it)) }
                }
            }
        }
        Field("Catatan", item.notes, { change(item.copy(notes = it)) }, lines = if (item.type == ItemType.NOTE) 8 else 3, capitals = KeyboardCapitalization.Sentences)
        QuietButton("Tambah kolom", icon = R.drawable.ic_plus) { change(item.copy(fields = item.fields + CustomField("", ""))) }
        val empty = item.copy(uris = emptyList()) == start.copy(uris = emptyList()) && sites.isBlank() && item.name.isBlank()
        PrimaryButton(action, icon = R.drawable.ic_check, enabled = !empty) {
            save(item.copy(name = item.name.trim(), uris = sites.lines().map(String::trim).filter(String::isNotEmpty)))
        }
    }
    if (generating) Sheet({ generating = false }) {
        T("Password acak", style = Type.title)
        GeneratorPanel { password ->
            PrimaryButton("Pakai password ini", icon = R.drawable.ic_check) { change(item.copy(password = password)); generating = false }
        }
    }
    if (newAccount) AccountSheet(null, { a -> change(item.copy(accountId = a.id, username = item.username.ifEmpty { a.label })) }) { newAccount = false }
}

@Composable
fun TrashScreen() {
    val ui = ui
    val items = ui.session.data.trashed.sortedByDescending { it.deletedAt }
    var picked by remember { mutableStateOf<VaultItem?>(null) }
    Page("Sampah", ui::back) {
        if (items.isEmpty()) Empty("Sampah kosong", "Yang Anda hapus disimpan di sini selama 30 hari.")
        else Tray(Modifier.fillMaxWidth()) {
            items.forEachIndexed { i, item ->
                if (i > 0) Line()
                ActionRow(R.drawable.ic_trash, item.title(), "${item.kindLabel()}, dihapus ${date(item.deletedAt ?: 0)}") { picked = item }
            }
        }
    }
    picked?.let { item ->
        Sheet({ picked = null }) {
            T(item.title(), style = Type.title)
            PrimaryButton("Kembalikan", icon = R.drawable.ic_arrow_clockwise) { ui.session.update { restore(item.id, it) }; picked = null }
            QuietButton("Hapus selamanya", Modifier.fillMaxWidth(), R.drawable.ic_trash, palette.danger) { ui.session.update { deleteForever(item.id) }; picked = null }
        }
    }
}
