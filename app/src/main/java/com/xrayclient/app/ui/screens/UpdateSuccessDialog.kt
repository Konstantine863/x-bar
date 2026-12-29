package com.xrayclient.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.xrayclient.app.R

/**
 * Компактное уведомление «Обновление успешно установлено» (утверждённый макет:
 * update-success-dialog-compact.png): галочка в круге, заголовок, пилюля
 * «предыдущая → новая», текст о готовности к работе. Основная кнопка открывает полные
 * изменения установленной версии ([ChangelogDialog], офлайн из assets); «Позже» просто
 * закрывает. Back/тап вне окна обрабатываются как закрытие через onDismiss — вызывающая
 * сторона помечает версию просмотренной, чтобы окно не повторялось.
 *
 * @param previousVersion предыдущая версия; null — неизвестна (миграция с версии без
 *   уведомления), тогда в пилюле показывается только текущая версия.
 */
@Composable
fun UpdateSuccessDialog(
    previousVersion: String?,
    currentVersion: String,
    onViewChanges: () -> Unit,
    onDismiss: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val cardShape = RoundedCornerShape(24.dp)
    val pillShape = RoundedCornerShape(50)
    val onAccent = if (scheme.primary.luminance() > 0.5f) Color(0xFF0B2B24) else Color.White

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
            usePlatformDefaultWidth = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.62f)),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth(0.88f)
                    .widthIn(max = 400.dp)
                    .clip(cardShape)
                    .background(scheme.surface)
                    .border(1.5.dp, scheme.primary.copy(alpha = 0.55f), cardShape)
                    .padding(horizontal = 24.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(scheme.primary),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        tint = onAccent,
                        modifier = Modifier.size(36.dp)
                    )
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    text = stringResource(R.string.update_success_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurface,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(12.dp))
                Box(
                    modifier = Modifier
                        .clip(pillShape)
                        .background(scheme.primary.copy(alpha = 0.12f))
                        .border(1.dp, scheme.primary.copy(alpha = 0.65f), pillShape)
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = if (previousVersion != null) {
                            "$previousVersion → $currentVersion"
                        } else {
                            currentVersion
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.primary,
                        maxLines = 1
                    )
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.update_success_text),
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(24.dp))
                Button(
                    onClick = onViewChanges,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.update_success_view_changes))
                }
                Spacer(Modifier.height(8.dp))
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.update_later))
                }
            }
        }
    }
}

/**
 * Полные изменения установленной версии. Контракт с интегратором релиза:
 * assets/changelog/<versionName>.md — компактный user-facing changelog на русском,
 * отформатированный под лёгкий рендер [ChangelogText]: заголовки «#»/«##», абзацы
 * и простые списки «-»; без таблиц, английской части и служебных ссылок (в отличие
 * от docs/releases/v<versionName>.md — того тела релиза на GitHub, что не рендерится
 * здесь корректно). Файл вкладывается в APK, поэтому изменения доступны офлайн и не
 * зависят от GitHub-latest (который до публикации релиза ещё старый). Если файла
 * для версии нет, показывается мягкое сообщение вместо ошибки.
 */
@Composable
fun ChangelogDialog(version: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val notes = remember(version) {
        runCatching {
            context.assets.open("changelog/$version.md").bufferedReader().use { it.readText() }
        }.getOrNull()?.trim()
    }
    val scrollState = rememberScrollState()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.update_changelog_title, version)) },
        text = {
            if (notes.isNullOrBlank()) {
                Text(
                    text = stringResource(R.string.update_changelog_missing),
                    style = MaterialTheme.typography.bodyMedium
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 480.dp)
                        .verticalScroll(scrollState)
                ) {
                    ChangelogText(notes)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.close))
            }
        }
    )
}

/**
 * Лёгкий рендер markdown для changelog: строки-заголовки получают стиль заголовка
 * (срезается ведущая «#»), сегменты '**жирный**' становятся жирными, остальное —
 * обычный текст. Служебный разделитель «---» пропускается.
 * Без внешних зависимостей.
 */
@Composable
private fun ChangelogText(notes: String) {
    notes.lineSequence().forEach { raw ->
        val line = raw.trimEnd()
        val headingLevel = line.takeWhile { it == '#' }.length
        val content = if (headingLevel > 0) line.drop(headingLevel).trim() else line
        when {
            line.trim() == "---" -> Unit
            content.isEmpty() -> Spacer(Modifier.height(8.dp))
            headingLevel in 1..2 -> Text(
                text = content,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 12.dp)
            )
            headingLevel >= 3 -> Text(
                text = content,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 8.dp)
            )
            else -> Text(
                text = buildAnnotatedString {
                    line.split("**").forEachIndexed { index, part ->
                        if (part.isEmpty()) return@forEachIndexed
                        if (index % 2 == 1) {
                            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(part) }
                        } else {
                            append(part)
                        }
                    }
                },
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}
