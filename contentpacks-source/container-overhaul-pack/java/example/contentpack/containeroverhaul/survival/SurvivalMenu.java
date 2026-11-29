package example.contentpack.containeroverhaul.survival;

import com.catoxide.catoxidesbattlerebuild.core.inventory.ItemReturns;
import com.catoxide.catoxidesbattlerebuild.core.inventory.PlayerInventoryLayout;
import com.catoxide.catoxidesbattlerebuild.core.ui.AuxPanels;
import com.mojang.datafixers.util.Pair;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentEffectComponents;
import net.minecraft.world.item.enchantment.EnchantmentHelper;

/**
 * 生存玩家菜单：在原版物品栏屏里原位显示合成区（Q3 原位 3×3）。
 *
 * <p>合成逻辑整段继承原版 {@link CraftingMenu}：3×3 {@code TransientCraftingContainer}、
 * 结果格「原版瞬态语义」、配方书放置（{@code getSize()/getGridWidth()/recipeMatches()}）、
 * 关屏 {@code removed()} 把网格倒回物品栏 / 掉出 —— 这些都是原版类自己跑的，不重写。
 *
 * <p>槽位布局（下标固定，屏与配方书都按它摆）：
 * <pre>
 *   0        结果格
 *   1–9      3×3 网格（未解锁只摆 1–4，5–9 藏起来）
 *   10–36    玩家主栏（容器 9–35）
 *   37–45    快捷栏（容器 0–8）
 *   46–49    护甲（容器 45–48）
 *   50       副手（容器 49）
 *   51 起    本包附属板（背包第 4 行 + 升级格，由 {@code SidePanelMounts} 追加）
 * </pre>
 * 主栏 / 快捷栏沿用 {@code CraftingMenu} 自己加的槽；护甲 / 副手由本类补在原版位置，
 * 行为照 {@code ArmorSlot}（装/卸事件、绑定诅咒不可脱、空槽图标）。
 *
 * <p>未解锁 = 2×2 语义：{@code getSize()=5 / getGridWidth()=getGridHeight()=2}，
 * 配方书只会往菜单槽 0–4 放料；隐藏的 5 格连点击也拒绝（{@link #clicked}）。
 * 解锁状态可以动态切换（{@link #setUnlocked}）：开屏时由服务端判定一次并随开屏数据下发，
 * 之后装备/卸下升级件时由 {@code CurioChangeEvent} 触发重判（本包功能区上的点击另在
 * {@code CuriosAccess} 里即点即判 —— 同格换件不触发该事件），经原版菜单数据槽同步到客户端。
 */
public final class SurvivalMenu extends CraftingMenu {

    public static final int RESULT_SLOT = 0;
    public static final int GRID_FIRST_SLOT = 1;
    public static final int GRID_SLOTS = 9;
    /** 未解锁时露出来的网格格数（2×2）。 */
    public static final int LOCKED_GRID_SLOTS = 4;

    /** {@code CraftingMenu} 的玩家主栏（容器 9–35）与快捷栏（容器 0–8）。 */
    public static final int INVENTORY_FIRST_SLOT = 10;
    public static final int HOTBAR_FIRST_SLOT = 37;
    /** 玩家物品栏槽段的结束（不含）：10–45。 */
    public static final int PLAYER_SLOTS_END = 46;

    public static final int ARMOR_FIRST_SLOT = PLAYER_SLOTS_END;
    public static final int ARMOR_SLOTS = 4;
    public static final int OFFHAND_SLOT = ARMOR_FIRST_SLOT + ARMOR_SLOTS;
    public static final int SLOT_COUNT = OFFHAND_SLOT + 1;

