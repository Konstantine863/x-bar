package com.xrayclient.app.core

import android.content.Context
import com.xrayclient.app.data.DataStoreManager
import com.xrayclient.app.model.Managed
import com.xrayclient.app.util.AppLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.RandomAccessFile
import java.text.SimpleDateFormat
import java.util.Locale

/** Насколько находка важна: ERROR ломает подключение, WARNING — нестабильность. */
enum class Severity { OK, WARNING, ERROR }

/** За какой период «Умная проверка» и модель смотрят лог. */
enum class LogPeriod(val millis: Long?) {
    HOUR(60L * 60 * 1000),
    DAY(24L * 60 * 60 * 1000),
    WEEK(7L * 24 * 60 * 60 * 1000),
    ALL(null);

    fun cutoff(now: Long): Long? = millis?.let { now - it }
}

data class AssistantFinding(
    val severity: Severity,
    val title: String,
    val detail: String,
    val hint: String
)

/**
 * Помощник на правилах: хвост app.log + RuntimeStatus + DataStore.
 * LLM не нужна — только регулярные выражения и сохранённые настройки.
 */
object RulesAssistant {

    private const val TAG = "RulesAssistant"
    private const val LOG_TAIL_BYTES = 200 * 1024
    private const val MAX_FINDINGS = 8
    private const val TRAFFIC_IDLE_MS = 30_000L
    private const val SAMPLE_LIMIT = 200

    private const val CONNECTED_MARK = "[CONNECT] состояние CONNECTED"

    private val AWG_CONNECTION_TYPE = Regex("""\[AWG] подключение: тип=([^,]+)""")
    private val AWG_LAST_TOTAL_SILENT = Regex("""\[AWG] итого upload=\d+, download=0 \(дельта \d+/0\)""")

    private val TRAFFIC_TOTAL =
        Regex("""\[TRAFFIC] итого upload=(\d+), download=(\d+).*?дельта (\d+)/(\d+)""")

    /** Сколько символов лога можно отдать модели (контекст 4096 токенов). */
    private const val LOG_DIAGNOSTICS_CHARS = 4000

    /** Уровни W/E в строке логгера вида "2025-01-01 12:00:00.000 E/Tag: ...". */
    private val ERROR_LEVEL = Regex(" [WE]/")

    private val HWID_PATTERN = Regex(
        "x-hwid-(?:limit|max-devices-reached)|" +
            "hwid.*(?:лимит|limit|превыш|exceed|занят|ban|block|too many)|" +
            "(?:лимит|limit|превыш|exceed|too many).*(?:устройств|device)|" +
            "устройств.*(?:лимит|превыш|макс|too many|limit)",
        RegexOption.IGNORE_CASE
    )

    internal data class LogLine(val time: Long?, val text: String)

    private class Rule(
        val title: String,
        val severity: Severity,
        val hint: String,
        val pattern: Regex
    )

