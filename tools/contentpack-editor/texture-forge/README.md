# texture-forge —— AI 逐像素物品/方块贴图

把「AI 画一张 16×16 物品图标」变成**可复现的纯函数**：

```
参考贴图（vanilla / 包 / mod jar） ──texture.palette──> 色板
                                                        │
AI 逐像素写 spec（字符画 + 色板） ──validate/report──> 体检（带坐标）
                                                        │
                              render（纯函数） ──> PNG ──> 包 assets/<ns>/textures/<kind>/
                                                        │
                    现有 PNG ──import──> spec（无损） ──┘
```

**核心纪律**：spec 是唯一源（`contentpacks-source/<pack>/textures/<name>.json`），PNG 是派生物。
AI 决定每个像素的颜色和透明度，但产物是**文档**——可 diff、可评审、可回退。不提供「AI 直接吐 PNG」的路径。

---

## 1. spec 契约（schema 1）

```jsonc
{
  "schema": 1,
  "canvas": [16, 16],
  "palette": { ".": null, "0": "#353535", "1": "#585858", "2": "#A8A8A8", "3": "#FFFFFF" },
  "rows": [
    "................",
    ".....000000.....",
    "....01111110....",
    "................"
  ],
  "alpha": "binary",                                  // 可选：binary（默认）/ translucent
  "target": { "namespace": "catoxide", "kind": "item", "name": "iron_plate" },  // 可选：写包落点
  "source": { "texture": "minecraft:item/iron_ingot", "sha1": "…" }             // 可选：色板来源
}
```

| 字段 | 规则 |
|---|---|
| `canvas` | `[宽,高]` 正整数，单边 ≤ 256，总像素 ≤ 65536 |
| `palette` | 键 = 单个可打印字符（不能是空格/`"`/`\`）；值 = `#RRGGBB`、`#RRGGBBAA` 或 `null`（透明） |
| `rows` | 恰好 `高` 条，每条恰好 `宽` 个字符；每个字符必须在 `palette` 里 |
| `alpha` | 默认 `binary`：色板里出现 `0<a<255` 会**报错**并提示改 `translucent`（1.21.1 的 cutout 会把 a≥0.1 压成不透明） |
| `target` | 写包时的默认落点；`kind ∈ {item, block}` |
| `source` | 只做追溯：色板来自哪张图 + 指纹 |

错误示例（都带定位）：

```
spec: rows[3] 长度 15，应为 16
spec: rows[5][7] 符号 "x" 不在 palette 中
spec: palette["5"]=#FFFFFF80 是半透明色，但 alpha="binary"。需要半透明请写 "alpha": "translucent"…
```

---

## 2. CLI（AI 入口，零 Electron）

```bash
cd tools/contentpack-editor

# 抽参考色板（可直接把 hex 抄进 spec）
node cli/editor-cli.js texture palette minecraft:item/iron_ingot --ramp --top 8
node cli/editor-cli.js texture palette demo:item/widget --pack demo-pack   # 包内资源
# 多来源合并成 N 级 ramp + 覆盖缺口报告（缺暗部/亮部/中间调/色阶断层）
node cli/editor-cli.js texture palette --from minecraft:block/obsidian,minecraft:item/amethyst_shard --ramp 8 --gaps --min-count 4

# 派生：形状不变，颜色投到目标色板（不再手抄剪影）
#   --map rank（默认，保序：亮→亮、暗→暗）/ nearest（严格贴色板，可能塌陷）
#   --bias 1.6（>1 压暗：源图亮部占比高时用）
node cli/editor-cli.js texture recolor /tmp/iron.json --from minecraft:block/obsidian,minecraft:item/amethyst_shard --levels 8 --min-count 4 --bias 1.4 --out /tmp/purple.json
node cli/editor-cli.js texture recolor minecraft:item/iron_ingot --from minecraft:block/obsidian --levels 4 --out /tmp/x.json

# 校验 / 体检（不产图）
node cli/editor-cli.js texture validate contentpacks-source/demo-pack/textures/widget.json
node cli/editor-cli.js texture report   contentpacks-source/demo-pack/textures/widget.json --ascii

# 预览（多模态看这里；纯文本模型用 --mode ascii）
node cli/editor-cli.js texture preview /tmp/purple.json --scale 10 --bg checker --mode both

# 渲染 / 写包 / 反推
node cli/editor-cli.js texture render contentpacks-source/demo-pack/textures/widget.json
node cli/editor-cli.js texture write  demo-pack contentpacks-source/demo-pack/textures/widget.json
node cli/editor-cli.js texture import contentpacks-source/demo-pack/assets/demo/textures/item/widget.png --out out/widget.json
node cli/editor-cli.js texture list   demo-pack
```

> **图像反馈是个能力选项**：`texture.preview --mode image|ascii|both`。
> 多模态模型用 `image`/`both`（直接看图）；纯文本模型/CI 用 `ascii`（字符矩阵 + `report` 数字）。
> 两条路都走同一个 spec，产物逐字节相同。

