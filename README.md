# 纸阵桌面 (PaperMatrix)

**纸阵桌面 (PaperMatrix)** 是一款基于 **Kotlin + Jetpack Compose** 构建的 Android 系统桌面启动器（Launcher），声明了 `CATEGORY_HOME` 与 `CATEGORY_DEFAULT` Intent Filter，可直接设为系统默认主屏幕。应用将「高克重铜版纸材质」「哑光牛皮纸档案袋」「点阵 / 半调（Dot-Matrix / Halftone）」与「等宽 ASCII 字符美学」融为一体。

- **应用名**：纸阵桌面
- **Application ID**：`com.aistudio.papermatrix.krmvqx`
- **当前版本**：`1.0.2`（`versionCode = 3`）
- **支持系统**：Android 7.0+（`minSdk = 24`，`targetSdk = 36`，`compileSdk = 36.1`）

---

## 一、核心架构与三页横向交互

桌面采用 `HorizontalPager(initialPage = 1)` 三页居中架构，默认打开停靠在中页（铜版首屏）：

```text
[ Page 0: 左滑页 ]          [ Page 1: 默认首屏 ]          [ Page 2: 右滑页 ]
全部应用 ASCII 总目录   <->  三张铜版纸阶梯叠卡 + Dock  <->  牛皮纸档案袋整理套件
  • 顶部即时搜索栏             • 卡片1: 点阵时钟+世界地图+天气    • NO.01 // 社交通讯
  • 右侧 A-Z 拖拽索引条        • 卡片2: QQ/微信回执+隐私遮蔽     • NO.02 // 影音游戏
  • 长按归档/固定 Dock         • 卡片3: 声纹印版音乐卡           • NO.03 // 效率工具
                              • 底部极简 4 入口自定义 Dock
```

### 1. 首屏（中页）：三层阶梯铜版纸叠卡
由物理叠卡引擎 `SteppedThreeCardDeck` 驱动，支持点击下层露边或上下滑动以弹簧阻尼动效将任意卡片抽至顶层，底层两张卡片保留克制微倾角与可交互露边区：

- **卡片 1（NO.01 // 时空点阵 + 联网天气）**：
  - 自定义点阵数字时钟与矢量光栅采样 116×52 高精度印刷半调世界地图（实时计算太阳直射经度呈现昼夜网点明暗与定位脉冲点）。
  - 接入免费免 Key 的 **Open-Meteo**（`https://api.open-meteo.com`）实时气象与逐小时预报，含 30 分钟本地缓存与断网降级保留。
  - **默认使用手动城市（北京）**，不会在首次启动时静默发起定位或 IP 推断；仅在用户主动切换为「自动定位」时才启用系统定位或公开 IP 定位兜底。
- **卡片 2（NO.02 // QQ · 微信真实通知回执 + 隐私遮蔽）**：
  - 由 `PaperNotificationListenerService` 直接持久化真实微信（`com.tencent.mm`）与 QQ（`com.tencent.mobileqq`）通知到独立聊天缓存库，支持去重、原地更新、不同会话复用同一 `notificationKey` 隔离与服务重连同步。
  - **快捷回复收件人与回复动作双重绑定**：开始编辑或点选会话时，将草稿绑定至具体会话（`conversationKey` + 发送人）与回复动作指纹（`replyActionToken`）；即使聊天应用对不同会话复用同一个 `notificationKey` 或更新回复动作，发送前及发送瞬间均会拦截发送、完整保留草稿，并在解锁后的卡片内提示用户重新选择会话或打开原应用。点击「重选会话 / 重选」后会进入**待选择收件人状态**（清空当前收件人并禁用发送，绝不自动选中最新来信），仅当用户明确点选目标联系人后才重新启用发送。
  - **严格隐私遮蔽与全局无姓名提示（兼容 Android 11–16 与读屏服务）**：
    - 应用进程重启后默认锁定；锁定态在折叠露边与展开态下均只渲染纯占位内容（硫酸纸 / 点阵马赛克 / ASCII 机密涂黑三种样式均不将真实发送人、正文或草稿渲染进界面或 TalkBack 语义树），并停用快捷回复输入与发送。
    - 快捷回复成功、失败或拦截的**全局提示条统一使用无联系人姓名文案**，会话详情仅在解锁后的消息卡内展示，即使提示条正在显示时触发息屏锁或超时锁，界面与无障碍语义中均无联系人姓名。
