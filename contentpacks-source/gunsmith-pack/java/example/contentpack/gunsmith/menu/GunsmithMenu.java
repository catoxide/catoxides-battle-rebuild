package example.contentpack.gunsmith.menu;

import com.catoxide.catoxidesbattlerebuild.core.inventory.ItemReturns;
import com.catoxide.catoxidesbattlerebuild.core.inventory.PlayerInventoryLayout;
import com.catoxide.catoxidesbattlerebuild.util.LogManager;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IAmmo;
import com.tacz.guns.api.item.IAttachment;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.api.item.builder.GunItemBuilder;
import com.tacz.guns.api.item.gun.FireMode;
import com.tacz.guns.init.ModItems;
import com.tacz.guns.resource.index.CommonGunIndex;
import com.tacz.guns.resource.modifier.AttachmentPropertyManager;
import com.tacz.guns.resource.pojo.data.gun.Bolt;
import example.contentpack.gunsmith.GunsmithMode;
import example.contentpack.gunsmith.data.GunsmithAssembly;
import example.contentpack.gunsmith.data.GunsmithData;
import example.contentpack.gunsmith.data.GunsmithTree;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * 图纸屏的菜单：玩家 45 格物品（背包 4 行 + 快捷栏，共五行）+ 一个「退弹 / 回收」槽
 * + 组装模式下的枪身/枪管/枪机三槽。
 *
 * <p>槽位坐标由屏逐帧写（科技树屏同款做法，见 {@code core.inventory.SlotPositions}），
 * 所以这里全部先摆在屏幕外，等屏把面板布局算好再落位 —— HUD 二期搬面板时槽位跟着走。
 *
 * <p>退弹槽是<b>弹药出口</b>，不是输入口：空槽左键点击 = 把枪里的子弹退成一叠弹药放进来，
 * 换部件/换口径时倒出来的弹药也落这里。部件与配件不进这个槽，直接回背包 —— 它叫退弹，
 * 不该变成杂物盘。枪膛弹按枪机口径决定退不退：枪厂表里 33 个枪机有 20 个跨口径，
 * 枪膛弹不能跟着残留。
 *
 * <p>三个部件槽是<b>组装输入</b>：三件齐全且组合表命中时，成品枪由这三件决定
 * （同平台同型号可能对应多把枪，由屏上选择）。组装出的枪会把这三件的物品 id 记进
 * {@code CustomData} 的 {@code gunsmith_parts}，后续拆解不用从枪 id 反推部件。
 */
public final class GunsmithMenu extends AbstractContainerMenu {

    private static final String TAG = "Gunsmith";

    public static final int PANEL_WIDTH = 420;
    public static final int PANEL_HEIGHT = 322;

    public static final int SLOT_CELL = 18;
    public static final int INV_COLS = 9;
    public static final int INV_ROWS = 5;
    public static final int INV_X = 129;
    public static final int INV_Y = 216;
    public static final int AMMO_X = 30;
    public static final int AMMO_Y = 220;

    /** 屏在算出布局前先藏起槽位，避免构造与首帧之间误点。 */
    public static final int HIDDEN_SLOT = -9999;

    public static final int AMMO_SLOT = 0;
    public static final int ITEM_FIRST = 1;
    public static final int ITEM_SLOTS = PlayerInventoryLayout.ITEM_SLOTS;
    public static final int SLOT_COUNT = ITEM_FIRST + ITEM_SLOTS;

    public static final int ASSEMBLY_FRAME = 0;
    public static final int ASSEMBLY_BARREL = 1;
    public static final int ASSEMBLY_BOLT = 2;
    public static final int ASSEMBLY_COUNT = 3;
    public static final int ASSEMBLY_FIRST = SLOT_COUNT;

    /** 改装目标枪的来源：{@link #GUN_IN_HAND} 主手，其余是玩家背包槽位。 */
    public static final int GUN_IN_HAND = -1;
    /** assemble() 没造出枪（校验失败或背包/脚下也没法落）。 */
    public static final int NO_GUN = -2;

    private final Inventory playerInventory;
    private final int mode;
    /** 改装目标所在的背包槽；-1 = 主手。组装后无缝进改装时指向刚放下的那把枪。 */
    private final int gunSlot;
    /** 服务端开屏时读到的可用物品格数；屏据此决定显示几行（与科技树屏同源）。 */
    private final int unlockedSlots;
    private final SimpleContainer ammoContainer = new SimpleContainer(1) {
        @Override
        public boolean canPlaceItem(int slot, ItemStack stack) {
            return false;
        }
    };
    private final SimpleContainer assemblyContainer = new SimpleContainer(ASSEMBLY_COUNT);
    private boolean ejecting;

