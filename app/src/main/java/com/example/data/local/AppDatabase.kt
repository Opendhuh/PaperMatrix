package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.execSQL
import kotlinx.coroutines.flow.Flow

/**
 * 本地轻量缓存的 QQ / 微信通知回执表（独立存储于 papermatrix_chat_cache.db）。
 * 该数据库已在 backup_rules.xml 与 data_extraction_rules.xml 中显式排除，不参与云备份及设备迁移。
 */
@Entity(
    tableName = "cached_messages",
    indices = [
        Index(value = ["notificationKey"]),
        Index(value = ["timestampMillis"])
    ]
)
data class CachedMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val notificationKey: String,
    val channelPackage: String,
    val sender: String,
    val content: String,
    val timestampMillis: Long,
    val isOutgoing: Boolean = false,
    val isUnread: Boolean = true,
    val isSimulated: Boolean = false
)

/**
 * 牛皮纸档案袋实体表（默认 NO.01 ~ NO.03，可自定义重命名）。
 * 存储于独立用户配置库 papermatrix_config.db，与旧版混合库及聊天缓存彻底隔离。
 */
@Entity(tableName = "kraft_folders")
data class KraftFolderEntity(
    @PrimaryKey val id: Int,
    val serialCode: String,
    val title: String,
    val sortOrder: Int
)

/**
 * 档案袋与本机已安装应用包名的多对多映射表（存储于 papermatrix_config.db）。
 */
@Entity(
    tableName = "folder_apps",
    primaryKeys = ["folderId", "packageName"]
)
data class FolderAppCrossRef(
    val folderId: Int,
    val packageName: String,
    val addedAtMillis: Long = System.currentTimeMillis()
)

/**
 * 配置库迁移完成标记表（与迁移后的档案袋/应用归档数据在同一事务内原子提交）：
 * 仅当此表中的迁移完成标记已落盘提交时，才允许清理 1.0.1 旧库 papermatrix_launcher.db，
 * 杜绝因默认初始化或中途失败导致误删旧库与用户归档丢失。
 */
@Entity(tableName = "config_migration_meta")
data class MigrationMetaEntity(
    @PrimaryKey val key: String,
    val completed: Boolean,
    val completedAtMillis: Long
)

@Dao
interface MessageDao {
    @Query("SELECT * FROM cached_messages WHERE isSimulated = 0 ORDER BY timestampMillis DESC, id DESC LIMIT 40")
    fun observeRecentMessages(): Flow<List<CachedMessageEntity>>

    @Query(
        "SELECT * FROM cached_messages " +
            "WHERE notificationKey = :key AND sender = :sender AND isOutgoing = 0 AND isSimulated = 0 " +
            "ORDER BY timestampMillis DESC, id DESC LIMIT 1"
    )
    suspend fun findLatestIncomingByKeyAndSender(key: String, sender: String): CachedMessageEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(entity: CachedMessageEntity): Long

    @Query(
        "UPDATE cached_messages " +
            "SET sender = :sender, content = :content, timestampMillis = :timestampMillis, isUnread = :isUnread " +
            "WHERE id = :id"
    )
    suspend fun updateIncomingMessage(
        id: Long,
        sender: String,
        content: String,
        timestampMillis: Long,
        isUnread: Boolean
    )

    @Query("UPDATE cached_messages SET isUnread = 0 WHERE isUnread = 1")
    suspend fun markAllRead()

    @Query("UPDATE cached_messages SET isUnread = 0 WHERE notificationKey = :key")
    suspend fun markConversationRead(key: String)

    @Query("DELETE FROM cached_messages WHERE isSimulated = 1")
    suspend fun deleteSimulatedMessages()

    @Query("DELETE FROM cached_messages WHERE id NOT IN (SELECT id FROM cached_messages ORDER BY timestampMillis DESC, id DESC LIMIT 60)")
    suspend fun trimOldMessages()

    @Query("DELETE FROM cached_messages")
    suspend fun clearAll()
}

@Dao
interface FolderDao {
    @Query("SELECT * FROM kraft_folders ORDER BY sortOrder ASC")
    fun observeFolders(): Flow<List<KraftFolderEntity>>

