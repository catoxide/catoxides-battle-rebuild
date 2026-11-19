package example.contentpack.tech;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/** 物品 id 解析（数据加载时注册表尚未填充，只能运行期解析）。 */
public final class TechItems {

    private TechItems() {
    }

    public static Item resolve(ResourceLocation id) {
        return id == null ? null : BuiltInRegistries.ITEM.getOptional(id).orElse(null);
    }

    /** 图标物品栈；{@code customData} 非空时写成 {@code minecraft:custom_data}。 */
    public static ItemStack stack(ResourceLocation id, CompoundTag customData) {
        Item item = resolve(id);
        if (item == null) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = new ItemStack(item);
        if (customData != null && !customData.isEmpty()) {
            stack.set(DataComponents.CUSTOM_DATA, CustomData.of(customData.copy()));
        }
        return stack;
    }
}
