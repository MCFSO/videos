import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.tree.CommandNode;

import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;

import org.mcfso.videos.fabric.client.VideosCommand;

/**
 * 不启动游戏、只验证 /videos 的命令树与参数解析：
 * 打印子命令、以及几条典型输入的 parse 结果（是否报错、匹配到哪个节点）。
 *
 * 用法：java -cp <fabric runtime classpath> CommandTreeTest
 */
public final class CommandTreeTest {
    public static void main(String[] args) {
        geometryChecks();
        CommandDispatcher<FabricClientCommandSource> dispatcher = new CommandDispatcher<>();
        VideosCommand.register(dispatcher, null);

        CommandNode<FabricClientCommandSource> videos = dispatcher.getRoot().getChild("videos");
        if (videos == null) {
            System.out.println("FAIL: /videos 没注册");
            return;
        }
        System.out.println("subcommands:");
        videos.getChildren().stream().map(CommandNode::getName).sorted()
                .forEach(name -> System.out.println("  " + name));

        String[] samples = {
                "videos",
                "videos help",
                "videos create big 5 3 demo.mp4",
                "videos create big 5 3 https://example.com/a.webm",
                "videos size big 7 4",
                "videos move big",
                "videos source big demo.webm",
                "videos list",
                "videos remove big",
                "videos clear",
                "videos play big",
                "videos stop big",
                "videos pause big",
                "videos resume big",
                "videos volume big 60",
                "videos seek big 12.5",
                "videos status",
                "videos reload"
        };
        System.out.println("parse:");
        for (String sample : samples) {
            var parsed = dispatcher.parse(sample, null);
            String error = "-";
            var nodes = parsed.getContext().getNodes();
            String last = nodes.isEmpty() ? "-" : nodes.get(nodes.size() - 1).getNode().getName();
            System.out.printf("  %-48s nodes=%d last=%-10s error=%s%n", sample, nodes.size(), last, error);
        }
    }

    private static void geometryChecks() {
        System.out.println("geometry (anchor + face + w/h -> min/max/plane):");
        net.minecraft.core.BlockPos anchor = new net.minecraft.core.BlockPos(0, 64, 0);
        for (net.minecraft.core.Direction face : net.minecraft.core.Direction.values()) {
            org.mcfso.videos.client.wall.WallSpec spec = new org.mcfso.videos.client.wall.WallSpec(
                    "t", null, anchor, face, 5, 3, "x", true);
            System.out.printf("  %-6s min=%-16s max=%-16s plane=%.1f%n",
                    face, spec.min().toShortString(), spec.max().toShortString(), spec.planeCoordinate());
        }
    }
}
