package io.github.ninock.pocketlauncher.system

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.MainThread
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import io.github.ninock.pocketlauncher.core.apps.AuthRoute
import io.github.ninock.pocketlauncher.core.apps.LockAction
import io.github.ninock.pocketlauncher.core.apps.authRoute

/** How a request for the person's fingerprint or screen lock ([DeviceAuth.authenticate]) ended. */
enum class AuthOutcome {
    /** It's them. */
    SUCCEEDED,

    /** They backed out, or the prompt went away (another app came up, the screen went off): nothing to say. */
    CANCELLED,

    /** The phone has no screen lock, so there is nothing to check against. */
    NO_SCREEN_LOCK,

    /** The system couldn't check (too many attempts, a sensor error): worth telling them. */
    FAILED,
}

/**
 * Asks for the person's fingerprint, face or screen lock (PIN, pattern or password), whichever they choose, through the
 * system's own prompt (L15: locked hidden apps). The platform's [BiometricPrompt], not androidx.biometric, which needs a
 * FragmentActivity the launcher doesn't have.
 *
 * Android 11 on, one prompt allows a fingerprint or face (any strength: this guards a list, not a key) or the screen
 * lock. Android 10 takes the screen lock in the same prompt only when a fingerprint or face is set up; without one, its
 * prompt can't show the screen lock, so the system's own "confirm your screen lock" screen is used instead, as
 * androidx.biometric does.
 */
class DeviceAuth internal constructor(
    private val context: Context,
    private val credential: ManagedActivityResultLauncher<Intent, ActivityResult>,
) {
    private val keyguard = context.getSystemService(KeyguardManager::class.java)
    private var signal: CancellationSignal? = null
    private var pendingCredential: ((AuthOutcome) -> Unit)? = null

    /** Whether the phone has a screen lock (PIN, pattern or password), the one thing every check falls back on. */
    val deviceSecure: Boolean get() = keyguard.isDeviceSecure

    /** Asks with [title] on the prompt; [onResult] is called once, on the main thread. */
    @MainThread
    fun authenticate(title: String, onResult: (AuthOutcome) -> Unit) {
        cancel()
        if (!deviceSecure) return onResult(AuthOutcome.NO_SCREEN_LOCK)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R && !hasBiometric()) return confirmScreenLock(title, onResult)
        val builder = BiometricPrompt.Builder(context).setTitle(title).setConfirmationRequired(false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
        } else {
            @Suppress("DEPRECATION")
            builder.setDeviceCredentialAllowed(true)
        }
        val cancel = CancellationSignal().also { signal = it }
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                if (signal === cancel) signal = null
                onResult(AuthOutcome.SUCCEEDED)
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                if (signal === cancel) signal = null
                onResult(outcomeOf(errorCode))
            }
        }
        builder.build().authenticate(cancel, context.mainExecutor, callback)
    }

    /** Takes down a prompt still showing (the screen asking for it went away); its caller hears [AuthOutcome.CANCELLED]. */
    @MainThread
    fun cancel() {
        signal?.cancel()
        signal = null
    }

    /** The result of the system's "confirm your screen lock" screen (Android 10 without a fingerprint or face). */
    internal fun onCredentialResult(result: ActivityResult) {
        val onResult = pendingCredential ?: return
        pendingCredential = null
        onResult(if (result.resultCode == Activity.RESULT_OK) AuthOutcome.SUCCEEDED else AuthOutcome.CANCELLED)
    }

    @Suppress("DEPRECATION")
    private fun hasBiometric(): Boolean =
        context.getSystemService(BiometricManager::class.java).canAuthenticate() == BiometricManager.BIOMETRIC_SUCCESS

    private fun confirmScreenLock(title: String, onResult: (AuthOutcome) -> Unit) {
        @Suppress("DEPRECATION")
        val intent = keyguard.createConfirmDeviceCredentialIntent(title, null) ?: return onResult(AuthOutcome.NO_SCREEN_LOCK)
        pendingCredential = onResult
        credential.launch(intent)
    }

    private fun outcomeOf(errorCode: Int): AuthOutcome = when (errorCode) {
        BiometricPrompt.BIOMETRIC_ERROR_NO_DEVICE_CREDENTIAL -> AuthOutcome.NO_SCREEN_LOCK
        BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED,
        BiometricPrompt.BIOMETRIC_ERROR_CANCELED,
        BiometricPrompt.BIOMETRIC_ERROR_TIMEOUT,
        -> AuthOutcome.CANCELLED
        else -> AuthOutcome.FAILED
    }
}

/** A [DeviceAuth] for this screen; a prompt still up when the screen leaves is taken down. */
@Composable
fun rememberDeviceAuth(): DeviceAuth {
    val context = LocalContext.current
    val holder = remember { arrayOfNulls<DeviceAuth>(1) }
    val credential = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        holder[0]?.onCredentialResult(result)
    }
    val auth = remember(context, credential) { DeviceAuth(context, credential).also { holder[0] = it } }
    DisposableEffect(auth) { onDispose { auth.cancel() } }
    return auth
}

/**
 * L15: runs [onPassed] once [action] on locked hidden apps may go ahead ([authRoute]): after the system's prompt titled
 * [title], or straight away (turning the lock off on a phone with no screen lock). Otherwise [onNoScreenLock] when the
 * phone has no screen lock to check against, or [onFailed] when the system couldn't check; backing out does nothing.
 */
@MainThread
fun DeviceAuth.guard(action: LockAction, title: String, onNoScreenLock: () -> Unit, onFailed: () -> Unit, onPassed: () -> Unit) {
    when (authRoute(action, deviceSecure)) {
        AuthRoute.DIRECT -> onPassed()
        AuthRoute.NEEDS_SCREEN_LOCK -> onNoScreenLock()
        AuthRoute.AUTHENTICATE -> authenticate(title) { outcome ->
            when (outcome) {
                AuthOutcome.SUCCEEDED -> onPassed()
                // The screen lock went while the prompt was up: as if there had been none from the start.
                AuthOutcome.NO_SCREEN_LOCK -> if (authRoute(action, deviceSecure = false) == AuthRoute.DIRECT) onPassed() else onNoScreenLock()
                AuthOutcome.FAILED -> onFailed()
                AuthOutcome.CANCELLED -> Unit
            }
        }
    }
}
