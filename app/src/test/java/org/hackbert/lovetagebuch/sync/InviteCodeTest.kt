package org.hackbert.lovetagebuch.sync

import org.hackbert.lovetagebuch.remote.FirebaseRemote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InviteCodeTest {
    @Test
    fun codesSindGueltigUndVerschieden() {
        val codes = List(500) { CoupleRepository.newCode() }
        assertEquals(500, codes.toSet().size)
        assertTrue(codes.all { FirebaseRemote.CODE.matches(it) })
    }

    @Test
    fun codeWirdInJederFormGefunden() {
        val code = CoupleRepository.newCode()
        val link = CoupleRepository.linkFor(code)
        listOf(code, " $code\n", link, "Komm in unser Tagebuch 💕\n$link", "meintagebuch://invite?code=$code", code.uppercase())
            .forEach { assertEquals(it, code, CoupleRepository.findCode(it)) }
        listOf("", "hallo", code.dropLast(1), code + "x", "https://app.hackbert.org/invite")
            .forEach { assertNull(it, CoupleRepository.findCode(it)) }
    }
}
