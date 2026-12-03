# CLAUDE.md

本文件给在本仓库工作的 Claude / AI 代理看。项目说明见 [README.md](README.md)，设计约束见 [DESIGN.md](DESIGN.md)。

## 测试策略：逐任务独立验收

每个任务完成后，只验证**这个任务的目标**有没有达成。「任务」指任务单里的一条（如 T3），没有任务单时指用户提出的一项独立修改或修复。

- **不跑全量**：不运行不带过滤的 `:core:test` 或 `connectedDebugAndroidTest`，也不运行整个测试类。只有用户明确要求时才跑全量。
- **不带入下一个任务**：做下一个任务时，不重跑前面任务的验收测试。
- **数量有上限**：每个任务新写的验收测试最多 **1 个 core 测试方法 + 1 个设备测试方法**，不需要的就不写。一个方法里可以有多条断言，不要为了覆盖面拆成很多方法。
- **命名**：方法名以任务编号开头（如 `t9_maxLevelMergeIsRejected`），没有编号时用能说明目标的名字。放进已有的测试类，不新建测试类。
- **改了已有行为时**（改提示文案、去掉某个提示、改 testTag 等）：用 `grep` 在 `core/src/test` 和 `app/src/androidTest` 中找出断言旧行为的地方，**直接改成新行为，但不运行它们**，并在回报里列出改了哪些文件的哪些断言。
- **验收不通过**：只修本任务的代码，再重跑本任务的验收命令。偶发失败时只重跑那一个方法弄清原因。
- 纯视觉修改可以不写测试，在回报里附截图。

每个任务完成后执行（把过滤条件换成本任务的）：

```sh
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
# 1. 能编译（构建检查，不是测试）
./gradlew :app:assembleDebug
# 2. 只跑本任务的 core 验收方法（没有就跳过）
./gradlew :core:test --tests '*.t9_*'
# 3. 只跑本任务的设备验收方法（没有就跳过；需先启动模拟器 ListView_API_36）
./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.example.cathousemerge.BoardFixesTest#t9_crownShowsOnlyOnMaxLevel
```

回报时写明每个任务实际运行的命令和通过 / 失败情况，不附全量测试结果。

## 编写设备测试

- **报告截图默认不生成**。测试里只为文档留档的截图统一经过 `reportScreenshotsEnabled`（`app/src/androidTest/.../ReportScreenshots.kt`），需要时加 `-Pandroid.testInstrumentationRunnerArguments.screenshots=true`。用于断言比对的截图（如 `sameAs`）不受影响。
- **不要写只截图、没有断言的测试。**
- **等待动画或延时用 Compose 虚拟时钟**（`mainClock.autoAdvance = false` + `advanceTimeBy` / `advanceTimeByFrame`），不要用 `Thread.sleep` 或按真实秒数 `waitUntil`。只有被测逻辑本身读取真实时间（如发射器提示用 `SystemClock.uptimeMillis()` 计空闲）时才允许真实等待，并写注释说明原因。
- 新增测试前先看已有测试是否已覆盖同一行为，已覆盖就不重复写。
