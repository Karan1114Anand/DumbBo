package com.dumbbo.data

import com.dumbbo.domain.AppEntry
import com.dumbbo.testing.FakeAppSource
import com.dumbbo.testing.catalogStore
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AppCatalogStoreTest {
    private val d = StandardTestDispatcher()
    private val src = FakeAppSource(apps = listOf(AppEntry("com.a", "A", "com.a.Main")))
    private val store = catalogStore(src, d)

    private fun settle() = d.scheduler.advanceUntilIdle()

    @Test fun loadsOnInjectedDispatcher_notOnTheCaller() {
        store.refreshIfStale()
        assertNull(store.catalog.value)
        assertEquals(0, src.launchableCalls)
        settle()
        assertNotNull(store.catalog.value)
        assertEquals(1, src.launchableCalls)
    }

    @Test fun refreshIfStale_skipsWhenNothingChanged() {
        store.refreshIfStale(); settle()
        store.refreshIfStale(); settle()
        store.refreshIfStale(); settle()
        assertEquals(1, src.launchableCalls)
        assertEquals(1, src.launchersCalls)
    }

    @Test fun invalidate_packageChange_forcesReload() {
        store.refreshIfStale(); settle()
        src.apps = src.apps + AppEntry("com.b", "B", "com.b.Main")
        store.invalidate()
        store.refreshIfStale(); settle()
        assertEquals(2, src.launchableCalls)
        assertEquals(listOf("com.a", "com.b"), store.catalog.value!!.all.map { it.packageName })
    }

    @Test fun roleSignatureChange_forcesReload() {
        store.refreshIfStale(); settle()
        src.signature = "sig-1"
        store.refreshIfStale(); settle()
        assertEquals(2, src.launchableCalls)
    }

    @Test fun loadFailure_keepsPreviousCatalog_andRetriesNextTime() {
        store.refreshIfStale(); settle()
        val first = store.catalog.value
        store.invalidate()
        src.failNextLoad = true
        store.refreshIfStale(); settle()
        assertEquals(first, store.catalog.value)
        store.refreshIfStale(); settle()
        assertEquals(3, src.launchableCalls)
    }
}
