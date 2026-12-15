package com.dumbbo.data

import com.dumbbo.domain.AppCatalog
import com.dumbbo.domain.LauncherChoices
import com.dumbbo.domain.SmsApps
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

/** Runs every [AppSource] query once and derives the SMS set and launcher choices from them. */
fun AppSource.loadCatalog(ownPackage: String?): AppCatalog {
    val essentials = essentials()
    return AppCatalog(
        all = launchable().filter { it.packageName != ownPackage },
        essentials = essentials,
        sms = SmsApps.classify(defaultSmsPackage(), essentials),
        camera = cameraPackages(),
        launchers = LauncherChoices.from(launchers(), ownPackage),
    )
}

/**
 * Process-wide cache of the [AppCatalog]. Loads on [dispatcher] (never the main thread) and only
 * reloads when stale: after [invalidate] (package added/removed/changed) or when the cheap
 * [AppSource.roleSignature] differs. Null until the first load finishes.
 */
class AppCatalogStore(
    private val source: AppSource,
    private val scope: CoroutineScope,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val ownPackage: String? = null,
) {
    private val _catalog = MutableStateFlow<AppCatalog?>(null)
    val catalog: StateFlow<AppCatalog?> = _catalog.asStateFlow()

    private val dirty = AtomicBoolean(true)
    private var signature: String? = null
    private val mutex = Mutex()

    /** Marks the catalog stale; the next [refreshIfStale] reloads it. */
    fun invalidate() = dirty.set(true)

    /** Reloads in the background if stale; cheap otherwise. Safe to call on every resume. */
    fun refreshIfStale(): Job = scope.launch { refreshNow() }

    private suspend fun refreshNow() = mutex.withLock {
        val next = withContext(dispatcher) {
            try {
                val sig = source.roleSignature()
                val wasDirty = dirty.getAndSet(false)
                if (!wasDirty && sig == signature && _catalog.value != null) {
                    null
                } else {
                    source.loadCatalog(ownPackage).also { signature = sig }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The package manager failed (e.g. system server restarting): keep what we have, retry next time.
                dirty.set(true)
                null
            }
        }
        if (next != null) _catalog.value = next
    }
}
