# 服务端同步接口（给插件 / 其它模组用）

视频**不从服务器传**。服务器只告诉客户端三件事：

1. **贴在哪** —— 维度、锚点方块坐标、朝向、宽、高（和客户端 `/videos create` 的模型完全一致）
2. **播什么** —— 一个网址 / 文件名（`https://…/movie.mp4`、`demo.mp4`、`D:\videos\a.mp4`）
3. **什么时候开始播** —— `startedAtMillis`（服务器时间轴里“视频第 0 毫秒”的那一刻）、
   `pausedPositionMillis`（暂停定格的位置）、`paused` / `loop`，
   以及每个包都带的 `serverNowMillis`（服务器当前时间）

客户端用自己的时钟 + `serverNowMillis` 估算出服务器时间，再算
`目标进度 = 服务器当前时间 − startedAtMillis`，偏差超过 500 ms 才 seek 一次。
所以所有人看到的是同一帧，带宽上只花几十字节。

---

## 1. 通道

| 项 | 值 |
| --- | --- |
| 插件通道名 | `videos:wall_sync` |
| 方向 | S2C（服务器 → 客户端），另有 C2S 的 `HELLO`/`ACK` 可选 |
| 载体 | 原版 `ClientboundCustomPayloadPacket`，走 MC 自己的 Netty 管线 |
| 模组内用法 | `ServerPlayNetworking.send(player, new WallSyncPayload(bytes))` |
| 插件内用法 | `player.sendPluginMessage(plugin, "videos:wall_sync", bytes)` |

服务端实现（本模组的 Fabric 服务端）已经会做这些事；插件只在**不想用模组、只想用插件下发**时才需要自己封包。

---

## 2. 包格式（大端，varint = LEB128 无符号）

```
[u8  version = 1]
[u8  type]          1=SNAPSHOT 2=DELTA 3=HELLO 4=ACK
[u8  flags]         预留，0
[i64 revision]      服务端墙定义的版本号；客户端用它判新旧
[i64 serverNowMillis]  服务器当前时间（UTC 毫秒）
[varint chunkIndex]    从 0 开始
[varint chunkCount]    总片数（body ≤ 20000 字节时恒为 1）
[body …]               剩余全部字节
```

`body` 第一个字节是压缩标记：`0` = 原始，`1` = 后面是 Deflate(zlib) 数据。
解压后再按下面的结构读：

```
varint tableCount, 然后 tableCount 个 str      // 字符串表：墙名 + 网址，去重
varint dimCount,   然后 dimCount 个 str        // 维度标识符，如 minecraft:overworld
varint opCount,
  每个 op:
    u8 kind        1=upsert  2=remove
    kind=1: varint id
            u8 enabled
            varint nameIdx         // 字符串表下标
            varint dimIdx          // 维度表下标
            zigzag x, zigzag y, zigzag z      // 锚点方块坐标
            u8 face                // 0=DOWN 1=UP 2=NORTH 3=SOUTH 4=WEST 5=EAST
            varint width, varint height
            varint sourceIdx       // 网址在字符串表里的下标
            varint startedOffset   // serverNowMillis - startedAtMillis
            varint pausedPositionMillis
            u8 playFlags           // bit0 = paused, bit1 = loop
    kind=2: varint id
```

* `str` = `varint 长度 + UTF-8 字节`。
* `zigzag(v) = (v << 1) ^ (v >> 31)`，坐标 ±1 格只占 1 字节。
* 时间用“相对 `serverNowMillis` 的偏移”，通常只有几字节，不用 8 字节绝对时间戳。

---

## 3. 交互流程

```
客户端连上 → 发 HELLO{revision = 自己已有的}
服务端:
  revision 相同        → 什么都不发
  历史还够（≤16 个 op）→ 发 DELTA（只发变化的那几面墙）
  历史接不上 / 首次     → 发 SNAPSHOT（可能分片）
任何墙定义变化 → revision++ → 只推给“在线且过期”的玩家（80ms 合并窗口）
```

