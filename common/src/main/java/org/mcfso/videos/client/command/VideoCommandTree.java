package org.mcfso.videos.client.command;

import java.util.function.Function;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;

import net.minecraft.commands.SharedSuggestionProvider;

import org.mcfso.videos.ExampleMod;
import org.mcfso.videos.client.wall.WallRegistry;

/**
 * {@code /videos} 的命令树，与加载器无关。
 *
 * <p>两个平台只是“命令源类型”不同（Fabric 的 {@code FabricClientCommandSource} vs 原版
 * {@code CommandSourceStack}），所以把 literal/argument 的构造器作为参数传进来，
 * 树本身只写一份。</p>
 */
public final class VideoCommandTree {
    public interface Args<S> {
        LiteralArgumentBuilder<S> literal(String name);

        RequiredArgumentBuilder<S, String> word(String name);

        RequiredArgumentBuilder<S, String> greedy(String name);

        RequiredArgumentBuilder<S, Integer> integer(String name, int min, int max);

        RequiredArgumentBuilder<S, Double> decimal(String name, double min);

        SuggestionProvider<S> wallNames();

        SuggestionProvider<S> mediaFiles();
    }

    private VideoCommandTree() {
    }

    public static <S> SuggestionProvider<S> wallNameSuggestions() {
        return (context, builder) -> SharedSuggestionProvider.suggest(WallRegistry.names(), builder);
    }

    public static <S> SuggestionProvider<S> mediaFileSuggestions() {
        return (context, builder) -> SharedSuggestionProvider.suggest(VideoCommandOps.mediaFiles(), builder);
    }

    public static <S> void build(CommandDispatcher<S> dispatcher, Args<S> a, Function<S, WallCommandContext> ctxOf) {
        LiteralArgumentBuilder<S> root = a.literal("videos")
                .executes(c -> VideoCommandOps.help(ctxOf.apply(c.getSource())));

        root.then(a.literal("help").executes(c -> VideoCommandOps.help(ctxOf.apply(c.getSource()))));

        /* ------------------------------ 建墙 / 改墙 ------------------------------ */
        RequiredArgumentBuilder<S, String> createSource = a.greedy("source").suggests(a.mediaFiles());
        createSource.executes(c -> VideoCommandOps.create(ctxOf.apply(c.getSource()),
                str(c, "name"), intArg(c, "width"), intArg(c, "height"), str(c, "source")));
        root.then(a.literal("create")
                .then(a.word("name")
                        .then(a.integer("width", 1, 64)
                                .then(a.integer("height", 1, 64)
                                        .then(createSource)))));

        RequiredArgumentBuilder<S, Integer> sizeHeight = a.integer("height", 1, 64);
        sizeHeight.executes(c -> VideoCommandOps.size(ctxOf.apply(c.getSource()),
                str(c, "name"), intArg(c, "width"), intArg(c, "height")));
        root.then(a.literal("size")
                .then(a.word("name").suggests(a.wallNames())
                        .then(a.integer("width", 1, 64).then(sizeHeight))));

        root.then(a.literal("move")
                .then(a.word("name").suggests(a.wallNames())
                        .executes(c -> VideoCommandOps.move(ctxOf.apply(c.getSource()), str(c, "name")))));

        RequiredArgumentBuilder<S, String> changeSourceArg = a.greedy("source").suggests(a.mediaFiles());
        changeSourceArg.executes(c -> VideoCommandOps.changeSource(ctxOf.apply(c.getSource()),
                str(c, "name"), str(c, "source")));
        root.then(a.literal("source")
                .then(a.word("name").suggests(a.wallNames()).then(changeSourceArg)));

        root.then(a.literal("remove")
                .then(a.word("name").suggests(a.wallNames())
                        .executes(c -> VideoCommandOps.remove(ctxOf.apply(c.getSource()), str(c, "name")))));
        root.then(a.literal("list").executes(c -> {
            VideoCommandOps.list(ctxOf.apply(c.getSource()));
            return 1;
        }));
        root.then(a.literal("clear").executes(c -> VideoCommandOps.clear(ctxOf.apply(c.getSource()))));

        /* ------------------------------ 播放控制 ------------------------------ */
        root.then(action(a, "play", ctxOf));
        root.then(action(a, "stop", ctxOf));
        root.then(action(a, "pause", ctxOf));
        root.then(action(a, "resume", ctxOf));

        RequiredArgumentBuilder<S, Double> volumeArg = a.decimal("percent", 0);
        volumeArg.executes(c -> VideoCommandOps.volume(ctxOf.apply(c.getSource()),
                str(c, "name"), DoubleArgumentType.getDouble(c, "percent")));
        root.then(a.literal("volume").then(a.word("name").suggests(a.wallNames()).then(volumeArg)));

        RequiredArgumentBuilder<S, Double> seekArg = a.decimal("seconds", 0);
        seekArg.executes(c -> VideoCommandOps.seek(ctxOf.apply(c.getSource()),
                str(c, "name"), DoubleArgumentType.getDouble(c, "seconds")));
        root.then(a.literal("seek").then(a.word("name").suggests(a.wallNames()).then(seekArg)));

        /* ------------------------------ 其它 ------------------------------ */
        root.then(a.literal("audio")
                .then(a.word("name").suggests(a.wallNames())
                        .executes(c -> VideoCommandOps.audio(ctxOf.apply(c.getSource()), str(c, "name")))));
        root.then(a.literal("status").executes(c -> VideoCommandOps.status(ctxOf.apply(c.getSource()))));
        root.then(a.literal("reload").executes(c -> VideoCommandOps.reload(ctxOf.apply(c.getSource()))));

        dispatcher.register(root);

        var node = dispatcher.getRoot().getChild("videos");
        if (node != null) {
            ExampleMod.LOGGER.info("videos: /videos 子命令 -> {}", node.getChildren().stream()
                    .map(com.mojang.brigadier.tree.CommandNode::getName).sorted().toList());
        }
    }

    private static <S> LiteralArgumentBuilder<S> action(Args<S> a, String name,
                                                        Function<S, WallCommandContext> ctxOf) {
        return a.literal(name).then(a.word("name").suggests(a.wallNames())
                .executes(c -> VideoCommandOps.control(ctxOf.apply(c.getSource()), str(c, "name"), name)));
    }

    private static <S> String str(CommandContext<S> c, String name) {
        return StringArgumentType.getString(c, name);
    }

    private static <S> int intArg(CommandContext<S> c, String name) {
        return IntegerArgumentType.getInteger(c, name);
    }
}
