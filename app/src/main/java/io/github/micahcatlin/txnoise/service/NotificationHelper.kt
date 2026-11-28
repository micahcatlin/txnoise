package io.github.micahcatlin.txnoise.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.support.v4.media.session.MediaSessionCompat
import androidx.core.app.NotificationCompat
import io.github.micahcatlin.txnoise.MainActivity
import io.github.micahcatlin.txnoise.R

/**
 * Handles creating notification channels and constructing the Foreground Service media notification.
 */
class NotificationHelper(
    private val context: Context,
    /** Links the notification to the media session, for the system media controls. */
    private val sessionToken: MediaSessionCompat.Token,
) {

    companion object {
        const val CHANNEL_ID = "txnoise_playback_channel"
        const val NOTIFICATION_ID = 42

        // Intent Action constants for background control
        const val ACTION_PLAY = "io.github.micahcatlin.txnoise.ACTION_PLAY"
        const val ACTION_PAUSE = "io.github.micahcatlin.txnoise.ACTION_PAUSE"
        const val ACTION_STOP = "io.github.micahcatlin.txnoise.ACTION_STOP"
    }

    private val notificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    init {
        createNotificationChannel()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Audio Playback Controls",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Controls active background white noise stream"
                setShowBadge(false)
            }
            notificationManager.createNotificationChannel(channel)
        }
    }

    /**
     * Builds the active playback notification with play/pause and close controls.
     */
    fun buildNotification(isPlaying: Boolean, presetName: String): Notification {
        // Tap notification to open main app
        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openAppPendingIntent = PendingIntent.getActivity(
            context,
            0,
            openAppIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        // Actions
        val toggleActionIntent = Intent(context, AudioService::class.java).apply {
            action = if (isPlaying) ACTION_PAUSE else ACTION_PLAY
        }
        val togglePendingIntent = PendingIntent.getService(
            context,
            1,
            toggleActionIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopActionIntent = Intent(context, AudioService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            context,
            2,
            stopActionIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        // Create standard Media Notification
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play) // Standard system icon to avoid drawable resource issues
            .setContentTitle("TX-Noise Mixer")
            .setContentText("Color Preset: ${presetName.uppercase()}")
            .setSubText("Environmental Masking")
            .setOngoing(isPlaying)
            .setContentIntent(openAppPendingIntent)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)

        // Add Play/Pause Action
        val playPauseIcon = if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        val playPauseText = if (isPlaying) "Pause" else "Play"
        builder.addAction(playPauseIcon, playPauseText, togglePendingIntent)

        // Add Stop Action
        builder.addAction(android.R.drawable.ic_menu_close_clear_cancel, "Close", stopPendingIntent)

        // Configure system media style if available
        builder.setStyle(
            androidx.media.app.NotificationCompat.MediaStyle()
                .setMediaSession(sessionToken)
                .setShowActionsInCompactView(0, 1)
        )

        return builder.build()
    }

    /**
     * Updates an existing service notification in real time when state changes.
     */
    fun updateNotification(isPlaying: Boolean, presetName: String) {
        val notification = buildNotification(isPlaying, presetName)
        notificationManager.notify(NOTIFICATION_ID, notification)
    }
}
