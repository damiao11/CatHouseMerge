# CLAUDE.md

本文件给在本仓库工作的 Claude / AI 代理看。项目说明见 [README.md](README.md)，设计约束见 [DESIGN.md](DESIGN.md)。

## 测试策略

设备全量测试（`connectedDebugAndroidTest`）在本机唯一的模拟器上串行运行，一次约 10 分钟以上，是开发中最大的等待成本。因此：

- **全量设备测试只在一个大阶段完成后跑一次**（例如任务单里的一个 P 阶段、一组修复全部改完、合并或提交前）。不要每改一处就跑全量。
- **开发过程中只跑受影响的测试类**（约 2 分钟），或单个测试：

  ```sh
  ./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.example.cathousemerge.JellyMotionTest
  ./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.example.cathousemerge.JellyMotionTest#rapidGeneratorTapsLandEveryPiece
  ```

- `:core:test`、`:app:assembleDebug`、`:app:lintDebug` 很快（几十秒内），随时可以跑。
- 全量里个别测试偶发失败时，先单独重跑那一项弄清原因，再决定是否需要再跑一轮全量，不要直接整轮重跑。

```sh
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
./gradlew :core:test :app:assembleDebug :app:lintDebug
./gradlew :app:connectedDebugAndroidTest   # 只在大阶段完成后
```

## 编写设备测试

- **报告截图默认不生成**。测试里只为文档留档的截图统一经过 `reportScreenshotsEnabled`（`app/src/androidTest/.../ReportScreenshots.kt`），需要时加 `-Pandroid.testInstrumentationRunnerArguments.screenshots=true`。用于断言比对的截图（如 `sameAs`）不受影响。
- **不要写只截图、没有断言的测试。**
- **等待动画或延时用 Compose 虚拟时钟**（`mainClock.autoAdvance = false` + `advanceTimeBy` / `advanceTimeByFrame`），不要用 `Thread.sleep` 或按真实秒数 `waitUntil`。只有被测逻辑本身读取真实时间（如发射器提示用 `SystemClock.uptimeMillis()` 计空闲）时才允许真实等待，并写注释说明原因。
- 新增测试前先看已有测试类是否已覆盖同一行为，优先在现有测试里补断言，而不是另起一个类。
