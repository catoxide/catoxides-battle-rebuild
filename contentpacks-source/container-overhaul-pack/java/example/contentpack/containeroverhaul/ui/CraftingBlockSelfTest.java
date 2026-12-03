package example.contentpack.containeroverhaul.ui;

import com.catoxide.catoxidesbattlerebuild.core.ui.UiRect;
import com.catoxide.catoxidesbattlerebuild.util.LogManager;
import example.contentpack.containeroverhaul.ContainerOverhaulPack;
import example.contentpack.containeroverhaul.curios.CraftingUnlock;
import example.contentpack.containeroverhaul.survival.SurvivalMenu;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 合成块几何的启动自检：两套版式的原版子图裁得准、槽位落在原版格位上、按钮不压在块上。
 *
 * <p>期望值按原版贴图与菜单槽位坐标写死（独立于被测代码）：
 * <ul>
 *   <li>2×2：{@code inventory.png} 的合成区 bbox 97–170 / 17–52，结果格 154,28，
 *       网格 98/116 × 18/36；</li>
 *   <li>3×3：{@code crafting_table.png} 的合成区 bbox 29–145 / 16–69（2026-11-25 逐像素实测），
 *       结果格 124,35，网格 30+18j × 17+18i。</li>
 * </ul>
 * 改裁切区、改留白、改槽位表任何一处都会当场报错。
 *
 * <p>另有一段服务端起服后的检查（{@link #onServerStarted}）：用真实 {@code RecipeManager}
 * 验证 2×2 四格能选中工作台配方、而容器顺序前四格（L 形）选不中 —— 那是「无序能合、
 * 形制配方合不了」的判定口径，光看槽位坐标查不出来。
 */
public final class CraftingBlockSelfTest {

    private static final String TAG = "CraftingBlock";

    /** {@code inventory.png} 里 2×2 合成区的实际像素范围（双闭区间）。 */
    private static final int ART_MIN_X = 97;
    private static final int ART_MIN_Y = 17;
    private static final int ART_MAX_X = 170;
    private static final int ART_MAX_Y = 52;

    /** {@code crafting_table.png} 里 3×3 合成区的实际像素范围（双闭区间，逐像素实测）。 */
    private static final int TABLE_ART_MIN_X = 29;
    private static final int TABLE_ART_MIN_Y = 16;
    private static final int TABLE_ART_MAX_X = 145;
    private static final int TABLE_ART_MAX_Y = 69;

    /**
     * 两套版式实际裁的尺寸（独立于被测代码）：
     * 2×2 = 内容 bbox 74×36 加四周各 1px 板身；3×3 直接取 bbox（四周本来就是板身色）。
     */
    private static final int NARROW_ART_WIDTH = 76;
    private static final int NARROW_ART_HEIGHT = 38;
    private static final int WIDE_ART_WIDTH = 117;
    private static final int WIDE_ART_HEIGHT = 54;

    /** 原版 {@code InventoryMenu} 槽 0–4 的 x/y（结果格 + 2×2 网格）。 */
    private static final int[] VANILLA_SLOT_X = {154, 98, 116, 98, 116};
    private static final int[] VANILLA_SLOT_Y = {28, 18, 18, 36, 36};

    /** 原版 {@code CraftingMenu} 槽 0–9 的 x/y（结果格 + 3×3 网格）。 */
    private static final int[] TABLE_SLOT_X = {124, 30, 48, 66, 30, 48, 66, 30, 48, 66};
    private static final int[] TABLE_SLOT_Y = {35, 17, 17, 17, 35, 35, 35, 53, 53, 53};

    private CraftingBlockSelfTest() {
    }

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
            LogManager.serverInfo(TAG, "合成块自检通过（%d 项）", passed);
        } else {
            LogManager.serverError(TAG, "合成块自检 FAILURES=%d / 共 %d 项", failed, passed + failed);
        }
    }

    /** 2×2 露出来的四格在容器里的格号（菜单槽 1–4，行优先）；见 {@link SurvivalMenu#narrowCell}。 */
    private static int[] narrowExposedCells() {
        int[] cells = new int[SurvivalMenu.LOCKED_GRID_SLOTS];
        for (int i = 0; i < cells.length; i++) {
            cells[i] = SurvivalMenu.narrowCell(SurvivalMenu.GRID_FIRST_SLOT + i);
        }
        return cells;
    }

    /**
     * 服务端起服后：用真实 {@code RecipeManager} 验证「工作台配方只认容器里连续的 2×2」。
     *
     * <p>把 4 块木板按 2×2 版式的容器格（{@link #narrowExposedCells}）摆进 3×3 容器：裁剪必须是
     * 2×2，且至少有一条匹配配方产出工作台。再换成容器顺序前四格 0–3（L 形，修复前的映射）：
     * 裁剪是 3×2，且选不中工作台 —— 那就是「无序能合、工作台这种合不了」的判定口径。
     * 只查槽位坐标查不出这个差别，所以这段用原版配方层来钉。
     */
    public static void onServerStarted(ServerStartedEvent event) {
        try {
            ServerLevel level = event.getServer().overworld();
            CraftingInput.Positioned narrow = positions(3, 3, narrowExposedCells());
            check(narrow.input().width() == 2 && narrow.input().height() == 2,
                    "2×2 四格裁剪成 " + narrow.input().width() + "×" + narrow.input().height() + "（应为 2×2）");
            check(yieldsCraftingTable(level, narrow.input()),
                    "2×2 四格（容器 0/1/3/4）选不中工作台配方 —— 形制配方按网格尺寸精确匹配");

            CraftingInput.Positioned lShape = positions(3, 3, new int[]{0, 1, 2, 3});
            check(lShape.input().width() == 3 && lShape.input().height() == 2,
                    "容器前四格 0–3 的裁剪不再是 3×2（变成 "
                            + lShape.input().width() + "×" + lShape.input().height() + "），判定口径变了");
            check(!yieldsCraftingTable(level, lShape.input()),
                    "L 形（容器 0–3）也能选中工作台配方，判定口径变了，这段自检要重写");

            LogManager.serverInfo(TAG,
                    "2×2 合成格自检通过：工作台配方只认容器里连续的 2×2（真实 RecipeManager）");
        } catch (Throwable error) {
            LogManager.serverError(TAG, "2×2 合成格自检 FAILURES=1: %s", error);
        }
    }

    /** 把给定的容器格摆上木板，交给原版 {@code CraftingInput} 按占用格的外接矩形裁剪。 */
    private static CraftingInput.Positioned positions(int width, int height, int[] cells) {
        List<ItemStack> grid = new ArrayList<>(
                Collections.nCopies(SurvivalMenu.GRID_SLOTS, ItemStack.EMPTY));
        for (int cell : cells) {
            grid.set(cell, new ItemStack(Items.OAK_PLANKS));
        }
        return CraftingInput.ofPositioned(width, height, grid);
    }

    /** 是否有一条匹配的四木板配方产出工作台（遍历全部配方，不依赖命中顺序）。 */
    private static boolean yieldsCraftingTable(ServerLevel level, CraftingInput input) {
        for (var holder : level.getRecipeManager().getAllRecipesFor(RecipeType.CRAFTING)) {
            if (holder.value().matches(input, level)
                    && holder.value().getResultItem(level.registryAccess()).is(Items.CRAFTING_TABLE)) {
                return true;
            }
        }
        return false;
    }

    private static Map<String, Runnable> tests() {
        Map<String, Runnable> tests = new LinkedHashMap<>();
        tests.put("擦除区盖住原版合成区", CraftingBlockSelfTest::eraseCoversVanillaArt);
        tests.put("2×2 子图落在块内留白里", () -> artInsideBlock(false));
        tests.put("3×3 子图落在块内留白里", () -> artInsideBlock(true));
        tests.put("2×2 槽位落在原版格位上", () -> slotsMatchVanilla(false));
        tests.put("3×3 槽位落在原版格位上", () -> slotsMatchVanilla(true));
        tests.put("槽位都在子图里", CraftingBlockSelfTest::slotsInsideArt);
        tests.put("未解锁只露 2×2 四格", CraftingBlockSelfTest::lockedShowsFourCells);
        tests.put("2×2 四格是容器里连续的 2×2", CraftingBlockSelfTest::lockedGridIsContiguous);
        tests.put("按钮不压块", CraftingBlockSelfTest::buttonClearOfBlock);
        tests.put("命中区包住块与按钮", CraftingBlockSelfTest::hitAreaCoversAll);
        tests.put("默认位置在截线以下", CraftingBlockSelfTest::defaultBelowCut);
        tests.put("与主外框合并并长高", CraftingBlockSelfTest::mergesWithMainFrame);
        tests.put("解锁标签是本包键", CraftingBlockSelfTest::unlockTag);
        return tests;
    }

    private static void eraseCoversVanillaArt() {
        UiRect erase = CraftingBlockLayout.eraseRect(0, 0);
        check(erase.x() <= ART_MIN_X && erase.y() <= ART_MIN_Y
                        && erase.x() + erase.width() > ART_MAX_X
                        && erase.y() + erase.height() > ART_MAX_Y,
                "擦除区 " + erase + " 没盖住原版合成区 "
                        + ART_MIN_X + ".." + ART_MAX_X + " / " + ART_MIN_Y + ".." + ART_MAX_Y);
    }

    private static void artInsideBlock(boolean wide) {
        UiRect block = CraftingBlockLayout.baseBounds(0, 0, wide);
        UiRect art = CraftingBlockLayout.artRect(block.x(), block.y(), wide);
        check(art.x() >= block.x() + CraftingBlockLayout.EDGE
                        && art.y() >= block.y() + CraftingBlockLayout.EDGE
                        && art.x() + art.width() <= block.x() + block.width() - CraftingBlockLayout.EDGE
                        && art.y() + art.height() <= block.y() + block.height() - CraftingBlockLayout.EDGE,
                "子图 " + art + " 压到外框或伸出块 " + block);
        int expectedWidth = wide ? WIDE_ART_WIDTH : NARROW_ART_WIDTH;
        int expectedHeight = wide ? WIDE_ART_HEIGHT : NARROW_ART_HEIGHT;
        check(art.width() == expectedWidth && art.height() == expectedHeight,
                "子图尺寸被改成了 " + art.width() + "×" + art.height()
                        + "（应为 " + expectedWidth + "×" + expectedHeight + "）");
        int sourceX = wide ? CraftingBlockLayout.TABLE_SOURCE_X : CraftingBlockLayout.SOURCE_X;
        int sourceY = wide ? CraftingBlockLayout.TABLE_SOURCE_Y : CraftingBlockLayout.SOURCE_Y;
        int minX = wide ? TABLE_ART_MIN_X : ART_MIN_X;
        int minY = wide ? TABLE_ART_MIN_Y : ART_MIN_Y;
        int maxX = wide ? TABLE_ART_MAX_X : ART_MAX_X;
        int maxY = wide ? TABLE_ART_MAX_Y : ART_MAX_Y;
        check(sourceX <= minX && sourceY <= minY
                        && sourceX + art.width() > maxX && sourceY + art.height() > maxY,
                "裁切区没盖住原版合成区像素 " + minX + ".." + maxX + " / " + minY + ".." + maxY);
    }

    private static void slotsMatchVanilla(boolean wide) {
        UiRect art = CraftingBlockLayout.artRect(0, 0, wide);
        int[] slotX = wide ? TABLE_SLOT_X : VANILLA_SLOT_X;
        int[] slotY = wide ? TABLE_SLOT_Y : VANILLA_SLOT_Y;
        int sourceX = wide ? CraftingBlockLayout.TABLE_SOURCE_X : CraftingBlockLayout.SOURCE_X;
        int sourceY = wide ? CraftingBlockLayout.TABLE_SOURCE_Y : CraftingBlockLayout.SOURCE_Y;
        for (int slot = 0; slot < slotX.length; slot++) {
            UiRect rect = CraftingBlockLayout.slotRect(0, 0, slot, wide);
            check(rect != null, "槽 " + slot + " 没有被搬");
            int expectedX = slotX[slot] - sourceX + art.x();
            int expectedY = slotY[slot] - sourceY + art.y();
            check(rect.x() == expectedX && rect.y() == expectedY,
                    "槽 " + slot + " 落在 " + rect + "，按原版格位应为 " + expectedX + "," + expectedY);
        }
        check(CraftingBlockLayout.slotRect(0, 0,
                        CraftingBlockLayout.GRID_FIRST_SLOT + CraftingBlockLayout.GRID_SLOTS, wide) == null,
                "网格之后的槽不该由合成块摆");
    }

    private static void slotsInsideArt() {
        for (boolean wide : new boolean[]{false, true}) {
            UiRect art = CraftingBlockLayout.artRect(0, 0, wide);
            for (int slot = 0; slot <= CraftingBlockLayout.GRID_SLOTS; slot++) {
                UiRect rect = CraftingBlockLayout.slotRect(0, 0, slot, wide);
                if (rect == null) {
                    continue;
                }
                check(rect.x() >= art.x() && rect.x() + rect.width() <= art.x() + art.width()
                                && rect.y() >= art.y() && rect.y() + rect.height() <= art.y() + art.height(),
                        "槽 " + slot + " " + rect + " 超出子图 " + art);
            }
        }
    }

    private static void lockedShowsFourCells() {
        for (int cell = 0; cell < CraftingBlockLayout.LOCKED_GRID_SLOTS; cell++) {
            check(CraftingBlockLayout.slotRect(0, 0,
                            CraftingBlockLayout.GRID_FIRST_SLOT + cell, false) != null,
                    "未解锁时第 " + cell + " 格被藏了");
        }
        for (int cell = CraftingBlockLayout.LOCKED_GRID_SLOTS;
             cell < CraftingBlockLayout.GRID_SLOTS; cell++) {
            check(CraftingBlockLayout.slotRect(0, 0,
                            CraftingBlockLayout.GRID_FIRST_SLOT + cell, false) == null,
                    "未解锁时第 " + cell + " 格还摆在屏上");
        }
    }

    /**
     * 未解锁时露出来的四格必须落在容器里连续的 2×2 上（菜单顺序 = 视觉 TL / TR / BL / BR）。
     *
     * <p>判定口径直接用原版：{@code CraftingInput.ofPositioned} 按「占用格的外接矩形」裁剪，
     * 形制配方（{@code ShapedRecipePattern.matches}）再按 width/height 精确匹配。容器顺序的
     * 前四格 0–3 外接矩形是 3×2（有一格在第三列），任何 2×2 形制配方都匹配不上 —— 症状就是
     * 「无序能合、工作台这种合不了」。
     */
    private static void lockedGridIsContiguous() {
        int slots = SurvivalMenu.GRID_SLOTS;
        int[] cells = new int[slots];
        boolean[] seen = new boolean[slots];
        for (int i = 0; i < slots; i++) {
            cells[i] = SurvivalMenu.narrowCell(SurvivalMenu.GRID_FIRST_SLOT + i);
            check(cells[i] >= 0 && cells[i] < slots && !seen[cells[i]],
                    "2×2 版式的槽→容器格映射不是双射: " + Arrays.toString(cells));
            seen[cells[i]] = true;
        }
        int[] exposed = narrowExposedCells();
        check(exposed[0] == 0 && exposed[1] == 1 && exposed[2] == 3 && exposed[3] == 4,
                "2×2 四格不是容器左上角连续的 2×2（L 形/错位）: " + Arrays.toString(exposed));

        CraftingInput.Positioned positioned = positions(3, 3, exposed);
        check(positioned.input().width() == 2 && positioned.input().height() == 2,
                "2×2 四格被裁成 " + positioned.input().width() + "×" + positioned.input().height()
                        + "（应为 2×2；L 形会裁成 3×2，形制配方按网格尺寸精确匹配）");

        // 视觉顺序与容器格顺序必须一致：槽 1–4 摆成 TL/TR/BL/BR，容器格也得是左上角 2×2 的
        // 行优先顺序；任一被改都会让「看到的格子」和「匹配用的格子」错开。
        UiRect tl = CraftingBlockLayout.slotRect(0, 0, SurvivalMenu.GRID_FIRST_SLOT, false);
        UiRect tr = CraftingBlockLayout.slotRect(0, 0, SurvivalMenu.GRID_FIRST_SLOT + 1, false);
        UiRect bl = CraftingBlockLayout.slotRect(0, 0, SurvivalMenu.GRID_FIRST_SLOT + 2, false);
        UiRect br = CraftingBlockLayout.slotRect(0, 0, SurvivalMenu.GRID_FIRST_SLOT + 3, false);
        check(tl != null && tr != null && bl != null && br != null, "2×2 有一个可见格没被摆");
        check(tl.x() < tr.x() && tl.y() == tr.y(), "槽 1/2 不是同一行左右: " + tl + " / " + tr);
        check(bl.x() == tl.x() && bl.y() > tl.y(), "槽 3 不在槽 1 正下方: " + bl + " / " + tl);
        check(br.x() == tr.x() && br.y() == bl.y(), "槽 4 不在槽 2 正下方: " + br + " / " + tr);
    }

    private static void buttonClearOfBlock() {
        for (boolean wide : new boolean[]{false, true}) {
            UiRect block = CraftingBlockLayout.baseBounds(0, 0, wide);
            UiRect book = CraftingBlockLayout.bookButtonBounds(block.x(), block.y(), wide);
            check(book.x() >= block.x() + block.width(),
                    "配方书按钮 " + book + " 压在块 " + block + " 上");
        }
    }

    private static void hitAreaCoversAll() {
        for (boolean wide : new boolean[]{false, true}) {
            UiRect block = CraftingBlockLayout.baseBounds(0, 0, wide);
            UiRect hit = CraftingBlockLayout.hitArea(block.x(), block.y(), wide);
            UiRect book = CraftingBlockLayout.bookButtonBounds(block.x(), block.y(), wide);
            for (UiRect rect : List.of(block, book)) {
                check(hit.contains(rect.x(), rect.y())
                                && hit.contains(rect.x() + rect.width() - 1, rect.y() + rect.height() - 1),
                        "命中区 " + hit + " 没包住 " + rect);
            }
        }
    }

    private static void defaultBelowCut() {
        // 上半外框的外侧底边 = 截线 83 + 4px 边框；默认位置不能盖住它。
        for (boolean wide : new boolean[]{false, true}) {
            UiRect block = CraftingBlockLayout.baseBounds(0, 0, wide);
            check(block.y() >= 83 + 4,
                    "合成块默认顶边 " + block.y() + " 压住上半外框（外侧底边 87）");
        }
    }

    /** 默认位置与主外框只隔 4px，合并后主框长高包住合成块；F8 拖走就各画各的。 */
    private static void mergesWithMainFrame() {
        for (boolean wide : new boolean[]{false, true}) {
            Panel frame = Panel.frame(new UiRect(0, 0, 176, 87), Panel.DOCKED);
            UiRect block = CraftingBlockLayout.baseBounds(0, 0, wide);
            List<PanelMerge.Group> merged = PanelMerge.merge(List.of(frame,
                    Panel.body(block, Panel.FLOATING, List.of())));
            check(merged.size() == 1, "默认位置（4px 缝）应与主外框合并，实际 " + merged);
            check(merged.get(0).bounds().equals(new UiRect(0, 0, 176, block.y() + block.height())),
                    "合并后主框应长到包住合成块，实际 " + merged.get(0).bounds());

            UiRect away = new UiRect(60, 120, block.width(), block.height());
            check(PanelMerge.merge(List.of(frame,
                    Panel.body(away, Panel.FLOATING, List.of()))).size() == 2,
                    "拖离主框后不该再合并");
        }
    }

    private static void unlockTag() {
        check(CraftingUnlock.UPGRADE_TAG.location().getNamespace().equals(ContainerOverhaulPack.ID),
                "解锁标签命名空间不是本包: " + CraftingUnlock.UPGRADE_TAG.location());
        check(CraftingUnlock.UPGRADE_TAG.location().getPath().equals("crafting_3x3"),
                "解锁标签路径变了: " + CraftingUnlock.UPGRADE_TAG.location());
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new IllegalStateException(message);
        }
    }
}
