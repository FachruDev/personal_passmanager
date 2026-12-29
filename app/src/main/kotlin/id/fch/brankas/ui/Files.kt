package id.fch.brankas.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import id.fch.brankas.R
import id.fch.brankas.core.BackupCode
import id.fch.brankas.core.BackupCodes
import id.fch.brankas.core.ItemType
import id.fch.brankas.core.StoredFile
import id.fch.brankas.core.VaultItem
import id.fch.brankas.core.withCodes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException

fun size(bytes: Int): String = when {
    bytes < 1024 -> "$bytes byte"
    bytes < 1024 * 1024 -> "${(bytes + 512) / 1024} KB"
    else -> "%.1f MB".format(java.util.Locale.forLanguageTag("id-ID"), bytes / 1048576f)
}

/** The contents as text, or null for anything that is not plain text. */
internal fun ByteArray.asText(): String? = try {
    Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(this)).toString().removePrefix("\uFEFF")
        .takeIf { text -> text.none { it.isISOControl() && it !in "\n\r\t" } }
} catch (e: CharacterCodingException) {
    null
}

/** The codes of a login. Tapping one copies it; the check mark notes that it has been used. */
@Composable
fun CodesTray(item: VaultItem) {
    val ui = ui
    var shown by remember { mutableStateOf(false) }
    val left = item.backupCodes.count { it.usedAt == null }
    fun mark(code: BackupCode) = ui.session.update { now ->
        val current = items.find { it.id == item.id } ?: return@update this
        upsert(current.copy(backupCodes = current.backupCodes.map { if (it.code == code.code) it.copy(usedAt = if (code.usedAt == null) now else null) else it }), now)
    }
    Tray(Modifier.fillMaxWidth().padding(top = 18.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 4.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                T("Kode cadangan", style = Type.strong)
                T("Sisa $left dari ${item.backupCodes.size}", style = Type.small, color = if (left <= 2) palette.danger else palette.muted)
            }
            Glyph(if (shown) R.drawable.ic_eye_slash else R.drawable.ic_eye, if (shown) "Sembunyikan kode" else "Tampilkan kode") { shown = !shown }
        }
        if (left <= 2) T("Buat kode baru di situsnya sebelum habis, lalu simpan di sini.", Modifier.padding(18.dp, 0.dp, 18.dp, 10.dp), Type.small, palette.muted)
        item.backupCodes.forEachIndexed { i, code ->
            Line()
            val used = code.usedAt != null
            Row(
                Modifier.fillMaxWidth().press(label = "Salin kode ${i + 1}") { ui.copy(code.code, "Kode") }.heightIn(min = 52.dp).padding(start = 18.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                T(
                    if (shown) code.code else "••••••••••", Modifier.weight(1f).padding(vertical = 10.dp),
                    Type.secret.copy(textDecoration = if (used) TextDecoration.LineThrough else null), if (used) palette.muted else palette.ink,
                )
                if (used) T("Terpakai", style = Type.small, color = palette.muted)
                Glyph(if (used) R.drawable.ic_arrow_clockwise else R.drawable.ic_check, if (used) "Kode ${i + 1} belum terpakai" else "Tandai kode ${i + 1} terpakai") { mark(code) }
            }
        }
    }
}

@Composable
fun FilesTray(item: VaultItem) {
    val ui = ui
    Tray(Modifier.fillMaxWidth().padding(top = 18.dp)) {
        item.files.forEachIndexed { i, file ->
            if (i > 0) Line()
            ActionRow(R.drawable.ic_file_text, file.name, size(file.size)) { ui.open(Screen.ViewFile(item.id, file.id)) }
        }
    }
}

@Composable
fun AttachButton(item: VaultItem) {
    val ui = ui
    val scope = rememberCoroutineScope()
    var original by remember { mutableStateOf<Uri?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val (file, problem) = ui.readForVault(uri)
            if (file == null) return@launch ui.toaster.show(problem.orEmpty())
            ui.session.update { now -> items.find { it.id == item.id }?.let { upsert(it.copy(files = it.files + file), now) } ?: this }
            if (ui.session.saved()) original = uri else ui.toaster.show("File belum tersimpan. Periksa sisa memori HP.")
        }
    }
    QuietButton("Lampirkan file", icon = R.drawable.ic_paperclip) { ui.pick(picker, arrayOf("*/*")) }
    original?.let { OriginalSheet(it) { original = null } }
}

