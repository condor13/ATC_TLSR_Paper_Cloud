package com.eslpager

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.telecom.TelecomManager
import android.util.Log

/**
 * What the pager's buttons ask the phone to do (firmware 2.3+, buttons on the
 * LED pads). Events arrive on a Bluetooth thread and are handled on the main one.
 */
object PagerEvents {
    private const val TAG = "PagerEvents"
    private val main = Handler(Looper.getMainLooper())
    private var savedRinger: Int? = null

    fun handle(app: PagerApp, ev: Int) = main.post {
        Log.d(TAG, "button event $ev")
        when (ev) {
            Protocol.EV_REJECT_CALL -> rejectCall(app)
            Protocol.EV_SILENCE -> silence(app)
            Protocol.EV_DISMISSED -> dismissed(app)
            Protocol.EV_FED -> fed(app)
        }
    }

    /** Decline the ringing call: the call notification's own decline button, else Telecom. */
    private fun rejectCall(app: PagerApp) {
        val key = app.inbox.callKey()
        if (key != null && NotifyListener.decline(key)) return
        if (Build.VERSION.SDK_INT >= 28 &&
            app.checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED
        ) {
            try {
                @Suppress("DEPRECATION")
                app.getSystemService(TelecomManager::class.java)?.endCall()
            } catch (e: Exception) {
                Log.w(TAG, "endCall failed", e)
            }
        }
    }

    /** Ringer to vibrate until the call ends. */
    private fun silence(app: PagerApp) {
        val audio = app.getSystemService(AudioManager::class.java) ?: return
        try {
            if (audio.ringerMode == AudioManager.RINGER_MODE_NORMAL) {
                savedRinger = audio.ringerMode
                audio.ringerMode = AudioManager.RINGER_MODE_VIBRATE
            }
        } catch (e: Exception) {
            Log.w(TAG, "cannot change the ringer", e) // Do Not Disturb rules on some phones
        }
    }

    /** The call notification went away: give the ringer back. */
    fun callEnded(context: Context) {
        val mode = savedRinger ?: return
        savedRinger = null
        try {
            context.getSystemService(AudioManager::class.java)?.ringerMode = mode
        } catch (e: Exception) {
            Log.w(TAG, "cannot restore the ringer", e)
        }
    }

    /** Cleared on the pager: clear it on the phone too, the other pagers follow. */
    private fun dismissed(app: PagerApp) {
        val key = app.inbox.shownKey
        if (key != null && NotifyListener.cancel(key)) return // onNotificationRemoved does the rest
        app.inbox.cleared()
        app.pagers.clock(app.inbox.unread)
    }

    /** Fed the bunny: everything waiting counts as read. */
    private fun fed(app: PagerApp) {
        app.inbox.markAllRead()
        app.pagers.unread(0)
    }
}
