package example.contentpack.containeroverhaul.chest;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.Containers;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.ContainerOpenersCounter;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 可升级箱子的方块实体：0 格起步 + 1 个“只吃升级材料、放进就消耗”的槽。
 *
 * <p>容量完全由 {@link ChestTier} 决定：初始 0 格，依次插 2×3 → 3×3 → 2×9 → 3×9 → 5×9
 * 的升级材料；材料被消耗，箱子只记住档位（{@code Tier}）。升级槽本身永远空着，
 * 放进去的有效材料会立刻被 {@link #applyUpgrade(ItemStack)} 吃掉。
 *
 * <p>开合走木桶的 {@code OPEN} 状态、{@code BARREL_OPEN}/{@code BARREL_CLOSE} 音效；
 * 朝向面由 {@code FACING} 决定，升级档位的材料由客户端 BER 渲染在那一面。
 */
public class UpgradableChestBlockEntity extends BlockEntity implements Container, MenuProvider {

    /** 最大容量（5×9）；存储数组固定这个大小，只暴露当前档位的格数。 */
    public static final int MAX_SLOTS = 45;

    private static final String TAG_TIER = "Tier";
    private static final String TAG_DISPLAY = "Display";

    private final NonNullList<ItemStack> items = NonNullList.withSize(MAX_SLOTS, ItemStack.EMPTY);
    private int tierOrdinal;

    /** 桶头展示的物品：独立于升级槽，放进什么就显示什么，不消耗。 */
    private ItemStack display = ItemStack.EMPTY;
    private final Container displayContainer = new DisplayContainer();

    private final ContainerOpenersCounter openersCounter = new ContainerOpenersCounter() {
        @Override
        protected void onOpen(Level level, BlockPos pos, BlockState state) {
            UpgradableChestBlockEntity.this.playSound(state, SoundEvents.BARREL_OPEN);
            UpgradableChestBlockEntity.this.updateOpenState(state, true);
        }

        @Override
        protected void onClose(Level level, BlockPos pos, BlockState state) {
            UpgradableChestBlockEntity.this.playSound(state, SoundEvents.BARREL_CLOSE);
            UpgradableChestBlockEntity.this.updateOpenState(state, false);
        }

        @Override
        protected void openerCountChanged(Level level, BlockPos pos, BlockState state,
                                          int previous, int current) {
        }

        @Override
        protected boolean isOwnContainer(Player player) {
            return player.containerMenu instanceof UpgradableChestMenu menu
                    && menu.chest() == UpgradableChestBlockEntity.this;
        }
    };

    public UpgradableChestBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    /**
     * 区块加载完成后补一次外观同步：老存档的 blockstate 没有 tier/display 属性，
     * 读档后按 BE 里的档位/展示槽补上（onLoad 时 level 已挂好，避免在 loadAdditional 里 setBlock）。
     */
    @Override
    public void onLoad() {
        super.onLoad();
        if (this.level != null && !this.level.isClientSide) {
            syncAppearance();
        }
    }

    // ============================================================
    // 容量 / 升级
    // ============================================================

    public ChestTier tier() {
        return ChestTier.byOrdinal(tierOrdinal);
    }

    /** 桶头展示槽的容器（菜单里的展示格用）。 */
    public Container displayContainer() {
        return displayContainer;
    }

    public ItemStack display() {
        return display;
    }

    /** 破坏方块时把展示物品单独掉出来（存储格由 Containers.dropContentsOnDestroy 负责）。 */
    public void dropDisplay() {
        if (this.level != null && !display.isEmpty()) {
            Containers.dropItemStack(this.level,
                    this.worldPosition.getX() + 0.5,
                    this.worldPosition.getY() + 0.5,
                    this.worldPosition.getZ() + 0.5,
                    display.copy());
            display = ItemStack.EMPTY;
            // 注意：这里不能 syncAppearance() —— 正在被拆除的方块 setBlock 会重建方块实体，
            // 让随后的 dropContentsOnDestroy 拿到一个空箱子（内容物全丢）。
            setChanged();
        }
    }

    /** 材料是不是“下一档”的升级材料。 */
    public boolean canApply(ItemStack stack) {
        ChestTier next = tier().next();
        return next != null && !stack.isEmpty() && stack.is(UpgradableChests.materialFor(next).getItem());
    }

    /**
     * 消耗一份材料、升一档。调用方负责只传 {@link #canApply(ItemStack)} 为真的栈。
     *
     * @return 是否升级成功
     */
    public boolean applyUpgrade(ItemStack stack) {
        if (!canApply(stack)) {
            return false;
        }
        tierOrdinal = tier().next().ordinal();
        syncAppearance();
        setChanged();
        syncToClient();
        return true;
    }

    /** 打开当前档位的菜单；服务端把档位序号写进菜单的额外数据。 */
    public void openFor(ServerPlayer player) {
        player.openMenu(this, buffer -> buffer.writeVarInt(tierOrdinal));
    }

    // ============================================================
    // Container
    // ============================================================

    @Override
    public int getContainerSize() {
        return tier().capacity();
    }

    @Override
    public boolean isEmpty() {
        for (int i = 0; i < getContainerSize(); i++) {
            if (!items.get(i).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    @Override
    public ItemStack getItem(int slot) {
        return slot >= 0 && slot < getContainerSize() ? items.get(slot) : ItemStack.EMPTY;
    }

    @Override
    public ItemStack removeItem(int slot, int amount) {
        if (slot < 0 || slot >= getContainerSize()) {
            return ItemStack.EMPTY;
        }
        ItemStack removed = ContainerHelper.removeItem(items, slot, amount);
        if (!removed.isEmpty()) {
            setChanged();
        }
        return removed;
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        return slot >= 0 && slot < getContainerSize()
                ? ContainerHelper.takeItem(items, slot)
                : ItemStack.EMPTY;
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        if (slot < 0 || slot >= getContainerSize()) {
            return;
        }
        items.set(slot, stack);
        if (stack.getCount() > getMaxStackSize()) {
            stack.setCount(getMaxStackSize());
        }
        setChanged();
    }

    @Override
    public boolean stillValid(Player player) {
        // 原版箱子同款 8 格；默认重载是 4 格，太近
        return Container.stillValidBlockEntity(this, player, 8.0F);
    }

    @Override
    public void clearContent() {
        items.clear();
        setChanged();
    }

    // ============================================================
    // MenuProvider
    // ============================================================

    @Override
    public Component getDisplayName() {
        return Component.translatable("container.sagittarius.chest");
    }

    @Override
    public AbstractContainerMenu createMenu(int containerId, Inventory playerInventory, Player player) {
        return new UpgradableChestMenu(containerId, playerInventory, this);
    }

    // ============================================================
    // 开合：木桶音效 + OPEN 状态（材质变化）
    // ============================================================

    @Override
    public void startOpen(Player player) {
        if (!this.remove && !player.isSpectator()) {
            this.openersCounter.incrementOpeners(player, this.getLevel(), this.getBlockPos(), this.getBlockState());
        }
    }

    @Override
    public void stopOpen(Player player) {
        if (!this.remove && !player.isSpectator()) {
            this.openersCounter.decrementOpeners(player, this.getLevel(), this.getBlockPos(), this.getBlockState());
        }
    }

    public void recheckOpen() {
        if (!this.remove) {
            this.openersCounter.recheckOpeners(this.getLevel(), this.getBlockPos(), this.getBlockState());
        }
    }

    private void updateOpenState(BlockState state, boolean open) {
        if (this.level != null) {
            this.level.setBlock(this.getBlockPos(), state.setValue(UpgradableChestBlock.OPEN, open), 3);
        }
    }

    private void playSound(BlockState state, SoundEvent sound) {
        if (this.level == null) {
            return;
        }
        Vec3i normal = state.getValue(UpgradableChestBlock.FACING).getNormal();
        double x = this.worldPosition.getX() + 0.5 + normal.getX() / 2.0;
        double y = this.worldPosition.getY() + 0.5 + normal.getY() / 2.0;
        double z = this.worldPosition.getZ() + 0.5 + normal.getZ() / 2.0;
        this.level.playSound(null, x, y, z, sound, SoundSource.BLOCKS,
                0.5F, this.level.random.nextFloat() * 0.1F + 0.9F);
    }

    // ============================================================
    // 客户端同步（升级材料显示在朝向面）
    // ============================================================

    private void syncToClient() {
        if (this.level != null && !this.level.isClientSide) {
            this.level.sendBlockUpdated(this.worldPosition, getBlockState(), getBlockState(), 3);
        }
    }

    /**
     * 把档位 / 展示槽状态写回 blockstate（{@code tier} / {@code display}），静态模型据此选贴图。
     * 用 UPDATE_CLIENTS：只同步客户端，不触发邻居更新，避免每次换贴图连锁更新。
     */
    private void syncAppearance() {
        if (this.level == null) {
            return;
        }
        BlockState current = this.getBlockState();
        BlockState next = current
                .setValue(UpgradableChestBlock.TIER, tier().ordinal())
                .setValue(UpgradableChestBlock.DISPLAY, !display.isEmpty());
        if (!next.equals(current)) {
            this.level.setBlock(this.worldPosition, next, Block.UPDATE_CLIENTS);
        }
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Override
    public net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket getUpdatePacket() {
        return net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket.create(this);
    }

    // ============================================================
    // 存档
    // ============================================================

    /** 展示槽的 1 格容器：写进 BE 的 {@link #display}，每次变化同步给客户端 BER。 */
    private final class DisplayContainer implements Container {

        @Override
        public int getContainerSize() {
            return 1;
        }

        @Override
        public boolean isEmpty() {
            return display.isEmpty();
        }

        @Override
        public ItemStack getItem(int slot) {
            return display;
        }

        @Override
        public ItemStack removeItem(int slot, int amount) {
            if (display.isEmpty()) {
                return ItemStack.EMPTY;
            }
            ItemStack result = display.split(amount);
            syncAppearance();
            setChanged();
            syncToClient();
            return result;
        }

        @Override
        public ItemStack removeItemNoUpdate(int slot) {
            ItemStack result = display;
            display = ItemStack.EMPTY;
            syncAppearance();
            setChanged();
            syncToClient();
            return result;
        }

        @Override
        public void setItem(int slot, ItemStack stack) {
            display = stack;
            if (stack.getCount() > getMaxStackSize()) {
                stack.setCount(getMaxStackSize());
            }
            syncAppearance();
            setChanged();
            syncToClient();
        }

        @Override
        public boolean stillValid(Player player) {
            return UpgradableChestBlockEntity.this.stillValid(player);
        }

        @Override
        public void clearContent() {
            display = ItemStack.EMPTY;
            syncAppearance();
            setChanged();
            syncToClient();
        }

        @Override
        public void setChanged() {
            UpgradableChestBlockEntity.this.setChanged();
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt(TAG_TIER, tierOrdinal);
        if (!display.isEmpty()) {
            tag.put(TAG_DISPLAY, display.save(registries));
        }
        ContainerHelper.saveAllItems(tag, items, registries);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        // 旧版（首版 27 格）没有 Tier 标签：按 3×9 迁移，别把已有物品藏进 0 格
        tierOrdinal = tag.contains(TAG_TIER)
                ? Math.max(0, Math.min(tag.getInt(TAG_TIER), ChestTier.values().length - 1))
                : ChestTier.THREE_BY_NINE.ordinal();
        display = ItemStack.parse(registries, tag.getCompound(TAG_DISPLAY)).orElse(ItemStack.EMPTY);
        ContainerHelper.loadAllItems(tag, items, registries);
    }
}
