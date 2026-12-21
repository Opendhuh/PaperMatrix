package com.example.system

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.Process
import android.os.SystemClock
import android.util.AtomicFile
import com.example.BuildConfig
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

private fun stamp(time: Long) = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.US).format(Date(time))

/** Only called on the single journal worker. Crash records have their own independent file. */
internal class JournalFiles(val directory: File, private val limit: Int = 64 * 1024) {
    private val active = File(directory, "events.txt")
    private val previous = File(directory, "previous.txt")
    private val fatal = AtomicFile(File(directory, "last-crash.txt"))

    fun append(line: String) {
        directory.mkdirs()
        val bytes = (line + "\n").toByteArray()
        if (active.length() + bytes.size > limit && active.exists()) {
            if (!active.renameTo(previous)) throw IOException("journal rotation failed")
        }
        active.appendBytes(bytes)
    }

    fun timeline() = listOf(previous, active).filter { it.isFile }.joinToString("") { it.readText() }

    // Exception messages and suppressed exception payloads can contain notification text or URIs.
    fun recordCrash(thread: Thread, error: Throwable) {
        directory.mkdirs()
        val report = buildString {
            appendLine("${stamp(System.currentTimeMillis())} v${BuildConfig.VERSION_NAME} pid=${Process.myPid()} threadId=${thread.id}")
            var cause: Throwable? = error
            repeat(4) {
                val current = cause ?: return@buildString
                appendLine(current.javaClass.name)
                current.stackTrace.take(18).forEach { appendLine("  at $it") }
                cause = current.cause
            }
        }.take(12000)
        val stream = fatal.startWrite()
        try {
            stream.write(report.toByteArray())
            fatal.finishWrite(stream)
        } catch (e: Throwable) {
            fatal.failWrite(stream)
            throw e
        }
    }

    fun crashReport() = try {
        fatal.openRead().bufferedReader().use { it.readText() }
    } catch (_: java.io.FileNotFoundException) {
        "暂无记录"
    }
}

class RunJournal(private val context: Context) {
    private val files = JournalFiles(File(context.noBackupFilesDir, "run-journal"))
    private val worker = Executors.newSingleThreadExecutor { job ->
        Thread(job, "PaperMatrix-journal").apply { isDaemon = true }
    }
    private val dispatcher = worker.asCoroutineDispatcher()
    @Volatile private var storageError: String? = null

    fun event(message: String) {
        val wall = System.currentTimeMillis()
        val uptime = SystemClock.elapsedRealtime()
        val pid = Process.myPid()
        worker.execute {
            try {
                files.append("${stamp(wall)} +${uptime}ms pid=$pid $message")
            } catch (e: Exception) {
                storageError = e.javaClass.simpleName
            }
        }
    }

    fun installCrashRecorder() {
        val previous = Thread.getDefaultUncaughtExceptionHandler() ?: return
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                files.recordCrash(thread, error)
            } catch (_: Throwable) {
                // The platform handler must still receive the original error, even on disk-full/OOM.
            } finally {
                previous.uncaughtException(thread, error)
            }
        }
    }

    suspend fun report(preview: Boolean = false): String = withContext(dispatcher) {
        val status = runCatching { HomeLauncher.read(context).summary() }.getOrElse { "无法读取" }
        val events = files.timeline().trimEnd()
        buildString {
            appendLine("纸阵桌面 ${BuildConfig.VERSION_NAME} · 运行日志与错误报告")
            appendLine("${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("生成时间 ${stamp(System.currentTimeMillis())}")
            appendLine("当前桌面 $status")
            appendLine("系统进程退出记录（由新到旧）")
            appendLine(exitHistory())
            appendLine("最近一次未捕获异常")
            appendLine(files.crashReport())
            storageError?.let { appendLine("运行日志写入失败：$it") }
            appendLine(if (preview) "最近 45 条事件（导出可查看完整留存记录）" else "事件时间线（按写入顺序，+ 为开机后毫秒）")
            appendLine(if (preview) events.lines().takeLast(45).joinToString("\n") else events)
        }
    }

    private fun exitHistory(): String {
        if (Build.VERSION.SDK_INT < 30) return "当前 Android 版本不支持"
        val manager = context.getSystemService(ActivityManager::class.java) ?: return "系统服务不可用"
        return try {
            manager.getHistoricalProcessExitReasons(context.packageName, 0, 8).joinToString("\n") { info ->
                val reason = when (info.reason) {
                    ApplicationExitInfo.REASON_CRASH -> "应用崩溃"
                    ApplicationExitInfo.REASON_CRASH_NATIVE -> "原生崩溃"
                    ApplicationExitInfo.REASON_ANR -> "无响应"
                    ApplicationExitInfo.REASON_LOW_MEMORY -> "内存不足"
                    ApplicationExitInfo.REASON_USER_REQUESTED -> "用户请求"
                    ApplicationExitInfo.REASON_SIGNALED -> "收到信号"
                    ApplicationExitInfo.REASON_EXIT_SELF -> "自行退出"
                    else -> "其他系统原因"
                }
                "${stamp(info.timestamp)} pid=${info.pid} $reason (reason=${info.reason}, status=${info.status})"
            }.ifEmpty { "暂无记录" }
        } catch (e: RuntimeException) { "无法读取（${e.javaClass.simpleName}）" }
    }
}

internal fun HomeStatus.summary() =
    "role=${roleHeld?.toString() ?: "unknown"} resolved=${resolvedPackage ?: "unknown"}"
