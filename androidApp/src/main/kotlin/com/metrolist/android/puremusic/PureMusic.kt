/*
 * PureMusic (C) 2026 - fork of Metrolist
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.android.puremusic

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.widget.Toast
import androidx.compose.runtime.snapshotFlow
import coil3.SingletonImageLoader
import com.metrolist.android.App
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.puremusic_content_blocked
import com.metrolist.shared.puremusic.PureMusicEnforcer
import com.metrolist.shared.puremusic.PureMusicPolicy
import com.metrolist.shared.puremusic.PureMusicSettingsHome
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import java.lang.ref.WeakReference

/**
 * Entry point for everything PureMusic adds to the Android app. Metrolist starts up in the background, so
 * [watchActivities] runs in `App.onCreate` and [install] once the settings are ready, before playback starts.
 */
object PureMusic {
    private val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
    private var lastNoticeAt = 0L
    private lateinit var appContext: Context
    private var installed = false
    private var resumedActivity: WeakReference<Activity>? = null

    /** Tracks the visible screen from the first one on, because a screen may be shown before [install] runs. */
    fun watchActivities(application: Application) {
        application.registerActivityLifecycleCallbacks(LockRedirect)
    }

    fun install(application: Application) {
        appContext = application.applicationContext
        PureMusicLegacyMigration.run(application)
        PureMusicEnforcer.start(scope)
        scope.launch {
            snapshotFlow { PureMusicPolicy.imagesAllowed }.distinctUntilChanged().collect { allowed ->
                // Cached bitmaps are served without passing the interceptor, so drop them.
                if (!allowed) SingletonImageLoader.get(application).memoryCache?.clear()
            }
        }
        PureMusicSettingsHome.onOpenControl = { PureMusicControlActivity.start(appContext) }
        installed = true
        resumedActivity?.get()?.let(::redirectIfLocked)
    }

    /** Shows the "blocked by your settings" toast, at most once every few seconds. */
    fun notifyContentBlocked() {
        if (!::appContext.isInitialized) return
        val now = System.currentTimeMillis()
        if (now - lastNoticeAt < NOTICE_INTERVAL_MS) return
        lastNoticeAt = now
        scope.launch {
            Toast.makeText(appContext, getString(Res.string.puremusic_content_blocked), Toast.LENGTH_SHORT).show()
        }
    }

    private fun redirectIfLocked(activity: Activity) {
        // Settings are not ready before [install], and a failed startup shows its own recovery screen.
        if (!installed || App.instance.recovery.isRecovering) return
        if (PureMusicPolicy.isLocked && activity !is PureMusicControlActivity) PureMusicControlActivity.start(activity)
    }

    /** While the app is locked, any screen other than the control screen sends the user to it. */
    private object LockRedirect : Application.ActivityLifecycleCallbacks {
        override fun onActivityResumed(activity: Activity) {
            resumedActivity = WeakReference(activity)
            redirectIfLocked(activity)
        }

        override fun onActivityCreated(
            activity: Activity,
            savedInstanceState: Bundle?,
        ) = Unit

        override fun onActivityStarted(activity: Activity) = Unit

        override fun onActivityPaused(activity: Activity) {
            if (resumedActivity?.get() === activity) resumedActivity = null
        }

        override fun onActivityStopped(activity: Activity) = Unit

        override fun onActivitySaveInstanceState(
            activity: Activity,
            outState: Bundle,
        ) = Unit

        override fun onActivityDestroyed(activity: Activity) = Unit
    }

    private const val NOTICE_INTERVAL_MS = 3_000L
}
