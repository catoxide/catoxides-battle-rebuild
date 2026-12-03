package example.contentpack.containeroverhaul.ui;

import com.catoxide.catoxidesbattlerebuild.core.inventory.PlayerInventoryLayout;
import com.catoxide.catoxidesbattlerebuild.core.ui.UiRect;
import com.catoxide.catoxidesbattlerebuild.util.LogManager;
import example.contentpack.containeroverhaul.curios.InventoryUpgrades;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 悬浮物品栏的启动自检：解锁阶梯、行数、行号映射、快捷栏锚点、槽位是否都在板内、
 * 与 core 常量的一致性、扩容件卸下闸门、旧存档迁移映射。
 *
 * <p>检查的是「错了一眼看不出来、但会让玩家丢东西」的部分。失败用 ERROR 记，
 * 由 {@code scripts/validate-game.ps1} 当成 FAIL 抓出来。贴图与格点的对应关系另有
 * {@code ui-specs/verify-alignment.mjs}。
 */
public final class SidePanelSelfTest {

    private static final String TAG = "SidePanel";

    /** 九宫格角宽，与 {@code ui-specs/panel_skin.json} 的 {@code panel.cornerSize} 一致。 */
    private static final int CORNER = 4;

    /** 自检里用来对照的九宫格分区；与 {@code PanelPainter} 的采样一一对应。 */
    private enum Kind {
        BODY, LEFT, RIGHT, TOP, BOTTOM, CORNER_TL, CORNER_TR, CORNER_BL, CORNER_BR
    }

    private SidePanelSelfTest() {}

    public static void run() {
        int passed = 0;
        int failed = 0;
        for (Map.Entry<String, Runnable> test : tests().entrySet()) {
            try {
                test.getValue().run();
                passed++;
            } catch (Throwable error) {
                failed++;
                LogManager.serverError(TAG, "自检失败 [%s]: %s", test.getKey(), error);
            }
        }
        if (failed == 0) {
            LogManager.serverInfo(TAG, "悬浮物品栏自检通过（%d 项）", passed);
        } else {
            LogManager.serverError(TAG, "悬浮物品栏自检 FAILURES=%d / 共 %d 项", failed, passed + failed);
        }
    }

    private static Map<String, Runnable> tests() {
        Map<String, Runnable> tests = new LinkedHashMap<>();
        tests.put("解锁阶梯 9/18/27/36/45", SidePanelSelfTest::unlockLadder);
        tests.put("行数 1–5", SidePanelSelfTest::rowLadder);
        tests.put("行号映射", SidePanelSelfTest::rowMapping);
        tests.put("快捷栏钉底 / 板顶随行数上移", SidePanelSelfTest::hotbarAnchored);
        tests.put("槽位都在板内", SidePanelSelfTest::slotsInsideBoard);
        tests.put("与 core 常量一致", SidePanelSelfTest::coreParity);
        tests.put("扩容件卸下不锁住内容", SidePanelSelfTest::upgradeUnequipGuard);
        tests.put("排序 mod 的存储区间", SidePanelSelfTest::storageRangeForSorters);
        tests.put("旧存档迁移映射", SidePanelSelfTest::migrationMapping);
        tests.put("同画法贴边合并", SidePanelSelfTest::panelMerge);
        tests.put("跨画法贴合合并", SidePanelSelfTest::crossModeDock);
        tests.put("跨画法内嵌合并·主框生长", SidePanelSelfTest::embeddedGrow);
        tests.put("下沿贴边锚定", SidePanelSelfTest::anchorBelow);
        tests.put("覆盖-单块＝九宫格", SidePanelSelfTest::coverSingle);
        tests.put("覆盖-外框留白", SidePanelSelfTest::coverFrame);
        tests.put("覆盖-跨画法凸补", SidePanelSelfTest::coverDock);
        tests.put("覆盖-板身压洞", SidePanelSelfTest::coverClip);
        return tests;
    }

