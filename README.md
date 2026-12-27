# NoteFlow

NoteFlow 是一款离线优先的原生 Android 纯文本笔记应用，使用 Kotlin、Jetpack Compose Material 3 Expressive 与 Room。

[NoteFlow 新仓库 Releases（当前尚无 Release）](https://github.com/boxuanyang6-ux/noteflow-android/releases)

[阶段五最终验收记录](FINAL_ACCEPTANCE.md)

## 功能

- 按最近修改时间排序的笔记列表，支持创建、编辑与标题/正文/标签搜索。
- 使用 Room 在设备本地保存笔记；编辑内容、颜色和任务清单状态自动保存，并在离开页面时立即写入。
- 新建笔记首次输入时创建；默认色的未修改空白草稿不会保存，显式选择预设或自定义颜色的空白笔记会保留。
- 支持保存状态提示、失败重试、删除撤销，以及搜索结果与编辑页面间的 query、结果和滚动位置保留。
- 普通删除会将笔记移入回收站，普通列表和搜索不再显示；可以恢复，或经应用内确认后永久删除；回收站不会自动清空。
- 回收站按保留的原修改时间排序但不展示删除日期；恢复仅清除删除标记，不改变正文、创建/修改时间或置顶状态。
- 可从列表、搜索结果或编辑页置顶/取消置顶；最新操作替换旧 Snackbar，变更可撤销，旧撤销不会覆盖新状态，同目标 no-op 不报失败，也不改变修改时间。
- 主列表和搜索结果按“已置顶 / 其他笔记”分组（仅显示非空组）；置顶卡片显示 pin 图标和“已置顶”文字。
- 笔记支持默认、主色、辅色、强调色和暖色五种预设，也可输入 6 位 HEX 自定义色；颜色写入不透明 ARGB 并按预设色或自定义色筛选。编辑器预览、列表卡片和回收站保持一致，浅/深主题使用轻量色调和主题前景文字以维持可读性。
- 编辑器可插入、勾选和取消勾选 Markdown 任务项（`- [ ]` / `- [x]`）；清单由笔记正文单独承载，沿用本地自动保存，不创建重复任务表。
- 编辑器支持 H1–H6、粗体/斜体/删除线、引用、无序/有序列表、代码块、超链接、Markdown 预览、撤销/恢复、复制与系统分享；预览按需解析并使用懒加载，外链只开放 HTTP/HTTPS。
- 长文本使用固定可视行数的正文输入框与懒列表预览；快速输入合并撤销快照，保留的历史有数量和字符上限，自动保存沿用 400ms 防抖。
- 支持标签的创建、改名、删除与自定义 HEX 颜色；每条笔记可关联多个标签，可按标签筛选，并在列表和编辑器中查看关联标签。删除标签只移除标签及关联，不删除笔记。
- 搜索结果会高亮标题、正文和标签中的关键词；搜索页保留最近 8 条本地查询，可移除单条或清空；结果按置顶优先、更新时间倒序、ID 倒序稳定排列，并明确显示排序规则与无结果提示。
- 编辑器支持用户主动开始的语音录音、暂停/继续、停止保存、播放和删除；录音仅保存在应用私有目录并关联笔记，不上传云端。麦克风权限仅在点击“开始录音”时请求；拒绝权限不影响其他笔记功能，应用进入后台时结束当前录音。
- Note 模型保存归档状态 `isArchived` 和独立正文格式 `contentFormat`（默认 Markdown）；Room v9→v10 只追加两列并为旧笔记填安全默认值，不重建表或删除既有数据。
- ZIP 备份 manifest v3 携带音频/图片实际文件、元数据、标签关系与每篇笔记的归档状态/正文格式；恢复校验附件大小、CRC、SHA-256、MIME、路径与所属笔记。仍兼容 v1/v2 旧包，旧包缺少的新字段使用 `false`/`markdown` 默认值；重复笔记跳过时，其附件也跳过。
- 编辑器可使用系统 Photo Picker 选图或系统相机拍照，原图复制到应用私有存储并关联笔记；中文 OCR 使用 APK 内置 ML Kit 模型在设备上处理，展示进度、无文字和失败重试，只有用户确认后才插入正文。图片与识别文本不由应用上传；ML Kit SDK 可能联系 Google 获取更新/兼容信息并发送性能/使用统计，编辑器会明确披露。
- 编辑器提供独立 AI 总结/改写入口，包含长笔记总结、核心观点、重点列表、摘要、结构整理，以及优化表达、调整结构、纠正语句、转条目、精简和扩展。每次请求只在用户确认后把当前标题、正文和所选任务发送到用户配置的 HTTPS Chat Completions-compatible 服务；附件不发送。结果先预览，用户可明确选择替换、保留原文追加、复制或放弃；预览后本地正文有变化时拒绝覆盖。API Key 使用 Android Keystore 加密保存在应用私有且不进入备份的文件中；普通笔记不依赖网络或 AI。
- 支持离线稳定 ID 内部链接（`[[note:<id>|标题]]`）、反向链接、点击跳转和快速创建；唯一匹配的 `[[标题]]` 会转成 ID 链接，重名不误连。目标在回收站或已永久删除时会显示状态，改名不会破链；可从 ZIP 恢复链接并处理 ID 冲突。
- 底部“知识图谱”入口打开笔记关系图；使用稳定 ID 链接行绘制真实笔记节点和带方向箭头的链接，支持选中、显式打开、拖动节点、平移画布、双指/按钮缩放、适配全部和重置视图。提供含全部笔记及链接的可访问列表替代视图，并显示回收站与已永久删除目标状态；图查询仅在图页订阅，后台构建且画布按视口裁剪。
- 主界面底部导航直接打开「笔记｜时间轴｜知识图谱｜设置」四个已有功能页面；搜索、回收站、标签管理和编辑器等子页面不显示主导航栏。
- 设置页提供持久化的跟随系统/浅色/深色选择，选择后立即生效；Android 12+ 使用系统动态色，旧版使用浅/深静态配色。
- 置顶重排与标记状态变化有轻量动效；系统减少动画时直接到达同一最终状态。列表滚动时 FAB 会收窄/展开；支持 TalkBack 和系统字体缩放。

## 构建

需要 JDK 17 和 Android SDK Platform 37.1。设置 `ANDROID_HOME` 或 `ANDROID_SDK_ROOT` 指向已安装的 Android SDK，然后在项目根目录运行：

```bash
./gradlew clean assembleDebug testDebugUnitTest compileDebugAndroidTestKotlin
```

Windows 可运行 `gradlew.bat clean assembleDebug testDebugUnitTest compileDebugAndroidTestKotlin`。Debug APK 生成于 `app/build/outputs/apk/debug/app-debug.apk`。

## 测试与发布说明

本批补齐已知差异后，clean `check`、Lint、152 项 JVM 测试和 AndroidTest Kotlin 源码编译通过；其中 12 项验证了 ZIP→干净 Room/附件目录往返。Debug、未签名 Release 均已构建；v9→v10迁移另有 SQLite schema/数据保持冒烟验证，MigrationTestHelper 虽已编译但设备端未执行。完整 APK 哈希、签名状态、验证摘要和限制见[阶段五最终验收记录](FINAL_ACCEPTANCE.md)。

本批独立 Debug APK：`deliverables/noteflow-fields-theme-navigation-debug-20261227.apk`，大小 68,220,119 bytes，SHA-256 `a1308a83c59746575ae2c3f3cd72079104775175c5fbf1bc872d7d2f4c415c87`；包名 `com.ayato.notes`、`0.1.0`/versionCode `1`，Android Debug v2 签名和 ZIP 完整性已核验。构建日志：`deliverables/noteflow-fields-theme-navigation-build-20261227.log`。

本批 Release APK：`deliverables/noteflow-fields-theme-navigation-unsigned-release-20261227.apk`，ZIP 完整性、包名与版本已核验，`apksigner` 确认未签名；需使用个人 keystore 签名后才能用于正式安装/分发。独立 Release 构建日志和最终验证摘要见 `deliverables/noteflow-fields-theme-navigation-release-20261227.log` 与 `deliverables/noteflow-fields-theme-navigation-final-verification-20261227.log`。

PRD 3.11 关系图批次 clean Debug 构建成功；120 项 JVM 测试通过（0 失败、0 错误、0 跳过），AndroidTest Kotlin 源码编译成功。图数据测试覆盖孤立节点、环与自链接、节点/边端点一致、来源被永久删除时忽略关系、回收站/恢复状态及永久删除目标的缺失节点；导航测试覆盖从编辑器返回关系图。Canvas 按视口裁剪链接并只创建可见节点控件，图数据在后台构建且仅由关系图订阅。手势、TalkBack 和大图性能未在设备/模拟器实测；当前环境的 adb 与 ARM64 主机架构不兼容。

PRD 3.11 独立 Debug APK：包名 `com.ayato.notes`、versionName `0.1.0`、versionCode `1`，大小 23,015,111 bytes；APK ZIP 完整性与 Android Debug v2 签名已核验，SHA-256：`f26850817dbd285abc03eeefde5e8c92e2f659aed92e308c41468f953c6290b3`。构建与验证记录见 `deliverables/noteflow-graph-verification-20261227.log`。

PRD 3.12 图片附件与中文 OCR 批次 clean Debug 构建成功；132 项 JVM 测试通过（0 失败、0 错误、0 跳过），AndroidTest Kotlin 源码编译成功。测试覆盖图片文件大小/MIME/文件头/SHA-256、ZIP CRC/路径/重复条目/附件总数限制、旧 ZIP v1 与旧 v2 兼容，以及实际 ZIP 恢复到独立 Room 数据库和 app-private 文件目录后的图片字节/元数据往返与软删除、永久删除生命周期。Room v8→v9 采用只新增图片附件表的非破坏迁移。真实设备相机、Photo Picker、OCR 识别准确度/性能和 MigrationTestHelper 未实测；当前 ARM64 环境的 adb 为 x86-64，无法运行设备级测试。

PRD 3.12 独立 Debug APK：包名 `com.ayato.notes`、versionName `0.1.0`、versionCode `1`，大小 68,118,320 bytes；APK ZIP 完整性、Android Debug v2 签名及包名/版本已核验，SHA-256：`c7853a2c34f81d518dab3f22bb3565c2e5aaeb50513364d375207b31418d101c`。clean 构建与验证记录见 `deliverables/noteflow-image-ocr-final-verification-20261227.log`。

PRD 3.13/3.14 AI 总结与改写批次 clean Debug 构建成功；145 项 JVM 测试通过（0 失败、0 错误、0 跳过），AndroidTest Kotlin 源码编译成功。测试覆盖 11 种操作、提示词/外发配置校验、通用请求与响应解析、用户确认前不调用 Provider、预览前不改正文、替换/追加/撤销、取消、陈旧预览保护及模拟网络失败后离线编辑保存。本批没有新增数据库表或迁移。真实 AI 服务请求与 Android Keystore 设备级读写未执行：用户尚未配置服务地址/模型/API Key，测试使用本地替身；设备测试仍受当前 ARM64 主机与 x86-64 adb 不兼容限制。当前 Provider 可连接用户选择的 HTTPS Chat Completions-compatible 端点，其他协议可通过 AiProvider 接口扩展。

PRD 3.13/3.14 独立 Debug APK：包名 `com.ayato.notes`、versionName `0.1.0`、versionCode `1`，大小 68,167,535 bytes；APK ZIP 完整性、Android Debug v2 签名和包名/版本已核验，SHA-256：`fba83705810691503f60326406a595fecadddee81526f5bc34720113c6c3f1bf`。构建与验证记录见 `deliverables/noteflow-ai-summary-rewrite-verification-20261227.log`。

PRD 3.10 稳定 ID 内部链接批次 clean Debug 构建成功；114 项 JVM 测试通过（0 失败、0 错误、0 跳过），AndroidTest Kotlin 源码编译成功。测试覆盖唯一标题自动转链、显式 ID 在标题变化后保持稳定、非法链接 URI、编辑器自动转链、ZIP/Room 往返及 ID 冲突处理。实际 ZIP 导入干净 Room 数据库后核对笔记字段与关系；按 v7 schema 建立的 SQLite 空库和含笔记/音频数据的数据库执行 v7→v8 迁移 DDL 后，原记录逐项不变且外键检查通过。Room MigrationTestHelper AndroidTest 源码也已编译，但未在设备执行：当前主机为 ARM64，随附 adb 是 x86-64。

本批 Debug APK 包名 `com.ayato.notes`、versionName `0.1.0`、versionCode `1`，大小 22,949,575 bytes；APK ZIP 完整性和 Android Debug v2 签名已核验，SHA-256：

```text
c47500e20eb383d76b38508b04d6950115b342fa083403e734c768ac987e1bcf
```

已接受并记录的轻微 UX 风险：快速交错删除与置顶操作时，旧删除撤销 Snackbar 可能排在新提示前；撤销仍绑定各自笔记，置顶 CAS 防止陈旧状态覆盖。本批保持 Snackbar 行为不变。

语音附件与 ZIP v2 批次 clean Debug 构建成功；104 项 JVM 测试通过（0 失败、0 错误、0 跳过），AndroidTest Kotlin 源码编译成功。覆盖 Room v6→v7 非破坏迁移源码、app-private 文件边界、软删除保留、逐条附件删除、永久删除与清空回收站的文件清理、真实 ZIP→干净 Room 数据库与文件目录的音频字节往返、ID 冲突和重复笔记附件处理、旧版 v1 ZIP 兼容及损坏/缺失附件校验。迁移 AndroidTest 未在设备执行，真实麦克风与 Launcher 交互也未运行：当前构建环境是 ARM64，而随附 adb 是 x86-64，执行时报 `Exec format error`。

本批 Debug APK：包名 `com.ayato.notes`、versionName `0.1.0`、versionCode `1`；APK ZIP 完整性和 Android Debug v2 签名已核验，SHA-256：

```text
2e9491580dc9342b456c597eb10fad71b7089405534538b7308bf45711130e08
```

编辑器批次 clean Debug 构建成功；67 项 JVM 单元测试通过（0 失败、0 错误、0 跳过），AndroidTest Kotlin 源码编译成功。测试覆盖格式转换、块/行内解析、安全 URL、有限撤销历史、复制/分享文本、清单正文往返，以及 40,000 字符快速输入在 400ms 防抖后仅触发一次 Repository upsert（由测试替身计数）。本批没有新增数据库表或迁移。AndroidTest 未在设备或模拟器执行；当前 ARM64 构建环境中的 adb 为 x86-64，无法启动。

清单批次 clean Debug 构建成功；56 项 JVM 单元测试通过（0 失败、0 错误、0 跳过），AndroidTest Kotlin 源码编译成功。清单测试覆盖 Markdown 项解析/切换、编辑器正文自动保存及重载后状态保留；清单只写入现有正文。

README 的 Releases 链接指向 `boxuanyang6-ux/noteflow-android`，该新仓库当前尚无 Release；旧 `boxuanyang6-ux/noteflow` 仓库与既有 Release 保持不变。本地 Debug APK 不是面向生产分发的签名版本，设备级交互、无障碍和系统栏行为仍待真机或模拟器验证。

本次 Markdown 编辑器批次 Debug APK（包名 `com.ayato.notes`、versionName `0.1.0`、versionCode `1`；APK ZIP 完整性和 Android Debug 签名已核验）SHA-256：

```text
b8af5cde682228945e8de2fcd0a26b9014aeed656ac57695554f55f6e945c58f
```

上一清单批次 Debug APK SHA-256：

```text
32adfb047f869cdf6ff8de09b10ab7e8842c499b2fa32fe40816912fffb0a292
```

## 技术栈

- Kotlin 2.4.21、Android Gradle Plugin 9.3.1、Gradle 9.5.0
- Jetpack Compose、Material 3、Room 3.0.3、KSP
- minSdk 26、targetSdk 36、compileSdk API 37 minor API 1

数据流为 Room DAO → Repository → ViewModel / StateFlow → Compose。应用不提供账号或云同步；图片/OCR 内容由应用不上传。AI 笔记标题和正文只在用户每次确认后发送到自行配置的外部服务，服务方的数据保留和使用方式以其政策为准；随 APK 打包的 ML Kit SDK 可能连接 Google 获取更新/兼容信息并发送性能/使用统计。
