package org.mcfso.videos.fabric.client;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.suggestion.SuggestionProvider;

import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import org.mcfso.videos.ExampleMod;
import org.mcfso.videos.client.MediaResolver;
import org.mcfso.videos.client.VideoFormat;
import org.mcfso.videos.client.wall.WallEntry;
import org.mcfso.videos.client.wall.WallRegistry;
import org.mcfso.videos.client.wall.WallSpec;
import org.mcfso.videos.natives.FfmpegNative;
import org.mcfso.videos.natives.NativeLib;

/**
 * 客户端命令 {@code /videos ...}：只管「贴在方块面上的视频墙」。
 *
 * <p>设计思路（方便玩家）：</p>
 * <ul>
 *   <li><b>一步建墙</b>：{@code /videos create <名字> <宽> <高> <媒体>} —— 准星对着的那一面就是屏幕的
 *       左下角，朝你铺开，不需要先选点；</li>
 *   <li><b>按名字管理</b>：{@code size / move / source / remove / play / stop / pause / volume / seek}；</li>
 *   <li><b>全部有补全</b>：墙名、{@code videos/} 目录里的媒体文件都能 Tab 出来。</li>
 * </ul>
 */
public final class VideosCommand {
    private static final String NAME_PATTERN = "[a-zA-Z0-9_-]{1,24}";

    /** 补全：已有的墙名 */
    private static final SuggestionProvider<FabricClientCommandSource> WALL_NAMES =
            (context, builder) -> SharedSuggestionProvider.suggest(WallRegistry.names(), builder);

    /** 补全：videos/ 目录下的媒体文件 */
    private static final SuggestionProvider<FabricClientCommandSource> MEDIA_FILES =
            (context, builder) -> SharedSuggestionProvider.suggest(mediaFiles(), builder);

    private VideosCommand() {
    }

