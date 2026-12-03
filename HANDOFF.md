# 开发接手说明

> 应用为0.3.2 / 5（待验收、未发布）。本文件只维护接手事项，不重复项目目录、运行命令和UI参数。

## 阅读入口

1. [README](README.md)：项目目录、运行方法、当前版本与文档索引。
2. [DESIGN](DESIGN.md)：当前方案与规范分工。
3. [06 UI规范](docs/06-UI-UX设计规范.md)：唯一的颜色、布局、尺寸及交互依据。
4. [07 技术方案](docs/07-技术方案与数据架构.md)：代码落点、数据和验收清单。
5. [版本记录](docs/版本迭代记录.md)：历史变更与实际验证范围。

## 修改资源与数据时

- Gradle已经从 `android-assets/` 与 `docs/data/` 自动同步资源和JSON，**无需手工复制进app**。入口见 `app/build.gradle.kts` 的 prepareGameAssets / prepareGameResources。
- 图标使用现有透明PNG，不拿 `art/` 的白底源图直接替代。尺寸和显示规则查06；房间原图放大后用于手机展示，不等于新增高清原画。
- 对应关系：days.orderIds → orders；days.room → room_{room}_{before|after}.webp；items.asset → 同名drawable；dialogue.who → 同名猫头像。
- 订单表由 `tools/gen_orders.py` 生成；改数值应同步生成Markdown和JSON，不分别手填。其他生成脚本先读脚本，再检查输出差异。

## 当前实现与边界

主界面和修缮页是原生Compose，不是WebView。维持7×9棋盘稳定槽位、按钮交付、拖放入仓与引擎售价，不用网页简化规则覆盖正式逻辑。

正式音频已接入：触发规则在 `core` 的 `SoundCues.kt`，播放在 `app` 的 `audio/GameAudio.kt`，对应表见 [15 §7.1](docs/15-音效与BGM.md)。换音频只需替换 `android-assets/audio/` 下同名文件；新增音效要同时加 `Sfx` 枚举，`SoundCuesTest` 会检查文件与枚举一一对应。BGM 循环接缝、六只猫是否可区分等听感项仍需真机人工试听。封面字体再分发授权仍须素材提供者确认，授权文件不能删除。

2026-11-19清理删除了35张旧木托变体和无调用的RestorationDecor.kt，原透明生成器、纹理图片及工具脚本保留。旧Figma组件统一放在 [历史资料目录](docs/archive/README.md)，不是当前视觉依据。

## 验收与记录

2026-12-02用户将远端 `main` 本次更新（`58d0d7c`，UI／流程修复与果冻动效）记作0.3.2，应用版本改为 **0.3.2 / versionCode 5**。本轮源码变化仅为版本配置，其余为迭代记录与验证索引；不开新分支，不打标签或发布Release。本机Gradle JVM配置、APK和缓存不纳入Git。

本轮55项核心测试强制重跑通过，调试构建及签名校验通过，Lint为0错误、11条警告。最新验证、APK归档与校验值见 [0.3.2验证索引](docs/iterations/v0.3.2-20261202-verification.json) 与 [版本记录](docs/版本迭代记录.md#2026-12-02-032-ui流程修复与果冻动效更新)。本轮未运行设备端测试；历史Android测试和截图保留各自版本范围，不代表0.3.2设备验收。

0.3.2之后接入正式音频（SoundCues／GameAudio），未改版本号：`:core:test` 62/62、Android 16模拟器全量 `connectedDebugAndroidTest` 51/51，Lint为0错误、19条警告；详见 [CHANGELOG](CHANGELOG.md) 与 [版本记录](docs/版本迭代记录.md)。该测试结果不回写为0.3.2的验证。

先前 `codex/problems-v1` 已合入main，且本地和远端分支均已按用户要求删除；提交历史仍保留。
