# videos — 把视频贴到任意方块的面上（精简 FFmpeg + JNI + MC 26.3）

[![build](https://github.com/MCFSO/videos/actions/workflows/build.yml/badge.svg)](https://github.com/MCFSO/videos/actions/workflows/build.yml)

用模板工程（Architectury：`common / fabric / neoforge`）搭的 Mod：自己裁剪一份 FFmpeg，
用 C API 解码，JNI 把每一帧 RGBA 直接写进 Minecraft 的 `NativeImage` 内存，
再经 `GpuDevice / CommandEncoder` 上传成纹理，最后在 `LevelRenderer#submitFeatures`
里把贴合墙面的四边形塞进 26.3 的渲染管线。

* **客户端**：负责解码 + 渲染 + 播放；纯客户端时也能自己用 `/videos` 建墙。
* **服务端（同一份 mod 装到服务器即生效）**：权威保存墙定义，**只下发「位置 + 网址 + 时间轴」**，
  不传任何视频数据；带宽上是几十字节级别。
* 不注册任何方块/物品：墙就是「你指定的那面普通方块」，所以插件服、原版服、整合包服都能用。
* **播放器界面**：按 **V** 打开 VLC 布局、Material Design 3 视觉的主界面：本地 `videos/` 媒体库、视频墙列表、播放/音量/进度；
  点「选择区域」后在方块上点两个对角、选个视频就能在该区域播放。按 **F10** 是屏幕底部的小控制条，
  拖进度条时预览帧直接显示在方块墙上，松手才跳转。

| 视频贴在普通方块的墙面上（7×4 格，服务端下发） |
| --- |
| ![视频墙](docs/images/wall-video.png) |

* 视频：H.264 / HEVC / VP8 / VP9 / AV1 / MPEG-4 / MPEG-2 / MJPEG / GIF
* 容器：MP4/MOV、WebM/MKV、AVI、FLV、OGG、TS、GIF、WAV、MP3…
* 音频：AAC / MP3 / Opus / Vorbis / FLAC / AC-3 / E-AC-3 / ALAC / PCM → S16 / 48kHz / 立体声
* 原生库：五平台各一份裁剪版 FFmpeg（Windows 5.7 MB / Linux / macOS），全在 jar 里

---

## 1. 玩家的用法

从 [Releases](https://github.com/MCFSO/videos/releases) 下**一个 jar** 就够了，丢进 `.minecraft/mods/`：

| 加载器 | 下哪个 | 还需要 |
| --- | --- | --- |
| Fabric | `videos-fabric-*.jar` | Fabric Loader ≥ 0.20.1 + Fabric API + Architectury API |
| NeoForge | `videos-neoforge-*.jar` | NeoForge ≥ 26.3 + Architectury API |

两者都要 Java 25。视频放 `<游戏目录>/videos/`，也可以用绝对路径或 http(s) 直链。

**五套原生库（裁剪版 FFmpeg）都打在同一个 jar 里**，运行时按 `os.name` / `os.arch` 自动挑，
释放到 `<游戏目录>/videos-natives/` —— 不用另外放库文件，也不用装 FFmpeg：

| 平台 | jar 内路径 |
| --- | --- |
| Windows x64 | `natives/windows-x64/videos_ffmpeg.dll` |
| Linux x64 | `natives/linux-x64/libvideos_ffmpeg.so` |
| Linux arm64 | `natives/linux-arm64/libvideos_ffmpeg.so` |
| macOS Intel | `natives/macos-x64/libvideos_ffmpeg.dylib` |
| macOS Apple Silicon | `natives/macos-arm64/libvideos_ffmpeg.dylib` |

### 单人 / 自己建墙（`/videos`）

```
/videos create big 5 3 demo.mp4     # 准星对着方块，一步建墙；从锚点朝你铺开
/videos size big 9 5                # 方块摆大了，原地改尺寸
/videos move big                     # 换位置（准星重新锚定）
/videos source big demo2.webm        # 换片
/videos list | remove big | clear
/videos play|stop|pause|resume big   # 单面墙控制
/videos volume big 60 | seek big 12.5
/videos audio big                    # 排查“没声音”
/videos help | status
```

### 服务器建墙（`/videosrv`，**所有玩家都能用**）—— 全场同步

```
/videosrv create lobby 9 5 https://cdn.example.com/movie.mp4
/videosrv size lobby 12 7
/videosrv pause lobby | resume lobby | seek lobby 30 | loop lobby on
/videosrv list | remove lobby | clear confirm | revision
```

定义存在 `<世界目录>/videos-walls.json`，重启自动恢复；玩家进服自动同步。
谁都能建墙（不设权限门槛），每次改动都会在服务端日志留一行 `[audit] <玩家> -> <动作>`；
`/videosrv clear` 需要再敲一次 `confirm` 才会真删。

### 播放器界面（V 主界面 / F10 小控制条）

视频**始终在方块面上播放**；界面只是本地播放器式的控制器，不在窗口里重放画面。

| V：VLC 布局 + Material Design 3 | F10：小控制条，拖动时预览直接出现在墙上 |
| --- | --- |
| ![VLC 布局的 Material Design 3 主界面](docs/images/vlc-main.png) | ![F10 小控制条](docs/images/quick-scrub.png) |

* **V**（默认键，可在「控制」里改）：打开/关闭主界面。**布局与操作流程**像 VLC 本地播放器：媒体库/播放列表、
  已存在的视频墙列表、工具栏、进度条、音量、网络串流输入框、媒体/播放/音频/工具/帮助菜单。
  **视觉是 Material Design 3 baseline dark**：primary/secondaryContainer/tertiary 色彩角色、filled/tonal 圆按钮、
  state layer、竖向 slider 把手、primary 文字+3dp indicator 的 tabs、4dp 圆角 outlined 输入框；组件细节对照
  新提供的 **ModernUI** 源码 `MaterialTheme.java`（仅参考实现、未引入依赖、未复制代码）。
* **选择区域 → 播放**：点「选择区域」→ 回世界用准星左键点两个同面、同朝向的对角方块（右键撤销、V 取消）
  → 自动回到主界面 → 在播放列表点一个视频（或输入 http(s) 直链）→ 点「开始播放」/双击视频。
  区域自动存成 `screen1`、`screen2`…，立即在这些方块上播放；空气格不出画面会提前提示。
  已有本地墙可以在「视频墙」标签选中后双击一个新文件换源；服务器墙只接受播放/暂停/跳转控制。
* **F10**（也可改）：打开屏幕底部的小控制条，只有播放/暂停、±10 秒、进度条、时间和关闭；
  不模糊、不压暗背景。**按住拖进度条**时直接在这面墙的 `VideoPlayer` 上做暂停态单帧 seek：
  预览画面就在方块上实时变化，**松开才应用**（本地墙 `seek`，服务器墙 `/videosrv seek`）。
  按 Esc/F10 关闭；拖动中关闭会取消并恢复原位置。
* 看墙时还有 MusesPlayer 概念的小 HUD（左上角状态条）和贴在墙底边的世界空间进度条；可在
  `config/videos-client.json` 用 `screenHud` / `worldSeekBar` 关闭。
* 细节、流程、文件与验证见 [docs/GUI.md](docs/GUI.md)。

### 客户端配置 `config/videos-client.json`

```json
{
  "maxWidth": 960,      // 解码宽度上限；越大越清晰也越吃 CPU/内存
  "volumeScale": 1.0,   // 距离衰减后再乘这个系数
  "screenHud": true,    // 准星看着视频墙时，左上角显示文件名/时间/进度小卡
  "worldSeekBar": true  // 墙的底边显示世界空间进度条
}
```

---

## 2. 画面怎么贴上去

* **严格依附方块**：画面是**逐格**提交的，只有那一格是“实心完整方块”才出四边形；
  挖掉方块画面就缺一块，补上方块 0.3 秒内自动补回，不需要重新执行命令。
* **必须是完整方块**：`!isAir && isSolidRender`，台阶/栅栏/半透明方块不参与。
* 视频按区域拉伸铺满（不做黑边），比例最好和屏幕接近；音量为 48 格内线性衰减。
* **一次性挂大量方块**：先用 `/videos size` 定好区域，再补方块，补一块出现一块。

---

## 3. 服务端同步（重点）

```
服务端                                       客户端
/videosrv create ──► ServerWallStore           ServerWalls（重组/校验/应用）
                    （世界目录 JSON，revision）      │
                          │ 变更 → revision++       ▼
                          ▼                   WallRegistry.setRemote()
                   WallSyncService ──wire──►（s3 面墙按时间轴对齐播放）
                   · 只发 位置+网址+时间轴
                   · varint + 字符串表 + Deflate
                   · 增量 DELTA / 全量 SNAPSHOT（分片）
                   · 线程池编码、80ms 合并、在途背压
```

**只传三样东西**：贴在哪（维度/锚点/朝向/宽高）、播哪个网址、时间轴
（`startedAtMillis`、`pausedPositionMillis`、`paused`、`loop`）+ 每包的 `serverNowMillis`。
**不传任何视频数据**，也不传像素、不传帧、不传帧率。

客户端用 `服务器当前时间 − startedAtMillis` 算目标进度，偏差 > 500 ms 才 seek 一次，
所以全场看到同一帧，而网络上只花几十字节。

**实测体积**（离线跑出来的数）：

```
n=   1  原始=    80  deflate=   86  采用=原始  实际body=    81  每面墙≈81.0 字节
n=  20  原始=   536  deflate=  258  采用=压缩  实际body=   259  每面墙≈13.0 字节
n= 100  原始=  2536  deflate=  881  采用=压缩  实际body=   882  每面墙≈8.8 字节
n= 1000 原始= 27684  deflate= 9129  采用=压缩  实际body=  9130  每面墙≈9.1 字节
```

整包（含 21 字节头）：1 面墙 78 字节、20 面墙 280 字节、1000 面墙 9.1 KB（一个包）；
改一面墙的增量 78 字节、删一面墙 27 字节。

**高并发相关的做法**（都在 `WallSyncService`）：

| 措施 | 说明 |
| --- | --- |
| 编码/压缩在独立线程池 | 默认 `max(1, min(4, cores/4))` 条 daemon 线程，不占服务端 tick |
| 每玩家 `known/sent/inFlight` | 一帧内多次改动合并成一次发送 |
| 80 ms 最小间隔 + 在途保护 | 天然背压，玩家卡也不会堆积任务 |
| SNAPSHOT 按 revision 缓存 | 多人共享同一份压缩结果（LRU 8 份） |
| 单墙改动走 DELTA，超过 16 个 op 自动退回 SNAPSHOT | 常见改动几十字节 |
| body > 20 KB 自动分片 | 不会撞原版 32767 字节上限 |
| 直写 Netty channel | `ServerPlayNetworking.send` → `Connection.send`，不占主线程 |

**给插件留的接口**（`docs/PLUGIN_API.md`）：插件可以完全不装本模组的服务端，
直接用 `player.sendPluginMessage(plugin, "videos:wall_sync", bytes)` 灌同样格式的包；
装了模组服务端时，也可以用 Java 接口 `VideoWallApi.upsert/update/remove` 从别的模组里建墙。

---

## 4. 架构

```
/videos create <名字> <宽> <高> <媒体>  ──►  WallSpec(名字, 维度, 锚点, 朝向, 宽, 高, 媒体, 启用,
                                                      startedAt, pausedPos, paused, loop)
                          │  （锚点 = 准星命中的方块，朝向 = 你看到的那一面）
                          ▼
                    WallRegistry（本地 config/videos-walls.json + 服务器下发的 REMOTE 表）
                    每 tick：创建/释放播放器、按距离调音量、只让最近 4 面墙解码、
                            服务端墙按时间轴对齐（PlaybackSync）
                          │
                          ▼
LevelRendererSubmitMixin  @Inject(LevelRenderer#submitFeatures, TAIL)
   └─ WallRenderer.submit(state, collector)
        ├─ PoseStack.translate(-camX, -camY, -camZ)
        ├─ 视锥/距离剔除
        └─ 逐格 SubmitNodeCollector.submitCustomGeometry(
              RenderTypes.entityCutout(texture.id()),
              每个方块面 4 个顶点：Position / Color / UV0 / UV1 / UV2 / Normal)
                          ▲
                          │ 每帧 uploadTo(NativeImage)
                     VideoPlayer（解码线程 + 4 个 NativeImage 帧槽）
                          │
                     FfmpegNative (JNI) ── videos_ffmpeg.dll
                          │
              libavformat → libavcodec → swscale → RGBA8888
                          │
              AudioTrack（音频线程）── 另一个原生句柄 → swresample → S16/48k → SourceDataLine
```

关键点：

* **两个原生句柄**：视频一个、音频一个，各自一套 `AVFormatContext`，两条线程互不阻塞。
* **帧槽**：4 块 `NativeImage`，解码线程只写自己持有的槽，渲染线程只上传取走的槽；
  `ready` 只保留最新帧，跟不上就丢帧；JNI 直接写 `getPixelBytes()`，零拷贝。
* **时钟**：本地墙用 `System.nanoTime()` 自己跑；服务端墙用服务器时间轴（见 §3）。
* **拖动**：`avformat_seek_file` 落在前一个关键帧，原生层丢掉 `pts < target` 的前导帧，帧精确。
* **纹理**：`RenderType` 只能按 `Identifier` 绑纹理，所以 `VideoTexture` 是个注册进
  `TextureManager` 的 `AbstractTexture`；`Identifier` 路径会做字符清洗（中文/大写/# 都能用）。
* **cutout 而非 translucent**：视频不透明，cutout 走不透明批次、写深度；translucent 的自定义几何体
  在 26.3 会被丢弃。调试开关 `-Dvideos.wall.type=translucent|solid`。
* 顶点“从墙外看逆时针”，u/v 左上→右下，所以看视频永远是正的；四边形外推 2 mm 防 z-fighting。

---

## 5. FFmpeg 精简

`.github/scripts/build-ffmpeg.sh`（MinGW-w64 / w64devkit；CI 也用它）：

```sh
--disable-everything --disable-autodetect --disable-programs --disable-doc --disable-debug \
--disable-avdevice --disable-avfilter --disable-network \
--disable-encoders --disable-muxers --disable-filters --disable-bsfs --disable-hwaccels \
--disable-indevs --disable-outdevs --enable-small --enable-w32threads \
--enable-protocol=file \
--enable-demuxer=mov,matroska,ogg,wav,flac,mp3,aac,avi,flv,mpegts,gif,image2,asf,mp4 \
--enable-decoder=aac,mp3,opus,vorbis,flac,ac3,eac3,alac,pcm_s16le,pcm_s16be,pcm_f32le,pcm_u8,\
h264,hevc,vp8,vp9,av1,mpeg4,mpeg2video,mjpeg,gif \
--enable-parser=h264,hevc,av1,vp9,mpeg4video,mpegvideo,mjpeg,aac,aac_latm,opus,vorbis,flac,mpegaudio,gif \
--enable-swscale --enable-swresample --extra-cflags=-O2 --extra-ldflags=-static
```

| 静态库 | 体积 |
| --- | --- |
| libavcodec.a | 5.76 MB |
| libswscale.a | 1.61 MB |
| libavutil.a | 0.89 MB |
| libavformat.a | 0.85 MB |
| libswresample.a | 0.16 MB |
| **videos_ffmpeg.dll** | **5.87 MB** |

解复用器：`aac asf avi flac flv gif image2 matroska,webm mov,mp4,m4a,3gp,3g2,mj2 mp3 mpegts ogg wav`；
协议只有 `file`（网络下载交给 Java `HttpClient`）。

---

## 6. 从源码构建

```bash
# 1) FFmpeg 源码
mkdir -p vendor && tar -xjf ffmpeg-snapshot.tar.bz2 -C vendor && mv vendor/ffmpeg-* vendor/ffmpeg

# 2) 裁剪编译（约 5~10 分钟）
FF_SRC=$PWD/vendor/ffmpeg W64DEVKIT=D:/tools/w64devkit .github/scripts/build-ffmpeg.sh

# 3) JNI DLL
FF_SRC=$PWD/vendor/ffmpeg W64DEVKIT=D:/tools/w64devkit .github/scripts/build-native.sh

# 4) 打包
./gradlew :fabric:build        # → fabric/build/libs/videos-fabric-1.0.0.jar（DLL 已在 jar 内）
```

开发期：

```bash
./gradlew :fabric:runClient -PquickPlay=dev               # 进存档
./gradlew :fabric:runClient -PquickPlay=dev -Pscreentest  # 垒墙 → 服务端建墙 → 改尺寸 → 截图
./gradlew :fabric:runClient -PquickPlay=dev -Pscreentest -Pguitest -Pwinwidth=1280 -Pwinheight=720
                                                           # V 主界面 → F10 小控制条 → 拖动墙上预览 → 松手 →
                                                           # 选区/创建 screen1 流程 → 截图
                                                           # 加 -Plocaltest 则用本地墙而不是服务器墙
```

---

## 7. 验证记录

**① 原生解码**（`build/natives/test_decode.exe`）：

```
FFmpeg libavcodec 63.28.100 / libavformat 63.21.100 (9.1.git)
video: out=640x360 src=640x360 fps=30.000 dur=6.00s has_audio=1
decoded 40 frames, last pts=1.300s
audio: read 581632 bytes in 71 chunks (3.03s @48k stereo)
```

**② JNI 编组**（JNI 直接调用，不启动游戏）：`decoded 30 frames, lastPts=966667us` / `after seek(2s): pts=2000000` / `OK`

**③ 同步包体积与回环**（离线编码/解码回环）：

```
单面墙 rev=1   body=57  包数=1 实际发送=78 字节    回环: 墙=1 删除=0 startedAt=-42000 paused=false
20 面墙 rev=2  body=259 包数=1 实际发送=280 字节   回环: 墙=20
增量 rev=3     body=57  包数=1 实际发送=78 字节    回环: 墙=1
删除 rev=4     body=6   包数=1 实际发送=27 字节    回环: 墙=0 删除=1
300 面墙 rev=5 body=2689 包数=1 实际发送=2710 字节 回环: 墙=300
```

**④ 服务端 → 客户端同步**（`-Pscreentest`：服务端 `VideoWallApi.upsert` → 改尺寸 → 截图）：

```
videos: -> Player712 全量同步 rev=0 4 字节/1 包
videos: 收到服务器墙快照 rev=0 (0 面)
videos[selftest] server upsert #1 'selftest' 5x3 rev=1
videos: 服务器墙增量 rev=1 ops=1 (1 面)
videos: 音频已打开 48000Hz/2ch, 缓冲 65536 字节, 输出设备=主声音驱动程序
videos: 视频墙 'srv1' 5x3 开始播放 demo.mp4 (音频=true, 640x360)
videos[selftest] server resize 'selftest' -> 7x4 rev=2
videos: 服务器墙增量 rev=2 ops=1 (1 面)
videos: 视频墙 'srv1' 7x4 开始播放 demo.mp4 (音频=true, 640x360)
videos[selftest] live walls=1 specs=0 remote=1 rev=2
```

**⑤ 音频链路**：打开 48k/2ch 输出、写出 16384 字节 PCM；离线版
不启动游戏也能单独验证打开音轨（`error=null`）。

**⑥ 命令树 / 几何模型**（Brigadier 离线解析）：

```
subcommands: clear create help list move pause play reload remove resume seek size source status stop volume
south  min=0,64,0    max=4,66,0   plane=1.0
north  min=-4,64,0   max=0,66,0   plane=0.0
east   min=0,64,-4   max=0,66,0   plane=1.0
west   min=0,64,0    max=0,66,4   plane=0.0
up     min=0,64,-2   max=4,64,0   plane=65.0
down   min=0,64,0    max=4,64,2   plane=64.0
```

**⑦ 播放器界面**（`-Pscreentest -Pguitest -Pwinwidth=1280 -Pwinheight=720`，427×240 GUI 逻辑坐标 / 1280×720 截图）：

```
videos[selftest] GUI: V key pressed                  ← 走真实 KeyMapping 点击
videos[selftest] GUI main opened at 427x240          ← V 打开 VLC 布局 + Material Design 3 主界面
videos[selftest] GUI screenshot (VLC-style main)
videos[selftest] GUI: F10 from main -> quick controls
videos[selftest] GUI screenshot (F10 quick bar)
videos[selftest] GUI: mouse down on quick bar slider at 56%
videos[selftest] GUI screenshot (dragging, wall preview at 56%) ← 墙上帧 timecode = 3.367s
videos[selftest] GUI: dragged to 30%
videos[selftest] GUI screenshot (dragging, wall preview at 30%) ← 墙上帧 timecode = 1.800s
videos[selftest] GUI: released -> seek applied        ← 松手 → /videosrv seek 1.800
videos[selftest] GUI screenshot (after quick seek)    ← 提交后墙继续播放
videos[selftest] GUI: Esc closed quick bar
videos[selftest] GUI: V again for region flow
videos[selftest] REGION: first corner 6, 84, 2
videos[selftest] REGION: pending=3 × 2 face=north air=6
videos[selftest] REGION: pending pane screenshot      ← 主界面显示「新播放区域」+ 开始播放
videos[selftest] REGION: clicked start playback, pending=false screen1=true
videos[selftest] REGION: screenshot after creating screen1
videos[selftest] REGION: closed by test
```

选区自检用代码模拟两次准星拾取（用于截图的 3×2 区块在墙上方空气里，所以 `air=6`；验证选角计算、
确认面板和 `screen1` 创建）。**真实鼠标点方块选区域**需要在桌面解锁后走 `MinecraftInputMixin`
再实际点一遍；mixin 注入失败会让游戏启动报错，自检启动正常说明注入有效。
本地墙的 F10 预览拖动另用 `-Plocaltest` 跑（本地 `VideoPlayer.seek`，不经过 `/videosrv`）。

---

## 8. 目录

```
common/
  native/                 player.h / player.c / jni_bridge.c / test_decode.c
  src/main/java/org/mcfso/videos/
    api/                  VideoWallApi（给其它模组/脚本用的服务端接口）
    client/               VideosConfig、MediaResolver、VideoFormat、SelfTest、
                          ServerWalls（收包/重组/应用）、ServerClock（服务器时钟估计）
    client/wall/          WallSpec、WallRegistry（本地+远端合并）、WallEntry、
                          WallRenderer（逐格提交）、PlaybackSync（时间轴对齐）
    client/gui/           VlcPlayerScreen（V 主界面）、QuickControlScreen（F10 小控制条）、
                          RegionPicker（准星选区域）、VideoHud、VideoGuiKeys、UiDraw、M3
    mixin/                LevelRendererSubmitMixin、MinecraftInputMixin（选区左/右键）
    net/                  Bin（varint/zigzag/Deflate）、SyncPacket（线格式）、RemoteWall
    player/               VideoPlayer、AudioTrack、VideoTexture、SolidTexture（世界进度条的白纹理）
    natives/              FfmpegNative、NativeLib
fabric/                   客户端命令 /videos；服务端 ServerWallStore、WallSyncService、
                          ServerWallCommands（/videosrv）、VideosNetworking
neoforge/                 NeoForge 接线：VideosNeoForge / NeoPayloads / NeoServerEvents / NeoClientEvents / NeoVideoCommand /
                          NeoKeyMappings / NeoHudLayers
.github/workflows/build.yml  CI：编 FFmpeg + DLL → 打包 jar → 打 tag 时自动发 Release
.github/scripts/          build-ffmpeg.sh / build-native.sh（本地和 CI 共用）
docs/PLUGIN_API.md        插件通道与线格式（Paper 插件可直接照这个实现）
docs/GUI.md               播放器界面：VLC 主界面、选区流程、F10 小控制条与墙上预览的实现
docs/SIGNING.md          提交/标签的 GPG 签名与校验方式
docs/keys/signing-key.asc  提交签名用的公钥
```

---

## 9. 已知限制

* 原生库由 CI 的 matrix 覆盖 **Windows x64 / Linux x64 / Linux arm64 / macOS x64 / macOS arm64**；其它平台（如 Windows arm64）需要在 matrix 里加一项。
* **没有硬件解码**：1080p 用 CPU 切片解码够用；4K 建议把 `maxWidth` 压到 1280~1920。
* **墙只支持轴对齐矩形平面**（六个朝向之一），不支持斜面/曲面/自由顶点。
* 服务端下发的是**网址**，客户端要有这个文件或能访问这个 URL —— 服务器不转发视频内容。
* 服务端墙定义里的视频进度以服务器时间为准；客户端系统时间和服务器差太多时，
  靠 `serverNowMillis` 校正（差到分钟级也没问题）。
* **Fabric 与 NeoForge 两个 jar 都由 CI 出**：本机 `maven.neoforged.net` 被 DNS 劫持解析不到，
  所以本地构建默认跳过 NeoForge（`-PenableNeoForge` 打开）；CI 上两个加载器都会编。
