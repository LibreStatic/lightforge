package com.librestatic.lightforge.core.security

import java.security.GeneralSecurityException
import org.junit.Assert.*
import org.junit.Test

class PrivateRecoveryCodeTest {
    @Test fun aCodeSurvivesHowPeopleWriteIt() {
        repeat(200) {
            val code = PrivateRecoveryCode.generate()
            assertTrue(code.text, code.text.matches(Regex("(?:[0-9A-HJKMNP-TV-Z]{4}-){7}[0-9A-HJKMNP-TV-Z]{4}")))
            val variants = listOf(code.text, code.text.lowercase(), code.text.replace("-", ""), code.text.replace("-", " "),
                "  " + code.text.replace('0', 'O').replace('1', 'l') + "\n", code.text.replaceFirst("-", "\n"))
            variants.forEach { assertEquals(code.text, PrivateRecoveryCode.parse(it)?.text) }
        }
    }

    @Test fun anySingleMistakeIsNoticed() {
        val text = PrivateRecoveryCode.generate().text
        text.indices.filter { text[it] != '-' }.forEach { index ->
            val wrong = if (text[index] == '7') '8' else '7'
            assertNull(PrivateRecoveryCode.parse(text.replaceRange(index, index + 1, wrong.toString())))
        }
        assertNull(PrivateRecoveryCode.parse(text.dropLast(1)))
        assertNull(PrivateRecoveryCode.parse(text + "A"))
        assertNull(PrivateRecoveryCode.parse(""))
    }

    @Test fun theCodeIsFoundInsideTheSavedNote() {
        val code = PrivateRecoveryCode.generate()
        val note = "Código de recuperación del álbum privado de Lightforge:\n\n${code.text}\n\nÚsalo si se quita el bloqueo. No lo compartas con nadie."
        assertEquals(code.text, PrivateRecoveryCode.find(note)?.text)
        assertEquals(code.text, PrivateRecoveryCode.find("\uFEFF" + note.replace("\n", "\r\n"))?.text)
        assertNull(PrivateRecoveryCode.find("Nothing that looks like a code is here, only words that are long enough to try"))
    }

    @Test fun onlyTheSameCodeAndContextOpenAWrapper() {
        val code = PrivateRecoveryCode.generate()
        val secret = ByteArray(32) { it.toByte() }
        val wrapped = code.wrap(secret, "item-a")
        assertArrayEquals(secret, PrivateRecoveryCode.fromSecretKey(code.toSecretKey()).unwrap(wrapped, "item-a"))
        assertThrows(GeneralSecurityException::class.java) { code.unwrap(wrapped, "item-b") }
        assertThrows(GeneralSecurityException::class.java) { PrivateRecoveryCode.generate().unwrap(wrapped, "item-a") }
        assertFalse("The code never reaches a log", code.toString().contains(code.text))
    }
}
