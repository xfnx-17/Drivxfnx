package com.andrerinas.openheadunit.connection.airplaymirror

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Messenger
import com.andrerinas.openheadunit.BuildConfig
import com.andrerinas.openheadunit.utils.AppLog
import com.andrerinas.openheadunit.utils.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Drivxfnx: the app's side of AirPlay mirroring. It keeps the receiver process bound only while
 * [MirrorPolicy.shouldRun], and raises the picture when an iPhone starts mirroring.
 */
class MirrorLink(
    private val context: Context,
    private val settings: Settings,
    private val androidAutoLive: () -> Boolean,
    private val carPlayActive: () -> Boolean,
    private val raise: (Intent) -> Unit,
) {
    private var bound = false
    private var jobs: List<Job> = emptyList()

    private val replies = Messenger(Handler(Looper.getMainLooper()) { message ->
        // Also after the unbinding, as the screen leaves only then.
        if (message.what == MSG_SCREEN) screenShown = message.arg1 == 1
        if (message.what == MSG_MIRRORING && bound) {
            val running = message.arg1 == 1
            AppLog.i("MirrorLink: AirPlay mirroring ${if (running) "started" else "ended"}")
            mirroringFlow.value = running
            if (running) raise(screenIntent(context, settings))
        }
        true
    })

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) = Unit
        override fun onServiceDisconnected(name: ComponentName) {
            // Android starts the bound process again by itself.
            AppLog.w("MirrorLink: the AirPlay receiver process ended")
            mirroringFlow.value = false
            screenShown = false
        }
    }

    /** [sessions] emits whenever an Android Auto session changes, so mirroring gives way at once. */
    fun start(scope: CoroutineScope, sessions: Flow<*>) {
        if (!available()) return
        jobs = listOf(
            scope.launch(Dispatchers.Main) { sessions.collect { refresh() } },
            scope.launch(Dispatchers.Main) { while (isActive) { refresh(); delay(CHECK_MS) } },
        )
    }

    fun stop() {
        jobs.forEach { it.cancel() }
        jobs = emptyList()
        unbind()
    }

    private fun refresh() {
        val run = MirrorPolicy.shouldRun(available(), settings.airPlayMirroring, androidAutoLive(), carPlayActive())
        if (run == bound) return
        if (!run) return unbind()
        val intent = Intent(context, MirrorService::class.java).putExtra(EXTRA_REPLY, replies)
        bound = context.bindService(intent, connection, Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT)
        AppLog.i("MirrorLink: AirPlay receiver ${if (bound) "on" else "could not be bound"}")
    }

    private fun unbind() {
        if (!bound) return
        bound = false
        mirroringFlow.value = false
        context.unbindService(connection)
        AppLog.i("MirrorLink: AirPlay receiver off")
    }

    companion object {
        private const val CHECK_MS = 1_000L

        /** What crosses to the receiver process: here, as lint reads its classes as Android 7 only. */
        internal const val EXTRA_REPLY = "reply"
        internal const val EXTRA_ONLY_WHEN_PARKED = "only_when_parked"
        internal const val MSG_MIRRORING = 1
        internal const val MSG_SCREEN = 2

        private val mirroringFlow = MutableStateFlow(false)

        /** Whether the picture is on screen. `App` cannot see it, as it is in the other process. */
        @Volatile var screenShown = false
            private set

        /** Whether an iPhone is mirroring now, for the dashboard. */
        val mirroring: StateFlow<Boolean> = mirroringFlow

        fun available(): Boolean = Build.VERSION.SDK_INT >= MirrorPolicy.MIN_SDK &&
            MirrorPolicy.available(BuildConfig.AIRPLAY_MIRRORING, Build.VERSION.SDK_INT, Build.SUPPORTED_ABIS.asList())

        fun screenIntent(context: Context, settings: Settings): Intent =
            Intent(context, MirrorActivity::class.java)
                .putExtra(EXTRA_ONLY_WHEN_PARKED, settings.airPlayOnlyWhenParked)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
