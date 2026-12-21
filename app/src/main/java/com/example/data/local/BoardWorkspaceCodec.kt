package com.example.data.local

import com.example.data.model.BoardWidgetItem
import com.example.data.model.BoardWidgetKind
import com.example.data.model.BoardWorkspaceState
import com.example.data.model.LauncherPageConfig
import com.example.data.model.LauncherPageType
import com.example.data.model.PolaroidRenderMode
import com.example.data.model.PunchWidgetMode
import com.example.data.model.ReceiptTodoItem
import com.example.data.model.WidgetGridSize

/**
 * 纯 Kotlin 零依赖的活页工作区 JSON 编解码器（同时兼容 Android 运行时与纯 JVM 单元测试）。
 * 负责持久化存储所有活页页面（顺序、名称、Home 首页指定）及全部贴板组件（含 4 款原创组件数据与第三方 AppWidget 装裱配置）。
 */
object BoardWorkspaceCodec {

    fun encode(state: BoardWorkspaceState): String {
        val sb = StringBuilder(1024)
        sb.append('{')
        sb.append("\"defaultHomePageId\":").append(quote(state.defaultHomePageId)).append(',')
        sb.append("\"pages\":[")
        state.pages.forEachIndexed { idx, page ->
            if (idx > 0) sb.append(',')
            sb.append('{')
            sb.append("\"id\":").append(quote(page.id)).append(',')
            sb.append("\"type\":").append(quote(page.type.name)).append(',')
            sb.append("\"title\":").append(quote(page.title)).append(',')
            sb.append("\"shortTabLabel\":").append(quote(page.shortTabLabel))
            sb.append('}')
        }
        sb.append("],\"widgets\":[")
        state.widgets.forEachIndexed { idx, w ->
            if (idx > 0) sb.append(',')
            sb.append('{')
            sb.append("\"id\":").append(quote(w.id)).append(',')
            sb.append("\"pageId\":").append(quote(w.pageId)).append(',')
            sb.append("\"kind\":").append(quote(w.kind.name)).append(',')
            sb.append("\"size\":").append(quote(w.size.name)).append(',')
            sb.append("\"sortOrder\":").append(w.sortOrder).append(',')
            sb.append("\"receiptTitle\":").append(quote(w.receiptTitle)).append(',')
            sb.append("\"receiptArchivedCount\":").append(w.receiptArchivedCount).append(',')
            sb.append("\"receiptItems\":[")
            w.receiptItems.forEachIndexed { rIdx, item ->
                if (rIdx > 0) sb.append(',')
                sb.append('{')
                sb.append("\"id\":").append(quote(item.id)).append(',')
                sb.append("\"text\":").append(quote(item.text)).append(',')
                sb.append("\"checked\":").append(item.checked)
                sb.append('}')
            }
            sb.append("],")
            sb.append("\"punchMode\":").append(quote(w.punchMode.name)).append(',')
            sb.append("\"punchHabitTitle\":").append(quote(w.punchHabitTitle)).append(',')
            sb.append("\"punchedDates\":[")
            w.punchedDates.forEachIndexed { dIdx, d ->
                if (dIdx > 0) sb.append(',')
                sb.append(quote(d))
            }
            sb.append("],")
            sb.append("\"countdownTitle\":").append(quote(w.countdownTitle)).append(',')
            sb.append("\"countdownTargetDate\":").append(quote(w.countdownTargetDate)).append(',')
            sb.append("\"polaroidPhotoFileName\":").append(quote(w.polaroidPhotoFileName)).append(',')
            sb.append("\"polaroidRenderMode\":").append(quote(w.polaroidRenderMode.name)).append(',')
            sb.append("\"polaroidCaption\":").append(quote(w.polaroidCaption)).append(',')
            sb.append("\"appWidgetId\":").append(w.appWidgetId).append(',')
            sb.append("\"providerPackage\":").append(quote(w.providerPackage)).append(',')
            sb.append("\"providerClassName\":").append(quote(w.providerClassName)).append(',')
            sb.append("\"providerLabel\":").append(quote(w.providerLabel)).append(',')
            sb.append("\"printFrameEnabled\":").append(w.printFrameEnabled).append(',')
            sb.append("\"printFrameDesaturate\":").append(w.printFrameDesaturate)
            sb.append('}')
        }
        sb.append("]}")
        return sb.toString()
    }

