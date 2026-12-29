package id.fch.brankas.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.autofill.AutofillManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import id.fch.brankas.Biometric
import id.fch.brankas.DeviceCheck
import id.fch.brankas.R
import id.fch.brankas.core.Generator
import id.fch.brankas.core.HealthReport
import id.fch.brankas.core.ImportException
import id.fch.brankas.core.ImportedItem
import id.fch.brankas.core.PasswordOptions
import id.fch.brankas.core.RecoveryKey
import id.fch.brankas.core.Transfer
import id.fch.brankas.core.health
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun GeneratorTab() {
    val ui = ui
    Page("Password acak", bottom = 120.dp) {
        GeneratorPanel { password ->
            PrimaryButton("Salin password", icon = R.drawable.ic_copy) { ui.copy(password, "Password") }
        }
    }
}

@Composable
fun GeneratorPanel(actions: @Composable ColumnScope.(String) -> Unit) {
    var words by remember { mutableStateOf(false) }
    var options by remember { mutableStateOf(PasswordOptions()) }
    var count by remember { mutableIntStateOf(5) }
    var round by remember { mutableIntStateOf(0) }
    val password = remember(words, options, count, round) { if (words) Generator.passphrase(count) else Generator.password(options) }
    Column(Modifier, Arrangement.spacedBy(16.dp)) {
        Tray(Modifier.fillMaxWidth()) {
            Box(Modifier.fillMaxWidth().heightIn(min = 148.dp).padding(22.dp), Alignment.CenterStart) { T(password, style = Type.secretLarge) }
            Row(Modifier.padding(start = 14.dp, end = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                    Chip("Karakter", !words) { words = false }
                    Chip("Kata", words) { words = true }
                }
                RoundButton(R.drawable.ic_arrow_clockwise, "Buat yang lain") { round++ }
            }
        }
        if (words) {
            Stepper("Jumlah kata", count, 4..10) { count = it }
        } else {
            Stepper("Panjang", options.length, 8..64) { options = options.copy(length = it) }
            Tray(Modifier.fillMaxWidth()) {
                val used = listOf(options.upper, options.lower, options.digits, options.symbols).count { it }
                SwitchRow("Huruf besar", null, options.upper, used > 1 || !options.upper) { options = options.copy(upper = it) }
                Line()
                SwitchRow("Huruf kecil", null, options.lower, used > 1 || !options.lower) { options = options.copy(lower = it) }
                Line()
                SwitchRow("Angka", null, options.digits, used > 1 || !options.digits) { options = options.copy(digits = it) }
                Line()
                SwitchRow("Simbol", null, options.symbols, used > 1 || !options.symbols) { options = options.copy(symbols = it) }
                Line()
                SwitchRow("Hindari yang mirip", "Tanpa I, l, 1, O, 0, dan o", options.avoidAmbiguous) { options = options.copy(avoidAmbiguous = it) }
            }
        }
        actions(password)
    }
}

/** Slider with its value. Works by dragging, tapping, and with a screen reader. */
@Composable
private fun Stepper(label: String, value: Int, range: IntRange, onChange: (Int) -> Unit) = Column(Modifier.padding(horizontal = 6.dp)) {
    val current by rememberUpdatedState(onChange)
    Row(verticalAlignment = Alignment.CenterVertically) {
        T(label, Modifier.weight(1f), Type.strong)
        T("$value", style = Type.title)
    }
    BoxWithConstraints(
        Modifier.fillMaxWidth().height(48.dp)
            .semantics {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(value.toFloat(), range.first.toFloat()..range.last.toFloat())
                setProgress { current(it.roundToInt().coerceIn(range)); true }
            }
            .pointerInput(range) {
                fun at(x: Float) = current((range.first + x / size.width * (range.last - range.first)).roundToInt().coerceIn(range))
                detectTapGestures { at(it.x) }
            }
            .pointerInput(range) {
                detectDragGestures { change, _ ->
                    change.consume()
                    current((range.first + change.position.x / size.width * (range.last - range.first)).roundToInt().coerceIn(range))
                }
            },
        Alignment.CenterStart,
    ) {
        val part = (value - range.first).toFloat() / (range.last - range.first)
        val knob = 28.dp
        Box(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(palette.muted.copy(alpha = 0.25f)))
        Box(Modifier.width(knob / 2 + (maxWidth - knob) * part).height(8.dp).clip(CircleShape).background(palette.accent))
        Box(Modifier.offset(x = (maxWidth - knob) * part).size(knob).clip(CircleShape).background(palette.accent).padding(7.dp).clip(CircleShape).background(palette.core))
    }
}

