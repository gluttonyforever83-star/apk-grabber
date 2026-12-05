package com.grabber.app

import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Composable
fun DownloadScreen(sharedUrl: MutableState<String?>) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val st by Engine.state.collectAsState()
    val ready by Engine.ready.collectAsState()
    val engineStatus by Engine.status.collectAsState()

    var url by rememberSaveable { mutableStateOf("") }
    var audio by rememberSaveable { mutableStateOf(false) }
    var quality by rememberSaveable { mutableStateOf("720") }
    var dest by remember { mutableStateOf(Prefs.dest(ctx)) }
    var usbUri by remember { mutableStateOf(Prefs.usb(ctx)) }

    LaunchedEffect(sharedUrl.value) {
        sharedUrl.value?.let { url = it; sharedUrl.value = null }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            try {
                ctx.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            } catch (_: Exception) {}
            Prefs.setUsb(ctx, uri.toString())
            Prefs.setDest(ctx, "usb")
            usbUri = uri.toString()
            dest = "usb"
        }
    }

    val usbName = remember(usbUri) {
        try { usbUri?.let { DocumentFile.fromTreeUri(ctx, Uri.parse(it))?.name } } catch (e: Exception) { null }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        OutlinedTextField(
            value = url,
            onValueChange = { url = it },
            label = { Text("Ссылка на видео или песню") },
            modifier = Modifier.fillMaxWidth()
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                val cm = ctx.getSystemService(ClipboardManager::class.java)
                val t = cm.primaryClip?.getItemAt(0)?.text?.toString()
                if (!t.isNullOrBlank()) url = Regex("https?://\\S+").find(t)?.value ?: t
            }) { Text("Вставить") }
            OutlinedButton(onClick = { url = "" }) { Text("Очистить") }
        }

        Text("Что качать", style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = !audio, onClick = { audio = false }, label = { Text("Видео") })
            FilterChip(selected = audio, onClick = { audio = true }, label = { Text("Музыка (mp3)") })
        }
        if (!audio) {
            Text("Качество видео", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("360", "720", "1080", "Макс").forEach { q ->
                    FilterChip(selected = quality == q, onClick = { quality = q }, label = { Text(q) })
                }
            }
        }

        Text("Куда сохранять", style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = dest == "phone",
                onClick = { dest = "phone"; Prefs.setDest(ctx, "phone") },
                label = { Text("Телефон") }
            )
            FilterChip(
                selected = dest == "usb",
                onClick = {
                    if (usbUri == null) picker.launch(null)
                    else { dest = "usb"; Prefs.setDest(ctx, "usb") }
                },
                label = { Text("Флешка") }
            )
        }
        if (dest == "usb") {
            Text(
                if (usbName != null) "Папка на флешке: $usbName" else "Папка не выбрана",
                style = MaterialTheme.typography.bodyMedium
            )
            OutlinedButton(onClick = { picker.launch(null) }) { Text("Выбрать папку на флешке") }
            Text(
                "В открывшемся окне слева выбери флешку (USB), зайди в нужную папку " +
                    "(лучше создать отдельную, например Music) и нажми «Использовать эту папку».",
                style = MaterialTheme.typography.bodySmall
            )
        } else {
            Text(
                "Видео → Movies/Grabber, музыка → Music/Grabber",
                style = MaterialTheme.typography.bodySmall
            )
        }

        val busy = st is DlState.Running
        Button(
            enabled = ready && !busy && url.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                val u = usbUri
                if (dest == "usb") {
                    if (u == null) {
                        Toast.makeText(ctx, "Сначала выбери папку на флешке", Toast.LENGTH_LONG).show()
                        return@Button
                    }
                    if (!Saver.usbReady(ctx, u)) {
                        Toast.makeText(
                            ctx, "Флешка не найдена или нет доступа. Вставь её и выбери папку заново",
                            Toast.LENGTH_LONG
                        ).show()
                        return@Button
                    }
                }
                val i = Intent(ctx, DownloadService::class.java)
                    .setAction(DownloadService.ACTION_START)
                    .putExtra("url", url.trim())
                    .putExtra("audio", audio)
                    .putExtra("quality", quality)
                    .putExtra("usb", dest == "usb")
                    .putExtra("tree", u)
                Engine.state.value = DlState.Running(0f, "Запуск…")
                ContextCompat.startForegroundService(ctx, i)
            }
        ) { Text(if (ready) "Скачать" else "Движок загружается…") }

        when (val s = st) {
            is DlState.Running -> {
                LinearProgressIndicator(progress = { s.percent / 100f }, modifier = Modifier.fillMaxWidth())
                Text("${s.percent.toInt()}%  ${s.text}", style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = {
                    ctx.startService(
                        Intent(ctx, DownloadService::class.java).setAction(DownloadService.ACTION_CANCEL)
                    )
                }) { Text("Отмена") }
            }
            is DlState.Done -> Text("Готово: ${s.name}\nСохранено на ${s.where}")
            is DlState.Failed -> Text("Ошибка: ${s.message}", color = MaterialTheme.colorScheme.error)
            DlState.Idle -> {}
        }

        Text(engineStatus, style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = {
            Engine.status.value = "Обновляю движок…"
            scope.launch(Dispatchers.IO) {
                try {
                    YoutubeDL.getInstance().updateYoutubeDL(ctx.applicationContext)
                    Engine.status.value = "Движок обновлён"
                } catch (e: Throwable) {
                    Engine.status.value = "Не удалось обновить: ${e.message}"
                }
            }
        }) { Text("Обновить движок (если вдруг перестало качать)") }
    }
}

@Composable
fun LibraryScreen(onPlay: (Item) -> Unit) {
    val ctx = LocalContext.current
    val st by Engine.state.collectAsState()
    var version by remember { mutableIntStateOf(0) }
    val list = remember(st, version) { Prefs.history(ctx) }

    if (list.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Пока ничего не скачано")
        }
        return
    }

    LazyColumn(Modifier.fillMaxSize()) {
        items(list) { item ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable {
                        if (item.audio) onPlay(item)
                        else {
                            val i = Intent(Intent.ACTION_VIEW)
                                .setDataAndType(Uri.parse(item.uri), "video/*")
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            try { ctx.startActivity(i) } catch (e: Exception) {
                                Toast.makeText(ctx, "Не нашлось видеоплеера", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(item.name, maxLines = 2)
                    Text(
                        if (item.audio) "Музыка — нажми, чтобы слушать" else "Видео — нажми, чтобы открыть",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                TextButton(onClick = { Prefs.removeHistory(ctx, item); version++ }) { Text("Убрать") }
            }
        }
    }
}
