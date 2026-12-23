package com.andrerinas.openheadunit.main

/**
 * Decides whether returning to [MainActivity] should pass straight back to the active Android Auto
 * projection when Open Headunit is also the unit's default Car Launcher.
 *
 * As the default launcher, [MainActivity] is the HOME destination, so moving projection to the
 * background intentionally must stay on the home screen. However, OEM car screens (such as NTG,
 * radio, or reverse camera overlays) often cover the projection and send a HOME intent when the
 * driver taps back to Android; in that case the projection was stopped behind a foreign app rather
 * than dismissed to home, so [MainActivity] should hand straight back to it.
 */
object LauncherProjectionResumePolicy {

    /**
     * Records that projection was covered by another app (not by our own home screen) when
     * `AapProjectionActivity.onStop` runs.
     */
    fun shouldMarkCoveredOnStop(
        isFinishing: Boolean,
        isChangingConfigurations: Boolean,
        isPiPActive: Boolean,
        userMovedToHome: Boolean,
        mainActivityForeground: Boolean,
        projectionForeground: Boolean
    ): Boolean {
        if (isFinishing || isChangingConfigurations || isPiPActive) return false
        if (userMovedToHome || mainActivityForeground) return false
        // An old projection screen that stops late, under a newer one: nothing covers the projection.
        if (projectionForeground) return false
        return true
    }

    /**
     * Decides whether a new [MainActivity] brings the active projection to the front at once. One
     * created by the Home button does not: the driver asked for the home. `onResume` still hands
     * back when another app had covered the projection.
     */
    fun shouldResumeOnMainCreate(isConnected: Boolean, isPiPActive: Boolean, openedByHome: Boolean, isDefaultLauncher: Boolean): Boolean =
        isConnected && !isPiPActive && !(openedByHome && isDefaultLauncher)

    /**
     * Decides whether `MainActivity.onResume` should bring the active projection back to the front.
     */
    fun shouldResumeOnMainResume(
        isConnected: Boolean,
        isPiPActive: Boolean,
        projectionForeground: Boolean,
        isDefaultLauncher: Boolean,
        userMovedToHome: Boolean,
        coveredByOtherApp: Boolean
    ): Boolean {
        if (!isConnected || isPiPActive || projectionForeground) return false
        if (!isDefaultLauncher) return true
        return coveredByOtherApp && !userMovedToHome
    }
}
