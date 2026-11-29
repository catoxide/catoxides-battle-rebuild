package com.catoxide.catoxidesbattlerebuild.core.tech;

import com.catoxide.catoxidesbattlerebuild.core.contentpack.Capability;

/**
 * 科技树相关的跨包能力 token（形态 A：token + provide/get）。
 *
 * <p>数据包在 {@code register()} 里 {@code context.provide(TREE_DATA, ...)}；
 * 科技树包在 {@code register()} 里取（MANIFEST 硬依赖数据包以保证顺序）。
 */
public final class TechDataCaps {

    private TechDataCaps() {
    }

    /** 科技树数据源：{@code techs/tree.json} 原文。 */
    public static final Capability<ITechTreeData> TREE_DATA =
            Capability.of("tech", "tree_data", ITechTreeData.class);
}