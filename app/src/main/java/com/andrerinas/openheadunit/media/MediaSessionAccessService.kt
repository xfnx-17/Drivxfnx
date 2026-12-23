package com.andrerinas.openheadunit.media

import android.os.Build
import android.service.notification.NotificationListenerService
import androidx.annotation.RequiresApi

/**
 * Drivxfnx: does nothing itself. Android lets an app read other apps' media sessions (here, the
 * YouTube app's play state for [YouTubeHandoff]) only while the user has granted it notification
 * access, and that grant is tied to a listener service like this one. No notification is read.
 */
@RequiresApi(Build.VERSION_CODES.JELLY_BEAN_MR2)
class MediaSessionAccessService : NotificationListenerService()
