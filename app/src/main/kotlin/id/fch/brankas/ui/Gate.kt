package id.fch.brankas.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import id.fch.brankas.Biometric
import id.fch.brankas.R
import id.fch.brankas.core.Generator
import id.fch.brankas.core.RecoveryKey
import id.fch.brankas.core.Strength
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class Gate { SETUP, LOCKED, NEW_PASSWORD, OPEN }

/** Shows [content] only while the vault is open, and otherwise whatever is needed to open it. */
@Composable
fun VaultGate(content: @Composable () -> Unit) {
    val session = ui.session
    var settingUp by remember { mutableStateOf(!session.exists) }
    val gate = when {
        settingUp -> Gate.SETUP
        session.vault == null -> Gate.LOCKED
        session.needsNewPassword -> Gate.NEW_PASSWORD
        else -> Gate.OPEN
    }
    Box(Modifier.fillMaxSize().background(palette.ground)) {
        AnimatedContent(
            gate,
            transitionSpec = {
                (fadeIn(tween(420)) + slideInVertically(tween(620, easing = Glide)) { it / 14 }) togetherWith fadeOut(tween(160))
            },
            label = "gate",
        ) {
            when (it) {
                Gate.SETUP -> Setup { settingUp = false }
                Gate.LOCKED -> LockScreen()
                Gate.NEW_PASSWORD -> ForcedNewPassword()
                // The vault can close while this state is still fading out.
                Gate.OPEN -> if (session.vault != null) content()
            }
        }
    }
}

/** Three cards from the same stack that the account page uses. */
@Composable
private fun Emblem() = Box(Modifier.fillMaxWidth().height(178.dp)) {
    listOf(1, 0, 2).forEachIndexed { i, tone ->
        Box(
            Modifier.offset(y = (i * 40).dp).padding(horizontal = (24 - i * 12).dp).fillMaxWidth().height(98.dp)
                .clip(RoundedCornerShape(28.dp)).background(accountTone(tone).back),
        ) { if (i == 2) T("Brankas", Modifier.align(Alignment.BottomStart).padding(24.dp, 18.dp), Type.title, accountTone(tone).ink) }
    }
}

@Composable
private fun LockScreen() {
    val ui = ui
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var forgot by remember { mutableStateOf(false) }
    var parts by remember { mutableStateOf(false) }
    var fingerprint by remember { mutableStateOf(Biometric.isEnabled(ui.activity)) }

    fun scan(newPassword: Boolean) = Biometric.unlock(ui.activity, if (newPassword) "Buat master password baru" else "Buka Brankas") { key, failure ->
        fingerprint = Biometric.isEnabled(ui.activity)
        if (key != null) scope.launch { problem = explain { ui.session.unlockWithKey(key, newPassword) } }
        else if (failure == Biometric.Problem.INVALIDATED) problem = "Sidik jari di HP ini berubah. Masuk dengan master password, lalu aktifkan lagi sidik jarinya."
    }

    fun unlock() {
        if (busy || password.isEmpty()) return
        busy = true
        scope.launch {
            problem = explain {
                ui.session.unlock(password)
                ui.prefs.passwordTypedAt = System.currentTimeMillis()
            }
            busy = false
        }
    }

    LaunchedEffect(Unit) { if (fingerprint) scan(false) }
    DisposableEffect(Unit) { onDispose { Biometric.cancel() } }

    if (parts) {
        BackHandler { parts = false }
        PartsScreen("Buka dengan kunci pemulihan", { parts = false }) { a, b -> ui.session.unlockWithRecovery(RecoveryKey.combine(a, b)) }
        return
    }
    Page("") {
        Emblem()
        Heading("Brankas terkunci", Modifier.padding(6.dp, 30.dp, 6.dp, 24.dp))
        Column(Modifier, Arrangement.spacedBy(16.dp)) {
            Field("Master password", password, { password = it; problem = null }, secret = true, problem = problem, onDone = ::unlock)
            PrimaryButton("Buka", icon = R.drawable.ic_lock_simple, enabled = password.isNotEmpty(), busy = busy, onClick = ::unlock)
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                if (fingerprint) QuietButton("Sidik jari", Modifier.weight(1f), R.drawable.ic_fingerprint) { scan(false) }
                QuietButton("Lupa password", Modifier.weight(1f)) { forgot = true }
            }
        }
    }
    if (forgot) Sheet({ forgot = false }) {
        T("Lupa master password", style = Type.title)
        T("Isi brankas tetap utuh. Pilih cara masuk, lalu buat master password baru.", color = palette.muted)
        Tray(Modifier.fillMaxWidth()) {
            if (fingerprint) {
                ActionRow(R.drawable.ic_fingerprint, "Pakai sidik jari", "Paling cepat, selama HP ini masih ada") { forgot = false; scan(true) }
                Line()
            }
            ActionRow(R.drawable.ic_key, "Pakai kunci pemulihan", "Butuh dua dari tiga bagian yang Anda simpan") { forgot = false; parts = true }
        }
        if (!fingerprint) T("Sidik jari tidak aktif di HP ini, jadi hanya kunci pemulihan yang bisa dipakai.", style = Type.small, color = palette.muted)
    }
}

