package id.fch.brankas

import android.app.Activity
import android.app.assist.AssistStructure
import android.content.ComponentName
import android.content.Intent
import android.os.Looper
import android.text.InputType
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
import id.fch.brankas.autofill.FormReader
import id.fch.brankas.core.Account
import id.fch.brankas.core.RecoveryKey
import id.fch.brankas.core.VaultItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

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

    private fun structure(vararg types: Int): AssistStructure {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val box = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        types.forEachIndexed { i, type -> box.addView(EditText(activity).apply { inputType = type; setText("isi $i"); id = 100 + i }) }
        activity.setContentView(box)
        shadowOf(Looper.getMainLooper()).idle()
        val structure = AssistStructure::class.java.getDeclaredConstructor(Activity::class.java, Boolean::class.java, Int::class.java)
            .apply { isAccessible = true }.newInstance(activity, true, 0)
        // The system fills this in when the request comes from another app.
        AssistStructure::class.java.getDeclaredMethod("setActivityComponent", ComponentName::class.java)
            .apply { isAccessible = true }.invoke(structure, ComponentName("com.contoh.toko", "Masuk"))
        return structure
    }

    @Test fun `finds the user name above a password, and nothing on other forms`() {
        val text = InputType.TYPE_CLASS_TEXT
        val form = FormReader.read(structure(text, text or InputType.TYPE_TEXT_VARIATION_PASSWORD))
        assertNotNull(form)
        assertEquals("isi 0", form!!.usernameText)
        assertEquals("isi 1", form.passwordText)
        assertEquals("com.contoh.toko", form.packageName)
        assertNull(form.webHost)
        assertNull(FormReader.read(structure(text, text)))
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
