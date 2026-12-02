// 浮板的机械校验：贴图 ↔ spec ↔ Java 常量 三者对齐。
//
// 用法：node ui-specs/verify-alignment.mjs
// 失败退出码 1。改动 spec / 面板常量 / 渲染器后跑一次；也算一次「PNG 没被手改」的检查。
//
// 依赖 texture-editor 的 core（纯 Node），不启动 Electron、不需要原版 jar。

import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { execFileSync } from 'node:child_process';
import { createRequire } from 'node:module';
import { fileURLToPath } from 'node:url';

const require = createRequire(import.meta.url);
const here = path.dirname(fileURLToPath(import.meta.url));
const packRoot = path.resolve(here, '..');
const repoRoot = path.resolve(packRoot, '..', '..');
const editorRoot = path.join(repoRoot, 'tools', 'contentpack-editor', 'texture-editor');
const png = require(path.join(editorRoot, 'core', 'png.js'));
const libRoot = path.join(editorRoot, 'library', 'vanilla-1.21.1');
const spriteDir = path.join(packRoot, 'assets', 'container-overhaul-pack', 'textures', 'gui');
const javaRoot = path.join(packRoot, 'java', 'example', 'contentpack', 'containeroverhaul');

const SLOT = 18;
const failures = [];
let checks = 0;

function check(ok, message) {
  checks++;
  if (!ok) failures.push(message);
}

function readJson(p) {
  return JSON.parse(fs.readFileSync(p, 'utf8'));
}

function readJava(rel) {
  return fs.readFileSync(path.join(javaRoot, rel), 'utf8');
}

/**
 * 解出源码里所有 `static final int NAME = <整数表达式>;`。
 * 表达式只允许 `+ * ( )` 和已声明的常量名 —— 面板常量是推导出来的（`ROW_INSET * 2 + ...`），
 * 只认字面量会漏掉真正的值。
 */
function javaConstants(source, where) {
  const raw = new Map();
  const re = /static\s+final\s+int\s+([A-Za-z_]\w*)\s*=\s*([^;]+);/g;
  let m;
  while ((m = re.exec(source)) !== null) {
    raw.set(m[1], m[2].trim());
  }
  const values = new Map();
  const resolve = (name) => {
    if (values.has(name)) return values.get(name);
    if (!raw.has(name)) throw new Error(`${where}: 缺少常量 ${name}`);
    const expr = raw.get(name);
    if (!/^[\w\s+*()]+$/.test(expr)) {
      throw new Error(`${where}: 常量 ${name} 不是纯整数表达式: ${expr}`);
    }
    const substituted = expr.replace(/[A-Za-z_]\w*/g, (id) => {
      if (id === name) throw new Error(`${where}: 常量 ${name} 自引用`);
      return String(resolve(id));
    });
    const value = Number(Function(`"use strict"; return (${substituted});`)());
    if (!Number.isInteger(value)) throw new Error(`${where}: 常量 ${name} 解析结果不是整数: ${value}`);
    values.set(name, value);
    return value;
  };
  return resolve;
}

function layer(spec, id) {
  const found = spec.layers.find((l) => l.id === id);
  if (!found) throw new Error(`${spec.name}: 缺少图层 ${id}`);
  return found;
}

const slotSprite = png.decode(fs.readFileSync(path.join(libRoot, 'sprites', 'slot.png')));
check(slotSprite.width === SLOT && slotSprite.height === SLOT, '元素库 slot 精灵不是 18×18');

// 运行时格底：包内的 slot.png 必须就是原版 slot 精灵（逐像素），并且由 spec 生成。
const packSlotPath = path.join(spriteDir, 'slot.png');
const packSlotSpecPath = path.join(here, 'slot.json');
check(fs.existsSync(packSlotSpecPath), 'slot: 缺少 spec slot.json');
check(fs.existsSync(packSlotPath), 'slot: 缺少运行时格底贴图 slot.png');
if (fs.existsSync(packSlotSpecPath) && fs.existsSync(packSlotPath)) {
  const packSlot = png.decode(fs.readFileSync(packSlotPath));
  check(packSlot.width === SLOT && packSlot.height === SLOT,
    `slot: 运行时格底 ${packSlot.width}×${packSlot.height} ≠ ${SLOT}×${SLOT}`);
  let same = packSlot.width === slotSprite.width && packSlot.height === slotSprite.height;
  for (let i = 0; same && i < slotSprite.data.length; i++) {
    same = packSlot.data[i] === slotSprite.data[i];
  }
  check(same, 'slot: 运行时格底与原版 slot 精灵不是逐像素一致');
  checkReproducible('slot', packSlotSpecPath, packSlotPath);
}

// ---------- 运行时面板：panel_skin 九宫格 + 原版 slot 现拼，必须还原整板 ----------

const skinPath = path.join(spriteDir, 'panel_skin.png');
const skinSpecPath = path.join(here, 'panel_skin.json');
/** 九宫格角边长（元素库 panel.cornerSize / PanelPainter.CORNER）。 */
const CORNER = 4;

/**
 * 用 16×16 的 panel_skin 按九宫格拼出 w×h 的面板，算法与 PanelPainter 的九次 blit 相同：
 * 四角 1:1、四边沿一个方向最近邻复制、中心填充。
 */
function nineSlice(skin, w, h, corner, size) {
  const out = new Uint8Array(w * h * 4);
  const put = (x, y, sx, sy) => {
    const src = (sy * size + sx) * 4;
    const dst = (y * w + x) * 4;
    for (let k = 0; k < 4; k++) out[dst + k] = skin.data[src + k];
  };
  const far = size - corner;
  for (let j = 0; j < corner; j++) {
    for (let i = 0; i < corner; i++) {
      put(i, j, i, j);
      put(w - corner + i, j, far + i, j);
      put(i, h - corner + j, i, far + j);
      put(w - corner + i, h - corner + j, far + i, far + j);
    }
  }
  for (let x = corner; x < w - corner; x++) {
    for (let j = 0; j < corner; j++) {
      put(x, j, corner, j);
      put(x, h - corner + j, corner, far + j);
    }
  }
  for (let y = corner; y < h - corner; y++) {
    for (let i = 0; i < corner; i++) {
      put(i, y, i, corner);
      put(w - corner + i, y, far + i, corner);
    }
  }
  for (let y = corner; y < h - corner; y++) {
    for (let x = corner; x < w - corner; x++) put(x, y, corner, corner);
  }
  return out;
}

/** 运行时画出来的整板（面板 + 原版 slot 格）= 已提交的 board_N.png？ */
function checkRuntimeRebuild(skin, pngName, spec, img, corner, size) {
  const w = img.width;
  const h = img.height;
  const rebuilt = nineSlice(skin, w, h, corner, size);
  for (const grid of spec.layers.filter((l) => l.type === 'grid')) {
    for (let row = 0; row < grid.rows; row++) {
      for (let col = 0; col < grid.cols; col++) {
        const ox = grid.origin[0] + col * grid.pitch;
        const oy = grid.origin[1] + row * grid.pitch;
        for (let j = 0; j < slotSprite.height; j++) {
          for (let i = 0; i < slotSprite.width; i++) {
            const s = (j * slotSprite.width + i) * 4;
            const d = ((oy + j) * w + ox + i) * 4;
            for (let k = 0; k < 4; k++) rebuilt[d + k] = slotSprite.data[s + k];
          }
        }
      }
    }
  }
  let mismatch = 0;
  let first = null;
  for (let i = 0; i < rebuilt.length; i += 4) {
    if (rebuilt[i] !== img.data[i] || rebuilt[i + 1] !== img.data[i + 1]
      || rebuilt[i + 2] !== img.data[i + 2] || rebuilt[i + 3] !== img.data[i + 3]) {
      mismatch++;
      if (!first) first = [(i / 4) % w, Math.floor(i / 4 / w)];
    }
  }
  check(mismatch === 0,
    `${pngName}: 用 panel_skin 现拼的结果与整板差 ${mismatch}px（首个 ${first}）—— 运行时会画错`);
}

let skinImage = null;

