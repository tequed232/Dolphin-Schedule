# Dolphin Next 升级基线

审计日期为 2026-12-07（新加坡时间）。远端 `main` 为 `8320939c573c44b9f11db070dd790399af3d9479`，版本为 1.6.1。[PR #10](https://github.com/tequed232/Dolphin-Schedule/pull/10) 的头提交为 `9d1b1f1ab01b0647132ff0e6e8f90e198241b0f4`，相比 `main` 新增一份设计文档。工作区附件 ZIP 的 212 个文件与提交树一致，Windows 批处理脚本的换行遵循仓库 `.gitattributes`。

仓库基线内没有 `AGENTS.md`。新增文件按 [源码准入与目录规范](source-policy.md) 逐路径登记。APK、试验性报告和本地签名配置放在忽略目录。`com.dolphin.schedule`、最低 API 26、发行签名和现有备份格式是跨阶段兼容约束。

## 构建基线

| 项目 | 版本 |
| --- | --- |
| Gradle / AGP | 8.13 / 8.13.0 |
| Kotlin / Compose 编译插件 | 2.0.21 / 2.0.21 |
| Java / Android SDK | JDK、JVM target 17，compile/target 36，min 26 |
| Compose BOM / Activity Compose | 2025.04.01 / 1.10.1 |
| Lifecycle Compose / WebKit | 2.8.7 / 1.12.1 |
| AndroidX Core / ExifInterface | 1.15.0 / 1.4.2 |
| SheetJS / JUnit / AndroidX JUnit | 0.20.3 / 4.13.2 / 1.2.1 |

`settings.gradle.kts` 只包含 Android 的 `:app`，并集中声明依赖仓库。`app/build.gradle.kts` 将发行版与 `.debug` 区分，构建前生成许可和 Excel 解码器资源，设备测试另由 Node 生成工作簿夹具。现有 JUnit 覆盖课表、作息、拖放规则、Diff、教务合并、文件导入与编解码。设备测试覆盖 SQLite 事务、原生界面、预测式返回、教务和导入等入口。

- `npm ci --ignore-scripts` 与 `npm run check` 通过，包括源码准入、提交历史准入自检和原生集成检查。
- 在独立的 `main` 检出中，使用本机 JDK 17、Android SDK 36 和通过 Wrapper SHA-256 校验的 Gradle 8.13 运行 `:app:assembleDebug`、`:app:testDebugUnitTest`、`:app:lintDebug`，三项均通过。
- 审计期间 ADB 未连接设备，真机和 Launcher 验收待执行。

## Android 耦合与平台边界

| 位置 | 当前耦合与迁移边界 |
| --- | --- |
| `NativeActivity`、`DolphinApp`、`DolphinViewModel` | ActivityResult、系统栏、权限、返回分发，ViewModel 直接从 Application 取得仓库及服务。先抽离平台依赖，再迁移 UI。 |
| `NativeRepository`、`LegacyDataReader`、草稿存储 | SQLiteOpenHelper、Android 私有目录、旧版迁移、后台任务。保留快照、事务、revision 和旧备份读取，复用编解码。 |
| `academic/`、`importing/` | 受限 WebView、Profile 或旧内核专用进程、JobScheduler、文件 URI 与隔离 SheetJS。解析和合并规则适合 JVM 共享。 |
| `notifications/`、`maps/`、`media/` | 系统通知、Receiver、地图 Intent、图片及 Exif 处理。通过平台服务适配。 |
| `domain/`、`data/*Codec.kt`、主题及资源 | 业务使用 `java.time` 等 JVM API，编解码使用 `org.json`，共享 UI 需迁移 Android R、动态取色与系统 Insets。 |

## 页面、编辑状态与动效

| 入口 | 现有实现 | 待覆盖 |
| --- | --- | --- |
| 首次引导、列表、平铺、搜索、设置 | 胶囊导航、页面图层位移与淡入；列表日期条瞬时定位，周表的横向滚动触边后手势翻周。 | 列表/平铺双向过渡，方向感知日期和月份过渡，统一过渡状态。 |
| 课表管理、导入、文件导入、学期与节次、上课时间、教材 | 现有路由和部分独立过渡；教务登录为单独 WebView Activity。 | 教务容器及导入预览的进退场，预览和错误提示的动画验收。 |
| 主页显示、外观、背景、安全区、实时通知、导航与学校、应用更新、数据与备份、关于 | 设置子页共用 `PageMotion`，部分弹窗自行处理系统返回。 | 共享轴进退场，逐层返回仲裁与大字体验收。 |
| 课程详情、课程新建/编辑、节次编辑、教材编辑 | 有独立面板或弹窗。平铺长按已有课程进入布局调整，列表或空格长按经 `startEdit`。草稿保护与冲突确认已有业务规则。 | 课程共享元素、可取消长按环、原地字段编辑及保存/取消事务。 |
| 月历、帮助、删除/放弃确认、冲突、错误、通知状态、教务提醒 | 原生及 Material 弹窗混用。`PredictivePageBack` 驱动当前页缩放和位移，完成时先归零。 | 对齐返回优先级。上一个页面须参与手势预览，覆盖取消、提交、连点和脏草稿。 |

## 导入、Diff 与系统集成

- 教务手动导入和周期检查共用受限的只读识别器。它检查课表地址、加载状态、星期列、逐节时间与大节次，并拒绝空识别结果。较早 WebView 由独立进程隔离。
- 教务待核对候选已进入可持久化的课表状态。已有 `ScheduleDifference`、`ScheduleDifferencePreview`、SQLite 写入事务与导入撤销。统一覆盖文件替换、字段级筛选和有界历史时沿用这些实现。
- 基线 Manifest 无 AppWidget Receiver 或系统日历读写权限。下一节课、地图和已提交数据投影可供小组件复用。日历需独立的所有权账本及按实例验证的写入、更新和删除。

## CI 与实施顺序

基线保留两条检查。`source-admission.yml` 审核完整提交历史，`verify.yml` 构建 Android 主包和设备测试包并运行 JUnit、Lint 与 Node 检查。设备测试仅编译，未在流水线执行。两条工作流未显式设置超时或取消过时 PR 运行。APK、JUnit 和 Lint 没有自动上传。Windows、Nightly 及质量门禁后的签名发布尚未配置。

1. **A，Android 交互。** 复用现有动效、日期工具和编辑规则，接入原地编辑与教务警示。同时补齐基础 CI 报告。验证日期及周切换、滚动冲突、长按取消、草稿保护和返回手势。
2. **B，Android 系统功能。** 先统一候选、事务及撤销，再接入提交后的 Widget 刷新及用户主动发起的日历操作。验证并发基线变更、备份兼容和 Provider 外部编辑。
3. **C，共享层与 Windows。** 先验证构建矩阵，再拆分 JVM 业务、平台数据服务和 Compose UI，随后验证桌面包、备份双向恢复和系统集成。
4. **D，交付。** 接入设备回归、Windows 打包和发布门禁，根据实测更新验收、性能及许可记录。真机触觉、厂商桌面、预测式返回视觉效果独立记录。