/** A downloaded file stays readable by anyone who gets into the phone until it is deleted. */
@Composable
private fun OriginalSheet(uri: Uri, onClose: () -> Unit) {
    val ui = ui
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    Sheet(onClose) {
        T("Tersimpan. Hapus file aslinya?", style = Type.title)
        T("File asli masih ada di HP tanpa enkripsi. Kalau salinannya juga ada di email atau cloud, hapus di sana juga.", color = palette.muted)
        PrimaryButton("Hapus file asli", icon = R.drawable.ic_trash, busy = busy) {
            busy = true
            scope.launch {
                val gone = ui.deleteOriginal(uri)
                ui.toaster.show(if (gone) "File asli dihapus" else "Tidak bisa dihapus dari sini. Hapus lewat aplikasi file.")
                onClose()
            }
        }
        QuietButton("Biarkan", Modifier.fillMaxWidth(), onClick = onClose)
    }
}

/** Takes codes from a file or from pasted text and puts them with the login they belong to. */
@Composable
fun CodesScreen(id: String?) = Page("Kode cadangan", ui::back) {
    val ui = ui
    val scope = rememberCoroutineScope()
    val data = ui.session.data
    var target by remember { mutableStateOf(id) }
    val item = data.active.find { it.id == target }
    val before = remember { item?.backupCodes.orEmpty() }
    var text by remember { mutableStateOf(before.joinToString("\n") { it.code }) }
    var file by remember { mutableStateOf<StoredFile?>(null) }
    var original by remember { mutableStateOf<Uri?>(null) }
    var keep by remember { mutableStateOf(true) }
    var note by remember { mutableStateOf<String?>(null) }
    var newName by remember { mutableStateOf("") }
    var choosing by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf<String?>(null) }
    val codes = BackupCodes.lines(text)

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val (picked, problem) = ui.readForVault(uri)
            if (picked == null) { note = problem; return@launch }
            file = picked
            original = uri
            val found = withContext(Dispatchers.Default) { picked.bytes().asText()?.let(BackupCodes::find).orEmpty() }
            if (found.isNotEmpty()) text = found.joinToString("\n")
            note = when {
                found.isEmpty() -> "Kode di file ini tidak bisa dibaca otomatis. Filenya tetap bisa disimpan, atau ketik kodenya di bawah."
                before.isNotEmpty() -> "Kode lama diganti dengan yang baru. Banyak layanan membatalkan kode lama saat membuat yang baru."
                else -> null
            }
        }
    }

    fun save() {
        busy = true
        scope.launch {
            val base = item ?: VaultItem(name = newName.trim())
            val next = base.withCodes(codes).let { if (file != null && keep) it.copy(files = it.files + file!!) else it }
            ui.session.update { upsert(next, it) }
            val safe = ui.session.saved()
            busy = false
            when {
                !safe -> note = "Belum tersimpan. Periksa sisa memori HP, lalu coba lagi."
                original != null -> asking = next.id
                else -> { if (id == null) ui.replace(Screen.Detail(next.id)) else ui.back(); ui.toaster.show("Kode cadangan tersimpan") }
            }
        }
    }

    Column(Modifier, Arrangement.spacedBy(16.dp)) {
        T("Kode sekali pakai untuk masuk kalau HP atau aplikasi 2FA hilang. Ambil dari file yang diunduh, atau tempel teksnya.", Modifier.padding(horizontal = 6.dp), color = palette.muted)
        QuietButton(if (file == null) "Ambil dari file" else "Pilih file lain", Modifier.fillMaxWidth(), R.drawable.ic_paperclip) { ui.pick(picker, arrayOf("*/*")) }
        note?.let { T(it, Modifier.padding(horizontal = 6.dp)) }
        file?.let { Tray(Modifier.fillMaxWidth()) { SwitchRow("Simpan juga filenya", "${it.name}, ${size(it.size)}", keep) { on -> keep = on } } }
        Field(
            "Kode, satu per baris", text,
            { next ->
                // A paste can bring along the explanation around the codes.
                val pasted = next.length - text.length > 12
                text = if (pasted) BackupCodes.find(next).takeIf { it.isNotEmpty() }?.joinToString("\n") ?: next else next
            },
            mono = true, lines = 6,
        )
        if (codes.isNotEmpty()) T("${codes.size} kode", Modifier.padding(horizontal = 6.dp), Type.small, palette.muted)
        if (id == null) Tray(Modifier.fillMaxWidth()) {
            ActionRow(R.drawable.ic_key, item?.title() ?: newName.ifBlank { "Pilih login" }, if (item == null && newName.isBlank()) "Kode ini untuk masuk ke mana?" else if (item == null) "Login baru" else item.username.ifBlank { null }) { choosing = true }
        }
        PrimaryButton(
            "Simpan", icon = R.drawable.ic_check, busy = busy,
            enabled = (codes.isNotEmpty() || (file != null && keep) || before.isNotEmpty()) && (item != null || newName.isNotBlank()),
        ) { save() }
    }

    if (choosing) Sheet({ choosing = false }) {
        var query by remember { mutableStateOf("") }
        T("Kode ini untuk login mana?", style = Type.title)
        Field("Cari atau ketik nama baru", query, { query = it }, hint = "GitHub")
        val found = data.active.filter { login -> login.type == ItemType.LOGIN && login.matchesSearch(query, data.accounts.find { it.id == login.accountId }?.label) }
        if (query.isNotBlank()) QuietButton("Buat login \"${query.trim()}\"", Modifier.fillMaxWidth(), R.drawable.ic_plus) { target = null; newName = query.trim(); choosing = false }
        if (found.isNotEmpty()) ItemList(found, showOwner = true) {
            target = it.id
            if (it.backupCodes.isNotEmpty()) note = "Login ini sudah punya ${it.backupCodes.size} kode. Kode itu diganti dengan yang di bawah."
            choosing = false
        }
    }
    asking?.let { saved -> OriginalSheet(original!!) { asking = null; if (id == null) ui.replace(Screen.Detail(saved)) else ui.back() } }
}

