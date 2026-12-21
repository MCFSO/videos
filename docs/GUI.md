# 播放器界面：VLC 布局的 Material Design 3 主界面 + F10 小控制条

视频**始终在方块面上播放**。界面只是本地播放器式的控制器：不复制画面、不另开预览窗口。
有两套界面：

| V 主界面：VLC 布局 + Material Design 3（`docs/images/vlc-main.png`） | F10 小控制条：只有播放键、±10 秒、进度条、关闭 |
| --- | --- |
| ![VLC 布局的 Material Design 3 主界面](images/vlc-main.png) | ![F10 小控制条，拖动时在墙上预览](images/quick-scrub.png) |

> **视觉规范：Material Design 3 baseline dark**（令牌在 `M3.java`）。**布局与操作流程**参考 VLC
> 这种桌面本地播放器：菜单栏、工具栏、左侧播放列表、右侧输出区、底部进度条、状态栏；**没有采用
> VLC 的配色、方形风格或素材**。组件细节对着所给 **ModernUI** 源码（`MaterialTheme.java` 及
> `material/drawable/`）的 Material 3 实现核对：filled / tonal / outlined 按钮状态色、12% / 38%
> 禁用透明度、primary/secondaryContainer 滑轨、primary 10% halo、4dp 宽的竖向 slider 把手、
> 选中 tab 的 primary 文本和 3dp indicator、4dp 圆角的 outlined text field、surfaceContainer +
> 4dp 圆角的 popup menu。没有复制 ModernUI 代码或引入依赖（LGPL-3.0-or-later），绘制全部用
> `GuiGraphicsExtractor` 原语重写。
>
> 选区/屏幕在方块上的概念参考 **MusesPlayer**（GPL-3.0）：屏幕是方块面、在世界里用准星点选区域、
> 世界空间进度条 / ScreenHud；**没有复制它的代码或 GUI 素材**。VLC 的图标与商标资源也没有使用。

## 1. 按键

| 按键 | 默认值 | 作用 |
| --- | --- | --- |
| 播放器主界面 | **V** | 打开/关闭主界面；在 F10 小控制条里按 V 会切回主界面 |
| 小控制条 | **F10** | 打开/关闭屏幕底部的小控制条；在主界面里按 F10 直接切到小控制条 |
| Esc | | 关闭当前界面；选区域时按 V 取消回到主界面；URL 输入框里先取消输入 |
| 空格 | | 播放 / 暂停 |
| ← / → | | 后退 / 前进 10 秒（主界面；小控制条也支持） |
| ↑ / ↓ | | 音量 ±5%（主界面） |

两个键位都是可重绑的 KeyMapping：`key.videos.open_player`、`key.videos.scrub_preview`。

## 2. V 主界面（VLC 布局 + Material Design 3）

![在 V 主界面选区域后准备播放](images/vlc-region.png)

窗口（基准 560×320 逻辑像素，按窗口等比缩放，最大 1.35×）：`surfaceContainer` 底、`surfaceContainerHighest`
顶带、28px 圆角 modal 形表面 + tonal shadow；标题栏、菜单栏、工具栏、主进度条、播放列表/视频墙标签、输出面板和状态栏按 VLC 的顺序排布。

* **标题栏**：primary 色圆角播放图标、「Videos Player / 方块视频播放器」、standard icon button 式最小化/最大化/关闭（hover 用 onSurface 8% state layer，关闭/最大/最小带 errorContainer 提示）。
  最小化 = 缩成 F10 小控制条，最大化 = 提示窗口已适配屏幕，关闭 = 退出。
* **菜单栏**：媒体、播放、音频、工具、帮助；点击展开下拉菜单。
  * 媒体：选择播放区域… / 刷新媒体库 / 取消待用区域 / 退出播放器
  * 播放：播放/暂停、后退 10 秒、前进 10 秒、停止、小控制条（F10）
  * 音频：音量 ±5%、静音/取消静音、清除手动音量
  * 工具：刷新媒体库 / 刷新视频墙 / 音量恢复 100%
  * 帮助：快捷键说明 / 关于
