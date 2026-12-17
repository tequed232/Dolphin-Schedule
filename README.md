<p align="center">
  <img src="app/src/main/res/drawable-nodpi/app_icon.webp" width="88" height="88" alt="Dolphin Schedule 图标" />
</p>
<h1 align="center">Dolphin Schedule</h1>
<p align="center"><strong>🐬 从容安排每一天。</strong></p>
<p align="center">一款用 Kotlin 和 Jetpack Compose 编写的 Android 本地课表。<br />查下一节课、临时调个时间，或者把整周课表放上桌面。</p>
<p align="center">
  <a href="https://github.com/tequed232/Dolphin-Schedule/releases">⬇️ 下载 APK</a> ·
  <a href="#-主要功能">✨ 主要功能</a> ·
  <a href="#-项目结构">🧩 项目结构</a> ·
  <a href="#-本地构建">🛠️ 本地构建</a>
</p>

---

## ✨ 主要功能

- **📅 课表随手看**　「列表」看一天，「平铺」看一周，「总览」看整月。日期栏一行看完一周，左右滑动翻周，点「今」回到今天。
- **🗓️ 换个看法**　日课表用时间条标出上课时段，卡片显示时间和教室。平铺可切换周课表和周时间轴。课表管理和导入都在「设置 → 课程与学期」。
- **✍️ 课程原地改**　按住课程半秒，卡片中央会出现进度环。等环走满就能编辑，滑动两个圆点选节次，点「上课周次 → 自定义」挑选教学周。平铺时长按拖动课程，空白处长按可加临时课。
- **🎞️ 交互更顺手**　点底部标签，页面沿标签顺序左右滑动。也可以横滑切换相邻页面，二级页面从右侧滑入，右滑可预览上一页。添加课程、查看详情、核对变更时，拖住顶部短横条就能下拉收起抽屉。未保存的修改会先请你确认。日期栏和周课表仍可横滑翻周。
- **🎓 教务与文件导入**　支持广东财贸职业学院教务，以及 JSON、CSV、XLS、XLSX。同名课程归为一门，颜色统一。点开课表管理，同一张卡片里就能看到每次上课的老师、教室和周次。核对开学日期、课程和逐节作息后保存，也可开启教务周期检查，从待确认结果继续核对。
- **🔍 更新前先看看**　按新增、修改、移除、学期和作息查看变更，也能按日或按周对照。导错了，可以撤销上次导入。
- **📌 课表放上桌面**　提供下一节课、日课表和周课表三种小组件。每个实例可独立选主题，按组件隐藏教室或周末，点课程即可打开详情。
- **🗓️ 同步到系统日历**　自动创建并复用 Dolphin Schedule 专用日历，按单门、本周或整学期预览并写入。已导入的事件可以更新或删除。
- **📚 教材与路线**　记下教材信息，拍摄或选取封面。按学校和楼栋打开地图，出发后可从行程卡片继续导航。
- **🎨 外观、备份与更新**　深浅色、动态取色、字号、自选背景和安全区都能调。课表、教材、背景和偏好保存在设备上，可一起导出备份。应用内可查看正式版本与更新说明。

## 🚀 开始使用

1. 从 [GitHub Releases](https://github.com/tequed232/Dolphin-Schedule/releases) 安装 APK，支持 **Android 8.0（API 26）及以上**。上面的功能按当前源码整理，各安装包的功能见对应发布说明。
2. 打开 App，选择导入课表或手动添加课程。使用学校教务时，进入个人学期课表，取消勾选「大节次」并重新查询，再点击「识别课表」。
3. 想在桌面查看课表，长按桌面打开小组件列表。想在日历里查看课程，进入「设置 → 同步与备份 → 系统日历」。

教务入口支持 `jwxt.gdcmxy.edu.cn:1004`。Android 9 及以上提供旧 WebView 的独立登录路径。Android 8.x 遇到 WebView 更新提示时，可更新系统 WebView 或改用文件导入。[教务兼容记录](docs/decisions-academic-import.md) · [导入格式与备份](docs/data-and-migration.md)

## 🧩 项目结构

```text
app/
├─ src/main/
│  ├─ AndroidManifest.xml           应用入口、权限、日历与小组件注册
│  ├─ kotlin/com/dolphin/schedule/
│  │  ├─ NativeActivity.kt         Android 入口与深链交接
│  │  ├─ ui/
│  │  │  ├─ timetable/            日周课表、课程编辑与详情动效
│  │  │  ├─ navigation/           胶囊导航、页面动效与预测式返回
│  │  │  ├─ importing/            教务与文件导入、课表对照
│  │  │  ├─ settings/             设置与系统日历页面
│  │  │  ├─ appearance/           主题、背景与安全区
│  │  │  ├─ books/                教材与封面编辑
│  │  │  ├─ notifications/        行程设置与权限
│  │  │  ├─ support/              首次引导、关于与应用更新
│  │  │  └─ common/               主题、图标与通用动效
│  │  ├─ domain/                  课程、学期、周次、布局和变更规则
│  │  ├─ data/                    SQLite、备份、草稿与迁移
│  │  ├─ importing/               文件解析、工作表和字段映射
│  │  ├─ academic/                教务 WebView、登录隔离与周期检查
│  │  ├─ widget/                  小组件内容、实例配置与桌面交互
│  │  ├─ calendar/                系统日历写入、比对与同步记录
│  │  ├─ maps/                    地图跳转
│  │  ├─ notifications/           行程通知与系统接收器
│  │  └─ media/                   图片解码与压缩
│  ├─ assets/academic/             教务课表提取与查询脚本
│  └─ res/                         图标、主题、布局与系统配置
├─ src/test/                       JVM 单元测试
└─ src/androidTest/                Compose 与系统交互测试
docs/                             使用、架构、开发与验收记录
scripts/                          构建、检查、测试夹具与发布工具
tests/                            工程约束与合成样本
gradle/wrapper/                   Gradle 启动器与版本配置
.github/workflows/               GitHub Actions 工作流
.githooks/                        本地提交与推送检查
legal/                            第三方许可证正文
```

界面使用 Jetpack Compose 与 Material 3，业务状态由 Kotlin、ViewModel 和 Flow 管理，数据通过 SQLite 事务保存。WebView 用于学校教务、本地 Excel 解码和旧数据迁移。[架构说明](docs/architecture.md) · [目录指南](docs/directory-structure.md)

## 🛠️ 本地构建

准备 **JDK 17、Node.js 24、Android SDK Platform 36 和 Build Tools 36.0.0**，在仓库根目录运行：

```sh
npm ci --ignore-scripts
npm run check
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug --console=plain
```

Windows 可用 `gradlew.bat` 运行同一组任务。安装包位于 `app/build/outputs/apk/debug/app-debug.apk`。[开发说明](docs/development.md) · [发布说明](docs/release.md)

## 📖 文档

- [导航交互](docs/navigation.md) · [主题与外观](docs/appearance.md) · [行程通知](docs/notifications.md) · [系统权限](docs/permissions.md)
- [版本记录](RELEASE_NOTES.md) · [升级验收](docs/upgrade-acceptance.md) · [源码规则](docs/source-policy.md)
- [反馈问题](https://github.com/tequed232/Dolphin-Schedule/issues) 时，可以附上 App 和 Android 版本、重现步骤。教务问题也请附系统 WebView 版本。

## 📄 许可

由 [tequed232](https://github.com/tequed232) 开发，采用 [MIT 许可证](LICENSE)。第三方组件与许可信息见 [第三方说明](THIRD_PARTY_NOTICES.md) 和 [legal/](legal/README.md)。
