package com.catoxide.catoxidesbattlerebuild.core.ui;

/**
 * 「Curios 自带屏已被内容包接管」的运行时开关（包→core 的纯状态位，同 {@link ScreenPanels}）。
 *
 * <p>用途只有一个：让 core 侧针对 Curios 的两个 mixin（打开键 / 物品栏按钮）有一个可查询的
 * 开关。开关由内容包在初始化时置位（装了包、接了 Curios 才置位）；布局与业务判断都不在这里。
 *
 * <p>mixin 只做「查询 + 提前返回」，机制不落在 core（mixin 纪律第 2 条）。
 * 默认 false = Curios 保持原样（R3）。
 */
public final class CuriosUiGate {

    private static volatile boolean enabled;

    private CuriosUiGate() {
    }

    public static boolean enabled() {
        return enabled;
    }

    public static void setEnabled(boolean value) {
        enabled = value;
    }
}