- **卡片 3（NO.03 // 声纹印版音乐卡）**：
  - 通过 `MediaSessionManager` 读取活跃第三方音乐播放器曲目、播放进度与封面，并支持通过系统 Android Photo Picker（零存储权限）自定义导入本地封面。
  - **封面加载容错与原子落盘保存**：严格校验 URI 协议白名单、2 MB 下载体积上限、4 秒超时、防像素炸弹尺寸校验与 60 秒失败冷却；自定义封面写入私有目录时采用临时文件刷盘 + 原封面备份回滚机制，仅确认文件落盘成功后才更新界面，失败时保留原封面并明确提示用户。
- **底部 4 入口 Dock**：默认「电话、相机、浏览器、桌面设置」，长按任意格位可替换为本机任意已安装应用或恢复默认。

### 2. 右滑页（牛皮纸档案袋整理套件）
- 三只带错位凸耳标签、封口压痕虚线与纤维颗粒材质的哑光牛皮纸档案袋，支持自定义重命名与本机 App 增删。
- 露边袋口直达前 3 个常用 App；展开态支持「第三方图标 14×14 单色点阵化」与「纯 ASCII 等宽标签」一键切换。

### 3. 左滑页（全部应用 ASCII 总目录）
- 基于 `<queries>`（`ACTION_MAIN` + `CATEGORY_LAUNCHER`）读取本机可启动应用，按中英文首字母 A–Z 排序，配即时搜索栏与右侧拖拽索引条，长按可归档至档案袋或固定至 Dock。

---

## 二、数据存储隔离与隐私说明

### 1. 全新配置库隔离、1.0.1 无损迁移与备份白名单
- **新版用户配置库（`papermatrix_config.db`，Room v2，保留 `1.json` 并导出 `2.json`，含 `MIGRATION_1_2` 无损升级）**：仅存放牛皮纸档案袋、应用归档映射及事务内迁移完成标记（`config_migration_meta`），从未包含聊天记录表；从上一轮 1.0.2（v1）覆盖安装时仅增量创建 `config_migration_meta`，完整保留原有档案袋与应用归档。
- **独立聊天缓存库（`papermatrix_chat_cache.db`，Room v1，已导出 schema）**：独立存放微信/QQ 通知缓存与已发快捷回复记录。
- **1.0.1 旧库（`papermatrix_launcher.db`）升级无损迁移与失败重试**：
  - `backup_rules.xml`（Android 11 及以下）与 `data_extraction_rules.xml`（Android 12+ 的 `<cloud-backup>` 与 `<device-transfer>`）均采用**白名单策略**，仅允许备份 `papermatrix_config.db`（含 `-wal`/`-shm`）与 `file/datastore/`，并**自安装起（含首次启动迁移前）即显式排除**：
    - 旧版 1.0.1 混合库 `papermatrix_launcher.db` 及其 `-wal` / `-shm` / `-journal`；
    - 新版聊天缓存库 `papermatrix_chat_cache.db` 及其 `-wal` / `-shm` / `-journal`；
    - 本地天气定位缓存 `papermatrix_live_weather_cache.xml`。
  - 首次启动 1.0.2 时，`LauncherStartupCoordinator` 与 `LegacyLauncherDbMigrator` 会在同一 Room 事务内将旧库 `kraft_folders` 与 `folder_apps` 连同迁移完成标记原子提交至 `papermatrix_config.db`（严格跳过 `cached_messages`），仅在确认完成标记落盘后才清理旧库；若首次迁移失败，启动流程会立即**暂停默认档案袋初始化并保留旧库**，待下次重启自动重试。

### 2. 联网与定位隐私披露
- **天气数据**：仅将当前选定城市或授权定位经纬度发送至 **Open-Meteo**（`api.open-meteo.com`）获取实时天气与预报。
- **自动定位（默认关闭，需用户主动选择）**：
  - 若已授予 `ACCESS_COARSE_LOCATION` / `ACCESS_FINE_LOCATION`，优先使用 Android 系统定位与地理编码；
  - 若用户主动选择了「自动定位」但未授予定位权限，会请求免 Key 公开 IP 定位服务（`ipwho.is` / `get.geojs.io` / `ipapi.co`）推断城市与坐标。
  - 切回手动城市或撤销系统定位权限时，自动清理本地缓存的历史定位坐标。

---

## 三、构建环境与源码包构建说明

### 1. 实际构建工具链版本
- **JDK**：JDK 21（推荐 Eclipse Temurin / Adoptium 21）
- **Android SDK**：**Android SDK 36.1**（`compileSdk { version = release(36) { minorApiLevel = 1 } }`，`targetSdk = 36`，`minSdk = 24`）
- **Android Gradle Plugin (AGP)**：**9.1.1**（见 `gradle/libs.versions.toml`）
- **Gradle Wrapper**：**Gradle 9.3.1**（仓库根目录已包含 `gradlew`、`gradlew.bat`、`gradle/wrapper/gradle-wrapper.jar` 与 `gradle/wrapper/gradle-wrapper.properties`）

