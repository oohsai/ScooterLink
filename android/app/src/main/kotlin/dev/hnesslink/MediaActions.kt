package dev.hnesslink

import android.content.Context
import android.media.AudioManager
import android.view.KeyEvent

/** Sends media keys to whatever app owns the active media session (Spotify, YouTube Music, ...). */
object MediaActions {
    fun key(context: Context, keyCode: Int) {
        val audio = context.getSystemService(AudioManager::class.java)
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
    }

    fun volume(context: Context, up: Boolean) {
        val audio = context.getSystemService(AudioManager::class.java)
        audio.adjustStreamVolume(
            AudioManager.STREAM_MUSIC,
            if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,
            AudioManager.FLAG_SHOW_UI,
        )
    }

    fun run(context: Context, command: Command) {
        when (command) {
            Command.PlayPause -> key(context, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            Command.Next -> key(context, KeyEvent.KEYCODE_MEDIA_NEXT)
            Command.Previous -> key(context, KeyEvent.KEYCODE_MEDIA_PREVIOUS)
            Command.VolumeUp -> volume(context, true)
            Command.VolumeDown -> volume(context, false)
            Command.NextFace -> Unit
        }
    }
}
