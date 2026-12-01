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
 * <p>钉住三件事：
 * <ol>
 *   <li>方块 / 物品真的注册在 {@code sagittarius} 命名空间下；</li>
 *   <li>方块实体是 27 格容器 + {@code MenuProvider}，菜单是 27+36 槽的原版箱子菜单
 *       （客户端因此仍走 {@code ChestScreen}，HUD 二期的悬浮物品栏自动接）；</li>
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

        Player player = context.makeMockPlayer(GameType.SURVIVAL);
        AbstractContainerMenu menu = ((MenuProvider) be).createMenu(0, player.getInventory(), player);
        context.assertTrue(menu != null, "createMenu must return a menu");
        context.assertTrue(menu.slots.size() == 27 + 36,
                "expected 27 chest slots + 36 player slots, got " + menu.slots.size());

        Container container = (Container) be;
        container.setItem(0, new ItemStack(Items.DIAMOND, 3));
        context.assertTrue(container.getItem(0).getCount() == 3, "container must keep its items");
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
}
