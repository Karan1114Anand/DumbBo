package com.dumbbo.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class AppSearchTest {
    private fun app(label: String, pkg: String = "p.$label") = AppEntry(pkg, label, "$pkg.Main")

    @Test fun emptyQuery_returnsAll() {
        val apps = listOf(app("B"), app("A"))
        assertEquals(apps, AppSearch.filter(apps, ""))
    }

    @Test fun blankQuery_returnsAll() {
        val apps = listOf(app("B"), app("A"))
        assertEquals(apps, AppSearch.filter(apps, "   "))
    }

    @Test fun caseInsensitive() {
        val apps = listOf(app("Camera"), app("Clock"))
        assertEquals(listOf(apps[0]), AppSearch.filter(apps, "CAM"))
    }

    @Test fun diacriticsFolded_cafeMatchesCafé() {
        val apps = listOf(app("Café"), app("Other"))
        assertEquals(listOf(apps[0]), AppSearch.filter(apps, "cafe"))
        assertEquals(listOf(apps[0]), AppSearch.filter(apps, "CAFÉ"))
    }

    @Test fun regexCharsAreLiteral_parenAndStar() {
        val apps = listOf(app("Foo (beta)"), app("Foo"), app("a*b"))
        assertEquals(listOf(apps[0]), AppSearch.filter(apps, "("))
        assertEquals(listOf(apps[2]), AppSearch.filter(apps, "*"))
        assertEquals(emptyList<AppEntry>(), AppSearch.filter(apps, "["))
        assertEquals(emptyList<AppEntry>(), AppSearch.filter(apps, "\\"))
    }

    @Test fun duplicateLabels_bothKeptStableOrder() {
        val a1 = app("Notes", "p.one")
        val x = app("Zed")
        val a2 = app("Notes", "p.two")
        assertEquals(listOf(a1, a2), AppSearch.filter(listOf(a1, x, a2), "notes"))
    }

    @Test fun noMatch_empty() {
        assertEquals(emptyList<AppEntry>(), AppSearch.filter(listOf(app("A")), "zzz"))
    }
}
