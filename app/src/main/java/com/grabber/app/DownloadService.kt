package com.grabber.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File

class DownloadService : Service() {

    companion object {
        const val ACTION_START = "com.grabber.app.START"
        const val ACTION_CANCEL = "com.grabber.app.CANCEL"
        private const val CH = "downloads"
        private const val NID = 1
        private const val PID = "grabber-dl"
        private val MEDIA_EXT = setOf("mp3", "m4a", "mp4", "mkv", "webm", "opus", "ogg", "aac", "flac", "wav")
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    @Volatile
    private var cancelled = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            cancelled = true
            try { YoutubeDL.getInstance().destroyProcessById(PID) } catch (_: Throwable) {}
            return START_NOT_STICKY
        }

        createChannel()
        val first = buildNotification("Подготовка…", -1)
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NID, first, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NID, first)
        }

        val url = intent?.getStringExtra("url")
        if (url == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (job?.isActive == true) return START_NOT_STICKY

        val audio = intent.getBooleanExtra("audio", false)
        val quality = intent.getStringExtra("quality") ?: "720"
        val usb = intent.getBooleanExtra("usb", false)
        val tree = intent.getStringExtra("tree")

        job = scope.launch { runDownload(url, audio, quality, usb, tree) }
        return START_NOT_STICKY
    }

    private suspend fun runDownload(url: String, audio: Boolean, quality: String, usb: Boolean, tree: String?) {
        cancelled = false
        val tmp = File(cacheDir, "dl/${System.currentTimeMillis()}").apply { mkdirs() }
        try {
            Engine.state.value = DlState.Running(0f, "Запуск…")
            Engine.ready.first { it }

            val req = YoutubeDLRequest(url)
            req.addOption("--no-playlist")
            req.addOption("--no-mtime")
            req.addOption("--retries", "5")
            req.addOption("--socket-timeout", "30")
            req.addOption("-N", "4")
            req.addOption("-o", "${tmp.absolutePath}/%(title).100s.%(ext)s")

            if (audio) {
                req.addOption("-f", "bestaudio/best")
                req.addOption("-x")
                req.addOption("--audio-format", "mp3")
                req.addOption("--audio-quality", "0")
            } else {
                val h = if (quality == "Макс") 4320 else quality.toInt()
                req.addOption(
                    "-f",
                    "bv*[height<=$h][ext=mp4]+ba[ext=m4a]/b[height<=$h][ext=mp4]/bv*[height<=$h]+ba/b[height<=$h]/b"
                )
                req.addOption("--merge-output-format", "mp4")
            }

            var lastPct = -1
            YoutubeDL.getInstance().execute(req, PID) { p, _, line ->
                val pct = if (p < 0f) 0f else p
                Engine.state.value = DlState.Running(pct, line.trim().take(90))
                if (pct.toInt() != lastPct) {
                    lastPct = pct.toInt()
                    notify(buildNotification("Скачиваю… $lastPct%", lastPct))
                }
            }

            val out = tmp.listFiles()
                ?.filter { it.isFile && it.extension.lowercase() in MEDIA_EXT }
                ?.maxByOrNull { it.length() }
                ?: throw IllegalStateException("Файл не получился")

            Engine.state.value = DlState.Running(100f, "Сохраняю…")
            notify(buildNotification("Сохраняю…", -1))
            val uri = Saver.save(this, out, audio, usb, tree)
            Prefs.addHistory(this, Item(out.nameWithoutExtension, uri.toString(), audio))
            Engine.state.value = DlState.Done(out.name, if (usb) "флешку" else "телефон")
            postDone(out.name)
        } catch (e: Throwable) {
            Engine.state.value = if (cancelled) DlState.Failed("Отменено") else DlState.Failed(cleanError(e))
        } finally {
            tmp.deleteRecursively()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun cleanError(e: Throwable): String {
        val msg = e.message ?: e.toString()
        val line = msg.lineSequence().lastOrNull { it.contains("ERROR") } ?: msg
        return line.trim().take(300)
    }

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH, "Загрузки", NotificationManager.IMPORTANCE_LOW))
    }

    private fun buildNotification(text: String, percent: Int) =
        NotificationCompat.Builder(this, CH)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Grabber")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, percent.coerceAtLeast(0), percent < 0)
            .addAction(
                0, "Отмена",
                PendingIntent.getService(
                    this, 0,
                    Intent(this, DownloadService::class.java).setAction(ACTION_CANCEL),
                    PendingIntent.FLAG_IMMUTABLE
                )
            )
            .build()

    private fun notify(n: android.app.Notification) {
        try { getSystemService(NotificationManager::class.java).notify(NID, n) } catch (_: Throwable) {}
    }

    private fun postDone(name: String) {
        val n = NotificationCompat.Builder(this, CH)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("Готово")
            .setContentText(name)
            .setAutoCancel(true)
            .build()
        try { getSystemService(NotificationManager::class.java).notify(NID + 1, n) } catch (_: Throwable) {}
    }

    override fun onDestroy() {
        super.onDestroy()
    }
}