    public GunsmithMenu(int containerId, Inventory playerInventory, int mode, int unlockedSlots,
                        int gunSlot) {
        super(GunsmithMenus.type(), containerId);
        this.playerInventory = playerInventory;
        this.mode = mode;
        this.gunSlot = gunSlot >= 0 && gunSlot < playerInventory.getContainerSize()
                ? gunSlot
                : GUN_IN_HAND;
        this.unlockedSlots = Math.max(0, Math.min(unlockedSlots, ITEM_SLOTS));

        addSlot(new AmmoSlot(ammoContainer, 0, HIDDEN_SLOT, HIDDEN_SLOT));
        for (int i = 0; i < ITEM_SLOTS; i++) {
            addSlot(new Slot(playerInventory, i, HIDDEN_SLOT, HIDDEN_SLOT));
        }
        addSlot(new AssemblySlot(assemblyContainer, ASSEMBLY_FRAME, Kind.FRAME));
        addSlot(new AssemblySlot(assemblyContainer, ASSEMBLY_BARREL, Kind.BARREL));
        addSlot(new AssemblySlot(assemblyContainer, ASSEMBLY_BOLT, Kind.BOLT));
    }

    public int mode() {
        return mode;
    }

    public boolean isAssemble() {
        return mode == GunsmithMode.ASSEMBLE.ordinal();
    }

    public int unlockedSlots() {
        return unlockedSlots;
    }

    /** 屏上摆出来的物品格数；锁住的格子连 Shift 都不该进得去。 */
    public int visibleItemSlots() {
        return Math.min(unlockedSlots, ITEM_SLOTS);
    }

    public int gunSlot() {
        return gunSlot;
    }

    /** 当前改装目标的枪栈：绑定背包槽时读槽，否则读主手。 */
    public ItemStack gunStack() {
        if (gunSlot >= 0) {
            return playerInventory.getItem(gunSlot);
        }
        Player player = playerInventory.player;
        return player == null ? ItemStack.EMPTY : player.getMainHandItem();
    }

    private void setGunStack(ItemStack stack) {
        if (gunSlot >= 0) {
            playerInventory.setItem(gunSlot, stack);
            playerInventory.setChanged();
        } else if (playerInventory.player != null) {
            playerInventory.player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        }
    }

    public ItemStack assemblyStack(int index) {
        return assemblyContainer.getItem(index);
    }

