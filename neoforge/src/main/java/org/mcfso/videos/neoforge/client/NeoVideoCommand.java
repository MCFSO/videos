package org.mcfso.videos.neoforge.client;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.suggestion.SuggestionProvider;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

import org.mcfso.videos.client.command.VideoCommandOps;
import org.mcfso.videos.client.command.VideoCommandTree;
import org.mcfso.videos.client.command.WallCommandContext;

/** NeoForge 侧的 {@code /videos}：把原版命令源接进共用命令树 */
public final class NeoVideoCommand {
    private NeoVideoCommand() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        VideoCommandTree.build(dispatcher, new Args(), NeoVideoCommand::context);
    }

    private static WallCommandContext context(CommandSourceStack source) {
        return new WallCommandContext() {
            @Override
            public void ok(String message) {
                source.sendSuccess(() -> VideoCommandOps.green(message), false);
            }

            @Override
            public void error(String message) {
                source.sendFailure(Component.literal("[videos] " + message));
            }
        };
    }

    private static final class Args implements VideoCommandTree.Args<CommandSourceStack> {
        @Override
        public LiteralArgumentBuilder<CommandSourceStack> literal(String name) {
            return Commands.literal(name);
        }

        @Override
        public RequiredArgumentBuilder<CommandSourceStack, String> word(String name) {
            return Commands.argument(name, StringArgumentType.word());
        }

        @Override
        public RequiredArgumentBuilder<CommandSourceStack, String> greedy(String name) {
            return Commands.argument(name, StringArgumentType.greedyString());
        }

        @Override
        public RequiredArgumentBuilder<CommandSourceStack, Integer> integer(String name, int min, int max) {
            return Commands.argument(name, IntegerArgumentType.integer(min, max));
        }

        @Override
        public RequiredArgumentBuilder<CommandSourceStack, Double> decimal(String name, double min) {
            return Commands.argument(name, DoubleArgumentType.doubleArg(min));
        }

        @Override
        public SuggestionProvider<CommandSourceStack> wallNames() {
            return VideoCommandTree.wallNameSuggestions();
        }

        @Override
        public SuggestionProvider<CommandSourceStack> mediaFiles() {
            return VideoCommandTree.mediaFileSuggestions();
        }
    }
}
