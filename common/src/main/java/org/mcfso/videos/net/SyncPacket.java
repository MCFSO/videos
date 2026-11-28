package org.mcfso.videos.net;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.Set;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/**
 * 视频墙同步协议（只传「贴在哪 + 播哪个网址 + 播放时间轴」，<b>不传任何视频数据</b>）。
 *
 * <pre>
 * 包 = [u8 version][u8 type][u8 flags][i64 revision][i64 serverNowMillis]
 *      [varint chunkIndex][varint chunkCount][body...]
 *
 *  type: 1=SNAPSHOT（全量） 2=DELTA（增量） 3=HELLO（C2S） 4=ACK（C2S）
 *
 * body（始终以 1 字节 flag 开头：0=原始，1=Deflate）：
 *   varint tableCount, [str]...         // 名字 / 网址 去重后的字符串表
 *   varint dimCount,   [str]...         // 维度标识符
 *   varint opCount,
 *     op: u8 kind(1=upsert 2=remove)
 *       upsert: varint id, u8 flags(enabled), varint nameIdx, varint dimIdx,
 *               zigzag x, zigzag y, zigzag z, u8 face, varint width, varint height, varint sourceIdx,
 *               varint startedOffset(serverNow-startedAt), varint pausedPositionMillis,
 *               u8 playFlags(bit0 paused, bit1 loop)
 *       remove: varint id
 * </pre>
 *
 * 体积参考：1 面墙 ≈ 80 字节，20 面墙 ≈ 260 字节，1000 面墙 ≈ 9 KB（约 9 字节/面）。
 */
public final class SyncPacket {
    public static final int VERSION = 1;

    public static final int TYPE_SNAPSHOT = 1;
    public static final int TYPE_DELTA = 2;
    public static final int TYPE_HELLO = 3;
    public static final int TYPE_ACK = 4;

    public static final int FLAG_DEFLATED = 0x01;

    /** 单包 body 上限：留足余量给原版 CustomPayload 的 32767 字节限制 */
    public static final int MAX_CHUNK = 20000;
    /** 解压后上限，防炸弹 */
    public static final int MAX_BODY = 4 * 1024 * 1024;
    /** 小于这个值就别压了，压了反而更大 */
    private static final int COMPRESS_THRESHOLD = 160;
    /** 压缩收益不足这么多字节也不压 */
    private static final int COMPRESS_MIN_GAIN = 8;

    public record Op(int kind, RemoteWall wall, int id) {
        public static Op upsert(RemoteWall wall) {
            return new Op(1, wall, wall.id());
        }

        public static Op remove(int id) {
            return new Op(2, null, id);
        }
    }

    private SyncPacket() {
    }

    /* ------------------------------ 编码 ------------------------------ */

    /** 未压缩的 body（不含 flag 字节） */
    private static byte[] encodeRaw(List<Op> ops, long serverNowMillis) {
        Set<String> table = new LinkedHashSet<>();
        List<String> dims = new ArrayList<>();
        for (Op op : ops) {
            if (op.wall() == null) {
                continue;
            }
            table.add(op.wall().name());
            table.add(op.wall().source());
            String dim = op.wall().dimension().identifier().toString();
            if (!dims.contains(dim)) {
                dims.add(dim);
            }
        }
        List<String> strings = new ArrayList<>(table);
        Bin.Writer body = new Bin.Writer(64 + ops.size() * 16);
        body.varint(strings.size());
        for (String s : strings) {
            body.str(s);
        }
        body.varint(dims.size());
        for (String d : dims) {
            body.str(d);
        }
        body.varint(ops.size());
        for (Op op : ops) {
            if (op.kind() == 2) {
                body.u8(2).varint(op.id());
                continue;
            }
            RemoteWall w = op.wall();
            body.u8(1)
                    .varint(w.id())
                    .u8(w.enabled() ? 1 : 0)
                    .varint(strings.indexOf(w.name()))
                    .varint(dims.indexOf(w.dimension().identifier().toString()))
                    .zigzag(w.anchor().getX())
                    .zigzag(w.anchor().getY())
                    .zigzag(w.anchor().getZ())
                    .u8(w.face().ordinal())
                    .varint(w.width())
                    .varint(w.height())
                    .varint(strings.indexOf(w.source()))
                    .varint(clamp(serverNowMillis - w.startedAtMillis()))
                    .varint(clamp(w.pausedPositionMillis()))
                    .u8((w.paused() ? 1 : 0) | (w.loop() ? 2 : 0));
        }
        return body.toByteArray();
    }

    private static int clamp(long value) {
        return (int) Math.min(Integer.MAX_VALUE, Math.max(0L, value));
    }

    private static byte[] marked(int flag, byte[] payload) {
        byte[] out = new byte[payload.length + 1];
        out[0] = (byte) flag;
        System.arraycopy(payload, 0, out, 1, payload.length);
        return out;
    }

