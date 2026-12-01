package com.catoxide.catoxidesbattlerebuild.mixin;

import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.ItemCombinerMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * 读取 {@code ItemCombinerMenu.access}（protected）。
 *
 * <p>铁砧 mixin 需要拿服务端 {@code ServerLevel} 来区分「服务端真正结算」和
 * 「客户端预览」：只让服务端写 {@code custom_max_durability} 组件，避免两边各扣一次。
 * {@code AnvilMenu} 自己没声明这个字段（在父类），{@code @Shadow} 定位不到，
 * 所以用接口 accessor 这一层。
 */
@Mixin(ItemCombinerMenu.class)
public interface ItemCombinerMenuAccessor {

    @Accessor("access")
    ContainerLevelAccess getAccess();
}
