# 播放器 GUI（Material Design 3）

客户端按 **V** 打开播放器；按 **F10** 进入「预览拖动」模式，鼠标移到/拖动进度条时
预览区实时显示目标时刻的画面，进度条上方还会弹出带时间码的预览气泡，松开鼠标即把进度应用到墙上。

| 普通模式 | F10 预览拖动 |
| --- | --- |
| ![播放器](images/gui-player.png) | ![预览拖动](images/gui-player-scrub.png) |

> 设计参考了附件 ModernUI 的 Material 主题与 `SeekBar` 交互模型（`onStartTrackingTouch` →
> `onProgressChanged` → `onStopTrackingTouch` 和 `AbsSeekBar` 的滑块/轨道/涟漪层次）。
> 附件本身是 LGPL-3.0 的独立 UI 运行时，本项目**没有复制它的代码或依赖它**；
> 这里的界面、绘制、输入全部用 Minecraft 26.3 的 `Screen` / `GuiGraphicsExtractor` 现写，
> 视觉规范采用 Material Design 3 baseline。

## 1. 按键

| 按键 | 默认值 | 作用 |
| --- | --- | --- |
| 打开播放器 | **V** | 游戏内（没有其它界面时）打开；界面里再按一次关闭。可在「选项 → 控制」里改 |
| 预览拖动 | **F10** | 界面内切换预览拖动模式；也可以改键 |
| 空格 | | 播放 / 暂停 |
| ← / → | | 后退 / 前进 5 秒 |
| ↑ / ↓ | | 音量 ±5% |
| Esc | | 关闭（等同 V） |

键位在「控制」里是两个可重绑的 KeyMapping：`key.videos.open_player`、`key.videos.scrub_preview`。

## 2. 界面结构

一张居中的 Material 3 modal card（448×322 逻辑单位的画布，按窗口大小等比缩放）：

* **Scrim**：深色渐变（`#141218` 60%→86%），不使用菜单背景/全景模糊。
* **Surface**：`surfaceContainerHigh`（`#2B2930`）+ 28px extra-large 圆角 + soft shadow
  （M3 tonal elevation 的近似）。
* **Header**：`Title Large` 文件标题（1.35× 字号，带轻微阴影保证视频表面上可读）；
  下面 `Label Medium` 副标题「视频墙 · 墙名 · 640×360」。
* **Wall switcher**：‹ `1/3` › standard icon buttons（32dp 命中区，8% hover state layer），
  切换当前维度的本地/服务器墙；单墙时禁用并降为 38% 不透明度。
* **Close**：右上角标准 icon button（X）。
* **Preview surface**：`surfaceContainerLowest`（`#0F0D13`）16px 圆角、2.29:1 画幅；
  视频按真实宽高比居中 letterbox，四角再用底色削圆（`maskCorners`）。这块预览由 GUI
  自己的静音解码器输出，不依赖墙是否正在解码/在不在视野里。
* **Timeline**：M3 slider —— 4px 轨道（inactive `outlineVariant`，active `primary`）、
  4×28px 的 pill handle（hover 时 36px 高 + 14px primary 12% halo）。
  左右两端 `Label Medium` 显示当前/总时长；中间一行是状态/操作提示。
* **Transport**：filled tonal play FAB（44px 圆，`primaryContainer` / `onPrimaryContainer`，
  hover state layer 8%）；两侧是 ±10 秒的 standard skip icon buttons；图标全部用
  fill 几何形状画（圆角三角、竖条），没有贴图/字体图标依赖。
* **Volume**：右侧「音量」标签 + 小型 M3 slider（100px 轨道、4×16/20px handle）+ 百分比。
  拖过以后走 `WallRegistry` 的手动音量覆盖（不再被距离衰减每 tick 覆盖）。
* **Badges / bubble**：
  * 进入预览模式后预览左上角出现 `tertiaryContainer` 的「预览 mm:ss」pill；
  * 鼠标在进度条上/拖动时，进度条上方弹出预览气泡：`surfaceContainerHighest` 12px 圆角
    + elevation shadow，里面是 144×81 的当前帧缩略图和时间码（和预览区同一纹理，双次 blit）；
  * 中间状态行：`播放中 · 按 F10 拖动进度条预览` / `已暂停 · …` / `预览模式 · 拖动进度条，松开应用`，
    跳转后短暂显示 `已跳转到 mm:ss`。

### 状态

| 状态 | 表现 |
| --- | --- |
| 正在打开（后台解析媒体 / 下载 http 直链 / 打开解码器） | 预览区中央 12 点渐隐 spinner + 「正在载入预览…」 |
| 加载失败 | `errorContainer` 圆底 + ✕ 图标，`error` 色标题「预览加载失败」+ 错误详情 |
| 没有任何当前维度的墙 | `secondaryContainer` 大圆 + play 图标，headline「还没有视频墙」，下面给出 `/videos create …` 用法 |
| 目标墙在同步中被删 / 换源 | 自动选择下一面墙 / 重新载入预览 |

## 3. 交互细节

* **只有进入 F10 模式后进度条才能拖动**；普通模式下点进度条只提示
  「按 F10 开启预览拖动」。这样预览解码不会误触。
