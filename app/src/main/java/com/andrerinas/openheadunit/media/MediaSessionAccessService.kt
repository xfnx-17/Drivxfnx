package com.andrerinas.openheadunit.media

import android.service.notification.NotificationListenerService

/**
 * Drivxfnx: does nothing itself. Android lets an app read other apps' media sessions (here, the
 * YouTube app's play state for [YouTubeHandoff]) only while the user has granted it notification
 * access, and that grant is tied to a listener service like this one. No notification is read.
 */
class MediaSessionAccessService : NotificationListenerService()
