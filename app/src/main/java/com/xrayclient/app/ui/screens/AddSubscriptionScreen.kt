package com.xrayclient.app.ui.screens

import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import androidx.navigation.compose.currentBackStackEntryAsState
import com.xrayclient.app.R
import com.xrayclient.app.data.DataStoreManager
import com.xrayclient.app.data.SubscriptionManager
import com.xrayclient.app.ui.components.GradientButton
import com.xrayclient.app.ui.components.GradientTitle
import com.xrayclient.app.ui.components.XrayBackground
import com.xrayclient.app.ui.tv.LocalTvMode
import com.xrayclient.app.util.AppLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "AddSubscription"

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AddSubscriptionScreen(
    navController: NavController,
    initialUrl: String = ""
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dataStoreManager = remember { DataStoreManager(context.applicationContext) }
    val subscriptionManager = remember { SubscriptionManager(context.applicationContext) }
    val clipboardManager = remember {
        context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    }

    var url by remember(initialUrl) { mutableStateOf(initialUrl) }
    var fileName by remember { mutableStateOf<String?>(null) }
    var fileContent by remember { mutableStateOf<String?>(null) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    // Результат QR-сканера возвращается через savedStateHandle текущего экрана.
    val currentEntry by navController.currentBackStackEntryAsState()
    LaunchedEffect(currentEntry) {
        val handle = currentEntry?.savedStateHandle ?: return@LaunchedEffect
        val scanned = handle.get<String>("qr_result")
        if (!scanned.isNullOrBlank()) {
            AppLog.i(TAG, "[UI] QR-сканер вернул значение длиной ${scanned.length}")
            url = scanned
            handle.remove<String>("qr_result")
        }
    }

    fun readFile(uri: Uri) {
        AppLog.d(TAG, "[UI] чтение файла: $uri")
        scope.launch {
            try {
                val content = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()
                        ?.use { it.readText() }
                }
                if (content.isNullOrBlank()) {
                    AppLog.w(TAG, "[UI] файл пуст: $uri")
                    errorMessage = context.getString(R.string.error_file_empty)
                } else {
                    AppLog.i(TAG, "[UI] файл прочитан: длина=${content.length}")
                    fileContent = content
                    fileName = uri.lastPathSegment ?: context.getString(R.string.file_selected)
                    errorMessage = null
                }
            } catch (e: Exception) {
                AppLog.e(TAG, "[UI] ошибка чтения файла $uri", e)
                errorMessage = e.message ?: context.getString(R.string.error_file_read)
            }
        }
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) readFile(uri)
    }

    fun startImport(sourceOverride: String? = null) {
        val sourceText = sourceOverride
            ?: (fileContent?.takeIf { it.isNotBlank() } ?: url.trim())
        if (sourceText.isBlank() || isLoading) {
            AppLog.w(TAG, "[UI] импорт: пустой источник или уже идёт импорт (isLoading=$isLoading)")
            return
        }

        AppLog.i(TAG, "[UI] импорт: файл=${fileName ?: "нет"}, длина текста=${sourceText.length}")
        isLoading = true
        errorMessage = null

        scope.launch {
            try {
                val lines = sourceText.lines()
                    .map { it.trim() }
                    .filter { it.isNotEmpty() && !it.startsWith("#") }

                val servers = withContext(Dispatchers.IO) {
                    if (fileContent != null || lines.size > 1) {
                        subscriptionManager.parseText(sourceText)
                    } else {
                        subscriptionManager.parseSubscription(sourceText).first
                    }
                }

                AppLog.i(TAG, "[UI] импорт завершён: серверов=${servers.size}")
                if (servers.isEmpty()) {
                    errorMessage = context.getString(R.string.error_import_empty)
                } else {
                    withContext(Dispatchers.IO) { dataStoreManager.addServers(servers) }
                    Toast.makeText(
                        context,
                        context.resources.getQuantityString(
                            R.plurals.servers_added,
                            servers.size,
                            servers.size
                        ),
                        Toast.LENGTH_LONG
                    ).show()
                    navController.navigate("servers") {
                        popUpTo("servers") { inclusive = true }
                    }
                }
            } catch (e: Exception) {
                AppLog.e(TAG, "[UI] ошибка импорта подписки", e)
                errorMessage = e.message ?: context.getString(R.string.error_import)
            } finally {
                isLoading = false
            }
        }
    }

    val scheme = MaterialTheme.colorScheme
    val cardShape = MaterialTheme.shapes.medium
    val panelBrush = Brush.linearGradient(
        listOf(scheme.surface.copy(alpha = 0.92f), scheme.primary.copy(alpha = 0.12f))
    )

    XrayBackground {
    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                title = { GradientTitle(stringResource(R.string.add_subscription)) },
                navigationIcon = {
                    IconButton(
                        onClick = { navController.popBackStack() },
                        enabled = !isLoading
                    ) {
                        Icon(
                            Icons.Default.ArrowBack,
                            contentDescription = stringResource(R.string.back)
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedTextField(
                value = url,
                onValueChange = {
                    url = it
                    errorMessage = null
                },
                label = { Text(stringResource(R.string.url_hint)) },
                placeholder = { Text(stringResource(R.string.url_placeholder)) },
                modifier = Modifier.fillMaxWidth(),
                minLines = 5,
                maxLines = 10,
                enabled = !isLoading && fileContent == null
            )

            fileName?.let { name ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(color = scheme.surface, shape = cardShape)
                        .background(brush = panelBrush, shape = cardShape),
                    shape = cardShape,
                    colors = CardDefaults.cardColors(containerColor = Color.Transparent)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.FileOpen, contentDescription = null)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = name,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = stringResource(
                                    R.string.file_lines,
                                    fileContent?.lines()?.count { it.isNotBlank() } ?: 0
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = {
                                fileName = null
                                fileContent = null
                            },
                            enabled = !isLoading
                        ) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = stringResource(R.string.action_clear)
                            )
                        }
                    }
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        val clip = clipboardManager.primaryClip
                        val text = if (clip != null && clip.itemCount > 0) {
                            clip.getItemAt(0).text?.toString()?.trim()
                        } else {
                            null
                        }
                        val link = text?.takeIf {
                            it.startsWith("http://", ignoreCase = true) ||
                                it.startsWith("https://", ignoreCase = true) ||
                                it.startsWith("vpn://", ignoreCase = true)
                        }
                        if (link != null) {
                            fileContent = null
                            fileName = null
                            url = link
                            errorMessage = null
                            startImport(link)
                        } else {
                            errorMessage = context.getString(R.string.error_clipboard_not_url)
                        }
                    },
                    enabled = !isLoading,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(text = stringResource(R.string.paste_short))
                }
                // На ТВ камеры нет: QR-сканирование скрываем, остаётся вставка из буфера и файл.
                if (!LocalTvMode.current) {
                    OutlinedButton(
                        onClick = { navController.navigate("qr-scanner") },
                        enabled = !isLoading,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.QrCode2, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(text = stringResource(R.string.qr_short))
                    }
                }
            }

            OutlinedButton(
        // .conf/.vpn часто приходят как application/octet-stream или без MIME — не фильтруем.
        onClick = { filePickerLauncher.launch(arrayOf("*/*")) },
                enabled = !isLoading,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.FileOpen, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.choose_file))
            }

            errorMessage?.let { message ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer
                    )
                ) {
                    Text(
                        text = message,
                        modifier = Modifier.padding(16.dp),
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }

            GradientButton(
                text = if (isLoading) {
                    stringResource(R.string.importing)
                } else {
                    stringResource(R.string.import_subscription)
                },
                onClick = { startImport() },
                loading = isLoading,
                enabled = !isLoading &&
                    (url.isNotBlank() || !fileContent.isNullOrBlank())
            )
        }
    }
    }
}
