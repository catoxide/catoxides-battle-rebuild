package com.catoxide.catoxidesbattlerebuild.mixin;

import com.catoxide.catoxidesbattlerebuild.core.durability.DurabilityCapabilities;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 可变耐久 mixin（原版物品兜底）。
 *
 * <p>整份从耐久项目 {@code Neoforge\耐久\Durability_overhaul_Neoforge} 的
 * {@code mixin/ItemStackMixin.java} 搬入（commit {@code 52e21ac} 的修复 + 工作区第三轮诊断段），
 * 只把引用换成主 mod 的 {@link DurabilityCapabilities}。
 *
 * <p>拦截 {@code ItemStack.getMaxDamage()}：带 {@code custom_max_durability} 组件的栈返回
 * 自定义上限；其余走原版 {@code MAX_DAMAGE} 组件。所有耐久条（槽位/快捷栏/浮动物品）与
 * tooltip 都汇聚到这一个方法，所以这里就是显示链路的总闸。
 *
 * <p>与旧版的差别（都是耐久项目踩过的坑）：
 * <ul>
 *   <li>直接读数据组件，不再走 {@code self.getCapability(...)} —— 客户端条渲染路径上该查找
 *       可能返回 null；</li>
 *   <li>不调 {@code self.getDamageValue()}（它内部会回调 {@code getMaxDamage()} →
 *       本 mixin 自身 → 递归爆栈），改为直接读 {@code DAMAGE} 组件；</li>
 *   <li>整段包 try/catch：{@code getMaxDamage()} 被条渲染/tooltip/损坏判定等高频路径调用，
 *       抛错会直接炸游戏；异常时降级为原版行为并只记一次日志。</li>
 * </ul>
 *
 * <p>诊断段（{@code [DIAG-]} 日志）来自耐久项目第三轮取证，用来对照「条宽 vs 实际 max」；
 * 确认修复生效后删掉即可（整段在 {@code 取证诊断} 注释块内）。
 */
@Mixin(ItemStack.class)
public abstract class ItemStackMixin {
    private static final Logger LOGGER = LoggerFactory.getLogger("catoxidesbattlerebuild");
    // 异常只记录一次, 避免刷屏(此注入点调用极其频繁)
    private static final AtomicBoolean ERROR_LOGGED = new AtomicBoolean(false);

    // ============================================================
    // 取证诊断(第三轮): 按 (物品, 类型, max 值) 组合分别限额打印。
    // 上一轮全局 40 次限额在进世界渲染快捷栏的瞬间被旧物品耗光,
    // 导致真正要测的物品(新铲子)没有数据。本轮改为:
    //   - custom  : 带自定义组件的栈, 每个 (item,值) 组合打 PER_VALUE_LIMIT 次
    //   - vanilla : 无组件但已受损的栈, 同样按 (item,值) 限额(抓「条走原版值」场景)
    //   - 每组合前 PER_VALUE_STACK 次附调用栈(确认是条路径还是 tooltip)
    //   - 每行附带按原版公式算出的 barWidth(13 格), 可直接和肉眼对照
    // 确认修复生效后应移除本段诊断。
    // ============================================================
    private static final Map<String, AtomicInteger> DIAG_BUDGETS = new ConcurrentHashMap<>();
    private static final int PER_VALUE_LIMIT = 6;
    private static final int PER_VALUE_STACK = 2;

    @Inject(method = "getMaxDamage()I", at = @At("HEAD"), cancellable = true)
    private void catoxides$onGetMaxDamage(CallbackInfoReturnable<Integer> cir) {
        try {
            ItemStack self = (ItemStack) (Object) this;
            if (self.isEmpty()) {
                return;
            }

            // 直接读数据组件(与 capability 内部读同一个组件等价), 绕开
            // self.getCapability(...) 查找 —— 该查找在客户端条渲染路径可能返回 null。
            Integer customMax = self.get(DurabilityCapabilities.CUSTOM_MAX_DURABILITY.get());
            // 注意: 不能调 self.getDamageValue() —— 它内部会再调 getMaxDamage(),
            // 触发本 mixin 自身 → 无限递归爆栈。这里手动读 DAMAGE 组件。
            int damageComp = self.getOrDefault(DataComponents.DAMAGE, 0);
            int vanillaMax = self.getOrDefault(DataComponents.MAX_DAMAGE, 0);

            if (customMax != null && customMax > 0) {
                logDiag(self, "custom", customMax, damageComp);
                cir.setReturnValue(customMax);
                return;
            }
            // 无自定义组件 → 保持原版行为(读 MAX_DAMAGE 组件)。
            // 已受损的原版物品也有限量记录, 用于捕获「条按原版 max 渲染」的实例。
            if (damageComp > 0) {
                logDiag(self, "vanilla", vanillaMax, damageComp);
            }
        } catch (Throwable t) {
            // 绝不向调用方抛错: getMaxDamage 被条渲染/tooltip/损坏判定等高频路径调用,
            // 抛错会直接炸游戏。降级为原版行为并只记一次。
            if (ERROR_LOGGED.compareAndSet(false, true)) {
                LOGGER.error("[CBR] 读取可变耐久失败, 已降级为原版行为", t);
            }
        }
    }

    private static void logDiag(ItemStack self, String kind, int effectiveMax, int damageComp) {
        String item = BuiltInRegistries.ITEM.getKey(self.getItem()).toString();
        String key = item + "|" + kind + "|" + effectiveMax;
        AtomicInteger budget = DIAG_BUDGETS.computeIfAbsent(key, k -> new AtomicInteger(0));
        int n = budget.getAndIncrement();
        if (n >= PER_VALUE_LIMIT) {
            return;
        }
        // 按原版 getBarWidth 公式预计算条宽(13 格制), 方便和肉眼看到的条直接对照
        int dmg = Math.min(damageComp, effectiveMax);
        int barWidth = (int) Math.round(13.0F - dmg * 13.0F / (float) effectiveMax);
        barWidth = Math.max(0, Math.min(13, barWidth));
        String thread = Thread.currentThread().getName();
        if (n < PER_VALUE_STACK) {
            StackTraceElement[] stack = new Throwable().getStackTrace();
            StringBuilder sb = new StringBuilder();
            int upper = Math.min(stack.length, 7);
            for (int i = 1; i < upper; i++) {
                sb.append("    at ").append(stack[i].toString()).append('\n');
            }
            LOGGER.info("[DIAG-{}] {} item={} thread={} max={} damageComp={} barWidth={}/13\n{}",
                    n, kind, item, thread, effectiveMax, damageComp, barWidth, sb);
        } else {
            LOGGER.info("[DIAG-{}] {} item={} thread={} max={} damageComp={} barWidth={}/13",
                    n, kind, item, thread, effectiveMax, damageComp, barWidth);
        }
    }
}
