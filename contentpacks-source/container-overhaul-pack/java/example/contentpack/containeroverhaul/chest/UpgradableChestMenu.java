package example.contentpack.containeroverhaul.chest;

import com.catoxide.catoxidesbattlerebuild.core.ui.AuxPanels;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * 可升级箱子的菜单：当前档位的存储格 + 1 个“只吃下一档升级材料”的槽。
 *
 * <p>升级槽永远空着：材料放进去就被 {@link UpgradableChestBlockEntity#applyUpgrade} 消耗，
 * 然后服务端下一 tick 关掉旧菜单、按新档位重开（槽位数量必须跟着档位变，菜单不能就地改）。
 *
 * <p>客户端用 {@code SimpleContainer} 占位，尺寸由服务端写进额外数据的档位序号决定；
 * 槽位内容由原版菜单同步。服务端直接持方块实体。
 */
public class UpgradableChestMenu extends AbstractContainerMenu {

    private static final int IMAGE_WIDTH = 176;
    private static final int SLOT = 18;

    private final UpgradableChestBlockEntity chest;
    private final ChestTier tier;
    private final int storageSlots;
    private final int displaySlotIndex;
    private final int upgradeSlotIndex;
    private final int imageHeight;

    /** 服务端：真实方块实体。 */
    public UpgradableChestMenu(int containerId, Inventory playerInventory, UpgradableChestBlockEntity chest) {
        this(containerId, playerInventory, chest.tier(), chest);
        chest.startOpen(playerInventory.player);
    }

    /** 客户端：只认档位序号，存储容器用同尺寸的空 {@link SimpleContainer}。 */
    public UpgradableChestMenu(int containerId, Inventory playerInventory, int tierOrdinal) {
        this(containerId, playerInventory, ChestTier.byOrdinal(tierOrdinal), null);
    }

    private UpgradableChestMenu(int containerId, Inventory playerInventory, ChestTier tier,
                                UpgradableChestBlockEntity chest) {
        super(UpgradableChests.CHEST_MENU.get(), containerId);
        this.chest = chest;
        this.tier = tier;

        int rows = tier.rows();
        int cols = tier.cols();
        this.storageSlots = tier.capacity();
        var storage = chest != null ? chest : new SimpleContainer(storageSlots);

        int storageX = cols == 0 ? 0 : (IMAGE_WIDTH - cols * SLOT) / 2;
        int storageY = 18;
        for (int i = 0; i < storageSlots; i++) {
            int col = i % cols;
            int row = i / cols;
            this.addSlot(new Slot(storage, i, storageX + col * SLOT, storageY + row * SLOT));
        }

        int specialY = storageY + (rows > 0 ? rows * SLOT + 4 : 0);
        int specialX = (IMAGE_WIDTH - (SLOT * 2 + 4)) / 2;

        // 桶头展示槽：放什么显示什么，不消耗
        this.displaySlotIndex = this.slots.size();
        var displayContainer = chest != null ? chest.displayContainer() : new SimpleContainer(1);
        this.addSlot(new Slot(displayContainer, 0, specialX, specialY));

        // 升级槽：只吃下一档材料，放进即消耗
        this.upgradeSlotIndex = this.slots.size();
        this.addSlot(new Slot(new SimpleContainer(1), 0, specialX + SLOT + 4, specialY) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                return false;
            }

            @Override
            public boolean mayPickup(Player player) {
                return false;
            }
        });

        int playerY = specialY + SLOT + 14;
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                this.addSlot(new Slot(playerInventory, col + row * 9 + 9,
                        8 + col * SLOT, playerY + row * SLOT));
            }
        }
        for (int col = 0; col < 9; col++) {
            this.addSlot(new Slot(playerInventory, col, 8 + col * SLOT, playerY + 58));
        }
        this.imageHeight = playerY + 82 + 6;

        // 服务端菜单由 MenuProvider 直接构造（不走 MenuType.create 的 mixin），
        // 这里补挂可变物品栏（多出的背包行 + 升级槽）；客户端由 mixin 挂，attachAll 幂等。
        if (playerInventory.player instanceof ServerPlayer
                || playerInventory.player.level().isClientSide) {
            AuxPanels.attachAll(this, playerInventory);
        }
    }

    public UpgradableChestBlockEntity chest() {
        return chest;
    }

    public ChestTier tier() {
        return tier;
    }

    public int imageHeight() {
        return imageHeight;
    }

    /** 本菜单自己拥有的格数（存储 + 展示 + 升级）；之后的玩家格/浮板格由布局层画。 */
    public int ownedSlotCount() {
        return storageSlots + 2;
    }

    public Slot displaySlot() {
        return this.slots.get(displaySlotIndex);
    }

    public Slot upgradeSlot() {
        return this.slots.get(upgradeSlotIndex);
    }

    /**
     * 空槽虚影提示的接入口：槽 + 要画的 16×16 贴图（纯白像素，屏幕按 alpha 调淡）。
     * 以后加新槽（例如 Curios 区块的自定义槽）只要往 {@link #slotHints()} 里加一条。
     */
    public record SlotHint(Slot slot, ResourceLocation ghost) {
    }

    private static final ResourceLocation DISPLAY_GHOST =
            ResourceLocation.fromNamespaceAndPath("sagittarius", "gui/slot/display_ghost");
    private static final ResourceLocation UPGRADE_GHOST =
            ResourceLocation.fromNamespaceAndPath("sagittarius", "gui/slot/upgrade_ghost");

    /** 所有需要空槽虚影的槽（贴图由 texture-forge 的 GUI 流水线产出）。 */
    public List<SlotHint> slotHints() {
        return List.of(
                new SlotHint(displaySlot(), DISPLAY_GHOST),
                new SlotHint(upgradeSlot(), UPGRADE_GHOST));
    }

    @Override
    public boolean stillValid(Player player) {
        return chest == null || chest.stillValid(player);
    }

    @Override
    public void clicked(int slotId, int button, ClickType clickType, Player player) {
        if (slotId == upgradeSlotIndex) {
            if (chest != null && player instanceof ServerPlayer serverPlayer) {
                consumeUpgrade(serverPlayer, getCarried());
            }
            return;
        }
        super.clicked(slotId, button, clickType, player);
    }

    /** 升级材料：扣 1 个、升档、重开菜单；不是下一档材料时什么都不做。 */
    private void consumeUpgrade(ServerPlayer player, ItemStack carried) {
        if (carried.isEmpty() || !chest.canApply(carried)) {
            return;
        }
        if (!chest.applyUpgrade(carried)) {
            return;
        }
        carried.shrink(1);
        setCarried(carried);
        broadcastChanges();
        player.server.execute(() -> {
            if (player.containerMenu == this) {
                player.closeContainer();
            }
            if (!player.hasDisconnected()) {
                chest.openFor(player);
            }
        });
    }

    @Override
    public void removed(Player player) {
        if (chest != null) {
            chest.stopOpen(player);
        }
        super.removed(player);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = this.slots.get(index);
        if (!slot.hasItem()) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = slot.getItem();
        ItemStack copy = stack.copy();

        if (index == upgradeSlotIndex) {
            return ItemStack.EMPTY;
        }
        if (index < storageSlots || index == displaySlotIndex) {
            if (!this.moveItemStackTo(stack, storageSlots + 2, this.slots.size(), true)) {
                return ItemStack.EMPTY;
            }
        } else {
            if (!this.moveItemStackTo(stack, 0, storageSlots, false)) {
                return ItemStack.EMPTY;
            }
        }

        if (stack.isEmpty()) {
            slot.set(ItemStack.EMPTY);
        } else {
            slot.setChanged();
        }
        return copy;
    }
}
