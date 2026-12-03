package example.contentpack.durability;

import com.catoxide.catoxidesbattlerebuild.core.durability.DurabilityCapabilities;
import com.catoxide.catoxidesbattlerebuild.core.durability.IDurabilityDegradationHandler;
import com.catoxide.catoxidesbattlerebuild.core.durability.IVariableDurability;
import com.catoxide.catoxidesbattlerebuild.util.LogManager;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * 耐久降级 / 相同物品合并的实现（从耐久项目 {@code Durability_overhaul_Neoforge} 完整移植）。
 *
 * <p>主 mod 的能力点只负责「判定 + 委派」，机制全在这里：
 * <ol>
 *   <li><b>经验修补 Mending</b>：每修复 1 点耐久，按概率把最大耐久 -1；</li>
 *   <li><b>铁砧 Anvil</b>：最大耐久减少量 = 本次修复量 × 比例（至少 1）；</li>
 *   <li><b>合成台「相同物品合并」</b>：取代原版 {@code RepairItemRecipe} ——
 *       N 件同名受损件合成一件，清掉全部附魔，最大耐久按 {@code mergeLossRatio} 扣、
 *       不低于 {@code mergeFloorRatio} 的地板，结果满耐久。</li>
 * </ol>
 *
 * <p>通用规则：
 * <ul>
 *   <li>先查豁免表 {@code exemptItems}，命中则不降上限（合并仍会修复/清附魔）；</li>
 *   <li>再查按物品覆盖表，未覆盖用全局默认；</li>
 *   <li>所有异常吞掉并记 ERROR —— 修复流程不能因为降级逻辑崩掉。</li>
 * </ul>
 *
 * <p>配置全部是 {@code HOT}：每次处理都从 {@link DurabilityConfig} 现读，不缓存。
 */
public class DegradationHandler implements IDurabilityDegradationHandler {

    private static final String TAG = "DegradationHandler";
    private static final Random RANDOM = new Random();

    // ============================================================
    // 经验修补 / Mending（每点独立概率）
    // ============================================================

    @Override
    public void processMendingDegradation(ItemStack stack, ServerLevel level, int repairAmount) {
        try {
            if (level == null || stack.isEmpty() || repairAmount <= 0) {
                return;
            }
            if (stack.getMaxDamage() <= 0) {
                return;
            }
            String itemId = getItemId(stack);
            if (itemId == null || isExempt(itemId)) {
                return;
            }

            double chance = DurabilityConfig.mendingOverrides()
                    .getOrDefault(itemId, DurabilityConfig.mendingChance());
            if (chance <= 0) {
                return;
            }

            // 每修复 1 点独立判定一次
            int totalReduction = 0;
            for (int i = 0; i < repairAmount; i++) {
                if (RANDOM.nextFloat() < chance) {
                    totalReduction++;
                }
            }
            if (totalReduction <= 0) {
                LogManager.serverDebug(TAG, "[Mending] no degradation for %s (repaired %d pts, chance %.2f)",
                        itemId, repairAmount, chance);
                return;
            }
            reduceMaxDurability(stack, totalReduction, "Mending", itemId, chance);
        } catch (Throwable t) {
            LogManager.serverError(TAG, "Mending degradation failed: %s", t.getMessage());
        }
    }

    // ============================================================
    // 铁砧 / Anvil（按修复量比例）
    // ============================================================

    @Override
    public void processAnvilDegradation(ItemStack result, ItemStack left, ServerLevel level) {
        try {
            if (result == null || result.isEmpty() || left == null || left.isEmpty()) {
                return;
            }
            if (result.getItem() != left.getItem()) {
                return; // 改名/换物品，不算修复
            }
            int restored = left.getDamageValue() - result.getDamageValue();
            if (restored <= 0) {
                return; // 没修
            }
            applyRatio(result, restored, DurabilityConfig.anvilRatio(),
                    DurabilityConfig.anvilOverrides(), "Anvil");
        } catch (Throwable t) {
            LogManager.serverError(TAG, "Anvil degradation failed: %s", t.getMessage());
        }
    }

    // ============================================================
    // 合成台「相同物品合并」/ Crafting merge（取代原版 RepairItemRecipe）
    // ============================================================

    @Override
    public boolean matchesCraftingMerge(CraftingInput input) {
        return collectMergeInputs(input) != null;
    }

