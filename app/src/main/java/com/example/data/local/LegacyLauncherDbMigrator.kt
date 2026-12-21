package com.example.data.local

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** 从 1.0.1 旧版混合库（papermatrix_launcher.db）提取的纯配置快照（绝不包含聊天记录） */
data class LegacyConfigSnapshot(
    val folders: List<KraftFolderEntity>,
    val folderApps: List<FolderAppCrossRef>
)

/** 旧库迁移决策（纯 Kotlin，便于离线单元测试验证 1.0.1 -> 1.0.2 升级与重试行为） */
sealed class LegacyMigrationPlan {
    /** 已存在事务提交的完成标记，可安全清理残余旧库 */
    data object AlreadyCompletedCleanLegacy : LegacyMigrationPlan()

    /** 旧库无任何有效档案袋，提交完成标记后清理旧库 */
    data object MarkCompletedEmptyLegacy : LegacyMigrationPlan()

    /** 原子写入旧库档案袋/应用归档与完成标记，确认提交后再清理旧库 */
    data class MigrateFoldersAndMarkCompleted(
        val folders: List<KraftFolderEntity>,
        val folderApps: List<FolderAppCrossRef>
    ) : LegacyMigrationPlan()
}

/**
 * 纯 Kotlin 1.0.1 档案袋迁移规划器：
 * 严格以「与迁移数据同事务提交的完成标记 [isMigrationMarkedCompleted]」作为唯一清理判据，
 * 绝不以新库是否有数据（例如默认初始化写入的记录）误判迁移已完成。
 */
object LegacyConfigMigrationPlanner {

    fun plan(
        isMigrationMarkedCompleted: Boolean,
        legacySnapshot: LegacyConfigSnapshot
    ): LegacyMigrationPlan {
        if (isMigrationMarkedCompleted) {
            return LegacyMigrationPlan.AlreadyCompletedCleanLegacy
        }
        val validFolders = legacySnapshot.folders
            .sortedBy { it.sortOrder }
            .filter { it.title.isNotBlank() }
        if (validFolders.isEmpty()) {
            return LegacyMigrationPlan.MarkCompletedEmptyLegacy
        }
        val validFolderIds = validFolders.map { it.id }.toSet()
        val validApps = legacySnapshot.folderApps
            .filter { it.folderId in validFolderIds && it.packageName.isNotBlank() }
            .distinctBy { it.folderId to it.packageName }

        return LegacyMigrationPlan.MigrateFoldersAndMarkCompleted(
            folders = validFolders,
            folderApps = validApps
        )
    }
}

/** 迁移执行结果（显式声明是否允许后续执行默认档案袋初始化） */
enum class LegacyMigrationStatus(val allowDefaultFolderSeeding: Boolean) {
    NO_LEGACY_DB(allowDefaultFolderSeeding = true),
    MIGRATED_AND_CLEANED(allowDefaultFolderSeeding = true),
    ALREADY_COMPLETED_CLEANED_LEGACY(allowDefaultFolderSeeding = true),
    EMPTY_LEGACY_CLEANED(allowDefaultFolderSeeding = true),
    FAILED_PRESERVED_LEGACY(allowDefaultFolderSeeding = false)
}

/** 可测试的迁移读写与事务存储抽象（生产环境对接 Room + SQLite，单测可注入模拟故障与重启重试） */
interface LegacyMigrationStore {
    suspend fun legacyDatabaseExists(): Boolean
    suspend fun readLegacySnapshot(): LegacyConfigSnapshot?
    suspend fun isMigrationMarkedCompleted(): Boolean
    suspend fun commitMigrationAtomically(
        folders: List<KraftFolderEntity>,
        folderApps: List<FolderAppCrossRef>,
        completedAtMillis: Long
    )
    suspend fun cleanupLegacyDatabaseFiles()
}

/**
 * 启动期迁移与默认档案袋初始化协调器（纯 Kotlin，便于直接测试「首次失败、重启后重试」完整启动流程）：
 * - 迁移失败时（[LegacyMigrationStatus.FAILED_PRESERVED_LEGACY]）：
 *   1. 绝不清理旧库 papermatrix_launcher.db；
 *   2. 暂停默认档案袋初始化，避免新库被默认数据污染；
 * - 下次重启重试成功时：
 *   1. 将旧库档案袋、应用归档与迁移完成标记在同一事务内原子提交；
 *   2. 再次核验完成标记已落盘后再清理旧库；
 *   3. 随后才允许进入默认初始化判断（此时新库已有迁移数据，自然跳过默认覆盖）。
 */
object LauncherStartupCoordinator {

    suspend fun runStartupInitialization(
        store: LegacyMigrationStore,
        seedDefaultFoldersIfNeeded: suspend () -> Unit,
        clock: () -> Long = { System.currentTimeMillis() }
    ): LegacyMigrationStatus {
        val status = LegacyLauncherDbMigrator.executeMigration(store = store, clock = clock)
        if (status.allowDefaultFolderSeeding) {
            seedDefaultFoldersIfNeeded()
        }
        return status
    }
}

