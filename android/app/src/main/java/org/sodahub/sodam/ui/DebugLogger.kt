package org.sodahub.sodam.ui

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class DebugLogLevel(val tag: String) {
    Info("INFO"),
    Warn("WARN"),
    Error("ERROR"),
}

data class DebugLogEntry(
    val timestampMs: Long,
    val level: DebugLogLevel,
    val tag: String,
    val message: String,
) {
    fun formatLine(): String {
        val time = SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date(timestampMs))
        return "[$time][${level.tag}][$tag] $message"
    }
}

/**
 * 本地脱敏运行日志管理器：
 * - 开启开关后同步写入内存环形队列（供调试页实时展示）和私有日志文件 `filesDir/logs/sodam-debug.log`；
 * - 强制对 Cookie / Token / 签名等敏感字段做掩码替换，不落盘凭据原文。
 */
internal object DebugLogger {
    private const val MAX_MEMORY_ENTRIES = 500
    private const val MAX_LOG_FILE_BYTES = 1_500_000L

    private val lock = Any()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val buffer = ArrayDeque<DebugLogEntry>(MAX_MEMORY_ENTRIES)
    private val entriesState = MutableStateFlow<List<DebugLogEntry>>(emptyList())
    val entriesFlow: StateFlow<List<DebugLogEntry>> = entriesState

    @Volatile
    var enabled: Boolean = false
        private set

    @Volatile
    private var logFile: File? = null

    @Volatile
    private var prevLogFile: File? = null

    private val sensitiveHeaderRegex = Regex(
        """(?i)(cookie|set-cookie|authorization)\s*[:=]\s*([^\r\n]+)""",
    )
    private val sensitivePairRegex = Regex(
        """(?i)\b(SESSDATA|bili_jct|sessionid|sessionid_ss|sid_guard|sid_tt|odin_tt|token|msToken|X-Bogus|w_rid|key)=([^;\s&"']+)""",
    )

    fun init(context: Context, initialEnabled: Boolean) {
        val dir = File(context.applicationContext.filesDir, "logs")
        val target = File(dir, "sodam-debug.log")
        val prev = File(dir, "sodam-debug.prev.log")
        logFile = target
        prevLogFile = prev
        enabled = initialEnabled

        scope.launch {
            if (target.isFile) {
                val tailLines = runCatching {
                    target.readLines().takeLast(200)
                }.getOrDefault(emptyList())
                val restored = tailLines.mapNotNull { parseSavedLine(it) }
                synchronized(lock) {
                    if (buffer.isEmpty() && restored.isNotEmpty()) {
                        buffer.addAll(restored.takeLast(MAX_MEMORY_ENTRIES))
                        entriesState.value = buffer.toList()
                    }
                }
            }
        }
    }

    fun setLoggingEnabled(enable: Boolean) {
        val wasEnabled = enabled
        enabled = enable
        if (!wasEnabled && enable) {
            i("DebugLogger", "本地调试日志记录已开启")
        } else if (wasEnabled && !enable) {
            appendInternal(DebugLogLevel.Info, "DebugLogger", "本地调试日志记录已关闭", forceWrite = true)
        }
    }

    fun i(tag: String, message: String) = append(DebugLogLevel.Info, tag, message)

    fun w(tag: String, message: String, error: Throwable? = null) {
        val suffix = error?.let { " | ${it::class.java.simpleName}: ${it.message.orEmpty()}" }.orEmpty()
        append(DebugLogLevel.Warn, tag, "$message$suffix")
    }

    fun e(tag: String, message: String, error: Throwable? = null) {
        val suffix = error?.let {
            "\n${it.stackTraceToString().lineSequence().take(8).joinToString("\n")}"
        }.orEmpty()
        append(DebugLogLevel.Error, tag, "$message$suffix")
    }

    fun clear() {
        synchronized(lock) {
            buffer.clear()
            entriesState.value = emptyList()
        }
        scope.launch {
            runCatching { logFile?.delete() }
            runCatching { prevLogFile?.delete() }
        }
    }

    fun sanitize(raw: String): String {
        var out = sensitiveHeaderRegex.replace(raw) { mr ->
            "${mr.groupValues[1]}: [REDACTED]"
        }
        out = sensitivePairRegex.replace(out) { mr ->
            "${mr.groupValues[1]}=[REDACTED]"
        }
        return out
    }

    fun shareLogs(context: Context): Result<Unit> = runCatching {
        val dir = File(context.filesDir, "logs").apply { mkdirs() }
        val exportFile = File(dir, "sodam-debug-export.log")
        val content = buildExportText()
        exportFile.writeText(content)
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            exportFile,
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "SodaM Mobile 调试日志")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, "导出调试日志").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }

    fun buildExportText(): String {
        val file = logFile
        val diskText = if (file != null && file.isFile) {
            runCatching { file.readText() }.getOrDefault("")
        } else {
            ""
        }
        if (diskText.isNotBlank()) return diskText
        val mem = synchronized(lock) { buffer.toList() }
        if (mem.isEmpty()) return "# 暂无日志记录\n"
        return mem.joinToString("\n") { it.formatLine() } + "\n"
    }

    private fun append(level: DebugLogLevel, tag: String, message: String) {
        if (!enabled) return
        appendInternal(level, tag, message, forceWrite = false)
    }

    private fun appendInternal(
        level: DebugLogLevel,
        tag: String,
        message: String,
        forceWrite: Boolean,
    ) {
        if (!enabled && !forceWrite) return
        val safeMsg = sanitize(message)
        val entry = DebugLogEntry(
            timestampMs = System.currentTimeMillis(),
            level = level,
            tag = tag,
            message = safeMsg,
        )
        synchronized(lock) {
            if (buffer.size >= MAX_MEMORY_ENTRIES) buffer.removeFirst()
            buffer.addLast(entry)
            entriesState.value = buffer.toList()
        }
        val line = "${entry.formatLine()}\n"
        scope.launch {
            writeLineToDisk(line)
        }
    }

    private fun writeLineToDisk(line: String) {
        val target = logFile ?: return
        runCatching {
            target.parentFile?.mkdirs()
            if (target.isFile && target.length() > MAX_LOG_FILE_BYTES) {
                val prev = prevLogFile
                if (prev != null) {
                    if (prev.isFile) prev.delete()
                    target.renameTo(prev)
                } else {
                    target.delete()
                }
            }
            target.appendText(line)
        }
    }

    private fun parseSavedLine(line: String): DebugLogEntry? {
        if (line.isBlank()) return null
        val match = Regex("""^\[([^\]]+)]\[(INFO|WARN|ERROR)]\[([^\]]+)]\s*(.*)$""").matchEntire(line)
            ?: return DebugLogEntry(System.currentTimeMillis(), DebugLogLevel.Info, "Log", line)
        val level = DebugLogLevel.entries.firstOrNull { it.tag == match.groupValues[2] } ?: DebugLogLevel.Info
        return DebugLogEntry(
            timestampMs = System.currentTimeMillis(),
            level = level,
            tag = match.groupValues[3],
            message = match.groupValues[4],
        )
    }
}
