package com.supernova.launcher.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LocalBangTest {
    @Test
    fun disabledBangsLeaveTheQueryAlone() {
        assertNull(LocalBang.parse("!apps pizza", enabled = false))
    }

    @Test
    fun knownBangStripsThePrefixAndKeepsTheRest() {
        val parsed = LocalBang.parse("!apps pizza", enabled = true)!!
        assertEquals(LocalBang.APPS, parsed.bang)
        assertEquals("pizza", parsed.query)
    }

    @Test
    fun shortAliasesResolveToTheSameScopes() {
        assertEquals(LocalBang.APPS, LocalBang.parse("!a pizza", true)!!.bang)
        assertEquals(LocalBang.FOLDERS, LocalBang.parse("!fol Custo", true)!!.bang)
        assertEquals(LocalBang.CONTACTS, LocalBang.parse("!c Alice", true)!!.bang)
        assertEquals(LocalBang.SHORTCUTS, LocalBang.parse("!s chat", true)!!.bang)
        assertEquals(LocalBang.CARDS, LocalBang.parse("!card weather", true)!!.bang)
        assertEquals(LocalBang.CALC, LocalBang.parse("!calculator 2+2", true)!!.bang)
        assertEquals(LocalBang.SETTINGS, LocalBang.parse("!settings", true)!!.bang)
        assertEquals(LocalBang.SCENES, LocalBang.parse("!scenes", true)!!.bang)
    }

    @Test
    fun unknownBangIsOrdinaryText() {
        assertNull(LocalBang.parse("!web pizza", enabled = true))
        assertNull(LocalBang.parse("! apps", enabled = true))
    }
}