    /** 三件都放齐了（不管组合表里有没有命中）。 */
    public boolean assemblyFilled() {
        for (int i = 0; i < ASSEMBLY_COUNT; i++) {
            if (assemblyContainer.getItem(i).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    /** 当前三件对应的成品候选；已按运行时 TaCZ 枪索引过滤掉没装的枪。 */
    public List<ResourceLocation> assemblyCandidates() {
        return available(GunsmithData.assembly().candidates(
                itemId(assemblyContainer.getItem(ASSEMBLY_FRAME)),
                itemId(assemblyContainer.getItem(ASSEMBLY_BARREL)),
                itemId(assemblyContainer.getItem(ASSEMBLY_BOLT))));
    }

    public int assemblyFilledCount() {
        int filled = 0;
        for (int i = 0; i < ASSEMBLY_COUNT; i++) {
            if (!assemblyContainer.getItem(i).isEmpty()) {
                filled++;
            }
        }
        return filled;
    }

    /** 2 缺 1 时缺的那一件可以是什么（按组合表顺序去重）；其它件数返回空表。 */
    public List<ResourceLocation> assemblyMissingOptions() {
        ResourceLocation[] slots = assemblySlots();
        int missing = missingIndex(slots);
        if (missing < 0) {
            return List.of();
        }
        Set<ResourceLocation> options = new LinkedHashSet<>();
        for (GunsmithAssembly.Triplet triplet : GunsmithData.assembly().triplets()) {
            ResourceLocation[] parts = {triplet.frame(), triplet.barrel(), triplet.bolt()};
            if (matchesExcept(parts, slots, missing)) {
                options.add(parts[missing]);
            }
        }
        return List.copyOf(options);
    }

    /** 2 缺 1 时补上后能组成的枪（已按运行时可用过滤）；组不成返回空表。 */
    public List<ResourceLocation> assemblyCompletionGuns() {
        ResourceLocation[] slots = assemblySlots();
        int missing = missingIndex(slots);
        if (missing < 0) {
            return List.of();
        }
        Set<ResourceLocation> guns = new LinkedHashSet<>();
        for (GunsmithAssembly.Triplet triplet : GunsmithData.assembly().triplets()) {
            ResourceLocation[] parts = {triplet.frame(), triplet.barrel(), triplet.bolt()};
            if (matchesExcept(parts, slots, missing)) {
                guns.addAll(available(GunsmithData.assembly().guns(triplet)));
            }
        }
        return List.copyOf(guns);
    }

    private ResourceLocation[] assemblySlots() {
        return new ResourceLocation[]{
                itemId(assemblyContainer.getItem(ASSEMBLY_FRAME)),
                itemId(assemblyContainer.getItem(ASSEMBLY_BARREL)),
                itemId(assemblyContainer.getItem(ASSEMBLY_BOLT))};
    }

    /** 恰好缺一件时返回它的 kind；0/1/3 件时返回 -1（提示只在 2 缺 1 时给）。 */
    private static int missingIndex(ResourceLocation[] slots) {
        int missing = -1;
        int filled = 0;
        for (int i = 0; i < slots.length; i++) {
            if (slots[i] == null) {
                missing = i;
            } else {
                filled++;
            }
        }
        return filled == 2 ? missing : -1;
    }

    private static boolean matchesExcept(ResourceLocation[] parts, ResourceLocation[] slots, int except) {
        for (int i = 0; i < parts.length; i++) {
            if (i != except && !parts[i].equals(slots[i])) {
                return false;
            }
        }
        return true;
    }

    /** 物品是不是组合表登记过的部件；不是返回 -1，否则 0 枪身 / 1 枪管 / 2 枪机。 */
    public static int partKind(ItemStack stack) {
        return partKind(itemId(stack));
    }

    public static int partKind(ResourceLocation itemId) {
        if (isKind(ASSEMBLY_FRAME, itemId)) {
            return ASSEMBLY_FRAME;
        }
        if (isKind(ASSEMBLY_BARREL, itemId)) {
            return ASSEMBLY_BARREL;
        }
        if (isKind(ASSEMBLY_BOLT, itemId)) {
            return ASSEMBLY_BOLT;
        }
        return -1;
    }

    /**
     * 组装模式下把这件放进对应槽后还能组出的枪：空槽不约束，已放的槽必须匹配。
     * 背包里的部件据此高亮并显示「能不能组成」的提示。
     */
    public List<ResourceLocation> assemblyGunsWith(int kind, ResourceLocation itemId) {
        if (kind < 0 || kind >= ASSEMBLY_COUNT || itemId == null || !isKind(kind, itemId)) {
            return List.of();
        }
        ResourceLocation[] slots = assemblySlots();
        if (slots[kind] != null && !slots[kind].equals(itemId)) {
            return List.of();
        }
        Set<ResourceLocation> guns = new LinkedHashSet<>();
        for (GunsmithAssembly.Triplet triplet : GunsmithData.assembly().triplets()) {
            ResourceLocation[] parts = {triplet.frame(), triplet.barrel(), triplet.bolt()};
            boolean ok = true;
            for (int i = 0; i < ASSEMBLY_COUNT; i++) {
                ResourceLocation fixed = i == kind ? itemId : slots[i];
                if (fixed != null && !fixed.equals(parts[i])) {
                    ok = false;
                    break;
                }
            }
            if (ok) {
                guns.addAll(available(GunsmithData.assembly().guns(triplet)));
            }
        }
        return List.copyOf(guns);
    }

    /**
     * 服务端组装事务：再校验一次三元组与候选，然后消耗三件、按组合表生成枪。
     *
     * <p>枪的初始弹量为 0；部件来源写进 {@code gunsmith_parts}，拆解时直接读，
     * 不需要从枪 id 反推部件（部件才是身份，枪是结果）。
     *
     * @return 成品枪落在哪：{@link #GUN_IN_HAND} 主手，其余为背包槽位；{@link #NO_GUN} 表示没造出来
     */
    public int assemble(Player player, ResourceLocation gunId) {
        if (gunId == null || player.level().isClientSide || !isAssemble()) {
            return NO_GUN;
        }
        ItemStack frame = assemblyContainer.getItem(ASSEMBLY_FRAME);
        ItemStack barrel = assemblyContainer.getItem(ASSEMBLY_BARREL);
        ItemStack bolt = assemblyContainer.getItem(ASSEMBLY_BOLT);
        ResourceLocation frameId = itemId(frame);
        ResourceLocation barrelId = itemId(barrel);
        ResourceLocation boltId = itemId(bolt);
        if (frameId == null || barrelId == null || boltId == null) {
            return NO_GUN;
        }
        List<ResourceLocation> candidates = available(
                GunsmithData.assembly().candidates(frameId, barrelId, boltId));
        if (!candidates.contains(gunId)) {
            LogManager.serverWarn(TAG, "组装请求不在候选里: %s (%s + %s + %s)",
                    gunId, frameId, barrelId, boltId);
            return NO_GUN;
        }
        ItemStack gun = buildGun(player, gunId);
        if (gun.isEmpty()) {
            LogManager.serverWarn(TAG, "枪 %s 在当前环境不可用，组装取消", gunId);
            return NO_GUN;
        }
        writeProvenance(gun, new ResourceLocation[]{frameId, barrelId, boltId});

        frame.shrink(1);
        barrel.shrink(1);
        bolt.shrink(1);
        assemblyContainer.setChanged();
        int slot = handOff(player, gun);
        broadcastChanges();
        return slot;
    }

    /**
     * 成品落位：主手空就放主手（随后可无缝切到改装），否则找背包空格，再不行丢在脚下。
     * 返回落点供调用方重开界面时绑定，{@link #NO_GUN} 表示只能丢在地上。
     */
    private int handOff(Player player, ItemStack gun) {
        if (player.getMainHandItem().isEmpty()) {
            player.setItemInHand(InteractionHand.MAIN_HAND, gun);
            return GUN_IN_HAND;
        }
        int slot = playerInventory.getFreeSlot();
        if (slot >= 0) {
            playerInventory.setItem(slot, gun);
            playerInventory.setChanged();
            return slot;
        }
        ItemReturns.give(player, gun);
        return NO_GUN;
    }

    // ==================== 改装：主部件替换 / 配件装卸 ====================

    /**
     * 当前主手枪的三件部件：{@code gunsmith_parts} 优先（组装/换件时写入），
     * 没有来源标签的旧枪按部件树推断。缺数据返回 null（此时不允许换件）。
     */
    public ResourceLocation[] currentParts() {
        ItemStack gunStack = gunStack();
        IGun gun = IGun.getIGunOrNull(gunStack);
        if (gun == null) {
            return null;
        }
        ResourceLocation gunId = gun.getGunId(gunStack);
        if (gunId == null) {
            return null;
        }
        ResourceLocation[] tagged = partsFromTag(gunStack);
        if (tagged != null) {
            return tagged;
        }
        return GunsmithData.tree(gunId).map(GunsmithMenu::partsFromTree).orElse(null);
    }

    /** 枪身/枪管/枪机里换掉一件后的成品候选；类不对或组合表没命中返回空（两端都用它）。 */
    public List<ResourceLocation> swapCandidates(int kind, ResourceLocation itemId) {
        ResourceLocation[] parts = currentParts();
        if (parts == null || !isKind(kind, itemId)) {
            return List.of();
        }
        ResourceLocation[] next = parts.clone();
        next[kind] = itemId;
        return available(GunsmithData.assembly().candidates(next[0], next[1], next[2]));
    }

    public static boolean isPartOfKind(int kind, ItemStack stack) {
        return isKind(kind, itemId(stack));
    }

    /**
     * 服务端换件事务：部件决定枪 —— 用光标上的一件新部件替换指定件，重新查组合表，
     * 生成新枪并沿用可用弹药/配件；换下来的旧件退回回收槽（槽被占就进背包）。
     *
     * <p>口径变了就把旧枪的弹全部倒出来（含枪膛弹）；口径没变则保留弹量并压到新弹匣容量。
     * 新枪不支持的配件同样退回背包，不会随旧枪一起消失。
     */
    public void swapPart(Player player, int kind, ResourceLocation gunId) {
        if (gunId == null || player.level().isClientSide) {
            return;
        }
        ItemStack gunStack = gunStack();
        IGun gun = IGun.getIGunOrNull(gunStack);
        ResourceLocation[] parts = currentParts();
        ItemStack carried = getCarried();
        ResourceLocation newPart = itemId(carried);
        if (gun == null || parts == null || newPart == null || !isKind(kind, newPart)) {
            return;
        }
        ResourceLocation[] next = parts.clone();
        next[kind] = newPart;
        if (newPart.equals(parts[kind])) {
            return;
        }
        if (!available(GunsmithData.assembly().candidates(next[0], next[1], next[2])).contains(gunId)) {
            LogManager.serverWarn(TAG, "换件请求不在候选里: %s (%s)", gunId, newPart);
            return;
        }
        ItemStack newGun = buildGun(player, gunId, gun.getFireMode(gunStack));
        if (newGun.isEmpty()) {
            LogManager.serverWarn(TAG, "枪 %s 在当前环境不可用，换件取消", gunId);
            return;
        }
        IGun newAccess = IGun.getIGunOrNull(newGun);
        if (newAccess == null) {
            return;
        }

        HolderLookup.Provider registries = player.registryAccess();
        Optional<CommonGunIndex> oldIndex = TimelessAPI.getCommonGunIndex(gun.getGunId(gunStack));
        Optional<CommonGunIndex> newIndex = TimelessAPI.getCommonGunIndex(gunId);
        ResourceLocation oldAmmo = oldIndex.map(entry -> entry.getGunData().getAmmoId()).orElse(null);
        ResourceLocation newAmmo = newIndex.map(entry -> entry.getGunData().getAmmoId()).orElse(null);
        if (oldAmmo != null && oldAmmo.equals(newAmmo)) {
            int capacity = newIndex.map(entry -> entry.getGunData().getAmmoAmount()).orElse(-1);
            int current = Math.max(0, gun.getCurrentAmmoCount(gunStack));
            int keep = capacity > 0 ? Math.min(current, capacity) : current;
            newAccess.setCurrentAmmoCount(newGun, keep);
            newAccess.setBulletInBarrel(newGun, gun.hasBulletInBarrel(gunStack));
            if (current > keep) {
                for (ItemStack ammo : ammoStacks(newAmmo, current - keep)) {
                    giveBack(ammo, player);
                }
            }
        } else {
            for (ItemStack ammo : takeAmmo(gunStack)) {
                giveBack(ammo, player);
            }
        }

        for (AttachmentType type : AttachmentType.values()) {
            if (type == AttachmentType.NONE) {
                continue;
            }
            ItemStack attachment = gun.getAttachment(registries, gunStack, type);
            if (attachment.isEmpty()) {
                continue;
            }
            if (newAccess.allowAttachment(newGun, attachment)) {
                newAccess.installAttachment(registries, newGun, attachment);
            } else {
                giveBack(attachment, player);
            }
        }
        writeProvenance(newGun, next);

        ItemStack oldPart = itemStack(parts[kind]);
        if (!oldPart.isEmpty()) {
            giveBack(oldPart, player);
        }
        ItemStack remaining = carried.copy();
        remaining.shrink(1);
        setCarried(remaining.isEmpty() ? ItemStack.EMPTY : remaining);

        setGunStack(newGun);
        AttachmentPropertyManager.postChangeEvent(player, newGun);
        broadcastChanges();
    }

    /**
     * 服务端拆解：把目标枪拆回三件（{@code gunsmith_parts} 优先），弹药与配件先弹出，
     * 部件按「回收槽 → 背包 → 脚下」落回。返回 true 表示枪已拆掉，界面需要换回组装页。
     *
     * <p>三件必须先全部解析成功才开始拆：部件 id 失效（例如旧命名空间残留）时中止，
     * 不能出现「枪清掉了、部件没回来」的吞物品。
     */
    public boolean disassemble(Player player) {
        if (player.level().isClientSide || isAssemble()) {
            return false;
        }
        ItemStack gunStack = gunStack();
        IGun gun = IGun.getIGunOrNull(gunStack);
        ResourceLocation[] parts = currentParts();
        if (gun == null || parts == null) {
            return false;
        }
        List<ItemStack> partItems = new ArrayList<>(parts.length);
        for (ResourceLocation partId : parts) {
            ItemStack part = itemStack(partId);
            if (part.isEmpty()) {
                LogManager.serverWarn(TAG, "拆解中止：部件 %s 不存在，枪 %s 未拆",
                        partId, gun.getGunId(gunStack));
                return false;
            }
            partItems.add(part);
        }
        HolderLookup.Provider registries = player.registryAccess();
        for (AttachmentType type : AttachmentType.values()) {
            if (type == AttachmentType.NONE) {
                continue;
            }
            ItemStack attachment = gun.getAttachment(registries, gunStack, type);
            if (!attachment.isEmpty()) {
                gun.unloadAttachment(registries, gunStack, type);
                giveBack(attachment, player);
            }
        }
        for (ItemStack ammo : takeAmmo(gunStack)) {
            giveBack(ammo, player);
        }
        setGunStack(ItemStack.EMPTY);
        for (ItemStack part : partItems) {
            giveBack(part, player);
        }
        broadcastChanges();
        return true;
    }

    /** 服务端装配件：光标上的配件装进对应挂点，换下来的旧配件退回；扩容弹匣会倒空弹匣。 */
    public void installAttachment(Player player, AttachmentType type) {
        if (type == null || type == AttachmentType.NONE || player.level().isClientSide) {
            return;
        }
        ItemStack gunStack = gunStack();
        IGun gun = IGun.getIGunOrNull(gunStack);
        ItemStack carried = getCarried();
        IAttachment attachment = IAttachment.getIAttachmentOrNull(carried);
        if (gun == null || attachment == null || gun.hasAttachmentLock(gunStack)
                || attachment.getType(carried) != type || !gun.allowAttachment(gunStack, carried)) {
            return;
        }
        HolderLookup.Provider registries = player.registryAccess();
        ItemStack old = gun.getAttachment(registries, gunStack, type);
        gun.installAttachment(registries, gunStack, carried);
        AttachmentPropertyManager.postChangeEvent(player, gunStack);
        ItemStack remaining = carried.copy();
        remaining.shrink(1);
        setCarried(remaining.isEmpty() ? ItemStack.EMPTY : remaining);
        if (!old.isEmpty()) {
            giveBack(old, player);
        }
        dropAmmoOnMagChange(player, gunStack, type);
        broadcastChanges();
    }

    /** 服务端卸配件：配件本体退到回收槽/背包，扩容弹匣会倒空弹匣。 */
    public void unloadAttachment(Player player, AttachmentType type) {
        if (type == null || type == AttachmentType.NONE || player.level().isClientSide) {
            return;
        }
        ItemStack gunStack = gunStack();
        IGun gun = IGun.getIGunOrNull(gunStack);
        if (gun == null || gun.hasAttachmentLock(gunStack)) {
            return;
        }
        ItemStack old = gun.getAttachment(player.registryAccess(), gunStack, type);
        if (old.isEmpty()) {
            return;
        }
        gun.unloadAttachment(player.registryAccess(), gunStack, type);
        AttachmentPropertyManager.postChangeEvent(player, gunStack);
        giveBack(old, player);
        dropAmmoOnMagChange(player, gunStack, type);
        broadcastChanges();
    }

    /** 原版 TaCZ 换扩容弹匣会倒空弹匣；这里退到回收槽（含枪膛弹：枪机可能跨口径）。 */
    private void dropAmmoOnMagChange(Player player, ItemStack gunStack, AttachmentType type) {
        if (type != AttachmentType.EXTENDED_MAG) {
            return;
        }
        for (ItemStack ammo : takeAmmo(gunStack)) {
            giveBack(ammo, player);
        }
    }

    private static ResourceLocation[] partsFromTree(GunsmithTree tree) {
        ResourceLocation frame = treeItem(tree, "frame");
        ResourceLocation barrel = treeItem(tree, "barrel");
        ResourceLocation bolt = treeItem(tree, "bolt");
        if (frame == null || barrel == null || bolt == null) {
            return null;
        }
        return new ResourceLocation[]{frame, barrel, bolt};
    }

    private static ResourceLocation treeItem(GunsmithTree tree, String partId) {
        GunsmithTree.Part part = tree.parts().get(partId);
        return part == null ? null : ResourceLocation.tryParse(part.item());
    }

    private static ResourceLocation[] partsFromTag(ItemStack gunStack) {
        CustomData data = gunStack.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            return null;
        }
        CompoundTag tag = data.copyTag();
        if (!tag.contains("gunsmith_parts")) {
            return null;
        }
        CompoundTag parts = tag.getCompound("gunsmith_parts");
        ResourceLocation frame = ResourceLocation.tryParse(parts.getString("frame"));
        ResourceLocation barrel = ResourceLocation.tryParse(parts.getString("barrel"));
        ResourceLocation bolt = ResourceLocation.tryParse(parts.getString("bolt"));
        if (frame == null || barrel == null || bolt == null) {
            return null;
        }
        return new ResourceLocation[]{frame, barrel, bolt};
    }

    private static void writeProvenance(ItemStack gun, ResourceLocation[] parts) {
        CompoundTag tag = new CompoundTag();
        tag.putString("frame", parts[ASSEMBLY_FRAME].toString());
        tag.putString("barrel", parts[ASSEMBLY_BARREL].toString());
        tag.putString("bolt", parts[ASSEMBLY_BOLT].toString());
        CustomData.update(DataComponents.CUSTOM_DATA, gun, data -> data.put("gunsmith_parts", tag));
    }

    private static boolean isKind(int kind, ResourceLocation itemId) {
        GunsmithAssembly assembly = GunsmithData.assembly();
        return switch (kind) {
            case ASSEMBLY_FRAME -> assembly.isFrame(itemId);
            case ASSEMBLY_BARREL -> assembly.isBarrel(itemId);
            case ASSEMBLY_BOLT -> assembly.isBolt(itemId);
            default -> false;
        };
    }

    private static ItemStack itemStack(ResourceLocation itemId) {
        if (itemId == null) {
            return ItemStack.EMPTY;
        }
        return BuiltInRegistries.ITEM.getOptional(itemId).map(ItemStack::new).orElse(ItemStack.EMPTY);
    }

    @Override
    public void clicked(int slotId, int button, ClickType clickType, Player player) {
        boolean wasEmpty = ammoContainer.getItem(0).isEmpty();
        super.clicked(slotId, button, clickType, player);
        if (player.level().isClientSide || ejecting) {
            return;
        }
        // 空手左键空回收槽 = 退弹（槽里有东西时走正常拿取）
        if (slotId == AMMO_SLOT && button == 0 && clickType == ClickType.PICKUP
                && wasEmpty && getCarried().isEmpty()) {
            ejectAmmo(player);
        }
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (index < 0 || index >= slots.size()) {
            return ItemStack.EMPTY;
        }
        Slot slot = slots.get(index);
        if (!slot.hasItem()) {
            return ItemStack.EMPTY;
        }
        // 当前改装目标不能被 Shift 移走，否则图纸会突然失去目标枪
        if (gunSlot >= 0 && index == ITEM_FIRST + gunSlot) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = slot.getItem();
        ItemStack original = stack.copy();

        int hotbarEnd = ITEM_FIRST + PlayerInventoryLayout.HOTBAR_SLOTS;
        int visibleEnd = ITEM_FIRST + visibleItemSlots();

        boolean moved;
        if (index >= ASSEMBLY_FIRST || index == AMMO_SLOT) {
            moved = moveItemStackTo(stack, ITEM_FIRST, visibleEnd, false);
        } else if (isAssemble()
                && moveItemStackTo(stack, ASSEMBLY_FIRST, ASSEMBLY_FIRST + ASSEMBLY_COUNT, false)) {
            // 组装模式下优先把部件 Shift 进对应槽；不吃的走原本的背包内互倒
            moved = true;
        } else if (index < hotbarEnd) {
            // 快捷栏 → 背包行（锁住的行不接）
            moved = moveItemStackTo(stack, Math.min(hotbarEnd, visibleEnd), visibleEnd, false);
        } else {
            moved = moveItemStackTo(stack, ITEM_FIRST, Math.min(hotbarEnd, visibleEnd), false);
        }
        if (!moved) {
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
        return original;
    }

    @Override
    public void removed(Player player) {
        super.removed(player);
        if (player.level().isClientSide) {
            return;
        }
        ItemStack left = ammoContainer.getItem(0);
        if (!left.isEmpty()) {
            ammoContainer.setItem(0, ItemStack.EMPTY);
            ItemReturns.give(player, left);
        }
        for (int i = 0; i < ASSEMBLY_COUNT; i++) {
            ItemStack part = assemblyContainer.getItem(i);
            if (!part.isEmpty()) {
                assemblyContainer.setItem(i, ItemStack.EMPTY);
                ItemReturns.give(player, part);
            }
        }
    }

    @Override
    public boolean stillValid(Player player) {
        return player.isAlive();
    }

    /**
     * 把弹匣和枪膛里的子弹一起退成弹药物品放进回收槽。
     *
     * <p>枪厂表里 33 个枪机有 20 个跨多个口径（如 AK枪机T2 = 5.45/5.56/7.62、
     * HK枪机T2–T5 = .308/5.56），枪机不能锁定弹种，所以枪膛弹不能跟着枪机/枪身残留：
     * 退弹必须连 {@code hasBulletInBarrel} 那一发一起退掉并清标记。
     * 用背包弹药供弹的枪不持有弹量，直接不动；弹药 id 取枪索引，取不到就不猜。
     *
     * <p>回收槽只有一个：一次只退一叠，余量留在枪里，再点一次接着退。
     * 多出来的叠不往背包里塞 —— 屏上看不见，容易被当成丢子弹。
     */
    private void ejectAmmo(Player player) {
        List<ItemStack> ammo = takeAmmo(gunStack(), true);
        if (ammo.isEmpty()) {
            return;
        }
        ejecting = true;
        try {
            for (ItemStack stack : ammo) {
                giveBack(stack, player);
            }
            broadcastChanges();
        } finally {
            ejecting = false;
        }
    }

    /**
     * 把弹匣 + 枪膛的子弹倒成弹药物品并扣掉枪上弹量。
     * 背包弹药供弹的枪不持有弹量，返回空表。
     *
     * @param oneStack 只倒一叠（退弹槽只有一格）；false = 全部倒出，超过单叠上限拆成多叠
     */
    private static List<ItemStack> takeAmmo(ItemStack gunStack) {
        return takeAmmo(gunStack, false);
    }

    private static List<ItemStack> takeAmmo(ItemStack gunStack, boolean oneStack) {
        IGun gun = IGun.getIGunOrNull(gunStack);
        if (gun == null || gun.useInventoryAmmo(gunStack)) {
            return List.of();
        }
        int current = Math.max(0, gun.getCurrentAmmoCount(gunStack));
        ResourceLocation gunId = gun.getGunId(gunStack);
        Optional<CommonGunIndex> index = gunId == null
                ? Optional.empty()
                : TimelessAPI.getCommonGunIndex(gunId);
        boolean chamber = gun.hasBulletInBarrel(gunStack)
                && index.map(entry -> entry.getGunData().getBolt() != Bolt.OPEN_BOLT).orElse(true);
        int total = current + (chamber ? 1 : 0);
        if (total <= 0) {
            return List.of();
        }
        ResourceLocation ammoId = index.map(entry -> entry.getGunData().getAmmoId()).orElse(null);
        ItemStack template = ammoTemplate(ammoId);
        if (template.isEmpty()) {
            return List.of();
        }
        int taking = oneStack ? Math.min(total, template.getMaxStackSize()) : total;
        int fromMag = Math.min(current, taking);
        gun.setCurrentAmmoCount(gunStack, current - fromMag);
        if (taking > fromMag) {
            gun.setBulletInBarrel(gunStack, false);
        }
        return splitAmmo(template, taking);
    }

    private static List<ItemStack> ammoStacks(ResourceLocation ammoId, int total) {
        ItemStack template = ammoTemplate(ammoId);
        return template.isEmpty() ? List.of() : splitAmmo(template, total);
    }

    /** 通用弹药物品 + AmmoId（TaCZ 只有一个 tacz:ammo 物品，弹种全在数据上）。 */
    private static ItemStack ammoTemplate(ResourceLocation ammoId) {
        if (ammoId == null) {
            return ItemStack.EMPTY;
        }
        ItemStack template = new ItemStack(ModItems.AMMO.get());
        IAmmo ammo = IAmmo.getIAmmoOrNull(template);
        if (ammo == null) {
            return ItemStack.EMPTY;
        }
        ammo.setAmmoId(template, ammoId);
        return template;
    }

    private static List<ItemStack> splitAmmo(ItemStack template, int total) {
        if (total <= 0) {
            return List.of();
        }
        int max = Math.max(1, template.getMaxStackSize());
        List<ItemStack> stacks = new ArrayList<>();
        for (int left = total; left > 0; left -= max) {
            ItemStack stack = template.copy();
            stack.setCount(Math.min(left, max));
            stacks.add(stack);
        }
        return stacks;
    }

    /**
     * 退回产物：只有<b>弹药</b>会落进退弹槽（这个槽的语义就是「退出来的子弹」），
     * 部件、配件一律直接回背包（背包满时由原版丢在脚下），不会占退弹槽。
     */
    private void giveBack(ItemStack stack, Player player) {
        if (stack.isEmpty()) {
            return;
        }
        if (ammoContainer.getItem(0).isEmpty() && IAmmo.getIAmmoOrNull(stack) != null) {
            ammoContainer.setItem(0, stack);
            ammoContainer.setChanged();
        } else {
            ItemReturns.give(player, stack);
        }
    }

    /** 组合表候选 → 当前环境真装了的枪（没装的枪建不出来，也不该出现在选择里）。 */
    private static List<ResourceLocation> available(List<ResourceLocation> candidates) {
        if (candidates.isEmpty()) {
            return List.of();
        }
        return candidates.stream()
                .filter(id -> TimelessAPI.getCommonGunIndex(id).isPresent())
                .toList();
    }

    /**
     * 按 TaCZ 枪匠台同款建枪：空弹匣、无枪膛弹、射击模式优先沿用原枪（不合法再取索引第一项）。
     * 不设射击模式时 builder 默认 {@code UNKNOWN}，枪会开不了火。
     */
    private static ItemStack buildGun(Player player, ResourceLocation gunId) {
        return buildGun(player, gunId, null);
    }

    private static ItemStack buildGun(Player player, ResourceLocation gunId, FireMode preferred) {
        List<FireMode> modes = TimelessAPI.getCommonGunIndex(gunId)
                .map(entry -> entry.getGunData().getFireModeSet())
                .orElse(List.of());
        if (modes.isEmpty()) {
            return ItemStack.EMPTY;
        }
        FireMode mode = preferred != null && modes.contains(preferred) ? preferred : modes.get(0);
        return GunItemBuilder.create()
                .setId(gunId)
                .setAmmoCount(0)
                .setAmmoInBarrel(false)
                .setFireMode(mode)
                .build(player.level().registryAccess());
    }

    public static ResourceLocation itemId(ItemStack stack) {
        return stack.isEmpty() ? null : BuiltInRegistries.ITEM.getKey(stack.getItem());
    }

    private enum Kind {
        FRAME,
        BARREL,
        BOLT
    }

    /** 回收槽只出不进。 */
    private static final class AmmoSlot extends Slot {

        private AmmoSlot(net.minecraft.world.Container container, int index, int x, int y) {
            super(container, index, x, y);
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return false;
        }
    }

    /** 组装槽：只收组合表里登记过的同类部件，且只在组装模式下可动。 */
    private final class AssemblySlot extends Slot {

        private final Kind kind;

        private AssemblySlot(net.minecraft.world.Container container, int index, Kind kind) {
            super(container, index, HIDDEN_SLOT, HIDDEN_SLOT);
            this.kind = kind;
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            if (!isAssemble()) {
                return false;
            }
            ResourceLocation id = itemId(stack);
            GunsmithAssembly assembly = GunsmithData.assembly();
            return switch (kind) {
                case FRAME -> assembly.isFrame(id);
                case BARREL -> assembly.isBarrel(id);
                case BOLT -> assembly.isBolt(id);
            };
        }

        @Override
        public boolean mayPickup(Player player) {
            return isAssemble();
        }
    }
}