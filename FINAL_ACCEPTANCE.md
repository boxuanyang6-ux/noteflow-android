# NoteFlow 阶段五最终验收记录

**验收日期：2026-12-27**　|　**应用版本：0.1.0（versionCode 1）**

## 结论

修复版在当前 ARM64 构建环境完成了 clean 检查、JVM 测试、Lint、AndroidTest Kotlin 源码编译和 Debug APK 构建；Release APK 在独立重试中成功构建。独立静态审查指出的两个 P1 已处理：编辑器 flush 现在在整个清理防抖任务与保存流程中使用取消保护，并有取消场景回归测试；列表选择模式与选中 ID 在配置重建时一起重置。未发现 P0。

这份记录是**当前环境可执行部分的验收**，不等于 PRD 的设备级最终验收或正式发布。没有在 Android 设备/模拟器安装运行，Release APK 也未用用户私钥签名；下文列出未验证项。

## 功能验收清单

| PRD | 功能与当前证据 | 结果 |
|---|---|---|
| 3.1 | 笔记创建、编辑、自动保存、回收站/恢复、置顶、颜色、标签；本批补齐稳定 ID 多选、全选、批量置顶/取消置顶及移入回收站。JVM 有选择逻辑、批量 Repository/ViewModel 回归测试。 | 已实现；设备 UI 未验 |
| 3.2 | Markdown 格式工具、预览、清单、撤销/恢复、复制/分享；既有编辑器与长文本防抖测试通过记录见 README。 | 已实现；设备输入/分享未验 |
| 3.3 | 输入防抖、保存状态与失败重试；页面退出 flush。新增测试覆盖生命周期回调协程取消时仍完成 flush。 | JVM 验证通过；进程被强制终止场景未验 |
| 3.4 | 本地标题/正文/标签搜索、关键词高亮、最近搜索、排序和无结果状态；标签创建/改名/删除、多标签、颜色与筛选。 | 已实现；设备 UI 未验 |
| 3.5 | 预设与自定义颜色、按颜色筛选，卡片/详情配色及深浅主题对比处理。 | 已实现；真实系统主题显示未验 |
| 3.6 | 时间轴按真实创建/修改时间分组，支持按月/日查看、日期跳转与空日期状态；测试覆盖真实时间数据分类。 | 已实现；设备 UI 未验 |
| 3.7 | 用户主动开始的本地录音、暂停/继续、停止、时长、播放、删除；附件存储在应用私有目录并关联笔记。 | 已实现；真实麦克风/播放未验 |
| 3.8 | Glance 快速新建、最近笔记、待办三类小组件及尺寸/主题配置。 | 已实现；Launcher 添加、尺寸和点击跳转未验 |
| 3.9 | SAF 单篇 Markdown/TXT/JSON 导入导出；ZIP v2 包含笔记、标签、稳定链接、音频和图片附件及元数据，验证路径、大小、CRC/SHA 等；保留 ZIP v1 兼容。修复版实际 Room 测试从导出 ZIP 恢复到干净数据库/文件目录。 | JVM/Room 往返验证通过 |
| 3.10 | 稳定 ID 内部链接、自动识别唯一标题引用、反向链接、快速创建、重命名/回收站/永久删除状态；ZIP ID 冲突重映射测试。 | 已实现；Room/JVM 测试覆盖 |
| 3.11 | 关系图显示真实节点与链接，支持选择、拖动、缩放、打开；提供非画布链接列表替代导航，绘制按视口裁剪。 | 已实现；真实手势/大图性能未验 |
| 3.12 | 系统 Photo Picker/相机、应用私有原图附件、设备端中文 OCR、进度/空结果/重试/确认插入；ZIP 含图片。 | 已实现；相机、识别准确度与时延未验 |
| 3.13 | AI 长文总结、核心观点、重点列表、摘要、结构整理；用户确认后才发请求，先显示预览。 | 已实现；自动化用本地 Provider 替身，真实端点未验 |
| 3.14 | AI 表达优化、结构调整、纠错、转条目、精简/扩展；保留原文，预览后才能替换/追加，支持复制或放弃。 | 已实现；真实端点与设备 Keystore 未验 |

## PRD 第 4、5–6、9–12 节交叉核验