服务端实现里的性能约束（插件照抄这套策略即可）：

| 措施 | 效果 |
| --- | --- |
| 编码/压缩放到独立线程池（2 条） | 不占服务端主线程 |
| 每玩家 `knownRevision / sentRevision / inFlight` | 一帧内多次改动只发一次 |
| 最小发送间隔 80 ms + 在途保护 | 天然背压，刷屏不了 |
| SNAPSHOT 结果按 revision 缓存 | 多人共享同一份压缩结果 |
| 单面墙改动走 DELTA | 一次改动 ≈ 78 字节，删除 ≈ 27 字节 |
| body > 20 KB 自动分片 | 不会撞上原版 32767 字节上限 |

**实测体积**（`tools/CompressRatio.java`）：

```
n=   1  原始=    80  deflate=   86  采用=原始  实际body=    81  每面墙≈81.0 字节
n=  20  原始=   536  deflate=  258  采用=压缩  实际body=   259  每面墙≈13.0 字节
n= 100  原始=  2536  deflate=  881  采用=压缩  实际body=   882  每面墙≈8.8 字节
n= 300  原始=  8084  deflate= 2688  采用=压缩  实际body=  2689  每面墙≈9.0 字节
n=1000  原始= 27684  deflate= 9129  采用=压缩  实际body=  9130  每面墙≈9.1 字节
```

对应到网络：1 面墙整包 78 字节，20 面墙 280 字节，1000 面墙 9.1 KB（一个包）。

---

## 4. 模组内的 Java 接口

服务端（含单人存档的集成服务器）启动后可以直接调用：

```java
import org.mcfso.videos.api.VideoWallApi;

if (VideoWallApi.isAvailable()) {
    // 建一面 5×3 的墙，贴在你指定锚点的北面，播这个网址
    RemoteWall wall = VideoWallApi.upsert("lobby", "minecraft:overworld",
            new BlockPos(12, 64, -8), Direction.NORTH, 5, 3, "https://cdn.example.com/movie.mp4");

    // 改尺寸 / 换片（改完自动同步给所有客户端）
    VideoWallApi.update(wall.withSize(9, 5));
    VideoWallApi.update(wall.withSource("other.webm"));

    // 播放控制：改的都是“服务器时间轴”
    long now = System.currentTimeMillis();
    VideoWallApi.update(wall.withPlayback(now, 0L, false, true));          // 从头开始播
    VideoWallApi.update(wall.withPlayback(wall.startedAtMillis(), 12_000L, true, true));  // 暂停在 12 秒

    VideoWallApi.remove(wall.id());
    VideoWallApi.clear();
}
```

对应的服务端命令（权限等级 2）：

```
/videosrv create <名字> <宽> <高> <媒体>     # 准星对着方块，锚点+朝向取你正看的那面
/videosrv size <名字> <宽> <高>
/videosrv move <名字>
/videosrv source <名字> <媒体>
/videosrv remove <名字> | list | clear | revision
/videosrv play|resume <名字> | pause <名字> | seek <名字> <秒> | loop <名字> on|off
```

定义存在 `<世界目录>/videos-walls.json`，重启服务器自动恢复并 `revision++` 重新同步。

---

## 5. 客户端侧行为

* 只收定义，**不收任何视频像素**；网址由客户端自己解析（本地文件、HTTP 都行）。
* `startedAtMillis` 是服务器时间，客户端用 `serverNowMillis` 估算偏移（取最近样本的最大值，慢慢衰减），
  避免网络抖动导致画面跳。
* 目标进度和当前进度差 > 500 ms 才 `seek`，否则让解码器自由跑，CPU 开销≈0。
* `paused=true` 时客户端暂停并定位到 `pausedPositionMillis`；`loop` 决定到片尾是循环还是停住。
* 同一面墙的多面（`MAX_ACTIVE=4`）只让最近的几面解码，>96 格暂停、>160 格释放。
