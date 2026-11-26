package example.contentpack.containeroverhaul.curios;

import example.contentpack.containeroverhaul.ContainerOverhaulPack;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;

/**
 * 3×3 合成的解锁判定（原位 3×3 / Q7 / Q10）：装备中的 Curios 件里有任意一件属于
 * {@code #container-overhaul-pack:crafting_3x3} 才解锁。
 *
 * <p>标签内容由搓包决定（升级件的具体物品还没定），代码只认标签本身；标签不存在 = 永远锁着，
 * 不报错。Curios 缺席时也锁着（Q10：3×3 解锁依赖升级品，缺席即不可解锁）。
 *
 * <p>服务端是权威判定：开生存菜单时判一次，结果随开屏数据同步到客户端
 * （{@code SurvivalMenuNetwork}）；客户端不自己算。
 */
public final class CraftingUnlock {

    /** 已装备的 Curios 件属于这个标签即解锁 3×3。 */
    public static final TagKey<Item> UPGRADE_TAG = TagKey.create(Registries.ITEM,
            ResourceLocation.fromNamespaceAndPath(ContainerOverhaulPack.ID, "crafting_3x3"));

    private CraftingUnlock() {
    }

    public static boolean unlocked(Player player) {
        if (player == null || !CuriosCompat.available()) {
            return false;
        }
        for (CuriosCell cell : CuriosAccess.cells(player)) {
            if (!cell.stack().isEmpty() && cell.stack().is(UPGRADE_TAG)) {
                return true;
            }
        }
        return false;
    }
}
