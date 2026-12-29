package id.fch.brankas

import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import java.io.File
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Signs that the phone itself may not be safe. An app cannot prove that a phone is clean, because
 * whoever controls the system also controls what the app gets to see. So this only finds the obvious.
 */
object DeviceCheck {
    sealed interface Finding {
        data object NoScreenLock : Finding
        data object Rooted : Finding
        data object UsbDebugging : Finding
        data class OldPatch(val months: Long) : Finding
        /** Apps that were installed later and may read the screen and tap on it. */
        data class ScreenReaders(val apps: List<String>) : Finding
        /** A keyboard that did not come with the phone. It sees everything that is typed. */
        data class Keyboard(val app: String) : Finding
    }

    fun run(context: Context): List<Finding> = buildList {
        if (rooted()) add(Finding.Rooted)
        if (!context.getSystemService(KeyguardManager::class.java).isDeviceSecure) add(Finding.NoScreenLock)
        val readers = components(secure(context, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES))
            .filter { !preinstalled(context, it) }.map { name(context, it) }.distinct()
        if (readers.isNotEmpty()) add(Finding.ScreenReaders(readers))
        components(secure(context, Settings.Secure.DEFAULT_INPUT_METHOD)).firstOrNull()
            ?.takeIf { !preinstalled(context, it) }?.let { add(Finding.Keyboard(name(context, it))) }
        if (Settings.Global.getInt(context.contentResolver, Settings.Global.ADB_ENABLED, 0) == 1) add(Finding.UsbDebugging)
        patchAge(Build.VERSION.SECURITY_PATCH, LocalDate.now())?.takeIf { it >= OLD_MONTHS }?.let { add(Finding.OldPatch(it)) }
    }

    internal fun patchAge(patch: String, today: LocalDate): Long? =
        runCatching { ChronoUnit.MONTHS.between(LocalDate.parse(patch), today) }.getOrNull()

    /** The setting holds "package/class" entries separated by colons. */
    internal fun components(setting: String): List<String> =
        setting.split(':').mapNotNull { ComponentName.unflattenFromString(it)?.packageName }

    private fun secure(context: Context, key: String) = Settings.Secure.getString(context.contentResolver, key).orEmpty()

    private fun info(context: Context, app: String): ApplicationInfo? = try {
        context.packageManager.getApplicationInfo(app, 0)
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }

    private fun preinstalled(context: Context, app: String) =
        info(context, app)?.let { it.flags and ApplicationInfo.FLAG_SYSTEM != 0 } ?: false

    private fun name(context: Context, app: String) =
        info(context, app)?.let { context.packageManager.getApplicationLabel(it).toString() } ?: app

    private fun rooted() = "test-keys" in Build.TAGS.orEmpty() ||
        listOf("/system/bin/su", "/system/xbin/su", "/sbin/su", "/vendor/bin/su", "/su/bin/su", "/data/adb/magisk", "/system/app/Superuser.apk")
            .any { File(it).exists() }

    private const val OLD_MONTHS = 12L
}