/** 运行时面板贴图：16×16 九宫格源图，已提交的内容必须等于 spec 渲染结果。 */
function loadSkin() {
  if (skinImage) return skinImage;
  check(fs.existsSync(skinSpecPath), 'panel_skin: 缺少 spec panel_skin.json');
  check(fs.existsSync(skinPath), 'panel_skin: 缺少生成贴图 panel_skin.png');
  if (!fs.existsSync(skinSpecPath) || !fs.existsSync(skinPath)) return null;
  skinImage = png.decode(fs.readFileSync(skinPath));
  check(skinImage.width === CORNER * 4 && skinImage.height === CORNER * 4,
    `panel_skin: 运行时贴图应为 ${CORNER * 4}×${CORNER * 4}，实际 ${skinImage.width}×${skinImage.height}`);
  checkReproducible('panel_skin', skinSpecPath, skinPath);
  return skinImage;
}

/** 已提交的 PNG 必须等于 spec 现渲染的结果（防止手改 PNG）。 */
function checkReproducible(name, specPath, pngPath) {
  const tmp = path.join(os.tmpdir(), `verify-${name}-${process.pid}.png`);
  try {
    execFileSync('node', [path.join(editorRoot, 'cli.js'), 'render', specPath, tmp], { stdio: 'pipe' });
    const rendered = fs.readFileSync(tmp);
    const committed = fs.readFileSync(pngPath);
    check(rendered.equals(committed), `${name}: 已提交 PNG 与 spec 渲染结果不一致（手改过？重跑 render）`);
  } finally {
    fs.rmSync(tmp, { force: true });
  }
}

/**
 * 非 256×256 的贴图不能走 7 参 blit：该重载隐含 textureWidth/Height = 256，
 * UV 只覆盖图的 256/W、256/H 比例的区域，像素被拉长。整板是 1:1 画，
 * 调用宽高必须同时等于贴图宽高。
 */
function verifyBlits(screenName, source, expected) {
  const calls = source.match(/\.blit\([^()]*\)/g) ?? [];
  check(calls.length === expected, `${screenName}: blit 调用应为 ${expected} 次，实际 ${calls.length} 次`);
  for (const call of calls) {
    const args = call.slice(call.indexOf('(') + 1, -1).split(',').map((s) => s.trim());
    check(args.length === 9, `${screenName}: blit 应为 9 参（显式贴图尺寸），实际 ${args.length} 参`);
    if (args.length === 9) {
      check(args[5] === 'width' && args[6] === 'height' &&
        args[7] === 'width' && args[8] === 'height',
        `${screenName}: 整板不是 1:1 画（绘制 ${args[5]}×${args[6]}，贴图 ${args[7]}×${args[8]}）`);
    }
  }
}

// ---------- 整板：board_N.json = N 行各一张，边框与格子都烘进图里 ----------

/** 渲染图在 (x,y) 起 18×18 是否逐像素等于原版 slot 精灵（精灵须不透明）。 */
function spriteEquals(img, sprite, x, y) {
  for (let j = 0; j < sprite.height; j++) {
    for (let i = 0; i < sprite.width; i++) {
      const a = ((y + j) * img.width + x + i) * 4;
      const b = (j * sprite.width + i) * 4;
      for (let k = 0; k < 4; k++) {
        if (img.data[a + k] !== sprite.data[b + k]) return false;
      }
    }
  }
  return true;
}

function checkBoard(specFile, pngName, rows, geom) {
  const specPath = path.join(here, specFile);
  const pngPath = path.join(spriteDir, pngName);
  check(fs.existsSync(specPath), `${pngName}: 缺少 spec ${specFile}`);
  check(fs.existsSync(pngPath), `${pngName}: 缺少生成贴图 ${pngName}`);
  if (!fs.existsSync(specPath) || !fs.existsSync(pngPath)) return;

  const { width, height, cols, inset, rowPitch, slotPitch, hotbarGap } = geom;
  const spec = readJson(specPath);
  const img = png.decode(fs.readFileSync(pngPath));
  check(spec.canvas[0] === width && spec.canvas[1] === height,
    `${pngName}: canvas ${spec.canvas.join('×')} ≠ Java ${width}×${height}`);
  check(img.width === width && img.height === height,
    `${pngName}: PNG ${img.width}×${img.height} ≠ Java ${width}×${height}`);
  checkReproducible(pngName, specPath, pngPath);

  const panel = layer(spec, 'panel');
  check(panel.type === 'nine_slice' && panel.rect.join(',') === `0,0,${width},${height}`,
    `${pngName}/panel: nine_slice rect ${panel.rect} ≠ [0,0,${width},${height}]`);

  const grids = spec.layers.filter((l) => l.type === 'grid');
  check(grids.length === rows, `${pngName}: 应只有 ${rows} 行格子，实际 ${grids.length}`);
  for (let row = 0; row < rows; row++) {
    const g = layer(spec, `row_${row}`);
    // spec 行号自上而下；最底一行是快捷栏，只有它让开 hotbarGap。
    const gap = row === rows - 1 ? hotbarGap : 0;
    const expected = [inset, inset + row * rowPitch + gap];
    check(g.stamp === 'vanilla/slot', `${pngName}/row_${row}: stamp 不是 vanilla/slot`);
    check(g.origin.join(',') === expected.join(','),
      `${pngName}/row_${row}: origin ${g.origin} ≠ ${expected}`);
    check(g.pitch === slotPitch, `${pngName}/row_${row}: pitch ${g.pitch} ≠ ${slotPitch}`);
    check(g.cols === cols, `${pngName}/row_${row}: cols ${g.cols} ≠ ${cols}`);
    check(g.rows === 1, `${pngName}/row_${row}: rows ${g.rows} ≠ 1`);
    // 格子必须真的烘进图里：这一格的像素应与元素库 slot 精灵逐像素一致。
    check(spriteEquals(img, slotSprite, expected[0], expected[1]),
      `${pngName}/row_${row}: (${expected}) 处不是原版 slot 像素（格子没烘进整板？）`);
  }

  // 运行时不读这张整板：它按 panel_skin 九宫格现拼 + 原版 slot 现画。
  // 两者必须逐像素一致，否则「烘出来的样子」和「玩家看到的样子」会分家。
  const skin = loadSkin();
  if (skin) checkRuntimeRebuild(skin, pngName, spec, img, CORNER, skin.width);
}

function verifyBoards() {
  const side = readJava(path.join('ui', 'SidePanel.java'));
  const c = javaConstants(side, 'SidePanel.java');
  const width = c('ROW_WIDTH');
  const pitch = c('SLOT_PITCH');
  const inset = c('ROW_INSET');
  const cols = c('ROW_SLOTS');
  const rowPitch = c('ROW_PITCH');
  const hotbarGap = c('HOTBAR_GAP');
  const maxRows = c('BACKPACK_ROWS') + 1;

  check(width === inset * 2 + cols * pitch,
    `board: Java ROW_WIDTH=${width} ≠ ROW_INSET*2+ROW_SLOTS*SLOT_PITCH=${inset * 2 + cols * pitch}`);
  // 背包行要和原版一样紧贴：行距就是格子边距 18，不是「18 + 上下内边距」。
  check(rowPitch === pitch,
    `board: ROW_PITCH=${rowPitch} ≠ SLOT_PITCH=${pitch}（行与行要按原版紧贴）`);
  // 快捷栏单独让开：原版快捷栏 142、主栏底行 120 —— 差值 22 = 18 + 4。
  check(hotbarGap === 4,
    `board: HOTBAR_GAP=${hotbarGap} ≠ 4（原版快捷栏 142 - 主栏底行 120 - 行距 18）`);
  check(maxRows === 5, `board: 板应最多 5 行（快捷栏 + 4 行背包），实际 ${maxRows}`);

  // 运行时 skin 与整板必须都走元素库的原版色板：spec 不写 tokens，换色只在库一处。
  for (const spec of ['panel_skin', ...[1, 2, 3, 4, 5].map((n) => `board_${n}`)]) {
    check(!('tokens' in readJson(path.join(here, `${spec}.json`))),
      `${spec}: spec 还带着 tokens（面板色板应统一继承元素库原版 roles）`);
  }

  for (let rows = 1; rows <= maxRows; rows++) {
    const gap = rows > 1 ? hotbarGap : 0;
    checkBoard(`board_${rows}.json`, `board_${rows}.png`, rows,
      { width, height: rows * rowPitch + gap + inset * 2, cols, inset, rowPitch,
        slotPitch: pitch, hotbarGap: gap });
  }
  check(!fs.existsSync(path.join(here, `board_${maxRows + 1}.json`)),
    `board: 多出第 ${maxRows + 1} 行 spec（BACKPACK_ROWS+1=${maxRows}）`);
  // 4 格升级板已迁到 Curios 扩容件（Q9）：贴图与 spec 都不该再留在包里。
  check(!fs.existsSync(path.join(here, 'upgrade.json'))
    && !fs.existsSync(path.join(spriteDir, 'upgrade.png')),
    'board: 4 格升级板的 upgrade.json / upgrade.png 还在（板已删除）');

  const lib = readJson(path.join(libRoot, 'elements.json'));
  check(lib.sprites.slot.size[0] === SLOT && lib.sprites.slot.size[1] === SLOT,
    `board: 元素库 slot 精灵不是 ${SLOT}×${SLOT}`);

  const normalized = side.replace(/\s+/g, ' ');
  // 槽位比格点右下各 1px（原版 renderSlot 画在 slot.x-1）；固定写法，抓回来防手改。
  check(normalized.includes('boardX(guiWidth) + ROW_INSET + 1 + (containerSlot % ROW_SLOTS) * SLOT_PITCH'),
    'board: SidePanel.slotX 的列坐标不再是「板 x + 格点 + 1」');
  check(normalized.includes('return hotbarY - row * ROW_PITCH - (row > 0 ? HOTBAR_GAP : 0) + 1;'),
    'board: SidePanel.slotY 不再是「快捷栏行 - 行号×ROW_PITCH - 快捷栏缝 + 1」');
  check(normalized.includes('return (containerSlot - ROW_SLOTS) / ROW_SLOTS + 1;'),
    'board: SidePanel.slotRow 不再是「(格号-9)/9+1」');
  check(normalized.includes('return hotbarY - (rows - 1) * ROW_PITCH - (rows > 1 ? HOTBAR_GAP : 0) - ROW_INSET;'),
    'board: SidePanel.boardY 不再是「快捷栏行 - (行数-1)×ROW_PITCH - 快捷栏缝 - 内边距」');
  check(normalized.includes('return rows * ROW_PITCH + (rows > 1 ? HOTBAR_GAP : 0) + ROW_INSET * 2;'),
    'board: SidePanel.boardHeight 不再是「行数×ROW_PITCH + 快捷栏缝 + 上下内边距」');
}