    private static void unlockLadder() {
        check(InventoryUpgrades.unlockedForItems(0) == SidePanel.BASE_UNLOCKED,
                "没有扩容件时应为 " + SidePanel.BASE_UNLOCKED + " 格");
        for (int items = 1; items <= InventoryUpgrades.MAX_ITEMS; items++) {
            int expected = SidePanel.BASE_UNLOCKED + items * InventoryUpgrades.SLOTS_PER_ITEM;
            check(InventoryUpgrades.unlockedForItems(items) == expected,
                    items + " 件扩容件后应为 " + expected + " 格");
        }
        check(InventoryUpgrades.unlockedForItems(InventoryUpgrades.MAX_ITEMS)
                        == SidePanel.MAX_ITEM_SLOTS,
                "放满后应封顶到 " + SidePanel.MAX_ITEM_SLOTS);
        check(InventoryUpgrades.unlockedForItems(99) == SidePanel.MAX_ITEM_SLOTS,
                "超出件数应夹到封顶");
        check(InventoryUpgrades.unlockedForItems(-1) == SidePanel.BASE_UNLOCKED,
                "负数件数应夹回基线");
    }

    private static void rowLadder() {
        check(SidePanel.backpackRows(SidePanel.BASE_UNLOCKED) == 0
                        && SidePanel.boardRows(SidePanel.BASE_UNLOCKED) == 1,
                "没有扩容件时应只有快捷栏一行");
        for (int items = 1; items <= InventoryUpgrades.MAX_ITEMS; items++) {
            int unlocked = InventoryUpgrades.unlockedForItems(items);
            check(SidePanel.backpackRows(unlocked) == items,
                    items + " 件后应有 " + items + " 行背包");
            check(SidePanel.boardRows(unlocked) == items + 1,
                    items + " 件后板高应为 " + (items + 1) + " 行");
        }
        check(SidePanel.boardRows(SidePanel.MAX_ITEM_SLOTS) == SidePanel.BACKPACK_ROWS + 1,
                "放满后板高应封顶到 " + (SidePanel.BACKPACK_ROWS + 1) + " 行");
    }

    private static void rowMapping() {
        check(SidePanel.slotRow(0) == 0 && SidePanel.slotRow(8) == 0, "0–8 应为快捷栏行");
        check(SidePanel.slotRow(9) == 1 && SidePanel.slotRow(17) == 1, "9–17 应为背包第 1 行");
        check(SidePanel.slotRow(27) == 3 && SidePanel.slotRow(35) == 3, "27–35 应为背包第 3 行");
        check(SidePanel.slotRow(SidePanel.EXTRA_ROW_START) == 4
                        && SidePanel.slotRow(SidePanel.MAX_ITEM_SLOTS - 1) == 4,
                "36–44 应为背包第 4 行");
    }

    private static void hotbarAnchored() {
        int hotbarY = SidePanel.DEFAULT_HOTBAR_Y;
        check(SidePanel.slotY(hotbarY, 0) == hotbarY + 1,
                "快捷栏不在 hotbarY 那一行");
        for (int rows = 1; rows <= SidePanel.BACKPACK_ROWS + 1; rows++) {
            int gap = rows > 1 ? SidePanel.HOTBAR_GAP : 0;
            check(SidePanel.boardY(hotbarY, rows) + (rows - 1) * SidePanel.ROW_PITCH
                            + gap + SidePanel.ROW_INSET == hotbarY,
                    rows + " 行时板底没有落在快捷栏行");
            if (rows > 1) {
                check(SidePanel.boardY(hotbarY, rows) < SidePanel.boardY(hotbarY, rows - 1),
                        "行数增加时板顶没有往上移");
            }
        }
        // 快捷栏与第 1 行背包之间要多让开 HOTBAR_GAP；背包行之间仍紧贴 18。
        int hotbarTop = SidePanel.slotY(hotbarY, 0);
        int firstBackpackTop = SidePanel.slotY(hotbarY, SidePanel.ROW_SLOTS);
        int secondBackpackTop = SidePanel.slotY(hotbarY, SidePanel.ROW_SLOTS * 2);
        check(firstBackpackTop + SidePanel.SLOT_PITCH + SidePanel.HOTBAR_GAP == hotbarTop,
                "快捷栏与背包第 1 行的间距不是 SLOT_PITCH + HOTBAR_GAP");
        check(secondBackpackTop + SidePanel.SLOT_PITCH == firstBackpackTop,
                "背包行之间不再是 SLOT_PITCH 紧贴（" + firstBackpackTop + " -> " + secondBackpackTop + "）");
    }