* 进入 F10 模式：
  1. 记住当前权威播放位置；预览播放器 `setPaused(true)` 并 `previewSeek(当前)`；
  2. 鼠标移到进度条上 → 按比例算出目标时间，`VideoPlayer.previewSeek` 在暂停状态下
     抽出该时刻的一帧（解码线程在暂停分支里支持「seek 后解一帧」，见下）；
  3. 拖动时鼠标事件只更新目标，**每 tick 最多发一次 seek**（合并到最新目标，避免刷爆解码器）；
  4. 松开鼠标 → 把该时间提交给墙（本地墙 `VideoPlayer.seek`，服务器墙发
     `/videosrv seek <墙名> <秒>`），继续留在预览模式方便再调；
  5. 再按 F10 退出：预览回到跟随权威播放器。
* 拖动中若指针移出窗口/进度条范围，位置按 clamp 处理（0%/100%）。
* 预览播放器是静音独立解码器：不改墙的播放状态，也不会出现两个声音。
* **跟随时钟**：
  * 本地墙：跟随墙上 `VideoPlayer` 的 `isPaused()/positionMicros()/loop()`，
    暂停时 25ms、播放时 350ms 的容差，超出才 `seek`；
  * 服务器墙：用 `ServerClock.now() - startedAtMillis`（暂停取 `pausedPositionMillis`，
    按头尾 loop 取模）算出目标位置，跟随时同样带容差。
* 所以 GUI 打开时预览和墙是对齐的；服务器墙的暂停/继续/跳转都走 `/videosrv`
  时间轴命令，所有人仍然看到同一帧。
* 切换墙（‹ ›）会关掉旧的预览解码器、为新墙开一个，并退出预览模式。
* 换维度 / 删墙 / 关界面：`GuiPreview.close()` 会把解码器、帧槽、GPU 纹理一起释放；
  异步打开的结果如果晚到（已经切墙/关界面），在回调里直接关闭，不泄漏解码器。

## 4. 引擎侧的小改动

`VideoPlayer` 之前只会在播放状态下解码帧；暂停时 `seek` 只改时钟，画面不会更新。新增：

```java
private volatile boolean stepWhilePaused;   // 暂停状态下 seek 后解一帧

public void seek(long micros) {
    ...
    pendingSeekUs = target;
    stepWhilePaused = paused;                // 暂停时跳转/预览 → 解一帧
    ...
}

public void previewSeek(long micros) {
    if (!paused) setPaused(true);
    seek(micros);
    stepWhilePaused = true;
}
```

`decodeLoop()` 的暂停分支里：如果 `stepWhilePaused`，从帧槽 acquire 一块、调一次
`nextFrame0`、`publish`，然后继续睡眠；不推进播放时钟、不调用 `pace()`。
所以连续拖动时每次 `seek` 都会把最新目标对应的单帧放进 `ready`，下一帧渲染 `uploadTo`
就能看到预览；帧精确 seek 依旧由原生层的「丢弃 pts < target 的前导帧」保证。

其它：

* `WallRegistry` 增加 `find(key) / isRemoteKey / setVolumeOverride / volumeOverride`；
  音量覆盖值存在 `VOLUME_OVERRIDE`，tick 里若存在就用它代替距离衰减值。
* `WallEntry.appliedVolume()` 给 GUI 显示初始音量用。
* `ServerWalls.wall(id) / walls()` 让 GUI 能拿到服务器墙的真实名字（发给 `/videosrv` 命令）
  和当前墙列表。
* 按键：Fabric 用 `KeyMappingHelper.registerKeyMapping`；NeoForge 用
  `RegisterKeyMappingsEvent.register`（`NeoKeyMappings`）。打开逻辑共用
  `VideoGuiKeys.tick(Minecraft)`。

## 5. 文件和配色

```
common/src/main/java/org/mcfso/videos/client/gui/
  M3.java                 颜色角色 / shape scale / state layer 常量
  UiDraw.java             圆角 surface、outline、shadow、icon、排版等绘制原语
  GuiPreview.java         GUI 自己的异步静音预览解码器 + VideoTexture
  VideoPlayerScreen.java  Screen：布局、输入、拖动预览、播放控制、绘制
  VideoGuiKeys.java       V / F10 的 KeyMapping 与全局打开逻辑
```

Material 3 baseline dark 主要色值：`primary #D0BCFF`、`onPrimary #381E72`、
`primaryContainer #4F378B`、`onPrimaryContainer #EADDFF`、`secondary #CCC2DC`、
`secondaryContainer #4A4458`、`onSecondaryContainer #E8DEF8`、`tertiary #EFB8C8`、
`tertiaryContainer #633B48`、`onTertiaryContainer #FFD8E4`、`error #F2B8B5`、
`surface #141218`、`surfaceContainerLowest #0F0D13`、`surfaceContainerLow #1D1B20`、
`surfaceContainer #211F26`、`surfaceContainerHigh #2B2930`、`surfaceContainerHighest #36343B`、
`onSurface #E6E0E9`、`onSurfaceVariant #CAC4D0`、`outlineVariant #49454F`。
shape scale：xs 4 / s 8 / m 12 / l 16 / xl 28；state layers：hover 8%、pressed 12%、
dragged 16%、disabled 38%。
