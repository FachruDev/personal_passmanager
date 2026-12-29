package id.fch.brankas.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

class ImportException(val reason: Reason) : Exception(reason.name) {
    enum class Reason { ENCRYPTED_EXPORT, UNKNOWN_FORMAT, EMPTY }
}

/** Reads unencrypted exports from Bitwarden (JSON or CSV), Chrome, Firefox and similar CSV files. */
object Transfer {

    fun import(text: String, now: Long): List<ImportedItem> {
        val clean = text.removePrefix("\uFEFF").trim()
        val items = if (clean.startsWith("{")) fromBitwardenJson(clean, now) else fromCsv(clean, now)
        if (items.isEmpty()) throw ImportException(ImportException.Reason.EMPTY)
        return items
    }

    private fun fromBitwardenJson(text: String, now: Long): List<ImportedItem> {
        val root = runCatching { VaultCrypto.json.parseToJsonElement(text) as JsonObject }.getOrNull()
            ?: throw ImportException(ImportException.Reason.UNKNOWN_FORMAT)
        if ((root["encrypted"] as? JsonPrimitive)?.booleanOrNull == true) {
            throw ImportException(ImportException.Reason.ENCRYPTED_EXPORT)
        }
        val entries = root["items"] as? JsonArray ?: throw ImportException(ImportException.Reason.UNKNOWN_FORMAT)
        val folders = root.objects("folders").associate { it.text("id") to it.text("name") }
        return entries.filterIsInstance<JsonObject>().map { entry ->
            val login = entry["login"] as? JsonObject
            val card = entry["card"] as? JsonObject
            val identity = entry["identity"] as? JsonObject
            val ssh = entry["sshKey"] as? JsonObject
            val extra = identity?.keys.orEmpty().map { CustomField(it, identity.text(it)) } + if (ssh == null) emptyList() else listOf(
                CustomField("Kunci privat", ssh.text("privateKey"), true),
                CustomField("Kunci publik", ssh.text("publicKey")),
                CustomField("Sidik kunci", ssh.text("keyFingerprint")),
            )
            val item = VaultItem(
                type = when ((entry["type"] as? JsonPrimitive)?.intOrNull) {
                    1 -> ItemType.LOGIN
                    3 -> ItemType.CARD
                    5 -> ItemType.KEY
                    else -> ItemType.NOTE
                },
                key = if (ssh != null) KeyKind.SSH else null,
                name = entry.text("name"),
                notes = entry.text("notes"),
                favorite = (entry["favorite"] as? JsonPrimitive)?.booleanOrNull ?: false,
                username = login.text("username"),
                password = login.text("password"),
                totp = login.text("totp"),
                uris = login.objects("uris").map { it.text("uri") }.filter(String::isNotEmpty),
                card = card?.let {
                    CardData(
                        holder = it.text("cardholderName"),
                        number = it.text("number"),
                        expiry = listOf(it.text("expMonth").padStart(2, '0'), it.text("expYear").takeLast(2))
                            .takeIf { parts -> parts[1].isNotEmpty() }?.joinToString("/").orEmpty(),
                        cvv = it.text("code"),
                    )
                },
                fields = (entry.objects("fields").map {
                    CustomField(it.text("name"), it.text("value"), (it["type"] as? JsonPrimitive)?.intOrNull == 1)
                } + extra).filter { it.value.isNotEmpty() },
                createdAt = now,
                updatedAt = now,
            )
            ImportedItem(item, folders[entry.text("folderId")].orEmpty())
        }
    }

