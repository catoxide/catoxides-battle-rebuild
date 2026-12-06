# ContentPack Editor 0.2.4 发布说明

> 本轮主题：**掉落表从「三张平表」重构为「操作树」** ——
> pool/entry 不再靠 `pool_index` 脑内 join；group / alternatives / sequence 显式成操作节点；
> 条件分支（alternatives / sequence）默认不统计概率，改为手动选场景。

## 1. 结构页（新的默认页签）

```
TABLE
└─ DRAW(pool)            rolls 次，每次按 weight 选 1 个候选
   └─ entry
      ├─ ITEM / REF / EMPTY / DYNAMIC / TAG
      └─ ALL / FIRST / UNTIL FAIL   ← 候选集布尔算子，没有 weight
         └─ children …（可递归）
```

- **操作显式化**
  - `ALL`（group）：所有 children 展开成候选，某个 child 失败不影响其它
  - `FIRST`（alternatives）：按条件取第一个贡献的 child，后面的忽略（if / elif）
  - `UNTIL FAIL`（sequence）：按顺序展开，遇到第一个条件失败就停（不是“按顺序掉落”）
  - 三者都在 DRAW 加权抽取之前展开成候选集；DRAW 才是唯一按 weight 选 1 个的地方
- **形状自适应**
  - 全部单条目池 → 槽位列表：chest 的 8 个 include 就是 8 行，不再拆成 8 池 + 8 条目
  - 多条目池 → DRAW 卡片 + 加权条目行（theme / material 的形态）
  - 空表 → 空态 + 0 池提示
- **条件场景**
  - 表里含 `alternatives` / `sequence` 时，统计页默认不输出概率（无法静态计算）
  - 每个条件节点上选场景：`FIRST` 选「第 N 个通过 / 全部失败」，`UNTIL FAIL` 选「通过 0..N 项」
  - 选完后统计只在该场景下成立；未决节点会列在提示里并可一键选中
  - 子表含条件算子时父表停止统计，提供「打开子表」入口（父表不会假装知道子表的分支）
- **检查器**
  - DRAW：rolls / bonus_rolls / conditions / functions
  - 叶子：weight / quality / conditions / functions；item 还有 name、set_count、组件
  - 操作节点：conditions / children，没有 weight
  - 所有节点：复制、删除、上移/下移、加子项
- **折叠**
  - 单 child 的 `ALL` 默认折叠成 child（真实包里 216 个单 child group 不再刷屏）
  - ref 默认折叠，可展开预览（文件边界 + 前 8 项）或跳转
  - 空表 / 空引用 / 条件槽位（P=2%）都有徽标

## 2. 表格页（保留为「原始」高级模式）

- 池 / 条目 / 函数三张表仍然保留，适合批量对照和手改
- `random_chance` 列换成 **conditions** 按钮：
  1.21.1 的真实写法是 `conditions: [{ condition: 'minecraft:random_chance', chance: 0.5 }]`，
  旧 `random_chance` 字段游戏不读；点按钮跳到结构页对应节点编辑
- 统计仍显示单抽概率/每表期望；含条件算子未决时显示「—」而不是假数字

## 3. 统计修正

- `lootStats` 现在读 `conditions.random_chance` 的乘积（真实包大量使用）。
  之前只读旧 `random_chance` 字段，会把 chest 的 2% / 0.1% / 0.5% 稀有槽位算成 100%
- `alternatives` / `sequence` 未决时不再用「取第一个 / 全部相加」的近似冒充精确值；
  场景解析后再算
- 场景选中的分支会去掉该分支自身的 `conditions`，避免 `random_chance` 被乘两次

## 4. 工程

- 新核心模块：`src/core/lootTree.js`（raw-backed AST、形状、结构编辑、条件场景展开、子表条件检测）
- 新测试：`test/lootTree.test.js`（建树/round-trip/形状/结构编辑/条件场景/真实包）
- `test/lootStats.test.js` 增加 conditions 与未建模条件的断言
- 版本 0.2.4
