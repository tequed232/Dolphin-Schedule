# Dolphin Interaction & Platform Integration — Codex 实施任务书

审计基线：8320939c573c44b9f11db070dd790399af3d9479。本文为设计提案，不包含功能实现。优先 Android，兼容后续 KMP/Compose Desktop 迁移。保持现有 Material 3、青色主题、胶囊导航、SQLite 快照及草稿保护。禁止顺带恢复已退役的课前提醒、桌宠等功能。

## DI-01 全局过渡与预测式返回
现状：DolphinApp.kt 直接按 tab/page/edit/detailId 切换；HomeComponents.kt HomeDateStrip 使用 scrollToItem；TimetableBody.kt 非 compact 的长按直接 startEdit，compact 使用 LayoutCourse.kt 的拖动控制器。PredictivePageBack.kt 完成时先 snapTo(0) 再返回，可能出现视觉跳变。现有 DolphinMotion.kt 已有 120/200/220ms token。
- 扩展 DolphinMotion、PageMotion、PredictivePageBack，建立统一 MotionHost/NavigationTransitionState，区分 stable route、视觉目标、手势 progress、提交/取消；所有 app 自有页面/面板/弹窗纳入清单，系统窗口交由系统动画。
- 列表、平铺切换 240ms 淡入淡出和轻缩放；日期前后方向 220ms 横移，周次 260ms 手势跟随；设置子页 260ms 共享轴；弹窗/面板 200ms；详情容器变换 300ms/280ms。
- 长按先 100ms 按压缩放 0.96，列表展开编辑容器，平铺 220ms 抬升、圆角与调整柄渐入；拖放仅绘制层移动，释放后 spring 吸附，保留冲突校验。共享元素使用稳定 courseId+日期实例键；无法共享时使用淡入位移。不得重置拖动指针或强制每帧重测量。
- 用 AnimatedContent/Transition/Animatable 等适配当前 Compose 版本，统一中断、反向、快速切换、减少动画策略；日期条 animateScrollToItem 仅用于可见附近，远距离跳转有界，用户滑动不被自动滚动抢占。
- Android PredictiveBackHandler 消费系统 progress，前后页面同时绘制，取消恢复原状态，完成从当前进度接续并仅提交一次。顶层唯一有效 back owner，优先 modal > 编辑 > 拖动 > 子页面 > 根；脏草稿确认继续沿用既有逻辑。根页面交还系统 back-to-home，旧 API 普通返回；桌面 Esc/Alt+Left 复用同一状态机，无系统手势时使用普通动画。
- 验收：列表/平铺长按、详情/编辑、日期/周/月、全部 tab、设置/教材、导入/差异、错误与确认弹窗逐项录屏；手势取消/提交、连点、草稿、旋转/恢复、减少动画、键盘与无障碍无回归；API 26 普通返回，API 34+ 真机预测式返回验证，系统动画关闭可用。记录帧耗时，避免空闲动画与闪屏。

## DI-02 紧凑日期条
HomeComponents.kt HomeDateStrip：当前日期项 min94dp、30sp、容器 padding14dp、gap12dp；目标 min56–64dp、20–22sp、padding8dp、gap4–6dp、提示仅首次。触控至少48dp，字体放大时允许自然增高；保持月历入口、回到今天、周末偏好、滚动位置。
验收：同尺寸同字号截图对比，正常字号日期区域高度下降约35–40%，课程主视区增加，极端字体不裁切，前后日期切换动画方向正确。

## DI-03 可交互桌面小组件
Android 首选 Jetpack Glance（先验证与 Compose BOM/AGP 兼容）；新增 widget/ 包、Receiver、provider XML。2x2 下一节、4x2 今日课表、4x4 周课表，实际尺寸按宿主可用 dp 响应。支持上/下一日或周、今天、课程详情深链、地图入口；多实例独立日期，调整尺寸、主题、空课表、无课程。
- 共享 WidgetSnapshot/Presenter，复用 Schedule/HomePresentation，读取已提交 RepositoryState；禁止创建第二份课程库。NativeRepository 成功提交后独立触发刷新，失败不影响事务；日期跨日、时区变化、宿主周期触发与用户点击刷新，避免高频轮询/精确闹钟。缓存若需要仅存有界只读投影。
- 深链验证 courseId/date，已删除课程回退首页；PendingIntent 唯一身份、禁止泄露凭据；移除小组件清理实例状态。Glance actionRunCallback 处理切日，actionStartActivity 打开页面。
- 未来 desktopApp 新增独立 Compose 紧凑窗口，支持置顶、移动、缩放、托盘开关与关闭主窗口后按用户设置保留；使用相同 presenter/repository，无 Windows Widget Board 依赖。首期 Android 完成，Windows 随 KMP 桌面里程碑验收。
- 验收：主应用关闭/进程重启、多实例、调课导入、跨日、删除/失效课程、缩放、无权限、深色模式。记录各厂商 launcher 的行为差异。