    private static void slotsInsideBoard() {
        int hotbarY = SidePanel.DEFAULT_HOTBAR_Y;
        int boardX = SidePanel.boardX(SidePanel.DEFAULT_GUI_WIDTH);
        for (int rows = 1; rows <= SidePanel.BACKPACK_ROWS + 1; rows++) {
            int top = SidePanel.boardY(hotbarY, rows);
            int bottom = top + SidePanel.boardHeight(rows);
            for (int slot = 0; slot < rows * SidePanel.ROW_SLOTS; slot++) {
                int x = SidePanel.slotX(SidePanel.DEFAULT_GUI_WIDTH, slot);
                int y = SidePanel.slotY(hotbarY, slot);
                check(x >= boardX && x + 16 <= boardX + SidePanel.ROW_WIDTH,
                        "槽位 " + slot + " 横向出板: x=" + x);
                check(y >= top && y + 16 <= bottom, "槽位 " + slot + " 纵向出板: y=" + y);
            }
        }
    }

    private static void coreParity() {
        check(SidePanel.MAX_ITEM_SLOTS == PlayerInventoryLayout.ITEM_SLOTS,
                "包内物品格数 " + SidePanel.MAX_ITEM_SLOTS + " ≠ core " + PlayerInventoryLayout.ITEM_SLOTS);
        check(SidePanel.EXTRA_ROW_START + SidePanel.EXTRA_ROW_SLOTS == PlayerInventoryLayout.ARMOR_START,
                "补挂的背包行没有接在护甲区前面");
    }

    /**
     * 喂给排序 mod（IPN）的「存储行」闭区间：从 9 到「最后一个已解锁格」，未解锁 = 空区间。
     * 排序 mod 只认这个区间，锁着的行它就不会去动。
     */
    private static void storageRangeForSorters() {
        check(SidePanel.storageRange(SidePanel.BASE_UNLOCKED)[0] == SidePanel.ROW_SLOTS
                        && SidePanel.storageRange(SidePanel.BASE_UNLOCKED)[1] == SidePanel.ROW_SLOTS - 1,
                "只有快捷栏时存储区间应为空（9..8）");
        int[] one = SidePanel.storageRange(InventoryUpgrades.unlockedForItems(1));
        check(one[0] == 9 && one[1] == 17, "1 件扩容件时存储区间应为 9..17，实际 " + Arrays.toString(one));
        int[] four = SidePanel.storageRange(InventoryUpgrades.unlockedForItems(4));
        check(four[0] == 9 && four[1] == SidePanel.MAX_ITEM_SLOTS - 1,
                "满解锁时存储区间应到 44，实际 " + Arrays.toString(four));
        int[] clamp = SidePanel.storageRange(99);
        check(clamp[1] == SidePanel.MAX_ITEM_SLOTS - 1, "超出格数应夹到最后一个物品格");
        check(SidePanel.storageRange(0)[1] < SidePanel.storageRange(0)[0],
                "0 格应是空区间（last < first）");
    }

