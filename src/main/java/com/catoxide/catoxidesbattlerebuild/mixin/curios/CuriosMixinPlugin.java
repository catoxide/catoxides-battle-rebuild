package com.catoxide.catoxidesbattlerebuild.mixin.curios;

import net.neoforged.fml.ModList;
import org.objectweb.asm.tree.ClassNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/**
 * Curios 目标 mixin 的缺席闸门。
 *
 * <p>Curios 是可选的，没装时目标类不存在，Mixin 会在应用期直接报错。
 * 判断必须<b>懒做</b>：{@link #onLoad} 发生在 mixin 配置装载期，那时 {@code ModList}
 * 往往还是 null（mod 发现尚未完成）。早先在 onLoad 缓存结果会导致
 * {@code curiosPresent = false}，两个闸门静默不应用 —— 表现就是 Curios 的 G 键和
 * 物品栏按钮一直有效。
 *
 * <p>现在在 {@link #shouldApplyMixin} 里现查：它只在目标类加载时被调用，
 * 而 Curios 的类加载一定发生在 mod 列表建好之后。
 */
public final class CuriosMixinPlugin implements IMixinConfigPlugin {

    private static final Logger LOG = LoggerFactory.getLogger("CatoxidesBattleRebuild/CuriosMixins");

    private Boolean curiosPresent;

    @Override
    public void onLoad(String mixinPackage) {
        // 这里不判断 ModList：时序不可靠（见类注释）。
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (curiosPresent == null) {
            ModList list = ModList.get();
            curiosPresent = list != null && list.isLoaded("curios");
            LOG.info("Curios mixin gate: curiosPresent={} (ModList={})", curiosPresent, list != null);
        }
        return curiosPresent;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }
}
