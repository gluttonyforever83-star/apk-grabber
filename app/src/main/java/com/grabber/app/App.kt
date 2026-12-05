package com.grabber.app

import android.app.Application
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                YoutubeDL.getInstance().init(this@App)
                FFmpeg.getInstance().init(this@App)
                Engine.ready.value = true
                Engine.status.value = "Движок готов"
            } catch (e: Throwable) {
                Engine.status.value = "Ошибка запуска движка: ${e.message}"
                return@launch
            }
            try {
                YoutubeDL.getInstance().updateYoutubeDL(this@App)
                Engine.status.value = "Движок готов (проверено обновление)"
            } catch (_: Throwable) {
            }
        }
    }
}