也可走内嵌 HTTP API（编辑器运行时）：`POST /invoke {"cmd":"texture.render","args":{…}}`，
命令名与实现见 `api.js`；CLI 与 HTTP 是同一条代码路径（`editorApi.invoke`）。

---

## 3. AI 的工作循环

1. `texture.palette --from a,b --ramp N --gaps` 拿参考色板，并看**缺什么**（缺暗部就再取一张深色参考）；
2. 有现成参考形状 → `texture.recolor <ref|spec> --from a,b --levels N`（形状保留、颜色投影），不手抄剪影；
3. 否则把色板 + 字符画写成 spec（一张 16×16 ≈ 400–550 B）；
4. `texture.validate` → 错误带 `rows[i][j]`，直接改；
5. `texture.preview --scale 10` → 我（多模态）直接看图；`texture.report --ascii` → 纯文本退化 + 定位；
6. `texture.render` / `texture.write` 落盘；改现有贴图：`texture.import` → spec → 改 → preview。

**定宽字符画是刻意的**：行/列对齐是 AI 能自己检查的东西；**图是主反馈，文本是兜底**。

---

## 3b. 可视化编辑器（子窗口）

入口：顶栏 **🧱 像素贴图**（紧挨模型编辑器）、菜单 **工具 → 像素贴图编辑器**（`Ctrl+Shift+U`），或物品/方块编辑器 → **模型**页签 → **🎨 画贴图**。
画布复用 `model-editor/ui/pixelEditor.js`（画笔/橡皮/填充/吸管/撤销/笔刷/主副色），本模块只做色板、spec 读写与落包。

> 在 DSH 会话里打开时，子窗口会变成页签内的浮层子页（宿主插件把 Electron 主进程装进宿主、IPC 走 HTTP 桥）。
> 如果顶栏点开报「没有注册 IPC 通道 / unknown-channel」：宿主的 CPE 主进程还是旧版本，点页签头的 **重启** 一次即可。
> DSH 里原生文件选择对话框返回取消（宿主限制），参考贴图请直接填 `ns:path`。

| 区域 | 作用 |
|---|---|
| 顶部 | 包 / 类型（物品·方块）/ 名称 / 尺寸 / 新建 / 打开 spec / 保存 spec / 贴到物品 |
| 左侧 | 工具、笔刷大小、撤销重做、缩放、主/副色（`X` 互换，`B/E/G/I` 切工具） |
| 中间 | 16×16 画布（棋盘透明底、像素网格、`16×16 · 24×` 缩放自适应） |
| 右侧 | **暂存与贴图**：目标条目（包内 items/blocks，切换即载入该条目贴图）/ **作品（暂存）**（暂存·打开·导出·删除）/ 贴图库（包内已有 PNG）/ 色板 / 参考贴图取色 |

**作品（暂存）**：画好的贴图先存到 `userData/staging/<包>/textures/<名字>.{json,png,meta.json}`，
**跨会话保留**、不随主窗口「导出」被消费；之后可以反复打开、改、贴给任意条目，或「导出到包」写入
`assets/<ns>/textures/<kind>/<name>.png` + `textures/<name>.json`（导出后草稿才移除）。
适合"画好了但还没决定贴给谁"的场景。

**贴到物品**：写 `assets/<ns>/textures/<kind>/<name>.png`，并把贴图引用回填到打开着的物品/方块编辑器
（模型 → 纹理）。回填只改编辑器表单，不直接改盘上的 `items/*.json`——由你决定点「保存」（暂存草稿）还是「导出原版」（写正式包），
避免和未保存状态互相覆盖。

**多版贴图**：名称改成 `<id>_v2` 这类后缀再保存即可；物品编辑器模型页签的「变体」下拉会列出
`assets/<ns>/textures/<kind>/<id>*.png`，选中即填回纹理字段。

> 从物品编辑器打开时会带上下文（包/命名空间/类型/id/现有贴图）：优先打开 `textures/<id>.json`；
> 没有就 import 现有 PNG（无损）；都没有则新建 16×16。

---

## 3d. GUI / Curios 贴图（`kind = gui`）

GUI 槽位虚影、Curios 槽背景不另开流水线：同一个 spec → 同一个渲染器，只换落点。

```jsonc
"target": { "namespace": "sagittarius", "kind": "gui", "name": "slot/display_ghost" }
```

→ `assets/sagittarius/textures/gui/slot/display_ghost.png`（`texture.write <pack> <spec>` 产出）。

约定（跟着 Curios 的做法）：

- **槽位图标 = 方块图集里的 sprite**，不是按路径直接 blit 的贴图。Curios 自己的空槽图标就是
  `curios:slot/empty_*_slot`（`CurioSlot#getNoItemIcon`），所以我们也注册进 `minecraft:blocks` 图集：

  ```jsonc
  // assets/minecraft/atlases/blocks.json  ← 必须放 minecraft 命名空间
  { "sources": [ { "type": "single", "resource": "sagittarius:gui/slot/display_ghost" } ] }
  ```

  为什么是 `minecraft`：`SpriteSourceList.load` 用 `ATLAS_INFO_CONVERTER.idToFile(atlasId)`
  只按 `minecraft:atlases/blocks.json` 取，然后把**所有资源包里的同一路径**用 `getResourceStack`
  依次解析、`addAll` 合并。所以放 `assets/sagittarius/atlases/blocks.json` 根本不会被读（会得到
  紫黑缺图），放 `minecraft` 命名空间才是"追加到原版 sources"。
