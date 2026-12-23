package id.fch.brankas.autofill

import android.app.assist.AssistStructure
import android.app.assist.AssistStructure.ViewNode
import android.text.InputType
import android.view.View
import android.view.autofill.AutofillId

/** The login fields found on another app's screen, and who is asking. */
class LoginForm(
    val username: AutofillId?,
    val password: AutofillId?,
    val usernameText: String,
    val passwordText: String,
    val packageName: String,
    val webHost: String?,
    val insecureSite: Boolean,
)

object FormReader {
    /**
     * Any app can claim to show any website. Only browsers are believed; for the rest,
     * the app itself is what a login is matched against.
     */
    private val browsers = setOf(
        "com.android.chrome", "com.chrome.beta", "com.chrome.dev", "com.google.android.googlequicksearchbox",
        "org.mozilla.firefox", "org.mozilla.firefox_beta", "org.mozilla.fenix", "org.mozilla.focus",
        "com.brave.browser", "com.microsoft.emmx", "com.opera.browser", "com.opera.mini.native", "com.opera.gx",
        "com.sec.android.app.sbrowser", "com.vivaldi.browser", "com.duckduckgo.mobile.android",
        "com.mi.globalbrowser", "com.android.browser", "com.kiwibrowser.browser", "org.torproject.torbrowser",
    )

    private class Found(val id: AutofillId, val text: String)

    fun read(structure: AssistStructure): LoginForm? {
        val packageName = structure.activityComponent.packageName
        val nodes = mutableListOf<ViewNode>()
        for (i in 0 until structure.windowNodeCount) collect(structure.getWindowNodeAt(i).rootViewNode, nodes)

        var username: Found? = null
        var password: Found? = null
        var lastText: Found? = null
        for (node in nodes) {
            val id = node.autofillId ?: continue
            val field = Found(id, node.autofillValue?.takeIf { it.isText }?.textValue?.toString() ?: node.text?.toString().orEmpty())
            when (kind(node)) {
                Kind.PASSWORD -> if (password == null) {
                    password = field
                    // Without a labelled user name, the text field just above the password is it.
                    if (username == null) username = lastText
                }
                Kind.USERNAME -> if (username == null) username = field
                Kind.TEXT -> lastText = field
                Kind.OTHER -> Unit
            }
        }
        if (username == null && password == null) return null

        val web = nodes.firstOrNull { !it.webDomain.isNullOrEmpty() }
        val trusted = packageName in browsers
        return LoginForm(
            username?.id, password?.id, username?.text.orEmpty(), password?.text.orEmpty(),
            packageName,
            if (trusted) web?.webDomain else null,
            trusted && web?.webScheme == "http",
        )
    }

    private fun collect(node: ViewNode, into: MutableList<ViewNode>) {
        if (node.visibility == View.VISIBLE) into += node
        for (i in 0 until node.childCount) collect(node.getChildAt(i), into)
    }

    private enum class Kind { USERNAME, PASSWORD, TEXT, OTHER }

    private fun kind(node: ViewNode): Kind {
        val html = node.htmlInfo?.attributes?.associate { it.first.lowercase() to it.second.orEmpty().lowercase() }.orEmpty()
        val hints = (node.autofillHints?.map { it.lowercase() }.orEmpty() + html["autocomplete"].orEmpty().split(' '))
            .filter(String::isNotEmpty)
        if (hints.any { "password" in it }) return Kind.PASSWORD
        if (hints.any { it.startsWith("username") || "email" in it }) return Kind.USERNAME
        if (hints.any { "one-time" in it || "otp" in it || it.startsWith("cc-") || "creditcard" in it }) return Kind.OTHER

        when (html["type"]) {
            "password" -> return Kind.PASSWORD
            "email" -> return Kind.USERNAME
            "text", "tel" -> return if (looksLikeUser(html["name"].orEmpty() + " " + html["id"])) Kind.USERNAME else Kind.TEXT
            null -> Unit
            else -> return Kind.OTHER
        }
        val isInput = node.className?.contains("EditText") == true || node.autofillType == View.AUTOFILL_TYPE_TEXT
        if (!isInput) return Kind.OTHER
        val type = node.inputType
        val variation = type and InputType.TYPE_MASK_VARIATION
        when (type and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_TEXT -> when (variation) {
                InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD -> return Kind.PASSWORD
                InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS ->
                    return Kind.USERNAME
            }
            InputType.TYPE_CLASS_NUMBER -> if (variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD) return Kind.PASSWORD
        }
        val label = node.idEntry.orEmpty() + " " + node.hint.orEmpty()
        return if (looksLikeUser(label)) Kind.USERNAME else Kind.TEXT
    }

    private fun looksLikeUser(text: String) =
        listOf("user", "email", "e-mail", "login", "nomor hp", "phone").any { it in text.lowercase() }
}