    private fun fromCsv(text: String, now: Long): List<ImportedItem> {
        val rows = parseCsv(text)
        val header = rows.firstOrNull()?.map { it.trim().lowercase() }.orEmpty()
        fun column(vararg names: String) = names.map(header::indexOf).firstOrNull { it >= 0 } ?: -1
        val name = column("name", "title")
        val url = column("login_uri", "url", "website")
        val user = column("login_username", "username", "login")
        val pass = column("login_password", "password")
        val note = column("notes", "note")
        val totp = column("login_totp", "totp", "otpauth")
        val folder = column("folder", "group")
        val type = column("type")
        val star = column("favorite")
        val fields = column("fields")
        if (pass < 0) throw ImportException(ImportException.Reason.UNKNOWN_FORMAT)
        return rows.drop(1).filter { row -> row.any(String::isNotBlank) }.map { row ->
            fun cell(index: Int) = row.getOrNull(index).orEmpty()
            // Bitwarden puts several addresses in one cell, separated by commas.
            val uris = cell(url).split(Regex(",(?=\\s*[a-zA-Z]+://)")).map(String::trim).filter(String::isNotEmpty)
            val item = VaultItem(
                type = if (cell(type) == "note") ItemType.NOTE else ItemType.LOGIN,
                name = cell(name).ifBlank { uris.firstOrNull()?.let(SiteMatch::host) ?: cell(user) },
                username = cell(user),
                password = cell(pass),
                uris = uris,
                totp = cell(totp),
                notes = cell(note),
                favorite = cell(star) == "1",
                fields = cell(fields).lines().filter { ": " in it }
                    .map { CustomField(it.substringBefore(": "), it.substringAfter(": ")) },
                createdAt = now,
                updatedAt = now,
            )
            ImportedItem(item, cell(folder))
        }
    }

    internal fun parseCsv(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                quoted && c == '"' && text.getOrNull(i + 1) == '"' -> { cell.append('"'); i++ }
                c == '"' && (quoted || cell.isEmpty()) -> quoted = !quoted
                !quoted && c == ',' -> { row += cell.toString(); cell.clear() }
                !quoted && (c == '\n' || c == '\r') -> {
                    if (c == '\r' && text.getOrNull(i + 1) == '\n') i++
                    row += cell.toString(); cell.clear()
                    rows += row
                    row = mutableListOf()
                }
                else -> cell.append(c)
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) rows += row + cell.toString()
        return rows
    }

    /** Unencrypted export that Bitwarden can import, so the data is never locked into this app. */
    fun toBitwardenJson(data: VaultData): String {
        return buildJsonObject {
            put("encrypted", false)
            putJsonArray("folders") {
                data.accounts.forEach { add(buildJsonObject { put("id", it.id); put("name", it.label) }) }
            }
            putJsonArray("items") { data.active.forEach { add(it.toBitwarden()) } }
        }.toString()
    }

    private fun VaultItem.toBitwarden(): JsonObject = buildJsonObject {
        put("id", id)
        put("folderId", JsonPrimitive(accountId))
        put("type", when (type) { ItemType.LOGIN -> 1; ItemType.NOTE, ItemType.DOCUMENT, ItemType.KEY -> 2; ItemType.CARD -> 3 })
        put("name", name)
        put("notes", notes)
        put("favorite", favorite)
        put("fields", buildJsonArray {
            val pin = card?.pin.orEmpty()
            // Bitwarden has no place of its own for these. Files cannot be part of its JSON format at all.
            val codes = backupCodes.map { CustomField(if (it.usedAt == null) "Kode cadangan" else "Kode cadangan, terpakai", it.code, true) }
            val all = fields + codes + if (pin.isEmpty()) emptyList() else listOf(CustomField("PIN", pin, true))
            all.forEach {
                add(buildJsonObject {
                    put("name", it.name); put("value", it.value); put("type", if (it.hidden) 1 else 0)
                })
            }
        })
        when (type) {
            ItemType.LOGIN -> putJsonObject("login") {
                put("username", username)
                put("password", password)
                put("totp", if (totp.isEmpty()) JsonNull else JsonPrimitive(totp))
                putJsonArray("uris") {
                    uris.forEach { add(buildJsonObject { put("match", JsonNull); put("uri", it) }) }
                }
            }
            ItemType.NOTE, ItemType.DOCUMENT, ItemType.KEY -> putJsonObject("secureNote") { put("type", 0) }
            ItemType.CARD -> putJsonObject("card") {
                val value = card ?: CardData()
                put("cardholderName", value.holder)
                put("number", value.number)
                put("expMonth", value.expiry.substringBefore('/').trim().trimStart('0'))
                put("expYear", value.expiry.substringAfter('/', "").trim().let { if (it.length == 2) "20$it" else it })
                put("code", value.cvv)
            }
        }
    }

    private fun JsonObject?.text(key: String): String =
        (this?.get(key) as? JsonPrimitive)?.contentOrNull.orEmpty()

    private fun JsonObject?.objects(key: String): List<JsonObject> =
        (this?.get(key) as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()
}
