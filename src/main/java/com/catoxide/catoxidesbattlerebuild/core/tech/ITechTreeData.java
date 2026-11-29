package com.catoxide.catoxidesbattlerebuild.core.tech;

/**
 * 科技树数据源 —— 数据包提供、科技树包消费。
 *
 * <p>实现方只负责返回 {@code techs/tree.json} 的原文；解析、自检与运行期状态
 * 仍归科技树包（{@code TechTreeLoader}）。接口住 core 是为了跨包同一个 Class 对象，
 * 见 {@link com.catoxide.catoxidesbattlerebuild.core.contentpack.Capability}。
 */
public interface ITechTreeData {

    /** @return 树 JSON 原文；{@code null} 表示本包没有提供数据 */
    String json();
}