    /**
     * 卸下扩容件时的闸门：只保留 {@code items} 件时，后面那些行里若还有物品就必须拒绝卸下
     * （锁住的格取不出来）。判定是纯函数，自检直接查边界。
     */
    private static void upgradeUnequipGuard() {
        Inventory inventory = new Inventory(null);
        check(!InventoryUpgrades.wouldStrandItems(inventory, 0), "空物品栏里卸光扩容件应允许");

        // 第 2 行（9–17）有东西时，只留 0 件会把它锁上 —— 必须拒绝。
        inventory.setItem(SidePanel.BASE_UNLOCKED, new ItemStack(Items.STONE));
        check(InventoryUpgrades.wouldStrandItems(inventory, 0), "第 2 行有物品时不该允许卸到 0 件");
        check(!InventoryUpgrades.wouldStrandItems(inventory, 1), "保留 1 件时第 2 行仍解锁，应允许");

        // 第 3 行（27–35）有东西：只留 2 件会把它锁上（2 件只解锁到 27）。
        inventory.setItem(InventoryUpgrades.unlockedForItems(2), new ItemStack(Items.STONE));
        check(InventoryUpgrades.wouldStrandItems(inventory, 2), "第 3 行有物品时不该允许卸到 2 件");
        check(!InventoryUpgrades.wouldStrandItems(inventory, 3), "保留 3 件时第 3 行仍解锁，应允许");
        check(InventoryUpgrades.wouldStrandItems(inventory, 1), "只留 1 件时第 3 行也被锁上，应拒绝");

        // 满解锁时任何物品都不会被锁。
        check(!InventoryUpgrades.wouldStrandItems(inventory, InventoryUpgrades.MAX_ITEMS),
                "满 4 件时所有行都解锁，不该拦");
    }

    private static void migrationMapping() {
        check(InventoryMigration.migratedSlot(0) == SidePanel.ROW_SLOTS, "旧 0 应迁到 9");
        check(InventoryMigration.migratedSlot(27) == 36, "旧 27 应迁到 36");
        check(InventoryMigration.migratedSlot(36) == -1, "旧 36 没有对应格");
        check(InventoryMigration.migratedSlot(SidePanel.MAX_ITEM_SLOTS) == -1, "越界应为 -1");
    }

    private static Panel section(int x, int y, int w, int h, int level) {
        return Panel.body(new UiRect(x, y, w, h), level, List.of());
    }

    private static void panelMerge() {
        // 同画法相隔超过容差就有缝不合并：两块板各画各的框。
        List<PanelMerge.Group> apart = PanelMerge.merge(List.of(
                section(0, 0, 100, 50, 0), section(0, 56, 80, 26, 0)));
        check(apart.size() == 2, "隔开的同画法板不该合并，实际 " + apart);

        // 同画法也吃容差：主框之外的框之间不用严丝合缝（默认两块板之间正好 2px）。
        List<PanelMerge.Group> near = PanelMerge.merge(List.of(
                section(0, 0, 100, 50, 0), section(0, 52, 80, 26, 0)));
        check(near.size() == 1, "容差内的同画法缝应合并，实际 " + near);
        check(near.get(0).bounds().equals(new UiRect(0, 0, 100, 78)),
                "合并组的覆盖矩形应含缝，实际 " + near.get(0).bounds());

        // 边贴边合并成一组；组只给一个最小覆盖矩形。
        List<PanelMerge.Group> joined = PanelMerge.merge(List.of(
                section(0, 0, 100, 50, 0), section(0, 50, 80, 26, 0)));
        check(joined.size() == 1 && joined.get(0).panels().size() == 2,
                "贴边的同画法板应合成一组，实际 " + joined);
        check(joined.get(0).bounds().equals(new UiRect(0, 0, 100, 76)),
                "合并组的覆盖矩形应是两块的并包围盒，实际 " + joined.get(0).bounds());

        // 同画法层级不同永不合并。
        check(PanelMerge.merge(List.of(
                section(0, 0, 100, 50, 0), section(0, 50, 80, 26, 1))).size() == 2,
                "不同层级的板不该合并");

        // 同画法重叠也算连上（拖动时两块压在一起）。
        List<PanelMerge.Group> overlap = PanelMerge.merge(List.of(
                section(0, 0, 100, 50, 0), section(50, 40, 80, 60, 0)));
        check(overlap.size() == 1, "重叠的同画法板应合并，实际 " + overlap);

        // 只碰一个角不算连上。
        check(PanelMerge.merge(List.of(
                section(0, 0, 100, 50, 0), section(100, 50, 80, 26, 0))).size() == 2,
                "只碰一个角不该合并");

        // 合并后格底取并集，两块板的格子一个都不能丢。
        List<PanelMerge.Group> withCells = PanelMerge.merge(List.of(
                Panel.body(new UiRect(0, 0, 100, 50), 0, List.of(new UiRect(2, 2, 18, 18))),
                Panel.body(new UiRect(0, 50, 80, 26), 0, List.of(new UiRect(2, 52, 18, 18)))));
        check(withCells.size() == 1 && withCells.get(0).cells().size() == 2,
                "合并组应带两块板的全部格底，实际 " + withCells);

        // 传递：三块串成一组。
        List<PanelMerge.Group> chain = PanelMerge.merge(List.of(
                section(0, 0, 10, 10, 0), section(10, 0, 10, 10, 0), section(20, 0, 10, 10, 0)));
        check(chain.size() == 1 && chain.get(0).panels().size() == 3,
                "三块贴边应传递合并，实际 " + chain);
    }