    public static void register(CommandDispatcher<FabricClientCommandSource> dispatcher, CommandBuildContext ctx) {
        ExampleMod.LOGGER.info("videos: 注册客户端命令 /videos");
        dispatcher.register(ClientCommands.literal("videos")
                .executes(c -> help(c.getSource()))
                .then(ClientCommands.literal("help").executes(c -> help(c.getSource())))

                /* ------------------------- 建墙 / 改墙 ------------------------- */
                .then(ClientCommands.literal("create")
                        .then(ClientCommands.argument("name", StringArgumentType.word())
                                .then(ClientCommands.argument("width", IntegerArgumentType.integer(1, 64))
                                        .then(ClientCommands.argument("height", IntegerArgumentType.integer(1, 64))
                                                .then(ClientCommands.argument("source", StringArgumentType.greedyString())
                                                        .suggests(MEDIA_FILES)
                                                        .executes(c -> create(c.getSource(),
                                                                StringArgumentType.getString(c, "name"),
                                                                IntegerArgumentType.getInteger(c, "width"),
                                                                IntegerArgumentType.getInteger(c, "height"),
                                                                StringArgumentType.getString(c, "source"))))))))
                .then(ClientCommands.literal("size")
                        .then(ClientCommands.argument("name", StringArgumentType.word()).suggests(WALL_NAMES)
                                .then(ClientCommands.argument("width", IntegerArgumentType.integer(1, 64))
                                        .then(ClientCommands.argument("height", IntegerArgumentType.integer(1, 64))
                                                .executes(c -> size(c.getSource(),
                                                        StringArgumentType.getString(c, "name"),
                                                        IntegerArgumentType.getInteger(c, "width"),
                                                        IntegerArgumentType.getInteger(c, "height")))))))
                .then(ClientCommands.literal("move")
                        .then(ClientCommands.argument("name", StringArgumentType.word()).suggests(WALL_NAMES)
                                .executes(c -> move(c.getSource(), StringArgumentType.getString(c, "name")))))
                .then(ClientCommands.literal("source")
                        .then(ClientCommands.argument("name", StringArgumentType.word()).suggests(WALL_NAMES)
                                .then(ClientCommands.argument("source", StringArgumentType.greedyString())
                                        .suggests(MEDIA_FILES)
                                        .executes(c -> changeSource(c.getSource(),
                                                StringArgumentType.getString(c, "name"),
                                                StringArgumentType.getString(c, "source"))))))
                .then(ClientCommands.literal("remove")
                        .then(ClientCommands.argument("name", StringArgumentType.word()).suggests(WALL_NAMES)
                                .executes(c -> remove(c.getSource(), StringArgumentType.getString(c, "name")))))
                .then(ClientCommands.literal("list").executes(c -> {
                    list(c.getSource());
                    return 1;
                }))
                .then(ClientCommands.literal("clear").executes(c -> {
                    WallRegistry.clear();
                    ok(c.getSource(), "已删除所有视频墙");
                    return 1;
                }))

                /* ------------------------- 单面墙的播放控制 ------------------------- */
                .then(ClientCommands.literal("play")
                        .then(ClientCommands.argument("name", StringArgumentType.word()).suggests(WALL_NAMES)
                                .executes(c -> control(c.getSource(), StringArgumentType.getString(c, "name"), "play"))))
                .then(ClientCommands.literal("stop")
                        .then(ClientCommands.argument("name", StringArgumentType.word()).suggests(WALL_NAMES)
                                .executes(c -> control(c.getSource(), StringArgumentType.getString(c, "name"), "stop"))))
                .then(ClientCommands.literal("pause")
                        .then(ClientCommands.argument("name", StringArgumentType.word()).suggests(WALL_NAMES)
                                .executes(c -> control(c.getSource(), StringArgumentType.getString(c, "name"), "pause"))))
                .then(ClientCommands.literal("resume")
                        .then(ClientCommands.argument("name", StringArgumentType.word()).suggests(WALL_NAMES)
                                .executes(c -> control(c.getSource(), StringArgumentType.getString(c, "name"), "resume"))))
                .then(ClientCommands.literal("volume")
                        .then(ClientCommands.argument("name", StringArgumentType.word()).suggests(WALL_NAMES)
                                .then(ClientCommands.argument("percent", DoubleArgumentType.doubleArg(0, 100))
                                        .executes(c -> volume(c.getSource(), StringArgumentType.getString(c, "name"),
                                                DoubleArgumentType.getDouble(c, "percent"))))))
                .then(ClientCommands.literal("seek")
                        .then(ClientCommands.argument("name", StringArgumentType.word()).suggests(WALL_NAMES)
                                .then(ClientCommands.argument("seconds", DoubleArgumentType.doubleArg(0))
                                        .executes(c -> seek(c.getSource(), StringArgumentType.getString(c, "name"),
                                                DoubleArgumentType.getDouble(c, "seconds"))))))

                /* ------------------------- 音频自检 ------------------------- */
                .then(ClientCommands.literal("audio")
                        .then(ClientCommands.argument("name", StringArgumentType.word()).suggests(WALL_NAMES)
                                .executes(c -> audio(c.getSource(), StringArgumentType.getString(c, "name")))))

                /* ------------------------- 其它 ------------------------- */
                .then(ClientCommands.literal("status").executes(c -> {
                    status(c.getSource());
                    return 1;
                }))
                .then(ClientCommands.literal("reload").executes(c -> {
                    boolean loaded = NativeLib.load();
                    ok(c.getSource(), "原生库: " + (loaded ? FfmpegNative.version() : NativeLib.status()));
                    return 1;
                })));

        var videosNode = dispatcher.getRoot().getChild("videos");
        if (videosNode != null) {
            ExampleMod.LOGGER.info("videos: /videos 子命令 -> {}", videosNode.getChildren().stream()
                    .map(com.mojang.brigadier.tree.CommandNode::getName).sorted().toList());
        }
    }

    /* ------------------------------ 建墙 ------------------------------ */

