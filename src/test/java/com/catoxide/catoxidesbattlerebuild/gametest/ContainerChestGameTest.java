package com.catoxide.catoxidesbattlerebuild.gametest;

import com.catoxide.catoxidesbattlerebuild.core.script.ContentPackScripting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Container;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.gametest.GameTestHolder;

import java.util.Optional;

/**
 * 可升级箱子首版（sagittarius:chest）的回归测试。
 *
 * <p>钉住四件事：
 * <ol>
 *   <li>方块 / 物品真的注册在 {@code sagittarius} 命名空间下，方块有木桶的
 *       {@code facing}/{@code open} 状态；</li>
 *   <li>方块实体是 0 格起步的容器 + {@code MenuProvider}，菜单 = 当前档位格数 + 1 个升级槽 + 36 玩家格；</li>
 *   <li>升级材料放进升级槽被消耗、档位逐级提升（不能跳级），容量跟着档位变；</li>
 *   <li>配方接管：原版箱子配方被删、所有配方都不再产出 {@code minecraft:chest}，
 *       漏斗这类配方改用我们的箱子当原料（{@code RecipeJsonRewrites} 生效）。</li>
 * </ol>
 */
@GameTestHolder("catoxidesbattlerebuild")
public class ContainerChestGameTest {

    private static final ResourceLocation CHEST_ID =
            ResourceLocation.fromNamespaceAndPath("sagittarius", "chest");
    private static final ResourceLocation VANILLA_CHEST = ResourceLocation.withDefaultNamespace("chest");

    @GameTest(timeoutTicks = 100)
    public void chestBlockRegistered(GameTestHelper context) {
        Block block = BuiltInRegistries.BLOCK.getOptional(CHEST_ID).orElse(null);
        context.assertTrue(block != null, "sagittarius:chest block must be registered");
        context.assertTrue(BuiltInRegistries.ITEM.getOptional(CHEST_ID).isPresent(),
                "sagittarius:chest item must be registered");
        // 包类不在 core 测试的编译 classpath 上：只经 Block/Container 接口 + 状态定义检查
        context.assertTrue(block.getStateDefinition().getProperty("facing") != null,
                "chest block must expose barrel-like facing");
        context.assertTrue(block.getStateDefinition().getProperty("open") != null,
                "chest block must expose barrel-like open");
        context.succeed();
    }

    @GameTest(timeoutTicks = 100)
    public void chestMenuHas27Slots(GameTestHelper context) {
        Block block = BuiltInRegistries.BLOCK.getOptional(CHEST_ID).orElse(null);
        context.assertTrue(block != null, "chest block must be registered");
        context.setBlock(1, 1, 1, block);
        BlockEntity be = context.getBlockEntity(new BlockPos(1, 1, 1));
        context.assertTrue(be instanceof Container, "block entity must implement Container");
        context.assertTrue(be instanceof MenuProvider, "block entity must implement MenuProvider");

        // 包类不在 core 测试的编译 classpath 上：用方法名反射调升级入口
        Container chest = (Container) be;
        context.assertTrue("EMPTY".equals(tier(be)), "new chest must start empty (0 slots)");
        context.assertTrue(chest.getContainerSize() == 0, "empty chest must have 0 storage slots");

        Player player = context.makeMockPlayer(GameType.SURVIVAL);
        AbstractContainerMenu menu = ((MenuProvider) be).createMenu(0, player.getInventory(), player);
        // 0 storage + 1 display slot + 1 upgrade slot + 36 player slots
        context.assertTrue(menu.slots.size() == 2 + 36,
                "expected display + upgrade + 36 player slots, got " + menu.slots.size());

        // 只能一级一级升：空箱子只吃 2×3
        ItemStack twoByThree = upgradeItem("chest_upgrade_2x3");
        ItemStack threeByThree = upgradeItem("chest_upgrade_3x3");
        context.assertTrue(!twoByThree.isEmpty(), "2x3 upgrade item must be registered");
        context.assertTrue(!threeByThree.isEmpty(), "3x3 upgrade item must be registered");
        context.assertFalse(canApply(be, threeByThree), "empty chest must not accept 3x3 directly");
        context.assertTrue(applyUpgrade(be, twoByThree), "empty chest must accept 2x3");
        context.assertTrue("TWO_BY_THREE".equals(tier(be)), "tier must become 2x3");
        context.assertTrue(chest.getContainerSize() == 6, "2x3 must expose 6 slots");

        AbstractContainerMenu upgraded = ((MenuProvider) be).createMenu(1, player.getInventory(), player);
        // 6 storage + 1 display slot + 1 upgrade slot + 36 player slots
        context.assertTrue(upgraded.slots.size() == 6 + 2 + 36,
                "upgraded menu must be 6 + 2 + 36 slots, got " + upgraded.slots.size());

        chest.setItem(0, new ItemStack(Items.DIAMOND, 3));
        context.assertTrue(chest.getItem(0).getCount() == 3, "container must keep its items");

        // 展示槽独立于升级槽：放进去不消耗，BER 读的是它
        Container display = displayContainer(be);
        display.setItem(0, new ItemStack(Items.EMERALD));
        context.assertTrue(((ItemStack) display(be)).is(Items.EMERALD),
                "display slot must keep the item");
        context.succeed();
    }

