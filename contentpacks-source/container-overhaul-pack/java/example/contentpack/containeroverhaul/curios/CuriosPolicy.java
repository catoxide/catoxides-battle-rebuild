package example.contentpack.containeroverhaul.curios;

import example.contentpack.containeroverhaul.ContainerOverhaulPack;
import example.contentpack.containeroverhaul.survival.SurvivalMenu;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.TriState;
import top.theillusivec4.curios.api.event.CurioCanUnequipEvent;
import top.theillusivec4.curios.api.event.CurioChangeEvent;
import top.theillusivec4.curios.api.event.DropRulesEvent;
import top.theillusivec4.curios.api.type.capability.ICurio;

/**
 * 每槽规则的预留位（Q7）：绑定不可卸下 + 死亡处置 + 扩容件的卸下闸门，全部由物品标签驱动。
 *
 * <p>标签：
 * <ul>
 *   <li>{@code #container-overhaul-pack:curio_binding} —— 装上后不可主动卸下；</li>
 *   <li>{@code #container-overhaul-pack:curio_vanishing} —— 死亡即销毁；</li>
 *   <li>{@code #container-overhaul-pack:inventory_upgrade} —— 物品栏扩容件（见
 *       {@link InventoryUpgrades}）：装一件 +1 行，死亡即销毁，卸下会把还没收走的行锁上时拒绝。</li>
 * </ul>
 *
 * <p>没有进上面两个标签的饰品死亡默认<b>保留</b>（{@code ALWAYS_KEEP}），只有消耗品
 * （可堆叠或带 {@code FOOD} 组件）照常掉落。
 *
 * <p>两条规则都落在 Curios 自己的两处判定上，不做第二条路径：
 * 卸下走 {@link CurioCanUnequipEvent}（{@code DynamicStackHandler#extractItem} 会查它），
 * 死亡走 {@link DropRulesEvent} 的 {@code ALWAYS_KEEP} / {@code DESTROY} 覆盖
 * （Curios 掉落生成时合并）。
 * 升级（tier a → a+1）与「死亡降级」不在本期。
 */
public final class CuriosPolicy {

    public static final TagKey<Item> BINDING =
            TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath(
                    ContainerOverhaulPack.ID, "curio_binding"));
    public static final TagKey<Item> VANISHING =
            TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath(
                    ContainerOverhaulPack.ID, "curio_vanishing"));

    private CuriosPolicy() {
    }

    /** 「消耗品」口径：可堆叠（食物/弹药/卷轴等）或带 {@code FOOD} 组件。 */
    private static boolean isConsumable(ItemStack stack) {
        return stack.getMaxStackSize() > 1 || stack.has(DataComponents.FOOD);
    }

    static void install() {
        NeoForge.EVENT_BUS.addListener(CurioCanUnequipEvent.class, event -> {
            if (event.getStack().is(BINDING)) {
                event.setUnequipResult(TriState.FALSE);
                return;
            }
            if (event.getStack().is(InventoryUpgrades.ROW_TAG)
                    && event.getEntity() instanceof ServerPlayer player
                    && InventoryUpgrades.wouldStrandItems(player.getInventory(),
                            Math.max(0, InventoryUpgrades.equippedItems(player) - 1))) {
                // 拔掉这一件会把后面的行重新锁上，而里面还有东西 —— 锁住的格取不出来。
                event.setUnequipResult(TriState.FALSE);
            }
        });
        NeoForge.EVENT_BUS.addListener(DropRulesEvent.class, event -> {
            // 默认保留：Curios 饰品死亡不掉（消耗品除外，见 isConsumable）。
            event.addOverride(stack -> !stack.is(VANISHING)
                            && !stack.is(InventoryUpgrades.ROW_TAG) && !isConsumable(stack),
                    ICurio.DropRule.ALWAYS_KEEP);
            // 显式标了消失的、以及物品栏扩容件仍销毁；与上面的谓词互斥。
            event.addOverride(stack -> stack.is(VANISHING) || stack.is(InventoryUpgrades.ROW_TAG),
                    ICurio.DropRule.DESTROY);
        });
        // 装备变化后重判 3×3 解锁：开着的生存菜单当场换版式（2×2 ⇄ 3×3）。
        // 事件是服务端在玩家 tick 里比对槽位快照后补发的（Curios 9.x 语义），
        // 菜单数据槽随下一次 broadcastChanges 下发。
        NeoForge.EVENT_BUS.addListener(CurioChangeEvent.class, event -> {
            if (event.getEntity() instanceof ServerPlayer player
                    && player.containerMenu instanceof SurvivalMenu menu) {
                menu.setUnlocked(CraftingUnlock.unlocked(player));
            }
        });
    }
}