/**
 * 1.0.1 旧库（papermatrix_launcher.db）到 1.0.2 新配置库（papermatrix_config.db）的一次性安全迁移器：
 * - 仅读取旧库中的 `kraft_folders` 与 `folder_apps` 表，完整保留用户自定义档案袋名称与应用归档；
 * - 严格忽略旧库中的 `cached_messages` 表，不向新配置库写入任何聊天内容；
 * - 在单个 Room 事务内同时写入档案袋、应用归档与完成标记（[MigrationMetaEntity]），
 *   仅在确认该完成标记已持久化提交后才允许删除旧库及其 `-wal` / `-shm` / `-journal` 伴生文件。
 */
object LegacyLauncherDbMigrator {

    val LEGACY_DB_FILES = listOf(
        LauncherConfigDatabase.LEGACY_DB_NAME,
        "${LauncherConfigDatabase.LEGACY_DB_NAME}-wal",
        "${LauncherConfigDatabase.LEGACY_DB_NAME}-shm",
        "${LauncherConfigDatabase.LEGACY_DB_NAME}-journal"
    )

    suspend fun executeMigration(
        store: LegacyMigrationStore,
        clock: () -> Long = { System.currentTimeMillis() }
    ): LegacyMigrationStatus {
        val legacyExists = runCatching { store.legacyDatabaseExists() }.getOrElse {
            return LegacyMigrationStatus.FAILED_PRESERVED_LEGACY
        }
        if (!legacyExists) {
            runCatching { store.cleanupLegacyDatabaseFiles() }
            return LegacyMigrationStatus.NO_LEGACY_DB
        }

        val alreadyMarkedCompleted = runCatching { store.isMigrationMarkedCompleted() }.getOrElse {
            return LegacyMigrationStatus.FAILED_PRESERVED_LEGACY
        }
        if (alreadyMarkedCompleted) {
            // 仅凭已提交的事务完成标记才允许直接清理残余旧库（例如上次提交后、删旧库前进程崩溃）
            runCatching { store.cleanupLegacyDatabaseFiles() }
            return LegacyMigrationStatus.ALREADY_COMPLETED_CLEANED_LEGACY
        }

        val snapshot = runCatching { store.readLegacySnapshot() }.getOrNull()
            ?: return LegacyMigrationStatus.FAILED_PRESERVED_LEGACY

        return when (val plan = LegacyConfigMigrationPlanner.plan(isMigrationMarkedCompleted = false, legacySnapshot = snapshot)) {
            is LegacyMigrationPlan.AlreadyCompletedCleanLegacy -> {
                runCatching { store.cleanupLegacyDatabaseFiles() }
                LegacyMigrationStatus.ALREADY_COMPLETED_CLEANED_LEGACY
            }

            is LegacyMigrationPlan.MarkCompletedEmptyLegacy -> {
                val committed = runCatching {
                    store.commitMigrationAtomically(
                        folders = emptyList(),
                        folderApps = emptyList(),
                        completedAtMillis = clock()
                    )
                    store.isMigrationMarkedCompleted()
                }.getOrDefault(false)

                if (committed) {
                    runCatching { store.cleanupLegacyDatabaseFiles() }
                    LegacyMigrationStatus.EMPTY_LEGACY_CLEANED
                } else {
                    LegacyMigrationStatus.FAILED_PRESERVED_LEGACY
                }
            }

            is LegacyMigrationPlan.MigrateFoldersAndMarkCompleted -> {
                val committed = runCatching {
                    store.commitMigrationAtomically(
                        folders = plan.folders,
                        folderApps = plan.folderApps,
                        completedAtMillis = clock()
                    )
                    store.isMigrationMarkedCompleted()
                }.getOrDefault(false)

                if (committed) {
                    runCatching { store.cleanupLegacyDatabaseFiles() }
                    LegacyMigrationStatus.MIGRATED_AND_CLEANED
                } else {
                    // 事务未确认提交完成标记前，绝不清理旧库
                    LegacyMigrationStatus.FAILED_PRESERVED_LEGACY
                }
            }
        }
    }

    fun createAndroidStore(
        context: Context,
        configDatabase: LauncherConfigDatabase
    ): LegacyMigrationStore = AndroidLegacyMigrationStore(
        appContext = context.applicationContext,
        configDatabase = configDatabase
    )

    suspend fun migrateIfNeeded(
        context: Context,
        configDatabase: LauncherConfigDatabase
    ): LegacyMigrationStatus = withContext(Dispatchers.IO) {
        executeMigration(createAndroidStore(context, configDatabase))
    }

