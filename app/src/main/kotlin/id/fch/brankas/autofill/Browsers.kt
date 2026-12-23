package id.fch.brankas.autofill

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager

/**
 * Apps that are believed when they say which website they show. A name alone proves nothing: anyone
 * can build an app called com.brave.browser. So the app must also be signed by the browser's maker,
 * or have come with the phone.
 *
 * Certificates (SHA-256) are from Google's list of browsers trusted with passkeys:
 * https://www.gstatic.com/gpm-passkeys-privileged-apps/apps.json
 */
object Browsers {
    private const val CHROME_TEST = "3D7A1223019AA39D9EA0E3436AB7C0896BFB4FB679F4DE5FE7C23F326C8F994A"
    private const val FIREFOX = "A78B62A5165B4494B2FEAD9E76A280D22D937FEE6251AECE599446B2EA319B04"

    // Every name here must also be in <queries> in the manifest, or Android hides the app from the check.
    private val known = mapOf(
        "com.android.chrome" to listOf("F0FD6C5B410F25CB25C3B53346C8972FAE30F8EE7411DF910480AD6B2D60DB83"),
        "com.chrome.beta" to listOf("DA633D34B69E63AE2103B49D53CE052FC5F7F3C53AAB94FDC2A208BDFD14249C", CHROME_TEST),
        "com.chrome.dev" to listOf("9044EE5FEE4BBC5E21DD44665431C4EB1F1F71A32716A0BC927BCBB39233CABF", CHROME_TEST),
        "org.mozilla.firefox" to listOf(FIREFOX),
        "org.mozilla.firefox_beta" to listOf(FIREFOX),
        "org.mozilla.fenix" to listOf("5004779088E7F988D5BC5CC5F8798FEBF4F8CD084A1B2A46EFD4C8EE4AEAF211"),
        "org.mozilla.focus" to listOf("6203A473BE36D64EE37F87FA500EDBC79EAB930610AB9B9FA4CA7D5C1F1B4FFC"),
        "com.brave.browser" to listOf("9C2DB70513515FDBFBBC585B3EDF3D7123D4DC67C94FFD306361C1D79BBF18AC"),
        "com.microsoft.emmx" to listOf("01E1999710A82C2749B4D50C445DC85D670B6136089D0A766A73827C82A1EAC9"),
        "com.opera.browser" to listOf("5D6AFBF87F652AF04647ADA0DF634CF22370900B164B09D50BD23AA2CB5285B8"),
        "com.opera.mini.native" to listOf("57ACBC525F1B2EBD19196CD6F014397CC910FD18841E0AE850FEBC3E1E593FF2"),
        "com.sec.android.app.sbrowser" to listOf("34DF0E7A9F1CF1892E45C056B4973CD81CCF148A4050D11AEA4AC5A65F900A42"),
        "com.vivaldi.browser" to listOf("E8A78544655BA8C09817F732768F5689B1662EC4B2BC5A0BC0EC138D33CA3D1E"),
        "com.duckduckgo.mobile.android" to listOf("BB7BB31C573C46A1DA7FC5C528A6ACF432108456FEEC50810C7F33694EB3D2D4"),
        // Not on that list, so believed only when they came with the phone.
        "com.google.android.googlequicksearchbox" to emptyList(),
        "com.opera.gx" to emptyList(),
        "com.mi.globalbrowser" to emptyList(),
        "com.android.browser" to emptyList(),
        "com.kiwibrowser.browser" to emptyList(),
        "org.torproject.torbrowser" to emptyList(),
    )

    fun isBrowser(packageName: String) = packageName in known

    fun isGenuine(context: Context, packageName: String): Boolean {
        val certificates = known[packageName] ?: return false
        val manager = context.packageManager
        return try {
            manager.getApplicationInfo(packageName, 0).flags and ApplicationInfo.FLAG_SYSTEM != 0 ||
                certificates.any { hex ->
                    val bytes = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
                    manager.hasSigningCertificate(packageName, bytes, PackageManager.CERT_INPUT_SHA256)
                }
        } catch (e: PackageManager.NameNotFoundException) {
            false
        }
    }
}
