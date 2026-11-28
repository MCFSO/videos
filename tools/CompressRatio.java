import java.util.ArrayList;
import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

import org.mcfso.videos.net.RemoteWall;
import org.mcfso.videos.net.SyncPacket;

/** 测 body 的实际体积与 Deflate 压缩比（不启动游戏） */
public final class CompressRatio {
    public static void main(String[] args) {
        long now = 1_764_000_000_000L;
        for (int n : new int[]{1, 20, 100, 300, 1000}) {
            List<SyncPacket.Op> ops = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                ops.add(SyncPacket.Op.upsert(RemoteWall.of(i + 1, "wall" + i, RemoteWall.dim("minecraft:overworld"),
                                new BlockPos(i * 6, 64, 0), Direction.NORTH, 5, 3,
                                "https://cdn.example.com/movie.mp4", true)
                        .withPlayback(now - 5000L, 0L, false, true)));
            }
            int[] m = SyncPacket.measure(ops, now);
            System.out.printf("n=%4d  原始=%6d  deflate=%5d  采用=%s  实际body=%6d  每面墙≈%.1f 字节%n",
                    n, m[0], m[1], m[2] == 1 ? "压缩" : "原始", m[3], m[3] / (double) n);
        }
    }

    private CompressRatio() {
    }
}
