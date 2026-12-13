package example.contentpack.containeroverhaul;

import com.catoxide.catoxidesbattlerebuild.util.LogManager;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * 「保留」附魔的死亡规则：灵魂绑定 + 代价。
 *
 * <p>带 {@code container-overhaul-pack:keep} 的物品死亡时<b>不掉落</b>（从
 * {@link LivingDropsEvent} 的掉落清单里摘掉），重生后放回背包；作为代价，保留时把
 * 该物品上除「保留」外的附魔全部清掉。附魔本体是数据驱动的
 * {@code data/container-overhaul-pack/enchantment/keep.json}，本类只按 id 判定，
 * 不持有附魔对象。
 *
 * <p>保留范围 = 原版死亡掉落清单覆盖的三处：主背包 36 格（含快捷栏）、盔甲、副手。
 * Curios 饰品不走这里（{@link example.contentpack.containeroverhaul.curios.CuriosPolicy}
 * 默认保留，见那边的 DropRules）。
 *
 * <p>暂存用持久附件（随玩家 NBT 存档），所以「死亡后退出 → 服务器重启 → 再重生」
 * 不会丢；重生时从旧玩家对象读回并清空，防重复发放。
 */
public final class Soulbound {

    /** 附魔 id；与数据侧 JSON 的命名空间/路径必须一致。 */
    public static final ResourceLocation KEEP_ID =
            ResourceLocation.fromNamespaceAndPath(ContainerOverhaulPack.ID, "keep");

    /** 附魔注册键（锻造配方写入组件、开服自检都用它）。 */
    public static final ResourceKey<Enchantment> KEEP_KEY =
            ResourceKey.create(Registries.ENCHANTMENT, KEEP_ID);

    public static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, ContainerOverhaulPack.ID);

    /** 死亡时摘下来的保留物品；只在「已死亡、未重生」这段窗口里有值。 */
    private static final DeferredHolder<AttachmentType<?>, AttachmentType<List<ItemStack>>> KEPT =
            ATTACHMENTS.register("kept_items", Soulbound::createKeptType);

    private Soulbound() {
    }

    private static AttachmentType<List<ItemStack>> createKeptType() {
        return AttachmentType.<List<ItemStack>>builder(() -> new ArrayList<>())
                // 空清单不写盘：没死过的玩家不会多一个空标签。
                .serialize(ItemStack.CODEC.listOf(), list -> !list.isEmpty())
                .build();
    }

    public static void register(IEventBus modBus) {
        ATTACHMENTS.register(modBus);
    }

    public static void install() {
        NeoForge.EVENT_BUS.addListener(Soulbound::onLivingDrops);
        NeoForge.EVENT_BUS.addListener(Soulbound::onClone);
        NeoForge.EVENT_BUS.addListener(Soulbound::onServerStarted);
    }

    /**
     * 数据侧漏了 JSON 时，{@code /enchant} 只会报「未知附魔」——静默得像个代码 bug。
     * 开服时查一次注册表，缺了就响亮地记 ERROR（附魔是数据驱动注册，包代码不建它）。
     */
    private static void onServerStarted(ServerStartedEvent event) {
        boolean present = event.getServer().registryAccess()
                .registryOrThrow(Registries.ENCHANTMENT)
                .getHolder(KEEP_ID)
                .isPresent();
        if (!present) {
            LogManager.serverError(ContainerOverhaulPack.ID,
                    "保留附魔 %s 未注册：检查 data/container-overhaul-pack/enchantment/keep.json 是否随包进了 jar",
                    KEEP_ID);
        }
    }

    /**
     * 死亡掉落清单已生成、实体还没进世界：把带「保留」的物品摘出来存进附件。
     *
     * <p>此时原版已经把背包/盔甲/副手清空（{@code Inventory#dropAll}），摘走的物品不会
     * 再被其它路径补发；清附魔只作用于摘下来的副本，地上不会留下原版物品。
     */
    private static void onLivingDrops(LivingDropsEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        List<ItemStack> kept = null;
        for (Iterator<ItemEntity> it = event.getDrops().iterator(); it.hasNext(); ) {
            ItemEntity drop = it.next();
            ItemStack stack = drop.getItem();
            if (stack.isEmpty() || !hasKeep(stack)) {
                continue;
            }
            it.remove();
            ItemStack keptStack = stack.copy();
            stripExceptKeep(keptStack);
            if (kept == null) {
                kept = new ArrayList<>();
            }
            kept.add(keptStack);
        }
        if (kept == null) {
            return;
        }
        List<ItemStack> stashed = player.getData(KEPT.get());
        if (stashed.isEmpty()) {
            player.setData(KEPT.get(), kept);
        } else {
            stashed.addAll(kept);
        }
    }

    /** 重生完成（原版已决定要不要复制背包）后，把暂存的保留物品塞回新玩家。 */
    private static void onClone(PlayerEvent.Clone event) {
        if (!event.isWasDeath() || !(event.getEntity() instanceof ServerPlayer target)
                || target.isSpectator()) {
            // 硬核/旁观：没有「回到背包」这回事，保留物随死亡一起结束。
            return;
        }
        Player original = event.getOriginal();
        List<ItemStack> kept = original.getData(KEPT.get());
        if (kept.isEmpty()) {
            return;
        }
        original.setData(KEPT.get(), new ArrayList<>());
        for (ItemStack stack : kept) {
            if (!target.getInventory().add(stack)) {
                // 背包满：掉在重生点脚下（比静默丢进虚空安全）。
                target.drop(stack, false);
            }
        }
    }

    /** 物品是否带「保留」（锻造配方也用它判断「已经打过」）。 */
    static boolean hasKeep(ItemStack stack) {
        ItemEnchantments enchantments =
                stack.getOrDefault(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY);
        for (Holder<Enchantment> holder : enchantments.keySet()) {
            if (isKeep(holder)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isKeep(Holder<Enchantment> holder) {
        return holder.unwrapKey()
                .map(ResourceKey::location)
                .filter(KEEP_ID::equals)
                .isPresent();
    }

    private static void stripExceptKeep(ItemStack stack) {
        EnchantmentHelper.updateEnchantments(stack,
                mutable -> mutable.removeIf(holder -> !isKeep(holder)));
    }
}
