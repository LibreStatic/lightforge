package com.librestatic.lightforge.feature.viewer.qr

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.wifi.WifiNetworkSuggestion
import android.os.Build
import android.os.PersistableBundle
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.Settings
import android.widget.Toast
import com.librestatic.lightforge.core.model.QrPayload
import com.librestatic.lightforge.core.model.QrWifiSecurity
import com.librestatic.lightforge.feature.viewer.R
import java.time.ZoneOffset

/**
 * Intents behind the QR sheet. Nothing here runs until the user taps an action, and every launch
 * fails soft with a toast. The apps that handle the intents ask for their own confirmation.
 */
internal object QrActionLauncher {
    fun perform(context: Context, payload: QrPayload, action: QrAction) {
        when (action) {
            QrAction.Copy -> copy(context, (payload as? QrPayload.Wifi)?.ssid ?: payload.raw, sensitive = false)
            QrAction.CopyPassword -> (payload as? QrPayload.Wifi)?.password?.let { copy(context, it, sensitive = true) }
            QrAction.Share -> launch(context, Intent.createChooser(
                Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, payload.raw),
                null,
            ))
            else -> {
                // Network suggestions can reject malformed SSIDs or passphrases before launch.
                val intent = try {
                    intentFor(payload, action)
                } catch (_: IllegalArgumentException) {
                    null
                } catch (_: IllegalStateException) {
                    null
                }
                if (intent != null) launch(context, intent)
                else Toast.makeText(context, R.string.viewer_qr_unavailable, Toast.LENGTH_SHORT).show()
            }
        }
    }

    /** The intent for a launching [action], or null when [payload] cannot do it (such as a script-scheme text). */
    internal fun intentFor(payload: QrPayload, action: QrAction): Intent? = when {
        action == QrAction.Open && payload is QrPayload.Url ->
            Intent(Intent.ACTION_VIEW, Uri.parse(payload.url)).addCategory(Intent.CATEGORY_BROWSABLE)
        action == QrAction.ConnectWifi && payload is QrPayload.Wifi -> wifiIntent(payload)
        action == QrAction.AddContact && payload is QrPayload.Contact -> contactIntent(payload)
        action == QrAction.Call && payload is QrPayload.Phone ->
            Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", payload.number, null))
        action == QrAction.Email && payload is QrPayload.Email -> emailIntent(payload)
        action == QrAction.AddToCalendar && payload is QrPayload.CalendarEvent -> calendarIntent(payload)
        action == QrAction.OpenLocation && payload is QrPayload.Geo -> Intent(
            Intent.ACTION_VIEW,
            Uri.parse(
                "geo:${payload.latitude},${payload.longitude}" +
                    (payload.query?.let { "?q=${Uri.encode(it)}" } ?: "?q=${payload.latitude},${payload.longitude}"),
            ),
        )
        else -> null
    }

    private fun wifiIntent(wifi: QrPayload.Wifi): Intent? {
        val builder = WifiNetworkSuggestion.Builder().setSsid(wifi.ssid).setIsHiddenSsid(wifi.hidden)
        val password = wifi.password.orEmpty()
        when (wifi.security) {
            QrWifiSecurity.Open -> Unit
            QrWifiSecurity.Wpa -> builder.setWpa2Passphrase(password)
            QrWifiSecurity.Wpa3 -> builder.setWpa3Passphrase(password)
            QrWifiSecurity.Wep -> return null
        }
        // The system dialog asks the user to save the network; no Wi-Fi permission is needed.
        return Intent(Settings.ACTION_WIFI_ADD_NETWORKS).putParcelableArrayListExtra(
            Settings.EXTRA_WIFI_NETWORK_LIST,
            arrayListOf(builder.build()),
        )
    }

    private fun contactIntent(contact: QrPayload.Contact) =
        Intent(ContactsContract.Intents.Insert.ACTION).setType(ContactsContract.RawContacts.CONTENT_TYPE).apply {
            contact.name?.let { putExtra(ContactsContract.Intents.Insert.NAME, it) }
            contact.organization?.let { putExtra(ContactsContract.Intents.Insert.COMPANY, it) }
            contact.title?.let { putExtra(ContactsContract.Intents.Insert.JOB_TITLE, it) }
            val rows = arrayListOf<ContentValues>()
            fun addRows(mime: String, values: List<String>) {
                values.forEach { value ->
                    rows += ContentValues().apply {
                        put(ContactsContract.Data.MIMETYPE, mime)
                        put(ContactsContract.Data.DATA1, value)
                    }
                }
            }
            addRows(ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE, contact.phones)
            addRows(ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE, contact.emails)
            addRows(ContactsContract.CommonDataKinds.Website.CONTENT_ITEM_TYPE, contact.urls)
            putParcelableArrayListExtra(ContactsContract.Intents.Insert.DATA, rows)
            contact.address?.let { putExtra(ContactsContract.Intents.Insert.POSTAL, it) }
        }

    private fun emailIntent(email: QrPayload.Email) = Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", email.address, null)).apply {
        email.subject?.let { putExtra(Intent.EXTRA_SUBJECT, it) }
        email.body?.let { putExtra(Intent.EXTRA_TEXT, it) }
    }

    private fun calendarIntent(event: QrPayload.CalendarEvent) =
        Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI).apply {
            event.summary?.let { putExtra(CalendarContract.Events.TITLE, it) }
            event.location?.let { putExtra(CalendarContract.Events.EVENT_LOCATION, it) }
            event.description?.let { putExtra(CalendarContract.Events.DESCRIPTION, it) }
            val allDay = event.start?.allDay == true
            if (allDay) putExtra(CalendarContract.Events.ALL_DAY, true)
            // All-day events are stored in UTC by the calendar provider.
            event.start?.let {
                putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, if (allDay) it.epochMillis(ZoneOffset.UTC) else it.epochMillis())
            }
            event.end?.let {
                putExtra(CalendarContract.EXTRA_EVENT_END_TIME, if (allDay) it.epochMillis(ZoneOffset.UTC) else it.epochMillis())
            }
        }

    private fun copy(context: Context, text: String, sensitive: Boolean) {
        val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
        val clip = ClipData.newPlainText(context.getString(R.string.viewer_qr_clip_label), text)
        if (sensitive && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
        }
        clipboard.setPrimaryClip(clip)
        // Android 13+ shows its own clipboard confirmation.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            Toast.makeText(context, R.string.viewer_qr_copied, Toast.LENGTH_SHORT).show()
        }
    }

    private fun launch(context: Context, intent: Intent) {
        try {
            context.startActivity(if (context is Activity) intent else intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, R.string.viewer_qr_unavailable, Toast.LENGTH_SHORT).show()
        } catch (_: SecurityException) {
            Toast.makeText(context, R.string.viewer_qr_unavailable, Toast.LENGTH_SHORT).show()
        }
    }
}