    @GameTest(timeoutTicks = 100)
    public void recipesRewritten(GameTestHelper context) {
        RecipeManager recipes = context.getLevel().getRecipeManager();
        HolderLookup.Provider provider = context.getLevel().registryAccess();

        // 临时运行时（Rhino）下规则由 scripts/chest.js 注册；脚本没跑 = 运行时/装载坏了
        context.assertTrue(ContentPackScripting.ran("container-overhaul-pack"),
                "container-overhaul-pack scripts must run on the temporary Rhino runtime");

        context.assertTrue(recipes.byKey(VANILLA_CHEST).isEmpty(),
                "minecraft:chest recipe must be removed by the rewrite");
        context.assertTrue(recipes.byKey(CHEST_ID).isPresent(),
                "sagittarius:chest recipe must be present");

        for (RecipeHolder<?> holder : recipes.getRecipes()) {
            ItemStack result;
            try {
                result = holder.value().getResultItem(provider);
            } catch (Throwable ignored) {
                continue;
            }
            context.assertFalse(Items.CHEST.equals(result.getItem()),
                    "no recipe may output minecraft:chest, found: " + holder.id());
        }

        Optional<RecipeHolder<?>> hopper = recipes.byKey(ResourceLocation.withDefaultNamespace("hopper"));
        context.assertTrue(hopper.isPresent(), "hopper recipe must still exist");
        boolean usesOurs = false;
        StringBuilder ingredientDump = new StringBuilder();
        for (Ingredient ingredient : hopper.get().value().getIngredients()) {
            for (ItemStack stack : ingredient.getItems()) {
                ingredientDump.append(BuiltInRegistries.ITEM.getKey(stack.getItem())).append(',');
            }
            ingredientDump.append(" | ");
            if (ingredient.test(new ItemStack(BuiltInRegistries.ITEM.get(CHEST_ID)))) {
                usesOurs = true;
            }
        }
        context.assertTrue(usesOurs, "hopper recipe must accept sagittarius:chest; got: " + ingredientDump);
        context.succeed();
    }

    // ------------------------------------------------------------
    // 包类不在 core 测试的编译 classpath 上：升级入口只按名字反射调用
    // ------------------------------------------------------------

    private static ItemStack upgradeItem(String path) {
        return new ItemStack(BuiltInRegistries.ITEM.get(
                ResourceLocation.fromNamespaceAndPath("sagittarius", path)));
    }

    private static String tier(Object chest) {
        try {
            return chest.getClass().getMethod("tier").invoke(chest).toString();
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("cannot read chest tier", e);
        }
    }

    private static boolean canApply(Object chest, ItemStack stack) {
        try {
            return (Boolean) chest.getClass().getMethod("canApply", ItemStack.class).invoke(chest, stack);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("cannot call canApply", e);
        }
    }

    private static boolean applyUpgrade(Object chest, ItemStack stack) {
        try {
            return (Boolean) chest.getClass().getMethod("applyUpgrade", ItemStack.class).invoke(chest, stack);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("cannot call applyUpgrade", e);
        }
    }

    private static Container displayContainer(Object chest) {
        try {
            return (Container) chest.getClass().getMethod("displayContainer").invoke(chest);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("cannot read display container", e);
        }
    }

    private static Object display(Object chest) {
        try {
            return chest.getClass().getMethod("display").invoke(chest);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("cannot read display", e);
        }
    }
}
