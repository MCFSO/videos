package org.mcfso.videos.client.command;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.BlockHitResult;

import org.mcfso.videos.ExampleMod;
import org.mcfso.videos.client.MediaResolver;
import org.mcfso.videos.client.VideoFormat;
import org.mcfso.videos.client.wall.WallEntry;
import org.mcfso.videos.client.wall.WallRegistry;
import org.mcfso.videos.client.wall.WallSpec;
import org.mcfso.videos.natives.FfmpegNative;
import org.mcfso.videos.natives.NativeLib;

/** {@code /videos ...} 的全部逻辑（与加载器无关，两个平台共用） */
public final class VideoCommandOps {
    private static final String NAME_PATTERN = "[a-zA-Z0-9_-]{1,24}";

    private VideoCommandOps() {
    }

    /* ------------------------------ 建墙 / 改墙 ------------------------------ */

    public static int create(WallCommandContext ctx, String name, int width, int height, String argument) {
        if (!name.matches(NAME_PATTERN)) {
            ctx.error("名字只能用字母/数字/下划线/中划线（1~24 个字符）");
            return 0;
        }
        BlockHitResult hit = ctx.crosshair();
        if (hit == null) {
            ctx.error("先把准星对着要当屏幕的方块（48 格内）");
            return 0;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            return 0;
        }
        BlockPos anchor = hit.getBlockPos();
        Direction face = hit.getDirection();
        var dimension = minecraft.level.dimension();
        int missing = countNonSolid(anchor, face, width, height);

        resolveThen(ctx, argument, file -> {
            WallSpec spec = new WallSpec(name, dimension, anchor, face, width, height, file.toString(), true);
            boolean replaced = WallRegistry.put(spec);
            ctx.ok((replaced ? "已重建" : "已创建") + "视频墙 '" + name + "'  " + width + "x" + height
                    + "  朝向 " + face.getName() + "  -> " + file.getFileName());
            if (missing > 0) {
                ctx.ok("提示：这 " + (width * height) + " 格里只有 " + (width * height - missing)
                        + " 格是实心方块，视频只贴在有方块的地方；摆好后再 /videos size " + name + " "
                        + width + " " + height);
            }
        });
        return 1;
    }

    public static int size(WallCommandContext ctx, String name, int width, int height) {
        WallSpec spec = WallRegistry.get(name);
        if (spec == null) {
            return noSuchWall(ctx, name);
        }
        WallRegistry.put(spec.withSize(width, height));
        ctx.ok("视频墙 '" + name + "' 现在是 " + width + "x" + height);
        return 1;
    }

    public static int move(WallCommandContext ctx, String name) {
        WallSpec spec = WallRegistry.get(name);
        if (spec == null) {
            return noSuchWall(ctx, name);
        }
        BlockHitResult hit = ctx.crosshair();
        if (hit == null) {
            ctx.error("先把准星对着新的锚点方块");
            return 0;
        }
        WallRegistry.put(spec.withAnchor(hit.getBlockPos(), hit.getDirection()));
        ctx.ok("视频墙 '" + name + "' 已移到 " + hit.getBlockPos().toShortString()
                + "（朝向 " + hit.getDirection().getName() + "）");
        return 1;
    }

    public static int changeSource(WallCommandContext ctx, String name, String argument) {
        WallSpec spec = WallRegistry.get(name);
        if (spec == null) {
            return noSuchWall(ctx, name);
        }
        resolveThen(ctx, argument, file -> {
            WallRegistry.put(spec.withSource(file.toString()).withEnabled(true));
            ctx.ok("视频墙 '" + name + "' 换成 " + file.getFileName());
        });
        return 1;
    }

    public static int remove(WallCommandContext ctx, String name) {
        WallSpec removed = WallRegistry.remove(name);
        if (removed == null) {
            return noSuchWall(ctx, name);
        }
        ctx.ok("已删除视频墙 '" + name + "'");
        return 1;
    }

    public static int clear(WallCommandContext ctx) {
        WallRegistry.clear();
        ctx.ok("已删除所有本地视频墙");
        return 1;
    }

