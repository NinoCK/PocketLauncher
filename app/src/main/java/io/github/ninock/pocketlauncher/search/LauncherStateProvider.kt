package io.github.ninock.pocketlauncher.search

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import io.github.ninock.pocketlauncher.PocketLauncherApp
import io.github.ninock.pocketlauncher.core.apps.hiddenKeys
import io.github.ninock.pocketlauncher.core.sharing.LauncherStateContract
import kotlinx.coroutines.runBlocking
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * L5: the launcher-state provider (`docs/contracts/pocketsearch-launcher-state.md`), read-only and answering only
 * PocketSearch: its package, which the system checks against the calling uid, signed with PocketSearch's release key
 * ([LauncherStateContract.READER_CERT_SHA256]) or the launcher's own (debug builds of both). Any other caller gets a
 * SecurityException. While nothing is shared ([LauncherStateSharing.isSharing]) every path answers no rows.
 *
 * Calls come on binder threads, so they block on the settings and the shortcut queries.
 */
class LauncherStateProvider : ContentProvider() {
    /** Opens once `Application.onCreate` has made the graph: a provider is published, and may be called, before. */
    private val started = CountDownLatch(1)

    override fun onCreate(): Boolean {
        // Providers are created on the main thread while the process starts; this runs right after the application's onCreate.
        Handler(Looper.getMainLooper()).post { started.countDown() }
        return true
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? {
        checkCaller()
        val path = uri.pathSegments.singleOrNull()
        val columns = when (path) {
            LauncherStateContract.PATH_HIDDEN -> LauncherStateContract.HIDDEN_COLUMNS
            LauncherStateContract.PATH_LABELS -> LauncherStateContract.LABEL_COLUMNS
            LauncherStateContract.PATH_SHORTCUTS -> LauncherStateContract.SHORTCUT_COLUMNS
            else -> return null
        }
        val cursor = MatrixCursor(columns.toTypedArray())
        val sharing = sharing() ?: return cursor
        runBlocking {
            if (!sharing.isSharing()) return@runBlocking
            val hidden = sharing.hidden()
            when (path) {
                LauncherStateContract.PATH_HIDDEN -> hiddenKeys(hidden).forEach { key ->
                    cursor.addRow(arrayOf<Any>(key.packageName, key.activityName, key.userSerial))
                }
                LauncherStateContract.PATH_LABELS -> sharing.labels(hidden).forEach { (key, label) ->
                    cursor.addRow(arrayOf<Any>(key.packageName, key.activityName, key.userSerial, label))
                }
                LauncherStateContract.PATH_SHORTCUTS -> sharing.shortcuts(hidden).forEach { shortcut ->
                    cursor.addRow(
                        arrayOf<Any?>(
                            shortcut.packageName,
                            shortcut.id,
                            shortcut.userSerial,
                            shortcut.activityName,
                            shortcut.shortLabel,
                            shortcut.longLabel,
                            if (shortcut.enabled) 1 else 0,
                        ),
                    )
                }
            }
        }
        return cursor
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        checkCaller()
        val sharing = sharing()
        return when (method) {
            LauncherStateContract.METHOD_INFO -> Bundle().apply {
                putInt(LauncherStateContract.KEY_CONTRACT_VERSION, LauncherStateContract.VERSION)
                putBoolean(LauncherStateContract.KEY_SHARING, sharing != null && runBlocking { sharing.isSharing() })
            }
            LauncherStateContract.METHOD_SHORTCUT_INTENT -> Bundle().apply {
                putInt(LauncherStateContract.KEY_CONTRACT_VERSION, LauncherStateContract.VERSION)
                val packageName = extras?.getString(LauncherStateContract.KEY_PACKAGE)
                val userSerial = extras?.getLong(LauncherStateContract.KEY_USER_SERIAL, -1L) ?: -1L
                if (sharing != null && arg != null && packageName != null && userSerial >= 0) {
                    runBlocking { sharing.shortcutIntent(packageName, arg, userSerial) }
                        ?.let { putParcelable(LauncherStateContract.KEY_INTENT, it) }
                }
            }
            else -> null
        }
    }

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException("Read-only")

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException("Read-only")

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException("Read-only")

    /** Refuses every caller but PocketSearch (see the class). */
    private fun checkCaller() {
        val context = context ?: throw SecurityException("Not ready")
        val caller = callingPackage
        val allowed = caller != null &&
            caller in LauncherStateContract.READER_PACKAGES &&
            isReaderSigned(context.packageManager, caller, context.packageName)
        if (!allowed) throw SecurityException("Only PocketSearch may read the launcher's state")
    }

    private fun isReaderSigned(pm: PackageManager, caller: String, own: String): Boolean = try {
        pm.hasSigningCertificate(caller, READER_CERT, PackageManager.CERT_INPUT_SHA256) ||
            pm.checkSignatures(own, caller) == PackageManager.SIGNATURE_MATCH
    } catch (_: RuntimeException) {
        false
    }

    /** The launcher's sharing, once the graph is made, its change notices started; null if starting takes too long. */
    private fun sharing(): LauncherStateSharing? {
        if (!started.await(STARTUP_WAIT_MS, TimeUnit.MILLISECONDS)) return null
        val app = context?.applicationContext as? PocketLauncherApp ?: return null
        return app.graph.launcherState.also { it.notifyChanges() }
    }

    private companion object {
        const val STARTUP_WAIT_MS = 5_000L

        val READER_CERT: ByteArray = LauncherStateContract.READER_CERT_SHA256.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    }
}
