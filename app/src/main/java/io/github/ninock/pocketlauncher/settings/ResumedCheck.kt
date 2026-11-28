package io.github.ninock.pocketlauncher.settings

import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.ninock.pocketlauncher.AppGraph
import io.github.ninock.pocketlauncher.PocketLauncherApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/*
 * The settings catalogue's seam for things that can change while settings is in the background: a permission, an
 * installed app, an accessibility service. Rows re-check them on every resume, off the main thread, without the view
 * model knowing about them:
 * - in a composable part of a row (`NavRow.state`, `InfoRow.value`, `ChoiceRow.options`, a `CustomRow`'s cells), call
 *   [rememberResumedCheck];
 * - for a row's `available` (not composable), declare a [ResumedCheck] next to the row, register it in
 *   `SettingsCatalog.resumedChecks`, and read [ResumedCheck.value]. It is snapshot state, so the root list, the
 *   section screens and the search follow it live;
 * - for one check several composable parts share, that matters only where they show (and may be costly, such as a
 *   call into another app), declare a [ResumedCheck] and read it with [ResumedCheck.watch] in each part, without
 *   registering it: it is refreshed on the resumes while one of them is composed, once per resume.
 */

/**
 * A value worked out by [check] (on IO, with the app graph) when the screen first shows and on every resume after
 * that; [initial] until the first check is done. A failing check keeps the last value.
 */
@Composable
fun <T> rememberResumedCheck(initial: T, check: suspend (AppGraph) -> T): T {
    val graph = (LocalContext.current.applicationContext as PocketLauncherApp).graph
    val scope = rememberCoroutineScope()
    val latest by rememberUpdatedState(check)
    var value by remember { mutableStateOf(initial) }
    LifecycleResumeEffect(graph) {
        val job = scope.launch { runCheck(graph, latest)?.let { value = it.value } }
        onPauseOrDispose { job.cancel() }
    }
    return value
}

/**
 * A value re-checked on every resume of the settings screen, for a row's `available`. [value] is snapshot state:
 * whatever reads it in composition (or a `derivedStateOf`) follows it. Register it in `SettingsCatalog.resumedChecks`
 * so the screen refreshes it.
 */
class ResumedCheck<T>(initial: T, private val check: suspend (AppGraph) -> T) {
    var value: T by mutableStateOf(initial)
        private set

    /** One refresh at a time for the parts that [watch] this check. */
    private val gate = RefreshGate()

    /** Runs the check on IO and publishes the result on the caller's thread. */
    suspend fun refresh(graph: AppGraph) {
        runCheck(graph, check)?.let { value = it.value }
    }

    /**
     * Refreshes unless a refresh is running already: the parts of a screen that [watch] this check all see the same
     * resume, and one check serves them all. A part that finds one running waits for it; if the part that started it
     * is cancelled (it left the screen) before it finished, the next waiting part runs it instead, so a resume never
     * goes unchecked.
     */
    suspend fun refreshOnce(graph: AppGraph) {
        gate.runOnce { refresh(graph) }
    }

    /**
     * [value], refreshed when this part of a screen first shows and on every resume while it is composed (once per
     * resume however many parts watch it). Unlike a check in `SettingsCatalog.resumedChecks`, it isn't refreshed on
     * the resumes of screens that don't show it.
     */
    @Composable
    fun watch(): T {
        val graph = (LocalContext.current.applicationContext as PocketLauncherApp).graph
        val scope = rememberCoroutineScope()
        LifecycleResumeEffect(this, graph) {
            val job = scope.launch { refreshOnce(graph) }
            onPauseOrDispose { job.cancel() }
        }
        return value
    }
}

/**
 * Runs a block once for everyone who asks while it runs: the first caller runs it, later callers wait for it and
 * return when it has finished. If the caller running it is cancelled before it finishes, a waiting caller runs it in
 * its place. Callers are on one thread (the main thread), as [ResumedCheck.watch]'s are.
 */
internal class RefreshGate {
    /** The run in progress: completes with true once it finished, false when its caller was cancelled first. */
    private var running: CompletableDeferred<Boolean>? = null

    suspend fun runOnce(block: suspend () -> Unit) {
        while (true) {
            val current = running
            if (current == null) {
                val run = CompletableDeferred<Boolean>()
                running = run
                var finished = false
                try {
                    block()
                    finished = true
                } finally {
                    running = null
                    run.complete(finished)
                }
                return
            }
            // Someone else's run: done when it finishes; if its caller was cancelled, try again (this caller runs it).
            if (current.await()) return
        }
    }
}

/** Refreshes every check in [checks] whenever the screen resumes. Called once, at the root of the settings screen. */
@Composable
internal fun RefreshOnResume(checks: List<ResumedCheck<*>>) {
    val graph = (LocalContext.current.applicationContext as PocketLauncherApp).graph
    val scope: CoroutineScope = rememberCoroutineScope()
    LifecycleResumeEffect(checks, graph) {
        val job = scope.launch { checks.forEach { it.refresh(graph) } }
        onPauseOrDispose { job.cancel() }
    }
}

/** A boxed result, so a check may return null as a real value; null when the check failed. */
private class Checked<T>(val value: T)

private suspend fun <T> runCheck(graph: AppGraph, check: suspend (AppGraph) -> T): Checked<T>? = try {
    Checked(withContext(Dispatchers.IO) { check(graph) })
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Log.w("Settings", "A resumed check failed; keeping the last value", e)
    null
}
