import java.util.ArrayList;
import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

import org.mcfso.videos.net.RemoteWall;
import org.mcfso.videos.net.SyncPacket;

/**
 * 不启动游戏，验证同步包的编解码 + 统计实际包大小：
 * 只传「贴哪 + 网址 + 时间轴」，不传任何视频数据。
 */
public final class SyncRoundTripTest {
    public static void main(String[] args) {
        long serverNow = 1_764_000_000_000L;

        List<SyncPacket.Op> ops = new ArrayList<>();
        // 1) 单面墙
        RemoteWall single = RemoteWall.of(1, "lobby", RemoteWall.dim("minecraft:overworld"),
                        new BlockPos(12, 64, -8), Direction.NORTH, 5, 3, "demo.mp4", true)
                .withPlayback(serverNow - 42_000L, 0L, false, true);
        ops.add(SyncPacket.Op.upsert(single));
        report("单面墙 rev=1", ops, 1, serverNow);

        // 2) 20 面墙（同名素材，考验字符串表）
        ops.clear();
        for (int i = 0; i < 20; i++) {
            ops.add(SyncPacket.Op.upsert(RemoteWall.of(i + 1, "wall" + i, RemoteWall.dim("minecraft:overworld"),
                            new BlockPos(i * 6, 64, 0), Direction.NORTH, 5, 3, "https://cdn.example.com/movie.mp4", true)
                    .withPlayback(serverNow - 5_000L, 0L, false, true)));
        }
        report("20 面墙 rev=2", ops, 2, serverNow);

        // 3) 增量：改一面墙的尺寸
        ops.clear();
        ops.add(SyncPacket.Op.upsert(single.withSize(7, 4)));
        report("增量 rev=3", ops, 3, serverNow);

        // 4) 增量：删除
        ops.clear();
        ops.add(SyncPacket.Op.remove(7));
        report("删除 rev=4", ops, 4, serverNow);

        // 5) 大墙（300 面）看分片
        ops.clear();
        for (int i = 0; i < 300; i++) {
            ops.add(SyncPacket.Op.upsert(RemoteWall.of(i + 1, "wall" + i, RemoteWall.dim("minecraft:overworld"),
                            new BlockPos(i * 6, 64, 0), Direction.NORTH, 5, 3, "https://cdn.example.com/movie.mp4", true)
                    .withPlayback(serverNow - 5_000L, 0L, false, true)));
        }
        report("300 面墙 rev=5", ops, 5, serverNow);
    }

    private static void report(String label, List<SyncPacket.Op> ops, long revision, long serverNow) {
        byte[] body = SyncPacket.encodeBody(ops, serverNow);
        List<byte[]> packets = SyncPacket.frame(SyncPacket.TYPE_SNAPSHOT, revision, serverNow, body);
        int total = packets.stream().mapToInt(p -> p.length).sum();

        // 回环验证
        int wallCount = 0;
        int removed = 0;
        long startedAt = 0L;
        boolean paused = true;
        SyncPacket.Decoded decoded = SyncPacket.decode(packets.get(0));
        List<SyncPacket.Op> back = SyncPacket.decodeBody(
                packets.size() == 1 ? decoded.body() : concat(packets), decoded.serverNowMillis());
        for (SyncPacket.Op op : back) {
            if (op.kind() == 2) {
                removed++;
            } else {
                wallCount++;
                startedAt = op.wall().startedAtMillis();
                paused = op.wall().paused();
            }
        }
        System.out.printf("%-16s body=%5d 压缩后=%5d 包数=%d 实际发送=%6d 字节  回环: 墙=%d 删除=%d startedAt=%d paused=%s%n",
                label, body.length, body.length, packets.size(), total, wallCount, removed,
                wallCount == 0 ? 0 : startedAt - serverNow, paused);
    }

    private static byte[] concat(List<byte[]> packets) {
        int size = 0;
        List<byte[]> bodies = new ArrayList<>();
        for (byte[] packet : packets) {
            byte[] b = SyncPacket.decode(packet).body();
            bodies.add(b);
            size += b.length;
        }
        byte[] all = new byte[size];
        int off = 0;
        for (byte[] b : bodies) {
            System.arraycopy(b, 0, all, off, b.length);
            off += b.length;
        }
        return all;
    }
}
