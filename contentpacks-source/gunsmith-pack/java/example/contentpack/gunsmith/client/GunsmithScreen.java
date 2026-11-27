package example.contentpack.gunsmith.client;

import com.catoxide.catoxidesbattlerebuild.core.inventory.SlotPositions;
import com.catoxide.catoxidesbattlerebuild.core.ui.ScreenPanels;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IAmmo;
import com.tacz.guns.api.item.IAttachment;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.api.item.builder.GunItemBuilder;
import com.tacz.guns.init.ModItems;
import com.tacz.guns.resource.index.CommonGunIndex;
import com.tacz.guns.resource.pojo.data.gun.Bolt;
import example.contentpack.gunsmith.GunsmithMode;
import example.contentpack.gunsmith.data.GunsmithData;
import example.contentpack.gunsmith.data.GunsmithLayout;
import example.contentpack.gunsmith.data.GunsmithTree;
import example.contentpack.gunsmith.menu.GunsmithMenu;
import example.contentpack.gunsmith.network.GunsmithAssemblePayload;
import example.contentpack.gunsmith.network.GunsmithAttachmentPayload;
import example.contentpack.gunsmith.network.GunsmithDisassemblePayload;
import example.contentpack.gunsmith.network.GunsmithSwapPartPayload;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * 图纸屏：容器屏形态（Menu = {@link GunsmithMenu}），所以背包槽能直接拖拽，
 * 面板也能被 HUD 二期的布局层搬动（登记见 {@link #registerPanel()}）。
 *
 * <p>挂点与已装配件<b>不进网络包</b>：两端都从主手枪栈现读 {@code IGun#getAttachment}，
 * 配件的 DataComponents 原样保留 —— 图标不会再退化成紫黑块，改装后下一帧就更新。
 *
 * <p>蓝图底图是可选的：布局 JSON 的 {@code background} 字段优先；
 * 没写时按约定找 {@code gunsmith_pack:textures/gui/blueprint/<命名空间>/<路径>.png}，
 * 再退到 {@code .../blueprint/paper.png}；都没有就画程序化纸面。
 */
public final class GunsmithScreen extends AbstractContainerScreen<GunsmithMenu> {

    private static final String MOD_ID = "gunsmith_pack";
    private static final ResourceLocation PANEL_ID =
            ResourceLocation.fromNamespaceAndPath(MOD_ID, "gunsmith");

    private static final int PAPER = 0xFF0A1A2A;
    private static final int GRID = 0x3322B8C8;
    private static final int OUTLINE = 0xFF22B8C8;
    private static final int PART_EDGE = 0xFF1E4A66;
    private static final int ACCENT = 0xFF7FE7F0;
    private static final int TEXT = 0xFFE8F7FB;
    private static final int MUTED = 0xFF8FB6C4;

    static final int BLUEPRINT_X = 8;
    static final int BLUEPRINT_Y = 28;
    static final int BLUEPRINT_W = GunsmithMenu.PANEL_WIDTH - 16;
    static final int BLUEPRINT_H = 170;

    /**
     * 组装模式没有具体枪的布局 JSON，三个投放区沿用改装图纸的通用几何：
     * 枪管在左、枪机居中、枪身在右（贴图朝向一致）。槽位摆在区域中心。
     */
    private static final int ASM_BARREL_X = 24;
    private static final int ASM_BARREL_Y = 62;
    private static final int ASM_BARREL_W = 112;
    private static final int ASM_BARREL_H = 24;
    private static final int ASM_BOLT_X = 150;
    private static final int ASM_BOLT_Y = 56;
    private static final int ASM_BOLT_W = 112;
    private static final int ASM_BOLT_H = 72;
    private static final int ASM_FRAME_X = 278;
    private static final int ASM_FRAME_Y = 54;
    private static final int ASM_FRAME_W = 112;
    private static final int ASM_FRAME_H = 56;

    private static final int WARN = 0xFFE06C6C;
    /** 该枪不支持的挂点：低饱和灰，能看见但明显不可用。 */
    private static final int DISABLED = 0xFF556E7A;

    private final long openedAt;
    private final Map<String, ItemStack> partStacks = new HashMap<>();
    private final Map<String, ItemStack> attachmentStacks = new HashMap<>();
    private final Map<String, ScreenRect> partRects = new HashMap<>();
    private final Map<String, ScreenRect> socketRects = new HashMap<>();
    private final Map<ResourceLocation, ItemStack> gunPreviews = new HashMap<>();
    private final Map<ResourceLocation, ItemStack> ammoIcons = new HashMap<>();
    private final List<CandidateChip> candidateChips = new ArrayList<>();
    private final List<CandidateChip> swapChips = new ArrayList<>();
    private final Map<Integer, ScreenRect> assemblyZoneRects = new HashMap<>();

    private List<String> allowedTypes = List.of();
    private int inventoryRows = GunsmithMenu.INV_ROWS;
    private GunsmithTree tree;
    private GunsmithLayout layout;
    private ResourceLocation loadedGunId;
    private ResourceLocation background;
    private ResourceLocation selectedCandidate;
    private ScreenRect assembleButton;
    private ScreenRect disassembleButton;
    /** 每帧读一次的目标枪三件（背包高亮与提示共用，避免每格重复解析来源标签）。 */
    private ResourceLocation[] frameParts;
    private IGun gunAccess;
    private ItemStack gunStackRef = ItemStack.EMPTY;
    /** 换件歧义时待选的成品（光标上的部件仍是 pendingSwapItem）。 */
    private List<ResourceLocation> pendingSwapCandidates = List.of();
    private int pendingSwapKind = -1;
    private ResourceLocation pendingSwapItem;
    private String hoverText;

    public GunsmithScreen(GunsmithMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        this.imageWidth = GunsmithMenu.PANEL_WIDTH;
        this.imageHeight = GunsmithMenu.PANEL_HEIGHT;
        this.openedAt = System.currentTimeMillis();
    }

    /** HUD 二期：把本屏登记成可搬动的容器面板（F8 布局 + 面板偏移）。 */
    public static void registerPanel() {
        ScreenPanels.register(GunsmithScreen.class, PANEL_ID);
    }

    @Override
    protected void init() {
        // 行数跟着服务端下发的解锁格数走（科技树屏同源）；面板高度随之伸缩，
        // 必须在 super.init() 之前定好，居中才按真实高度算。
        inventoryRows = rowsFor(menu.visibleItemSlots());
        int contentBottom = Math.max(
                GunsmithMenu.INV_Y + inventoryRows * GunsmithMenu.SLOT_CELL,
                GunsmithMenu.AMMO_Y + 26);
        this.imageHeight = contentBottom + 16;
        super.init();
        partStacks.clear();
        gunPreviews.clear();
        ammoIcons.clear();
        selectedCandidate = null;
        clearPendingSwap();
        loadedGunId = null;
        refreshBlueprint();
        positionSlots();
    }

    /**
     * 换件后主手枪 id 会变：重读部件树/布局。新枪没有图纸数据时保留上一套几何，
     * 只把部件物品换成来源标签里的真实三件 —— 换件后画布不会突然消失。
     */
    private void refreshBlueprint() {
        ResourceLocation gunId = currentGunId();
        if (Objects.equals(gunId, loadedGunId)) {
            return;
        }
        loadedGunId = gunId;
        GunsmithTree nextTree = gunId == null ? null : GunsmithData.tree(gunId).orElse(null);
        GunsmithLayout nextLayout = gunId == null ? null : GunsmithData.layout(gunId).orElse(null);
        if (nextTree != null) {
            tree = nextTree;
        }
        if (nextLayout != null) {
            layout = nextLayout;
        }
        partStacks.clear();
        ResourceLocation[] parts = menu.currentParts();
        if (parts != null) {
            partStacks.put("frame", resolveItem(parts[GunsmithMenu.ASSEMBLY_FRAME].toString()));
            partStacks.put("barrel", resolveItem(parts[GunsmithMenu.ASSEMBLY_BARREL].toString()));
            partStacks.put("bolt", resolveItem(parts[GunsmithMenu.ASSEMBLY_BOLT].toString()));
        } else if (tree != null) {
            tree.parts().forEach((partId, part) -> partStacks.put(partId, resolveItem(part.item())));
        }
        background = resolveBackground(gunId);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        partRects.clear();
        socketRects.clear();
        candidateChips.clear();
        swapChips.clear();
        assemblyZoneRects.clear();
        assembleButton = null;
        disassembleButton = null;
        hoverText = null;
        if (!pendingSwapCandidates.isEmpty()
                && !pendingSwapItem.equals(GunsmithMenu.itemId(menu.getCarried()))) {
            clearPendingSwap();
        }
        refreshAttachments();
        refreshBlueprint();
        frameParts = menu.currentParts();
        positionSlots();

        super.render(graphics, mouseX, mouseY, partialTick);

        // 1.21.1 的容器屏不再自动画槽位悬浮提示，要屏自己调；悬停自定义区域时才用单行提示
        if (hoveredSlot != null && hoveredSlot.hasItem()) {
            renderTooltip(graphics, mouseX, mouseY);
        } else if (hoverText != null) {
            drawHover(graphics, mouseX, mouseY, hoverText);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int x = (int) mouseX;
        int y = (int) mouseY;
        if (menu.mode() == GunsmithMode.MODIFY.ordinal() && handleModifyClick(x, y, button)) {
            return true;
        }
        if (button == 0 && menu.isAssemble()) {
            for (CandidateChip chip : candidateChips) {
                if (chip.rect().contains(x, y)) {
                    selectedCandidate = chip.gunId();
                    return true;
                }
            }
            if (assembleButton != null && selectedCandidate != null
                    && assembleButton.contains(x, y)) {
                PacketDistributor.sendToServer(new GunsmithAssemblePayload(selectedCandidate));
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    /**
     * 改装模式的点击：挂点装卸配件、部件区拖入替换。
     * 返回 true 表示这次点击已被消化（尤其是带着物品时，别让原版把物品丢在地上）。
     */
    private boolean handleModifyClick(int x, int y, int button) {
        if (button == 1) {
            if (!pendingSwapCandidates.isEmpty()) {
                clearPendingSwap();
                return true;
            }
            return false;
        }
        if (button != 0) {
            return false;
        }
        if (disassembleButton != null && disassembleButton.contains(x, y)) {
            PacketDistributor.sendToServer(GunsmithDisassemblePayload.INSTANCE);
            return true;
        }
        for (CandidateChip chip : swapChips) {
            if (chip.rect().contains(x, y)) {
                PacketDistributor.sendToServer(new GunsmithSwapPartPayload(pendingSwapKind, chip.gunId()));
                clearPendingSwap();
                return true;
            }
        }
        ItemStack carried = menu.getCarried();
        for (Map.Entry<String, ScreenRect> entry : socketRects.entrySet()) {
            if (!entry.getValue().contains(x, y)) {
                continue;
            }
            AttachmentType type;
            try {
                type = AttachmentType.valueOf(entry.getKey());
            } catch (IllegalArgumentException e) {
                return false;
            }
            // 禁用槽（该枪没有这个挂点）只吞掉点击，不能装卸
            if (!allowedTypes.contains(type.name())) {
                return true;
            }
            if (carried.isEmpty()) {
                if (gunAccess != null && minecraft != null && minecraft.level != null
                        && !gunAccess.getAttachment(
                        minecraft.level.registryAccess(), gunStackRef, type).isEmpty()) {
                    PacketDistributor.sendToServer(
                            new GunsmithAttachmentPayload(GunsmithAttachmentPayload.UNLOAD, type.name()));
                }
            } else {
                IAttachment attachment = IAttachment.getIAttachmentOrNull(carried);
                if (attachment != null && attachment.getType(carried) == type
                        && gunAccess != null && gunAccess.allowAttachment(gunStackRef, carried)) {
                    PacketDistributor.sendToServer(
                            new GunsmithAttachmentPayload(GunsmithAttachmentPayload.INSTALL, type.name()));
                }
            }
            return true;
        }
        for (Map.Entry<String, ScreenRect> entry : partRects.entrySet()) {
            if (!entry.getValue().contains(x, y)) {
                continue;
            }
            int kind = kindOf(entry.getKey());
            if (kind < 0 || carried.isEmpty() || !GunsmithMenu.isPartOfKind(kind, carried)) {
                return true;
            }
            ResourceLocation[] current = menu.currentParts();
            ResourceLocation itemId = GunsmithMenu.itemId(carried);
            if (current == null || itemId == null || itemId.equals(current[kind])) {
                return true;
            }
            List<ResourceLocation> candidates = menu.swapCandidates(kind, itemId);
            if (candidates.isEmpty()) {
                return true;
            }
            if (candidates.size() == 1) {
                PacketDistributor.sendToServer(new GunsmithSwapPartPayload(kind, candidates.get(0)));
            } else {
                pendingSwapCandidates = candidates;
                pendingSwapKind = kind;
                pendingSwapItem = GunsmithMenu.itemId(carried);
            }
            return true;
        }
        return false;
    }

    private void clearPendingSwap() {
        pendingSwapCandidates = List.of();
        pendingSwapKind = -1;
        pendingSwapItem = null;
    }

    private static int kindOf(String partId) {
        return switch (partId) {
            case "frame" -> GunsmithMenu.ASSEMBLY_FRAME;
            case "barrel" -> GunsmithMenu.ASSEMBLY_BARREL;
            case "bolt" -> GunsmithMenu.ASSEMBLY_BOLT;
            default -> -1;
        };
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        paintPaper(graphics);

        if (menu.mode() == GunsmithMode.ASSEMBLE.ordinal()) {
            drawAssemblyCanvas(graphics, mouseX, mouseY);
        } else if (tree != null && layout != null) {
            drawBlueprint(graphics, mouseX, mouseY);
            drawSwapChips(graphics, mouseX, mouseY);
        } else if (frameParts != null) {
            // 没有图纸数据的枪（组装出来的大多数）：用三区通用画布，主部件仍可换
            drawGenericCanvas(graphics, mouseX, mouseY);
            drawSwapChips(graphics, mouseX, mouseY);
        } else {
            drawModifyFallback(graphics);
        }

        if (menu.mode() == GunsmithMode.MODIFY.ordinal() && frameParts != null) {
            drawDisassembleButton(graphics, mouseX, mouseY);
        }

        drawSlotCells(graphics);
        drawAmmoInfo(graphics);
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.drawString(font, title, 16, 10, TEXT, false);
        Component mode = Component.translatable(menu.mode() == GunsmithMode.MODIFY.ordinal()
                ? "gunsmith_pack.ui.mode.modify"
                : "gunsmith_pack.ui.mode.assemble");
        graphics.drawString(font, mode, 24 + font.width(title), 10, ACCENT, false);

        int ejectX = GunsmithMenu.AMMO_X + GunsmithElements.EJECT.offsetX();
        int ejectY = GunsmithMenu.AMMO_Y + GunsmithElements.EJECT.offsetY();
        graphics.drawString(font, Component.translatable("gunsmith_pack.ui.ammo"),
                ejectX, ejectY - 14, MUTED, false);
        graphics.drawString(font, Component.translatable("gunsmith_pack.ui.inventory"),
                GunsmithMenu.INV_X + GunsmithElements.INVENTORY.offsetX(),
                GunsmithMenu.INV_Y + GunsmithElements.INVENTORY.offsetY() - 10, MUTED, false);
        String partHint = partHintLine();
        if (partHint != null) {
            graphics.drawString(font, Component.literal(partHint), 16, imageHeight - 12, ACCENT, false);
        } else {
            graphics.drawString(font, Component.translatable(menu.isAssemble()
                            ? "gunsmith_pack.ui.hint.assemble"
                            : "gunsmith_pack.ui.hint"),
                    16, imageHeight - 12, MUTED, false);
        }
    }

    /** 悬停背包里的枪械部件时，底栏改显示「这件放进去/拖上去能不能组成枪」的专门提示。 */
    private String partHintLine() {
        Slot slot = hoveredSlot;
        if (slot == null || slot.index < GunsmithMenu.ITEM_FIRST
                || slot.index >= GunsmithMenu.ITEM_FIRST + GunsmithMenu.ITEM_SLOTS) {
            return null;
        }
        ItemStack stack = slot.getItem();
        int kind = GunsmithMenu.partKind(stack);
        if (kind < 0) {
            return attachmentHintLine(stack);
        }
        ResourceLocation itemId = GunsmithMenu.itemId(stack);
        String name = stack.getHoverName().getString();
        if (menu.isAssemble()) {
            ItemStack placed = menu.assemblyStack(kind);
            if (!placed.isEmpty()) {
                return name + " · " + Component.translatable(
                        itemId.equals(GunsmithMenu.itemId(placed))
                                ? "gunsmith_pack.ui.part.placed"
                                : "gunsmith_pack.ui.part.occupied").getString();
            }
            List<ResourceLocation> guns = menu.assemblyGunsWith(kind, itemId);
            return name + " · " + (guns.isEmpty()
                    ? Component.translatable("gunsmith_pack.ui.part.no_combo").getString()
                    : Component.translatable("gunsmith_pack.ui.part.combo", guns.size()).getString());
        }
        if (frameParts == null) {
            return name + " · " + Component.translatable("gunsmith_pack.ui.part.no_source").getString();
        }
        if (itemId.equals(frameParts[kind])) {
            return name + " · " + Component.translatable("gunsmith_pack.ui.part.installed").getString();
        }
        List<ResourceLocation> candidates = menu.swapCandidates(kind, itemId);
        return name + " · " + (candidates.isEmpty()
                ? Component.translatable("gunsmith_pack.ui.part.swap_none").getString()
                : Component.translatable("gunsmith_pack.ui.part.swap_ok", candidates.size()).getString());
    }

    /** 悬停背包配件时的提示：这枪有没有对应挂点、装不装得上。 */
    private String attachmentHintLine(ItemStack stack) {
        AttachmentType type = attachmentType(stack);
        if (type == null || gunAccess == null) {
            return null;
        }
        String name = stack.getHoverName().getString();
        if (menu.isAssemble()) {
            return name + " · " + Component.translatable("gunsmith_pack.ui.attach.no_gun").getString();
        }
        String label = Component.translatable("gunsmith_pack.attachment." + type.name()).getString();
        if (!allowedTypes.contains(type.name())) {
            return name + " · " + Component.translatable("gunsmith_pack.ui.attach.no_socket").getString();
        }
        if (!gunAccess.allowAttachment(gunStackRef, stack)) {
            return name + " · " + Component.translatable("gunsmith_pack.ui.attach.blocked").getString();
        }
        return name + " · " + Component.translatable("gunsmith_pack.ui.attach.hint", label).getString();
    }

    private void paintPaper(GuiGraphics graphics) {
        int x0 = leftPos;
        int y0 = topPos;
        graphics.fill(x0, y0, x0 + imageWidth, y0 + imageHeight, PAPER);
        for (int x = 0; x < imageWidth; x += 24) {
            graphics.fill(x0 + x, y0, x0 + x + 1, y0 + imageHeight, GRID);
        }
        for (int y = 0; y < imageHeight; y += 24) {
            graphics.fill(x0, y0 + y, x0 + imageWidth, y0 + y + 1, GRID);
        }
        outline(graphics, x0, y0, imageWidth, imageHeight, OUTLINE);
        graphics.fill(x0 + 8, y0 + 204, x0 + imageWidth - 8, y0 + 205, OUTLINE);
    }

    private void drawBlueprint(GuiGraphics graphics, int mouseX, int mouseY) {
        float animation = Math.min(1.0F, (System.currentTimeMillis() - openedAt) / 280.0F);
        float t = 1.0F - (1.0F - animation) * (1.0F - animation);

        float scale = Math.min(BLUEPRINT_W / (float) layout.width(),
                BLUEPRINT_H / (float) layout.height());
        scale = Math.max(0.5F, Math.min(scale, 2.4F));
        float ox = leftPos + BLUEPRINT_X + GunsmithElements.BLUEPRINT.offsetX()
                + (BLUEPRINT_W - layout.width() * scale) / 2.0F;
        float oy = topPos + BLUEPRINT_Y + GunsmithElements.BLUEPRINT.offsetY()
                + (BLUEPRINT_H - layout.height() * scale) / 2.0F;

        int drawW = (int) (layout.width() * scale);
        int drawH = (int) (layout.height() * scale);
        if (background != null) {
            graphics.blit(background, (int) ox, (int) oy, 0, 0, drawW, drawH, drawW, drawH);
        } else {
            outline(graphics, (int) ox, (int) oy, drawW, drawH, 0x22FFFFFF);
        }

        for (Map.Entry<String, GunsmithLayout.PartBox> entry : layout.parts().entrySet()) {
            String partId = entry.getKey();
            GunsmithTree.Part part = tree.parts().get(partId);
            if (part == null) {
                continue;
            }
            GunsmithLayout.PartBox box = entry.getValue();
            float px = ox + (box.x() + box.explodeX() * t) * scale;
            float py = oy + (box.y() + box.explodeY() * t) * scale;
            float pw = box.w() * scale;
            float ph = box.h() * scale;

            ItemStack stack = partStacks.get(partId);
            boolean art = drawPartArt(graphics, partId, part, stack, px, py, pw, ph, scale);
            if (!art) {
                graphics.fill((int) px, (int) py, (int) (px + pw), (int) (py + ph), partFill(partId));
            }
            outline(graphics, (int) px, (int) py, (int) pw, (int) ph,
                    art ? 0x3322B8C8 : PART_EDGE);

            String label = stack != null && !stack.isEmpty()
                    ? stack.getHoverName().getString()
                    : (part.item().isEmpty() ? partId : part.item());
            if (!art) {
                graphics.drawString(font, label,
                        (int) (px + pw / 2.0F - font.width(label) / 2.0F),
                        (int) (py + ph + 4), MUTED, false);
            }

            ScreenRect rect = new ScreenRect((int) px, (int) py, (int) pw, (int) ph);
            partRects.put(partId, rect);
            if (rect.contains(mouseX, mouseY)) {
                hoverText = partHover(partId, label);
            }
        }

        for (Map.Entry<String, GunsmithLayout.Socket> entry : layout.sockets().entrySet()) {
            String type = entry.getKey();
            GunsmithLayout.Socket socket = entry.getValue();
            GunsmithLayout.PartBox host = layout.parts().get(socket.part());
            if (host == null) {
                continue;
            }
            float sx = ox + (socket.x() + host.explodeX() * t) * scale;
            float sy = oy + (socket.y() + host.explodeY() * t) * scale;

            int size = 20;
            ScreenRect rect = new ScreenRect((int) (sx - size / 2.0F), (int) (sy - size / 2.0F),
                    size, size);
            ItemStack attachment = attachmentStacks.get(type);
            boolean filled = attachment != null && !attachment.isEmpty();
            boolean supported = allowedTypes.contains(type);
            boolean blocked = !filled && supported && carriedTypeIs(type) && !carriedFits();

            drawSocket(graphics, rect, attachment, filled, supported, blocked);
            drawSocketLabel(graphics, type, rect, filled, supported, blocked);

            // 全部登记：禁用槽也要吞掉点击（否则带着配件点它会掉地上）；行为由点击处判
            socketRects.put(type, rect);
            if (rect.contains(mouseX, mouseY)) {
                hoverText = socketHover(type, attachment, supported, blocked);
            }
        }
    }

    /** 光标上正拿着这一类配件（用于把它在一个装不上的挂点上标红）。 */
    private boolean carriedTypeIs(String type) {
        AttachmentType carried = attachmentType(menu.getCarried());
        return carried != null && carried.name().equals(type);
    }

    /** 光标上的配件当前枪是否装得上（装得上就不标红）。 */
    private boolean carriedFits() {
        ItemStack carried = menu.getCarried();
        return gunAccess != null && !carried.isEmpty() && gunAccess.allowAttachment(gunStackRef, carried);
    }

    /**
     * 挂点格子四种状态：装着=图标+实线；空着=虚线+「+」；该枪不支持=灰叉；
     * 手上的配件装不上=红叉。禁用槽不注册点击，悬停只解释原因。
     */
    private void drawSocket(GuiGraphics graphics, ScreenRect rect, ItemStack attachment,
                            boolean filled, boolean supported, boolean blocked) {
        if (filled) {
            graphics.fill(rect.x(), rect.y(), rect.x() + rect.w(), rect.y() + rect.h(), 0x33122A3A);
            graphics.renderItem(attachment, rect.x() + (rect.w() - 16) / 2, rect.y() + (rect.h() - 16) / 2);
            outline(graphics, rect.x(), rect.y(), rect.w(), rect.h(), ACCENT);
            return;
        }
        int color = blocked ? WARN : (supported ? ACCENT : DISABLED);
        graphics.fill(rect.x(), rect.y(), rect.x() + rect.w(), rect.y() + rect.h(),
                blocked ? 0x2A5A1A1A : (supported ? 0x2A1A4A5A : 0x22101E26));
        if (blocked || !supported) {
            outline(graphics, rect.x(), rect.y(), rect.w(), rect.h(), color);
            graphics.drawString(font, "×",
                    rect.x() + rect.w() / 2 - font.width("×") / 2,
                    rect.y() + rect.h() / 2 - 4, color, false);
            return;
        }
        outlineDashed(graphics, rect.x(), rect.y(), rect.w(), rect.h(), color);
        graphics.drawString(font, "+",
                rect.x() + rect.w() / 2 - font.width("+") / 2,
                rect.y() + rect.h() / 2 - 4, color, false);
    }

    /** 挂点名一律用 0.75 倍字号的两字词（瞄具/枪口/枪托/握把/激光/弹匣）。 */
    private void drawSocketLabel(GuiGraphics graphics, String type, ScreenRect socket,
                                 boolean filled, boolean supported, boolean blocked) {
        Component text = Component.translatable("gunsmith_pack.socket." + type);
        float scale = 0.75F;
        float x = socket.x() + socket.w() / 2.0F - font.width(text) * scale / 2.0F;
        float y = socket.y() + socket.h() + 2;
        graphics.pose().pushPose();
        graphics.pose().translate(x, y, 0.0F);
        graphics.pose().scale(scale, scale, 1.0F);
        int color = filled ? ACCENT : (blocked ? WARN : (supported ? MUTED : DISABLED));
        graphics.drawString(font, text, 0, 0, color, false);
        graphics.pose().popPose();
    }

    /** 部件区悬停：带对应部件时预览成品（歧义显示候选数），空手时提示可拖入替换。 */
    private String partHover(String partId, String label) {
        int kind = kindOf(partId);
        ItemStack carried = menu.getCarried();
        if (kind < 0) {
            return label;
        }
        if (carried.isEmpty()) {
            return label + " · " + Component.translatable("gunsmith_pack.ui.swap.hint").getString();
        }
        if (!GunsmithMenu.isPartOfKind(kind, carried)) {
            return label;
        }
        ResourceLocation itemId = GunsmithMenu.itemId(carried);
        String name = carried.getHoverName().getString();
        if (frameParts != null && itemId.equals(frameParts[kind])) {
            return name + " · " + Component.translatable("gunsmith_pack.ui.part.installed").getString();
        }
        List<ResourceLocation> candidates = menu.swapCandidates(kind, itemId);
        if (candidates.isEmpty()) {
            return name + " · " + Component.translatable("gunsmith_pack.ui.assembly.none").getString();
        }
        if (candidates.size() == 1) {
            return name + " → " + gunName(candidates.get(0));
        }
        return name + " · " + Component.translatable("gunsmith_pack.ui.swap.candidates",
                candidates.size()).getString();
    }

    /** 挂点悬停：带可装配件时提示安装，空手时提示卸下。 */
    private String socketHover(String type, ItemStack attachment, boolean supported, boolean blocked) {
        Component label = Component.translatable("gunsmith_pack.attachment." + type);
        if (!supported) {
            return label.getString() + " · " + Component.translatable(
                    "gunsmith_pack.ui.attach.no_socket").getString();
        }
        if (blocked) {
            return label.getString() + " · " + Component.translatable(
                    "gunsmith_pack.ui.attach.blocked").getString();
        }
        ItemStack carried = menu.getCarried();
        if (!carried.isEmpty()) {
            IAttachment access = IAttachment.getIAttachmentOrNull(carried);
            if (access != null && access.getType(carried) == AttachmentType.valueOf(type)
                    && gunAccess != null && gunAccess.allowAttachment(gunStackRef, carried)) {
                return Component.translatable("gunsmith_pack.ui.attach").getString()
                        + "：" + carried.getHoverName().getString();
            }
            return label.getString() + " · " + carried.getHoverName().getString();
        }
        if (attachment != null && !attachment.isEmpty()) {
            return label.getString() + " · " + attachment.getHoverName().getString()
                    + " · " + Component.translatable("gunsmith_pack.ui.detach").getString();
        }
        return label.getString() + " · " + Component.translatable("gunsmith_pack.ui.empty_socket").getString();
    }

    /**
     * 部件美术优先级：树里声明的侧视贴图 → 部件种类统一的侧视剪影（所有枪共用，
     * 按框比例画好，不会把 32×32 物品图标拉扁）→ 物品模型贴图 → 16×16 物品图标。
     */
    @SuppressWarnings("deprecation")
    private boolean drawPartArt(GuiGraphics graphics, String partId, GunsmithTree.Part part,
                                ItemStack stack, float px, float py, float pw, float ph, float scale) {
        int x = (int) px;
        int y = (int) py;
        int w = (int) pw;
        int h = (int) ph;
        ResourceLocation art = part != null && part.texture() != null ? part.texture() : partArt(partId);
        if (art != null && exists(art)) {
            graphics.blit(art, x, y, 0, 0, w, h, w, h);
            return true;
        }
        if (stack != null && !stack.isEmpty() && minecraft != null) {
            BakedModel model = minecraft.getItemRenderer()
                    .getModel(stack, minecraft.level, minecraft.player, 0);
            TextureAtlasSprite sprite = model.getParticleIcon();
            if (sprite != null) {
                graphics.blit(x, y, 0, w, h, sprite);
                return true;
            }
        }
        if (stack != null && !stack.isEmpty()) {
            graphics.pose().pushPose();
            graphics.pose().translate(x + w / 2.0F, y + h / 2.0F, 0.0F);
            graphics.pose().scale(scale, scale, 1.0F);
            graphics.renderItem(stack, -8, -8);
            graphics.pose().popPose();
            return true;
        }
        return false;
    }

    /** 部件种类 → 统一侧视剪影：三个等级各取一张现成图，所有枪、所有等级都用它。 */
    private static ResourceLocation partArt(String partId) {
        return switch (partId) {
            case "frame" -> texture("parts/frame_t5");
            case "barrel" -> texture("parts/barrel_t1");
            case "bolt" -> texture("parts/bolt_t4");
            default -> null;
        };
    }

    /**
     * 组装画布：三个部件投放区（枪管左 / 枪机中 / 枪身右），底部实时候选。
     *
     * <p>成品完全由放进去的三件决定：三件齐全后拿三元组查组合表，命中几把就列几个
     * 候选（同平台不同型号会有多把），玩家点选后按按钮组装。
     */
    private void drawAssemblyCanvas(GuiGraphics graphics, int mouseX, int mouseY) {
        int bx = leftPos + BLUEPRINT_X + GunsmithElements.BLUEPRINT.offsetX();
        int by = topPos + BLUEPRINT_Y + GunsmithElements.BLUEPRINT.offsetY();
        if (background != null) {
            graphics.blit(background, bx, by, 0, 0, BLUEPRINT_W, BLUEPRINT_H, BLUEPRINT_W, BLUEPRINT_H);
        } else {
            outline(graphics, bx, by, BLUEPRINT_W, BLUEPRINT_H, 0x22FFFFFF);
        }

        int filled = menu.assemblyFilledCount();
        int missingKind = filled == GunsmithMenu.ASSEMBLY_COUNT - 1 ? missingAssemblyKind() : -1;
        drawAssemblyZone(graphics, bx, by, ASM_BARREL_X, ASM_BARREL_Y, ASM_BARREL_W, ASM_BARREL_H,
                menu.assemblyStack(GunsmithMenu.ASSEMBLY_BARREL), "gunsmith_pack.part.barrel",
                GunsmithMenu.ASSEMBLY_BARREL, missingKind == GunsmithMenu.ASSEMBLY_BARREL);
        drawAssemblyZone(graphics, bx, by, ASM_BOLT_X, ASM_BOLT_Y, ASM_BOLT_W, ASM_BOLT_H,
                menu.assemblyStack(GunsmithMenu.ASSEMBLY_BOLT), "gunsmith_pack.part.bolt",
                GunsmithMenu.ASSEMBLY_BOLT, missingKind == GunsmithMenu.ASSEMBLY_BOLT);
        drawAssemblyZone(graphics, bx, by, ASM_FRAME_X, ASM_FRAME_Y, ASM_FRAME_W, ASM_FRAME_H,
                menu.assemblyStack(GunsmithMenu.ASSEMBLY_FRAME), "gunsmith_pack.part.frame",
                GunsmithMenu.ASSEMBLY_FRAME, missingKind == GunsmithMenu.ASSEMBLY_FRAME);

        graphics.drawString(font, "+", bx + 140, by + 78, MUTED, false);
        graphics.drawString(font, "+", bx + 266, by + 78, MUTED, false);

        int y = by + 130;
        if (filled < GunsmithMenu.ASSEMBLY_COUNT) {
            drawAssemblyProgress(graphics, bx, y, mouseX, mouseY, filled, missingKind);
            return;
        }

        List<ResourceLocation> candidates = menu.assemblyCandidates();
        if (candidates.isEmpty()) {
            graphics.drawString(font, Component.translatable("gunsmith_pack.ui.assembly.none"),
                    bx + 16, y, WARN, false);
            return;
        }
        if (selectedCandidate == null || !candidates.contains(selectedCandidate)) {
            selectedCandidate = candidates.get(0);
        }

        int x = bx + 16;
        Component result = Component.translatable("gunsmith_pack.ui.assembly.result");
        graphics.drawString(font, result, x, y, MUTED, false);
        x += font.width(result) + 8;
        String name = gunName(selectedCandidate);
        graphics.drawString(font, name, x, y, ACCENT, false);
        x += font.width(name) + 8;

        int buttonX = bx + BLUEPRINT_W - 96;
        ItemStack icon = ammoIcon(selectedCandidate);
        if (!icon.isEmpty()) {
            graphics.pose().pushPose();
            graphics.pose().translate(x, y - 3.0F, 0.0F);
            graphics.pose().scale(0.6F, 0.6F, 1.0F);
            graphics.renderItem(icon, 0, 0);
            graphics.pose().popPose();
            String ammo = icon.getHoverName().getString();
            if (x + 12 + font.width(ammo) < buttonX - 8) {
                graphics.drawString(font, ammo, x + 12, y, MUTED, false);
            }
        }

        assembleButton = new ScreenRect(buttonX, by + 126, 80, 22);
        boolean hover = assembleButton.contains(mouseX, mouseY);
        graphics.fill(assembleButton.x(), assembleButton.y(),
                assembleButton.x() + 80, assembleButton.y() + 22, hover ? 0xFF1B5E74 : 0xFF14384C);
        outline(graphics, assembleButton.x(), assembleButton.y(), 80, 22, hover ? ACCENT : PART_EDGE);
        Component action = Component.translatable("gunsmith_pack.ui.assembly.button");
        graphics.drawString(font, action,
                assembleButton.x() + 40 - font.width(action) / 2,
                assembleButton.y() + 7, hover ? TEXT : ACCENT, false);
        if (hover) {
            hoverText = action.getString();
        }

        if (candidates.size() < 2) {
            return;
        }
        int chipX = bx + 16;
        int chipY = by + BLUEPRINT_H - 22;
        for (ResourceLocation candidate : candidates) {
            String candidateName = gunName(candidate);
            int width = font.width(candidateName) + 12;
            ScreenRect rect = new ScreenRect(chipX, chipY, width, 14);
            boolean selected = candidate.equals(selectedCandidate);
            graphics.fill(rect.x(), rect.y(), rect.x() + width, rect.y() + 14,
                    selected ? 0xFF1B5E74 : 0x33122A3A);
            outline(graphics, rect.x(), rect.y(), width, 14, selected ? ACCENT : 0x5522B8C8);
            graphics.drawString(font, candidateName, rect.x() + 6, rect.y() + 3,
                    selected ? TEXT : MUTED, false);
            candidateChips.add(new CandidateChip(rect, candidate));
            if (rect.contains(mouseX, mouseY)) {
                hoverText = candidate.toString();
            }
            chipX += width + 6;
        }
    }

    private void drawAssemblyZone(GuiGraphics graphics, int bx, int by, int x, int y, int w, int h,
                                  ItemStack stack, String labelKey, int kind, boolean highlight) {
        int zx = bx + x;
        int zy = by + y;
        boolean filled = !stack.isEmpty();
        int edge = filled ? ACCENT : (highlight ? WARN : PART_EDGE);
        graphics.fill(zx, zy, zx + w, zy + h,
                filled ? 0x1A22B8C8 : (highlight ? 0x14E06C6C : 0x0DFFFFFF));
        outline(graphics, zx, zy, w, h, edge);
        graphics.drawString(font, Component.translatable(labelKey), zx + 3, zy + 2,
                filled ? ACCENT : (highlight ? WARN : MUTED), false);
        assemblyZoneRects.put(kind, new ScreenRect(zx, zy, w, h));
    }

    /** 0/1/2 件时的提示：谁已放、还缺谁；2 缺 1 时给出补上能组成的枪（悬停缺件区看名单）。 */
    private void drawAssemblyProgress(GuiGraphics graphics, int bx, int y, int mouseX, int mouseY,
                                      int filled, int missingKind) {
        List<String> placed = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        for (int kind = 0; kind < GunsmithMenu.ASSEMBLY_COUNT; kind++) {
            (menu.assemblyStack(kind).isEmpty() ? missing : placed).add(partLabel(kind));
        }
        if (filled == 0) {
            graphics.drawString(font, Component.translatable("gunsmith_pack.ui.assembly.fill"),
                    bx + 16, y, MUTED, false);
            return;
        }
        graphics.drawString(font, Component.translatable("gunsmith_pack.ui.assembly.filled",
                String.join("、", placed)), bx + 16, y, MUTED, false);
        String text = Component.translatable("gunsmith_pack.ui.assembly.missing",
                String.join("、", missing)).getString();
        int color = MUTED;
        if (filled == 2) {
            List<ResourceLocation> guns = menu.assemblyCompletionGuns();
            if (guns.isEmpty()) {
                text += " · " + Component.translatable("gunsmith_pack.ui.assembly.none").getString();
                color = WARN;
            } else {
                text += " · " + Component.translatable("gunsmith_pack.ui.assembly.guns",
                        guns.size()).getString();
                color = ACCENT;
                ScreenRect zone = assemblyZoneRects.get(missingKind);
                if (zone != null && zone.contains(mouseX, mouseY)) {
                    hoverText = Component.translatable("gunsmith_pack.ui.assembly.guns",
                            guns.size()).getString() + "：" + joinGunNames(guns);
                }
            }
        }
        graphics.drawString(font, Component.literal(text), bx + 16, y + 16, color, false);
    }

    private int missingAssemblyKind() {
        for (int kind = 0; kind < GunsmithMenu.ASSEMBLY_COUNT; kind++) {
            if (menu.assemblyStack(kind).isEmpty()) {
                return kind;
            }
        }
        return -1;
    }

    private static String partLabel(int kind) {
        String key = switch (kind) {
            case GunsmithMenu.ASSEMBLY_FRAME -> "frame";
            case GunsmithMenu.ASSEMBLY_BARREL -> "barrel";
            default -> "bolt";
        };
        return Component.translatable("gunsmith_pack.part." + key).getString();
    }

    private String joinGunNames(List<ResourceLocation> guns) {
        StringBuilder builder = new StringBuilder();
        int limit = Math.min(guns.size(), 6);
        for (int i = 0; i < limit; i++) {
            if (i > 0) {
                builder.append("、");
            }
            builder.append(gunName(guns.get(i)));
        }
        if (guns.size() > limit) {
            builder.append("…");
        }
        return builder.toString();
    }

    /** 换件歧义时画在图纸底部：点一个候选就按那个成品换。 */
    private void drawSwapChips(GuiGraphics graphics, int mouseX, int mouseY) {
        if (pendingSwapCandidates.isEmpty()) {
            return;
        }
        int bx = leftPos + BLUEPRINT_X + GunsmithElements.BLUEPRINT.offsetX();
        int by = topPos + BLUEPRINT_Y + GunsmithElements.BLUEPRINT.offsetY();
        int y = by + BLUEPRINT_H - 22;
        int x = bx + 16;
        Component label = Component.translatable("gunsmith_pack.ui.swap.choose");
        graphics.drawString(font, label, x, y + 3, MUTED, false);
        x += font.width(label) + 8;
        for (ResourceLocation candidate : pendingSwapCandidates) {
            String name = gunName(candidate);
            int width = font.width(name) + 12;
            ScreenRect rect = new ScreenRect(x, y, width, 14);
            boolean hover = rect.contains(mouseX, mouseY);
            graphics.fill(rect.x(), rect.y(), rect.x() + width, rect.y() + 14,
                    hover ? 0xFF1B5E74 : 0x33122A3A);
            outline(graphics, rect.x(), rect.y(), width, 14, hover ? ACCENT : 0x5522B8C8);
            graphics.drawString(font, name, rect.x() + 6, rect.y() + 3,
                    hover ? TEXT : MUTED, false);
            swapChips.add(new CandidateChip(rect, candidate));
            if (hover) {
                hoverText = candidate.toString();
            }
            x += width + 6;
        }
    }

    /**
     * 连兜底布局都拿不到时的通用画布：三区（枪管左 / 枪机中 / 枪身右）+ 顶部挂点条。
     * 正常情况所有枪都有 {@code layouts/default.json} 兜底；这里只给「不在组合表里、
     * 但有部件来源标签」的异常枪兜底，保证主部件替换和配件装卸仍然可用。
     */
    private void drawGenericCanvas(GuiGraphics graphics, int mouseX, int mouseY) {
        int bx = leftPos + BLUEPRINT_X + GunsmithElements.BLUEPRINT.offsetX();
        int by = topPos + BLUEPRINT_Y + GunsmithElements.BLUEPRINT.offsetY();
        if (background != null) {
            graphics.blit(background, bx, by, 0, 0, BLUEPRINT_W, BLUEPRINT_H, BLUEPRINT_W, BLUEPRINT_H);
        } else {
            outline(graphics, bx, by, BLUEPRINT_W, BLUEPRINT_H, 0x22FFFFFF);
        }

        drawGenericSockets(graphics, bx, by, mouseX, mouseY);
        drawGenericPart(graphics, bx, by, ASM_BARREL_X, ASM_BARREL_Y, ASM_BARREL_W, ASM_BARREL_H,
                "barrel", "gunsmith_pack.part.barrel", mouseX, mouseY);
        drawGenericPart(graphics, bx, by, ASM_BOLT_X, ASM_BOLT_Y, ASM_BOLT_W, ASM_BOLT_H,
                "bolt", "gunsmith_pack.part.bolt", mouseX, mouseY);
        drawGenericPart(graphics, bx, by, ASM_FRAME_X, ASM_FRAME_Y, ASM_FRAME_W, ASM_FRAME_H,
                "frame", "gunsmith_pack.part.frame", mouseX, mouseY);

        graphics.drawString(font, "+", bx + 140, by + 78, MUTED, false);
        graphics.drawString(font, "+", bx + 266, by + 78, MUTED, false);

        if (pendingSwapCandidates.isEmpty()) {
            Component hint = Component.translatable("gunsmith_pack.ui.generic");
            graphics.drawString(font, hint, bx + 16, by + BLUEPRINT_H - 14, MUTED, false);
        }
    }

    private void drawGenericPart(GuiGraphics graphics, int bx, int by, int x, int y, int w, int h,
                                 String partId, String labelKey, int mouseX, int mouseY) {
        int px = bx + x;
        int py = by + y;
        ItemStack stack = partStacks.get(partId);
        boolean filled = stack != null && !stack.isEmpty();
        graphics.fill(px, py, px + w, py + h, filled ? 0x1A22B8C8 : 0x0DFFFFFF);
        outline(graphics, px, py, w, h, filled ? ACCENT : PART_EDGE);
        String label = Component.translatable(labelKey).getString();
        graphics.drawString(font, label, px + 3, py + 2, filled ? ACCENT : MUTED, false);
        if (filled) {
            graphics.pose().pushPose();
            graphics.pose().translate(px + w / 2.0F - 8.0F, py + h / 2.0F - 8.0F, 0.0F);
            graphics.renderItem(stack, 0, 0);
            graphics.pose().popPose();
        }
        ScreenRect rect = new ScreenRect(px, py, w, h);
        partRects.put(partId, rect);
        if (rect.contains(mouseX, mouseY)) {
            hoverText = partHover(partId, label);
        }
    }

    /** 通用画布顶部的挂点条：和图纸上的挂点同一点击语义（空手卸、带配件装）。 */
    private void drawGenericSockets(GuiGraphics graphics, int bx, int by, int mouseX, int mouseY) {
        int x = bx + 16;
        int y = by + 6;
        for (AttachmentType candidate : AttachmentType.values()) {
            if (candidate == AttachmentType.NONE) {
                continue;
            }
            String type = candidate.name();
            ScreenRect rect = new ScreenRect(x, y, 18, 18);
            ItemStack attachment = attachmentStacks.get(type);
            boolean filled = attachment != null && !attachment.isEmpty();
            boolean supported = allowedTypes.contains(type);
            boolean blocked = !filled && supported && carriedTypeIs(type) && !carriedFits();
            drawSocket(graphics, rect, attachment, filled, supported, blocked);
            drawSocketLabel(graphics, type, rect, filled, supported, blocked);
            socketRects.put(type, rect);
            if (rect.contains(mouseX, mouseY)) {
                hoverText = socketHover(type, attachment, supported, blocked);
            }
            x += 34;
        }
    }

    /** 改装页右下角的「拆解」：枪拆回三件，弹药与配件弹出，界面无缝换回组装页。 */
    private void drawDisassembleButton(GuiGraphics graphics, int mouseX, int mouseY) {
        int w = 54;
        int h = 14;
        int x = leftPos + imageWidth - w - 10;
        int y = topPos + imageHeight - h - 3;
        boolean hover = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
        graphics.fill(x, y, x + w, y + h, hover ? 0x663C1616 : 0x44230E0E);
        outline(graphics, x, y, w, h, hover ? WARN : 0x55E06C6C);
        Component label = Component.translatable("gunsmith_pack.ui.disassemble");
        graphics.drawString(font, label, x + (w - font.width(label)) / 2, y + 3,
                hover ? TEXT : WARN, false);
        disassembleButton = new ScreenRect(x, y, w, h);
        if (hover) {
            hoverText = Component.translatable("gunsmith_pack.ui.disassemble.hint").getString();
        }
    }

    private void drawModifyFallback(GuiGraphics graphics) {
        ResourceLocation gunId = currentGunId();
        graphics.drawString(font,
                Component.translatable("gunsmith_pack.ui.no_blueprint", gunId == null ? "-" : gunId.toString()),
                leftPos + 16, topPos + BLUEPRINT_Y + 8, ACCENT, false);
        if (tree == null) {
            graphics.drawString(font, Component.translatable("gunsmith_pack.ui.no_tree"),
                    leftPos + 16, topPos + BLUEPRINT_Y + 28, MUTED, false);
            return;
        }
        int y = topPos + BLUEPRINT_Y + 28;
        for (Map.Entry<String, GunsmithTree.Part> entry : tree.parts().entrySet()) {
            ItemStack stack = partStacks.get(entry.getKey());
            if (stack != null && !stack.isEmpty()) {
                graphics.renderItem(stack, leftPos + 16, y);
            }
            String name = stack != null && !stack.isEmpty()
                    ? stack.getHoverName().getString()
                    : entry.getValue().item();
            graphics.drawString(font, name, leftPos + 38, y + 4, TEXT, false);
            String sockets = String.join(", ", entry.getValue().sockets());
            graphics.drawString(font, sockets, leftPos + 38 + font.width(name) + 8, y + 4, MUTED, false);
            y += 20;
        }
    }

    /**
     * 背包五行（快捷栏在最后一行）由屏逐帧落位，不写死在菜单里 —— 与科技树屏同一套做法：
     * 菜单先藏在屏幕外，面板被 HUD 二期搬走时这里重算，槽位跟着面板走。
     */
    private void positionSlots() {
        for (Slot slot : menu.slots) {
            SlotPositions.move(slot, GunsmithMenu.HIDDEN_SLOT, GunsmithMenu.HIDDEN_SLOT);
        }
        // Slot.x/y 是「面板左上角」相对坐标：原版渲染与命中都会再叠加 leftPos/topPos。
        int ejectX = GunsmithMenu.AMMO_X + GunsmithElements.EJECT.offsetX();
        int ejectY = GunsmithMenu.AMMO_Y + GunsmithElements.EJECT.offsetY();
        SlotPositions.move(menu.getSlot(GunsmithMenu.AMMO_SLOT), ejectX + 1, ejectY + 1);

        int invX = GunsmithMenu.INV_X + GunsmithElements.INVENTORY.offsetX();
        int invY = GunsmithMenu.INV_Y + GunsmithElements.INVENTORY.offsetY();
        int visible = menu.visibleItemSlots();
        for (int i = 0; i < visible; i++) {
            int row;
            int col;
            if (i < GunsmithMenu.INV_COLS) {
                row = inventoryRows - 1;
                col = i;
            } else {
                int j = i - GunsmithMenu.INV_COLS;
                row = j / GunsmithMenu.INV_COLS;
                col = j % GunsmithMenu.INV_COLS;
            }
            if (row < 0 || row >= inventoryRows) {
                continue;
            }
            SlotPositions.move(menu.getSlot(GunsmithMenu.ITEM_FIRST + i),
                    invX + col * GunsmithMenu.SLOT_CELL,
                    invY + row * GunsmithMenu.SLOT_CELL);
        }

        if (menu.isAssemble()) {
            int bx = BLUEPRINT_X + GunsmithElements.BLUEPRINT.offsetX();
            int by = BLUEPRINT_Y + GunsmithElements.BLUEPRINT.offsetY();
            SlotPositions.move(menu.getSlot(GunsmithMenu.ASSEMBLY_FIRST + GunsmithMenu.ASSEMBLY_BARREL),
                    bx + ASM_BARREL_X + ASM_BARREL_W / 2 - 9, by + ASM_BARREL_Y + ASM_BARREL_H / 2 - 9);
            SlotPositions.move(menu.getSlot(GunsmithMenu.ASSEMBLY_FIRST + GunsmithMenu.ASSEMBLY_BOLT),
                    bx + ASM_BOLT_X + ASM_BOLT_W / 2 - 9, by + ASM_BOLT_Y + ASM_BOLT_H / 2 - 9);
            SlotPositions.move(menu.getSlot(GunsmithMenu.ASSEMBLY_FIRST + GunsmithMenu.ASSEMBLY_FRAME),
                    bx + ASM_FRAME_X + ASM_FRAME_W / 2 - 9, by + ASM_FRAME_Y + ASM_FRAME_H / 2 - 9);
        }
    }

    public int inventoryRows() {
        return inventoryRows;
    }

    /** 解锁格数 → 行数（快捷栏占最后一行），与科技树屏的 {@code inventoryRows()} 同口径。 */
    private static int rowsFor(int visibleSlots) {
        int rows = (visibleSlots + GunsmithMenu.INV_COLS - 1) / GunsmithMenu.INV_COLS;
        return Math.max(1, Math.min(rows, GunsmithMenu.INV_ROWS));
    }

    private void drawSlotCells(GuiGraphics graphics) {
        for (Slot slot : menu.slots) {
            if (slot.x <= GunsmithMenu.HIDDEN_SLOT / 2) {
                continue;
            }
            // 组装槽的格子由投放区外框代替，避免双层描边
            if (slot.index >= GunsmithMenu.ASSEMBLY_FIRST) {
                continue;
            }
            boolean ammo = slot.index == GunsmithMenu.AMMO_SLOT;
            int x = leftPos + slot.x - 1;
            int y = topPos + slot.y - 1;
            graphics.fill(x, y, x + 18, y + 18, 0x40122A3A);
            outline(graphics, x, y, 18, 18, ammo ? ACCENT : 0x5522B8C8);
            int highlight = partHighlight(slot);
            if (highlight != 0) {
                // 物品的品质框贴着 16×16 画，高亮再往里缩 2px，两者不叠边
                graphics.fill(x + 3, y + 3, x + 15, y + 15, (highlight & 0xFFFFFF) | 0x22000000);
                outline(graphics, x + 2, y + 2, 14, 14, highlight);
            }
        }
    }

    /**
     * 背包里枪械部件的高亮：可组成/可替换 = 强调色，组不成 = 警示色，无意义 = 不标。
     * 组装模式看「这件放进去还能不能成枪」，改装模式看「这件换上去能出成品吗」。
     */
    private int partHighlight(Slot slot) {
        if (slot.index < GunsmithMenu.ITEM_FIRST
                || slot.index >= GunsmithMenu.ITEM_FIRST + GunsmithMenu.ITEM_SLOTS) {
            return 0;
        }
        int kind = GunsmithMenu.partKind(slot.getItem());
        if (kind < 0) {
            return attachmentHighlight(slot.getItem());
        }
        ResourceLocation itemId = GunsmithMenu.itemId(slot.getItem());
        if (menu.isAssemble()) {
            if (!menu.assemblyStack(kind).isEmpty()) {
                // 这一类已经放好，库存里的同类不再高亮（是否同一件靠底栏文字说明）
                return 0;
            }
            return menu.assemblyGunsWith(kind, itemId).isEmpty() ? WARN : ACCENT;
        }
        if (frameParts == null || itemId.equals(frameParts[kind])) {
            return 0;
        }
        return menu.swapCandidates(kind, itemId).isEmpty() ? WARN : ACCENT;
    }

    /** 背包里的配件：当前枪的挂点收不收它（组装模式没有目标枪，不标）。 */
    private int attachmentHighlight(ItemStack stack) {
        AttachmentType type = attachmentType(stack);
        if (type == null || menu.isAssemble() || gunAccess == null) {
            return 0;
        }
        if (!allowedTypes.contains(type.name())) {
            return 0;
        }
        return gunAccess.allowAttachment(gunStackRef, stack) ? ACCENT : WARN;
    }

    private static AttachmentType attachmentType(ItemStack stack) {
        IAttachment attachment = IAttachment.getIAttachmentOrNull(stack);
        if (attachment == null) {
            return null;
        }
        AttachmentType type = attachment.getType(stack);
        return type == null || type == AttachmentType.NONE ? null : type;
    }

    /** 弹量读枪栈现况；弹药类型图标由 TaCZ 枪索引的 {@code ammoId} 现建（带组件，图标正常）。 */
    private void drawAmmoInfo(GuiGraphics graphics) {
        ItemStack gunStack = menu.gunStack();
        IGun gun = IGun.getIGunOrNull(gunStack);
        int x = leftPos + GunsmithMenu.AMMO_X + GunsmithElements.EJECT.offsetX() + 24;
        int y = topPos + GunsmithMenu.AMMO_Y + GunsmithElements.EJECT.offsetY() + 4;
        if (gun == null) {
            graphics.drawString(font, Component.translatable("gunsmith_pack.ui.ammo.none"),
                    x, y, MUTED, false);
            return;
        }
        int current = Math.max(0, gun.getCurrentAmmoCount(gunStack));
        Optional<CommonGunIndex> index = TimelessAPI.getCommonGunIndex(gun.getGunId(gunStack));
        int capacity = index.map(entry -> entry.getGunData().getAmmoAmount()).orElse(-1);
        // 枪膛弹与原版 TaCZ HUD 同口径：闭膛枪显示为 +1，开膛枪不算
        boolean chamber = gun.hasBulletInBarrel(gunStack)
                && index.map(entry -> entry.getGunData().getBolt() != Bolt.OPEN_BOLT).orElse(false);
        String loaded = chamber ? current + "+1" : String.valueOf(current);
        String count = capacity > 0
                ? loaded + " / " + Math.max(capacity, current)
                : loaded;
        graphics.drawString(font, Component.literal(count), x, y, TEXT, false);

        ItemStack icon = ammoIcon(gun.getGunId(gunStack));
        if (!icon.isEmpty()) {
            graphics.pose().pushPose();
            graphics.pose().translate(x, y + 11, 0.0F);
            graphics.pose().scale(0.6F, 0.6F, 1.0F);
            graphics.renderItem(icon, 0, 0);
            graphics.pose().popPose();
            String name = icon.getHoverName().getString();
            graphics.drawString(font, name, x + 12, y + 12, MUTED, false);
        }
    }

    private void refreshAttachments() {
        attachmentStacks.clear();
        List<String> allowed = new ArrayList<>();
        ItemStack gunStack = menu.gunStack();
        IGun gun = IGun.getIGunOrNull(gunStack);
        if (gun == null || minecraft == null || minecraft.level == null) {
            gunAccess = null;
            gunStackRef = ItemStack.EMPTY;
            allowedTypes = List.of();
            return;
        }
        gunAccess = gun;
        gunStackRef = gunStack;
        for (AttachmentType type : AttachmentType.values()) {
            if (type == AttachmentType.NONE || !gun.allowAttachmentType(gunStack, type)) {
                continue;
            }
            allowed.add(type.name());
            ItemStack attachment = gun.getAttachment(minecraft.level.registryAccess(), gunStack, type);
            if (!attachment.isEmpty()) {
                attachmentStacks.put(type.name(), attachment);
            }
        }
        allowedTypes = allowed;
    }

    private ResourceLocation currentGunId() {
        ItemStack gunStack = menu.gunStack();
        IGun gun = IGun.getIGunOrNull(gunStack);
        return gun == null ? null : gun.getGunId(gunStack);
    }

    /** 弹药图标按枪索引的 {@code ammoId} 现建（带组件，图标正常）；按枪 id 缓存。 */
    private ItemStack ammoIcon(ResourceLocation gunId) {
        if (gunId == null) {
            return ItemStack.EMPTY;
        }
        return ammoIcons.computeIfAbsent(gunId, id -> TimelessAPI.getCommonGunIndex(id).map(index -> {
            ResourceLocation ammoId = index.getGunData().getAmmoId();
            if (ammoId == null) {
                return ItemStack.EMPTY;
            }
            ItemStack stack = new ItemStack(ModItems.AMMO.get());
            IAmmo ammo = IAmmo.getIAmmoOrNull(stack);
            if (ammo != null) {
                ammo.setAmmoId(stack, ammoId);
            }
            return stack;
        }).orElse(ItemStack.EMPTY));
    }

    /** 成品预览栈 → 显示名；建不出来（枪没装）就退回 id。 */
    private String gunName(ResourceLocation gunId) {
        ItemStack preview = gunPreview(gunId);
        return preview.isEmpty() ? gunId.toString() : preview.getHoverName().getString();
    }

    private ItemStack gunPreview(ResourceLocation gunId) {
        return gunPreviews.computeIfAbsent(gunId, id -> {
            if (minecraft == null || minecraft.level == null) {
                return ItemStack.EMPTY;
            }
            return GunItemBuilder.create()
                    .setId(id)
                    .setAmmoCount(0)
                    .build(minecraft.level.registryAccess());
        });
    }

    /** background 字段 → 每把枪约定路径 → 通用纸面；都没有就返回 null 走程序化绘制。 */
    private ResourceLocation resolveBackground(ResourceLocation gunId) {
        if (layout != null && layout.background() != null) {
            return layout.background();
        }
        if (minecraft == null) {
            return null;
        }
        if (gunId != null) {
            ResourceLocation perGun = texture("blueprint/" + gunId.getNamespace() + "/" + gunId.getPath());
            if (exists(perGun)) {
                return perGun;
            }
        }
        ResourceLocation paper = texture("blueprint/paper");
        return exists(paper) ? paper : null;
    }

    private static ResourceLocation texture(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, "textures/gui/" + path + ".png");
    }

    private boolean exists(ResourceLocation texture) {
        return minecraft != null
                && minecraft.getResourceManager().getResource(texture).isPresent();
    }

    private void drawHover(GuiGraphics graphics, int mouseX, int mouseY, String text) {
        int w = font.width(text) + 10;
        int h = 16;
        int x = Math.min(mouseX + 12, width - w - 6);
        int y = Math.min(mouseY + 12, height - h - 6);
        graphics.fill(x, y, x + w, y + h, 0xF00A1A2A);
        outline(graphics, x, y, w, h, OUTLINE);
        graphics.drawString(font, text, x + 5, y + 4, TEXT, false);
    }

    private static ItemStack resolveItem(String itemId) {
        ResourceLocation id = ResourceLocation.tryParse(itemId == null ? "" : itemId);
        if (id == null) {
            return ItemStack.EMPTY;
        }
        return BuiltInRegistries.ITEM.getOptional(id).map(ItemStack::new).orElse(ItemStack.EMPTY);
    }

    private static int partFill(String partId) {
        return switch (partId) {
            case "frame" -> 0xFF1F4E66;
            case "barrel" -> 0xFF2A6E8C;
            case "bolt" -> 0xFF3B5B78;
            default -> 0xFF2A4C60;
        };
    }

    private static void outline(GuiGraphics graphics, int x, int y, int w, int h, int color) {
        if (w <= 0 || h <= 0) {
            return;
        }
        graphics.fill(x, y, x + w, y + 1, color);
        graphics.fill(x, y + h - 1, x + w, y + h, color);
        graphics.fill(x, y, x + 1, y + h, color);
        graphics.fill(x + w - 1, y, x + w, y + h, color);
    }

    /** 虚线框：空挂点用它，和实线的「已装」一眼区分。 */
    private static void outlineDashed(GuiGraphics graphics, int x, int y, int w, int h, int color) {
        if (w <= 0 || h <= 0) {
            return;
        }
        for (int i = 0; i < w; i += 4) {
            int end = Math.min(i + 2, w);
            graphics.fill(x + i, y, x + end, y + 1, color);
            graphics.fill(x + i, y + h - 1, x + end, y + h, color);
        }
        for (int j = 0; j < h; j += 4) {
            int end = Math.min(j + 2, h);
            graphics.fill(x, y + j, x + 1, y + end, color);
            graphics.fill(x + w - 1, y + j, x + w, y + end, color);
        }
    }

    private record ScreenRect(int x, int y, int w, int h) {
        boolean contains(int mouseX, int mouseY) {
            return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
        }
    }

    private record CandidateChip(ScreenRect rect, ResourceLocation gunId) {
    }
}
