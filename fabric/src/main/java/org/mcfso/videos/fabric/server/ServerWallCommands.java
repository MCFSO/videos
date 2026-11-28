package org.mcfso.videos.fabric.server;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;

import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import org.mcfso.videos.ExampleMod;
import org.mcfso.videos.net.RemoteWall;

/**
 * 服务端命令 {@code /videosrv ...}：管理“服务器权威”的视频墙，<b>所有玩家都能用</b>。
 *
 * <p>定义存在世界的 {@code videos-walls.json}，玩家进服由 {@link WallSyncService} 自动下发。</p>
 */
public final class ServerWallCommands {
    private ServerWallCommands() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher, CommandBuildContext ctx) {
        dispatcher.register(Commands.literal("videosrv")
                // 不设权限门槛：谁都能建墙，否则高并发同步没意义
                .then(Commands.literal("create")
                        .then(Commands.argument("name", StringArgumentType.word())
                                .then(Commands.argument("width", IntegerArgumentType.integer(1, 64))
                                        .then(Commands.argument("height", IntegerArgumentType.integer(1, 64))
                                                .then(Commands.argument("source", StringArgumentType.greedyString())
                                                        .executes(c -> create(c.getSource(),
                                                                StringArgumentType.getString(c, "name"),
                                                                IntegerArgumentType.getInteger(c, "width"),
                                                                IntegerArgumentType.getInteger(c, "height"),
                                                                StringArgumentType.getString(c, "source"))))))))
                .then(Commands.literal("size")
                        .then(Commands.argument("name", StringArgumentType.word())
                                .then(Commands.argument("width", IntegerArgumentType.integer(1, 64))
                                        .then(Commands.argument("height", IntegerArgumentType.integer(1, 64))
                                                .executes(c -> size(c.getSource(),
                                                        StringArgumentType.getString(c, "name"),
                                                        IntegerArgumentType.getInteger(c, "width"),
                                                        IntegerArgumentType.getInteger(c, "height")))))))
                .then(Commands.literal("move")
                        .then(Commands.argument("name", StringArgumentType.word())
                                .executes(c -> move(c.getSource(), StringArgumentType.getString(c, "name")))))
                .then(Commands.literal("source")
                        .then(Commands.argument("name", StringArgumentType.word())
                                .then(Commands.argument("source", StringArgumentType.greedyString())
                                        .executes(c -> changeSource(c.getSource(),
                                                StringArgumentType.getString(c, "name"),
                                                StringArgumentType.getString(c, "source"))))))
                .then(Commands.literal("remove")
                        .then(Commands.argument("name", StringArgumentType.word())
                                .executes(c -> remove(c.getSource(), StringArgumentType.getString(c, "name")))))
                .then(Commands.literal("play")
                        .then(Commands.argument("name", StringArgumentType.word())
                                .executes(c -> playback(c.getSource(), StringArgumentType.getString(c, "name"), "play", 0))))
                .then(Commands.literal("resume")
                        .then(Commands.argument("name", StringArgumentType.word())
                                .executes(c -> playback(c.getSource(), StringArgumentType.getString(c, "name"), "resume", 0))))
                .then(Commands.literal("pause")
                        .then(Commands.argument("name", StringArgumentType.word())
                                .executes(c -> playback(c.getSource(), StringArgumentType.getString(c, "name"), "pause", 0))))
                .then(Commands.literal("seek")
                        .then(Commands.argument("name", StringArgumentType.word())
                                .then(Commands.argument("seconds", com.mojang.brigadier.arguments.DoubleArgumentType.doubleArg(0))
                                        .executes(c -> playback(c.getSource(), StringArgumentType.getString(c, "name"), "seek",
                                                com.mojang.brigadier.arguments.DoubleArgumentType.getDouble(c, "seconds"))))))
                .then(Commands.literal("loop")
                        .then(Commands.argument("name", StringArgumentType.word())
                                .then(Commands.literal("on").executes(c -> setLoop(c.getSource(), StringArgumentType.getString(c, "name"), true)))
                                .then(Commands.literal("off").executes(c -> setLoop(c.getSource(), StringArgumentType.getString(c, "name"), false)))))                .then(Commands.literal("list").executes(c -> {
                    list(c.getSource());
                    return 1;
                }))
                .then(Commands.literal("clear")
                        .executes(c -> {
                            c.getSource().sendFailure(Component.literal(
                                    "[videosrv] 这会删掉服务器上所有视频墙，确认请执行 /videosrv clear confirm"));
                            return 0;
                        })
                        .then(Commands.literal("confirm").executes(c -> {
                            int before = ServerWallStore.get().walls().size();
                            ServerWallStore.get().clear();
                            audit(c.getSource(), "clear " + before + " 面墙");
                            ok(c.getSource(), "已清空 " + before + " 面服务器视频墙");
                            return 1;
                        })))
                .then(Commands.literal("revision").executes(c -> {
                    ok(c.getSource(), "revision=" + ServerWallStore.get().revision()
                            + "，墙 " + ServerWallStore.get().walls().size() + " 面");
                    return 1;
                })));
    }

    private static int create(CommandSourceStack source, String name, int width, int height, String media) {
        BlockHitResult hit = crosshairHit(source);
        if (hit == null) {
            source.sendFailure(Component.literal("[videosrv] 需要玩家把准星对着方块（48 格内）"));
            return 0;
        }
        RemoteWall wall = RemoteWall.of(0, name, source.getLevel().dimension(), hit.getBlockPos(),
                hit.getDirection(), width, height, media, true);
        RemoteWall stored = ServerWallStore.get().upsert(wall);
        audit(source, "create #" + stored.id() + " " + name + " " + width + "x" + height + " " + media);
        ok(source, "已创建服务器视频墙 '" + name + "' #" + stored.id() + "  " + width + "x" + height
                + "  朝向 " + hit.getDirection().getName() + "  -> " + media);
        return 1;
    }

    private static int size(CommandSourceStack source, String name, int width, int height) {
        RemoteWall wall = ServerWallStore.get().byName(name);
        if (wall == null) {
            return noSuchWall(source, name);
        }
        ServerWallStore.get().upsert(wall.withSize(width, height));
        audit(source, "size " + name + " -> " + width + "x" + height);
        ok(source, "服务器视频墙 '" + name + "' 现在是 " + width + "x" + height);
        return 1;
    }

    private static int move(CommandSourceStack source, String name) {
        RemoteWall wall = ServerWallStore.get().byName(name);
        if (wall == null) {
            return noSuchWall(source, name);
        }
        BlockHitResult hit = crosshairHit(source);
        if (hit == null) {
            source.sendFailure(Component.literal("[videosrv] 需要玩家把准星对着新的锚点方块"));
            return 0;
        }
        ServerWallStore.get().upsert(wall.withAnchor(hit.getBlockPos(), hit.getDirection()));
        audit(source, "move " + name + " -> " + hit.getBlockPos().toShortString());
        ok(source, "服务器视频墙 '" + name + "' 已移到 " + hit.getBlockPos().toShortString());
        return 1;
    }

    private static int changeSource(CommandSourceStack source, String name, String media) {
        RemoteWall wall = ServerWallStore.get().byName(name);
        if (wall == null) {
            return noSuchWall(source, name);
        }
        ServerWallStore.get().upsert(wall.withSource(media).withEnabled(true));
        audit(source, "source " + name + " -> " + media);
        ok(source, "服务器视频墙 '" + name + "' 换成 " + media);
        return 1;
    }

    private static int remove(CommandSourceStack source, String name) {
        RemoteWall wall = ServerWallStore.get().byName(name);
        if (wall == null) {
            return noSuchWall(source, name);
        }
        ServerWallStore.get().remove(wall.id());
        audit(source, "remove " + name);
        ok(source, "已删除服务器视频墙 '" + name + "'");
        return 1;
    }

    /** play/pause/resume/seek：改的是服务器时间轴，客户端按它算进度 */
    private static int playback(CommandSourceStack source, String name, String action, double seconds) {
        RemoteWall wall = ServerWallStore.get().byName(name);
        if (wall == null) {
            return noSuchWall(source, name);
        }
        long now = System.currentTimeMillis();
        RemoteWall next;
        switch (action) {
            case "pause" -> next = wall.withPlayback(wall.startedAtMillis(),
                    wall.positionAt(now), true, wall.loop());
            case "resume", "play" -> {
                long position = wall.paused() ? wall.pausedPositionMillis() : wall.positionAt(now);
                next = wall.withPlayback(now - position, 0L, false, wall.loop());
            }
            case "seek" -> {
                long position = (long) (Math.max(0d, seconds) * 1000d);
                next = wall.withPlayback(now - position, position, wall.paused(), wall.loop());
            }
            default -> {
                return 0;
            }
        }
        ServerWallStore.get().upsert(next);
        audit(source, action + " " + name);
        ok(source, "服务器视频墙 '" + name + "' " + action + " @ " + String.format(java.util.Locale.ROOT, "%.1f", seconds) + "s");
        return 1;
    }

    private static int setLoop(CommandSourceStack source, String name, boolean loop) {
        RemoteWall wall = ServerWallStore.get().byName(name);
        if (wall == null) {
            return noSuchWall(source, name);
        }
        ServerWallStore.get().upsert(wall.withPlayback(wall.startedAtMillis(), wall.pausedPositionMillis(),
                wall.paused(), loop));
        ok(source, "服务器视频墙 '" + name + "' 循环: " + (loop ? "开" : "关"));
        return 1;
    }
    private static void list(CommandSourceStack source) {
        var walls = ServerWallStore.get().walls();
        if (walls.isEmpty()) {
            source.sendSuccess(() -> Component.literal("[videosrv] 还没有服务器视频墙").withStyle(ChatFormatting.GRAY), false);
            return;
        }
        ok(source, "服务器视频墙 " + walls.size() + " 面 (rev=" + ServerWallStore.get().revision() + ")");
        for (RemoteWall wall : walls) {
            source.sendSuccess(() -> Component.literal(String.format(java.util.Locale.ROOT,
                            "  #%d %s  %dx%d  %s 朝 %s  %s  %s",
                            wall.id(), wall.name(), wall.width(), wall.height(),
                            wall.anchor().toShortString(), wall.face().getName(), wall.source(),
                            wall.enabled() ? "" : "[停用]"))
                    .withStyle(ChatFormatting.GRAY), false);
        }
    }

    private static BlockHitResult crosshairHit(CommandSourceStack source) {
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            return null;
        }
        HitResult hit = player.pick(48.0, 1.0f, false);
        return hit instanceof BlockHitResult blockHit ? blockHit : null;
    }

    private static int noSuchWall(CommandSourceStack source, String name) {
        source.sendFailure(Component.literal("[videosrv] 没有叫 '" + name + "' 的墙"));
        return 0;
    }

    /** 记一笔是谁操作的（谁都能建墙，出问题要查得到人） */
    private static void audit(CommandSourceStack source, String action) {
        String who = source.getPlayer() != null
                ? source.getPlayer().getGameProfile().name()
                : source.getTextName();
        ExampleMod.LOGGER.info("videos: [audit] {} -> {}", who, action);
    }

    private static void ok(CommandSourceStack source, String message) {
        source.sendSuccess(() -> Component.literal("[videosrv] " + message).withStyle(ChatFormatting.GREEN), true);
    }
}