    @Query("SELECT * FROM folder_apps ORDER BY addedAtMillis ASC")
    fun observeFolderApps(): Flow<List<FolderAppCrossRef>>

    @Query("SELECT COUNT(*) FROM kraft_folders")
    suspend fun folderCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFolders(folders: List<KraftFolderEntity>)

    @Query("UPDATE kraft_folders SET title = :newTitle WHERE id = :folderId")
    suspend fun renameFolder(folderId: Int, newTitle: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addAppToFolder(crossRef: FolderAppCrossRef)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addAppsToFolders(crossRefs: List<FolderAppCrossRef>)

    @Query("DELETE FROM folder_apps WHERE folderId = :folderId AND packageName = :packageName")
    suspend fun removeAppFromFolder(folderId: Int, packageName: String)
}

@Dao
interface MigrationMetaDao {
    @Query("SELECT * FROM config_migration_meta WHERE `key` = :key LIMIT 1")
    suspend fun findByKey(key: String): MigrationMetaEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(meta: MigrationMetaEntity)
}

/**
 * 全新独立桌面用户配置数据库（papermatrix_config.db）：
 * - 仅存放牛皮纸档案袋、应用归档映射及事务内迁移完成标记，从未包含任何聊天记录表；
 * - 旧版 1.0.1 混合库（papermatrix_launcher.db）从安装起即被备份规则排除，
 *   并在首次启动时通过 [LegacyLauncherDbMigrator] 将档案袋与归档应用连同完成标记原子迁移至此新库。
 * - 启用 Schema 导出且禁止破坏性删表迁移。
 */
@Database(
    entities = [
        KraftFolderEntity::class,
        FolderAppCrossRef::class,
        MigrationMetaEntity::class
    ],
    version = 2,
    exportSchema = true
)
abstract class LauncherConfigDatabase : RoomDatabase() {
    abstract fun folderDao(): FolderDao
    abstract fun migrationMetaDao(): MigrationMetaDao

    companion object {
        const val DB_NAME = "papermatrix_config.db"
        const val LEGACY_DB_NAME = "papermatrix_launcher.db"
        const val KEY_LEGACY_101_MIGRATION = "legacy_papermatrix_launcher_db_v1"

        const val CREATE_CONFIG_MIGRATION_META_SQL =
            "CREATE TABLE IF NOT EXISTS `config_migration_meta` (`key` TEXT NOT NULL, `completed` INTEGER NOT NULL, `completedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`key`))"

        /**
         * 上一轮 1.0.2 配置库（v1：仅含 kraft_folders、folder_apps）到 v2 的无损覆盖升级迁移：
         * 仅增量创建 config_migration_meta，完整保留用户既有档案袋名称与应用归档映射。
         */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(CREATE_CONFIG_MIGRATION_META_SQL)
            }

            override fun migrate(connection: SQLiteConnection) {
                connection.execSQL(CREATE_CONFIG_MIGRATION_META_SQL)
            }
        }

        @Volatile
        private var instance: LauncherConfigDatabase? = null

        fun getInstance(context: Context): LauncherConfigDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    LauncherConfigDatabase::class.java,
                    DB_NAME
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { instance = it }
            }
        }
    }
}

/**
 * 聊天通知回执独立缓存数据库（papermatrix_chat_cache.db）：
 * 与用户配置库物理分离，并在新旧 Android 备份规则中完全排除，不随云备份或换机迁移恢复。
 */
@Database(
    entities = [
        CachedMessageEntity::class
    ],
    version = 1,
    exportSchema = true
)
abstract class ChatCacheDatabase : RoomDatabase() {
    abstract fun messageDao(): MessageDao

    companion object {
        const val DB_NAME = "papermatrix_chat_cache.db"

        @Volatile
        private var instance: ChatCacheDatabase? = null

        fun getInstance(context: Context): ChatCacheDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    ChatCacheDatabase::class.java,
                    DB_NAME
                )
                    .build()
                    .also { instance = it }
            }
        }
    }
}