    private static final EquipmentSlot[] ARMOR_TYPES = {
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

    private final Player owner;
    private boolean unlocked;

    public SurvivalMenu(int containerId, Inventory inventory, boolean unlocked) {
        super(containerId, inventory, access(inventory));
        this.owner = inventory.player;
        this.unlocked = unlocked;
        for (int k = 0; k < ARMOR_SLOTS; k++) {
            addSlot(new ArmorSlot(inventory, owner, ARMOR_TYPES[k],
                    PlayerInventoryLayout.ARMOR_START + (ARMOR_SLOTS - 1 - k), 8, 8 + k * 18));
        }
        addSlot(new OffhandSlot(inventory, owner, PlayerInventoryLayout.OFFHAND_SLOT, 77, 62));
        // 服务端由 SimpleMenuProvider 直接构造，不经过 MenuType#create，附属板要在这里挂。
        // 客户端 MenuType#create 也会再调一次，AuxPanels 按菜单实例去重。
        AuxPanels.attachAll(this, inventory);
        // 解锁状态的活通道：服务端改字段 → broadcastChanges 经数据槽下发 → 客户端 set() 写回字段。
        addDataSlot(new DataSlot() {
            @Override
            public int get() {
                return SurvivalMenu.this.unlocked ? 1 : 0;
            }

            @Override
            public void set(int value) {
                SurvivalMenu.this.unlocked = value != 0;
            }
        });
    }

    /**
     * 结果计算与关屏倒出都经 {@code ContainerLevelAccess} 执行：客户端用 {@code NULL}
     * （{@code slotsChanged} / {@code removed} 都是空操作），服务端用玩家脚下的真实位置
     * （没有方块实体可失去，距离判定恒真，但 level 是真的 —— 配方查询与掉落才正常）。
     */
    private static ContainerLevelAccess access(Inventory inventory) {
        Player player = inventory.player;
        return player.level().isClientSide
                ? ContainerLevelAccess.NULL
                : ContainerLevelAccess.create(player.level(), player.blockPosition());
    }

    /** 服务端菜单实例的构造类型是 {@code CRAFTING}；开屏包要带本菜单自己的类型。 */
    @Override
    public MenuType<?> getType() {
        return SurvivalMenus.type();
    }

    /** 物品栏菜单没有可失去的方块，恒可用（与 {@code InventoryMenu} 一致）。 */
    @Override
    public boolean stillValid(Player player) {
        return true;
    }

    public boolean unlocked() {
        return unlocked;
    }

    /**
     * 动态切换 2×2 / 3×3（服务端权威）：装/卸升级件后由服务端重判并调用，改动经
     * 构造时登记的数据槽随 {@code broadcastChanges} 同步到客户端，屏下一帧就换版式。
     *
     * <p>锁回 2×2 前把藏起来的 5 格倒回物品栏（背包放不下就掉在脚下）：
     * 隐藏格必须为空（S1 的「锁回前必须为空」），否则那些物品再也拿不出来。
     */
    public void setUnlocked(boolean value) {
        if (this.unlocked == value) {
            return;
        }
        if (!value) {
            ejectHiddenGrid();
        }
        this.unlocked = value;
    }

    private void ejectHiddenGrid() {
        if (owner.level().isClientSide) {
            return;
        }
        for (int i = GRID_FIRST_SLOT + LOCKED_GRID_SLOTS; i < GRID_FIRST_SLOT + GRID_SLOTS; i++) {
            Slot slot = slots.get(i);
            ItemStack stack = slot.getItem();
            if (stack.isEmpty()) {
                continue;
            }
            slot.set(ItemStack.EMPTY);
            ItemReturns.give(owner, stack);
        }
    }

    /** 网格外的槽数（结果 + 网格）：未解锁时配方书只认前 5 个槽。 */
    @Override
    public int getSize() {
        return unlocked ? GRID_FIRST_SLOT + GRID_SLOTS : GRID_FIRST_SLOT + LOCKED_GRID_SLOTS;
    }

    @Override
    public int getGridWidth() {
        return unlocked ? 3 : 2;
    }

    @Override
    public int getGridHeight() {
        return unlocked ? 3 : 2;
    }

    /**
     * 未解锁时藏起来的 5 格拒绝任何点击。
     *
     * <p>它们被屏摆到屏幕外，正常操作碰不到；但配方书以外的路径（或被改过的客户端）仍可能
     * 指向这些下标，服务端在这里直接丢掉，保证隐藏格永远是空的（S1 的「锁回前必须为空」）。
     */
    @Override
    public void clicked(int slotId, int button, ClickType clickType, Player player) {
        if (!unlocked
                && slotId >= GRID_FIRST_SLOT + LOCKED_GRID_SLOTS
                && slotId < GRID_FIRST_SLOT + GRID_SLOTS) {
            return;
        }
        super.clicked(slotId, button, clickType, player);
    }

    /**
     * Shift 点击照原版物品栏的语义：结果 → 背包/快捷栏（并消耗材料）、网格 ↔ 背包、
     * 背包物品自动进空护甲 / 副手格、背包 ↔ 快捷栏。
     */
    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (index < 0 || index >= slots.size()) {
            return ItemStack.EMPTY;
        }
        Slot slot = slots.get(index);
        if (!slot.hasItem()) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = slot.getItem();
        ItemStack original = stack.copy();
        EquipmentSlot equip = player.getEquipmentSlotForItem(stack);
        int gridEnd = unlocked ? GRID_FIRST_SLOT + GRID_SLOTS : GRID_FIRST_SLOT + LOCKED_GRID_SLOTS;

        if (index == RESULT_SLOT) {
            stack.getItem().onCraftedBy(stack, player.level(), player);
            if (!moveItemStackTo(stack, INVENTORY_FIRST_SLOT, PLAYER_SLOTS_END, true)) {
                return ItemStack.EMPTY;
            }
            slot.onQuickCraft(stack, original);
        } else if (index >= GRID_FIRST_SLOT && index < gridEnd) {
            if (!moveItemStackTo(stack, INVENTORY_FIRST_SLOT, PLAYER_SLOTS_END, false)) {
                return ItemStack.EMPTY;
            }
        } else if (index >= ARMOR_FIRST_SLOT && index < SLOT_COUNT) {
            if (!moveItemStackTo(stack, INVENTORY_FIRST_SLOT, PLAYER_SLOTS_END, false)) {
                return ItemStack.EMPTY;
            }
        } else if (equip.getType() == EquipmentSlot.Type.HUMANOID_ARMOR
                && !slots.get(armorSlotFor(equip)).hasItem()) {
            int armor = armorSlotFor(equip);
            if (!moveItemStackTo(stack, armor, armor + 1, false)) {
                return ItemStack.EMPTY;
            }
        } else if (equip == EquipmentSlot.OFFHAND && !slots.get(OFFHAND_SLOT).hasItem()) {
            if (!moveItemStackTo(stack, OFFHAND_SLOT, OFFHAND_SLOT + 1, false)) {
                return ItemStack.EMPTY;
            }
        } else if (index >= INVENTORY_FIRST_SLOT && index < HOTBAR_FIRST_SLOT) {
            if (!moveItemStackTo(stack, HOTBAR_FIRST_SLOT, PLAYER_SLOTS_END, false)) {
                return ItemStack.EMPTY;
            }
        } else if (index >= HOTBAR_FIRST_SLOT && index < PLAYER_SLOTS_END) {
            if (!moveItemStackTo(stack, INVENTORY_FIRST_SLOT, HOTBAR_FIRST_SLOT, false)) {
                return ItemStack.EMPTY;
            }
        } else if (!moveItemStackTo(stack, INVENTORY_FIRST_SLOT, PLAYER_SLOTS_END, false)) {
            return ItemStack.EMPTY;
        }

        if (stack.isEmpty()) {
            slot.setByPlayer(ItemStack.EMPTY, original);
        } else {
            slot.setChanged();
        }
        if (stack.getCount() == original.getCount()) {
            return ItemStack.EMPTY;
        }
        slot.onTake(player, stack);
        if (index == RESULT_SLOT) {
            player.drop(stack, false);
        }
        return original;
    }

