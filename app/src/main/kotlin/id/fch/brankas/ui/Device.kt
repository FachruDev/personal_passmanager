package id.fch.brankas.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import id.fch.brankas.DeviceCheck
import id.fch.brankas.DeviceCheck.Finding
import id.fch.brankas.R

@Composable
fun DeviceScreen() {
    val ui = ui
    var findings by remember { mutableStateOf(DeviceCheck.run(ui.activity)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { findings = DeviceCheck.run(ui.activity) }
    Page("Keamanan HP", ui::back) {
        Column(Modifier, Arrangement.spacedBy(14.dp)) {
            if (findings.isEmpty()) Notice("Tidak ada tanda bahaya yang terlihat.", R.drawable.ic_shield_check, palette.accent)
            findings.forEach { Finding(it) }
            T(
                "Pemeriksaan ini hanya menemukan tanda yang umum. HP yang sudah dikuasai penuh bisa menyembunyikannya, dan saat brankas terbuka isinya bisa ikut terbaca. " +
                    "Kalau curiga, jangan buka Brankas di HP ini. Pulihkan backup di HP lain, lalu ganti password yang penting dari sana.",
                Modifier.padding(horizontal = 6.dp), Type.small, palette.muted,
            )
        }
    }
}

@Composable
private fun Finding(finding: Finding) {
    val (title, detail) = when (finding) {
        Finding.Rooted -> "HP ini di-root" to "Aplikasi yang mendapat akses root bisa membaca isi brankas saat sedang terbuka. Tidak ada aplikasi yang bisa mencegahnya."
        Finding.NoScreenLock -> "Layar HP tidak dikunci" to "Pasang PIN, pola, atau sidik jari di pengaturan HP. Itu penghalang pertama kalau HP hilang."
        is Finding.ScreenReaders -> "Ada aplikasi yang boleh membaca layar" to
            "${finding.apps.joinToString()} memakai izin aksesibilitas, jalan yang paling sering dipakai pencuri password. Matikan di pengaturan HP kalau Anda tidak mengenalnya."
        is Finding.Keyboard -> "Keyboard tambahan" to "${finding.app} melihat semua yang Anda ketik, termasuk master password. Pastikan Anda percaya pembuatnya."
        Finding.UsbDebugging -> "USB debugging menyala" to "Komputer yang tersambung bisa mengendalikan HP. Matikan di Opsi pengembang kalau tidak sedang dipakai."
        is Finding.OldPatch -> "Pembaruan keamanan sudah lama" to "Terakhir ${finding.months} bulan lalu. Periksa pembaruan sistem di pengaturan HP."
    }
    Tray(Modifier.fillMaxWidth(), 18.dp) {
        T(title, style = Type.strong, color = palette.danger)
        T(detail, Modifier.padding(top = 4.dp))
    }
}
