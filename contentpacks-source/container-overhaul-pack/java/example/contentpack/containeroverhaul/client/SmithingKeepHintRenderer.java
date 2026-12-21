package example.contentpack.containeroverhaul.client;

import com.catoxide.catoxidesbattlerebuild.util.LogManager;
import example.contentpack.containeroverhaul.ContainerOverhaulPack;
import example.contentpack.containeroverhaul.KeepSmithingRecipe;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.inventory.SmithingMenu;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.client.event.ContainerScreenEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.util.Optional;

/**
 * 锻造台「保留材料」提示（2026-12-21，人拍板：屏幕叠加形态）。
 *
 * <p>动态材料规则（{@link KeepSmithingRecipe} 运行时抓配方）的副作用是玩家不知道第三格该放什么；
 * 本类在原版锻造台屏上直接画出「保留材料：X」——base 槽一放上有资格的东西就显示。
 *
 * <p>挂载点：{@code ContainerScreenEvent.Render.Foreground}——NeoForge 在
 * {@code AbstractContainerScreen.render} 的槽位循环之后、translate 块内触发
 * （字节码实证 21.1.241：Background 在 pushPose 前 :35，Foreground 在 renderSlot 后 :222），
 * 所以坐标直接用槽位的屏幕相对坐标（slot.x/slot.y），不用自己加 leftPos/topPos。
 * 同族用法见 {@code ContainerUiRenderer}（挂 Background 层）。
 *
 * <p>配方来源：客户端 {@code Level.getRecipeManager()}——多人下服务器用
 * {@code ClientboundUpdateRecipesPacket} 把配方全表发给客户端（{@code ClientPacketListener.handleUpdateRecipes}），
 * 所以 SP/MP 都能算。材料与 {@link KeepSmithingRecipe#hintFor} 同一套缓存与价值表，
 * 提示和真实判定不会分叉。
 *
 * <p>槽位映射（{@code SmithingMenu.createRecipeInput} 字节码实证）：
 * slot 0 = 模板、slot 1 = base、slot 2 = 材料、slot 3 = 结果。
 */
public final class SmithingKeepHintRenderer {

    private static final String TAG = "SmithingKeepHint";
    private static final ResourceLocation RECIPE_ID =
            ResourceLocation.fromNamespaceAndPath(ContainerOverhaulPack.ID, "keep_upgrade_smithing");
    private static final int TEXT_COLOR = 0xFFFFFF;

    /** 提示出错只报一次：渲染每帧跑，刷屏没意义；也不让异常炸掉整屏渲染。 */
    private static boolean errorLogged;

    private SmithingKeepHintRenderer() {
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener(SmithingKeepHintRenderer::onForeground);
    }

    private static void onForeground(ContainerScreenEvent.Render.Foreground event) {
        try {
            AbstractContainerScreen<?> screen = event.getContainerScreen();
            if (!(screen.getMenu() instanceof SmithingMenu menu)) {
                return;
            }
            Level level = Minecraft.getInstance().level;
            if (level == null) {
                return;
            }
            if (!(level.getRecipeManager().byKey(RECIPE_ID)
                    .map(RecipeHolder::value).orElse(null) instanceof KeepSmithingRecipe recipe)) {
                return;
            }
            ItemStack base = menu.getSlot(1).getItem();
            Optional<ItemStack> required = recipe.hintFor(base, level);
            if (required.isEmpty()) {
                return;
            }
            Component text = Component.translatable("containeroverhaul.smithing.keep_hint",
                    required.get().getHoverName());
            net.minecraft.world.inventory.Slot baseSlot = menu.getSlot(1);
            event.getGuiGraphics().drawString(Minecraft.getInstance().font, text,
                    baseSlot.x, baseSlot.y + 20, TEXT_COLOR, true);
        } catch (Throwable t) {
            if (!errorLogged) {
                errorLogged = true;
                LogManager.clientError(TAG, "锻造台保留材料提示出错（本帧跳过，后续不再报）", t);
            }
        }
    }
}