- **第 4 节（界面与主题）：** 使用 Compose Material 3；Android 12 及以上取系统动态色，旧版本回退静态浅/深色；主题跟随系统，并按系统栏色调更新图标。动画缩放监听已按 API 33+ 注册。当前没有独立的浅色/深色/跟随系统选项；时间轴与关系图由首页操作进入，而非独立底部导航。界面主题与动效未在设备实测。
- **第 5 节（架构与数据）：** 单 `app` 模块内按 Compose/UI、ViewModel、Repository、Room 与文件存储分层；AI 用可替换 Provider 接口，附件/备份与业务数据有独立边界。Room 有 1→9 连续非破坏性迁移，稳定 ID 用于笔记、标签、链接和附件。本 PRD 5.4 的建议模型字段 `isArchived`、独立 `contentFormat` 未实现；Markdown 以正文存储，当前也无单独任务表。任务清单按此前明确要求直接存在 Markdown 正文中，避免重复存储；归档标志没有对应用户功能入口，记录为技术模型差异。
- **第 6 节（离线与安全）：** 笔记、搜索、标签、清单、时间轴、链接、录音、OCR 与 SAF 备份走本地数据/文件路径；AI 仅在用户主动选择 AI 操作后调用配置的 HTTPS 服务，界面披露发送字段，不自动上传附件。Android `INTERNET` 权限因 AI 与 ML Kit SDK 所需；离线/权限拒绝等场景未做设备测试。
- **第 9–10 节（阶段与测试）：** 3.1–3.14 功能代码均在项目中；本次 148 项 JVM 测试、12 项 ZIP/Room 往返和可用构建任务通过。PRD 规定的设备 UI、权限、进程终止、旋转、无网络、低存储、大量数据与性能/内存测试仍未完成，不以源码编译代替人工验收。
- **第 11–12 节（交付与最终标准）：** 源码、README、功能/限制/测试/许可记录、Debug APK 和可签名的未签名 Release APK 已备齐。未完成 APK 安装运行、正式 Release 签名与部分设备测试，因此第 12 节的“全部满足”条件尚未达到；本任务不标记为项目全面完成或正式发布。

## 构建与测试证据

最终修复版运行了 `clean check compileDebugAndroidTestKotlin assembleDebug assembleRelease`。在合并 Release dex 阶段，Gradle daemon 意外退出；同一 clean 流程中的 `check`、Lint、JVM 测试、AndroidTest Kotlin 源码编译和 Debug APK 均已完成。随后以单 worker、2 GB JVM 堆单独重试 `assembleRelease`，构建成功。完整输出保存在本机 `deliverables/noteflow-final-acceptance-build-20261227.log`，该日志未纳入公开源码提交。

- JUnit XML 实际统计：**148 项通过，0 失败、0 错误、0 跳过**。
- Room ZIP 往返套件：**12 项通过**。包括导出后导入干净 Room 数据库和私有文件目录，逐项检查笔记字段、置顶/回收站、标签关系、清单正文、图片/音频附件字节与元数据，以及重复内容、ID 冲突、链接映射和删除生命周期。
- `lintDebug`/`lint` 通过；`compileDebugAndroidTestKotlin` 通过。Instrumentation/UI 测试仅编译，未在设备上执行。
- 非阻断构建警告：部分 Android API/Compose 测试 API 已弃用；`libandroidx.graphics.path.so` 与 `libmlkit_google_ocr_pipeline.so` 无法由当前工具链 strip，构建将其原样打包。

### APK 核验

两个 APK 的清单均确认：`applicationId=com.ayato.notes`、`versionName=0.1.0`、`versionCode=1`、`minSdk=26`、`targetSdk=36`。ZIP 内容完整性通过；未压缩条目的数据偏移均通过 ZIP 结构检查，满足 4 字节对齐。

| 产物 | 大小 | SHA-256 | 签名 |
|---|---:|---|---|
| `noteflow-final-acceptance-debug-20261227.apk` | 68,203,735 bytes | `b2569b78c936abe5cda9e0d78654f6d22d08377c276864d7556fb9cc971c48c4` | Android Debug v2；`apksigner verify` 通过 |
| `noteflow-final-acceptance-unsigned-release-20261227.apk` | 60,530,516 bytes | `cf1ed96daefa34b880f6ad1c47a8ee9245db6fd7db7cc394207d50482ce48362` | **未签名**；`apksigner` 确认无签名者 |

APK 单独交付，不放入源码仓库；路径由本次交付消息提供。