* **工具栏**：primary 色 filled FAB 播放/暂停圆键、上一面墙、下一面墙、停止（hover 8% state layer）；主色 filled 按钮「选择区域」、secondaryContainer tonal 按钮「网络串流」、
  「F10 小控制条」三个按钮；右侧扬声器静音键与音量滑条（覆盖这面墙的手动音量，并显示在
  `WallRegistry.volumeOverride`）。
* **主进度条**：M3 slider —— 4px 轨道（未播放段 `secondaryContainer`，已播放段 `primary`）、4×24px 竖向 pill 把手（拖动时收窄到 2px）+ primary 10% halo，两端时间码；可点击/拖动，**松手才跳转**（本地墙 `VideoPlayer.seek`，
  服务器墙 `/videosrv seek`）。主界面只做普通跳转；实时预览拖动是 F10 的职责。
* **左侧标签页**：
  * **播放列表**：列出 `<游戏目录>/videos/` 下支持的本地文件（mp4/mov/webm/mkv/avi/flv/ogg/ts/gif/音频），
    点击选中，双击播放；滚轮滚动。文件按名称排序。
  * **视频墙**：列出当前维度的本地墙和服务器墙（本地 primary / 服务器 tertiary 图标），点击选中输出目标。
* **右侧输出面板**：
* 没有待用区域也没有墙：新手引导 + 主色 filled 按钮「选择播放区域」。
  * 选完区域后：显示新区域的尺寸、朝向、空气格提示；自动预选播放列表里的第一个视频，
点主色按钮「开始播放」即创建并播放（也可在左侧双击视频）。
  * 选中已有墙：类型（本地/远程）、区域尺寸与朝向、状态（播放中/已暂停/已停止/等待解码）、
    分辨率、时间；只显示「输出到方块面」的说明图标，**不内嵌第二份视频画面**。
* **网络串流输入框**：右下角单行输入框，点一下或点「网络串流」后输入/粘贴 `http(s)://…` 视频直链，
  Enter 打开（有待用区域→在新区域播放；否则替换当前选中的本地墙源）。支持 Ctrl+V、Backspace。
* **状态栏**：操作反馈（选区结果、跳转、错误/提示）；右侧显示 `F10 小控制条 · Esc 关闭`。

### 「点几下选区域播放视频」的流程

1. 按 **V** 打开主界面。
2. 点主色「选择区域」（或向导里的「选择播放区域」）。主界面收起，回到游戏世界；
   屏幕顶部有 `primaryContainer` 提示条。
3. 把准星对着要当屏幕的那面方块，**左键**点第一个角的方块；再**左键**点同一面、同一朝向的对角的方块。
   * 右键撤销上一个角；**V** 取消选区并回到主界面。
   * 两个角必须在同一平面/同一朝向（否则提示并保留第一个点）；单边最大 64 格。
4. 第二个角点下后自动回到主界面，右侧出现「新播放区域：N × M 格 · 朝向」，并提示哪些格子是空气
   （空气格不显示画面）。
5. 在左侧「播放列表」点一个视频（默认已选中第一个），点「**开始播放**」或双击视频。
   自动生成本地墙名 `screen1`、`screen2`…，写入 `config/videos-walls.json` 并立即在选中的方块上播放。
   也可用网络串流输入 http(s) 直链。

> 选中区域上的两个角只是同一个轴对齐矩形面；不需要 4 个角，也不要求区域里原本已经有视频墙。
> 空气/非完整方块格不会出画面（和 `/videos create` 一样逐格贴图）。想先摆满方块再选区也可以。

### 让已有本地墙播别的视频

在「视频墙」标签选一面**本地**墙，然后双击播放列表里的文件：把该墙的 source 替换为这个文件并从头播放
（保留墙名和区域）。**服务器墙**只提供播放/暂停/停止/进度/音量控制，不能从本地覆盖 source；
要新建本地播放请先选区域。这是为了避免客户端偷偷改动服务端的权威定义。

## 3. F10 小控制条

![小控制条拖动到 30%，墙上预览 1.800 秒的帧](images/quick-scrub.png)

