# GitHub 自动验证

YAML 文件由 GitHub Actions 验证原生 Android 工程和源码。

| 文件 | 作用 |
|---|---|
| `source-admission.yml` | 独立检查可提交文件与新增历史，拦截产物、私钥和临时材料 |
| `verify.yml` | 安装锁定依赖、执行工程检查、构建并上传 debug 主包和测试包、运行 JUnit 和 Android lint 并上传报告 |

`verify.yml` 在 PR、主分支推送和手动触发时运行。`android-ui` 作业将上一步的 APK 安装到隔离的 API 35 模拟器，保留系统动画并运行 instrumentation。作业上传运行记录、日志和截图。设计给独立真机验收包的 `DevicePreviewTest` 按 [开发说明](../../docs/development.md) 在真机手动运行。工作流只使用 Debug 签名。

正式签名、版本和 Release 附件见 [发布说明](../../docs/release.md)。
