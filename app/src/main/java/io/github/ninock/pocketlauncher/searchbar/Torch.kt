package io.github.ninock.pocketlauncher.searchbar

import android.content.Context
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The search bar's flashlight (batch I): the camera's torch through [CameraManager.setTorchMode], which needs no camera
 * permission. [available] says whether the phone has a flash at all (null until [check]ed, once, off the main thread);
 * [on] follows the torch, including changes made elsewhere (the quick settings tile), while someone [follow]s it: the
 * bar's button, while home's window is started. Every camera-service call runs on the IO dispatcher.
 *
 * The [CameraManager] itself is fetched only when it is first needed, on IO ([camera]): once the Flashlight item is
 * turned on ([check]), never for a phone that doesn't use it. Making it can start a thread and register with the camera
 * service, which home's start on the main thread must never wait for.
 */
class Torch(context: Context, private val scope: CoroutineScope) {
    private val app = context.applicationContext

    /** Read on the IO dispatcher only (see the class comment). */
    private val manager: CameraManager? by lazy { app.getSystemService(CameraManager::class.java) }

    private suspend fun camera(): CameraManager? = withContext(Dispatchers.IO) { manager }

    private val _available = MutableStateFlow<Boolean?>(null)
    val available: StateFlow<Boolean?> = _available.asStateFlow()

    private val _on = MutableStateFlow(false)
    val on: StateFlow<Boolean> = _on.asStateFlow()

    /** The camera with the flash: the back one when it has one. */
    @Volatile
    private var cameraId: String? = null

    private val callback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(id: String, enabled: Boolean) {
            if (id == cameraId) _on.value = enabled
        }

        override fun onTorchModeUnavailable(id: String) {
            if (id == cameraId) _on.value = false
        }
    }

    private var checked = false

    /** Looks for the flash once, off the main thread: only when the flashlight is turned on for the bar. */
    fun check() {
        if (checked) return
        checked = true
        scope.launch(Dispatchers.IO) {
            cameraId = flashCamera(manager)
            _available.value = cameraId != null
        }
    }

    /** Follows the torch's state until cancelled. */
    suspend fun follow() {
        val manager = camera() ?: return
        val registered = withContext(Dispatchers.IO) {
            try {
                manager.registerTorchCallback(Dispatchers.Default.asExecutor(), callback)
                true
            } catch (e: RuntimeException) {
                Log.w(TAG, "The torch can't be followed", e)
                false
            }
        }
        if (!registered) return
        try {
            awaitCancellation()
        } finally {
            withContext(NonCancellable + Dispatchers.IO) { manager.unregisterTorchCallback(callback) }
        }
    }

    /** Turns the torch on when it is off and off when it is on; [onFailed] (on the main thread) when it can't. */
    fun toggle(onFailed: () -> Unit) {
        scope.launch {
            val manager = camera() ?: return@launch onFailed()
            val id = cameraId
            val target = !_on.value
            val done = id != null && withContext(Dispatchers.IO) {
                try {
                    manager.setTorchMode(id, target)
                    true
                } catch (e: CameraAccessException) {
                    // The camera is in use, or the torch is off limits right now.
                    Log.w(TAG, "The torch couldn't be switched", e)
                    false
                } catch (e: IllegalArgumentException) {
                    Log.w(TAG, "The torch couldn't be switched", e)
                    false
                }
            }
            if (done) _on.value = target else onFailed()
        }
    }

    companion object {
        private const val TAG = "Torch"

        /** Whether the phone has a flash (camera-service calls: IO only). */
        fun hasFlash(context: Context): Boolean = flashCamera(context.getSystemService(CameraManager::class.java)) != null

        /** The camera with the flash, the back one when it has one; null without a flash (camera-service calls). */
        private fun flashCamera(manager: CameraManager?): String? {
            manager ?: return null
            return try {
                val withFlash = manager.cameraIdList.filter { id ->
                    manager.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                }
                withFlash.firstOrNull { id ->
                    manager.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
                } ?: withFlash.firstOrNull()
            } catch (e: CameraAccessException) {
                Log.w(TAG, "The cameras couldn't be listed", e)
                null
            } catch (e: RuntimeException) {
                Log.w(TAG, "The cameras couldn't be listed", e)
                null
            }
        }
    }
}