- 贴图本体仍然由本流水线产出：`kind=gui` → `assets/<ns>/textures/gui/...png`；
  画成 16×16、纯白 `#FFFFFF` + 透明底，颜色/透明度由 Java 侧给。
- Java 画法（sprite 重载，和 `CuriosAreaRenderer` 一致）：

  ```java
  TextureAtlasSprite sprite = Minecraft.getInstance()
          .getTextureAtlas(InventoryMenu.BLOCK_ATLAS)
          .apply(ResourceLocation.fromNamespaceAndPath("sagittarius", "gui/slot/display_ghost"));
  graphics.setColor(1f, 1f, 1f, 0.35f);
  graphics.blit(x, y, 0, 16, 16, sprite);
  graphics.setColor(1f, 1f, 1f, 1f);
  ```

- **参考取色**可以直接吃模组 jar 里的贴图（Curios 的空槽图标：
  `texture palette curios:slot/empty_ring_slot`），但只用来取色/对位，不整块复制。

**槽位接入口**：菜单里用 `SlotHint(slot, spriteId)` 声明"这个槽空着时画哪个图集 sprite"，屏幕只遍历
`slotHints()`，不写死任何槽（见 `UpgradableChestMenu` / `UpgradableChestScreen`）。
以后加 Curios 槽 = 往 `slotHints()` 加一条。

> 若 `texture write` 报 `target.kind 只能是 item / block`：说明 CLI 连到了**旧版本正在运行的**
> CPE/宿主实例（HTTP 模式）；在 DSH 侧栏重启 CPE，或临时移走 `logs/contentpack-editor/api.json` 再跑。

---

## 4. 1.21.1 的接收格式（已按源码核对）

| `render_type`（方块模型 JSON） | 片元规则 | 半透明带色像素的实际结果 |
|---|---|---|
| `solid`（默认） | 无 alpha 测试、无混合 | alpha 被忽略：a=0 的像素按自己的 RGB 画 |
| `cutout` | `if (a < 0.1) discard` | a<0.1 消失，a≥0.1 压成完全不透明 |
| `cutout_mipped` | `if (a < 0.5) discard` + mipmap | 阈值 0.5；远处细边会缩水 |
| `translucent` | 混合 `SRC_ALPHA, ONE_MINUS_SRC_ALPHA` | 真半透明可用；代价是排序/写深度 |

- **纯物品**（`item/generated`）1.21.1 一律走 translucent 路径 → 半透明直接生效，不用声明。
- **方块物品**跟随方块的 `render_type`。
- 贴图必须落在 `textures/block/**` 或 `textures/item/**`：1.21.1 的 blocks 图集只收这两个目录，
  自造 `textures/custom/x.png` 再引用 `ns:custom/x` 会**紫黑格**。
- PNG RGBA8、直通 alpha（不要预乘）；16/32 这类 2 的幂最稳（非 2 的幂会让 mip 层打折）。

`render_type` 由「导出原版」按 `material.transparent` / spec 的 `alpha` 写进方块模型（P1 接线）。

---

## 5. 模块

| 文件 | 职责 | 域 |
|---|---|---|
| `core/color.js` | 颜色解析 + Oklab 距离 | 纯函数 |
| `core/spec.js` | spec 解析 + 响亮校验 | 纯函数 |
| `core/render.js` | spec → RGBA（确定性） | 纯函数 |
| `core/report.js` | 体检指标（带坐标） | 纯函数 |
| `core/palette.js` | 参考贴图 → 色板（频次 / ramp） | 纯函数 |
| `core/import.js` | RGBA → spec（无损往返，>62 色报错） | 纯函数 |
| `source.js` | 贴图解析与解码（vanilla/包/数据包/mod jar） | Node |
| `io.js` | spec 读写 / 写包 PNG / 包路径防越界 | Node |
| `api.js` | `texture.*` 命令（挂进 editorApi） | Node |
| `ui/index.html` + `ui/app.js` | 像素贴图子窗口（画布/色板/spec/贴到物品） | 浏览器 |

`core/` 铁律：零 DOM、零 Electron；PNG 编解码复用 `../texture-editor/core/png.js`（不复制第二份）。

```bash
node texture-forge/test/spec.test.js
node texture-forge/test/render.test.js
node texture-forge/test/report.test.js
node texture-forge/test/api.test.js
```

---

## 6. 边界（当前不做）

- 自动量化 / 抖动生成（import 超过 62 色直接报错，不偷偷降质）；
- 学习式修复、CNN 打分（见对话结论：可定位的确定性指标优先）；
- 动画贴图（`.mcmeta`）；
- UI 子窗口（P1；core 已按浏览器可跑的形状写）。