/** Returns an action that asks where to save an encrypted copy of the vault. */
@Composable
fun rememberBackup(onSaved: () -> Unit = {}): () -> Unit {
    val ui = ui
    val scope = rememberCoroutineScope()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri: Uri? ->
        if (uri != null) scope.launch {
            val bytes = ui.session.backupBytes() ?: return@launch
            val ok = withContext(Dispatchers.IO) { ui.write(uri, bytes) }
            if (ok) { ui.prefs.backupAt = System.currentTimeMillis(); onSaved() }
            ui.toaster.show(if (ok) "Backup tersimpan dan sudah diperiksa" else "Backup gagal ditulis. Coba tempat lain.")
        }
    }
    return { ui.pick(launcher, "brankas-${SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())}.brankas") }
}

@Composable
fun SettingsTab() {
    val ui = ui
    val context = ui.activity
    var fingerprint by remember { mutableStateOf(Biometric.isEnabled(context)) }
    var delay by remember { mutableLongStateOf(ui.prefs.lockDelayMs) }
    var backupAt by remember { mutableLongStateOf(ui.prefs.backupAt) }
    var choosingDelay by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    val autofill = context.getSystemService(AutofillManager::class.java)
    var autofillOn by remember { mutableStateOf(autofill?.hasEnabledAutofillServices() == true) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { autofillOn = autofill?.hasEnabledAutofillServices() == true }
    var risks by remember { mutableIntStateOf(DeviceCheck.run(context).size) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { risks = DeviceCheck.run(context).size }
    val backup = rememberBackup { backupAt = ui.prefs.backupAt }
    val delays = listOf(0L to "Langsung", 60_000L to "1 menit", 300_000L to "5 menit", 900_000L to "15 menit")

    @Composable
    fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
        T(title, Modifier.padding(6.dp, 26.dp, 6.dp, 10.dp), Type.title)
        Tray(Modifier.fillMaxWidth(), content = content)
    }

    Page("Atur", bottom = 120.dp) {
        Tray(Modifier.fillMaxWidth()) {
            ActionRow(R.drawable.ic_textbox, "Isi otomatis", "Isi password di aplikasi dan browser", end = if (autofillOn) "Aktif" else "Mati") {
                if (autofillOn) ui.toaster.show("Isi otomatis sudah aktif")
                else {
                    ui.app.expectReturn()
                    runCatching { context.startActivity(Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE, Uri.parse("package:${context.packageName}"))) }
                        .onFailure { ui.toaster.show("Buka Pengaturan HP, lalu cari \"isi otomatis\"") }
                }
            }
            Line()
            ActionRow(R.drawable.ic_shield_check, "Periksa password", "Cari yang lemah atau dipakai berulang") { ui.open(Screen.Health) }
            Line()
            ActionRow(R.drawable.ic_device_mobile, "Periksa keamanan HP", "Cari tanda HP ini bisa diintip", end = if (risks == 0) null else "$risks temuan") { ui.open(Screen.Device) }
        }
        Group("Masuk") {
            SwitchRow(
                "Sidik jari", if (Biometric.isAvailable(context)) "Juga untuk mengganti master password yang terlupa" else "Daftarkan sidik jari di pengaturan HP dulu",
                fingerprint, fingerprint || Biometric.isAvailable(context),
            ) { on -> if (on) ui.enableFingerprint { fingerprint = it } else { Biometric.disable(context); fingerprint = false } }
            Line()
            ActionRow(R.drawable.ic_clock, "Kunci otomatis", "Setelah aplikasi ditinggalkan", end = delays.find { it.first == delay }?.second) { choosingDelay = true }
            Line()
            ActionRow(R.drawable.ic_lock_simple, "Ganti master password") { ui.open(Screen.ChangePassword) }
            Line()
            ActionRow(R.drawable.ic_lifebuoy, "Buat kunci pemulihan baru", "Kalau ada bagian yang hilang") { ui.open(Screen.NewRecovery) }
        }
        Group("Backup dan pindah data") {
            ActionRow(R.drawable.ic_floppy_disk, "Buat backup", if (backupAt == 0L) "Belum pernah" else "Terakhir ${date(backupAt)}", onClick = backup)
            Line()
            ActionRow(R.drawable.ic_arrow_clockwise, "Gabungkan dari backup", "Tambah isi backup ke brankas ini") { ui.open(Screen.MergeBackup) }
            Line()
            ActionRow(R.drawable.ic_download_simple, "Impor", "Dari Bitwarden, Chrome, atau Firefox") { ui.open(Screen.Import) }
            Line()
            ActionRow(R.drawable.ic_upload_simple, "Ekspor tanpa enkripsi", "Format Bitwarden, untuk pindah aplikasi") { exporting = true }
        }
        Group("Lainnya") {
            ActionRow(R.drawable.ic_trash, "Sampah", end = "${ui.session.data.trashed.size}") { ui.open(Screen.Trash) }
            Line()
            ActionRow(R.drawable.ic_file_text, "Kebijakan privasi", "Tidak ada data yang dikumpulkan") { ui.open(Screen.Privacy) }
        }
    }
    if (choosingDelay) Sheet({ choosingDelay = false }) {
        T("Kunci otomatis", style = Type.title)
        T("Mematikan layar selalu langsung mengunci.", color = palette.muted)
        delays.forEach { (ms, label) -> Chip(label, delay == ms, Modifier.fillMaxWidth()) { ui.prefs.lockDelayMs = ms; delay = ms; choosingDelay = false } }
    }
    if (exporting) ExportSheet { exporting = false }
}

