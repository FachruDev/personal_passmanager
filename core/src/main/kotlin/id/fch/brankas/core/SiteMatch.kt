package id.fch.brankas.core

import java.net.URI

/** Decides which logins belong to the app or website that asks to be filled. */
object SiteMatch {
    private const val APP = "androidapp://"

    fun appUri(packageName: String) = APP + packageName

    fun host(address: String): String? {
        val text = address.trim()
        if (text.isEmpty() || text.startsWith(APP, ignoreCase = true)) return null
        val withScheme = if ("://" in text) text else "https://$text"
        return runCatching { URI(withScheme).host }.getOrNull()
            ?.lowercase()?.trimEnd('.')?.removePrefix("www.")?.takeIf { it.isNotEmpty() }
    }

    /**
     * A site matches when its host equals the saved host or sits below it. So a login saved for
     * tokopedia.com fits accounts.tokopedia.com, but never tokopedia.com.evil.site.
     */
    fun matches(item: VaultItem, webHost: String?, packageName: String?): Boolean = item.uris.any { uri ->
        if (uri.trim().startsWith(APP, ignoreCase = true)) {
            // In a browser the website decides, not the browser app itself.
            webHost == null && packageName != null && uri.trim().substring(APP.length).trimEnd('/') == packageName
        } else {
            val saved = host(uri)
            val asked = webHost?.let(::host)
            // Without a dot, a saved host such as "com" would match every site below it.
            saved != null && asked != null &&
                (asked == saved || ('.' in saved && !isIpAddress(saved) && asked.endsWith(".$saved")))
        }
    }

    private fun isIpAddress(host: String) = host.all { it.isDigit() || it == '.' } || ':' in host
}