    /**
     * 跨画法：原版上半外框（FRAME）与悬浮板（BODY）隔着不超过 4px 的缝正对时并成一组，
     * 组取一个覆盖矩形、外框内部仍是留白洞；重叠、缝太宽、只擦边角都不并。
     */
    private static void crossModeDock() {
        Panel frame = Panel.frame(new UiRect(0, 0, 100, 50), Panel.DOCKED);
        Panel board = Panel.body(new UiRect(104, 20, 60, 60), Panel.FLOATING, List.of());

        List<PanelMerge.Group> dock = PanelMerge.merge(List.of(frame, board));
        check(dock.size() == 1, "跨画法正对应合并，实际 " + dock);
        check(dock.get(0).bounds().equals(new UiRect(0, 0, 164, 80)),
                "合并组的覆盖矩形应是两块的外包围盒，实际 " + dock.get(0).bounds());
        check(dock.get(0).holes(CORNER).equals(List.of(new UiRect(4, 4, 92, 42))),
                "外框内部应按边框厚度内缩成留白，实际 " + dock.get(0).holes(CORNER));

        // 边贴边（缝 0）也并。
        List<PanelMerge.Group> touching = PanelMerge.merge(List.of(
                Panel.frame(new UiRect(0, 0, 100, 50), Panel.DOCKED),
                Panel.body(new UiRect(100, 20, 60, 60), Panel.FLOATING, List.of())));
        check(touching.size() == 1, "跨画法边贴边应合并，实际 " + touching);

        check(PanelMerge.merge(List.of(frame,
                Panel.body(new UiRect(105, 20, 60, 60), Panel.FLOATING, List.of()))).size() == 2,
                "缝超过容差不该合并");

        check(PanelMerge.merge(List.of(frame,
                Panel.body(new UiRect(97, 20, 60, 60), Panel.FLOATING, List.of()))).size() == 1,
                "贴紧后往里压 3px 仍应合并（完全贴紧 / 进去一点）");

        check(PanelMerge.merge(List.of(frame,
                Panel.body(new UiRect(70, 40, 80, 60), Panel.FLOATING, List.of()))).size() == 2,
                "压得比容差深且板心在外框外（手动拖重叠）不该合并");

        check(PanelMerge.merge(List.of(frame,
                Panel.body(new UiRect(104, 46, 60, 60), Panel.FLOATING, List.of()))).size() == 2,
                "只擦一个边角不该合并");

        List<PanelMerge.Group> below = PanelMerge.merge(List.of(
                Panel.frame(new UiRect(0, 0, 100, 50), Panel.DOCKED),
                Panel.body(new UiRect(0, 54, 100, 60), Panel.FLOATING, List.of())));
        check(below.size() == 1, "纵向 4px 缝正对时也应合并，实际 " + below);
        check(below.get(0).bounds().equals(new UiRect(0, 0, 100, 114)),
                "纵向合并的覆盖矩形应含 4px 缝，实际 " + below.get(0).bounds());
    }

