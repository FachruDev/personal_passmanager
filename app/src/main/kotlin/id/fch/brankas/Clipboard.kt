package id.fch.brankas

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.os.SystemClock

/** Copies secrets and removes them from the clipboard after [CLEAR_MS]. */
object Clipboard {
    const val CLEAR_MS = 30_000L
    private const val LABEL = "Brankas"
    private val handler = Handler(Looper.getMainLooper())
    private var pending: Runnable? = null

    fun copy(context: Context, text: String, secret: Boolean = true) {
        val app = context.applicationContext
        val clip = ClipData.newPlainText(LABEL, text)
        if (secret) {
            // Hides the text in the preview that Android shows after copying.
            clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
        }
        app.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
        pending?.let(handler::removeCallbacks)
        pending = null
        if (!secret) return
        pending = Runnable { clear(app) }.also { handler.postDelayed(it, CLEAR_MS) }
        // Backup in case Android freezes the app before the timer above runs.
        val intent = PendingIntent.getBroadcast(
            app, 0, Intent(app, ClipboardCleaner::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        app.getSystemService(AlarmManager::class.java)
            .setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + CLEAR_MS, intent)
    }

    fun clear(context: Context) {
        val manager = context.getSystemService(ClipboardManager::class.java)
        // In the background Android hides the clip's description. Null then means "unknown", so clear anyway.
        val description: ClipDescription? = manager.primaryClipDescription
        if (description == null || description.label == LABEL) runCatching { manager.clearPrimaryClip() }
    }
}

class ClipboardCleaner : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Clipboard.clear(context)
}