@Composable
fun PartsScreen(title: String, onBack: () -> Unit, open: suspend (String, String) -> Unit) = Page(title, onBack) {
    val scope = rememberCoroutineScope()
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    Column(Modifier, Arrangement.spacedBy(16.dp)) {
        T("Masukkan dua bagian mana saja. Tanda hubung dan huruf besar tidak berpengaruh.", Modifier.padding(horizontal = 6.dp), color = palette.muted)
        Field("Bagian pertama", first, { first = it; problem = null }, mono = true, lines = 2, capitals = KeyboardCapitalization.Characters)
        Field("Bagian kedua", second, { second = it; problem = null }, mono = true, lines = 2, capitals = KeyboardCapitalization.Characters, problem = problem)
        PrimaryButton("Buka", icon = R.drawable.ic_key, enabled = first.isNotBlank() && second.isNotBlank(), busy = busy) {
            busy = true
            scope.launch { problem = explain { open(first, second) }; busy = false }
        }
    }
}

@Composable
private fun ForcedNewPassword() {
    val ui = ui
    val scope = rememberCoroutineScope()
    BackHandler { ui.session.lock() }
    Page("Buat master password baru") {
        NewPasswordForm("Simpan password baru") { password ->
            explain {
                val hadFingerprint = Biometric.isEnabled(ui.activity)
                ui.session.changePassword(password)
                ui.prefs.passwordTypedAt = System.currentTimeMillis()
                // The vault key changed, so the fingerprint has to be linked to the new one.
                Biometric.disable(ui.activity)
                if (hadFingerprint) scope.launch { ui.enableFingerprint() }
                ui.toaster.show("Master password diganti")
            }
        }
    }
}

/** Password, repeat, and strength. [save] returns a message when it fails. */
@Composable
fun NewPasswordForm(action: String, save: suspend (String) -> String?) {
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    var score by remember { mutableIntStateOf(0) }
    var problem by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var idea by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(password) {
        score = withContext(Dispatchers.Default) {
            // The bar must not call a password strong that the button then refuses.
            Strength.score(password).let { if (Strength.goodMaster(password)) it else minOf(it, 2) }
        }
    }

    Column(Modifier, Arrangement.spacedBy(16.dp)) {
        T("Pakai kalimat yang mudah Anda ingat tetapi tidak ditebak orang lain, minimal 12 karakter.", Modifier.padding(horizontal = 6.dp), color = palette.muted)
        Field("Master password", password, { password = it; problem = null }, secret = true)
        StrengthBar(score, password.isNotEmpty())
        Field("Ketik sekali lagi", repeat, { repeat = it; problem = null }, secret = true, problem = problem)
        PrimaryButton(action, enabled = password.isNotEmpty() && repeat.isNotEmpty(), busy = busy) {
            problem = when {
                password.length < Strength.MASTER_LENGTH -> "Minimal ${Strength.MASTER_LENGTH} karakter."
                !Strength.goodMaster(password) -> "Masih mudah ditebak. Tambahkan satu atau dua kata lagi."
                password != repeat -> "Kedua password belum sama."
                else -> null
            }
            if (problem == null) {
                busy = true
                scope.launch { problem = save(password); busy = false }
            }
        }
        QuietButton("Beri saya contoh", Modifier.fillMaxWidth(), R.drawable.ic_dice_five) { idea = Generator.passphrase(4, " ") }
        idea?.let { T(it, Modifier.padding(horizontal = 6.dp), Type.secret) }
    }
}

private enum class Step { WELCOME, PASSWORD, RECOVERY, FINGERPRINT, RESTORE }

