package com.example.data.model

import androidx.compose.runtime.Immutable

/** 活页桌面页面类型 */
enum class LauncherPageType {
    /** 左滑默认页：全部应用 ASCII 总目录 */
    ALL_APPS_DIR,

    /** 默认首屏页：三张微倾角铜版纸叠卡 + 底部 Dock */
    HOME_DECK,

    /** 右滑默认页：牛皮纸档案袋整理套件 */
    KRAFT_ARCHIVE,

    /** 用户可自由增删改排序的自定义建筑方格贴板页 */
    GRID_BOARD
}

/** 活页单页配置（内置三页与任意数量自定义方格贴板页统一管理） */
@Immutable
data class LauncherPageConfig(
    val id: String,
    val type: LauncherPageType,
    val title: String,
    val shortTabLabel: String
) {
    val isBuiltIn: Boolean get() = type != LauncherPageType.GRID_BOARD
}

/** 方格贴板页组件网格尺寸 */
enum class WidgetGridSize(
    val colSpan: Int,
    val rowSpan: Int,
    val label: String,
    val minWidthDp: Int,
    val minHeightDp: Int
) {
    SIZE_2X2(colSpan = 2, rowSpan = 2, label = "2×2", minWidthDp = 156, minHeightDp = 158),
    SIZE_4X2(colSpan = 4, rowSpan = 2, label = "4×2", minWidthDp = 328, minHeightDp = 166),
    SIZE_4X4(colSpan = 4, rowSpan = 4, label = "4×4", minWidthDp = 328, minHeightDp = 324);

    fun nextSize(): WidgetGridSize = when (this) {
        SIZE_2X2 -> SIZE_4X2
        SIZE_4X2 -> SIZE_4X4
        SIZE_4X4 -> SIZE_2X2
    }
}

/** 方格贴板页支持的组件类型（4 款内置原创印刷组件 + Android 原生第三方小组件） */
enum class BoardWidgetKind(
    val displayName: String,
    val code: String,
    val subtitle: String,
    val defaultSize: WidgetGridSize
) {
    THERMAL_RECEIPT(
        displayName = "热敏小票便签",
        code = "RCPT.01",
        subtitle = "锯齿撕边 · 等宽待办 · 撕掉归档",
        defaultSize = WidgetGridSize.SIZE_4X2
    ),
    PUNCH_YEAR_DOTS(
        displayName = "打孔打卡 & 年度点阵",
        code = "PNCH.02",
        subtitle = "365 点阵年进度 / 工业考勤打孔",
        defaultSize = WidgetGridSize.SIZE_4X2
    ),
    ASCII_TELEMETRY(
        displayName = "ASCII 硬件状态仪",
        code = "TELE.03",
        subtitle = "真实电量 · 内存 · 存储纯字符进度条",
        defaultSize = WidgetGridSize.SIZE_4X2
    ),
    HALFTONE_POLAROID(
        displayName = "半调 / ASCII 拍立得",
        code = "FILM.04",
        subtitle = "原图 / 半调 / ASCII / 胶片黑白 + 配文",
        defaultSize = WidgetGridSize.SIZE_4X4
    ),
    SYSTEM_APP_WIDGET(
        displayName = "系统第三方小组件",
        code = "EXT.APP",
        subtitle = "原生 AppWidgetHost · 可选印刷装裱框",
        defaultSize = WidgetGridSize.SIZE_4X2
    )
}

/** 热敏小票便签单条待办项 */
@Immutable
data class ReceiptTodoItem(
    val id: String,
    val text: String,
    val checked: Boolean = false
)

/** 打孔打卡 & 年度点阵显示模式 */
enum class PunchWidgetMode(val label: String, val code: String) {
    YEAR_DOTS("年度点阵", "YEAR.365"),
    PUNCH_CARD("打孔打卡", "PUNCH.28")
}

/** 拍立得相框 4 种实时渲染模式 */
enum class PolaroidRenderMode(val label: String, val code: String) {
    ORIGINAL("原图", "ORIG"),
    HALFTONE("高密半调", "HLFT"),
    ASCII("高精 ASCII", "ASCII"),
    FILM_BW("胶片黑白", "B&W");

    fun next(): PolaroidRenderMode {
        val all = entries
        return all[(all.indexOf(this) + 1) % all.size]
    }
}

