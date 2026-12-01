// 临时运行时（Rhino，2026-12-01 临时决议）：可升级箱子的合成接管。
// 规则见 design/SCRIPTING_RUNTIME.md（S1–S6）。
// 运行时定下来后：要么迁回 Java（native），要么提升为正式脚本规则。
//
// - 删除所有产出 minecraft:chest 的配方（原版 + 模组）
// - 把所有以 minecraft:chest 为原料的配方改成 sagittarius:chest
// - 标签形式的原料靠 data/c/tags/item/chests/wooden.json 把我们的箱子加进 #c:chests/wooden
recipes.remove('minecraft:chest');
recipes.replaceInput('minecraft:chest', 'sagittarius:chest');
log('sagittarius:chest: chest recipe takeover applied');
