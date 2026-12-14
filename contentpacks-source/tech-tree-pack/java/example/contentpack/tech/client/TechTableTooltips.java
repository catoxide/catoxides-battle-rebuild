package example.contentpack.tech.client;

import example.contentpack.tech.TechBlocks;
import example.contentpack.tech.TechNode;
import example.contentpack.tech.TechService;
import example.contentpack.tech.TechTableComponents;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

/** 研究台物品 tooltip：带状态快照时显示已解锁节点数、研究点余额、当前研究目标。 */
public final class TechTableTooltips {

    private TechTableTooltips() {
    }

    public static void install() {
        NeoForge.EVENT_BUS.addListener(TechTableTooltips::onTooltip);
    }

    private static void onTooltip(ItemTooltipEvent event) {
        ItemStack stack = event.getItemStack();
        Item table = TechBlocks.researchTable() == null ? null : TechBlocks.researchTable().asItem();
        if (table == null || !stack.is(table) || !TechTableComponents.hasState(stack)) {
            return;
        }
        CompoundTag state = stack.get(TechTableComponents.TABLE_STATE);
        if (state == null) {
            return;
        }
        ListTag nodes = state.getList("nodes", Tag.TAG_STRING);
        event.getToolTip().add(Component.translatable("tech_tree_pack.tooltip.table_state.unlocked",
                nodes.size()).withStyle(ChatFormatting.GREEN));
        int points = state.getInt("points");
        if (points != 0) {
            event.getToolTip().add(Component.translatable("tech_tree_pack.tooltip.table_state.points",
                    points).withStyle(ChatFormatting.GRAY));
        }
        String active = state.getString("active_research");
        if (!active.isEmpty()) {
            TechNode node = TechService.tree().node(active);
            String title = node != null ? node.title() : active;
            event.getToolTip().add(Component.translatable("tech_tree_pack.tooltip.table_state.researching",
                    title).withStyle(ChatFormatting.AQUA));
        }
    }
}