    /**
     * 内嵌：板心落在外框里就算连上（模块挂在主框内部时没有「缝」可言）。
     * 合并后取并包围盒 —— 整块在框内时主框不变，伸出底边时主框跟着长。
     */
    private static void embeddedGrow() {
        Panel frame = Panel.frame(new UiRect(0, 0, 176, 87), Panel.DOCKED);

        // 整块在框内（10 格功能区，底边与主框底边齐平）。
        List<PanelMerge.Group> inside = PanelMerge.merge(List.of(frame,
                Panel.body(new UiRect(96, 21, 80, 66), Panel.FLOATING, List.of())));
        check(inside.size() == 1, "板心在外框内的悬浮板应内嵌合并，实际 " + inside);
        check(inside.get(0).bounds().equals(new UiRect(0, 0, 176, 87)),
                "整块在框内时不应改变主框覆盖面，实际 " + inside.get(0).bounds());

        // 伸出底边（17 格：顶边钉在 4px 处、底边溢到 106）。
        List<PanelMerge.Group> grown = PanelMerge.merge(List.of(frame,
                Panel.body(new UiRect(96, 4, 80, 102), Panel.FLOATING, List.of())));
        check(grown.size() == 1, "伸出主框的悬浮板也应内嵌合并，实际 " + grown);
        check(grown.get(0).bounds().equals(new UiRect(0, 0, 176, 106)),
                "合并后主框应长到包住悬浮板，实际 " + grown.get(0).bounds());
        check(grown.get(0).holes(CORNER).equals(List.of(new UiRect(4, 4, 168, 79))),
                "外框内的留白洞不随合并变大，实际 " + grown.get(0).holes(CORNER));
    }

    /** 行数变化时的锚定判定：顶边贴着上方面板的下沿（含往里压一点）才钉住顶边。 */
    private static void anchorBelow() {
        UiRect ceiling = new UiRect(0, 0, 100, 50);
        check(PanelMerge.dockedBelow(new UiRect(0, 50, 80, 26), ceiling),
                "顶边齐平应判定为挂下沿");
        check(PanelMerge.dockedBelow(new UiRect(0, 54, 80, 26), ceiling),
                "往下让开 4px 仍算挂下沿");
        check(!PanelMerge.dockedBelow(new UiRect(0, 55, 80, 26), ceiling),
                "让开 5px 不该锚定");
        check(PanelMerge.dockedBelow(new UiRect(0, 47, 80, 26), ceiling),
                "往里压 3px 仍算挂下沿");
        check(!PanelMerge.dockedBelow(new UiRect(0, 45, 80, 26), ceiling),
                "压进 5px 不该锚定");
        check(!PanelMerge.dockedBelow(new UiRect(100, 50, 80, 26), ceiling),
                "只在角上相碰不算挂下沿");
    }

    /** 单个矩形必须还原成九宫格：四角 1:1、四边拉伸、中心填充。 */
    private static void coverSingle() {
        UiRect rect = new UiRect(10, 10, 100, 50);
        PanelCover.Cover cover = PanelCover.solve(
                mergeOne(Panel.body(rect, Panel.FLOATING, List.of())), CORNER);
        check(cover.rect().equals(rect), "单块覆盖矩形应等于面板矩形，实际 " + cover.rect());
        check(cover.holes().isEmpty(), "板身面板不该有留白洞，实际 " + cover.holes());
        verifySlice(cover, List.of(), 0, 0, 120, 70);
    }

    /** 外框只画一圈边，内部留白一个像素都不碰 —— 原版贴图原样透出来。 */
    private static void coverFrame() {
        UiRect rect = new UiRect(10, 10, 100, 50);
        PanelCover.Cover cover = PanelCover.solve(
                mergeOne(Panel.frame(rect, Panel.DOCKED)), CORNER);
        UiRect hole = new UiRect(14, 14, 92, 42);
        check(cover.holes().equals(List.of(hole)),
                "外框内部应按边框厚度内缩成留白，实际 " + cover.holes());
        verifySlice(cover, List.of(hole), 0, 0, 120, 70);
    }

