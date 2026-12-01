package example.contentpack.containeroverhaul.survival;

import com.catoxide.catoxidesbattlerebuild.core.inventory.ItemReturns;
import com.catoxide.catoxidesbattlerebuild.core.inventory.PlayerInventoryLayout;
import com.catoxide.catoxidesbattlerebuild.core.ui.AuxPanels;
import com.mojang.datafixers.util.Pair;
import net.minecraft.network.protocol.game.ClientboundContainerSetDataPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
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
 *
 * <p><b>2×2 的四格必须落在容器里连续的 2×2</b>（{@link #NARROW_CELLS}）：原版
 * {@code CraftingInput.ofPositioned} 按「占用格的外接矩形」裁剪，形制配方
 * （{@code ShapedRecipePattern.matches}）再按 {@code width/height} 精确匹配。容器顺序的前四格
 * 0–3 的外接矩形是 3×2（0/1/2 在第一行，3 在第二行第一列），任何 2×2 形制配方（例如工作台）
 * 都匹配不上，而无序配方不看网格形状，所以表现是「无序能合、工作台这种合不了」。未解锁时把
 * 菜单槽 1–4 重绑到容器格 0/1/3/4（左上角 2×2，行优先），裁剪才是 2×2；视觉位置不变。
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

    /**
     * 2×2 版式下网格槽（1–9）→ 容器格。前四格 = 3×3 容器左上角连续的 2×2，行优先 0,1,3,4 ——
     * 正好对上 2×2 网格的行优先顺序（{@code CraftingInput} 裁剪与配方书都按这个顺序看）；
     * 其余五格（右列 + 底行）在 2×2 里看不见，占 2,5,6,7,8（只需是 0–8 的双射，槽 5–9 会被藏起来）。
     */
    private static final int[] NARROW_CELLS = {0, 1, 3, 4, 2, 5, 6, 7, 8};

    /** 版式数据槽的下标：本菜单只有这一个数据槽（{@code CraftingMenu} 与附属板都不加），恒 0。 */
    private static final int LAYOUT_DATA_SLOT = 0;

    private final Player owner;
    private boolean unlocked;

    public SurvivalMenu(int containerId, Inventory inventory, boolean unlocked) {
        super(containerId, inventory, access(inventory));
        this.owner = inventory.player;
        this.unlocked = unlocked;
        // 网格槽换成可重绑的 GridSlot：2×2 的前四格要落到容器里连续的 2×2（见 NARROW_CELLS）。
        // super 已经按 3×3 顺序加好槽，这里原位替换 —— 不增删槽，lastSlots/remoteSlots 的索引不变。
        for (int i = 0; i < GRID_SLOTS; i++) {
            int menuSlot = GRID_FIRST_SLOT + i;
            Slot vanilla = slots.get(menuSlot);
            slots.set(menuSlot, new GridSlot(vanilla.container, menuSlot, vanilla.x, vanilla.y));
        }
        applyGridLayout(unlocked);
        // 解锁状态的活通道：服务端改字段 → broadcastChanges 经数据槽下发 → 客户端 set() 走同一个
        // setUnlocked（重绑网格 + 换版式）。只有这一个数据槽，监听下标恒 LAYOUT_DATA_SLOT。
        addDataSlot(new DataSlot() {
            @Override
            public int get() {
                return SurvivalMenu.this.unlocked ? 1 : 0;
            }

            @Override
            public void set(int value) {
                SurvivalMenu.this.setUnlocked(value != 0);
            }
        });
        for (int k = 0; k < ARMOR_SLOTS; k++) {
            addSlot(new ArmorSlot(inventory, owner, ARMOR_TYPES[k],
                    PlayerInventoryLayout.ARMOR_START + (ARMOR_SLOTS - 1 - k), 8, 8 + k * 18));
        }
        addSlot(new OffhandSlot(inventory, owner, PlayerInventoryLayout.OFFHAND_SLOT, 77, 62));
        // 服务端由 SimpleMenuProvider 直接构造，不经过 MenuType#create，附属板要在这里挂。
        // 客户端 MenuType#create 也会再调一次，AuxPanels 按菜单实例去重。
        AuxPanels.attachAll(this, inventory);
    }

    /** 2×2 版式下菜单槽（1–9）落在哪个容器格；启动自检用它验证四格是连续 2×2。 */
    public static int narrowCell(int menuSlot) {
        return menuSlot >= GRID_FIRST_SLOT && menuSlot < GRID_FIRST_SLOT + GRID_SLOTS
                ? NARROW_CELLS[menuSlot - GRID_FIRST_SLOT]
                : -1;
    }

    /** 把网格槽绑到当前版式的容器格：3×3 就是容器顺序，2×2 见 {@link #NARROW_CELLS}。 */
    private void applyGridLayout(boolean wide) {
        for (int i = 0; i < GRID_SLOTS; i++) {
            if (slots.get(GRID_FIRST_SLOT + i) instanceof GridSlot grid) {
                grid.bindCell(wide ? i : NARROW_CELLS[i]);
            }
        }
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
     * 动态切换 2×2 / 3×3（服务端权威）：装/卸升级件后由服务端重判并调用，改动经构造时登记的
     * 数据槽同步到客户端，屏下一帧就换版式。客户端收到数据槽时也走这个方法（重绑 + 换版式，
     * 倒物品与发数据槽两步在客户端自动空转）。
     *
     * <p>顺序不能换：先重绑网格槽（2×2 的可见四格必须落在容器连续的 2×2 上），再把 2×2
     * 藏起来的 5 格倒回物品栏（此时槽 5–9 正是那五格），最后把新状态提前发给客户端
     * （{@link #syncLayoutToClient}）。
     */
    public void setUnlocked(boolean value) {
        if (this.unlocked == value) {
            return;
        }
        this.unlocked = value;
        applyGridLayout(value);
        if (!value) {
            ejectHiddenGrid();
        }
        syncLayoutToClient(value);
    }

    /**
     * 把 2×2 藏起来的 5 格倒回物品栏（背包放不下就掉在脚下）。
     *
     * <p>必须在重绑之后调用：2×2 下槽 5–9 才对应容器格 2/5/6/7/8（3×3 时那五格是 4–8）。
     * 隐藏格必须为空（S1 的「锁回前必须为空」），否则那些物品再也拿不出来。
     */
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

    /**
     * 换版式时抢在 {@code broadcastChanges} 的槽位包之前把新状态发给客户端。
     *
     * <p>原版 {@code broadcastChanges} 先发槽位包、后发数据槽。而重绑之后「哪个槽里是什么」
     * 在服务端已经按新绑定解释；客户端若在旧绑定上收那批包，会写进错误的容器格 —— 本地副本
     * 错位，服务端之后也不会再发包纠正（它认为客户端已经一致）。提前发一次数据槽，客户端就
     * 先重绑、再用新绑定收那批包；两边容器格的内容本来相同，那批包只是显示对齐，不会多搬物品。
     */
    private void syncLayoutToClient(boolean value) {
        if (owner instanceof ServerPlayer player && player.connection != null) {
            player.connection.send(new ClientboundContainerSetDataPacket(
                    this.containerId, LAYOUT_DATA_SLOT, value ? 1 : 0));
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

    /**
     * 网格槽：容器格可随版式重绑（2×2 ⇄ 3×3）。
     *
     * <p>原版 {@code Slot} 的容器格是构造时定死的（读写都走私有 final 的那个下标），要换格位
     * 只能换槽对象或重写读写。这里选后者：槽对象从开屏到关屏不变，屏（{@code moveSlot}）、
     * 配方书、点击处理都按菜单下标找槽，不受影响。{@code index} 仍是菜单下标（原版
     * {@code addSlot} 的语义），容器格看 {@code getContainerSlot()}。
     */
    private static final class GridSlot extends Slot {

        private int cell;

        GridSlot(Container container, int menuSlot, int x, int y) {
            super(container, menuSlot - GRID_FIRST_SLOT, x, y);
            this.cell = menuSlot - GRID_FIRST_SLOT;
            this.index = menuSlot;
        }

        void bindCell(int cell) {
            this.cell = cell;
        }

        @Override
        public ItemStack getItem() {
            return this.container.getItem(this.cell);
        }

        @Override
        public void set(ItemStack stack) {
            this.container.setItem(this.cell, stack);
            this.setChanged();
        }

        @Override
        public ItemStack remove(int amount) {
            return this.container.removeItem(this.cell, amount);
        }

        @Override
        public int getContainerSlot() {
            return this.cell;
        }

        @Override
        public int getSlotIndex() {
            return this.cell;
        }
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