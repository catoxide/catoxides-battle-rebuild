package example.contentpack.containeroverhaul.client;

import example.contentpack.containeroverhaul.ui.Panel;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;

import java.util.List;

/**
 * 容器屏上的一块自绘 UI。每个部件自己判断「这一屏有没有我」，再交出这一帧的面板声明。
 *
 * <p>部件不直接画：渲染器把全部部件的声明收在一起，统一走「同层同画法合并 → 画框 → 补格底」，
 * 合并规则只有一份，新面板只要按 {@link Panel} 的形状交出来就接进同一套流程。
 *
 * <p>需要挪槽位的部件（浮板）先 {@link #placeSlots} 再 {@link #declare}：格底坐标取自
 * 摆好之后的槽位，两者永远一致。
 */
interface ContainerUiComponent {

    /** 这一屏上现在有没有这个部件。 */
    boolean present(AbstractContainerScreen<?> screen);

    /** 把这一屏的槽位摆到本部件的位置；不挪槽位的部件不用实现。 */
    default void placeSlots(AbstractContainerScreen<?> screen) {
    }

    /**
     * 画在面板下面、原版贴图上面的一层：面板框盖不住的原版残渣（被搬走的合成区）、
     * 以及外框内部留给原版子图的区域。每帧在 {@link #declare} 之前调用。
     */
    default void paintBackdrop(GuiGraphics graphics, AbstractContainerScreen<?> screen) {
    }

    /**
     * 画在面板之上、格底之下的一层：整板现画会把板身涂满，原来铺在板身里的原版子图
     * （合成块的格线 / 箭头）要在这之后补上来，否则会被板身盖掉。
     */
    default void paintOverlay(GuiGraphics graphics, AbstractContainerScreen<?> screen) {
    }

    /** 这一帧要画的面板。 */
    List<Panel> declare(AbstractContainerScreen<?> screen);
}