@Composable
private fun ExportSheet(onClose: () -> Unit) {
    val ui = ui
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri != null) {
            val ok = ui.write(uri, Transfer.toBitwardenJson(ui.session.data).toByteArray())
            ui.toaster.show(if (ok) "Ekspor selesai. Hapus filenya setelah dipakai." else "Ekspor gagal ditulis.")
        }
        onClose()
    }
    Sheet(onClose) {
        T("Ekspor tanpa enkripsi", style = Type.title)
        T("Siapa pun yang membuka file ini bisa membaca semua password Anda. Untuk cadangan sehari-hari, pakai Buat backup.", color = palette.muted)
        if (ui.session.data.filesSize > 0) T("File lampiran tidak ikut, karena format Bitwarden tidak memuatnya. Simpan salinannya satu per satu dari halaman masing-masing.", color = palette.muted)
        Field("Master password", password, { password = it; problem = null }, secret = true, problem = problem)
        PrimaryButton("Ekspor", icon = R.drawable.ic_upload_simple, enabled = password.isNotEmpty(), busy = busy, color = palette.danger) {
            busy = true
            scope.launch {
                if (ui.session.passwordIs(password)) ui.pick(launcher, "brankas-tanpa-enkripsi.json") else problem = "Password belum cocok."
                busy = false
            }
        }
    }
}

@Composable
fun ChangePasswordScreen() = Page("Ganti master password", ui::back) {
    val ui = ui
    val scope = rememberCoroutineScope()
    var allowed by remember { mutableStateOf(false) }
    var old by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val fingerprint = remember { Biometric.isEnabled(ui.activity) }
    if (allowed) {
        NewPasswordForm("Ganti password") { password ->
            explain {
                ui.session.changePassword(password)
                ui.prefs.passwordTypedAt = System.currentTimeMillis()
                Biometric.disable(ui.activity)
                if (fingerprint) ui.enableFingerprint()
                ui.back()
                ui.toaster.show("Master password diganti")
            }
        }
    } else Column(Modifier, Arrangement.spacedBy(16.dp)) {
        T("Kunci pemulihan Anda tetap berlaku. Backup lama tetap memakai password lama, jadi buat backup baru setelah ini.", Modifier.padding(horizontal = 6.dp), color = palette.muted)
        Field("Master password sekarang", old, { old = it; problem = null }, secret = true, problem = problem)
        PrimaryButton("Lanjut", enabled = old.isNotEmpty(), busy = busy) {
            busy = true
            scope.launch { if (ui.session.passwordIs(old)) allowed = true else problem = "Belum cocok."; busy = false }
        }
        if (fingerprint) QuietButton("Lupa, pakai sidik jari", Modifier.fillMaxWidth(), R.drawable.ic_fingerprint) {
            Biometric.unlock(ui.activity, "Ganti master password") { key, _ -> if (key != null) { key.fill(0); allowed = true } }
        }
    }
}

@Composable
fun NewRecoveryScreen() = Page("Kunci pemulihan baru", ui::back) {
    val ui = ui
    val scope = rememberCoroutineScope()
    val key = remember { RecoveryKey.generate() }
    val parts = remember { RecoveryKey.split(key) }
    var password by remember { mutableStateOf("") }
    var allowed by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    if (allowed) RecoveryParts(parts, "Ganti kunci pemulihan") {
        val fingerprint = Biometric.isEnabled(ui.activity)
        explain {
            ui.session.changeRecovery(password, key)
            key.fill(0)
            Biometric.disable(ui.activity)
            if (fingerprint) ui.enableFingerprint()
            ui.back()
            ui.toaster.show("Kunci pemulihan diganti")
        }
    } else Column(Modifier, Arrangement.spacedBy(16.dp)) {
        T("Tiga bagian yang lama tidak berlaku lagi untuk brankas ini. Backup lama masih memakai kunci yang lama.", Modifier.padding(horizontal = 6.dp), color = palette.muted)
        Field("Master password", password, { password = it; problem = null }, secret = true, problem = problem)
        PrimaryButton("Lanjut", enabled = password.isNotEmpty(), busy = busy) {
            busy = true
            scope.launch { if (ui.session.passwordIs(password)) allowed = true else problem = "Belum cocok."; busy = false }
        }
    }
}

