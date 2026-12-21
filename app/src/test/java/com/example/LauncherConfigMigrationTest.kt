package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.FolderAppCrossRef
import com.example.data.local.KraftFolderEntity
import com.example.data.local.LauncherConfigDatabase
import com.example.data.local.LauncherStartupCoordinator
import com.example.data.local.LegacyLauncherDbMigrator
import com.example.data.local.LegacyMigrationStatus
import com.example.data.local.MigrationMetaEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * 覆盖升级回归测试：直接读取上一轮 1.0.2 导出的 LauncherConfigDatabase/1.json 真实结构
 * 创建 v1 配置库（仅含 kraft_folders / folder_apps，无 config_migration_meta），
 * 验证覆盖升级到 v2 时 Room 执行 MIGRATION_1_2 无损建表并完整保留原有档案袋与应用归档。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LauncherConfigMigrationTest {

    @Test
    fun `overwrite upgrade from previous 1_0_2 config db v1 to v2 creates config_migration_meta and preserves folders and apps`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "papermatrix_config_upgrade_test.db"
        context.deleteDatabase(dbName)
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()

        // 1. 直接解析保留的上一轮 1.0.2 v1 schema（1.json）构造真实的 v1 SQLite 数据库
        val appDir = resolveAppModuleDir()
        val v1SchemaFile = File(appDir, "schemas/com.example.data.local.LauncherConfigDatabase/1.json")
        assertTrue("Previous round v1 schema 1.json must exist", v1SchemaFile.exists())

        val v1Root = JSONObject(v1SchemaFile.readText()).getJSONObject("database")
        assertEquals(1, v1Root.getInt("version"))
        assertEquals("b0368f7a05727be7d4da373e561bf17f", v1Root.getString("identityHash"))

        val v1Entities = v1Root.getJSONArray("entities")
        val v1SetupQueries = v1Root.getJSONArray("setupQueries")

        SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { v1Db ->
            for (i in 0 until v1Entities.length()) {
                val entity = v1Entities.getJSONObject(i)
                val tableName = entity.getString("tableName")
                val createSql = entity.getString("createSql").replace("\${TABLE_NAME}", tableName)
                v1Db.execSQL(createSql)
            }
            for (i in 0 until v1SetupQueries.length()) {
                v1Db.execSQL(v1SetupQueries.getString(i))
            }

            // 确认升级前 v1 库中不存在 config_migration_meta 表
            assertFalse(
                "v1 config DB must NOT contain config_migration_meta before migration",
                tableExists(v1Db, "config_migration_meta")
            )

            // 写入上一轮 1.0.2 用户的自定义档案袋与应用归档
            v1Db.execSQL("INSERT INTO `kraft_folders` (`id`, `serialCode`, `title`, `sortOrder`) VALUES (1, 'NO.01', '工作沟通', 0)")
            v1Db.execSQL("INSERT INTO `kraft_folders` (`id`, `serialCode`, `title`, `sortOrder`) VALUES (2, 'NO.02', '摄影与音乐', 1)")
            v1Db.execSQL("INSERT INTO `kraft_folders` (`id`, `serialCode`, `title`, `sortOrder`) VALUES (3, 'NO.03', '日常效率', 2)")
            v1Db.execSQL("INSERT INTO `folder_apps` (`folderId`, `packageName`, `addedAtMillis`) VALUES (1, 'com.tencent.mm', 1001)")
            v1Db.execSQL("INSERT INTO `folder_apps` (`folderId`, `packageName`, `addedAtMillis`) VALUES (2, 'com.spotify.music', 1002)")
            v1Db.version = 1
        }

        // 2. 使用新版 LauncherConfigDatabase（version = 2 + MIGRATION_1_2，无破坏性回退）直接打开该文件
        val upgradedDb = Room.databaseBuilder(
            context,
            LauncherConfigDatabase::class.java,
            dbName
        )
            .addMigrations(LauncherConfigDatabase.MIGRATION_1_2)
            .allowMainThreadQueries()
            .build()

        try {
            val folders = upgradedDb.folderDao().observeFolders().first()
            val folderApps = upgradedDb.folderDao().observeFolderApps().first()

            // 验证原有档案袋与应用归档 100% 无损保留
            assertEquals(
                listOf(
                    KraftFolderEntity(id = 1, serialCode = "NO.01", title = "工作沟通", sortOrder = 0),
                    KraftFolderEntity(id = 2, serialCode = "NO.02", title = "摄影与音乐", sortOrder = 1),
                    KraftFolderEntity(id = 3, serialCode = "NO.03", title = "日常效率", sortOrder = 2)
                ),
                folders
            )
            assertEquals(
                listOf(
                    FolderAppCrossRef(folderId = 1, packageName = "com.tencent.mm", addedAtMillis = 1001L),
                    FolderAppCrossRef(folderId = 2, packageName = "com.spotify.music", addedAtMillis = 1002L)
                ),
                folderApps
            )

            // 验证 Room 数据库版本号已升至 2 且 room_master_table 哈希已更新为 v2
            val openDb = upgradedDb.openHelper.readableDatabase
            assertEquals(2, openDb.version)
            assertTrue(
                "config_migration_meta must exist after MIGRATION_1_2",
                openDb.query("SELECT name FROM sqlite_master WHERE type = 'table' AND name = 'config_migration_meta'").use { it.moveToFirst() }
            )
            val masterHash = openDb.query("SELECT identity_hash FROM room_master_table WHERE id = 42").use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
            assertEquals("a309654f5eb33204ce3a2645bae72333", masterHash)

            // 验证新建的 config_migration_meta 表可正常读写
            assertNull(upgradedDb.migrationMetaDao().findByKey(LauncherConfigDatabase.KEY_LEGACY_101_MIGRATION))
            upgradedDb.migrationMetaDao().upsert(
                MigrationMetaEntity(
                    key = LauncherConfigDatabase.KEY_LEGACY_101_MIGRATION,
                    completed = true,
                    completedAtMillis = 123456L
                )
            )
            val savedMeta = upgradedDb.migrationMetaDao().findByKey(LauncherConfigDatabase.KEY_LEGACY_101_MIGRATION)
            assertNotNull(savedMeta)
            assertTrue(savedMeta!!.completed)
            assertEquals(123456L, savedMeta.completedAtMillis)

            // 验证覆盖升级后走真实启动流程不会用默认档案袋覆盖既有用户归档
            val store = LegacyLauncherDbMigrator.createAndroidStore(context, upgradedDb)
            val startupStatus = LauncherStartupCoordinator.runStartupInitialization(
                store = store,
                seedDefaultFoldersIfNeeded = {
                    if (upgradedDb.folderDao().folderCount() == 0) {
                        upgradedDb.folderDao().upsertFolders(
                            listOf(KraftFolderEntity(id = 1, serialCode = "NO.01", title = "默认社交通讯", sortOrder = 0))
                        )
                    }
                }
            )
            assertEquals(LegacyMigrationStatus.NO_LEGACY_DB, startupStatus)
            assertEquals(
                listOf("工作沟通", "摄影与音乐", "日常效率"),
                upgradedDb.folderDao().observeFolders().first().map { it.title }
            )
        } finally {
            upgradedDb.close()
            context.deleteDatabase(dbName)
        }
    }

    private fun tableExists(db: SQLiteDatabase, tableName: String): Boolean {
        return db.rawQuery(
            "SELECT name FROM sqlite_master WHERE type = 'table' AND name = ?",
            arrayOf(tableName)
        ).use { it.moveToFirst() }
    }

    private fun resolveAppModuleDir(): File {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        return if (File(cwd, "src/main/AndroidManifest.xml").exists()) {
            cwd
        } else {
            File(cwd, "app")
        }
    }
}
