package com.catoxide.catoxidesbattlerebuild.core.registry.attach;

import net.minecraft.world.level.block.entity.BlockEntityType;

import java.util.function.Supplier;

/**
 * 方块实体类型的延迟引用。
 *
 * <p>attach 工厂在建 Block 时通常需要“自己的 BE 类型”（{@code newBlockEntity} 要传类型），
 * 而 BE 类型在注册阶段才物化 —— 所以工厂拿到的不是 {@link BlockEntityType} 本身，而是这个 ref，
 * 在运行时（{@code get()}）才解析。
 */
public final class BlockEntityRef implements Supplier<BlockEntityType<?>> {

    private final Supplier<BlockEntityType<?>> delegate;

    public BlockEntityRef(Supplier<BlockEntityType<?>> delegate) {
        this.delegate = delegate;
    }

    @Override
    public BlockEntityType<?> get() {
        return delegate.get();
    }
}
