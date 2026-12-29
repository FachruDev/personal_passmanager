package id.fch.brankas.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Google Play asks for this text inside the app. Keep it the same as the page on ryuartistry.com. */
private val policy = listOf(
    "Data yang dikumpulkan" to
        "Tidak ada. Brankas tidak punya izin internet, jadi Android memblokir semua koneksinya. Tidak ada akun, iklan, atau analitik, dan pembuat aplikasi tidak bisa melihat isi brankas Anda.",
    "Data yang disimpan di HP" to
        "Login, data pribadi, kode cadangan, dan file yang Anda masukkan disimpan terenkripsi di penyimpanan aplikasi. Pengaturan seperti waktu kunci otomatis dan tanggal backup terakhir disimpan terpisah.",
    "Backup dan ekspor" to
        "File hanya dibuat saat Anda memintanya, di tempat yang Anda pilih. Backup terenkripsi. Ekspor untuk pindah aplikasi tidak terenkripsi, jadi hapus filenya setelah dipakai. Kalau Anda menyimpannya di layanan cloud, kebijakan layanan itu yang berlaku.",
    "Isi otomatis" to
        "Kalau Anda mengaktifkannya, Android memberi Brankas susunan formulir di layar supaya login yang cocok bisa ditawarkan. Formulir itu diproses di HP dan tidak dikirim ke mana pun.",
    "Izin" to
        "Sidik jari dipakai untuk membuka brankas. Pencocokannya dilakukan Android, dan Brankas tidak pernah menerima data sidik jari Anda. Izin menyembunyikan jendela lain mencegah aplikasi lain menutupi layar Brankas.",
    "Periksa keamanan HP" to
        "Pemeriksaan ini membaca pengaturan HP, misalnya aplikasi yang boleh membaca layar. Hasilnya hanya ditampilkan kepada Anda.",
    "Menghapus data" to
        "Hapus satu per satu di dalam aplikasi, atau hapus aplikasinya untuk menghilangkan semuanya. File backup yang Anda simpan di tempat lain perlu dihapus sendiri.",
    "Perubahan dan kontak" to
        "Brankas dibuat oleh Ryuartistry. Kalau kebijakan ini berubah, teks di halaman ini ikut diperbarui. Pertanyaan bisa dikirim ke contact@ryuartistry.com.",
)

@Composable
fun PrivacyScreen() = Page("Kebijakan privasi", ui::back) {
    Column(Modifier, Arrangement.spacedBy(14.dp)) {
        T("Berlaku sejak 29 Desember 2026.", Modifier.padding(horizontal = 6.dp), color = palette.muted)
        policy.forEach { (title, text) ->
            Tray(Modifier.fillMaxWidth(), 18.dp) {
                T(title, style = Type.strong)
                T(text, Modifier.padding(top = 4.dp))
            }
        }
    }
}
