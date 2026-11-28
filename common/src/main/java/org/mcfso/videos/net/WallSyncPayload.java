package org.mcfso.videos.net;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * 同步包外壳：整包就是一个字节数组（格式见 {@link SyncPacket}）。
 *
 * <p>与加载器无关，Fabric 的 {@code ServerPlayNetworking} 和 NeoForge 的
 * {@code PacketDistributor} 都用它；Paper 插件往同一个通道 {@code videos:wall_sync}
 * 灌原始字节，客户端解出来完全一样。</p>
 */
public record WallSyncPayload(byte[] data) implements CustomPacketPayload {
    public static final Type<WallSyncPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath("videos", "wall_sync"));

    public static final StreamCodec<FriendlyByteBuf, WallSyncPayload> CODEC = StreamCodec.of(
            (buf, payload) -> buf.writeBytes(payload.data()),
            buf -> {
                byte[] bytes = new byte[buf.readableBytes()];
                buf.readBytes(bytes);
                return new WallSyncPayload(bytes);
            });

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
