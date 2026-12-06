# ContentPack Editor 0.2.3 发布说明

> 本轮主题：**掉落表从「能改 JSON」升级为「能算概率、能看分布、能包池子」**
> + 物品 **数据组件（DataComponents）** 预览与编辑（1.21.1 已无 Item NBT）。

## 1. 掉落表统计（新页签）

- **精确有理数**：概率/期望用 BigInt 分数计算，显示时才转百分比；`1/3` 不会再变成
  `0.333333 × 3 = 0.999999`。条目行直接给出「单抽概率 + 分数」与「每表期望」。
- **整体期望分布**：`rolls`（含 `{min,max,uniform}`、`bonus_rolls`）、`random_chance`、
  `set_count`（默认 `add:false`，与 1.21.1 一致）、`empty` 占权重、`group` 展开语义、
  `loot_table` 子池递归（最多 300 文件 / 深度 8，缺失/成环会点名）。
- **图**：饼图（期望产出分布）、横向条形（单抽概率 Top）、竖向条形（每表期望数量），
  纯 SVG，不引第三方库；另有物品期望清单与统计提示。
- **防小数 / 权重整数化**：原版 `weight` 是 `int`，小数会让数据包加载失败。工具按 LCM 把
  池内权重放大成整数再 GCD 约分，比例不变；非整数权重在表格里标黄并进提示列表。
- **批量添加**：一行一个物品，可选权重与数量（`id 5 12-16`、`id*16`、`id | 5 | 12-16`）。

## 2. 池包池：自动封装

- **🧩 新建嵌套池**：自动建一张子表并往当前池塞 `minecraft:loot_table` 条目。
- **⤵ 封装为子池**：把选中条目（含函数/children）搬进新文件，原位换成引用；
  概率与期望不变。
- 跳到不存在的子池时，提示直接创建空表。
- 新增「按权重排序」与 `group children` JSON 编辑。

## 3. 物品数据组件（新页签）

- 物品栏预览：自定义名称（颜色/斜体）、描述、附魔、数量、耐久 / `custom_data` 徽标。
- 名称 / 描述 / 数量 / 任意组件增删改；`custom_name`、`lore`、`custom_data` 写进
  `set_name` / `set_lore` / `set_custom_data`，其余写 `set_components`。
- 旧 `minecraft:set_nbt` 检测 + 一键迁移：`display.Name/Lore`、`Damage`、`Unbreakable`、
  `Enchantments`、`CustomModelData` → 组件；未知键收进 `minecraft:custom_data`。

## 4. 工程

- 新模块：`src/core/lootStats.js`、`src/core/itemComponents.js`、`src/core/charts.js`、
  `src/lib/uiKit.js`。
- 新契约测试：`test/lootStats.test.js`、`test/itemComponents.test.js`、`test/charts.test.js`
  （真实包 201 张掉落表全量统计不抛异常）。
- 顺手修了 `noBrowserPrompt.test.js` 在 Windows/CRLF 下的假阳性（`src/lib` 没被跳过、
  注释里的 `prompt()` 被当成调用）。
