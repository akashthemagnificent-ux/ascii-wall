package com.ash.asciiwall

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/** JVM tests for the private import copy: all bytes, and the 64 MB limit. */
class ImportStoreTest {

    @Test
    fun copyLimitedCopiesAllBytes() {
        val data = ByteArray(100_000) { (it % 251).toByte() }
        val out = ByteArrayOutputStream()
        val n = ImportStore.copyLimited(ByteArrayInputStream(data), out, Limits.MAX_FILE_BYTES)
        assertEquals(data.size.toLong(), n)
        assertTrue("the copied bytes differ", data.contentEquals(out.toByteArray()))
        println("ImportStore copy: $n bytes")
    }

    @Test
    fun copyLimitedAcceptsExactlyTheLimit() {
        val data = ByteArray(4096) { 7 }
        val out = ByteArrayOutputStream()
        assertEquals(4096L, ImportStore.copyLimited(ByteArrayInputStream(data), out, 4096L))
        assertEquals(4096, out.size())
        println("ImportStore copy at the limit: ${out.size()} bytes")
    }

    @Test
    fun copyLimitedRefusesOneByteOverTheLimit() {
        val data = ByteArray(4097) { 7 }
        val out = ByteArrayOutputStream()
        try {
            ImportStore.copyLimited(ByteArrayInputStream(data), out, 4096L)
            fail("the copy went over the limit")
        } catch (t: ImportStore.TooBig) {
            assertTrue("the reported size is too small: ${t.bytes}", t.bytes > 4096L)
            println("ImportStore refused ${t.bytes} bytes over a 4096 byte limit")
        }
    }

    @Test
    fun extensionFollowsTheMimeType() {
        assertEquals("png", ImportStore.extensionFor("image/png"))
        assertEquals("gif", ImportStore.extensionFor("image/gif"))
        assertEquals("jpg", ImportStore.extensionFor("image/jpeg"))
        assertEquals("img", ImportStore.extensionFor(null))
        println("ImportStore extensions ok: png, gif, jpg, img")
    }
}