    suspend fun analyze(
        context: Context,
        period: LogPeriod = LogPeriod.ALL
    ): List<AssistantFinding> = withContext(Dispatchers.IO) {
        val ctx = context.applicationContext
        val lines = readLines(ctx, period)

        val dataStore = DataStoreManager(ctx)
        val providers = runCatching { dataStore.loadProviders() }.getOrElse { emptyList() }
        val servers = runCatching { dataStore.loadServers() }.getOrElse { emptyList() }
        val socksPort = runCatching { dataStore.loadSocksPort() }.getOrDefault("10808")

        val findings = mutableListOf<AssistantFinding>()
        val rules = listOf(
            Rule(
                title = "Сеть или узел блокируют TLS",
                severity = Severity.ERROR,
                hint = "Смените группу или узел и проверьте ping-type. " +
                    "Если ошибка повторяется на всех узлах — TLS блокирует сеть оператора.",
                pattern = Regex(
                    "TLS handshake timeout|i/o timeout|connection reset",
                    RegexOption.IGNORE_CASE
                )
            ),
            Rule(
                title = "Не хватает geo-ассетов",
                severity = Severity.ERROR,
                hint = "Обновите подписку и перезапустите подключение. " +
                    "Если не помогло — переустановите приложение: geoip.dat/geosite.dat повреждены.",
                pattern = Regex(
                    "(?:geoip\\.dat|geosite|initCoreEnv).*(?:error|ошибк|failed|not found|не найден|отсутств)|" +
                        "(?:error|ошибк|failed|not found|не найден|отсутств).*(?:geoip\\.dat|geosite|initCoreEnv)",
                    RegexOption.IGNORE_CASE
                )
            ),
            Rule(
                title = "Невалидный конфиг из подписки",
                severity = Severity.ERROR,
                hint = "Обновите подписку. Если ошибка повторяется — отправьте строку из лога в поддержку провайдера.",
                pattern = Regex("config error", RegexOption.IGNORE_CASE)
            ),
            Rule(
                title = "Локальный SOCKS не поднялся",
                severity = Severity.ERROR,
                hint = "Порт $socksPort может быть занят. Перезапустите подключение " +
                    "или смените SOCKS-порт в настройках туннеля.",
                pattern = Regex(
                    "Failed to connect|socks.*(?:занят|error|ошибк|failed|refused)",
                    RegexOption.IGNORE_CASE
                )
            ),
            Rule(
                title = "Проблемы DNS или маршрута",
                severity = Severity.ERROR,
                hint = "Проверьте DNS в настройках туннеля (DoH/локальный DNS), переключите сеть или узел.",
                pattern = Regex(
                    "no route to host|unable to resolve|getaddrinfo|" +
                        "DNS.*(?:ошибк|недоступ|error|failed)",
                    RegexOption.IGNORE_CASE
                )
            ),
            Rule(
                title = "Нестабильный канал",
                severity = Severity.WARNING,
                hint = "Watchdog переподключается из-за отсутствия трафика. " +
                    "Смените узел или группу; watchdog отключается в настройках.",
                pattern = Regex(
                    "\\[WATCHDOG] трафика нет|\\[WATCHDOG] попытки исчерпаны",
                    RegexOption.IGNORE_CASE
                )
            ),
            Rule(
                title = "Ошибка подключения AmneziaWG/Wireguard",
                severity = Severity.ERROR,
                hint = "Проверьте .conf/vpn-ключ, endpoint и разрешение VPN. " +
                    "Если ошибка повторяется — отправьте строку из лога в поддержку провайдера.",
                pattern = Regex(
                    "AmneziaWG: (?:не удалось|в \\.conf нет|VPN не разрешён)|\\[AWG] (?:не удалось определить IP endpoint|ошибка|маршрут .* пропущен|excludeRoute\\(endpoint)",
                    RegexOption.IGNORE_CASE
                )
            )
        )

        for (rule in rules) {
            val matched = lines.filter { rule.pattern.containsMatchIn(it.text) }
            if (matched.isNotEmpty()) {
                findings += AssistantFinding(
                    severity = rule.severity,
                    title = rule.title,
                    detail = matchDetail(matched.size, matched.last().text),
                    hint = rule.hint
                )
            }
        }

        // Лимит устройств: сообщение в логе и/или флаг x-hwid-max-devices-reached в подписке.
        val hwidProviders = providers.filter { it.isParamEnabled(Managed.X_HWID_LIMIT) }
        val hwidMatches = lines.filter { HWID_PATTERN.containsMatchIn(it.text) }
        if (hwidProviders.isNotEmpty() || hwidMatches.isNotEmpty()) {
            val parts = mutableListOf<String>()
            if (hwidProviders.isNotEmpty()) {
                val titles = hwidProviders.joinToString(", ") { it.title.ifBlank { "без названия" } }
                parts += "Провайдер сообщает о лимите устройств: $titles."
            }
            if (hwidMatches.isNotEmpty()) {
                parts += matchDetail(hwidMatches.size, hwidMatches.last().text)
            }
            findings += AssistantFinding(
                severity = Severity.ERROR,
                title = "Лимит устройств у провайдера",
                detail = parts.joinToString(" "),
                hint = "Отвяжите старое устройство в кабинете провайдера или обратитесь в поддержку — " +
                    "новые подключения блокируются лимитом."
            )
        }

        // Туннель поднят, но трафик не менялся дольше 30 с.
        trafficIdleMs(lines, System.currentTimeMillis())?.let { idle ->
            findings += AssistantFinding(
                severity = Severity.WARNING,
                title = "Туннель поднят, но данные не идут",
                detail = "Состояние CONNECTED, трафик не менялся ${idle / 1000} с.",
                hint = "Откройте любой сайт для проверки. Если страницы не грузятся — " +
                    "переподключитесь или смените узел."
            )
        }

        // AmneziaWG/Wireguard: после CONNECTED счётчики растут только на отправку —
        // handshake/ответ сервера не проходит. Ждём несколько тиков, чтобы не ловить старт.
        val awgTraffic = lines.filter { it.text.contains("[AWG] итого") }.takeLast(10)
        if (awgTraffic.size >= 10 && awgTraffic.all { AWG_LAST_TOTAL_SILENT.containsMatchIn(it.text) }) {
            findings += AssistantFinding(
                severity = Severity.WARNING,
                title = "AmneziaWG/Wireguard не получает ответ сервера",
                detail = "За 10 последних тиков трафика download=0. Последняя запись: ${truncate(awgTraffic.last().text)}",
                hint = "Проверьте endpoint, ключи и MTU в конфиге; попробуйте другую сеть или переподключитесь."
            )
        }

        // Ошибка последней попытки подключения (RuntimeStatus).
        if (RuntimeStatus.state.value == ConnState.ERROR) {
            val message = RuntimeStatus.error.value?.takeIf { it.isNotBlank() }
                ?: "состояние ERROR без текста ошибки"
            findings += AssistantFinding(
                severity = Severity.ERROR,
                title = "Ошибка подключения",
                detail = "RuntimeStatus: ${truncate(message)}",
                hint = "Выберите другой узел и повторите подключение; подробности — в журнале."
            )
        }

        if (findings.isEmpty()) {
            findings += AssistantFinding(
                severity = Severity.OK,
                title = "Проблем не найдено",
                detail = summary(providers.size, servers.size, lines),
                hint = "Всё в порядке. Если что-то не работает — смените узел или переподключитесь."
            )
        }

        val result = findings
            .distinctBy { it.title }
            .sortedByDescending { it.severity.ordinal }
            .take(MAX_FINDINGS)
        AppLog.i(TAG, "анализ: строк ${lines.size}, находок ${result.size}")
        result
    }