@Composable
fun MergeBackupScreen() {
    val ui = ui
    BackupOpener("Gabungkan dari backup", ui::back) { bytes, password, key ->
        val other = ui.session.readBackup(bytes, password, key)
        val before = ui.session.data.items.size
        ui.session.update { merge(other) }
        ui.back()
        ui.toaster.show("${ui.session.data.items.size - before} data baru ditambahkan")
    }
}

@Composable
fun ImportScreen() = Page("Impor", ui::back) {
    val ui = ui
    var found by remember { mutableStateOf<List<ImportedItem>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var target by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            problem = null
            try {
                found = Transfer.import(ui.read(uri)?.decodeToString().orEmpty(), System.currentTimeMillis())
            } catch (e: ImportException) {
                problem = when (e.reason) {
                    ImportException.Reason.ENCRYPTED_EXPORT -> "File ini masih terenkripsi. Di Bitwarden, ekspor ulang dengan format .json biasa."
                    ImportException.Reason.UNKNOWN_FORMAT -> "Format file tidak dikenali. Pakai .json dari Bitwarden atau .csv dari browser."
                    ImportException.Reason.EMPTY -> "Tidak ada login di file ini."
                }
            }
        }
    }
    Column(Modifier, Arrangement.spacedBy(16.dp)) {
        val items = found
        if (items == null) {
            T("Pilih file .json dari Bitwarden, atau .csv dari Chrome, Firefox, dan aplikasi lain.", Modifier.padding(horizontal = 6.dp), color = palette.muted)
            problem?.let { T(it, Modifier.padding(horizontal = 6.dp), color = palette.danger) }
            PrimaryButton("Pilih file", icon = R.drawable.ic_download_simple) { ui.pick(picker, arrayOf("*/*")) }
        } else {
            T("Ditemukan ${items.size} data. Masukkan loginnya ke akun mana?", Modifier.padding(horizontal = 6.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                Chip("Pisahkan otomatis", target == null) { target = null }
                ui.session.data.accounts.forEach { a -> Chip(a.label, target == a.id) { target = a.id } }
            }
            if (target == null) T("Login dikelompokkan menurut email yang dipakai masuk. Akun yang belum ada akan dibuat.", Modifier.padding(horizontal = 6.dp), Type.small, palette.muted)
            PrimaryButton("Impor ${items.size} data", icon = R.drawable.ic_check) {
                val before = ui.session.data.items.size
                ui.session.update { addImported(items, target, it) }
                ui.back()
                ui.toaster.show("${ui.session.data.items.size - before} data masuk. Hapus file aslinya.")
            }
        }
    }
}

@Composable
fun HealthScreen() {
    val ui = ui
    val data = ui.session.data
    var report by remember { mutableStateOf<HealthReport?>(null) }
    LaunchedEffect(data) { report = withContext(Dispatchers.Default) { data.health() } }
    Page("Periksa password", ui::back) {
        val result = report ?: return@Page T("Memeriksa…", Modifier.padding(6.dp), color = palette.muted)
        if (result.weak.isEmpty() && result.reused.isEmpty()) return@Page Empty("Semua aman", "Tidak ada password yang lemah atau dipakai berulang.")
        if (result.reused.isNotEmpty()) {
            T("Dipakai berulang", Modifier.padding(6.dp, 0.dp, 6.dp, 4.dp), Type.title)
            T("Kalau satu situs bocor, yang lain ikut terbuka. Ganti supaya masing-masing berbeda.", Modifier.padding(6.dp, 0.dp, 6.dp, 12.dp), color = palette.muted)
            Column(Modifier, Arrangement.spacedBy(12.dp)) { result.reused.forEach { ItemList(it, showOwner = true) } }
        }
        if (result.weak.isNotEmpty()) {
            T("Mudah ditebak", Modifier.padding(6.dp, 28.dp, 6.dp, 12.dp), Type.title)
            ItemList(result.weak, showOwner = true)
        }
    }
}