    /**
     * 跨画法合并成一块面板：覆盖矩形整块按九宫格画，洞原样留白，组不占的空当也补板身
     * （凸补，不留凹口），旧边框全被板身盖掉。
     */
    private static void coverDock() {
        PanelCover.Cover cover = PanelCover.solve(mergeOne(
                Panel.frame(new UiRect(0, 0, 100, 50), Panel.DOCKED),
                Panel.body(new UiRect(104, 20, 60, 60), Panel.FLOATING, List.of())), CORNER);
        check(cover.rect().equals(new UiRect(0, 0, 164, 80)),
                "覆盖矩形应是两块的外包围盒，实际 " + cover.rect());
        UiRect hole = new UiRect(4, 4, 92, 42);
        check(cover.holes().equals(List.of(hole)), "外框内部应是唯一的洞，实际 " + cover.holes());
        verifySlice(cover, List.of(hole), 0, 0, 170, 85);

        Kind[] pixels = raster(cover, 0, 0, 170, 85);
        check(pixel(pixels, 0, 0, 170, 101, 35) == Kind.BODY, "4px 缝里应补成板身");
        check(pixel(pixels, 0, 0, 170, 150, 10) == Kind.BODY, "外框右上方的空当也应补成板身");
        check(pixel(pixels, 0, 0, 170, 60, 74) == Kind.BODY, "外框下方的空当也应补成板身");
        check(pixel(pixels, 0, 0, 170, 0, 0) == Kind.CORNER_TL, "合并后左上角应是 TL 角块");
        check(pixel(pixels, 0, 0, 170, 163, 79) == Kind.CORNER_BR, "合并后右下角应是 BR 角块");
        check(pixel(pixels, 0, 0, 170, 162, 40) == Kind.RIGHT, "合并后右边缘应是 RIGHT 拉伸条");
        check(pixel(pixels, 0, 0, 170, 101, 2) == Kind.TOP, "合并后上边缘应是 TOP 拉伸条");
        check(pixel(pixels, 0, 0, 170, 50, 25) == null, "外框内部应原样留白");
        check(pixel(pixels, 0, 0, 170, 170, 10) == null, "覆盖矩形以外不该有笔迹");
    }

    /**
     * 悬浮板压在外框内部时，留白洞要按板子矩形扣掉：洞的面积 = 原洞 - 洞与板身的交集，
     * 且没有任何一块洞与车身相交（否则原版贴图会在板子上透出来）。
     */
    private static void coverClip() {
        Panel frame = Panel.frame(new UiRect(0, 0, 100, 50), Panel.DOCKED);
        Panel body = Panel.body(new UiRect(20, 10, 60, 60), Panel.FLOATING, List.of());
        PanelCover.Cover cover = PanelCover.solve(new PanelMerge.Group(List.of(frame, body)), CORNER);

        UiRect hole = new UiRect(4, 4, 92, 42);
        UiRect bodyRect = body.rect();
        int expectedArea = area(hole) - intersectionArea(hole, bodyRect);
        int actualArea = 0;
        for (UiRect piece : cover.holes()) {
            check(intersectionArea(piece, bodyRect) == 0,
                    "留白洞 " + piece + " 压在悬浮板上（原版贴图会透出来）");
            actualArea += area(piece);
        }
        check(actualArea == expectedArea,
                "扣掉板身后的洞面积应为 " + expectedArea + "，实际 " + actualArea);
    }

    private static int area(UiRect rect) {
        return rect.width() * rect.height();
    }

    private static int intersectionArea(UiRect a, UiRect b) {
        int width = Math.min(a.x() + a.width(), b.x() + b.width()) - Math.max(a.x(), b.x());
        int height = Math.min(a.y() + a.height(), b.y() + b.height()) - Math.max(a.y(), b.y());
        return width > 0 && height > 0 ? width * height : 0;
    }

    private static PanelMerge.Group mergeOne(Panel... panels) {
        List<PanelMerge.Group> groups = PanelMerge.merge(List.of(panels));
        check(groups.size() == 1, "前置：这些板应并成一组，实际 " + groups);
        return groups.get(0);
    }