    /** Строки лога за выбранный период (без служебного UI-лога). */
    private fun readLines(context: Context, period: LogPeriod): List<LogLine> =
        linesWithinPeriod(readLogTail(context), period.cutoff(System.currentTimeMillis()))
            // «Повторное нажатие» — служебный UI-лог, в анализ не идёт.
            .filterNot { it.text.contains("Повторное нажатие", ignoreCase = true) }

    /** null — без ограничения по времени (период «всё»). */
    internal fun linesWithinPeriod(lines: List<LogLine>, cutoff: Long?): List<LogLine> =
        if (cutoff == null) lines else lines.filter { it.time == null || it.time >= cutoff }

    /** Строки W/E вместе с их стектрейсами (строки без времени наследуют предыдущую). */
    internal fun errorLines(lines: List<LogLine>): List<LogLine> {
        val out = mutableListOf<LogLine>()
        var inError = false
        for (line in lines) {
            if (line.time != null) inError = ERROR_LEVEL.containsMatchIn(line.text)
            if (inError) out += line
        }
        return out
    }

    /**
     * Текст лога для модели: за период и, по требованию, только ошибки.
     * Обрезается с конца: свежие записи важнее.
     */
    suspend fun logTextFor(
        context: Context,
        period: LogPeriod,
        errorsOnly: Boolean,
        maxChars: Int = LOG_DIAGNOSTICS_CHARS
    ): String = withContext(Dispatchers.IO) {
        val lines = readLines(context.applicationContext, period)
        val selected = if (errorsOnly) errorLines(lines) else lines
        selected.joinToString("\n") { it.text }.takeLast(maxChars)
    }

