package org.mcfso.videos;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class ExampleMod {
    public static final String MOD_ID = "videos";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    public static void init() {
        // 纯客户端 Mod：不注册任何方块/物品，视频直接贴在任意方块的面上
    }
}
