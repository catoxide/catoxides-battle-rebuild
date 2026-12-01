package com.catoxide.catoxidesbattlerebuild.mixin.curios;

import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.fml.loading.LoadingModList;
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
 * <p>Curios 是可选的，没装时目标类不存在，Mixin 会在应用期报错。判断必须在
 * <b>mixin 配置准备期</b>就能给出答案：实测（241 客户端日志）这里被调用时
 * {@code ModList.get()} 仍是 null，而 {@link FMLLoader#getLoadingModList()} 已经包含
 * mod 发现阶段扫描到的 jar。旧实现只看 {@code ModList}，于是 Curios 明明装了也得到
 * {@code curiosPresent=false}，两个闸门静默不应用 —— 表现是 Curios 的 G 键和物品栏按钮
 * 一直有效。
 *
 * <p>现在两级判断：{@code ModList} 可用时以它为准（mod 加载后的权威），否则回退到
 * {@link LoadingModList}（发现期即可用）。
 */
public final class CuriosMixinPlugin implements IMixinConfigPlugin {

    private static final Logger LOG = LoggerFactory.getLogger("CatoxidesBattleRebuild/CuriosMixins");
    private static final String CURIOS_MOD_ID = "curios";

    private Boolean curiosPresent;

    @Override
    public void onLoad(String mixinPackage) {
        // 这里不判断：时序不可靠（见类注释）。
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (curiosPresent == null) {
            curiosPresent = isCuriosPresent();
            LOG.info("Curios mixin gate: curiosPresent={} (ModList={})",
                    curiosPresent, ModList.get() != null);
        }
        return curiosPresent;
    }

    private static boolean isCuriosPresent() {
        ModList loaded = ModList.get();
        if (loaded != null) {
            return loaded.isLoaded(CURIOS_MOD_ID);
        }
        // mixin 配置准备期：ModList 还没建好，改查发现阶段的列表（含 jar 里的 mod）。
        LoadingModList discovered = FMLLoader.getLoadingModList();
        return discovered != null && discovered.getModFileById(CURIOS_MOD_ID) != null;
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
