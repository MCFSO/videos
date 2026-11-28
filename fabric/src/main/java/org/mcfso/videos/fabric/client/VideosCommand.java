package org.mcfso.videos.fabric.client;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.suggestion.SuggestionProvider;

import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;

import net.minecraft.commands.CommandBuildContext;
import net.minecraft.network.chat.Component;

import org.mcfso.videos.client.command.VideoCommandOps;
import org.mcfso.videos.client.command.VideoCommandTree;
import org.mcfso.videos.client.command.WallCommandContext;

/** Fabric 侧的 {@code /videos}：只是把命令源和构造器接到共用命令树上 */
public final class VideosCommand {
    private VideosCommand() {
    }

    public static void register(CommandDispatcher<FabricClientCommandSource> dispatcher, CommandBuildContext ctx) {
        VideoCommandTree.build(dispatcher, new Args(), VideosCommand::context);
    }

    private static WallCommandContext context(FabricClientCommandSource source) {
        return new WallCommandContext() {
            @Override
            public void ok(String message) {
                source.sendFeedback(VideoCommandOps.green(message));
            }

            @Override
            public void error(String message) {
                source.sendError(Component.literal("[videos] " + message));
            }
        };
    }

    private static final class Args implements VideoCommandTree.Args<FabricClientCommandSource> {
        @Override
        public LiteralArgumentBuilder<FabricClientCommandSource> literal(String name) {
            return ClientCommands.literal(name);
        }

        @Override
        public RequiredArgumentBuilder<FabricClientCommandSource, String> word(String name) {
            return ClientCommands.argument(name, StringArgumentType.word());
        }

        @Override
        public RequiredArgumentBuilder<FabricClientCommandSource, String> greedy(String name) {
            return ClientCommands.argument(name, StringArgumentType.greedyString());
        }

        @Override
        public RequiredArgumentBuilder<FabricClientCommandSource, Integer> integer(String name, int min, int max) {
            return ClientCommands.argument(name, IntegerArgumentType.integer(min, max));
        }

        @Override
        public RequiredArgumentBuilder<FabricClientCommandSource, Double> decimal(String name, double min) {
            return ClientCommands.argument(name, DoubleArgumentType.doubleArg(min));
        }

        @Override
        public SuggestionProvider<FabricClientCommandSource> wallNames() {
            return VideoCommandTree.wallNameSuggestions();
        }

        @Override
        public SuggestionProvider<FabricClientCommandSource> mediaFiles() {
            return VideoCommandTree.mediaFileSuggestions();
        }
    }
}
