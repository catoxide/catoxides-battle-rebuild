package example.contentpack.tech;

import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * 研究台物品的组件类型。
 *
 * <p>{@code tech_tree_pack:table_state} 保存整台研究台的状态快照（{@link TechSavedData#exportTable}
 * 产出的 NBT：已解锁节点、解锁时刻、研究点余额、研究项提交时刻、每节点进度、当前研究目标）。
 * 空白研究台没有这个组件；带状态的台子同时把 {@code max_stack_size} 设为 1，避免两张状态相同的
 * 台子叠在一起、放下一张时把同一份进度复制到剩余物品上。
 */
public final class TechTableComponents {

    private static final String NAMESPACE = "tech_tree_pack";

    public static final DeferredRegister<DataComponentType<?>> COMPONENTS =
            DeferredRegister.create(Registries.DATA_COMPONENT_TYPE, NAMESPACE);

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<CompoundTag>> TABLE_STATE =
            COMPONENTS.register("table_state", () -> DataComponentType.<CompoundTag>builder()
                    .persistent(CompoundTag.CODEC)
                    .networkSynchronized(ByteBufCodecs.COMPOUND_TAG)
                    .cacheEncoding()
                    .build());

    private TechTableComponents() {
    }

    public static void register(IEventBus modBus) {
        COMPONENTS.register(modBus);
    }

    /** 物品是否带整台状态快照。 */
    public static boolean hasState(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        CompoundTag state = stack.get(TABLE_STATE);
        return state != null && !state.isEmpty();
    }
}
