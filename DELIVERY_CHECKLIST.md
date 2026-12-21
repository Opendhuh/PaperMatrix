# 《纸阵桌面》1.0.2（第二轮整改）交付验收清单

- **版本信息**：`versionName = "1.0.2"` / `versionCode = 3`
- **包名**：`com.aistudio.papermatrix.krmvqx`
- **工具链**：JDK 21 · Android SDK 36.1 · AGP 9.1.1 · Gradle Wrapper 9.3.1

---

## 一、第二轮整改四项必须事项 + 建议修复项逐项对照

| 验收项目 | 源码实现与关键模块 | 自动化单测覆盖（`PaperMatrixAcceptanceUnitTest`） | 真机 / 洁净机复核项 |
| :--- | :--- | :--- | :--- |
| **1. 快捷回复收件人（会话与回复动作绑定 + 重选待选态）** | `ReplyTargetBinding` + `LiveReplyTargetSnapshot`（绑定 `notificationKey`、`channel`、`conversationKey`、`sender`、`replyActionToken`）；`QuickReplySessionController.releasePinnedTarget` 进入 `isAwaitingRecipientSelection = true` 待选择态（清空收件人、禁用发送、不自动选最新来信），仅用户显式点选 `selectTarget` 后才恢复 `canSend`；`HomeDeckPage` 在待选态禁用发送按钮并展示引导提示 | 新增「不同会话复用同一 `notificationKey`」「回复动作变更」及「点击重选会话按钮实际调用路径进入待选态并等待显式点选」回归用例 | 聊天应用复用通知标识推送新联系人后，点「重选会话」确认发送按钮保持禁用、草稿未丢失且未自动选中新联系人；点选具体联系人后方可发送。 |
| **2. 锁定后的全局提示（无姓名文案）** | `PrivacyRedactionPolicy.globalQuickReplyBanner` / `globalQuickReplySendBanner` / `globalQuickReplyAwaitingSelectionBanner` 统一返回无联系人姓名、无正文、无草稿的全局提示文案；会话详情仅在解锁后的卡片 2 内部提示条展示，锁定时不进入 UI 与无障碍语义树 | 穷举所有 `ReplyValidationResult`、`RemoteInputSendResult` 与待选提示校验全局提示条不含联系人姓名、消息正文或草稿文本 | 在快捷回复成功/失败全局提示条显示期间触发息屏锁或超时锁，开启 TalkBack 检查锁定后界面与无障碍语义树均无任何联系人姓名。 |
| **3. 旧版 1.0.1 聊天缓存备份排除、无损迁移重试与 1.0.2 配置库 v1→v2 覆盖升级** | 新建独立配置库 `papermatrix_config.db`（Room v2，保留上一轮 `LauncherConfigDatabase/1.json` 并导出 `2.json`，注册 `MIGRATION_1_2` 仅增量创建 `config_migration_meta` 以无损保留原有档案袋与应用归档）；`LauncherStartupCoordinator` 与 `LegacyLauncherDbMigrator` 在同一 Room 事务内原子提交档案袋、应用归档与完成标记，仅核验完成标记落盘后才清理旧库；迁移失败时暂停默认初始化并保留旧库等待重启重试；`backup_rules.xml` 与 `data_extraction_rules.xml` 白名单仅允许 `papermatrix_config.db*` 与 `file/datastore/`，自安装起排除旧库与新聊天缓存库 | 新增 `LauncherConfigMigrationTest`（直接基于 `1.json` 构造上一轮 1.0.2 v1 配置库并验证 `MIGRATION_1_2` 覆盖升级后档案袋/应用归档完好且 `config_migration_meta` 可正常读写）；新增「首次迁移失败暂停默认初始化、保留旧库、重启后重试成功提交完成标记再清理旧库」回归用例；校验 `1.json` 与 `2.json` 快照及新旧备份规则 XML | 分别验证（1）从上一轮 1.0.2 覆盖安装后档案袋与应用归档完整保留；（2）模拟 1.0.1 升级后首次迁移失败再重启，确认旧库未提前删除、默认档案袋未覆盖用户归档，重启成功后完整迁移并清理旧库。 |
| **4. 源码包构建与平台边界说明** | `README.md` 已移除不准确的 `debug.keystore.base64` 随包说明，写明实际工具链 **JDK 21 · Android SDK 36.1 · AGP 9.1.1 · Gradle 9.3.1** 与可执行的一行 `keytool` / 本地改用 AGP 默认签名步骤 | 离线运行 `:app:testDebugUnitTest` 全部通过 | **平台边界说明**：AI Studio 导出 ZIP 由平台服务端统一打包（会剥离 `gradlew` 执行位与 `debug.keystore*`），且托管工作区硬性规则禁止改动 `app/build.gradle.kts` 中的 `signingConfigs` / `buildTypes.debug.signingConfig`。如需对外分发免配置 ZIP，请在本地仓库对导出包执行 `chmod +x gradlew` 并按需移除 `debug` 的固定签名行后重新打包 ZIP。 |
| **5. 建议项：自定义封面原子保存** | 新增 `CoverFileStorage.persistAtomically`（写临时文件 + `flush`/`fd.sync` + 校验非空 + 备份原封面 + 失败回滚）；`SystemMediaBridge.saveCustomCoverFromUri` 返回 `CustomCoverSaveResult`（`Saved` / `DecodeFailed` / `PersistFailed`）；`LauncherViewModel.importCustomMusicCover` 仅在确认写盘成功后更新界面与提示，失败时保留原封面并明确提示 | 新增 `custom cover atomic storage` 单元测试，模拟写盘返回 false 与抛出异常两种失败场景，验证原封面字节 100% 完好且无临时残留 | 选择损坏/不可读图片或存储空间不足时验证保留原封面且提示失败，正常图片保存成功后更新封面。 |

---

## 二、第一轮整改保留验证摘要

- **隐私遮蔽（Android 11 & Android 16）**：进程启动默认锁定；折叠露边态与展开态三种样式（硫酸纸 / 点阵马赛克 / ASCII 涂黑）均只渲染纯占位内容并清除 TalkBack 读屏语义。
- **音乐封面加载容错**：协议白名单、2 MB 下载体积硬上限、4 秒超时、防像素炸弹尺寸校验、60 秒失败冷却回退默认封面。
- **通知去重与重连同步**：入库前移至 `PaperNotificationListenerService`，支持去重、同会话原地更新、复用 `notificationKey` 区分不同会话与 `onListenerConnected` 同步。
- **天气定位与隐私披露**：默认手选城市「北京」，明确披露 Open-Meteo 与 IP 定位服务域名，撤销定位权限或切回手动城市自动清理旧坐标。