    public static void list(WallCommandContext ctx) {
        List<WallSpec> specs = WallRegistry.allSpecs();
        if (specs.isEmpty()) {
            ctx.ok("还没有视频墙。准星对着方块，执行 /videos create <名字> <宽> <高> <媒体>");
            return;
        }
        ctx.ok("视频墙 " + specs.size() + " 面（正在解码 " + WallRegistry.liveCount() + " 面）");
        for (WallSpec spec : specs) {
            ctx.ok(String.format(Locale.ROOT, "  %s  %dx%d  %s 朝 %s  %s  %s",
                    spec.name(), spec.width(), spec.height(), spec.anchor().toShortString(),
                    spec.face().getName(), fileName(spec.source()),
                    spec.isSynced() ? "[服务器]" : (spec.enabled() ? "" : "[已停止]")));
        }
    }

    /* ------------------------------ 播放控制 ------------------------------ */

    public static int control(WallCommandContext ctx, String name, String action) {
        WallSpec spec = WallRegistry.get(name);
        if (spec == null && WallRegistry.liveEntry(name) == null) {
            return noSuchWall(ctx, name);
        }
        switch (action) {
            case "play" -> {
                if (spec != null) {
                    WallRegistry.put(spec.withEnabled(true));
                }
                ctx.ok("视频墙 '" + name + "' 开始播放");
            }
            case "stop" -> {
                if (spec != null) {
                    WallRegistry.put(spec.withEnabled(false));
                }
                ctx.ok("视频墙 '" + name + "' 已停止（定义保留，用 /videos play " + name + " 恢复）");
            }
            case "pause", "resume" -> {
                WallEntry entry = WallRegistry.liveEntry(name);
                if (entry == null && spec != null) {
                    WallRegistry.put(spec.withEnabled(true));
                    entry = WallRegistry.liveEntry(name);
                }
                if (entry != null) {
                    entry.player().setPaused(action.equals("pause"));
                    ctx.ok("视频墙 '" + name + "' " + (action.equals("pause") ? "已暂停" : "继续播放"));
                } else {
                    ctx.error("这面墙不在解码范围（96 格内会自动开始）");
                }
            }
            default -> {
                return 0;
            }
        }
        return 1;
    }

    public static int volume(WallCommandContext ctx, String name, double percent) {
        WallEntry entry = WallRegistry.liveEntry(name);
        if (entry == null) {
            ctx.error("这面墙没在解码（走近一点或先 /videos play " + name + "）");
            return 0;
        }
        WallRegistry.setVolumeOverride(name, (float) (percent / 100d));
        entry.player().setVolume((float) (percent / 100d));
        ctx.ok("视频墙 '" + name + "' 音量 " + (int) percent + "%");
        return 1;
    }

    public static int seek(WallCommandContext ctx, String name, double seconds) {
        WallEntry entry = WallRegistry.liveEntry(name);
        if (entry == null) {
            ctx.error("这面墙没在解码（走近一点或先 /videos play " + name + "）");
            return 0;
        }
        entry.player().seek((long) (seconds * 1_000_000d));
        ctx.ok("视频墙 '" + name + "' 跳到 " + VideoFormat.time(entry.player().positionMicros()));
        return 1;
    }

    public static int audio(WallCommandContext ctx, String name) {
        WallEntry entry = WallRegistry.liveEntry(name);
        if (entry == null) {
            ctx.error("这面墙没在解码（走近一点或先 /videos play " + name + "）");
            return 0;
        }
        var player = entry.player();
        var track = player.audioTrack();
        ctx.ok(String.format(Locale.ROOT,
                "'%s' 音频: 文件音轨=%s, 输出=%s, 已写入=%d 字节, 音量=%.2f, 暂停=%s, 错误=%s",
                name, player.hasAudio() ? "有" : "无",
                track != null ? "已打开" : "未打开",
                track != null ? track.writtenBytes() : 0L,
                player.volume(), player.isPaused(),
                track != null ? String.valueOf(track.error()) : "-"));
        return 1;
    }

    public static int status(WallCommandContext ctx) {
        ctx.ok("本地墙 " + WallRegistry.specs().size() + " 面，解码中 " + WallRegistry.liveCount() + " 面");
        ctx.ok("原生库: " + (NativeLib.isLoaded() ? FfmpegNative.version() : NativeLib.status())
                + " (" + NativeLib.platform() + ")");
        WallSpec first = WallRegistry.allSpecs().stream().findFirst().orElse(null);
        if (first != null) {
            WallEntry entry = WallRegistry.liveEntry(first.name());
            if (entry != null) {
                ctx.ok(String.format(Locale.ROOT, "'%s' %s/%s %s", first.name(),
                        VideoFormat.time(entry.player().positionMicros()),
                        VideoFormat.time(entry.player().durationMicros()),
                        entry.player().isPaused() ? "已暂停" : "播放中"));
            }
        }
        return 1;
    }

