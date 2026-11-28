package org.mcfso.videos.fabric.net;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * 同步包外壳：整包就是一个字节数组。
 *
 * <p>这样 Paper 插件也能用 {@code Player#sendPluginMessage("videos:wall_sync", bytes)}
 * 往同一个通道灌数据，客户端解出来的字节完全一样。</p>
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