@Composable
private fun Setup(onFinished: () -> Unit) {
    val ui = ui
    var step by remember { mutableStateOf(Step.WELCOME) }
    var password by remember { mutableStateOf("") }
    val recovery = remember { RecoveryKey.generate() }
    val parts = remember { RecoveryKey.split(recovery) }

    fun afterVault() {
        if (Biometric.isAvailable(ui.activity) && !ui.session.needsNewPassword) step = Step.FINGERPRINT else onFinished()
    }
    // An auto-lock during the last step already leaves a finished vault.
    LaunchedEffect(ui.session.exists, ui.session.vault) { if (ui.session.exists && ui.session.vault == null) onFinished() }

    BackHandler(step != Step.WELCOME && step != Step.FINGERPRINT) { step = if (step == Step.RECOVERY) Step.PASSWORD else Step.WELCOME }
    when (step) {
        Step.WELCOME -> Page("") {
            Emblem()
            Heading("Password dan data pribadi Anda, hanya di HP ini", Modifier.padding(6.dp, 34.dp, 6.dp, 14.dp))
            T("Brankas tidak punya akses internet. Isinya dienkripsi dan hanya bisa dibuka oleh Anda.", Modifier.padding(6.dp, 0.dp, 6.dp, 30.dp), color = palette.muted)
            Column(Modifier, Arrangement.spacedBy(12.dp)) {
                PrimaryButton("Buat brankas baru") { step = Step.PASSWORD }
                QuietButton("Pulihkan dari backup", Modifier.fillMaxWidth(), R.drawable.ic_download_simple) { step = Step.RESTORE }
            }
        }
        Step.PASSWORD -> Page("Buat master password", { step = Step.WELCOME }) {
            NewPasswordForm("Lanjut") { password = it; step = Step.RECOVERY; null }
        }
        Step.RECOVERY -> Page("Simpan kunci pemulihan", { step = Step.PASSWORD }) {
            RecoveryParts(parts, "Buat brankas") {
                explain {
                    ui.session.create(password, recovery)
                    recovery.fill(0)
                    password = ""
                    ui.prefs.passwordTypedAt = System.currentTimeMillis()
                    afterVault()
                }
            }
        }
        Step.FINGERPRINT -> Page("Buka dengan sidik jari") {
            T(
                "Lebih cepat setiap hari, dan bisa dipakai membuat master password baru kalau yang lama terlupa. Android menghapus akses ini kalau ada sidik jari baru yang didaftarkan di HP.",
                Modifier.padding(6.dp, 0.dp, 6.dp, 26.dp), color = palette.muted,
            )
            Column(Modifier, Arrangement.spacedBy(12.dp)) {
                PrimaryButton("Aktifkan sidik jari", icon = R.drawable.ic_fingerprint) { ui.enableFingerprint { if (it) onFinished() } }
                QuietButton("Nanti saja", Modifier.fillMaxWidth(), onClick = onFinished)
            }
        }
        Step.RESTORE -> BackupOpener("Pulihkan dari backup", { step = Step.WELCOME }) { bytes, typed, key ->
            ui.session.adoptBackup(bytes, typed, key)
            if (typed != null) ui.prefs.passwordTypedAt = System.currentTimeMillis()
            ui.prefs.backupAt = System.currentTimeMillis()
            afterVault()
        }
    }
}

/** The three parts, one card each. All must be put away, and one is checked, before going on. */
@Composable
fun RecoveryParts(parts: List<String>, action: String, finish: suspend () -> String?) {
    val ui = ui
    val scope = rememberCoroutineScope()
    val saved = remember(parts) { mutableStateListOf(false, false, false) }
    var writing by remember { mutableStateOf<Int?>(null) }
    var check by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val asked = remember(parts) { (0..2).random() }
    fun text(i: Int) = "Brankas, kunci pemulihan bagian ${i + 1} dari 3\n\n${parts[i]}\n\nButuh dua bagian untuk membuka. Jangan simpan dua bagian di tempat yang sama."
    val file = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri: Uri? ->
        val i = writing
        if (uri != null && i != null) {
            if (ui.write(uri, text(i).toByteArray())) { saved[i] = true; ui.toaster.show("Bagian ${i + 1} tersimpan") }
            else ui.toaster.show("File gagal ditulis. Coba tempat lain.")
        }
    }

    Column(Modifier, Arrangement.spacedBy(16.dp)) {
        T(
            "Kalau master password terlupa, dua dari tiga bagian ini membuka brankas Anda. Satu bagian saja tidak berguna bagi orang lain, jadi simpan di tiga tempat berbeda, misalnya di rumah, di keluarga, dan di flashdisk.",
            Modifier.padding(horizontal = 6.dp), color = palette.muted,
        )
        parts.forEachIndexed { i, part ->
            val tone = accountTone(listOf(0, 1, 2)[i])
            Tray(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().background(tone.back).padding(20.dp), Arrangement.spacedBy(12.dp)) {
                    T("Bagian ${i + 1}", style = Type.title, color = tone.ink)
                    // Two short lines, easy to copy by hand. The number in front belongs to the code.
                    T(part.split('-').drop(1).chunked(4).joinToString("\n") { it.joinToString(" ") }.let { "${i + 1}-$it" }.replace("\n", "\n  "), style = Type.secret, color = tone.ink)
                }
                Row(Modifier.padding(6.dp)) {
                    Glyph(R.drawable.ic_copy, "Salin bagian ${i + 1}") { ui.copy(text(i), "Bagian ${i + 1}") }
                    Glyph(R.drawable.ic_share_network, "Bagikan bagian ${i + 1}") { ui.share(text(i)) }
                    Glyph(R.drawable.ic_floppy_disk, "Simpan bagian ${i + 1} ke file") { writing = i; ui.pick(file, "kunci-pemulihan-${i + 1}.txt") }
                }
                Line()
                SwitchRow("Sudah saya simpan", null, saved[i]) { saved[i] = it }
            }
        }
        if (saved.all { it }) {
            Field(
                "Ketik 4 karakter terakhir dari bagian ${asked + 1}", check, { check = it; problem = null }, mono = true,
                capitals = KeyboardCapitalization.Characters, problem = problem,
            )
        }
        PrimaryButton(action, enabled = saved.all { it } && check.isNotBlank(), busy = busy) {
            if (!check.trim().equals(parts[asked].takeLast(4), ignoreCase = true)) {
                problem = "Belum sama dengan bagian ${asked + 1} di atas."
            } else {
                busy = true
                scope.launch { problem = finish(); busy = false }
            }
        }
    }
}

