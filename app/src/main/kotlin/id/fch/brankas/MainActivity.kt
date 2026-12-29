package id.fch.brankas

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import id.fch.brankas.ui.BrankasTheme
import id.fch.brankas.ui.LocalUi
import id.fch.brankas.ui.MainApp
import id.fch.brankas.ui.Tab
import id.fch.brankas.ui.Ui
import id.fch.brankas.ui.VaultGate

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        protectWindow()
        enableEdgeToEdge()
        val ui = Ui(this)
        setContent {
            var tab by remember { mutableStateOf(Tab.ACCOUNTS) }
            // Nothing from before the lock should be on screen after unlocking, least of all a half-edited item.
            LaunchedEffect(app.session.vault == null) { if (app.session.vault == null) ui.reset() }
            BrankasTheme { CompositionLocalProvider(LocalUi provides ui) { VaultGate { MainApp(tab) { tab = it } } } }
        }
    }
}

/** No screenshots, screen recording or preview in recent apps, and no other app drawing on top. */
fun Activity.protectWindow() {
    window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
    window.decorView.hideFromOtherApps()
    // Extra protection only: a phone that refuses it must still be able to open the vault.
    if (Build.VERSION.SDK_INT >= 31) runCatching { window.setHideOverlayWindows(true) }
}

/**
 * Two kinds of apps may look inside other apps. Autofill services, such as Google's, could offer to
 * save the master password in their cloud. Accessibility services are how most password stealers
 * work; from Android 14 only real aids for people with disabilities, like TalkBack, still get in.
 */
fun View.hideFromOtherApps() {
    importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
    if (Build.VERSION.SDK_INT >= 34) setAccessibilityDataSensitive(View.ACCESSIBILITY_DATA_SENSITIVE_YES)
}
