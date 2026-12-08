package dev.hnesslink

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

/**
 * Keeps the bike connection alive while the screen is off. Owns the BLE client and turns raw
 * button bytes into presses, face changes and media commands.
 */
class BleService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val decoder = PressDecoder()
    private val engine = FaceEngine()
    private lateinit var store: Store
    private var client: SabClient? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        AppState.init(this)
        store = Store(this)
        createChannel()
        startForeground(NOTIFICATION_ID, buildNotification(AppState.phase.value.label),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        client = SabClient(this, scope, store, ::onButtonByte).also { Ble.client = it }
        AppState.phase.onEach { phase ->
            getSystemService(NotificationManager::class.java)
                .notify(NOTIFICATION_ID, buildNotification(phase.label))
        }.launchIn(scope)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            client?.disconnect()
            stopSelf()
            return START_NOT_STICKY
        }
        client?.autoConnect()
        return START_STICKY
    }

    override fun onDestroy() {
        client?.close()
        Ble.client = null
        scope.cancel()
        super.onDestroy()
    }

    // MARK: Buttons

    private fun onButtonByte(code: Int) {
        val now = SystemClock.elapsedRealtime()
        if (AppState.capture.value != null) {
            AppState.recordCapture(code)
            return
        }
        AppState.learnTarget.value?.let { target ->
            val map = AppState.buttonMap.value.learn(code, target)
            AppState.buttonMap.value = map
            store.saveButtonMap(map)
            AppState.learnTarget.value = null
            AppState.note("Learned: byte 0x%02X = %s".format(code, target.label))
            return
        }
        val button = AppState.buttonMap.value.lookup(code)
        when (decoder.onRaw(code, now)) {
            is PressEvent.Press -> {
                AppState.recordPress(PressRecord(System.currentTimeMillis(), code, button, repeat = false))
                run(engine.onPress(button, now))
                if (button != null && button in FaceEngine.COMBO) {
                    // Release a waiting Up/Down if no second button follows.
                    scope.launch { delay(COMBO_TICK_MS); run(engine.onTick(SystemClock.elapsedRealtime())) }
                }
            }
            is PressEvent.Repeat -> run(engine.onRepeat(button, now))
        }
    }

    private fun run(commands: List<Command>) {
        for (command in commands) {
            if (command == Command.NextFace) {
                val face = AppState.face.value.next()
                AppState.face.value = face
                AppState.note("   ↳ Face: ${face.label}")
            } else {
                MediaActions.run(this, command)
                AppState.note("   ↳ $command")
            }
        }
    }

    // MARK: Notification

    private fun createChannel() {
        val channel = NotificationChannel(CHANNEL_ID, "Bike connection", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(text: String): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1,
            Intent(this, BleService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("HnessLink")
            .setContentText(text)
            .setContentIntent(open)
            .addAction(0, "Stop", stop)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "bike"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_STOP = "dev.hnesslink.STOP"
        private const val COMBO_TICK_MS = 370L

        fun start(context: Context) {
            context.startForegroundService(Intent(context, BleService::class.java))
        }
    }
}