## DI-04 系统日历
现状：docs/architecture.md 明确旧日历同步已退役；tests/integrity/check-native.mjs 有旧 Calendar 相关约束，恢复本功能时精确修订准入、权限说明及隐私文档。
- 新增 domain/calendar 课程实例展开器、CalendarSyncService、CalendarEventLedger 和 ui/settings 日历入口。用户点击选择可写日历、范围（单门/本周/学期）、预览事件数量与内容，再申请 READ_CALENDAR/WRITE_CALENDAR 并确认写入。默认关闭自动写入；更新课表后提供显式同步按钮。
- 复用课程周次、指定日期、学期和逐节作息规则，显式学期时区，跨节连续时间、单双周、调课、取消课程逐例展开；优先每次课程一个事件避免复杂重复例外。包含名称、起止时间、地点、老师，禁止写入教务登录信息。
- 账本保存 calendar/account 标识、provider eventId、稳定 instanceKey、所有权标记、最后写入指纹、操作状态；标记兼容性先做真机验证。目标事件和标识复核，外部已修改/无法确认所有权列冲突，绝不按标题批量删除。重试幂等、分批 applyBatch、持久操作日志处理 provider 与 SQLite 跨库部分失败；恢复备份/重装不得信任旧 eventId。用户确认删除预览后只删除已核实属于本应用的事件，不删日历本身及其他事件。
- 日历权限拒绝、撤销、账号消失、外部事件修改、部分失败给出结果。Desktop 定义同一契约，首期 ICS 导出；删除由后续具备事件所有权识别的具体日历适配器处理，界面按能力显示。
- 参考 Android 官方 Calendar Provider：https://developer.android.com/identity/providers/calendar-provider
- 验收：同一课程重复导入无重复、改课只更新受影响实例、删除仅本应用事件、权限/中断/时区/外部修改/重装恢复测试；避免新增课前通知。

## DI-05 课表更新 Diff
当前已有 domain/ScheduleDifference.kt、ui/importing/ScheduleDifferencePreview.kt、持久 pendingAcademic、academicMerge、基线冲突检测。扩展现有实现而非重复开发。教务手动识别、周期检查、文件覆盖导入统一以已提交 baseline 与候选比较，按新增/修改/移除/未变化、学期/作息分类，字段级 before→after、过滤、日/周对照；同名课程不能只按名称匹配，身份不确定时显示待核对。
- 首页更新提示直接打开详情；保留手动课程选项改变后重新计算；候选与 baseline 持久化；基线或确认条件改变时撤销确认，重新核对；无变化不写入、不增修订号。
- 确认时再次检查 revision/课表基线/候选 ID，事务提交后记录最近一次更新摘要与可撤销快照，历史有界且本地存储，不记录凭据；失败保留课表，取消/后台检查只保留候选，不自动覆盖。提交完成可选择同步系统日历，日历失败独立显示。
- 验收：新增/修改/删除、无变化、学期与作息变化、手动课程冲突、基线变更、重启待确认、撤销、文件/教务同一核心算法、历史上限。

## 实施顺序 & 全局验收
独立 PR 顺序 DI-01 → DI-02 → DI-03 → DI-04 → DI-05；每阶段独立回归，DI-05 可并行设计但最终集成 DI-04。先运行 npm ci --ignore-scripts、npm run check、./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug；实际设备测试及截图/录屏作为验收证据。扩展现有 JUnit/Compose 设备用例；新增权限仅按需申请，更新 docs/navigation.md、docs/permissions.md、docs/architecture.md、docs/native-rebuild.md、README；新增路径先满足 source-policy.json。保持 API26、当前包名、签名、备份 schema 与用户数据；必要迁移新增兼容版本，不破坏原数据。不要在本设计 PR 内实现代码。
