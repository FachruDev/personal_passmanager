package id.fch.brankas

import android.app.Activity
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

class BrankasApp : Application() {
    lateinit var session: Session
        private set
    lateinit var prefs: Prefs
        private set

    private val handler = Handler(Looper.getMainLooper())
    private val lockNow = Runnable { session.lock() }
    private var visible = 0
    private var hiddenAt = 0L
    private var awaySince = 0L

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        session = Session(filesDir)
        registerActivityLifecycleCallbacks(object : Callbacks() {
            override fun onActivityStarted(activity: Activity) {
                handler.removeCallbacks(lockNow)
                lockIfOverdue()
                visible++
                hiddenAt = 0
            }

            override fun onActivityResumed(activity: Activity) {
                awaySince = 0
            }

            override fun onActivityStopped(activity: Activity) {
                if (--visible == 0) {
                    hiddenAt = SystemClock.elapsedRealtime()
                    handler.postDelayed(lockNow, delay())
                }
            }
        })
        registerReceiver(
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) = session.lock()
            },
            IntentFilter(Intent.ACTION_SCREEN_OFF),
        )
    }

    /** The timer may not have run while the phone slept or the app was frozen, so the elapsed time decides. */
    fun lockIfOverdue() {
        if (visible == 0 && hiddenAt > 0 && SystemClock.elapsedRealtime() - hiddenAt >= delay()) session.lock()
    }

    /** Call before opening a file picker or share sheet, so an immediate auto-lock does not interrupt it. */
    fun expectReturn() {
        awaySince = SystemClock.elapsedRealtime()
    }

    private fun delay(): Long {
        val chosen = prefs.lockDelayMs
        return if (awaySince > 0) maxOf(chosen, PICKER_MS) else chosen
    }

    private open class Callbacks : ActivityLifecycleCallbacks {
        override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
        override fun onActivityStarted(activity: Activity) = Unit
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivityStopped(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    }

    private companion object {
        const val PICKER_MS = 3 * 60 * 1000L
    }
}

val Context.app: BrankasApp get() = applicationContext as BrankasApp

/** Settings that are not secret. */
class Prefs(context: Context) {
    private val store = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var lockDelayMs: Long
        get() = store.getLong("lockDelay", 60_000)
        set(value) = store.edit().putLong("lockDelay", value).apply()

    /** Last time the master password was typed correctly, for the practice reminder. */
    var passwordTypedAt: Long
        get() = store.getLong("passwordTypedAt", 0)
        set(value) = store.edit().putLong("passwordTypedAt", value).apply()

    var backupAt: Long
        get() = store.getLong("backupAt", 0)
        set(value) = store.edit().putLong("backupAt", value).apply()
}