@Composable
fun FileScreen(itemId: String, fileId: String) {
    val ui = ui
    val scope = rememberCoroutineScope()
    val item = ui.session.data.active.find { it.id == itemId } ?: return
    val file = item.files.find { it.id == fileId } ?: return
    var deleting by remember { mutableStateOf(false) }
    var copying by remember { mutableStateOf(false) }
    var opened by remember { mutableStateOf<Any?>(null) }
    LaunchedEffect(fileId) { opened = withContext(Dispatchers.Default) { file.bytes().let { it.asText() ?: Pictures.decode(it) ?: Unit } } }
    val writer = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) scope.launch {
            val ok = withContext(Dispatchers.IO) { ui.write(uri, file.bytes()) }
            ui.toaster.show(if (ok) "Salinan tersimpan tanpa enkripsi" else "Salinan gagal ditulis.")
        }
    }
    Page("", ui::back, actions = {
        RoundButton(R.drawable.ic_trash, "Hapus file") { deleting = true }
        RoundButton(R.drawable.ic_download_simple, "Simpan salinan ke HP") { copying = true }
    }) {
        T(file.name, Modifier.padding(6.dp, 22.dp, 6.dp, 4.dp), Type.title)
        T("${size(file.size)}, di ${item.title()}", Modifier.padding(6.dp, 0.dp, 6.dp, 18.dp), Type.small, palette.muted)
        when (val content = opened) {
            null -> T("Membuka…", Modifier.padding(6.dp), color = palette.muted)
            // Laying out very long text would freeze the screen.
            is String -> Tray(Modifier.fillMaxWidth(), 18.dp) {
                T(content.take(TEXT_LIMIT), style = Type.secret)
                if (content.length > TEXT_LIMIT) T("Hanya bagian awal yang ditampilkan.", Modifier.padding(top = 12.dp), Type.small, palette.muted)
            }
            is Bitmap -> ZoomPicture(content, file.name)
            else -> Empty("Tidak bisa ditampilkan di sini", "Simpan salinannya ke HP lewat tombol di atas untuk membukanya di aplikasi lain. Salinan itu tidak terenkripsi, jadi hapus setelah dipakai.")
        }
    }
    if (copying) ConfirmSheet("Simpan salinan ke HP?", "Salinan di luar Brankas tidak terenkripsi. Hapus setelah selesai dipakai.", "Simpan salinan", { copying = false }) { ui.pick(writer, file.name) }
    if (deleting) ConfirmSheet("Hapus ${file.name}?", "File ini langsung hilang dari Brankas dan tidak masuk Sampah.", "Hapus", { deleting = false }) {
        ui.back()
        ui.session.update { now -> items.find { it.id == itemId }?.let { upsert(it.copy(files = it.files.filter { f -> f.id != fileId }), now) } ?: this }
        ui.toaster.show("File dihapus")
    }
}

@Composable
private fun ZoomPicture(picture: Bitmap, name: String) {
    var zoom by remember { mutableStateOf(1f) }
    var shift by remember { mutableStateOf(Offset.Zero) }
    Image(
        picture.asImageBitmap(), name,
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).clipToBounds()
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, change, _ ->
                    zoom = (zoom * change).coerceIn(1f, 6f)
                    val x = size.width * (zoom - 1) / 2
                    val y = size.height * (zoom - 1) / 2
                    shift = Offset((shift.x + pan.x).coerceIn(-x, x), (shift.y + pan.y).coerceIn(-y, y))
                }
            }
            .graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = shift.x; translationY = shift.y },
        contentScale = ContentScale.FillWidth,
    )
}

private const val TEXT_LIMIT = 20_000
