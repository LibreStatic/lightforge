package com.librestatic.lightforge.feature.viewer.qr

import android.content.ContentValues
import android.provider.ContactsContract
import com.librestatic.lightforge.core.model.QrPayloadParser
import org.junit.Assert.assertEquals
import org.junit.Test

class QrContactIntentDeviceTest {
    @Suppress("DEPRECATION")
    @Test fun contactEditorReceivesEveryNumberEmailAndWebsite() {
        val contact = QrPayloadParser.parse(
            "BEGIN:VCARD\nFN:Example\nTEL:111\nTEL:222\nTEL:333\nEMAIL:a@example.org\n" +
                "EMAIL:b@example.org\nEMAIL:c@example.org\nURL:https://example.org\nEND:VCARD",
        )
        val intent = requireNotNull(QrActionLauncher.intentFor(contact, QrAction.AddContact))
        val rows = requireNotNull(intent.getParcelableArrayListExtra<ContentValues>(ContactsContract.Intents.Insert.DATA))
        assertEquals(
            listOf("111", "222", "333", "a@example.org", "b@example.org", "c@example.org", "https://example.org"),
            rows.map { it.getAsString(ContactsContract.Data.DATA1) },
        )
        assertEquals(ContactsContract.CommonDataKinds.Website.CONTENT_ITEM_TYPE, rows.last().getAsString(ContactsContract.Data.MIMETYPE))
    }
}
