# loot-normalize — 掉落表归一化 / 检查

2026-12-07 对 `contentpacks-source/sagittarius-pack` 做了一次归一化，脚本留在这里防止旧表回潮。

## 判定标准（“不符合理念的旧表”）

| 类别 | 例子 | 处理 |
|---|---|---|
| 空表（0 池） | `standard/template`、`unique/*` | 移到 `legacy/loot_table/`，删除所有指向它的 ref |
| 旧 KJS 枪蓝图 | `blueprint/bolt|drill|frame|mold/*`（指向 `kubejs:*_blueprint`） | 移到 `legacy/loot_table/` |
| 单 child `group` | `material/*_treasure` 里 216 个包一个 item 的 group | 展开成 child（有 conditions 的 group 保留） |
| 默认字段 | `weight:1`、`quality:0`、`bonus_rolls:0`、空 conditions/functions | 删除，减少噪声 |
| 空 ref 上的函数 | `standard/template` 上的 `set_count` | 随 ref 一起删除（本来就是空操作） |
| 缺 `type` 的 number provider | `rolls:{min,max}`、`count:{min,max}`、`levels:{min,max}` | 补 `"type":"minecraft:uniform"`（1.21.1 codec 要求；旧生成器漏了 322 处） |

## T6

T6 是保留档位，不归档。没有现成 T6 内容时按 T5 复制：

```powershell
node tools/loot-normalize/copy-t6.mjs          # 生成 material/t6_* 和 chests/*_x_t6_*
node tools/loot-normalize/copy-t6.mjs --force  # T6 已存在时覆盖
```

- `material/t6_basic|t6_loot|t6_treasure` ← T5 同名表，`random_sequence` 改成 T6。
- `chests/<theme>_x_t6_<variant>` ← T5 同名表（6 主题 × 3 变体），material 引用改成 `material/t6_*`。
- blueprint 仍用 `blueprint/t5`（现有最高档）；T6 unique 暂不建空表。

## 不动的

- 宝箱的「一个 include 一个池」结构：这是原版语义（一个池只抽一个候选，保底多件必须多池）。
- `theme/*` 的加权清单、`material/t*/blueprint/t*` 的实际权重、`conditions` 的概率。
- `blueprint/t1..t5` 的科技点兑换券池（现行系统，不是旧 KJS 蓝图）。

## 用法

```powershell
# 只检查（CI/提交前）
node tools/loot-normalize/normalize.mjs --check

# 看这次会做什么（不写盘）
node tools/loot-normalize/normalize.mjs

# 执行（会移动旧表到 legacy/、改写剩余表）
node tools/loot-normalize/normalize.mjs --apply
```

默认根目录是 `contentpacks-source/sagittarius-pack`；可以传一个位置参数覆盖。

## 回归保护

`--check` 会拒绝：

- 空表（0 池）
- 指向不存在 / 空表的 `loot_table` ref
- 无 conditions/functions 的单 child `group`
- `weight` 不是 >=1 的整数、`quality` 不是 >=0 的整数
- 带 `min`/`max` 却没有 `type` 的 number provider
- `kubejs:*` 旧物品名

`--apply` 在写盘前会对**所有保留的根表**做一次 `lootStats` 期望分布快照，迁移后必须完全一致
（空 ref 与单 child group 都是 0 贡献；如果不一致会直接报错、不写盘）。

## treasure 总表补 theme / 眼睛

`cold_x_t0_treasure` 这类 treasure 总表此前漏了 theme；T0-T3 也没有眼睛。单独脚本：

```powershell
node tools/loot-normalize/add-treasure-theme-eye.mjs          # dry-run
node tools/loot-normalize/add-treasure-theme-eye.mjs --apply
```

- 42 张 `chests/<theme>_x_t<tier>_treasure.json` 都补 `theme/<theme>`（放在最前）；
- T0-T3 且该 theme 有 `eye/<theme>` 的，补一个 0.1% 的 `eye/<theme>` 池（沿用 T4 的概率）；
- T4-T6 本来就有眼睛，不重复加；
- `end` 没有 `eye/end` 表，只补 theme，不凭空造眼睛。

## 本次结果（2026-12-07）


- 原表 186 张；归档 40 张（20 空表 + 20 旧 KJS 蓝图）
- T6 按 T5 新建 21 张（3 material + 18 chests）→ 最终 **165** 张
- 删除空表 ref 162 条（连带 162 个空池）
- 展开单 child group 216 个
- 删除默认字段 529 个
- 补齐 number provider `type` 322 处
- treasure 总表：42 张补 theme，T0-T3 补 eye 20 张（0.1%）
- 保留根表的期望分布差异：**0**
- `--check`：0 问题
