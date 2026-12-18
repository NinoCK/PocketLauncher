package io.github.ninock.pocketlauncher.actions

import android.app.Activity
import android.app.ActivityOptions
import android.app.PendingIntent
import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.ContactsContract
import android.util.Log
import android.view.View
import androidx.compose.ui.unit.IntRect
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.feed.GoogleDiscoverScreen
import io.github.ninock.pocketlauncher.home.HomeState
import io.github.ninock.pocketlauncher.home.HomeViewModel
import io.github.ninock.pocketlauncher.news.PocketNews
import io.github.ninock.pocketlauncher.panel.CalendarSource
import io.github.ninock.pocketlauncher.search.PocketSearch
import io.github.ninock.pocketlauncher.searchbar.VoiceSearchHost
import io.github.ninock.pocketlauncher.settings.SettingsActivity
import io.github.ninock.pocketlauncher.system.PocketNotificationListener
import io.github.ninock.pocketlauncher.system.SystemActions

/**
 * The [ActionRunner] of the home window. [view] is the root Compose view, so bounds from `boundsInRoot` are relative
 * to it, which is what the scale-up animation expects; adding its screen position gives the launch source bounds.
 */
class HomeActionRunner(
    private val context: Context,
    private val view: View,
    private val state: HomeState,
    private val vm: HomeViewModel,
) : ActionRunner {
    override fun run(action: Action): Boolean = when (action) {
        Action.OpenDrawer -> {
            state.openDrawer()
            true
        }
        is Action.OpenSearch -> openSearch(action.text)
        Action.OpenPanel -> {
            state.openPanel()
            true
        }
        Action.OpenNotifications -> vm.openNotifications()
        Action.LockScreen -> vm.lockScreen()
        is Action.SearchWeb -> searchWeb(action.query)
        Action.OpenAccessibilitySettings -> start(SystemActions.accessibilitySettingsIntent())
        is Action.LaunchApp -> if (askedAboutFocus(action.key, action)) {
            true
        } else {
            val (sourceBounds, options) = launchAnimation(action.bounds)
            vm.launch(action.key, sourceBounds, options)
        }
        is Action.LaunchShortcut -> if (vm.focus.pausedAppOf(action.packageName, action.userSerial)?.let { askedAboutFocus(it, action) } == true) {
            true
        } else {
            val (sourceBounds, options) = launchAnimation(action.bounds)
            vm.launchShortcut(action.packageName, action.shortcutId, action.userSerial, sourceBounds, options)
        }
        is Action.OpenSettings -> openSettings(action.section)
        Action.OpenWallpaperPicker -> openWallpaperPicker()
        is Action.GoToPage -> {
            state.goToPage(action.index, animate = true)
            true
        }
        is Action.OpenAppInfo -> {
            val (sourceBounds, options) = launchAnimation(action.bounds)
            vm.openAppInfo(action.key, sourceBounds, options)
        }
        is Action.Uninstall -> uninstall(action)
        Action.OpenWidgetPicker -> {
            state.openWidgetPicker()
            true
        }
        is Action.OpenArticle -> start(PocketNews.articleIntent(action.packageName, action.articleId, action.link))
        is Action.OpenLink -> SystemActions.browserIntent(context, action.url)?.let(::start) ?: false
        Action.OpenGoogleDiscover -> (context as? Activity)?.let(GoogleDiscoverScreen::open) ?: false
        is Action.Share -> share(action)
        is Action.OpenCalendarEvent -> start(CalendarSource.eventIntent(action.event))
        is Action.OpenCalendar -> start(CalendarSource.calendarIntent(action.at))
        Action.OpenNotificationAccess -> start(PocketNotificationListener.settingsIntent())
        Action.OpenLauncherAppInfo -> start(SystemActions.launcherAppInfoIntent(context))
        Action.OpenMediaSession -> {
            // The session's own activity, else its app: both worked out on the media thread (package-manager work
            // included); only the start happens on the main thread.
            vm.panel.media.open { packageName ->
                val launch = context.packageManager.getLaunchIntentForPackage(packageName)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                view.post { if (launch == null || !start(launch)) vm.say(R.string.launch_failed) }
            }
            true
        }
        // The recogniser's answer comes back to the activity, which searches it through this runner.
        Action.VoiceSearch -> (context as? VoiceSearchHost)?.startVoiceSearch() ?: false
        is Action.DialNumber -> start(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", action.number, null)))
        is Action.MessageNumber -> start(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", action.number, null)))
        is Action.OpenContact -> openContact(action.lookupUri)
        Action.ToggleFlashlight -> {
            vm.searchBar.torch.toggle { vm.say(R.string.search_bar_flashlight_failed) }
            true
        }
        Action.OpenUsageAccess -> start(vm.usageAccessIntent())
        Action.OpenScreenTime -> digitalWellbeingIntent()?.let(::start) == true || start(vm.usageAccessIntent())
        is Action.OpenNotification -> {
            // L1: the notification's own intent, sent on the notifications' thread; when that can't be, its app,
            // started on the main thread.
            val (sourceBounds, options) = launchAnimation(action.bounds)
            vm.openNotification(action.key, notificationAnimation(action.bounds)) {
                view.post { if (!vm.launch(action.app, sourceBounds, options)) vm.say(R.string.launch_failed) }
            }
            true
        }
        Action.OpenQuickSettings -> vm.openQuickSettings()
        Action.OpenRecents -> vm.openRecents()
        Action.EditHome -> {
            state.enterEditMode()
            true
        }
        is Action.SendPendingIntent -> send(action.intent)
    }

    /** Sends a Pocket card's [intent] on the user's tap, lending it the launcher's right to start an activity. */
    private fun send(intent: PendingIntent): Boolean = try {
        intent.send(context, 0, null, null, null, null, pendingIntentOptions())
        true
    } catch (_: PendingIntent.CanceledException) {
        false
    }

    /**
     * How a Pocket card's intent is sent: the launcher, in front as the user taps, lends the provider its right to start
     * an activity (Android's background activity start rules). Before Android 14 a sender's right went with the intent
     * anyway. Android 14 and 15 need it asked for with MODE_BACKGROUND_ACTIVITY_START_ALLOWED; Android 16 deprecates
     * that for MODE_BACKGROUND_ACTIVITY_START_ALLOW_IF_VISIBLE, the documented choice, which lends it only while the
     * launcher is visible, exactly the case here.
     */
    private fun pendingIntentOptions(): Bundle {
        val options = ActivityOptions.makeBasic()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            options.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_IF_VISIBLE)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            @Suppress("DEPRECATION")
            options.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
        }
        return options.toBundle()
    }

    /** The contacts app at [lookupUri]; only a contacts-provider URI is opened, whatever the card has stored. */
    private fun openContact(lookupUri: String): Boolean {
        val uri = Uri.parse(lookupUri)
        if (uri.scheme != "content" || uri.authority != ContactsContract.AUTHORITY) return false
        return start(Intent(Intent.ACTION_VIEW, uri))
    }

    /**
     * L16: when [key]'s app is paused by Focus, asks about it (the dialog offers [then] for 5 minutes) instead of
     * opening it; true when it did, so the open doesn't go ahead.
     */
    private fun askedAboutFocus(key: AppKey, then: Action): Boolean {
        if (!vm.focus.isPaused(key)) return false
        vm.focus.ask(key, vm.appLabel(key) ?: vm.originalLabel(key) ?: key.packageName, then)
        return true
    }

    /** Digital Wellbeing's own launch intent, or null when the phone doesn't have it (or it can't be seen). */
    private fun digitalWellbeingIntent(): Intent? =
        context.packageManager.getLaunchIntentForPackage(DIGITAL_WELLBEING)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** The system's share sheet for [action]'s text (a chooser, so the user picks the app every time). */
    private fun share(action: Action.Share): Boolean {
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, action.text)
            .apply { action.subject?.let { putExtra(Intent.EXTRA_SUBJECT, it) } }
        return start(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /**
     * The one way into search (spec §5.3): PocketSearch's overlay when "Search with" is PocketSearch and it is
     * installed (checked on every resume), prefilled with [text], fading in; otherwise, or when starting it fails, the
     * built-in search layer.
     */
    private fun openSearch(text: String?): Boolean {
        val overlay = vm.pocketSearchTarget()
        if (overlay != null) {
            state.closeForSearch()
            val options = ActivityOptions.makeCustomAnimation(context, R.anim.search_overlay_enter, R.anim.search_home_hold)
            try {
                context.startActivity(PocketSearch.intent(overlay, text), options.toBundle())
                return true
            } catch (e: ActivityNotFoundException) {
                Log.w(TAG, "PocketSearch is gone; using the built-in search", e)
                vm.pocketSearchGone()
            } catch (e: SecurityException) {
                Log.w(TAG, "PocketSearch refused the launcher; using the built-in search", e)
                vm.pocketSearchGone()
            }
        }
        state.openSearch(text)
        return true
    }

    /** "Search the web": the app that handles web searches gets [query]; the launcher never needs INTERNET. */
    private fun searchWeb(query: String): Boolean =
        start(Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, query).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    private fun start(intent: Intent): Boolean = try {
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

    /** The system's uninstall confirmation (needs REQUEST_DELETE_PACKAGES); the item goes once it is confirmed gone. */
    private fun uninstall(action: Action.Uninstall): Boolean {
        val intent = vm.uninstallIntent(action.key) ?: return false
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    private fun launchAnimation(bounds: IntRect?): Pair<Rect?, Bundle?> {
        bounds ?: return null to null
        val origin = IntArray(2).also { view.getLocationOnScreen(it) }
        val screen = Rect(origin[0] + bounds.left, origin[1] + bounds.top, origin[0] + bounds.right, origin[1] + bounds.bottom)
        val options = ActivityOptions.makeScaleUpAnimation(view, bounds.left, bounds.top, bounds.width, bounds.height).toBundle()
        return screen to options
    }

    /** L1: a notification's launch animation, growing from [bounds] (root pixels) when they are known. */
    private fun notificationAnimation(bounds: IntRect?): ActivityOptions =
        bounds?.let { ActivityOptions.makeScaleUpAnimation(view, it.left, it.top, it.width, it.height) } ?: ActivityOptions.makeBasic()

    /** Settings is its own activity in its own task (spec §5.7), started fresh at [section]. */
    private fun openSettings(section: SettingsSection?): Boolean = try {
        context.startActivity(SettingsActivity.intent(context, section))
        true
    } catch (_: ActivityNotFoundException) {
        false
    }

    private fun openWallpaperPicker(): Boolean = try {
        val chooser = Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), context.getString(R.string.wallpaper_chooser_title))
        context.startActivity(chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

    private companion object {
        const val TAG = "HomeActionRunner"

        /** Google's Digital Wellbeing, which shows the day's screen time. */
        const val DIGITAL_WELLBEING = "com.google.android.apps.wellbeing"
    }
}
