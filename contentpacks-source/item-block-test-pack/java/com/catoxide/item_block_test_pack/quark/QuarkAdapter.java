package com.catoxide.item_block_test_pack.quark;

import com.catoxide.catoxidesbattlerebuild.core.integration.ModAdapter;
import com.catoxide.catoxidesbattlerebuild.core.registry.attach.ContentAttachments;

/**
 * Quark 适配器（链路验证用）：把 Quark 的 {@code ICrawlSpaceBlock} 能力
 * 暴露成 attach 类型 {@code quark:crawl_space}。
 *
 * <p>数据侧：{@code blocks/quark_crawl_probe.json} 里写
 * {@code "attach": [{"type": "quark:crawl_space"}]} 即可得到一个"能爬"的方块。
 */
public class QuarkAdapter implements ModAdapter {

    @Override
    public String modId() {
        return "quark";
    }

    @Override
    public String probeClass() {
        return "org.violetmoon.quark.api.ICrawlSpaceBlock";
    }

    @Override
    public String versionRange() {
        return "quark>=4.1";
    }

    @Override
    public void registerAttachments() {
        ContentAttachments.register("quark:crawl_space",
                (props, ctx) -> new QuarkCrawlBlock(props));
        ContentAttachments.declare(
                net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("quark", "crawl_space"),
                "Quark 爬行空间：方块实现 ICrawlSpaceBlock，1 格高空间可爬行", "quark");
    }
}