    /**
     * Сколько миллисекунд данные не шли, если сейчас CONNECTED.
     * null — состояние не CONNECTED или по логу невозможно понять время.
     */
    private fun trafficIdleMs(lines: List<LogLine>, now: Long): Long? {
        if (RuntimeStatus.state.value != ConnState.CONNECTED) return null

        var connectedAt: Long? = null
        var lastFlowAt: Long? = null
        var prevUp: Long? = null
        var prevDown: Long? = null

        for (line in lines) {
            val time = line.time
            if (time != null && line.text.contains(CONNECTED_MARK)) connectedAt = time

            val match = TRAFFIC_TOTAL.find(line.text) ?: continue
            val up = match.groupValues[1].toLongOrNull() ?: continue
            val down = match.groupValues[2].toLongOrNull() ?: continue
            val deltaUp = match.groupValues[3].toLongOrNull() ?: 0L
            val deltaDown = match.groupValues[4].toLongOrNull() ?: 0L
            if (time == null) continue

            // Трафик шёл: тикер пишет дельту, а на старых сборках — только растущий итог.
            if (deltaUp > 0L || deltaDown > 0L) lastFlowAt = time
            if (prevUp != null && up > prevUp) lastFlowAt = time
            if (prevDown != null && down > prevDown) lastFlowAt = time
            prevUp = up
            prevDown = down
        }

        val since = listOfNotNull(connectedAt, lastFlowAt).maxOrNull() ?: return null
        val idle = now - since
        return idle.takeIf { it > TRAFFIC_IDLE_MS }
    }

    private fun matchDetail(count: Int, lastLine: String): String =
        "Совпадений в логе: $count. Последняя запись: ${truncate(lastLine)}"

    private fun summary(providers: Int, servers: Int, lines: List<LogLine>): String {
        val state = when (RuntimeStatus.state.value) {
            ConnState.DISCONNECTED -> "отключено"
            ConnState.CONNECTING -> "подключение…"
            ConnState.CONNECTED -> "подключено"
            ConnState.ERROR -> "ошибка"
        }
        val lastError = RuntimeStatus.error.value?.takeIf { it.isNotBlank() }
            ?: lines.lastOrNull { it.text.contains(" E/") }?.text
        val awgType = lines.lastOrNull { AWG_CONNECTION_TYPE.containsMatchIn(it.text) }
            ?.let { AWG_CONNECTION_TYPE.find(it.text)?.groupValues?.getOrNull(1)?.trim() }
            ?.takeIf { it.isNotBlank() }
        return buildString {
            append("Состояние: $state. Узлов: $servers, провайдеров: $providers.")
            if (awgType != null) append(" Тип подключения: $awgType.")
            if (lastError != null) append(" Последняя ошибка: ${truncate(lastError, 160)}")
        }
    }

    private fun truncate(text: String, limit: Int = SAMPLE_LIMIT): String {
        val oneLine = text.replace('\n', ' ').trim()
        return if (oneLine.length <= limit) oneLine else oneLine.take(limit - 1) + "…"
    }

    /** Читает последние ~200 КБ app.log; первая (обрезанная) строка отбрасывается. */
    private fun readLogTail(context: Context): List<LogLine> {
        val file = AppLog.logFile(context)
        val length = if (file.isFile) file.length() else 0L
        if (length <= 0L) return emptyList()

        val start = (length - LOG_TAIL_BYTES).coerceAtLeast(0L)
        val bytes = try {
            val buffer = ByteArray((length - start).toInt())
            RandomAccessFile(file, "r").use { raf ->
                raf.seek(start)
                raf.readFully(buffer)
            }
            buffer
        } catch (t: Throwable) {
            AppLog.w(TAG, "не удалось прочитать хвост лога: ${t.message}")
            return emptyList()
        }

        var text = String(bytes, Charsets.UTF_8)
        if (start > 0L) text = text.substringAfter('\n', "")

        val format = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
        return text.lineSequence()
            .filter { it.isNotBlank() }
            .map { line -> LogLine(parseTime(line, format), line) }
            .toList()
    }

    private fun parseTime(line: String, format: SimpleDateFormat): Long? {
        if (line.length < 23) return null
        return runCatching { format.parse(line.substring(0, 23))?.time }.getOrNull()
    }
}
