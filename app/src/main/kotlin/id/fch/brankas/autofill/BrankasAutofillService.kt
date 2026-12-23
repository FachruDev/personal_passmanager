package id.fch.brankas.autofill

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.CancellationSignal
import android.service.autofill.AutofillService
import android.service.autofill.Dataset
import android.service.autofill.FillCallback
import android.service.autofill.FillRequest
import android.service.autofill.FillResponse
import android.service.autofill.SaveCallback
import android.service.autofill.SaveInfo
import android.service.autofill.SaveRequest
import android.view.autofill.AutofillId
import android.view.autofill.AutofillValue
import android.widget.RemoteViews
import id.fch.brankas.R
import id.fch.brankas.app
import id.fch.brankas.core.ItemType
import id.fch.brankas.core.SiteMatch
import id.fch.brankas.core.VaultItem

class BrankasAutofillService : AutofillService() {

    override fun onFillRequest(request: FillRequest, cancel: CancellationSignal, callback: FillCallback) {
        app.lockIfOverdue()
        val form = FormReader.read(this, request.fillContexts.last().structure)
        if (form == null || form.packageName == packageName || !app.session.exists) return callback.onSuccess(null)

        val response = FillResponse.Builder()
        // Nothing is offered by itself on an unencrypted or unknown page. The person can still pick on purpose.
        if (!form.insecureSite && !form.unknownSite) {
            val data = app.session.data
            data.active.filter { it.type == ItemType.LOGIN && SiteMatch.matches(it, form.webHost, form.packageName) }
                .take(4)
                .forEach { item ->
                    val owner = data.accounts.find { it.id == item.accountId }?.label
                    val detail = listOfNotNull(item.username.ifEmpty { null }, owner?.takeIf { it != item.username })
                    AutofillReply.dataset(this, form.username, form.password, item, item.name, detail.joinToString(", "))
                        ?.let(response::addDataset)
                }
        }
        response.addDataset(openAppRow(form))

        val required = listOfNotNull(form.password).ifEmpty { null }
        if (required != null) {
            response.setSaveInfo(
                SaveInfo.Builder(SaveInfo.SAVE_DATA_TYPE_USERNAME or SaveInfo.SAVE_DATA_TYPE_PASSWORD, required.toTypedArray())
                    .apply { form.username?.let { setOptionalIds(arrayOf(it)) } }
                    .build(),
            )
        }
        callback.onSuccess(response.build())
    }

    private fun openAppRow(form: LoginForm): Dataset {
        val intent = Intent(this, AutofillActivity::class.java)
            .putExtra(AutofillActivity.USERNAME, form.username)
            .putExtra(AutofillActivity.PASSWORD, form.password)
            .putExtra(AutofillActivity.PACKAGE, form.packageName)
            .putExtra(AutofillActivity.HOST, form.webHost)
            .putExtra(AutofillActivity.INSECURE, form.insecureSite)
            .putExtra(AutofillActivity.UNKNOWN, form.unknownSite)
        val locked = app.session.vault == null
        val row = AutofillReply.row(
            this,
            if (locked) "Buka Brankas" else "Cari di Brankas",
            form.webHost ?: "Pilih atau buat login",
        )
        return Dataset.Builder(row).run {
            listOfNotNull(form.username, form.password).forEach { setValue(it, null, row) }
            setAuthentication(pending(intent).intentSender)
            build()
        }
    }

    override fun onSaveRequest(request: SaveRequest, callback: SaveCallback) {
        val form = FormReader.read(this, request.fillContexts.last().structure)
        if (form == null || form.passwordText.isEmpty()) return callback.onSuccess()
        // Kept in this process only. An intent would carry the password through the system.
        AutofillActivity.pendingSave = VaultItem(
            name = form.webHost?.let(SiteMatch::host) ?: appLabel(form.packageName),
            username = form.usernameText,
            password = form.passwordText,
            // Tied to the browser app instead, the login would be offered on every site shown there.
            uris = if (form.unknownSite) emptyList() else listOf(form.webHost?.let { "https://$it" } ?: SiteMatch.appUri(form.packageName)),
        )
        callback.onSuccess(pending(Intent(this, AutofillActivity::class.java)).intentSender)
    }

    private fun appLabel(packageName: String): String = runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageName, 0)).toString()
    }.getOrDefault(packageName)

    private fun pending(intent: Intent): PendingIntent = PendingIntent.getActivity(
        this, ++requests, intent, PendingIntent.FLAG_CANCEL_CURRENT or mutableFlag(),
    )

    // The autofill framework adds its own extras to this explicit, non-exported intent.
    private fun mutableFlag() = if (android.os.Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0

    private companion object {
        var requests = 0
    }
}

object AutofillReply {
    fun row(context: Context, title: String, subtitle: String) =
        RemoteViews(context.packageName, R.layout.autofill_row).apply {
            setTextViewText(R.id.title, title)
            setTextViewText(R.id.subtitle, subtitle)
        }

    fun dataset(
        context: Context, username: AutofillId?, password: AutofillId?, item: VaultItem, title: String, subtitle: String,
    ): Dataset? {
        val values = listOfNotNull(
            username?.takeIf { item.username.isNotEmpty() }?.let { it to item.username },
            password?.takeIf { item.password.isNotEmpty() }?.let { it to item.password },
        )
        if (values.isEmpty()) return null
        val row = row(context, title, subtitle)
        return Dataset.Builder(row).run {
            values.forEach { (id, value) -> setValue(id, AutofillValue.forText(value), row) }
            build()
        }
    }
}