    /**
     * 按 {@code PanelPainter} 的顺序把覆盖块落到像素上：先板身、再四条边的拉伸条、最后四角。
     * 与九宫格参考实现逐像素比对，证明覆盖计划 = 「一块大面板」。
     */
    private static void verifySlice(PanelCover.Cover cover, List<UiRect> holes,
                                    int ox, int oy, int w, int h) {
        Kind[] pixels = raster(cover, ox, oy, w, h);
        UiRect rect = cover.rect();
        for (int y = oy; y < oy + h; y++) {
            for (int x = ox; x < ox + w; x++) {
                boolean inHole = false;
                for (UiRect hole : holes) {
                    if (hole.contains(x, y)) {
                        inHole = true;
                        break;
                    }
                }
                Kind expected = !inHole && rect.contains(x, y) ? nineSlice(rect, x, y) : null;
                Kind actual = pixel(pixels, ox, oy, w, x, y);
                check(actual == expected, "覆盖 (" + x + "," + y + ") 应为 " + expected + "，实际 " + actual);
            }
        }
    }

    private static Kind[] raster(PanelCover.Cover cover, int ox, int oy, int w, int h) {
        Kind[] pixels = new Kind[w * h];
        UiRect rect = cover.rect();
        for (UiRect fill : PanelCover.filled(rect, CORNER, cover.holes())) {
            spill(pixels, ox, oy, w, h, fill, Kind.BODY);
        }
        int x = rect.x();
        int y = rect.y();
        int width = rect.width();
        int height = rect.height();
        int right = x + width - CORNER;
        int bottom = y + height - CORNER;
        if (height > CORNER * 2) {
            spill(pixels, ox, oy, w, h,
                    new UiRect(x, y + CORNER, CORNER, height - CORNER * 2), Kind.LEFT);
            spill(pixels, ox, oy, w, h,
                    new UiRect(right, y + CORNER, CORNER, height - CORNER * 2), Kind.RIGHT);
        }
        if (width > CORNER * 2) {
            spill(pixels, ox, oy, w, h,
                    new UiRect(x + CORNER, y, width - CORNER * 2, CORNER), Kind.TOP);
            spill(pixels, ox, oy, w, h,
                    new UiRect(x + CORNER, bottom, width - CORNER * 2, CORNER), Kind.BOTTOM);
        }
        spill(pixels, ox, oy, w, h, new UiRect(x, y, CORNER, CORNER), Kind.CORNER_TL);
        spill(pixels, ox, oy, w, h, new UiRect(right, y, CORNER, CORNER), Kind.CORNER_TR);
        spill(pixels, ox, oy, w, h, new UiRect(x, bottom, CORNER, CORNER), Kind.CORNER_BL);
        spill(pixels, ox, oy, w, h, new UiRect(right, bottom, CORNER, CORNER), Kind.CORNER_BR);
        return pixels;
    }

    private static void spill(Kind[] pixels, int ox, int oy, int w, int h, UiRect rect, Kind kind) {
        for (int y = rect.y(); y < rect.y() + rect.height(); y++) {
            for (int x = rect.x(); x < rect.x() + rect.width(); x++) {
                if (x >= ox && y >= oy && x < ox + w && y < oy + h) {
                    pixels[(y - oy) * w + (x - ox)] = kind;
                }
            }
        }
    }

    private static Kind pixel(Kind[] pixels, int ox, int oy, int w, int x, int y) {
        int h = pixels.length / w;
        if (x < ox || y < oy || x >= ox + w || y >= oy + h) {
            return null;
        }
        return pixels[(y - oy) * w + (x - ox)];
    }

    /**
     * 独立的九宫格参考实现（不经过 {@link PanelCover}）：只按矩形与角宽分区，
     * 用来证明覆盖计划与九宫格逐像素一致。
     */
    private static Kind nineSlice(UiRect rect, int x, int y) {
        if (!rect.contains(x, y)) {
            return null;
        }
        boolean left = x < rect.x() + CORNER;
        boolean right = x >= rect.x() + rect.width() - CORNER;
        boolean top = y < rect.y() + CORNER;
        boolean bottom = y >= rect.y() + rect.height() - CORNER;
        if (top) {
            return left ? Kind.CORNER_TL
                    : right ? Kind.CORNER_TR : Kind.TOP;
        }
        if (bottom) {
            return left ? Kind.CORNER_BL
                    : right ? Kind.CORNER_BR : Kind.BOTTOM;
        }
        if (left) {
            return Kind.LEFT;
        }
        return right ? Kind.RIGHT : Kind.BODY;
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new IllegalStateException(message);
        }
    }
}
