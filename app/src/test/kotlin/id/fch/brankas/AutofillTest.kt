package id.fch.brankas

import android.app.Activity
import android.app.assist.AssistStructure
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.View
import android.view.ViewStructure
import android.widget.EditText
import android.widget.LinearLayout
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureScreenRoboImage
import id.fch.brankas.autofill.AutofillActivity
import id.fch.brankas.autofill.Browsers
import id.fch.brankas.autofill.FormReader
import id.fch.brankas.core.Account
import id.fch.brankas.core.RecoveryKey
import id.fch.brankas.core.VaultItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowApplicationPackageManager

@RunWith(RobolectricTestRunner::class)
class AutofillTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val app: BrankasApp = ApplicationProvider.getApplicationContext()

    private fun openVault() {
        CoroutineScope(Dispatchers.Main).launch { app.session.create("kopi susu di teras sore", RecoveryKey.generate()) }
        rule.waitUntil(20_000) { shadowOf(Looper.getMainLooper()).idle(); app.session.vault != null }
        val two = Account(label = "fch2@gmail.com")
        app.session.update { saveAccount(two, it) }
        app.session.update { upsert(VaultItem(id = "shop", name = "Toko", username = "fch1@gmail.com", password = "a", uris = listOf("https://toko.id")), it) }
        app.session.update { upsert(VaultItem(id = "other", name = "Forum", username = "fch2@gmail.com", password = "b", accountId = two.id), it) }
    }

    private fun structure(vararg types: Int): AssistStructure = structure("com.contoh.toko") { activity ->
        LinearLayout(activity).apply {
            types.forEachIndexed { i, type -> addView(EditText(activity).apply { inputType = type; setText("isi $i"); id = 100 + i }) }
        }
    }

    private fun structure(app: String, content: (Activity) -> View): AssistStructure {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        activity.setContentView(content(activity))
        shadowOf(Looper.getMainLooper()).idle()
        val structure = AssistStructure::class.java.getDeclaredConstructor(Activity::class.java, Boolean::class.java, Int::class.java)
            .apply { isAccessible = true }.newInstance(activity, true, 0)
        // The system fills this in when the request comes from another app.
        AssistStructure::class.java.getDeclaredMethod("setActivityComponent", ComponentName::class.java)
            .apply { isAccessible = true }.invoke(structure, ComponentName(app, "Masuk"))
        return structure
    }

    /** Part of a web page, as browsers describe it to the autofill service. */
    private class Frame(context: Context, private val address: String, vararg content: View) : LinearLayout(context) {
        init {
            importantForAutofill = IMPORTANT_FOR_AUTOFILL_YES
            content.forEach(::addView)
        }

        override fun onProvideAutofillStructure(structure: ViewStructure, flags: Int) {
            super.onProvideAutofillStructure(structure, flags)
            structure.setWebDomain(address)
        }
    }

    private fun input(context: Context, type: Int, text: String) =
        EditText(context).apply { inputType = InputType.TYPE_CLASS_TEXT or type; setText(text) }

    private fun install(name: String, system: Boolean = false) = shadowOf(app.packageManager).installPackage(
        PackageInfo().apply {
            packageName = name
            applicationInfo = ApplicationInfo().apply { packageName = name; flags = if (system) ApplicationInfo.FLAG_SYSTEM else 0 }
        },
    )

    @Test fun `a frame of another site is not taken for the page around it`() {
        install("com.android.chrome", system = true)
        val form = FormReader.read(app, structure("com.android.chrome") {
            Frame(it, "https://toko.id", input(it, InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, "halaman"),
                Frame(it, "https://iklan.site", input(it, InputType.TYPE_TEXT_VARIATION_PASSWORD, "bingkai")))
        })!!
        assertEquals("iklan.site", form.webHost)
        assertNull(form.username)
        assertFalse(form.unknownSite)
        val plain = FormReader.read(app, structure("com.android.chrome") {
            Frame(it, "http://toko.id", input(it, InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, "a"), input(it, InputType.TYPE_TEXT_VARIATION_PASSWORD, "b"))
        })!!
        assertEquals("toko.id", plain.webHost)
        assertEquals("a", plain.usernameText)
        assertTrue(plain.insecureSite)
    }

    /** Robolectric has no signature check. Here every app is signed with the real Brave certificate. */
    @Implements(className = "android.app.ApplicationPackageManager")
    class SignedByBrave : ShadowApplicationPackageManager() {
        @Implementation
        fun hasSigningCertificate(name: String, certificate: ByteArray, type: Int): Boolean =
            type == PackageManager.CERT_INPUT_SHA256 && certificate.joinToString("") { "%02x".format(it) } == "9c2db70513515fdbfbbc585b3edf3d7123d4dc67c94ffd306361c1d79bbf18ac"
    }

    @Test @Config(shadows = [SignedByBrave::class])
    fun `only a genuine browser is believed about the site`() {
        fun read(name: String) = FormReader.read(app, structure(name) { Frame(it, "https://toko.id", input(it, InputType.TYPE_TEXT_VARIATION_PASSWORD, "x")) })!!
        install("com.brave.browser")
        install("com.peramban.lain")
        install("com.microsoft.emmx")
        assertEquals("toko.id", read("com.brave.browser").webHost)
        assertFalse(read("com.brave.browser").unknownSite)
        for (name in listOf("com.microsoft.emmx", "com.peramban.lain", "org.mozilla.firefox")) {
            assertNull(name, read(name).webHost)
            assertTrue(name, read(name).unknownSite)
        }
        // Every browser the app knows must be visible to the check on a real phone.
        val manifest = java.io.File("src/main/AndroidManifest.xml").readText()
        val listed = Regex("<package android:name=\"([^\"]+)\"").findAll(manifest).map { it.groupValues[1] }.toList()
        assertEquals(20, listed.count(Browsers::isBrowser))
    }

    @Test fun `on an unknown site nothing is suggested or remembered`() {
        openVault()
        app.session.update { upsert(VaultItem(id = "old", name = "Lama", username = "c", password = "c", uris = listOf("androidapp://com.peramban.lain")), it) }
        val intent = Intent(app, AutofillActivity::class.java).putExtra(AutofillActivity.PACKAGE, "com.peramban.lain").putExtra(AutofillActivity.UNKNOWN, true)
        val controller = Robolectric.buildActivity(AutofillActivity::class.java, intent).setup()
        rule.waitForIdle()
        rule.onNodeWithText("Brankas tidak bisa memastikan situs", substring = true).assertExists()
        captureScreenRoboImage("build/shots/52-situs-tidak-dikenal.png")
        rule.onNodeWithText("Lama").performScrollTo().performClick()
        rule.onNodeWithText("Isi Lama di sini?").assertExists()
        rule.onAllNodesWithText("Isi dan ingat").assertCountEquals(0)
        controller.pause().stop().destroy()
    }

    @Test fun `a vault whose time is up is locked before autofill uses it`() {
        openVault()
        val controller = Robolectric.buildActivity(AutofillActivity::class.java, Intent(app, AutofillActivity::class.java).putExtra(AutofillActivity.PACKAGE, "x")).setup()
        app.expectReturn()
        controller.pause().resume()
        // Back on screen, so the extra time for a file picker is over.
        controller.pause().stop()
        SystemClock.setCurrentTimeMillis(SystemClock.uptimeMillis() + app.prefs.lockDelayMs - 1)
        app.lockIfOverdue()
        assertNotNull(app.session.vault)
        SystemClock.setCurrentTimeMillis(SystemClock.uptimeMillis() + 1)
        app.lockIfOverdue()
        assertNull(app.session.vault)
    }

    @Test fun `finds the user name above a password, and nothing on other forms`() {
        val text = InputType.TYPE_CLASS_TEXT
        val form = FormReader.read(app, structure(text, text or InputType.TYPE_TEXT_VARIATION_PASSWORD))
        assertNotNull(form)
        assertEquals("isi 0", form!!.usernameText)
        assertEquals("isi 1", form.passwordText)
        assertEquals("com.contoh.toko", form.packageName)
        assertNull(form.webHost)
        assertNull(FormReader.read(app, structure(text, text)))
    }

    @Test fun `offers fitting logins and warns before filling another one`() {
        openVault()
        val intent = Intent(app, AutofillActivity::class.java).putExtra(AutofillActivity.PACKAGE, "com.android.chrome").putExtra(AutofillActivity.HOST, "akun.toko.id")
        val controller = Robolectric.buildActivity(AutofillActivity::class.java, intent).setup()
        rule.waitForIdle()
        rule.onNodeWithText("Toko").assertExists()
        rule.onAllNodesWithText("Forum").assertCountEquals(0)
        captureScreenRoboImage("build/shots/50-isi-otomatis.png")
        rule.onNodeWithText("Buat login baru").performScrollTo().assertExists()
        controller.pause().stop().destroy()

        val strange = Robolectric.buildActivity(AutofillActivity::class.java, Intent(intent).putExtra(AutofillActivity.HOST, "toko.id.palsu.site")).setup()
        rule.waitForIdle()
        rule.onNodeWithText("Toko").performScrollTo().performClick()
        rule.onNodeWithText("Isi Toko di sini?").assertExists()
        captureScreenRoboImage("build/shots/51-peringatan.png")
        strange.pause().stop().destroy()
    }

    @Test fun `a login typed elsewhere updates the saved one`() {
        openVault()
        AutofillActivity.pendingSave = VaultItem(name = "toko.id", username = "fch1@gmail.com", password = "baru", uris = listOf("https://toko.id"))
        val activity = Robolectric.buildActivity(AutofillActivity::class.java, Intent(app, AutofillActivity::class.java)).setup().get()
        rule.waitForIdle()
        rule.onNodeWithText("Perbarui password?").assertExists()
        rule.onNodeWithText("Perbarui").performScrollTo().performClick()
        rule.waitForIdle()
        assertTrue(activity.isFinishing)
        val item = app.session.data.active.single { it.id == "shop" }
        assertEquals("baru", item.password)
        assertEquals("a", item.history.single().password)
        assertNull(AutofillActivity.pendingSave)
    }
}