### 2. 从 AI Studio 导出的源码 ZIP 本地构建说明

> **平台打包边界说明**：AI Studio 导出 ZIP 时会自动剔除 `debug.keystore` / `debug.keystore.base64` 且不保留脚本 Unix 执行位，且托管工作区受平台规则约束必须保留 `app/build.gradle.kts` 中既有 `signingConfigs` 配置以确保流式模拟器签名兼容。因此解压导出包后请按以下任一方式构建：

```bash
# 1. 确保环境变量指向已安装 Android SDK 36.1（platforms;android-36.1）的目录
export ANDROID_SDK_ROOT=/path/to/Android/Sdk

# 2. 恢复 gradlew 可执行权限
chmod +x gradlew

# 3. 准备调试签名（二选一）：
#    方式 A（无需改动 build.gradle.kts，一行生成标准 Android Debug Keystore）：
keytool -genkeypair -noprompt -keystore debug.keystore -storepass android -keypass android \
  -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 \
  -dname "CN=Android Debug,O=Android,C=US"
#    方式 B（独立本地仓库改用 AGP 默认调试签名）：
#    在 app/build.gradle.kts 的 buildTypes.debug 中注释或移除 `signingConfig = signingConfigs.getByName("debugConfig")`。

# 4. 构建 Debug APK 并运行全部离线 JVM 单元测试
./gradlew :app:assembleDebug :app:testDebugUnitTest
```

构建产物位置：`app/build/outputs/apk/debug/app-debug.apk`。

---

## 四、印刷材质系统与工程模块

### 4 套预设印刷主题
1. **哑粉白铜版（默认）**：`#F4F2EC / #E8E4DA / #DCD8CE` · 油墨 `#1A1A1A` · 专色 `#D9381E` · 原色牛皮纸
2. **覆膜黑卡**：`#18191C / #222428 / #2C2F35` · 油墨 `#ECEAE4` · 专色 `#E88B38` · 深焙炭褐牛皮纸
3. **灰粉印刷志**：`#DFCBC7 / #ECE6DF / #CED6DC` · 油墨 `#1F1B1A` · 专色 `#A62C2B` · 浅麦牛皮纸
4. **三原色专版**：`#0F6BAE / #F4C94E / #A8242D` · 单卡自适应高对比黑白油墨 · 经典牛皮纸

### 核心模块速览

| 模块路径 | 核心职责 |
| :--- | :--- |
| `data/model/` | 领域与状态模型（`LauncherModels.kt`）及默认城市坐标库（`OfflineWeatherCatalog.kt`） |
| `data/local/` | 新配置库 `LauncherConfigDatabase`（`papermatrix_config.db`）、旧库迁移器 `LegacyLauncherDbMigrator`、聊天缓存库 `ChatCacheDatabase`、`ChatReceiptRepository`、`PreferencesRepository` |
| `system/` | `PaperNotificationListenerService`、`NotificationBridge`、`QuickReplySessionController`、`CoverImageLoader`（含 `CoverFileStorage`）、`SystemMediaBridge`、`LiveWeatherService`、`AppInventoryManager`、`PaperTiltSensor` |
| `viewmodel/` | `LauncherViewModel` 统一编排启动迁移、三卡状态、隐私自动锁、实时气象、音乐与档案袋操作 |
| `ui/theme/` | 4 套印刷主题令牌（`PrintTheme.kt`）与本地打包字体 `JetBrains Mono` / `Space Grotesk` |
| `ui/components/` | 铜版/牛皮材质修饰器、点阵时钟/矢量半调世界地图/天气/半调封面/严格隐私遮蔽渲染器与三卡堆叠引擎 |
| `ui/screens/` | `PaperMatrixApp`、`HomeDeckPage`、`KraftArchivePage`、`AllAppsAsciiPage`、`SettingsSheet` |
| `app/schemas/` | Room 导出结构快照（`LauncherConfigDatabase/1.json`、`2.json` 与 `ChatCacheDatabase/1.json`） |
| `app/src/test/` | 整改验收核心单元测试（`PaperMatrixAcceptanceUnitTest.kt`、`LauncherConfigMigrationTest.kt`） |

更多逐项验收对照与真机测试清单请参阅 [`DELIVERY_CHECKLIST.md`](./DELIVERY_CHECKLIST.md)。