    public static int reload(WallCommandContext ctx) {
        boolean loaded = NativeLib.load();
        ctx.ok("原生库: " + (loaded ? FfmpegNative.version() : NativeLib.status()));
        return 1;
    }

    public static int help(WallCommandContext ctx) {
        ctx.ok("—— videos ——");
        line(ctx, "/videos create <名字> <宽> <高> <媒体>", "准星对着方块建墙（朝你铺开）");
        line(ctx, "/videos size <名字> <宽> <高>", "改尺寸（方块加好后直接改）");
        line(ctx, "/videos move <名字>", "用准星重新锚定");
        line(ctx, "/videos source <名字> <媒体>", "换片");
        line(ctx, "/videos list | remove <名字> | clear", "查看 / 删除");
        line(ctx, "/videos play|stop|pause|resume <名字>", "单面墙播放控制");
        line(ctx, "/videos volume <名字> <0-100> | seek <名字> <秒>", "音量 / 跳转");
        line(ctx, "/videos audio <名字> | status | reload", "音频状态 / 总览 / 重载原生库");
        return 1;
    }

    /* ------------------------------ 工具 ------------------------------ */

    private static void line(WallCommandContext ctx, String command, String desc) {
        ctx.ok(command + "  " + desc);
    }

    private static void resolveThen(WallCommandContext ctx, String argument, java.util.function.Consumer<Path> action) {
        ctx.ok("解析 " + argument + " ...");
        CompletableFuture.runAsync(() -> {
            try {
                Path file = MediaResolver.resolve(argument);
                Minecraft.getInstance().execute(() -> action.accept(file));
            } catch (Throwable t) {
                Minecraft.getInstance().execute(() ->
                        ctx.error("解析失败: " + t.getMessage()));
            }
        });
    }

    private static int countNonSolid(BlockPos anchor, Direction face, int width, int height) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            return 0;
        }
        WallSpec probe = new WallSpec("probe", minecraft.level.dimension(), anchor, face, width, height, "", true);
        int missing = 0;
        for (BlockPos pos : BlockPos.betweenClosed(probe.min(), probe.max())) {
            if (minecraft.level.getBlockState(pos).isAir()) {
                missing++;
            }
        }
        return missing;
    }

    public static String fileName(String path) {
        try {
            return Path.of(path).getFileName().toString();
        } catch (Exception e) {
            return path;
        }
    }

    /** Tab 补全用的媒体文件列表 */
    public static List<String> mediaFiles() {
        List<String> result = new ArrayList<>();
        try {
            Path dir = MediaResolver.videosDir();
            if (!Files.isDirectory(dir)) {
                return result;
            }
            try (Stream<Path> stream = Files.list(dir)) {
                stream.filter(Files::isRegularFile)
                        .map(p -> p.getFileName().toString())
                        .filter(name -> {
                            String lower = name.toLowerCase(Locale.ROOT);
                            return lower.endsWith(".mp4") || lower.endsWith(".webm") || lower.endsWith(".mkv")
                                    || lower.endsWith(".mov") || lower.endsWith(".avi") || lower.endsWith(".flv")
                                    || lower.endsWith(".gif") || lower.endsWith(".ts");
                        })
                        .sorted()
                        .forEach(result::add);
            }
        } catch (IOException e) {
            ExampleMod.LOGGER.debug("videos: 列目录失败 {}", e.toString());
        }
        return result;
    }

    private static int noSuchWall(WallCommandContext ctx, String name) {
        var names = WallRegistry.names();
        ctx.error("没有叫 '" + name + "' 的墙"
                + (names.isEmpty() ? "（先用 /videos create 建一面）" : "，现有: " + String.join(", ", names)));
        return 0;
    }

    /** 供加载器打日志用 */
    public static Component green(String message) {
        return Component.literal("[videos] " + message).withStyle(ChatFormatting.GREEN);
    }

    /** 供加载器打日志用 */
    public static Component red(String message) {
        return Component.literal("[videos] " + message).withStyle(ChatFormatting.RED);
    }
}