// ---------- 运行时面板：合并 + 现画 + 截底 ----------

function verifyPanels() {
  const skin = readJava(path.join('client', 'PanelPainter.java'));
  const pc = javaConstants(skin, 'PanelPainter.java');
  check(pc('CORNER') === CORNER,
    `painter: 九宫格角 ${pc('CORNER')} ≠ 元素库 cornerSize ${CORNER}`);
  check(pc('TEXTURE') === CORNER * 4,
    `painter: 贴着图宽 ${pc('TEXTURE')} ≠ ${CORNER * 4}（16×16 四角各 4px，边/心各 1px）`);
  check(skin.includes('textures/gui/panel_skin.png'),
    'painter: 没引用运行时面板贴图 panel_skin.png');
  // 九宫格必须九次 blit：四角 + 四边 + 心。少一次就是某块没画（角/边缺失）。
  // 只数 paint() 方法体：paintBody 复用同一个 blit 助手，算进来会多出一次。
  const nineStart = skin.indexOf('static void paint(GuiGraphics graphics, PanelCover.Cover cover)');
  const nineEnd = skin.indexOf('static void paintBody(');
  const nineSection = nineStart >= 0 && nineEnd > nineStart ? skin.slice(nineStart, nineEnd) : '';
  check((nineSection.match(/blit\(graphics,/g) ?? []).length === 9,
    'painter: 九宫格应是九次 blit（四角 + 四边 + 心）');
  // 画什么由覆盖计划决定：painter 只执行计划，不再认识 Panel / mode（外框留白归求解）。
  check(skin.includes('paint(GuiGraphics graphics, PanelCover.Cover cover)'),
    'painter: 没按求解好的覆盖计划画（paint(GuiGraphics, Cover)）');
  check(skin.includes('for (UiRect fill : PanelCover.filled(rect, CORNER, cover.holes()))'),
    'painter: 板身没按「内缩 + 挖掉留白洞」的矩形填');
  // 拉伸条守住 2×corner：小到放不下时只画四角，不画负尺寸。
  check(skin.includes('if (height > CORNER * 2)') && skin.includes('if (width > CORNER * 2)'),
    'painter: 拉伸条没按 2×corner 守门（小板会画负尺寸）');
  // 块的取样来源：板身取 1×1 心、四边取拉伸条、四角取 4×4 角。
  check(skin.includes('CORNER, CORNER, 1, 1'), 'painter: 板身不是取 skin 中心 1×1');
  check(skin.includes('TEXTURE - CORNER, 0, CORNER, CORNER')
    && skin.includes('0, TEXTURE - CORNER, CORNER, CORNER'),
    'painter: 角块不是取 skin 的 4×4 角');
  check(!skin.includes('Panel.Mode'),
    'painter: 还在按 Panel.mode 分支（FRAME 留白应归覆盖求解）');

  // 覆盖求解：纯逻辑（离线自检能跑），输入合并组、输出「一块大面板」的覆盖矩形 + 洞 + 格底。
  check(!fs.existsSync(path.join(here, '..', 'java', 'example', 'contentpack',
    'containeroverhaul', 'ui', 'PanelSilhouette.java')),
    'cover: 已废弃的凹形轮廓求解 PanelSilhouette.java 还在');
  const cover = readJava(path.join('ui', 'PanelCover.java'));
  check(!cover.includes('net.minecraft'),
    'cover: 覆盖求解引入了 MC 类（离线自检跑不了）');
  check(cover.includes('public static Cover solve(PanelMerge.Group group, int corner)'),
    'cover: 没有「合并组 → 覆盖」的求解入口');
  check(cover.includes('record Cover(UiRect rect, List<UiRect> holes, List<UiRect> cells)'),
    'cover: 覆盖没带留白洞与格底（格底要跟面板一起交出来）');
  check(cover.includes('group.bounds()'),
    'cover: 没取「唯一最小覆盖矩形」（合并结果必须是一块凸面板）');
  check(cover.includes('group.holes(corner)'),
    'cover: 外框的内部留白没从可画区域里挖掉（FRAME 会盖住原版贴图）');
  check(cover.includes('public static List<UiRect> filled(UiRect rect, int corner, List<UiRect> holes)')
    && cover.includes('subtract('),
    'cover: 板身没按「覆盖矩形内缩后逐洞切分」（洞边会被涂掉或留缝）');
  check(cover.includes('panel.mode() == Panel.Mode.BODY') && cover.includes('subtractAll(rest, body)'),
    'cover: 留白洞没按悬浮板矩形扣掉（压进外框的板子会被原版贴图盖住）');
  // 格底要自己画：1.21 的原版 renderSlot 只画物品与悬停高亮，格底属于容器贴图。
  check(skin.includes('textures/gui/slot.png'), 'painter: 没引用运行时格底贴图 slot.png');
  const slotCall = skin.match(/graphics\.blit\(SLOT,([\s\S]*?)\);/);
  check(!!slotCall, 'painter: 没有画格底（paintSlot）');
  if (slotCall) {
    const args = ['SLOT', ...slotCall[1].split(',')].map((s) => s.trim());
    check(args.length === 9 && args[5] === 'SLOT_SIZE' && args[6] === 'SLOT_SIZE'
      && args[7] === 'SLOT_SIZE' && args[8] === 'SLOT_SIZE',
      `painter: 格底必须 18×18 1:1 画（显式贴图尺寸），实际 ${args.slice(5).join('×')}`);
  }
  // 悬浮板与外框共用一张 skin：色板只有一套（原版），外框内侧那一行就是板身色，
  // 压在 vanilla 板身上不会留色差；再按画法换贴图就是把色差又请回来。
  check(!skin.includes('SKIN_DOCKED') && !skin.includes('panel_skin_docked'),
    'painter: 还在按画法换 skin（外框与悬浮板应共用一套原版色板）');
  // 16×16 的贴图在 11 参 blit 里显式给 texW/texH，7 参会按 256 采样把整张图缩进角落。
  const scaled = skin.match(/graphics\.blit\(SKIN,([\s\S]*?)\);/);
  check(!!scaled, 'painter: 没有走 GuiGraphics.blit(SKIN, ...)');
  if (scaled) {
    const args = ['SKIN', ...scaled[1].split(',')].map((s) => s.trim());
    check(args.length === 11 && args[9] === 'TEXTURE' && args[10] === 'TEXTURE',
      `painter: 必须用 11 参缩放 blit 并显式贴图尺寸，实际 ${args.length} 参`);
  }

  const merge = readJava(path.join('ui', 'PanelMerge.java'));
  const mc = javaConstants(merge, 'PanelMerge.java');
  check(merge.includes('public record Group(List<Panel> panels)'),
    'merge: 合并结果不是「一组面板」');
  check(merge.includes('public UiRect bounds()'),
    'merge: 组没给唯一最小覆盖矩形');
  check(merge.includes('a.level() == b.level()')
    && merge.includes('(touches(a.rect(), b.rect()) || docked(a.rect(), b.rect()))'),
    'merge: 同画法没按层级过滤，或没和跨画法共用容差（主框之外的框要严丝合缝才并）');
  check(merge.includes('docked(body.rect(), frame.rect()) || embedded(body.rect(), frame.rect())'),
    'merge: 跨画法只走贴合判定（嵌在主框内部的模块不会并）');
  check(merge.includes('static boolean embedded(UiRect body, UiRect frame)')
    && merge.includes('frame.contains(body.x() + body.width() / 2.0'),
    'merge: 内嵌判定不是「板心落在外框里」（模块挂进主面板时没有缝）');
  check(merge.includes('public static boolean docked(UiRect a, UiRect b)')
    && merge.includes('gap >= -DOCK_TOLERANCE && gap <= DOCK_TOLERANCE'),
    'merge: 跨画法没允许「贴紧后往里压一点」（只接受正间隙）');
  check(merge.includes('public static boolean dockedBelow(UiRect board, UiRect ceiling)'),
    'merge: 没有「挂在上方面板下沿」的判定（行数变化时无法钉住触边）');
  check(merge.includes('cells.addAll(panel.cells())'),
    'merge: 合并后没并集格底（合并板上的格子会消失）');
  check(merge.includes('(overlapX > 0 || overlapY > 0)'),
    'merge: 同画法只碰一个角也算贴边（外包矩形会多出没人占的面积）');
  check(merge.includes('rect.width() <= corner * 2'),
    'merge: 外框留白没跳过太小的板（2×corner 内的板会被挖空）');
  // 4px 容差必须与浮板挂靠缝一致：浮板挂在面板右边 BOARD_GAP 处，容差比它小就再也并不上。
  const side = readJava(path.join('ui', 'SidePanel.java'));
  const sc = javaConstants(side, 'SidePanel.java');
  check(mc('DOCK_TOLERANCE') === sc('BOARD_GAP'),
    `merge: 跨画法容差 ${mc('DOCK_TOLERANCE')} ≠ 浮板挂靠缝 ${sc('BOARD_GAP')}`);

  const component = readJava(path.join('client', 'InventoryPanelsComponent.java'));
  check(component.includes('implements ContainerUiComponent'),
    'panels: 物品栏板不是独立部件（没实现 ContainerUiComponent）');
  check(component.includes('List<Panel> declare('),
    'panels: 部件没按统一声明交出面板（declare 返回 List<Panel>）');
  check(component.includes('Panel.body(boardRect, Panel.FLOATING'),
    'panels: 物品栏板不是同层整板声明（Panel.body / Panel.FLOATING）');
  check(!component.includes('upgradeRect') && !component.includes('UPGRADE_'),
    'panels: 4 格升级板还在（已迁到 Curios 扩容件）');
  check(component.includes('SidePanel.ROW_WIDTH, SidePanel.boardHeight(rows)'),
    'panels: 物品栏板不是按「板宽 × 板高(行数)」现画');
  check(component.includes('view.rows()'),
    'panels: 板高不是由解锁数（Curios 扩容件）决定');
  check(component.includes('SidePanel.boardY(view.hotbarY(), rows)'),
    'panels: 板顶没用 boardY(view.hotbarY(), rows)（快捷栏行要钉在这一屏的原版位置）');
  check(component.includes('placeSlots(AbstractContainerScreen<?> screen)')
    && component.includes('board.place(view, screen.getXSize())'),
    'panels: 没把偏移/坐标落到槽位（placeSlots）');
  check(component.includes('board.offsetX()') && component.includes('board.offsetY()'),
    'panels: 底板没用拖动偏移');
  check(!component.includes('board_'),
    'panels: 还在取 board_N.png 整板贴图（应改为运行时现画）');
  check(!component.includes('textures/gui/slot') && !component.includes('PanelPainter.paintSlot'),
    'panels: 格底不该自己 blit（格底统一由渲染器按声明补画）');
  check(component.includes('slot.x - 1') && component.includes('slot.y - 1')
    && component.includes('PanelPainter.SLOT_SIZE'),
    'panels: 格底没按槽位坐标左上各 1px 声明');
  check(component.includes('view.unlocked()') && component.includes('break;'),
    'panels: 没跳过锁着的行（会在板上方画出空格底）');

  const cut = readJava(path.join('client', 'ContainerCut.java'));
  check(cut.includes('implements ScreenCuts.Provider'),
    'cut: 截底不是 core 的 ScreenCuts 提供者');
  check(cut.includes('SidePanelMounts.view(screen.getMenu())'),
    'cut: 没挂载悬浮物品栏的屏也会被截底');
  // 截线必须是挂载时的快照：之后浮板每帧把 9–35 挪到板上，现读 slot.y 会拿到浮板坐标。
  check(cut.includes('view.cutHeight()'),
    'cut: 截线没取挂载时算好的快照（View#cutHeight）');
  check(cut.includes('view.cutHeight() < 0'),
    'cut: 没处理「这一屏找不到玩家主栏 = 不截」');
  check(!cut.includes('slot.y'),
    'cut: 又在运行时读槽位 y（浮板每帧会把这些坐标改掉）');
  check(!cut.includes('CUT_INVENTORY_SCREEN') && !cut.includes('CUT_CHEST_BOTTOM'),
    'cut: 还在用按屏硬编码的截底常量');
  check(!cut.includes('instanceof InventoryMenu') && !cut.includes('instanceof ChestMenu'),
    'cut: 仍按菜单类型分支截底（应统一按槽位结构）');
}

// ---------- 面板声明：一种形状，层级 / 画法 / 格底 ----------

function verifyDeclaration() {
  const panel = readJava(path.join('ui', 'Panel.java'));
  check(panel.includes('record Panel('), 'decl: 面板声明不是统一的 Panel 记录');
  check(panel.includes('enum Mode') && panel.includes('BODY') && panel.includes('FRAME'),
    'decl: 画法不是 BODY / FRAME 两种');
  check(panel.includes('List<UiRect> cells'), 'decl: 声明里没有格底列表');
  check(panel.includes('List.copyOf(cells)'),
    'decl: 格底列表没做不可变拷贝（外部改得动声明）');
  check(panel.includes('public static final int DOCKED') && panel.includes('public static final int FLOATING'),
    'decl: 层级不是 DOCKED / FLOATING 两个具名常量');
  check(panel.includes('public static Panel frame('),
    'decl: 没有只画外框的声明入口（Panel.frame）');
}

// ---------- 原版容器屏上半部分：只换外框，底边收在截线上 ----------

function pixelRgb(img, x, y) {
  const a = (y * img.width + x) * 4;
  return [img.data[a], img.data[a + 1], img.data[a + 2]];
}

function hexRgb(hex) {
  const n = parseInt(hex.slice(1), 16);
  return [(n >> 16) & 255, (n >> 8) & 255, n & 255];
}

// ---------- 色板：全部对齐原版（悬浮板 / 外框 / 整板共用元素库 roles） ----------

function verifyPalette() {
  const lib = readJson(path.join(libRoot, 'elements.json'));
  const vanilla = { border: '#000000', bevelLight: '#FFFFFF', bevelDark: '#555555', body: '#C6C6C6' };
  for (const [name, hex] of Object.entries(vanilla)) {
    check(lib.roles[name] === hex,
      `palette: 元素库 ${name}=${lib.roles[name]} ≠ 原版 ${hex}（面板会与原版窗口有色差）`);
  }

  const img = loadSkin();
  if (!img) return;
  const at = (x, y) => pixelRgb(img, x, y).join(',');
  const role = (name) => hexRgb(lib.roles[name]).join(',');
  // 源图 16×16：四角 4px，边 1px 在源列 x=4 / 源行 y=4。
  const points = [
    [4, 0, 'border', '上边框'], [0, 4, 'border', '左边框'],
    [4, 1, 'bevelLight', '上亮棱'], [1, 4, 'bevelLight', '左亮棱'],
    [4, 13, 'bevelDark', '下暗棱'], [13, 4, 'bevelDark', '右暗棱'],
    [4, 4, 'body', '板身'],
  ];
  for (const [x, y, name, label] of points) {
    check(at(x, y) === role(name),
      `palette: panel_skin (${x},${y}) ${label} 是 ${at(x, y)}，元素库 ${name} 是 ${role(name)}`);
  }
  // 外框与悬浮板共用这张 skin：四条边内侧那一行/列必须是板身色，
  // 压在 vanilla 板身上才无缝（上 v=3、下 v=12、左 u=3、右 u=12）。
  for (const [x, y, edge] of [[8, 3, '上'], [8, 12, '下'], [3, 8, '左'], [12, 8, '右']]) {
    check(at(x, y) === role('body'),
      `palette: skin ${edge}边内侧 (${x},${y}) 是 ${at(x, y)}，不是板身色 —— 外框与内部会留色差`);
  }
}

function verifyUpper() {
  const component = readJava(path.join('client', 'ContainerUpperPanelComponent.java'));
  check(component.includes('implements ContainerUiComponent'),
    'upper: 上半部分外框不是独立部件');
  check(component.includes('ScreenCuts.visibleHeight(screen)'),
    'upper: 外框没用统一登记的可见高度');
  check(component.includes('Panel.frame(') && component.includes('Panel.DOCKED'),
    'upper: 上半部分应是只换外框（Panel.frame / Panel.DOCKED）');
  check(component.includes('visible + PanelPainter.CORNER'),
    'upper: 外框高度不是「可见高度 + 外框厚度」（底边要落在截线以下收口）');
  check(component.includes('screen.getGuiLeft()') && component.includes('screen.getGuiTop()')
    && component.includes('screen.getXSize()'),
    'upper: 外框没跟这一屏的面板矩形走');
  check(!component.includes('floor_') && !component.includes('WIDTHS'),
    'upper: 还在按宽度取整条底边贴图（外框应任意宽度现画）');
}

// ---------- 解锁阶梯：Curios 扩容件 → 行数（Q9） ----------

function verifyLadder() {
  const side = readJava(path.join('ui', 'SidePanel.java'));
  const c = javaConstants(side, 'SidePanel.java');
  const upgrades = readJava(path.join('curios', 'InventoryUpgrades.java'));

  check(c('ROW_SLOTS') === 9, `ladder: 一行应为 9 格，实际 ${c('ROW_SLOTS')}`);
  check(c('BASE_UNLOCKED') === c('ROW_SLOTS'),
    `ladder: 基础解锁格数 ${c('BASE_UNLOCKED')} ≠ 一行 ${c('ROW_SLOTS')}`);
  check(c('BACKPACK_ROWS') === 4, `ladder: 背包最多 4 行，实际 ${c('BACKPACK_ROWS')}`);
  check(c('MAX_ITEM_SLOTS') === (c('BACKPACK_ROWS') + 1) * c('ROW_SLOTS'),
    `ladder: 物品格总数 ${c('MAX_ITEM_SLOTS')} ≠ (快捷栏+4 行)×9`);
  check(c('EXTRA_ROW_START') === c('MAX_ITEM_SLOTS') - c('ROW_SLOTS'),
    `ladder: 补挂行起点 ${c('EXTRA_ROW_START')} ≠ 总格数 - 一行`);
  check(c('LEGACY_STORAGE_SLOTS') === c('MAX_ITEM_SLOTS'),
    `ladder: 旧侧面板储物容量 ${c('LEGACY_STORAGE_SLOTS')} ≠ 物品格总数（迁移来源）`);

  // 每件扩容件 = 一行；件数上限 = 背包行数。两条都直接引用 SidePanel，避免双份常量。
  check(upgrades.includes('SLOTS_PER_ITEM = SidePanel.ROW_SLOTS'),
    'ladder: 每件饰品解锁的格数不等于一行');
  check(upgrades.includes('MAX_ITEMS = SidePanel.BACKPACK_ROWS'),
    'ladder: 饰品件数上限不等于背包行数');
  check(upgrades.includes('Math.min(SidePanel.BASE_UNLOCKED + clamped * SLOTS_PER_ITEM, SidePanel.MAX_ITEM_SLOTS)'),
    'ladder: 解锁数不再是「基线 + 件数×一行，封顶 45」');

  // 策略层只认 Curios 存档：不再读「菜单挂载的升级容器」（客户端会两套状态）。
  const policy = readJava(path.join('ui', 'InventoryCapacityPolicy.java'));
  check(policy.includes('InventoryUpgrades.unlockedSlots(player)'),
    'ladder: 解锁策略没走饰品件数（InventoryUpgrades）');
  check(!policy.includes('SidePanelMounts') && !policy.includes('upgrades()'),
    'ladder: 解锁策略还在读菜单挂载的升级容器（客户端会两套状态）');
  check(!fs.existsSync(path.join(javaRoot, 'ui', 'Upgrades.java')),
    'ladder: 旧的 Upgrades 容器还在（升级数据应只在 Curios 存档里）');

  // 卸下闸门：会把还没收走的行锁上时拒绝；死亡销毁走 Curios 掉落规则。
  const curios = readJava(path.join('curios', 'CuriosPolicy.java'));
  check(curios.includes('wouldStrandItems(player.getInventory()') &&
    curios.includes('InventoryUpgrades.equippedItems(player) - 1'),
    'ladder: 卸下扩容件没有「会锁住内容就拒绝」的闸门');
  check(curios.includes('stack.is(InventoryUpgrades.ROW_TAG)') &&
    curios.includes('ICurio.DropRule.DESTROY'),
    'ladder: 扩容件死亡没走 DESTROY（消失诅咒语义）');
}

// ---------- 渲染器 / 布局 / 包接线 ----------

function verifyWiring() {
  const hub = readJava(path.join('client', 'ContainerUiRenderer.java'));
  verifyBlits('ContainerUiRenderer.java', hub, 0);
  check(hub.includes('ContainerUiComponent'),
    'wiring: 渲染入口没按部件接口遍历');
  // 部件各自判断出场：入口若按侧面板挂载状态提前返回，会把所有部件一起带走。
  check(!hub.includes('SidePanelMounts'),
    'wiring: 渲染入口还看侧面板挂载状态（部件应各自判断出场）');
  check(!hub.includes('drawBoard(') && !hub.includes('blitBoard('),
    'wiring: 渲染入口还在整板 1:1 画（画板应收在 PanelPainter）');
  check(hub.includes('PanelMerge.merge'), 'wiring: 渲染入口没统一合并面板声明');
  check(hub.includes('PanelCover.solve(group, PanelPainter.CORNER)'),
    'wiring: 渲染入口没把合并组解成覆盖块');
  check(hub.includes('PanelPainter.paint(graphics, cover)'),
    'wiring: 渲染入口没按覆盖块统一画板');
  check(hub.includes('for (UiRect cell : cover.cells())')
    && hub.includes('PanelPainter.paintSlot(graphics, cell.x(), cell.y())'),
    'wiring: 格底没按覆盖块里的格底补画');
  check(hub.indexOf('PanelMerge.merge') < hub.indexOf('PanelCover.solve('),
    'wiring: 先解覆盖后合并（合并组才是求解的输入）');
  check(hub.indexOf('PanelCover.solve(') < hub.indexOf('PanelPainter.paint('),
    'wiring: 先画后求解（画的块来自覆盖求得的结果）');
  check(hub.indexOf('PanelPainter.paint(') < hub.indexOf('PanelPainter.paintSlot'),
    'wiring: 格底应在面板之后画（否则被板身盖住）');
  // 只缓存求解结果：每帧照常问声明（摆槽位是必须的），声明变才重算合并/覆盖。
  check(hub.includes('layout.panels().equals(panels)'),
    'wiring: 布局没按「声明变化才重算」缓存（每帧重算合并/覆盖）');
  check(hub.includes('new WeakHashMap<>()'),
    'wiring: 布局缓存不是按屏实例的 WeakHashMap（关掉的屏会泄漏）');
  check(hub.includes('private record Layout(List<Panel> panels, List<PanelCover.Cover> covers)'),
    'wiring: 缓存里不只是声明与求解结果（绘制状态不该进缓存）');
  // 行数变化钉住触边：物品栏板顶边贴在上半外框下沿时，顶边不动、往另一头长。
  const sideLayout = readJava(path.join('client', 'SidePanelLayout.java'));
  check(sideLayout.includes('public void syncResize(AbstractContainerScreen<?> screen)')
    && sideLayout.includes('PanelMerge.dockedBelow(previous, ceiling)'),
    'wiring: 行数变化时没有锚定触边（板子会顶进上方面板）');
  check(sideLayout.includes('setOffset(offsetX(), offsetY() + lastTop - top)'),
    'wiring: 锚定没记进面板偏移（槽位 / 升级板不会跟着走）');
  check(readJava(path.join('client', 'ContainerUpperPanelComponent.java'))
    .includes('static UiRect bounds(AbstractContainerScreen<?> screen)'),
    'upper: 上半外框没有可复用的矩形入口（锚定拿不到天花板）');
  check(readJava(path.join('client', 'InventoryPanelsComponent.java'))
    .includes('board.syncResize(screen)'),
    'panels: 摆放槽位前没先同步行数变化');
  check(hub.includes('component.placeSlots(screen)') && hub.includes('component.declare(screen)'),
    'wiring: 渲染入口没按「先摆槽位、再收声明」的顺序调部件');
  check(hub.includes('new ContainerUpperPanelComponent()'),
    'wiring: 渲染入口没挂原版上半部分外框');
  check(hub.indexOf('new ContainerUpperPanelComponent()') < hub.indexOf('new InventoryPanelsComponent()'),
    'wiring: 上半部分外框应在悬浮板之前画（叠放顺序）');
  check(!hub.includes('new ContainerFloorComponent()'),
    'wiring: 渲染入口还引用已删除的底边条部件');
  check(hub.includes('new InventoryPanelsComponent()'),
    'wiring: 渲染入口没挂物品栏板 / 升级板');
  check(!hub.includes('PlayerInventoryFloatComponent') && !hub.includes('UpgradePanelComponent'),
    'wiring: 渲染入口还引用已删除的旧部件');

  // 新模块必须走同一条声明管线：自己再挂一个背景监听就当成了两块互不相干的框。
  check(hub.includes('new CuriosAreaComponent()') && hub.includes('new CraftingBlockComponent()'),
    'wiring: 渲染入口没挂 Curios 功能区 / 合成块（模块会另起一块框）');
  check(hub.indexOf('PanelPainter.paint(graphics, cover)') < hub.indexOf('component.paintOverlay(')
    && hub.indexOf('component.paintOverlay(') < hub.indexOf('PanelPainter.paintSlot('),
    'wiring: 原版子图补画应夹在画板之后、格底之前');

  const curiosComponent = readJava(path.join('client', 'CuriosAreaComponent.java'));
  check(curiosComponent.includes('implements ContainerUiComponent')
    && curiosComponent.includes('Panel.body(area, Panel.FLOATING'),
    'curios: 功能区没当成同层板身交出去（会和主外框各画各的）');
  check(curiosComponent.includes('CuriosAreaLayout.cellRect(area, i)'),
    'curios: 格底没按 cellRect 声明（点中区和画出来的格会错位）');
  const curiosRenderer = readJava(path.join('client', 'CuriosAreaRenderer.java'));
  check(!curiosRenderer.includes('Render.Background') && !curiosRenderer.includes('PanelMerge'),
    'curios: 渲染器又自己画背景框（面板应统一由渲染入口合并）');
  check(curiosRenderer.includes('getChildAt(') && curiosRenderer.includes('cellRect('),
    'curios: 点击没先让给屏上控件、也没按格底命中（会吃掉配方书按钮等）');
  check(!curiosRenderer.includes('pressedOnPanel'),
    'curios: 还在整块面板吞点击（面板没盖住的地方也会被吃掉）');
  // Foreground 的 Pose 已平移到面板原点：在那里画 tooltip 会整体偏到右下，必须挪到 Render.Post。
  const foregroundBody = curiosRenderer.split('private static void onPostRender')[0];
  check(curiosRenderer.includes('ScreenEvent.Render.Post')
    && curiosRenderer.includes('private static void onPostRender')
    && !foregroundBody.includes('renderTooltip('),
    'curios: tooltip 还在 Foreground 里画（坐标被面板原点二次平移，会飘到右下）');
  const curiosLayout = readJava(path.join('ui', 'CuriosAreaLayout.java'));
  check(curiosLayout.includes('ANCHOR_Y = CraftingBlockLayout.SOURCE_Y')
    && curiosLayout.includes('public static int top()'),
    'curios: 默认位置没对齐原合成区（顶边应取合成区贴图起点）');
  check(!curiosLayout.includes('dockedTop') && !curiosLayout.includes('dockedBottom'),
    'curios: 还在按主框底边停靠（应改占原合成区、行数往下长）');

  const craftingComponent = readJava(path.join('client', 'CraftingBlockComponent.java'));
  check(craftingComponent.includes('Panel.body(CraftingBlockPanel.INSTANCE.currentBounds(screen), Panel.FLOATING'),
    'crafting: 合成块不是同层板身（跨画法贴合合并不上）');
  check(craftingComponent.includes('void paintOverlay('),
    'crafting: 原版子图没在画板之后补（会被板身盖住）');
  check(!craftingComponent.includes('Panel.frame('),
    'crafting: 合成块还按外框画（合并规则只对板身生效）');
  check(craftingComponent.includes('survival.crafting3x3()')
    && craftingComponent.includes('CraftingBlockLayout.HIDDEN'),
    'crafting: 合成块没按解锁状态切版式 / 没把锁住的格推走（2×2 与 3×3 会混着画）');
  check(craftingComponent.includes('CRAFTING_TABLE_TEXTURE')
    && craftingComponent.includes('CraftingBlockLayout.TABLE_SOURCE_X'),
    'crafting: 3×3 版式没裁工作台贴图（会拿物品栏 2×2 的子图画 3×3）');

  const survivalScreen = readJava(path.join('client', 'AbstractSurvivalScreen.java'));
  check(survivalScreen.includes('addRenderableWidget(new ImageButton(')
    && survivalScreen.includes('RecipeBookComponent.RECIPE_BUTTON_SPRITES')
    && survivalScreen.includes('toggleVisibility()'),
    'book: 配方书开关不是自家按钮 / 没走原版开合语义（toggleVisibility）');
  check(survivalScreen.includes('CuriosAreaPanel.INSTANCE.present(this)'),
    'book: 点屏外判定没把功能区算进屏内（点功能区会把物品丢出去）');
  check(survivalScreen.includes('catoxides$setGeometry('),
    'book: 没把位置注入原版组件（书会画在原版位置）');
  check(!survivalScreen.includes('updateScreenPosition('),
    'book: 还在用原版 updateScreenPosition（打开会平移面板）');
  check(survivalScreen.includes('this.leftPos = (this.width - this.imageWidth) / 2'),
    'book: init 没把面板位置钉回居中基准（书可见时仍会右移）');
  check(survivalScreen.includes('lastCrafting3x3')
    && survivalScreen.includes('recipeBookComponent.recipesUpdated()'),
    'book: 版式动态切换后没重筛配方书（仍按旧网格尺寸判可合成）');
  check(survivalScreen.includes('appliedBookWidth')
    && survivalScreen.includes('recipeBookComponent.initVisuals()'),
    'book: 几何变化后没重排书内控件（F8 拖动时背景在走、搜索框/分页留在旧位置）');

  // 原位 3×3：真菜单 + 服务端开屏（E 键在客户端，菜单只能服务端开）。
  const menuScreen = readJava(path.join('client', 'SurvivalMenuScreen.java'));
  check(menuScreen.includes('AbstractSurvivalScreen<SurvivalMenu>')
    && menuScreen.includes('getMenu().unlocked()'),
    'menu: 生存菜单屏没按解锁状态切 2×2 / 3×3');
  const menu = readJava(path.join('survival', 'SurvivalMenu.java'));
  check(menu.includes('extends CraftingMenu'),
    'menu: 没继承原版 CraftingMenu（结果计算 / 配方书 / 关屏倒出要全部自己写）');
  check(menu.includes('isClientSide') && menu.includes('ContainerLevelAccess.create('),
    'menu: 没按侧选 access（NULL 会让结果计算与关屏倒出都不执行）');
  check(menu.includes('getSize()') && menu.includes('unlocked ? 3 : 2'),
    'menu: 网格尺寸没跟解锁状态（配方书会往锁住的格放料）');
  check(menu.includes('clicked(int slotId') && menu.includes('GRID_FIRST_SLOT + LOCKED_GRID_SLOTS'),
    'menu: 锁住的格没拒绝点击（隐藏格可能被塞进物品）');
  check(menu.includes('AuxPanels.attachAll(this, inventory)'),
    'menu: 没挂附属板（SimpleMenuProvider 不经 MenuType#create，服务端会少槽）');
  check(menu.includes('getType()') && menu.includes('SurvivalMenus.type()'),
    'menu: 没把开屏类型换成本菜单（开屏包会带 CRAFTING，客户端开出工作台屏）');
  // 动态切换：解锁状态有活通道（数据槽），锁回时藏格物品先倒回物品栏。
  check(menu.includes('addDataSlot(') && menu.includes('public void setUnlocked(boolean'),
    'menu: 解锁状态只能开屏时定死（装/卸升级件不会当场切 2×2 ⇄ 3×3）');
  check(menu.includes('ItemReturns.give('),
    'menu: 锁回 2×2 前没把藏格物品倒回物品栏（那些物品会拿不出来）');
  // 2×2 的四格必须重绑到容器里连续的 2×2：原版 CraftingInput 按占用格的外接矩形裁剪 +
  // 形制配方按 width/height 精确匹配，L 形（容器前四格 0–3）只有无序配方能合。
  check(menu.includes('NARROW_CELLS') && menu.includes('bindCell('),
    'menu: 2×2 四格没绑到容器连续的 2×2（形制配方会匹配不上，只有无序能合）');
  // 换绑必须先于槽位包到达客户端，否则客户端按旧绑定解释那批包、写进错误的容器格。
  check(menu.includes('ClientboundContainerSetDataPacket'),
    'menu: 换版式没抢在槽位包前通知客户端（客户端会按旧绑定写错容器格）');
  const curiosPolicy = readJava(path.join('curios', 'CuriosPolicy.java'));
  check(curiosPolicy.includes('CurioChangeEvent.class')
    && curiosPolicy.includes('menu.setUnlocked(CraftingUnlock.unlocked(player))'),
    'menu: Curios 装备变化没触发解锁重判（升级件装上/卸下版式不变）');
  const curiosAccess = readJava(path.join('curios', 'CuriosAccess.java'));
  check(curiosAccess.includes('survivalMenu.setUnlocked(CraftingUnlock.unlocked(player))'),
    'menu: 功能区点击后没重判解锁（同格换件不触发 CurioChangeEvent，版式会停在旧状态）');
  const net = readJava(path.join('survival', 'SurvivalMenuNetwork.java'));
  check(net.includes('CraftingUnlock.unlocked(player)') && net.includes('buffer.writeBoolean(unlocked)'),
    'menu: 解锁判定没在服务端做 / 没随开屏数据下发');
  check(net.includes('player.openMenu(') && net.includes('new SurvivalMenu(id, inventory, unlocked)'),
    'menu: 开屏不是服务端开的真菜单');
  check(net.includes('SurvivalSupportPayload.INSTANCE'),
    'menu: 登录没宣告服务端支持（客户端会退回本地屏）');
  const swap = readJava(path.join('client', 'SurvivalScreenSwap.java'));
  check(swap.includes('SurvivalSupport.available()') && swap.includes('event.setCanceled(true)')
    && swap.includes('SurvivalMenuNetwork.sendOpen()'),
    'menu: E 键没先等服务端开菜单');
  check(swap.includes('new SurvivalInventoryScreen(player)'),
    'menu: 服务端不支持时没有本地回退屏');

  const bookPanel = readJava(path.join('client', 'RecipeBookPanel.java'));
  check(bookPanel.includes('implements IUiEditTarget')
    && bookPanel.includes('RecipeBookLayout.defaultX('),
    'book: 小绿书不是可拖元素（没有 F8 位置声明）');
  const bookLayout = readJava(path.join('ui', 'RecipeBookLayout.java'));
  check(bookLayout.includes('2 * (x + xOffset(screenWidth)) + WIDTH')
    && bookLayout.includes('2 * y + HEIGHT'),
    'book: 位置反解不是原版两条定位公式的逆运算');
  check(curiosRenderer.includes('RecipeBookPanel.INSTANCE.currentBounds'),
    'book: Curios 点击没给打开的书让路（会吞掉书的点击）');

  const panels = readJava(path.join('client', 'InventoryPanelsComponent.java'));
  check(!panels.includes('SidePanelLayout.upgrades()'),
    'wiring: 还在取已删除的升级板布局（SidePanelLayout.upgrades()）');
  check(panels.includes('SidePanelLayout.storage()'),
    'wiring: 物品栏板没取浮板布局（SidePanelLayout.storage()）');
  check(panels.includes('Panel.FLOATING'),
    'wiring: 物品栏板没有明确层级/画法（合并规则按它过滤）');

  // 拖动入口只在 hud-layout-pack 的 F8 里：本包自己再收鼠标事件就会有两份状态。
  const layout = readJava(path.join('client', 'SidePanelLayout.java'));
  check(!layout.includes('EVENT_BUS'),
    'wiring: SidePanelLayout 又自己挂了鼠标事件（拖动入口应只在 F8 编辑模式）');
  check(layout.includes('UiEditTargets.register'),
    'wiring: SidePanelLayout 没有登记 F8 编辑目标');
  check(layout.includes('"storage"'), 'wiring: 浮板 id 不是 storage（ui-layout.json 的键）');
  check(!layout.includes('"upgrades"') && !layout.includes('UpgradePanel'),
    'wiring: 升级板还在 SidePanelLayout 里（Q9 已迁到 Curios 扩容件）');
  check(layout.includes('SidePanel.slotX(guiWidth, containerSlot) + offsetX()') &&
    layout.includes('SidePanel.slotY(view.hotbarY(), containerSlot) + offsetY()'),
    'wiring: place 没把浮板偏移加到槽位上（或纵向没跟这一屏的快捷栏行走）');
  // 板 x 由面板宽推出：附魔台 256、信标 230 都得贴在各自面板右边。
  check(layout.includes('SidePanel.boardX(screen.getXSize())'),
    'wiring: 物品栏板 x 没跟面板宽走（多宽度的原版屏会错位）');
  check(layout.includes('view.rows()'),
    'wiring: 物品栏板的编辑框高度没跟解锁数（Curios 扩容件）走');
  check(layout.includes('SidePanel.boardY(hotbarY, rows)'),
    'wiring: 物品栏板的编辑框顶边没跟板顶 / 这一屏快捷栏行走');
  check(layout.includes('view.itemSlots()'),
    'wiring: place 没遍历全部 0–44 物品格');
  check(!layout.includes('view.upgradeSlots()'),
    'wiring: place 还在遍历已删除的升级槽');
  check(!layout.includes('STORAGE_ROWS; row++'),
    'wiring: 物品栏板又被拆回多块（不应再按行建编辑目标）');

  const pack = readJava('ContainerOverhaulPack.java');
  check(pack.includes('ContainerUiRenderer.init()'),
    'wiring: 包没挂容器界面渲染入口（ContainerUiRenderer.init()）');
  check(pack.includes('SidePanelLayout.register()'),
    'wiring: 包没登记浮板（SidePanelLayout.register()）');
  check(pack.includes('ContainerCut.register()'),
    'wiring: 包没登记截底（ContainerCut.register()）');
  check(pack.includes('InventoryCapacityPolicy.register()'),
    'wiring: 包没注册解锁策略（InventoryCapacityPolicy.register()）');
  check(pack.includes('InventoryMigration.install()'),
    'wiring: 包没安装旧存档迁移（InventoryMigration.install()）');
  check(pack.includes('SurvivalMenus.register(') && pack.includes('SurvivalMenuNetwork.register('),
    'wiring: 包没注册生存菜单类型 / 开屏协议');
  check(pack.includes('SurvivalMenuScreens.register('),
    'wiring: 包没登记生存菜单屏（菜单会开、界面不出现）');
  check(pack.includes('ScreenPanels.register(SurvivalMenuScreen.class')
    && pack.includes('ScreenPanels.register(SurvivalInventoryScreen.class'),
    'wiring: 两种生存屏没登记成 inventory 面板（F8 / 截底 / 效果列锚点会失效）');
  check(!pack.includes('Crafting3x3Network'),
    'wiring: 包还引用已删除的独立 3×3 屏协议');

  // 排序 mod（IPN）软联动三件套：MANIFEST 声明 / ModList gate / 反射桥接（不引它的 jar）。
  const manifest = fs.readFileSync(path.join(packRoot, 'MANIFEST.MF'), 'utf8');
  check(manifest.includes('inventoryprofilesnext'),
    'ipn: MANIFEST 没声明可选 mod inventoryprofilesnext');
  const ipn = readJava(path.join('integration', 'InventoryProfilesNextCompat.java'));
  check(ipn.includes('ModList.get()') && ipn.includes('isLoaded(MOD_ID)'),
    'ipn: 没按 ModList gate（缺席会白加载/炸）');
  check(ipn.includes('"org.anti_ad.mc.ipnext.inventory.AreaTypes"')
    && ipn.includes('setPlayerSlotIds'),
    'ipn: 没喂 AreaTypes.setPlayerSlotIds（排序仍按原版 9..35/40 的模型）');
  check(!ipn.includes('import org.anti_ad') && !ipn.includes('import top.theillusivec4'),
    'ipn: 桥接类直接 import 了第三方类型（应保持反射，避免把 AGPL 的 jar 变成编译依赖）');
  check(ipn.includes('SidePanel.storageRange('),
    'ipn: 槽位区间没跟解锁行数走（会往锁着的行里排）');
  check(ipn.includes('doSort') && ipn.includes('GeneralInventoryActions'),
    'ipn: 没给自建屏留排序入口（doSort）');
  check(ipn.includes('hasNativeButtons') && ipn.includes('getCurrentWidgets'),
    'ipn: 没判断 IPN 是否已给当前屏建好原生按钮（会出现两个入口）');
  check(pack.includes('InventoryProfilesNextCompat.install()'),
    'ipn: 包没在客户端接线（install 不会跑）');
  const ipnScreen = readJava(path.join('client', 'AbstractSurvivalScreen.java'));
  check(ipnScreen.includes('InventoryProfilesNextCompat.available()')
    && ipnScreen.includes('InventoryProfilesNextCompat.sort(this.menu)'),
    'ipn: 自建生存屏没有排序回退入口');
  check(ipnScreen.includes('hasNativeButtons()'),
    'ipn: 自建屏不判断 IPN 原生按钮，会和它重复');
  check(ipnScreen.includes('positionSortButton()'),
    'ipn: 回退按钮没每帧跟配方书按钮重排（面板拖动后会错位）');
  const uiRenderer = readJava(path.join('client', 'ContainerUiRenderer.java'));
  check(uiRenderer.includes('EventPriority.HIGHEST'),
    'ipn: 面板绘制没抢在 IPN 按钮之前（Background 里会盖住它的整理/一键导入）');

  const craftingLayout = readJava(path.join('ui', 'CraftingBlockLayout.java'));
  check(craftingLayout.includes('TABLE_SOURCE_X = 29') && craftingLayout.includes('TABLE_SOURCE_Y = 16')
    && craftingLayout.includes('TABLE_ART_WIDTH = 117') && craftingLayout.includes('TABLE_ART_HEIGHT = 54'),
    'crafting: 3×3 裁切区不是实测的工作台合成区（29,16 起 117×54）');
  check(craftingLayout.includes('LOCKED_GRID_SLOTS = 4') && craftingLayout.includes('HIDDEN = -9999'),
    'crafting: 未解锁的 2×2 四格 / 藏格约定被改了');

  // 创造屏共用玩家的 inventoryMenu：必须有关屏闸门，否则悬浮板 / 截底会漏进创造物品栏。
  check(pack.includes('ContainerScreenGate.install()'),
    'wiring: 包没装创造屏闸门（ContainerScreenGate.install()）');
  const gate = readJava(path.join('client', 'ContainerScreenGate.java'));
  check(gate.includes('CreativeModeInventoryScreen'),
    'wiring: 闸门没排除创造模式物品栏');
  check(gate.includes('SidePanelMounts.setClientGate'),
    'wiring: 闸门没接到 SidePanelMounts.setClientGate');
  const mounts = readJava(path.join('ui', 'SidePanelMounts.java'));
  check(mounts.includes('clientGate.test(menu)'),
    'wiring: SidePanelMounts.view 没经过客户端闸门');

  // 外推范围：明确的菜单类白名单（不按「有 Inventory 槽位」猜，模组屏/坐骑栏会混进来）。
  check(mounts.includes('SUPPORTED.stream().noneMatch'),
    'mounts: 挂载范围不再是明确的菜单类白名单');
  for (const menu of ['InventoryMenu.class', 'ChestMenu.class', 'ShulkerBoxMenu.class',
    'HopperMenu.class', 'DispenserMenu.class', 'CraftingMenu.class', 'AbstractFurnaceMenu.class',
    'BrewingStandMenu.class', 'EnchantmentMenu.class', 'AnvilMenu.class', 'GrindstoneMenu.class',
    'LoomMenu.class', 'StonecutterMenu.class', 'CartographyTableMenu.class', 'SmithingMenu.class',
    'CrafterMenu.class', 'BeaconMenu.class']) {
    check(mounts.includes(menu), `mounts: 白名单漏了 ${menu}`);
  }
  check(!mounts.includes('MerchantMenu') && !mounts.includes('HorseInventoryMenu'),
    'mounts: 商人屏 / 坐骑屏不能挂（商人交易列表与物品栏同一纵向带，无法横切）');
  // 菜单构造时屏还不存在，补挂槽位的初值只能用默认宽度；真实位置由 place() 每帧重摆。
  check(mounts.includes('SidePanel.slotX(SidePanel.DEFAULT_GUI_WIDTH, containerSlot)'),
    'mounts: 补挂槽位的初值没按默认面板宽算');
  check(!mounts.includes('UpgradeSlot') && !mounts.includes('upgradeSlots'),
    'mounts: 升级槽还在挂载里（Q9 已迁到 Curios 扩容件）');
  // 板底钉的是这一屏自己的快捷栏：各屏位置不同（漏斗 109、信标 195、6 行箱子更下），
  // 不能写死标准屏的 142。
  check(mounts.includes('PlayerInventoryLayout.isHotbarSlot(slot.getContainerSlot())')
    && mounts.includes('Math.min(top, slot.y)'),
    'mounts: hotbarY 没从这一屏原版快捷栏槽位读出');
  check(mounts.includes('int hotbarY, int cutHeight'),
    'mounts: View 没带 hotbarY / cutHeight（渲染侧拿不到这一屏的快捷栏位置与截线）');
  // 截线同样在挂载时按「玩家主栏（9–35）最高顶边 - 1」算好，不按屏硬编码。
  check(mounts.includes('SidePanel.isVanillaMainSlot(slot.getContainerSlot())')
    && mounts.includes('Math.min(mainTop, slot.y)') && mounts.includes('mainTop - 1'),
    'mounts: 截线没按这一屏原版主栏槽位位置算');
  const floatComponent = readJava(path.join('client', 'InventoryPanelsComponent.java'));
  check(floatComponent.includes('view.hotbarY()'),
    'float: 底板没钉在这一屏的快捷栏行上');

  for (const stale of ['side_panel.json', 'storage_row.json', 'upgrade_row.json',
    'board.json', 'base.json', 'floor_176.json', 'floor_230.json', 'floor_256.json',
    'panel_skin_docked.json']) {
    check(!fs.existsSync(path.join(here, stale)), `wiring: 旧 spec ${stale} 还在`);
  }
  for (const stale of ['side_panel.png', 'storage_row.png', 'upgrade_row.png',
    'board.png', 'base.png', 'floor_176.png', 'floor_230.png', 'floor_256.png',
    'panel_skin_docked.png']) {
    check(!fs.existsSync(path.join(spriteDir, stale)), `wiring: 旧贴图 ${stale} 还在`);
  }
}

verifyBoards();
verifyDeclaration();
verifyPanels();
verifyUpper();
verifyPalette();
verifyLadder();
verifyWiring();

if (failures.length > 0) {
  for (const f of failures) console.error('FAIL: ' + f);
  console.error(`\n${failures.length} 项失败 / 共 ${checks} 项检查`);
  process.exit(1);
}
console.log(`OK: ${checks} 项检查全部通过（整板 PNG = spec 渲染结果，格子 = 原版精灵；板常量 = spec）`);