    fun decode(raw: String?): BoardWorkspaceState {
        if (raw.isNullOrBlank()) return BoardWorkspaceState()
        return runCatching {
            val root = MiniJsonParser(raw).parseObject() ?: return BoardWorkspaceState()
            val parsedPages = (root["pages"] as? List<*>)?.mapNotNull { entry ->
                val obj = entry as? Map<*, *> ?: return@mapNotNull null
                val id = obj["id"] as? String ?: return@mapNotNull null
                val typeName = obj["type"] as? String ?: return@mapNotNull null
                val type = runCatching { LauncherPageType.valueOf(typeName) }.getOrNull() ?: return@mapNotNull null
                val title = (obj["title"] as? String).orEmpty().ifBlank { defaultTitleFor(type) }
                val shortTab = (obj["shortTabLabel"] as? String).orEmpty().ifBlank { defaultShortLabelFor(type, title) }
                LauncherPageConfig(id = id, type = type, title = title, shortTabLabel = shortTab)
            }.orEmpty()

            // 确保内置 DIR / DECK / FILE 三页始终存在，避免异常数据导致核心页面缺失
            val normalizedPages = ensureBuiltInPages(parsedPages)
            val validPageIds = normalizedPages.map { it.id }.toSet()
            val rawHomeId = root["defaultHomePageId"] as? String
            val safeHomeId = if (rawHomeId != null && rawHomeId in validPageIds) {
                rawHomeId
            } else {
                BoardWorkspaceState.PAGE_ID_DECK
            }

            val parsedWidgets = (root["widgets"] as? List<*>)?.mapNotNull { entry ->
                val obj = entry as? Map<*, *> ?: return@mapNotNull null
                val id = obj["id"] as? String ?: return@mapNotNull null
                val pageId = obj["pageId"] as? String ?: return@mapNotNull null
                if (pageId !in validPageIds) return@mapNotNull null
                val kindName = obj["kind"] as? String ?: return@mapNotNull null
                val kind = runCatching { BoardWidgetKind.valueOf(kindName) }.getOrNull() ?: return@mapNotNull null
                val size = (obj["size"] as? String)?.let { runCatching { WidgetGridSize.valueOf(it) }.getOrNull() }
                    ?: kind.defaultSize
                val sortOrder = (obj["sortOrder"] as? Number)?.toInt() ?: 0

                val receiptItems = (obj["receiptItems"] as? List<*>)?.mapNotNull { rEntry ->
                    val rObj = rEntry as? Map<*, *> ?: return@mapNotNull null
                    val rId = rObj["id"] as? String ?: return@mapNotNull null
                    val rText = rObj["text"] as? String ?: return@mapNotNull null
                    val rChecked = rObj["checked"] as? Boolean ?: false
                    ReceiptTodoItem(id = rId, text = rText, checked = rChecked)
                }.orEmpty()

                val punchedDates = (obj["punchedDates"] as? List<*>)
                    ?.mapNotNull { it as? String }
                    ?.filter { it.isNotBlank() }
                    ?.distinct()
                    .orEmpty()

                BoardWidgetItem(
                    id = id,
                    pageId = pageId,
                    kind = kind,
                    size = size,
                    sortOrder = sortOrder,
                    receiptTitle = (obj["receiptTitle"] as? String).orEmpty().ifBlank { "DAILY RECEIPT" },
                    receiptItems = receiptItems,
                    receiptArchivedCount = (obj["receiptArchivedCount"] as? Number)?.toInt() ?: 0,
                    punchMode = (obj["punchMode"] as? String)?.let { runCatching { PunchWidgetMode.valueOf(it) }.getOrNull() }
                        ?: PunchWidgetMode.YEAR_DOTS,
                    punchHabitTitle = (obj["punchHabitTitle"] as? String).orEmpty().ifBlank { "DAILY HABIT" },
                    punchedDates = punchedDates,
                    countdownTitle = (obj["countdownTitle"] as? String).orEmpty(),
                    countdownTargetDate = (obj["countdownTargetDate"] as? String).orEmpty(),
                    polaroidPhotoFileName = (obj["polaroidPhotoFileName"] as? String).orEmpty(),
                    polaroidRenderMode = (obj["polaroidRenderMode"] as? String)?.let {
                        runCatching { PolaroidRenderMode.valueOf(it) }.getOrNull()
                    } ?: PolaroidRenderMode.HALFTONE,
                    polaroidCaption = (obj["polaroidCaption"] as? String).orEmpty().ifBlank { "PAPERMATRIX // INSTANT FILM" },
                    appWidgetId = (obj["appWidgetId"] as? Number)?.toInt() ?: -1,
                    providerPackage = (obj["providerPackage"] as? String).orEmpty(),
                    providerClassName = (obj["providerClassName"] as? String).orEmpty(),
                    providerLabel = (obj["providerLabel"] as? String).orEmpty(),
                    printFrameEnabled = obj["printFrameEnabled"] as? Boolean ?: true,
                    printFrameDesaturate = obj["printFrameDesaturate"] as? Boolean ?: true
                )
            }.orEmpty()

            BoardWorkspaceState(
                pages = normalizedPages,
                defaultHomePageId = safeHomeId,
                widgets = parsedWidgets
            )
        }.getOrElse { BoardWorkspaceState() }
    }