/** 方格贴板页中的单个持久化组件项 */
@Immutable
data class BoardWidgetItem(
    val id: String,
    val pageId: String,
    val kind: BoardWidgetKind,
    val size: WidgetGridSize = kind.defaultSize,
    val sortOrder: Int = 0,
    // ---- ① 热敏小票便签 ----
    val receiptTitle: String = "DAILY RECEIPT",
    val receiptItems: List<ReceiptTodoItem> = emptyList(),
    val receiptArchivedCount: Int = 0,
    // ---- ② 打孔打卡 & 年度点阵 ----
    val punchMode: PunchWidgetMode = PunchWidgetMode.YEAR_DOTS,
    val punchHabitTitle: String = "DAILY HABIT",
    /** 已打孔日期集合，格式 yyyy-MM-dd */
    val punchedDates: List<String> = emptyList(),
    /** 可选自定义倒数日名称（为空时展示今年 365 天进度） */
    val countdownTitle: String = "",
    /** 可选自定义倒数日目标日期，格式 yyyy-MM-dd */
    val countdownTargetDate: String = "",
    // ---- ④ 拍立得相框 ----
    val polaroidPhotoFileName: String = "",
    val polaroidRenderMode: PolaroidRenderMode = PolaroidRenderMode.HALFTONE,
    val polaroidCaption: String = "PAPERMATRIX // INSTANT FILM",
    // ---- ⑤ 第三方原生 AppWidget ----
    val appWidgetId: Int = -1,
    val providerPackage: String = "",
    val providerClassName: String = "",
    val providerLabel: String = "",
    val printFrameEnabled: Boolean = true,
    val printFrameDesaturate: Boolean = true
)

/** 活页桌面完整工作区持久化状态 */
@Immutable
data class BoardWorkspaceState(
    val pages: List<LauncherPageConfig> = defaultPages(),
    val defaultHomePageId: String = PAGE_ID_DECK,
    val widgets: List<BoardWidgetItem> = emptyList()
) {
    fun homePageIndex(): Int {
        val idx = pages.indexOfFirst { it.id == defaultHomePageId }
        return if (idx >= 0) idx else pages.indexOfFirst { it.id == PAGE_ID_DECK }.coerceAtLeast(0)
    }

    fun widgetsForPage(pageId: String): List<BoardWidgetItem> =
        widgets.filter { it.pageId == pageId }.sortedBy { it.sortOrder }

    companion object {
        const val PAGE_ID_DIR = "page_dir"
        const val PAGE_ID_DECK = "page_deck"
        const val PAGE_ID_FILE = "page_file"

        fun defaultPages(): List<LauncherPageConfig> = listOf(
            LauncherPageConfig(
                id = PAGE_ID_DIR,
                type = LauncherPageType.ALL_APPS_DIR,
                title = "应用总目录",
                shortTabLabel = "DIR"
            ),
            LauncherPageConfig(
                id = PAGE_ID_DECK,
                type = LauncherPageType.HOME_DECK,
                title = "铜版纸叠卡",
                shortTabLabel = "DECK"
            ),
            LauncherPageConfig(
                id = PAGE_ID_FILE,
                type = LauncherPageType.KRAFT_ARCHIVE,
                title = "牛皮纸档案袋",
                shortTabLabel = "FILE"
            )
        )
    }
}

/** 系统实时硬件状态快照（供 ASCII 硬件状态仪渲染） */
@Immutable
data class SystemTelemetrySnapshot(
    val batteryPercent: Int = 0,
    val isCharging: Boolean = false,
    val chargeSourceLabel: String = "BAT",
    val batteryTempC: Float = 0f,
    val usedMemBytes: Long = 0L,
    val totalMemBytes: Long = 1L,
    val freeStorageBytes: Long = 0L,
    val totalStorageBytes: Long = 1L,
    val deviceModel: String = "ANDROID",
    val updatedAtMillis: Long = 0L
) {
    val memUsedPercent: Int
        get() = if (totalMemBytes <= 0L) 0 else ((usedMemBytes * 100L) / totalMemBytes).toInt().coerceIn(0, 100)

    val storageUsedPercent: Int
        get() = if (totalStorageBytes <= 0L) 0 else (((totalStorageBytes - freeStorageBytes) * 100L) / totalStorageBytes).toInt().coerceIn(0, 100)
}