    /** 护甲格 46–49 对应头 / 胸 / 腿 / 脚（{@code EquipmentSlot#getIndex()} 头 = 3）。 */
    private static int armorSlotFor(EquipmentSlot equip) {
        return ARMOR_FIRST_SLOT + (ARMOR_SLOTS - 1 - equip.getIndex());
    }

    /** 原版 {@code ArmorSlot} 的行为：装/卸事件、绑定诅咒（{@code PREVENT_ARMOR_CHANGE}）不可脱。 */
    private static final class ArmorSlot extends Slot {

        private final Player owner;
        private final EquipmentSlot type;

        ArmorSlot(Container container, Player owner, EquipmentSlot type, int index, int x, int y) {
            super(container, index, x, y);
            this.owner = owner;
            this.type = type;
        }

        @Override
        public void setByPlayer(ItemStack stack, ItemStack oldStack) {
            owner.onEquipItem(type, oldStack, stack);
            super.setByPlayer(stack, oldStack);
        }

        @Override
        public int getMaxStackSize() {
            return 1;
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return owner.getEquipmentSlotForItem(stack) == type;
        }

        @Override
        public boolean mayPickup(Player player) {
            ItemStack stack = getItem();
            return !(!stack.isEmpty() && !player.isCreative()
                    && EnchantmentHelper.has(stack, EnchantmentEffectComponents.PREVENT_ARMOR_CHANGE))
                    && super.mayPickup(player);
        }

        @Override
        public Pair<ResourceLocation, ResourceLocation> getNoItemIcon() {
            return Pair.of(InventoryMenu.BLOCK_ATLAS, switch (type) {
                case HEAD -> InventoryMenu.EMPTY_ARMOR_SLOT_HELMET;
                case CHEST -> InventoryMenu.EMPTY_ARMOR_SLOT_CHESTPLATE;
                case LEGS -> InventoryMenu.EMPTY_ARMOR_SLOT_LEGGINGS;
                default -> InventoryMenu.EMPTY_ARMOR_SLOT_BOOTS;
            });
        }
    }

    /** 副手格：卸下 / 装上走原版 {@code onEquipItem}，空槽画盾牌图标。 */
    private static final class OffhandSlot extends Slot {

        private final Player owner;

        OffhandSlot(Container container, Player owner, int index, int x, int y) {
            super(container, index, x, y);
            this.owner = owner;
        }

        @Override
        public void setByPlayer(ItemStack stack, ItemStack oldStack) {
            owner.onEquipItem(EquipmentSlot.OFFHAND, oldStack, stack);
            super.setByPlayer(stack, oldStack);
        }

        @Override
        public Pair<ResourceLocation, ResourceLocation> getNoItemIcon() {
            return Pair.of(InventoryMenu.BLOCK_ATLAS, InventoryMenu.EMPTY_ARMOR_SLOT_SHIELD);
        }
    }
}