    fun ensureBuiltInPages(pages: List<LauncherPageConfig>): List<LauncherPageConfig> {
        val defaults = BoardWorkspaceState.defaultPages()
        if (pages.isEmpty()) return defaults
        val result = pages.distinctBy { it.id }.toMutableList()
        for (builtIn in defaults) {
            if (result.none { it.id == builtIn.id }) {
                result.add(builtIn)
            }
        }
        return result
    }

    private fun defaultTitleFor(type: LauncherPageType): String = when (type) {
        LauncherPageType.ALL_APPS_DIR -> "应用总目录"
        LauncherPageType.HOME_DECK -> "铜版纸叠卡"
        LauncherPageType.KRAFT_ARCHIVE -> "牛皮纸档案袋"
        LauncherPageType.GRID_BOARD -> "方格贴板"
    }

    private fun defaultShortLabelFor(type: LauncherPageType, title: String): String = when (type) {
        LauncherPageType.ALL_APPS_DIR -> "DIR"
        LauncherPageType.HOME_DECK -> "DECK"
        LauncherPageType.KRAFT_ARCHIVE -> "FILE"
        LauncherPageType.GRID_BOARD -> title.take(6).uppercase()
    }

    private fun quote(value: String): String {
        val sb = StringBuilder(value.length + 2)
        sb.append('"')
        for (ch in value) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> {
                    if (ch.code < 0x20) {
                        sb.append(String.format("\\u%04x", ch.code))
                    } else {
                        sb.append(ch)
                    }
                }
            }
        }
        sb.append('"')
        return sb.toString()
    }

    /** 轻量级纯 Kotlin JSON 解析器（仅解析受控的本地配置文件） */
    private class MiniJsonParser(private val src: String) {
        private var pos = 0

        fun parseObject(): Map<String, Any?>? {
            skipWs()
            if (peek() != '{') return null
            pos++ // '{'
            val map = LinkedHashMap<String, Any?>()
            skipWs()
            if (peek() == '}') {
                pos++
                return map
            }
            while (pos < src.length) {
                skipWs()
                val key = parseString() ?: return null
                skipWs()
                if (peek() != ':') return null
                pos++
                val value = parseValue()
                map[key] = value
                skipWs()
                when (peek()) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return map
                    }
                    else -> return null
                }
            }
            return null
        }

        private fun parseArray(): List<Any?>? {
            skipWs()
            if (peek() != '[') return null
            pos++ // '['
            val list = ArrayList<Any?>()
            skipWs()
            if (peek() == ']') {
                pos++
                return list
            }
            while (pos < src.length) {
                list.add(parseValue())
                skipWs()
                when (peek()) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return list
                    }
                    else -> return null
                }
            }
            return null
        }

        private fun parseValue(): Any? {
            skipWs()
            return when (peek()) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> if (src.startsWith("true", pos)) {
                    pos += 4; true
                } else null
                'f' -> if (src.startsWith("false", pos)) {
                    pos += 5; false
                } else null
                'n' -> if (src.startsWith("null", pos)) {
                    pos += 4; null
                } else null
                else -> parseNumber()
            }
        }

        private fun parseString(): String? {
            skipWs()
            if (peek() != '"') return null
            pos++ // '"'
            val sb = StringBuilder()
            while (pos < src.length) {
                val c = src[pos++]
                if (c == '"') return sb.toString()
                if (c == '\\') {
                    if (pos >= src.length) return null
                    when (val esc = src[pos++]) {
                        '"' -> sb.append('"')
                        '\\' -> sb.append('\\')
                        '/' -> sb.append('/')
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            if (pos + 4 > src.length) return null
                            val hex = src.substring(pos, pos + 4)
                            sb.append(hex.toInt(16).toChar())
                            pos += 4
                        }
                        else -> sb.append(esc)
                    }
                } else {
                    sb.append(c)
                }
            }
            return null
        }

        private fun parseNumber(): Number? {
            val start = pos
            if (peek() == '-') pos++
            while (pos < src.length && src[pos].isDigit()) pos++
            var isFloat = false
            if (peek() == '.') {
                isFloat = true
                pos++
                while (pos < src.length && src[pos].isDigit()) pos++
            }
            if (peek() == 'e' || peek() == 'E') {
                isFloat = true
                pos++
                if (peek() == '+' || peek() == '-') pos++
                while (pos < src.length && src[pos].isDigit()) pos++
            }
            val token = src.substring(start, pos)
            if (token.isEmpty()) return null
            return if (isFloat) token.toDoubleOrNull() else token.toLongOrNull()
        }

        private fun skipWs() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
        }

        private fun peek(): Char? = if (pos < src.length) src[pos] else null
    }
}