    private static int create(FabricClientCommandSource source, String name, int width, int height, String argument) {
        if (!name.matches(NAME_PATTERN)) {
            source.sendError(Component.literal("[videos] 名字只能用字母/数字/下划线/中划线（1~24 个字符）"));
            return 0;
        }
        BlockHitResult hit = crosshairHit();
        if (hit == null) {
            source.sendError(Component.literal("[videos] 先把准星对着要当屏幕的方块（48 格内）"));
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

        source.sendFeedback(Component.literal("[videos] 解析 " + argument + " ...").withStyle(ChatFormatting.GRAY));
        CompletableFuture.runAsync(() -> {
            try {
                Path file = MediaResolver.resolve(argument);
                Minecraft.getInstance().execute(() -> {
                    WallSpec spec = new WallSpec(name, dimension, anchor, face, width, height, file.toString(), true);
                    boolean replaced = WallRegistry.put(spec);
                    ok(source, (replaced ? "已重建" : "已创建") + "视频墙 '" + name + "'  " + width + "x" + height
                            + "  朝向 " + face.getName() + "  -> " + file.getFileName());
                    if (missing > 0) {
                        source.sendFeedback(Component.literal("[videos] 提示：这 " + (width * height) + " 格里有 "
                                + missing + " 格不是固体方块，视频会悬空；摆好方块后用 /videos size " + name
                                + " " + width + " " + height + " 再确认一次").withStyle(ChatFormatting.YELLOW));
                    }
                });
            } catch (Throwable t) {
                ExampleMod.LOGGER.warn("videos: 建墙失败", t);
                Minecraft.getInstance().execute(() ->
                        source.sendError(Component.literal("[videos] 建墙失败: " + t.getMessage())));
            }
        });
        return 1;
    }

    private static int size(FabricClientCommandSource source, String name, int width, int height) {
        WallSpec spec = WallRegistry.get(name);
        if (spec == null) {
            return noSuchWall(source, name);
        }
        WallRegistry.put(spec.withSize(width, height));
        ok(source, "视频墙 '" + name + "' 现在是 " + width + "x" + height);
        return 1;
    }

    private static int move(FabricClientCommandSource source, String name) {
        WallSpec spec = WallRegistry.get(name);
        if (spec == null) {
            return noSuchWall(source, name);
        }
        BlockHitResult hit = crosshairHit();
        if (hit == null) {
            source.sendError(Component.literal("[videos] 先把准星对着新的锚点方块"));
            return 0;
        }
        WallRegistry.put(spec.withAnchor(hit.getBlockPos(), hit.getDirection()));
        ok(source, "视频墙 '" + name + "' 已移到 " + hit.getBlockPos().toShortString()
                + "（朝向 " + hit.getDirection().getName() + "）");
        return 1;
    }

    private static int changeSource(FabricClientCommandSource source, String name, String argument) {
        WallSpec spec = WallRegistry.get(name);
        if (spec == null) {
            return noSuchWall(source, name);
        }
        source.sendFeedback(Component.literal("[videos] 解析 " + argument + " ...").withStyle(ChatFormatting.GRAY));
        CompletableFuture.runAsync(() -> {
            try {
                Path file = MediaResolver.resolve(argument);
                Minecraft.getInstance().execute(() -> {
                    WallRegistry.put(spec.withSource(file.toString()).withEnabled(true));
                    ok(source, "视频墙 '" + name + "' 换成 " + file.getFileName());
                });
            } catch (Throwable t) {
                Minecraft.getInstance().execute(() ->
                        source.sendError(Component.literal("[videos] 换片失败: " + t.getMessage())));
            }
        });
        return 1;
    }

    private static int remove(FabricClientCommandSource source, String name) {
        WallSpec removed = WallRegistry.remove(name);
        if (removed == null) {
            return noSuchWall(source, name);
        }
        ok(source, "已删除视频墙 '" + name + "'");
        return 1;
    }

    private static void list(FabricClientCommandSource source) {
        List<WallSpec> specs = WallRegistry.specs();
        if (specs.isEmpty()) {
            source.sendFeedback(Component.literal("[videos] 还没有视频墙。准星对着方块，执行 "
                    + "/videos create <名字> <宽> <高> <媒体>").withStyle(ChatFormatting.GRAY));
            return;
        }
        ok(source, "视频墙 " + specs.size() + " 面（正在解码 " + WallRegistry.liveCount() + " 面）");
        for (WallSpec spec : specs) {
            source.sendFeedback(Component.literal(String.format(Locale.ROOT, "  %s  %dx%d  %s 朝 %s  %s  %s",
                            spec.name(), spec.width(), spec.height(), spec.anchor().toShortString(),
                            spec.face().getName(), fileName(spec.source()),
                            spec.enabled() ? "" : "[已停止]"))
                    .withStyle(spec.enabled() ? ChatFormatting.GRAY : ChatFormatting.DARK_GRAY));
        }
    }

    /* ------------------------------ 播放控制 ------------------------------ */

    private static int control(FabricClientCommandSource source, String name, String action) {
        WallSpec spec = WallRegistry.get(name);
        if (spec == null) {
            return noSuchWall(source, name);
        }
        switch (action) {
            case "play" -> {
                WallRegistry.put(spec.withEnabled(true));
                ok(source, "视频墙 '" + name + "' 开始播放");
            }
            case "stop" -> {
                WallRegistry.put(spec.withEnabled(false));
                ok(source, "视频墙 '" + name + "' 已停止（定义保留，用 /videos play " + name + " 恢复）");
            }
            case "pause", "resume" -> {
                WallEntry entry = WallRegistry.liveEntry(name);
                if (entry == null) {
                    WallRegistry.put(spec.withEnabled(true));
                    entry = WallRegistry.liveEntry(name);
                }
                if (entry != null) {
                    entry.player().setPaused(action.equals("pause"));
                    ok(source, "视频墙 '" + name + "' " + (action.equals("pause") ? "已暂停" : "继续播放"));
                } else {
                    source.sendFeedback(Component.literal("[videos] 这面墙不在解码范围（96 格内会自动开始）")
                            .withStyle(ChatFormatting.YELLOW));
                }
            }
            default -> {
                // 不会走到
            }
        }
        return 1;
    }

    private static int volume(FabricClientCommandSource source, String name, double percent) {
        WallEntry entry = WallRegistry.liveEntry(name);
        if (entry == null) {
            source.sendError(Component.literal("[videos] 这面墙没在解码（走近一点或先 /videos play " + name + "）"));
            return 0;
        }
        entry.player().setVolume((float) (percent / 100d));
        ok(source, "视频墙 '" + name + "' 音量 " + (int) percent + "%");
        return 1;
    }

    private static int seek(FabricClientCommandSource source, String name, double seconds) {
        WallEntry entry = WallRegistry.liveEntry(name);
        if (entry == null) {
            source.sendError(Component.literal("[videos] 这面墙没在解码（走近一点或先 /videos play " + name + "）"));
            return 0;
        }
        entry.player().seek((long) (seconds * 1_000_000d));
        ok(source, "视频墙 '" + name + "' 跳到 " + VideoFormat.time(entry.player().positionMicros()));
        return 1;
    }

    private static int audio(FabricClientCommandSource source, String name) {
        WallSpec spec = WallRegistry.get(name);
        if (spec == null) {
            return noSuchWall(source, name);
        }
        WallEntry entry = WallRegistry.liveEntry(name);
        if (entry == null) {
            source.sendError(Component.literal("[videos] 这面墙没在解码（走近一点或先 /videos play " + name + "）"));
            return 0;
        }
        var player = entry.player();
        var track = player.audioTrack();
        ok(source, String.format(Locale.ROOT,
                "视频墙 '%s' 音频: 文件音轨=%s, 输出=%s, 已写入=%d 字节, 音量=%.2f, 暂停=%s, 错误=%s",
                name, player.hasAudio() ? "有" : "无",
                track != null ? "已打开" : "未打开",
                track != null ? track.writtenBytes() : 0L,
                player.volume(), player.isPaused(),
                track != null ? String.valueOf(track.error()) : "-"));
        return 1;
    }

    private static void status(FabricClientCommandSource source) {
        ok(source, "视频墙: " + WallRegistry.specs().size() + " 面，解码中 " + WallRegistry.liveCount() + " 面");
        source.sendFeedback(Component.literal("  原生库: "
                + (NativeLib.isLoaded() ? FfmpegNative.version() : NativeLib.status())).withStyle(ChatFormatting.DARK_GRAY));
        WallSpec first = WallRegistry.specs().stream().findFirst().orElse(null);
        if (first != null) {
            WallEntry entry = WallRegistry.liveEntry(first.name());
            if (entry != null) {
                source.sendFeedback(Component.literal(String.format(Locale.ROOT, "  '%s' %s/%s  %s",
                                first.name(), VideoFormat.time(entry.player().positionMicros()),
                                VideoFormat.time(entry.player().durationMicros()),
                                entry.player().isPaused() ? "已暂停" : "播放中"))
                        .withStyle(ChatFormatting.DARK_GRAY));
            }
        }
    }

    private static int help(FabricClientCommandSource source) {
        source.sendFeedback(Component.literal("—— videos ——").withStyle(ChatFormatting.GOLD));
        line(source, "/videos create <名字> <宽> <高> <媒体>", "准星对着方块建墙（朝你铺开）");
        line(source, "/videos size <名字> <宽> <高>", "改尺寸（方块加好后直接改）");
        line(source, "/videos move <名字>", "用准星重新锚定");
        line(source, "/videos source <名字> <媒体>", "换片");
        line(source, "/videos list | remove <名字> | clear", "查看 / 删除");
        line(source, "/videos play|stop|pause|resume <名字>", "单面墙播放控制");
        line(source, "/videos volume <名字> <0-100> | seek <名字> <秒>", "音量 / 跳转");
        line(source, "/videos audio <名字>", "查看这面墙的音频状态（排查没声音）");
        return 1;
    }

    private static void line(FabricClientCommandSource source, String command, String desc) {
        source.sendFeedback(Component.literal("  " + command + "  ").withStyle(ChatFormatting.GREEN)
                .append(Component.literal(desc).withStyle(ChatFormatting.GRAY)));
    }

    /* ------------------------------ 工具 ------------------------------ */

    private static int countNonSolid(BlockPos anchor, Direction face, int width, int height) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            return 0;
        }
        WallSpec probe = new WallSpec("probe", minecraft.level.dimension(), anchor, face, width, height, "", true);
        BlockPos min = probe.min();
        BlockPos max = probe.max();
        int missing = 0;
        for (BlockPos pos : BlockPos.betweenClosed(min, max)) {
            if (minecraft.level.getBlockState(pos).isAir()) {
                missing++;
            }
        }
        return missing;
    }

    private static BlockHitResult crosshairHit() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null) {
            return null;
        }
        HitResult hit = minecraft.player.pick(48.0, 1.0f, false);
        return hit instanceof BlockHitResult blockHit ? blockHit : null;
    }

    private static String fileName(String path) {
        try {
            return Path.of(path).getFileName().toString();
        } catch (Exception e) {
            return path;
        }
    }

    private static List<String> mediaFiles() {
        List<String> result = new ArrayList<>();
        try {
            Path dir = MediaResolver.videosDir();
            if (!Files.isDirectory(dir)) {
                return result;
            }
            try (Stream<Path> stream = Files.list(dir)) {
                stream.filter(Files::isRegularFile)
                        .map(p -> p.getFileName().toString())
                        .filter(n -> {
                            String lower = n.toLowerCase(Locale.ROOT);
                            return lower.endsWith(".mp4") || lower.endsWith(".webm") || lower.endsWith(".mkv")
                                    || lower.endsWith(".mov") || lower.endsWith(".avi") || lower.endsWith(".flv")
                                    || lower.endsWith(".gif") || lower.endsWith(".ts");
                        })
                        .sorted()
                        .forEach(result::add);
            }
        } catch (IOException ignored) {
            // 目录读不到就算了
        }
        return result;
    }

    private static int noSuchWall(FabricClientCommandSource source, String name) {
        var names = WallRegistry.names();
        source.sendError(Component.literal("[videos] 没有叫 '" + name + "' 的墙"
                + (names.isEmpty() ? "（先用 /videos create 建一面）" : "，现有: " + String.join(", ", names))));
        return 0;
    }

    private static void ok(FabricClientCommandSource source, String message) {
        source.sendFeedback(Component.literal("[videos] " + message).withStyle(ChatFormatting.GREEN));
    }
}
