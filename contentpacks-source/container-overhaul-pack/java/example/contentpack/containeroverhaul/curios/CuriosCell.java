package example.contentpack.containeroverhaul.curios;

import net.minecraft.world.item.ItemStack;

/**
 * 功能区里的一格：槽标识 + 该标识下的序号 + 当前物品。
 *
 * <p>是「壳」的唯一数据形状：位置与外观由我们的功能区决定，槽标识 / 数量 / 校验 / 装备副作用
 * 全部来自 Curios 自己的数据（Q6）。点击把它原样回传给服务端，服务端再委托
 * {@code ICuriosItemHandler}。
 */
public record CuriosCell(String identifier, int index, ItemStack stack) {
}