/** Picks a backup file and opens it with its master password or two recovery parts. */
@Composable
fun BackupOpener(title: String, onBack: () -> Unit, open: suspend (ByteArray, String?, ByteArray?) -> Unit) {
    val ui = ui
    val scope = rememberCoroutineScope()
    var bytes by remember { mutableStateOf<ByteArray?>(null) }
    var password by remember { mutableStateOf("") }
    var byParts by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { bytes = ui.read(uri); problem = if (bytes == null) "File tidak bisa dibaca." else null }
    }
    val file = bytes
    if (file != null && byParts) {
        BackHandler { byParts = false }
        PartsScreen(title, { byParts = false }) { a, b -> open(file, null, RecoveryKey.combine(a, b)) }
        return
    }
    Page(title, onBack) {
        Column(Modifier, Arrangement.spacedBy(16.dp)) {
            if (file == null) {
                T("Pilih file backup berakhiran .brankas.", Modifier.padding(horizontal = 6.dp), color = palette.muted)
                problem?.let { T(it, Modifier.padding(horizontal = 6.dp), color = palette.danger) }
                PrimaryButton("Pilih file", icon = R.drawable.ic_upload_simple) { ui.pick(picker, arrayOf("*/*")) }
            } else {
                T("Masukkan master password yang berlaku saat backup dibuat.", Modifier.padding(horizontal = 6.dp), color = palette.muted)
                Field("Master password backup", password, { password = it; problem = null }, secret = true, problem = problem)
                PrimaryButton("Buka backup", enabled = password.isNotEmpty(), busy = busy) {
                    busy = true
                    scope.launch { problem = explain { open(file, password, null) }; busy = false }
                }
                QuietButton("Pakai kunci pemulihan", Modifier.fillMaxWidth(), R.drawable.ic_key) { byParts = true }
            }
        }
    }
}

/** Now and then the fingerprint user is asked to type the password, so it is not forgotten. */
@Composable
fun PracticeSheet(onClose: () -> Unit) {
    val ui = ui
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    fun later() { ui.prefs.passwordTypedAt = System.currentTimeMillis() - PRACTICE_MS + 24 * 60 * 60 * 1000L; onClose() }
    Sheet(::later) {
        T("Masih ingat master password?", style = Type.title)
        T("Sudah dua minggu Anda masuk dengan sidik jari. Ketik sekali supaya tidak lupa.", color = palette.muted)
        Field("Master password", password, { password = it; problem = null }, secret = true, problem = problem)
        PrimaryButton("Periksa", icon = R.drawable.ic_check, enabled = password.isNotEmpty(), busy = busy) {
            busy = true
            scope.launch {
                if (ui.session.passwordIs(password)) {
                    ui.prefs.passwordTypedAt = System.currentTimeMillis()
                    ui.toaster.show("Benar, Anda masih ingat")
                    onClose()
                } else problem = "Belum cocok."
                busy = false
            }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
            QuietButton("Besok lagi", Modifier.weight(1f)) { later() }
            QuietButton("Saya lupa", Modifier.weight(1f)) { onClose(); ui.open(Screen.ChangePassword) }
        }
        Spacer(Modifier.width(1.dp))
    }
}

const val PRACTICE_MS = 14 * 24 * 60 * 60 * 1000L