    private class AndroidLegacyMigrationStore(
        private val appContext: Context,
        private val configDatabase: LauncherConfigDatabase
    ) : LegacyMigrationStore {

        private val folderDao = configDatabase.folderDao()
        private val metaDao = configDatabase.migrationMetaDao()

        override suspend fun legacyDatabaseExists(): Boolean = withContext(Dispatchers.IO) {
            appContext.getDatabasePath(LauncherConfigDatabase.LEGACY_DB_NAME).exists()
        }

        override suspend fun readLegacySnapshot(): LegacyConfigSnapshot? = withContext(Dispatchers.IO) {
            val legacyDbFile = appContext.getDatabasePath(LauncherConfigDatabase.LEGACY_DB_NAME)
            if (!legacyDbFile.exists()) return@withContext null
            readLegacyConfigSnapshot(legacyDbFile)
        }

        override suspend fun isMigrationMarkedCompleted(): Boolean = withContext(Dispatchers.IO) {
            metaDao.findByKey(LauncherConfigDatabase.KEY_LEGACY_101_MIGRATION)?.completed == true
        }

        override suspend fun commitMigrationAtomically(
            folders: List<KraftFolderEntity>,
            folderApps: List<FolderAppCrossRef>,
            completedAtMillis: Long
        ) {
            withContext(Dispatchers.IO) {
                configDatabase.withTransaction {
                    if (folders.isNotEmpty()) {
                        folderDao.upsertFolders(folders)
                    }
                    if (folderApps.isNotEmpty()) {
                        folderDao.addAppsToFolders(folderApps)
                    }
                    metaDao.upsert(
                        MigrationMetaEntity(
                            key = LauncherConfigDatabase.KEY_LEGACY_101_MIGRATION,
                            completed = true,
                            completedAtMillis = completedAtMillis
                        )
                    )
                }
            }
        }

        override suspend fun cleanupLegacyDatabaseFiles() {
            withContext(Dispatchers.IO) {
                cleanupLegacyFiles(appContext)
            }
        }
    }

    /** 只读提取旧库中的 kraft_folders 与 folder_apps，严格忽略 cached_messages */
    private fun readLegacyConfigSnapshot(legacyDbFile: File): LegacyConfigSnapshot? {
        return runCatching {
            SQLiteDatabase.openDatabase(
                legacyDbFile.absolutePath,
                null,
                SQLiteDatabase.OPEN_READONLY
            ).use { db ->
                val folders = mutableListOf<KraftFolderEntity>()
                if (tableExists(db, "kraft_folders")) {
                    db.rawQuery(
                        "SELECT id, serialCode, title, sortOrder FROM kraft_folders ORDER BY sortOrder ASC",
                        null
                    ).use { cursor ->
                        val idIdx = cursor.getColumnIndex("id")
                        val serialIdx = cursor.getColumnIndex("serialCode")
                        val titleIdx = cursor.getColumnIndex("title")
                        val sortIdx = cursor.getColumnIndex("sortOrder")
                        while (cursor.moveToNext()) {
                            if (idIdx < 0 || titleIdx < 0) continue
                            val id = cursor.getInt(idIdx)
                            val serial = if (serialIdx >= 0) cursor.getString(serialIdx).orEmpty() else "NO.0$id"
                            val title = cursor.getString(titleIdx).orEmpty().trim()
                            val sortOrder = if (sortIdx >= 0) cursor.getInt(sortIdx) else (id - 1).coerceAtLeast(0)
                            if (title.isNotEmpty()) {
                                folders += KraftFolderEntity(
                                    id = id,
                                    serialCode = serial.ifBlank { "NO.0$id" },
                                    title = title,
                                    sortOrder = sortOrder
                                )
                            }
                        }
                    }
                }

                val folderApps = mutableListOf<FolderAppCrossRef>()
                if (tableExists(db, "folder_apps")) {
                    db.rawQuery(
                        "SELECT folderId, packageName, addedAtMillis FROM folder_apps ORDER BY addedAtMillis ASC",
                        null
                    ).use { cursor ->
                        val folderIdIdx = cursor.getColumnIndex("folderId")
                        val pkgIdx = cursor.getColumnIndex("packageName")
                        val addedIdx = cursor.getColumnIndex("addedAtMillis")
                        while (cursor.moveToNext()) {
                            if (folderIdIdx < 0 || pkgIdx < 0) continue
                            val folderId = cursor.getInt(folderIdIdx)
                            val pkg = cursor.getString(pkgIdx).orEmpty().trim()
                            val addedAt = if (addedIdx >= 0) cursor.getLong(addedIdx) else System.currentTimeMillis()
                            if (pkg.isNotEmpty()) {
                                folderApps += FolderAppCrossRef(
                                    folderId = folderId,
                                    packageName = pkg,
                                    addedAtMillis = addedAt
                                )
                            }
                        }
                    }
                }

                LegacyConfigSnapshot(folders = folders, folderApps = folderApps)
            }
        }.getOrNull()
    }

    private fun tableExists(db: SQLiteDatabase, tableName: String): Boolean {
        return db.rawQuery(
            "SELECT name FROM sqlite_master WHERE type = 'table' AND name = ?",
            arrayOf(tableName)
        ).use { cursor -> cursor.moveToFirst() }
    }

    private fun cleanupLegacyFiles(context: Context) {
        runCatching { context.deleteDatabase(LauncherConfigDatabase.LEGACY_DB_NAME) }
        val baseDir = context.getDatabasePath(LauncherConfigDatabase.LEGACY_DB_NAME).parentFile ?: return
        for (fileName in LEGACY_DB_FILES) {
            runCatching {
                val f = File(baseDir, fileName)
                if (f.exists()) f.delete()
            }
        }
    }
}
