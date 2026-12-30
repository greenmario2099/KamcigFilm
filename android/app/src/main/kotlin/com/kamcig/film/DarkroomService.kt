package com.kamcig.film

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch

/** Keeps the app alive while a queue is being developed, and shows how far it is. */
class DarkroomService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val room = (application as KamcigApp).darkroom; val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Developing", NotificationManager.IMPORTANCE_LOW))
        startForeground(1, note(room.done, room.waiting), if (android.os.Build.VERSION.SDK_INT >= 35) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING else ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        scope.launch { snapshotFlow { Triple(room.done, room.waiting, room.paused) }.conflate().collect { (done, left, paused) -> if (left == 0 || paused) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() } else manager.notify(1, note(done, left)) } }
        return START_NOT_STICKY
    }
    private fun note(done: Int, left: Int): Notification = Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_note).setContentTitle("Developing photos").setContentText("$done done, $left to go").setProgress(done + left, done, false).setOngoing(true).setOnlyAlertOnce(true)
        .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)).build()
    override fun onTimeout(startId: Int, fgsType: Int) { stopSelf() }       // six hours a day at most; the queue simply continues when the app is opened again
    override fun onDestroy() { scope.cancel(); super.onDestroy() }
    companion object {
        private const val CHANNEL = "developing"
        fun start(c: Context) { runCatching { c.startForegroundService(Intent(c, DarkroomService::class.java)) } }      // refused in the background: then it just develops while the app is open
    }
}
