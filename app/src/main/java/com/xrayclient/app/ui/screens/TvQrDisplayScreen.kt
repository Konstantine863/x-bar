package com.xrayclient.app.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.xrayclient.app.R
import com.xrayclient.app.ui.tv.LocalTvMode
import com.xrayclient.app.tv.TvSubscriptionShare
import kotlinx.coroutines.launch

/**
 * Экран для отображения QR-кода на TV.
 * Показывает QR-код, который телефон может отсканировать для передачи подписки.
 */
@Composable
fun TvQrDisplayScreen(
    onBack: () -> Unit,
    onSubscriptionReceived: (String) -> Unit
) {
    val context = LocalContext.current
    val tvMode = LocalTvMode.current
    val scope = rememberCoroutineScope()
    
    var qrPayload by remember { mutableStateOf<TvSubscriptionShare.QrPayload?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }
    
    // Генерируем QR-код при входе на экран
    LaunchedEffect(Unit) {
        try {
            val payload = TvSubscriptionShare.generateQrPayload()
            if (payload != null) {
                qrPayload = payload
                // Генерируем QR-код из payload
                val bitmap = generateQrCode(
                    data = "xbar-share://${payload.ip}:${payload.port}?token=${payload.token}&ts=${payload.timestamp}",
                    size = 512
                )
                qrBitmap = bitmap
                error = null
            } else {
                error = context.getString(R.string.share_error_unreachable)
            }
        } catch (e: Exception) {
            error = context.getString(R.string.share_error_generic) + ": ${e.message}"
        } finally {
            isLoading = false
        }
    }
    
    // Принимаем подписку от телефона, пока экран открыт.
    LaunchedEffect(qrPayload) {
        val payload = qrPayload ?: return@LaunchedEffect
        TvSubscriptionShare.startServerAndReceiveSubscription(
            payload = payload,
            onSubscriptionReceived = { url ->
                scope.launch { onSubscriptionReceived(url) }
            },
            onError = { message ->
                scope.launch {
                    error = if (message.contains("токен", ignoreCase = true) ||
                        message.contains("истёк", ignoreCase = true)
                    ) {
                        context.getString(R.string.share_error_token_expired)
                    } else {
                        context.getString(R.string.share_error_generic)
                    }
                }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(if (tvMode) 12.dp else 16.dp)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Заголовок
        Text(
            text = stringResource(R.string.share_subscription_title),
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(vertical = if (tvMode) 6.dp else 16.dp)
        )
        
        // Подзаголовок
        Text(
            text = stringResource(R.string.share_subscription_subtitle),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(bottom = if (tvMode) 8.dp else 24.dp)
        )
        
        when {
            isLoading -> {
                CircularProgressIndicator(
                    modifier = Modifier
                        .size(64.dp)
                        .padding(32.dp)
                )
                Text(
                    text = "Генерация QR-кода...",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 16.dp)
                )
            }
            error != null -> {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = error ?: "Ошибка",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            textAlign = TextAlign.Center
                        )
                    }
                }
                
                Spacer(modifier = Modifier.height(16.dp))
                
                Button(
                    onClick = onBack,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.back))
                }
            }
            qrPayload != null && qrBitmap != null -> {
                val payload = qrPayload!!
                
                // Информация о подключении
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = if (tvMode) 0.dp else 8.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.Transparent),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(if (tvMode) 10.dp else 16.dp)
                    ) {
                        Text(
                            text = "IP-адрес TV: ${payload.ip}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Порт: ${payload.port}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Токен: ${payload.token.take(8)}...",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                
                Spacer(modifier = Modifier.height(if (tvMode) 8.dp else 24.dp))
                
                // QR-код
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = if (tvMode) 0.dp else 8.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.Transparent),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(if (tvMode) 10.dp else 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "QR-код для сканирования:",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center
                        )
                        
                        Spacer(modifier = Modifier.height(if (tvMode) 8.dp else 16.dp))
                        
                        // Отображаем QR-код на белой непрозрачной подложке ровно под QR, со скруглёнными краями.
                        // Размер QR = внутренний размер подложки (подложка = QR + поля 12dp).
                        val qrSize = if (tvMode) 236.dp else 300.dp
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(if (tvMode) 16.dp else 20.dp))
                                .background(Color.White)
                                .padding(12.dp)
                        ) {
                            Image(
                                bitmap = qrBitmap!!.asImageBitmap(),
                                contentDescription = "QR-код для передачи подписки",
                                modifier = Modifier.size(qrSize)
                            )
                        }
                        
                        Spacer(modifier = Modifier.height(if (tvMode) 10.dp else 16.dp))
                        
                        Text(
                            text = "Отсканируйте этот QR-код с телефона,\nчтобы передать подписку на TV",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.share_same_wifi),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center
                        )
                    }
                }
                
                Spacer(modifier = Modifier.height(if (tvMode) 8.dp else 24.dp))
                
                Button(
                    onClick = onBack,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.back))
                }
            }
        }
    }
}

/**
 * Генерирует QR-код из строки данных.
 */
private fun generateQrCode(data: String, size: Int): Bitmap? {
    return try {
        val writer = QRCodeWriter()
        val matrix = writer.encode(data, BarcodeFormat.QR_CODE, size, size)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        
        for (x in 0 until size) {
            for (y in 0 until size) {
                bitmap.setPixel(x, y, if (matrix.get(x, y)) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
            }
        }
        
        bitmap
    } catch (e: Exception) {
        null
    }
}