## 数据安全、隐私与依赖许可

源码/构建配置的凭证格式扫描未发现 API Key/token 匹配；工作区未发现 keystore 或 Release 签名变量。应用声明 `RECORD_AUDIO` 与 `INTERNET`；未声明相机或广泛存储权限，图片通过系统选择/相机交互访问。AI 请求仅在用户主动选择 AI 操作后通过 HTTPS 发起，并说明发送内容；API Key 由 Android Keystore 加密保存在应用私有目录且不进入 ZIP 备份。应用代码日志检查只发现不含笔记正文/标题的通用 Widget 失败提示。

OCR 由随 APK 打包的中文 ML Kit 模型在设备端处理；应用不上传图片或识别文本。ML Kit SDK 可能连接 Google 获取更新/兼容信息并发送性能/使用统计，界面有披露。AI 请求会把用户选择的当前标题、正文及所选操作发到用户自行配置的服务；附件不发送，服务方的数据处理以其政策为准。

以下为**直接依赖**本地 Maven POM 的许可证声明摘要，不是全部传递依赖/构建工具的完整 SBOM：

| 依赖 | POM 许可证 |
|---|---|
| AndroidX Activity、Lifecycle、Compose、Material 3、Glance、Room 3、SQLite、AndroidX Test；`kotlinx-coroutines-test` | [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0.txt) |
| `com.google.mlkit:text-recognition-chinese:16.0.1` | [ML Kit Terms of Service](https://developers.google.com/ml-kit/terms)，不是 Apache 2.0 |
| `junit:junit:4.13.2` | [Eclipse Public License 1.0](https://www.eclipse.org/legal/epl-v10.html) |
| `org.json:json:20240303` | [Public Domain 声明](https://github.com/stleary/JSON-java/blob/master/LICENSE) |

## 已知限制与技术取舍

- 环境是 Linux ARM64，现有 `adb` 为 x86-64，启动报 `Exec format error`；没有 Android 设备或模拟器可用。因此未完成安装/首次启动、真实 UI 和设备兼容性验收。
- 未实测：旋转/进程重建、TalkBack/字体缩放、系统栏与主题切换、Launcher 小组件、麦克风权限与真实录音播放、Photo Picker/相机/OCR、AI 真实网络端点与 Keystore 设备读写、图谱手势和大数据集、无网络/低存储场景、启动/滚动/内存性能指标。当前不据此宣称性能达标。
- Room MigrationTestHelper 未在设备执行；本批没有数据库 schema 变更或迁移，Room 版本保持 9。
- 技术建议中的 DataStore、WorkManager、Gradle Version Catalog 当前未采用：小型设置沿用 SharedPreferences；没有必须持久调度的后台任务；依赖版本直接写在 Gradle 配置。它们是架构建议的偏离，不是缺失的用户功能。
- 已接受且保持不改的 P3 风险：快速交错删除和置顶时，旧删除撤销 Snackbar 可能排在新提示前；撤销仍绑定各自笔记。
- 仓库仍为 `0.1.0`/`versionCode 1`，符合保留固定版本的要求；本批未改 Room schema，不做破坏性迁移。

## 本批版本说明

在固定版本号 `0.1.0`（`versionCode 1`）下，本批加入批量笔记选择/操作和对应测试；修复生命周期取消时编辑内容 flush 的保存边界、配置重建后选择模式与选中项不同步；补齐系统栏主题资源/API 33 动画缩放兼容，并修正 ZIP 备份成功提示。没有数据库迁移或破坏性数据变更。

## 未签名 Release 的使用方式

Release 构建成功但没有用户签名材料，不能称作正式发布版或直接用于升级既有正式签名安装。用户在自己的安全环境中使用个人 keystore 签名并验证：

```bash
$ANDROID_HOME/build-tools/<版本>/apksigner sign \
  --ks <自己的-keystore.jks> \
  --ks-key-alias <自己的-key-alias> \
  --out NoteFlow-0.1.0-signed.apk \
  noteflow-final-acceptance-unsigned-release-20261227.apk

$ANDROID_HOME/build-tools/<版本>/apksigner verify --verbose --print-certs NoteFlow-0.1.0-signed.apk
```

签名密码由 `apksigner` 交互提示输入；不要把 keystore 或密码放入仓库。当前未创建 GitHub Release，也未触碰旧仓库或其 Releases。