    /** 带压缩标记的 body */
    public static byte[] encodeBody(List<Op> ops, long serverNowMillis) {
        byte[] raw = encodeRaw(ops, serverNowMillis);
        if (raw.length >= COMPRESS_THRESHOLD) {
            byte[] deflated = Bin.deflate(raw);
            if (deflated.length + COMPRESS_MIN_GAIN < raw.length) {
                return marked(1, deflated);
            }
        }
        return marked(0, raw);
    }

    /** 观测用：{原始体积, Deflate 体积, 实际采用(1=压缩 0=原始), 实际发送 body 体积} */
    public static int[] measure(List<Op> ops, long serverNowMillis) {
        byte[] raw = encodeRaw(ops, serverNowMillis);
        byte[] deflated = Bin.deflate(raw);
        byte[] chosen = encodeBody(ops, serverNowMillis);
        return new int[]{raw.length, deflated.length, chosen[0] == 1 ? 1 : 0, chosen.length};
    }

    /* --------------------------- 分包 / 解包 --------------------------- */

    /** 把 body 拆成一个或多个包（每个 ≤ MAX_CHUNK） */
    public static List<byte[]> frame(int type, long revision, long serverNowMillis, byte[] body) {
        int chunks = Math.max(1, (body.length + MAX_CHUNK - 1) / MAX_CHUNK);
        List<byte[]> packets = new ArrayList<>(chunks);
        for (int i = 0; i < chunks; i++) {
            int from = i * MAX_CHUNK;
            int len = Math.min(MAX_CHUNK, body.length - from);
            Bin.Writer w = new Bin.Writer(len + 32);
            w.u8(VERSION)
                    .u8(type)
                    .u8(0)
                    .i64(revision)
                    .i64(serverNowMillis)
                    .varint(i)
                    .varint(chunks)
                    .bytes(java.util.Arrays.copyOfRange(body, from, from + len));
            packets.add(w.toByteArray());
        }
        return packets;
    }

    public record Decoded(int version, int type, int flags, long revision, long serverNowMillis,
                          int chunkIndex, int chunkCount, byte[] body) {
    }

    public static Decoded decode(byte[] data) {
        Bin.Reader r = new Bin.Reader(data);
        int version = r.u8();
        if (version != VERSION) {
            throw new IllegalStateException("不支持的协议版本 " + version);
        }
        int type = r.u8();
        int flags = r.u8();
        long revision = r.i64();
        long serverNowMillis = r.i64();
        int chunkIndex = r.varint();
        int chunkCount = r.varint();
        byte[] body = r.bytes(r.remaining());
        return new Decoded(version, type, flags, revision, serverNowMillis, chunkIndex, chunkCount, body);
    }

    /** 解出 op 列表（body 第一个字节是压缩标记） */
    public static List<Op> decodeBody(byte[] encoded, long serverNowMillis) {
        byte[] body;
        if (encoded.length == 0) {
            body = encoded;
        } else if ((encoded[0] & 0xFF) == 1) {
            byte[] payload = new byte[encoded.length - 1];
            System.arraycopy(encoded, 1, payload, 0, payload.length);
            body = Bin.inflate(payload, MAX_BODY);
        } else {
            body = new byte[encoded.length - 1];
            System.arraycopy(encoded, 1, body, 0, body.length);
        }

        Bin.Reader r = new Bin.Reader(body);
        int tableSize = r.varint();
        List<String> strings = new ArrayList<>(tableSize);
        for (int i = 0; i < tableSize; i++) {
            strings.add(r.str());
        }
        int dimCount = r.varint();
        List<String> dims = new ArrayList<>(dimCount);
        for (int i = 0; i < dimCount; i++) {
            dims.add(r.str());
        }
        int opCount = r.varint();
        List<Op> ops = new ArrayList<>(opCount);
        Map<Integer, RemoteWall> byId = new LinkedHashMap<>();
        for (int i = 0; i < opCount; i++) {
            int kind = r.u8();
            if (kind == 2) {
                ops.add(Op.remove(r.varint()));
                continue;
            }
            int id = r.varint();
            boolean enabled = r.u8() != 0;
            String name = strings.get(r.varint());
            String dim = dims.get(r.varint());
            int x = r.zigzag();
            int y = r.zigzag();
            int z = r.zigzag();
            int faceOrdinal = r.u8();
            int width = r.varint();
            int height = r.varint();
            String source = strings.get(r.varint());
            long startedOffset = r.varint();
            long pausedPos = r.varint();
            int playFlags = r.u8();
            Direction face = Direction.values()[Math.floorMod(faceOrdinal, 6)];
            RemoteWall wall = new RemoteWall(id, name, RemoteWall.dim(dim), new BlockPos(x, y, z),
                    face, width, height, source, enabled,
                    serverNowMillis - startedOffset, pausedPos, (playFlags & 1) != 0, (playFlags & 2) != 0);
            byId.put(id, wall);
            ops.add(Op.upsert(wall));
        }
        return ops;
    }
}