    /**
     * 耐久项目 {@code DirectRepairRecipe} 的结果逻辑：
     * 以第一件为模板 copy（保留自定义组件），清掉全部附魔，最大耐久 -{@code mergeLossRatio}，
     * 下限为原始上限的 {@code mergeFloorRatio}，结果满耐久。
     *
     * <p>原实现里的 {@code totalRemaining} 求和后并未参与结果（最后直接 {@code setDamageValue(0)}），
     * 这里按实际行为移植：合并结果就是满耐久。
     */
    @Override
    public ItemStack assembleCraftingMerge(CraftingInput input) {
        try {
            List<ItemStack> items = collectMergeInputs(input);
            if (items == null) {
                return ItemStack.EMPTY;
            }
            ItemStack first = items.get(0);
            ItemStack result = first.copy();
            int baseMax = result.getMaxDamage();

            // 原版合并只保留诅咒；这里按耐久项目：全部清掉
            result.remove(DataComponents.ENCHANTMENTS);

            String itemId = getItemId(result);
            IVariableDurability cap = result.getCapability(DurabilityCapabilities.VAR_DURABILITY_CAP, null);
            int currentMax = cap != null ? cap.getMaxDamage(result) : baseMax;

            if (itemId != null && isExempt(itemId)) {
                result.setDamageValue(0);
                LogManager.serverInfo(TAG, "[Merge] %d x %s: exempt, no max loss (enchantments stripped)",
                        items.size(), itemId);
                return result;
            }

            int loss = Math.max(1, (int) (currentMax * DurabilityConfig.mergeLossRatio()));
            int floor = Math.max(1, (int) (baseMax * DurabilityConfig.mergeFloorRatio()));
            int newMax = Math.max(floor, currentMax - loss);
            if (cap != null) {
                cap.setMaxDamage(result, newMax);
            }
            result.setDamageValue(0);
            LogManager.serverInfo(TAG, "[Merge] %d x %s: max %d -> %d, enchantments stripped",
                    items.size(), itemId, currentMax, newMax);
            return result;
        } catch (Throwable t) {
            LogManager.serverError(TAG, "Crafting merge failed: %s", t.getMessage());
            return ItemStack.EMPTY;
        }
    }

    /**
     * 收集合并输入：所有非空格都必须是「同物品 + 单件 + 可损坏 + 已受损」，且至少 2 件。
     *
     * <p>比耐久项目原实现严一点（原实现用 {@code isSameItemSameComponents}，会把不同
     * damage 的两件判成不同物品；且会忽略格子里的满耐久件，导致它被合成消耗掉）。
     * 这里按「同物品」判定，任何不满足条件的非空格都直接拒绝合。
     */
    private static List<ItemStack> collectMergeInputs(CraftingInput input) {
        List<ItemStack> items = new ArrayList<>();
        for (ItemStack stack : input.items()) {
            if (stack.isEmpty()) {
                continue;
            }
            if (stack.getCount() != 1 || !stack.isDamageableItem() || !stack.isDamaged()) {
                return null;
            }
            items.add(stack);
        }
        if (items.size() < 2) {
            return null;
        }
        ItemStack first = items.get(0);
        for (ItemStack item : items) {
            if (!ItemStack.isSameItem(first, item)) {
                return null;
            }
        }
        return items;
    }

    // ============================================================
    // 核心逻辑
    // ============================================================

    private void applyRatio(ItemStack result, int restored, double defaultRatio,
                            Map<String, Double> overrides, String source) {
        if (result.getMaxDamage() <= 0) {
            return;
        }
        String itemId = getItemId(result);
        if (itemId == null || isExempt(itemId)) {
            return;
        }
        double ratio = overrides.getOrDefault(itemId, defaultRatio);
        if (ratio <= 0) {
            return;
        }
        int amount = Math.max(1, (int) (restored * ratio));
        reduceMaxDurability(result, amount, source, itemId, ratio);
    }

    private void reduceMaxDurability(ItemStack stack, int amount, String source, String itemId, double value) {
        IVariableDurability cap = stack.getCapability(DurabilityCapabilities.VAR_DURABILITY_CAP, null);
        if (cap == null) {
            return; // 没有可变耐久能力：保持原版（不写组件）
        }
        int currentMax = cap.getMaxDamage(stack);
        int newMax = Math.max(1, currentMax - amount);
        cap.setMaxDamage(stack, newMax);
        LogManager.serverInfo(TAG, "[%s] %s: max durability %d -> %d (-%d, value %.2f)",
                source, itemId, currentMax, newMax, amount, value);
    }

    private static boolean isExempt(String itemId) {
        Set<String> exempt = DurabilityConfig.exemptItems();
        return exempt.contains(itemId);
    }

    private static String getItemId(ItemStack stack) {
        ResourceLocation key = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return key != null ? key.toString() : null;
    }
}
