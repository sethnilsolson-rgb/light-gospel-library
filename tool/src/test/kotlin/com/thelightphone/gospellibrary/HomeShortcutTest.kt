package com.thelightphone.gospellibrary

import com.thelightphone.gospellibrary.model.HomeShortcut
import com.thelightphone.gospellibrary.model.HomeShortcutKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeShortcutTest {

    @Test
    fun `round-trip serialization preserves all shortcut kinds`() {
        val cases = listOf(
            HomeShortcut(HomeShortcutKind.VOLUME, "bofm", "Book of Mormon", null),
            HomeShortcut(HomeShortcutKind.BOOK, "bofm/alma", "Alma", "Book of Mormon"),
            HomeShortcut(HomeShortcutKind.CONFERENCE, "all", "General Conference", null),
            HomeShortcut(HomeShortcutKind.HANDBOOK, "all", "General Handbook", null),
            HomeShortcut(HomeShortcutKind.HYMN_BOOK, "home-and-church", "Hymns — Home & Church", null),
            HomeShortcut(HomeShortcutKind.CONTENT, "conf/2026-10/nelson", "Think Celestial!", "Russell M. Nelson"),
            HomeShortcut(HomeShortcutKind.CONTENT, "handbook/38", "Church Policies", "Handbook · Chapter 38"),
            HomeShortcut(HomeShortcutKind.CONTENT, "hymn/home-and-church/1001", "#1001 Come, Thou Fount", "Home & Church"),
        )

        cases.forEach { original ->
            val serialized = original.serialize()
            val restored = HomeShortcut.deserialize(serialized, HomeShortcut.DEFAULT_PRIMARY)
            assertEquals(original, restored)
            assertFalse(restored.isEmpty)
        }
    }

    @Test
    fun `empty shortcut serializes and deserializes as hidden`() {
        val serialized = HomeShortcut.EMPTY.serialize()
        val restored = HomeShortcut.deserialize(serialized, HomeShortcut.DEFAULT_PRIMARY)
        assertEquals(HomeShortcut.EMPTY, restored)
        assertTrue(restored.isEmpty)
    }

    @Test
    fun `corrupt or blank input returns fallback shortcut`() {
        assertEquals(
            HomeShortcut.DEFAULT_PRIMARY,
            HomeShortcut.deserialize(null, HomeShortcut.DEFAULT_PRIMARY),
        )
        assertEquals(
            HomeShortcut.DEFAULT_SECONDARY,
            HomeShortcut.deserialize("", HomeShortcut.DEFAULT_SECONDARY),
        )
        assertEquals(
            HomeShortcut.DEFAULT_PRIMARY,
            HomeShortcut.deserialize("UNKNOWN_KIND\tid\ttitle\t", HomeShortcut.DEFAULT_PRIMARY),
        )
        assertEquals(
            HomeShortcut.DEFAULT_SECONDARY,
            HomeShortcut.deserialize("VOLUME\t\t\t", HomeShortcut.DEFAULT_SECONDARY),
        )
    }

    @Test
    fun `tabs and newlines in fields are sanitized during serialization`() {
        val messy = HomeShortcut(
            kind = HomeShortcutKind.CONTENT,
            targetId = "scripture/ot/ps/23",
            title = "Psalms\t23\n",
            subtitle = "Old\rTestament",
        )
        val restored = HomeShortcut.deserialize(messy.serialize(), HomeShortcut.DEFAULT_PRIMARY)
        assertEquals(HomeShortcutKind.CONTENT, restored.kind)
        assertEquals("scripture/ot/ps/23", restored.targetId)
        assertEquals("Psalms 23", restored.title)
        assertEquals("Old Testament", restored.subtitle)
    }

    @Test
    fun `defaults are non-empty and properly configured`() {
        assertFalse(HomeShortcut.DEFAULT_PRIMARY.isEmpty)
        assertEquals(HomeShortcutKind.VOLUME, HomeShortcut.DEFAULT_PRIMARY.kind)
        assertEquals("bofm", HomeShortcut.DEFAULT_PRIMARY.targetId)
        assertNull(HomeShortcut.DEFAULT_PRIMARY.subtitle)

        assertFalse(HomeShortcut.DEFAULT_SECONDARY.isEmpty)
        assertEquals(HomeShortcutKind.HANDBOOK, HomeShortcut.DEFAULT_SECONDARY.kind)
        assertEquals("all", HomeShortcut.DEFAULT_SECONDARY.targetId)
    }
}