打开 F10 时只有屏幕底部一条 448×40 逻辑像素的深色胶囊（最大 1.15×），没有大窗口、没有模糊背景；
墙上的视频保持清晰。内容从左到右：

* primary 色 **播放/暂停** 圆键（14px 半径，hover 用 onPrimary 8% state layer，未解码时用 onSurface 12%/38% 禁用态）；
* 图标 **±10 秒**；
* 当前时间 / 进度条（236px，轨道 `secondaryContainer`，激活段 primary、拖动预览时切 tertiary；竖向 4×24px 把手，按下收窄到 2px，halo 为 10% accent）/ 总时长；
* **关闭** ×。

打开时墙继续正常播放。行为：

* **按住进度条拖动**（左键按下→移动→松开）：
  1. 记下原位置和原先暂停/播放状态；`WallRegistry.setScrubHold(key, true)` 冻结这面墙的
     `PlaybackSync` 自动推进和距离活跃切换；
  2. `player.setPaused(true)`，把目标位置直接交给墙当前的 `VideoPlayer.previewSeek(target)`；
     鼠标每次移动只更新目标，`tick` 里每帧合并为最多一次 previewSeek；
  3. **预览画面直接出现在这面方块墙上**（`VideoPlayer` 的暂停态单帧解码），进度条即时跟手；
  4. **松开鼠标才应用**：本地墙 `player.seek(target)`；服务器墙发
     `/videosrv seek <名字> <秒>`；恢复原先的播放/暂停状态（本地墙直接恢复，服务器墙放开 hold 由
     `PlaybackSync` 对齐新时间轴）。出现 1.5 秒的 M3 snackbar（inverseSurface / inverseOnSurface）「已跳转到 mm:ss」。
* 拖动中按 Esc/F10 关闭：取消预览并恢复到拖动前的位置/状态，不提交。
* 不拖动时：播放/暂停键和 ±10 秒直接控制当前墙；V 切回 VLC 主界面；Space/←/→ 也可用。
* 目标墙的选取顺序：从主界面带入的墙 → 准星正对且正在解码的墙 → 上次选过的墙 → 最近的在解码墙。
  没有可选墙时胶囊内给出「没在解码的视频墙 · F10 / Esc 关闭」。

### 世界里的 HUD / 进度条（MusesPlayer 概念）

![看着视频墙时的左上角 HUD 与墙底边的世界空间进度条](images/hud-world-bar.png)

不打开任何界面、准星对着正在播放的墙（32 格内原版方块拾取命中墙的贴图面）时：

* 左上角一张小卡：文件名、当前位置 / 总时长、细进度条、`播放中/已暂停 · V 播放器 · F10 小控制条`；
* 墙的底边画一条**世界空间进度条**（真正贴在方块面上的几何四边形，`WallRenderer` 用 1×1 纯白纹理
  `SolidTexture` + `entityCutout` 顶点色绘制，贴在视频前 0.008 格）：`secondaryContainer` 轨道 + primary 填充 + 竖向把手（onPrimaryContainer）。
准星看着的墙或 F10 控制的墙显示；F10 预览时填充切到 `tertiary` 并跟预览位置。
* 可在 `config/videos-client.json` 关掉：`"screenHud": false` / `"worldSeekBar": false`。
* 选区过程中 HUD 换成 primaryContainer 提示条：第一步/第二步/撤销/取消说明。

## 4. 引擎和接线

* `VideoPlayer`：暂停态 seek 后解一帧（`stepWhilePaused`）、`previewSeek(long micros)`；
  F10 预览和主界面停在暂停位置时都靠它把新位置画到墙上。
* `WallRegistry`：`SCRUB_HOLD` 集合；`setScrubHold/isScrubHeld`；tick 中对 held 墙跳过
  `PlaybackSync.drive` 与 `setActive`，但距离/扫描仍更新；`closeAll` 清空 hold。
* `WallRenderer`：在提交完视频后追加世界进度条（`submitProgressBars/emitProgressBar/barQuad`）；
  底边坐标与格子四边形的 P1(u=0,v=1) 角对应，六朝向统一。
