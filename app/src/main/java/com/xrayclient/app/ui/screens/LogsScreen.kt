package com.xrayclient.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.xrayclient.app.data.DataStoreManager
import com.xrayclient.app.ui.components.GradientTitle
import com.xrayclient.app.util.AppLog
import java.io.File
import java.io.RandomAccessFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "LogsScreen"

/** Сколько последних байт файла показываем и отдаём в буфер обмена. */
private const val TAIL_BYTES = 64 * 1024
private const val COPY_BYTES = 200 * 1024

/** Интервал обновления живого просмотра и предел строк в памяти. */
private const val REFRESH_MS = 700L
private const val MAX_LINES = 2000
private const val EMPTY_LOGS_TEXT = "Логи пусты. Запустите подключение или включите подробные логи"

/**
 * Экран «Логи»: режим подробного логирования, живой просмотр app.log, копирование/очистка/отправка.
 * Фон прозрачный — экран вставляется внутрь XrayBackground.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogsScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dataStore = remember { DataStoreManager(context.applicationContext) }
    val logFile = remember(context) { AppLog.logFile(context) }
    val listState = rememberLazyListState()

    var verbose by remember { mutableStateOf(true) }
    var running by remember { mutableStateOf(false) }
    var lines by remember { mutableStateOf<List<String>>(emptyList()) }

    suspend fun refreshLogs() {
        val tail = withContext(Dispatchers.IO) { readTailLines(logFile, TAIL_BYTES) }
            .takeLast(MAX_LINES)
        if (tail != lines) {
            lines = tail
            if (tail.isNotEmpty()) listState.scrollToItem(tail.lastIndex)
        }
    }

    fun toast(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    fun toggleLive() {
        running = !running
        AppLog.d(TAG, if (running) "живой просмотр запущен" else "живой просмотр остановлен")
    }

    fun onVerboseChange(enabled: Boolean) {
        verbose = enabled
        AppLog.setVerbose(enabled)
        scope.launch {
            runCatching { dataStore.saveVerboseLogging(enabled) }
                .onFailure { AppLog.e(TAG, "не удалось сохранить режим подробного логирования", it) }
            AppLog.d(TAG, "подробное логирование: ${if (enabled) "включено" else "выключено"}")
        }
    }

    fun copyLogs() {
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                readTailLines(logFile, COPY_BYTES).joinToString("\n")
            }
            if (text.isBlank()) {
                toast(EMPTY_LOGS_TEXT)
                return@launch
            }
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("Логи Xray Replika", text))
            toast("Лог скопирован в буфер обмена")
            AppLog.d(TAG, "лог скопирован в буфер обмена (${text.length} символов)")
        }
    }

    fun clearLogs() {
        scope.launch {
            withContext(Dispatchers.IO) {
                runCatching { logFile.writeText("") }
                    .onFailure { AppLog.e(TAG, "не удалось очистить файл лога", it) }
            }
            AppLog.d(TAG, "файл лога очищен пользователем")
            refreshLogs()
            toast("Лог очищен")
        }
    }

    fun shareLog() {
        scope.launch {
            if (!logFile.exists() || logFile.length() == 0L) {
                toast(EMPTY_LOGS_TEXT)
                return@launch
            }
            try {
                val uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    logFile
                )
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, "Логи Xray Replika")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(send, "Поделиться логом"))
                AppLog.d(TAG, "открыт диалог отправки файла лога")
            } catch (t: Throwable) {
                toast("Не удалось поделиться логом")
                AppLog.e(TAG, "не удалось отправить файл лога", t)
            }
        }
    }

    // Начальное состояние: сохранённый режим логирования + последние строки файла.
    LaunchedEffect(Unit) {
        val saved = runCatching { dataStore.loadVerboseLogging() }.getOrDefault(true)
        verbose = saved
        AppLog.setVerbose(saved)
        refreshLogs()
        AppLog.d(TAG, "открыт экран логов, подробный режим=$saved, строк=${lines.size}")
    }

    // Живой просмотр: job живёт ровно столько, сколько включён просмотр и экран в композиции.
    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        while (isActive) {
            refreshLogs()
            delay(REFRESH_MS)
        }
    }

    Scaffold(
        modifier = modifier,
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                title = { GradientTitle("Логи") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Назад")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f)
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Подробные логи (verbose)",
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(checked = verbose, onCheckedChange = ::onVerboseChange)
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = ::toggleLive, modifier = Modifier.weight(1f)) {
                    Icon(
                        imageVector = if (running) Icons.Default.Stop else Icons.Default.PlayArrow,
                        contentDescription = null
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (running) "Остановить" else "Запустить")
                }
                OutlinedButton(onClick = ::copyLogs, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Копировать")
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = ::clearLogs, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Delete, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Очистить")
                }
                OutlinedButton(onClick = ::shareLog, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Share, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Поделиться")
                }
            }

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f)
                )
            ) {
                if (lines.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = EMPTY_LOGS_TEXT,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(8.dp)
                    ) {
                        items(lines.size) { index ->
                            Text(
                                text = lines[index],
                                modifier = Modifier.fillMaxWidth(),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                lineHeight = 15.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Последние [maxBytes] байт файла как строки UTF-8. Первая (обрезанная) строка отбрасывается,
 * если чтение началось не с начала файла.
 */
private fun readTailLines(file: File, maxBytes: Int): List<String> {
    if (!file.exists() || file.length() == 0L) return emptyList()
    return runCatching {
        RandomAccessFile(file, "r").use { raf ->
            val length = raf.length()
            val start = (length - maxBytes).coerceAtLeast(0L)
            raf.seek(start)
            val size = (length - start).toInt()
            val bytes = ByteArray(size)
            var read = 0
            while (read < size) {
                val chunk = raf.read(bytes, read, size - read)
                if (chunk < 0) break
                read += chunk
            }
            var text = String(bytes, 0, read, Charsets.UTF_8)
            if (start > 0L) {
                val newline = text.indexOf('\n')
                text = if (newline >= 0) text.substring(newline + 1) else ""
            }
            text.split('\n')
                .map { it.trimEnd('\r') }
                .filter { it.isNotEmpty() }
        }
    }.getOrDefault(emptyList())
}
