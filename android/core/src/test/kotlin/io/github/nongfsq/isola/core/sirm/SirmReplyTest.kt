package io.github.nongfsq.isola.core.sirm

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** sirm-contract §2: KEY=value lines, repeated keys, errors, and the success rule. */
class SirmReplyTest {
    @Test
    fun `reads keys, keeps repeats in order, and ignores other lines`() {
        val reply =
            SirmReply.parse(
                0,
                "BACKEND=engine\nADDED=0:a true\nnot a key line\nlower=x\nADDED=0:b false\r\nDETAIL=a = b\nEMPTY=\n",
            )
        assertEquals("engine", reply["BACKEND"])
        assertEquals(listOf("0:a true", "0:b false"), reply.all("ADDED"))
        assertEquals("a = b", reply["DETAIL"])
        assertEquals("", reply["EMPTY"])
        assertNull(reply["lower"])
        assertFalse(reply.has("not a key line"))
        assertTrue(reply.succeeded)
        assertFalse(reply.ok)
    }

    @Test
    fun `an ERROR line or a non-zero exit is a failure, and writes also need OK=1`() {
        assertTrue(SirmReply.parse(0, "NEW_SHA=abc\nOK=1\n").ok)
        assertFalse(SirmReply.parse(0, "OK=1\nERROR=late\n").ok)
        assertFalse(SirmReply.parse(1, "OK=1\n").succeeded)
        assertEquals("one; two", SirmReply.parse(1, "ERROR=one\nERROR=two\n").error)
    }

    @Test
    fun `raw file bytes after SHA= do not leak in as keys`() {
        // `read` prints SHA= and then the file; a JSON line never starts with an upper-case key and `=`.
        val reply = SirmReply.parse(0, "SHA=abc\n{\"TITLE=X\":1,\"packages\":[]}\n")
        assertEquals("abc", reply["SHA"])
        assertFalse(reply.has("{\"TITLE"))
        assertNull(reply["TITLE"])
    }
}