* `VideoHud`：静态 `lookingKey/controlKey/scrubPreview`，Fabric 用
  `HudElementRegistry.addLast(VideoHud.LAYER_ID, VideoHud::render)`，NeoForge 用
  `NeoHudLayers` 监听 `RegisterGuiLayersEvent` 并 `registerAboveAll`。
* `RegionPicker` + `MinecraftInputMixin`（common mixin）：
  `Minecraft#startAttack` 左键选择、`startUseItem` 右键撤销、`continueAttack` 取消挖掘；
  选区时不挖方块/不使用物品，也不会自动开屏。mixin 在 `videos.mixins.json` 的 client 列表注册。
* `VlcPlayerScreen`：主界面；`QuickControlScreen`：F10 小控制条；`VideoGuiKeys`：两个全局键。
  V 在无 Screen 时打开主界面；F10 在有准星目标时打开小控制条；两个界面在 `keyPressed` 里互相切换。
* 本地选区新墙通过 `WallRegistry.put(WallSpec)` 保存，沿用已有的本地墙持久化/尺寸/渲染/同步模型。

### 文件

```
common/src/main/java/org/mcfso/videos/client/gui/
  VlcPlayerScreen.java    VLC 布局的 Material Design 3 主界面（媒体库/视频墙/区域/URL/进度/音量）
  QuickControlScreen.java F10 小控制条（拖动=墙上预览拖动）
  RegionPicker.java       准星选区域（两个对角、撤销、取消、生成 WallSpec）
  VideoHud.java           选区提示 + 看墙时左上角 HUD + looking/control 状态
  VideoGuiKeys.java       V / F10 全局键与界面切换
  UiDraw.java / M3.java   绘制原语 + Material Design 3 baseline dark 颜色/形状/状态层令牌
  (GuiPreview.java / VideoPlayerScreen.java 已删除：不再有窗口内预览或大控制面板)
common/src/main/java/org/mcfso/videos/mixin/MinecraftInputMixin.java
common/src/main/java/org/mcfso/videos/player/SolidTexture.java
neoforge/src/main/java/org/mcfso/videos/neoforge/NeoHudLayers.java
```

## 5. 验证

Fabric 实机实跑（`-Pscreentest -Pguitest -Pwinwidth=1280 -Pwinheight=720`，GUI 逻辑 427×240，截图 1280×720）：

```
GUI: V key pressed
GUI main opened at 427x240
GUI screenshot (VLC-style main)
GUI: F10 from main -> quick controls
GUI screenshot (F10 quick bar)
GUI: mouse down on quick bar slider at 56%
GUI screenshot (dragging, wall preview at 56%)   ← 墙上视频帧 = 3.367s (testsrc2 内嵌 timecode)
GUI: dragged to 30%
GUI screenshot (dragging, wall preview at 30%)   ← 墙上视频帧 = 1.800s
GUI: released -> seek applied
GUI screenshot (after quick seek)               ← 位置提交后墙继续播放
GUI: Esc closed quick bar
GUI: V again for region flow
REGION: first corner 6, 84, 2
REGION: pending=3 × 2 face=north air=6
REGION: pending pane screenshot
REGION: clicked start playback, pending=false screen1=true
REGION: screenshot after creating screen1
REGION: closed by test
```

* F10 拖动预览走的是**服务器墙**（`/videosrv seek`）；另用 `-Plocaltest`（`live walls=1 specs=1 remote=0`，
  日志有 `videos: 播放状态 -> 暂停 / 继续`）在**本地墙**上跑过同一套走查，走的是 `VideoPlayer.seek`。
* 选区流程的自检用代码模拟两次准星拾取（墙上方 3×2 空气区块，所以 `air=6`；只验证选角/确认/
  生成 `screen1`，空气区当然不出画面）。**真实鼠标选方块**要等桌面解锁后走
  `MinecraftInputMixin` 再点一遍；mixin 已随客户端启动加载（`defaultRequire: 1`，注入失败会启动报错）。
* F10 小控制条拖动时背景不模糊；HUD + 世界进度条在无界面时有单独截图（选完 `-Pscreentest` 的那张）。
* NeoForge：`NeoHudLayers` / 新 mixin 只做了 CI 编译打包验证，无本机实机启动。
