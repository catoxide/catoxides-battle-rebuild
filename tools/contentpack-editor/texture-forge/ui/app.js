// app.js - 像素贴图编辑器（texture-forge 子窗口）
//
// 画布复用 model-editor/ui/pixelEditor.js（同一套画笔/橡皮/填充/吸管/撤销）；
// 这里只做：画布缩放显示、色板、spec 读写、贴到物品（写包 PNG + 通知物品编辑器）。
// 契约：spec 是唯一源（包内 textures/<名称>.json），PNG 是派生物。
(function () {
    'use strict';

    const $ = (id) => document.getElementById(id);
    const api = window.api;
    const Color = window.TFColor;
    const Spec = window.TFSpec;
    const Render = window.TFRender;
    const Report = window.TFReport;
    const Palette = window.TFPalette;

    const DEFAULT_HEXES = ['#FFFFFF', '#D8D8D8', '#A8A8A8', '#828282', '#5E5E5E', '#353535', '#000000'];

    const S = {
        pack: '', namespace: '', kind: 'item', name: 'texture',
        palette: [], fg: [255, 255, 255, 255], bg: [0, 0, 0, 255], fgHex: '#FFFFFF', bgHex: '#000000',
        zoom: 0, dirty: false, specFile: null, source: null, ctx: null,
    };

    const editor = window.PixelEditor.create({
        canvas: $('tfCanvas'),
        onStroke: () => { S.dirty = true; redraw(); },
        onStrokeEnd: () => { redraw(); refreshStatus(); },
        onPick: (c) => { setFG(rgbaToHex(c)); },
        onHover: (p) => {
            $('tfStatusCursor').textContent = (p.x >= 0 && p.y >= 0) ? `(${p.x}, ${p.y})` : '';
        },
    });

    // ---------- 颜色工具 ----------
    /** 错误 → 人话（DSH 网页宿主返回 {code,message}，直接拼字符串会变成 [object Object]） */
    const errText = (e) => (window.errText ? window.errText(e) : String(e));
    const errHint = (e) => (window.errHint ? window.errHint(e) : '');
    const h2 = (n) => n.toString(16).padStart(2, '0').toUpperCase();
    const hexOf = (r, g, b) => '#' + h2(r) + h2(g) + h2(b);
    const hex8 = (r, g, b, a) => hexOf(r, g, b) + h2(a);
    function rgbaOf(hex) {
        const h = String(hex).replace('#', '');
        return [parseInt(h.slice(0, 2), 16), parseInt(h.slice(2, 4), 16), parseInt(h.slice(4, 6), 16), h.length === 8 ? parseInt(h.slice(6, 8), 16) : 255];
    }
    /** pixelEditor 的 alpha 是 0..1，本模块统一 0..255 */
    function rgbaToHex(c) {
        const a = Math.round((c[3] <= 1 ? c[3] * 255 : c[3]));
        return a === 255 ? hexOf(c[0], c[1], c[2]) : hex8(c[0], c[1], c[2], a);
    }
    const cssOf = (hex) => (hex ? hex : 'transparent');

    // ---------- 色板 ----------
    function nextSym() {
        const used = new Set(S.palette.map((p) => p.sym));
        for (const ch of Array.from(Palette.SYMBOLS)) {
            if (ch !== '.' && !used.has(ch)) return ch;
        }
        return null;
    }
    function addColor(hex) {
        const hit = S.palette.find((p) => p.hex === hex);
        if (hit) return hit.sym;
        const sym = nextSym();
        if (!sym) throw new Error('色板已满（62 色），先减少颜色');
        S.palette.push({ sym, hex });
        renderPalette();
        return sym;
    }
    function paletteFromSpec(pal) {
        const out = [];
        if ('.' in pal) out.push({ sym: '.', hex: null });
        for (const k of Object.keys(pal)) if (k !== '.') out.push({ sym: k, hex: pal[k] });
        return out;
    }
    function renderPalette() {
        const box = $('tfPalette');
        box.innerHTML = '';
        for (const p of S.palette) {
            const d = document.createElement('div');
            d.className = 'tf-swatch' + (p.hex === null ? ' transparent' : '') + (p.hex === S.fgHex ? ' active' : '');
            if (p.hex) d.style.background = p.hex;
            d.title = (p.hex || '透明') + '  [' + p.sym + ']  左键=主色 / 右键=副色';
            d.addEventListener('mousedown', (e) => {
                e.preventDefault();
                if (e.button === 2) setBG(p.hex); else setFG(p.hex);
            });
            d.addEventListener('contextmenu', (e) => e.preventDefault());
            box.appendChild(d);
        }
        const n = S.palette.filter((p) => p.hex).length;
        $('tfColorCount').textContent = '(' + n + ')';
        $('tfStatusColors').textContent = n + ' 色';
    }
    function setFG(hex) {
        if (!hex) { S.fgHex = '#00000000'; S.fg = [0, 0, 0, 0]; }
        else { S.fgHex = hex; S.fg = rgbaOf(hex); }
        $('tfFg').style.background = cssOf(hex);
        editor.setFG([S.fg[0], S.fg[1], S.fg[2], S.fg[3] / 255]);
        renderPalette();
    }
    function setBG(hex) {
        if (!hex) { S.bgHex = '#00000000'; S.bg = [0, 0, 0, 0]; }
        else { S.bgHex = hex; S.bg = rgbaOf(hex); }
        $('tfBg').style.background = cssOf(hex);
        editor.setBG([S.bg[0], S.bg[1], S.bg[2], S.bg[3] / 255]);
    }

    // ---------- 画布显示 ----------
    function fitZoom() {
        const wrap = $('tfCanvasWrap');
        const d = editor.getDims();
        if (!d.w || !d.h) return 8;
        return Math.max(1, Math.min(24, Math.floor(Math.min((wrap.clientWidth - 32) / d.w, (wrap.clientHeight - 32) / d.h))));
    }
    function redraw() {
        const d = editor.getDims();
        if (!d.w || !d.h) return;
        const zoom = S.zoom > 0 ? S.zoom : fitZoom();
        const cv = $('tfCanvas');
        const cw = d.w * zoom, ch = d.h * zoom;
        if (cv.width !== cw || cv.height !== ch) { cv.width = cw; cv.height = ch; }
        cv.style.width = cw + 'px'; cv.style.height = ch + 'px';
        editor.setZoom(zoom);
        const ctx = cv.getContext('2d');
        ctx.imageSmoothingEnabled = false;
        const cs = 8;
        for (let y = 0; y < ch; y += cs) {
            for (let x = 0; x < cw; x += cs) {
                ctx.fillStyle = ((x / cs + y / cs) % 2 === 0) ? '#2b2d35' : '#23252c';
                ctx.fillRect(x, y, Math.min(cs, cw - x), Math.min(cs, ch - y));
            }
        }
        ctx.drawImage(editor.getWorkCanvas(), 0, 0, cw, ch);
        if (zoom >= 6) {
            ctx.strokeStyle = 'rgba(255,255,255,.09)';
            ctx.lineWidth = 1;
            ctx.beginPath();
            for (let x = 0; x <= d.w; x++) { ctx.moveTo(x * zoom + 0.5, 0); ctx.lineTo(x * zoom + 0.5, ch); }
            for (let y = 0; y <= d.h; y++) { ctx.moveTo(0, y * zoom + 0.5); ctx.lineTo(cw, y * zoom + 0.5); }
            ctx.stroke();
        }
        $('tfStatusSize').textContent = d.w + '×' + d.h + ' · ' + zoom + '×';
    }

    // ---------- spec ⇄ 画布 ----------
    function buildSpec() {
        const img = editor.getImageData();
        const d = editor.getDims();
        if (!img || !d.w) throw new Error('画布未初始化');
        const map = new Map();
        for (const p of S.palette) if (p.hex) map.set(p.hex, p.sym);
        const rows = [];
        let partial = false, hasTransparent = false;
        for (let y = 0; y < d.h; y++) {
            let row = '';
            for (let x = 0; x < d.w; x++) {
                const i = (y * d.w + x) * 4;
                const a = img.data[i + 3];
                if (a === 0) { row += '.'; hasTransparent = true; continue; }
                const hex = a === 255
                    ? hexOf(img.data[i], img.data[i + 1], img.data[i + 2])
                    : hex8(img.data[i], img.data[i + 1], img.data[i + 2], a);
                let sym = map.get(hex);
                if (!sym) { sym = addColor(hex); map.set(hex, sym); }
                if (a !== 255) partial = true;
                row += sym;
            }
            rows.push(row);
        }
        const palette = {};
        if (hasTransparent) palette['.'] = null;
        for (const p of S.palette) if (p.hex) palette[p.sym] = p.hex;
        const spec = {
            schema: 1, canvas: [d.w, d.h], palette, rows,
            target: { namespace: S.namespace, kind: S.kind, name: S.name },
        };
        if (partial) spec.alpha = 'translucent';
        if (S.source && S.source.texture) spec.source = S.source;
        return Spec.validateSpec(spec);
    }

    function applySpec(spec, file) {
        const img = Render.render(spec);
        editor.alloc(img.width, img.height);
        const cv = document.createElement('canvas');
        cv.width = img.width; cv.height = img.height;
        const c2 = cv.getContext('2d');
        const data = c2.createImageData(img.width, img.height);
        data.data.set(img.data);
        c2.putImageData(data, 0, 0);
        S.palette = paletteFromSpec(spec.palette);
        if (spec.target) {
            S.kind = spec.target.kind || S.kind;
            S.name = spec.target.name || S.name;
            S.namespace = spec.target.namespace || S.namespace;
        }
        S.source = spec.source || null;
        S.specFile = file || null;
        $('tfKind').value = S.kind;
        $('tfName').value = S.name;
        editor.setTexture(cv.toDataURL('image/png')).then(() => {
            S.dirty = false;
            renderPalette();
            setFG(S.fgHex);
            setBG(S.bgHex);
            redraw();
            refreshStatus();
        });
    }

    function newCanvas(size) {
        editor.alloc(size, size);
        S.palette = [{ sym: '.', hex: null }];
        for (const h of DEFAULT_HEXES) S.palette.push({ sym: nextSym(), hex: h });
        S.source = null;
        S.specFile = null;
        editor.setTexture(null).then(() => {
            renderPalette();
            setFG('#FFFFFF');
            setBG('#000000');
            S.dirty = false;
            S.zoom = 0;
            redraw();
            refreshStatus();
        });
    }

    // ---------- 状态 ----------
    function msg(text, kind) {
        const el = $('tfStatusMsg');
        el.textContent = text || '';
        el.className = kind || '';
    }
    function refreshStatus() {
        const d = editor.getDims();
        if (d.w) $('tfStatusSize').textContent = d.w + '×' + d.h + ' · ' + (S.zoom > 0 ? S.zoom : fitZoom()) + '×';
        const n = S.palette.filter((p) => p.hex).length;
        $('tfStatusColors').textContent = n + ' 色';
        if (S.dirty) msg('有未保存的绘制', 'warn');
    }
    function showIssues(spec) {
        const rep = Report.analyze(spec);
        const el = $('tfStatusIssues');
        if (!rep.issues.length) { el.textContent = '体检通过'; el.className = 'ok'; el.title = ''; return; }
        el.textContent = '提示 ' + rep.issues.length;
        el.className = 'warn';
        el.title = rep.issues.map((i) => i.code + ': ' + i.msg).join('\n');
    }

    // ---------- 目标条目（包内 items/blocks） ----------
    let targetMap = new Map();
    async function refreshTargets() {
        const sel = $('tfTarget');
        sel.innerHTML = '';
        targetMap = new Map();
        const r = await api.tfListTargets(S.pack);
        if (!r.ok) return;
        for (const t of r.data) {
            const key = t.kind + '|' + t.id;
            targetMap.set(key, t);
            const o = document.createElement('option');
            o.value = key;
            o.textContent = (t.kind === 'block' ? '方块 · ' : '物品 · ') + t.id + (t.texture ? '  [' + t.texture + ']' : '');
            sel.appendChild(o);
        }
    }
    async function loadTarget() {
        const t = targetMap.get($('tfTarget').value);
        if (!t) return msg('先选一个条目', 'err');
        S.kind = t.kind;
        S.name = t.id;
        $('tfKind').value = t.kind;
        $('tfName').value = t.id;
        if (t.namespace) S.namespace = t.namespace;
        await openForItem({ id: t.id, kind: t.kind, texture: t.texture || '', namespace: t.namespace || S.namespace });
    }

    // ---------- 作品暂存（跨会话；可反复打开/改/贴给任意条目） ----------
    async function refreshStaged() {
        const sel = $('tfStage');
        sel.innerHTML = '';
        const r = await api.tfListStaged(S.pack);
        if (!r.ok) { $('tfStageCount').textContent = ''; return; }
        for (const it of r.data) {
            const o = document.createElement('option');
            o.value = it.name;
            o.textContent = it.name + (it.hasSpec ? '' : ' (仅 PNG)');
            sel.appendChild(o);
        }
        $('tfStageCount').textContent = '(' + r.data.length + ')';
    }
    async function stageCurrent() {
        let spec;
        try { spec = buildSpec(); } catch (e) { return msg(e.message, 'err'); }
        const r = await api.tfStageTexture({ pack: S.pack, name: S.name, spec });
        if (!r.ok) return msg('暂存失败: ' + errText(r.error) + errHint(r.error), 'err');
        await refreshStaged();
        msg('已暂存作品 ' + S.name, 'ok');
    }
    async function openStaged() {
        const name = $('tfStage').value;
        if (!name) return msg('没有暂存作品', 'err');
        const r = await api.tfOpenStaged({ pack: S.pack, name });
        if (!r.ok) return msg('打开失败: ' + errText(r.error), 'err');
        if (!r.data.spec) return msg('该作品只有 PNG，没有 spec', 'warn');
        applySpec(r.data.spec, null);
        S.name = name;
        $('tfName').value = name;
        msg('已打开暂存作品 ' + name, 'ok');
    }
    async function exportStaged() {
        const name = $('tfStage').value;
        if (!name) return msg('没有暂存作品', 'err');
        const r = await api.tfExportStaged({ pack: S.pack, name });
        if (!r.ok) return msg('导出失败: ' + errText(r.error), 'err');
        await refreshStaged();
        await refreshSpecList();
        await refreshTextureLib();
        msg('已导出 ' + r.data.rel + '（' + r.data.ref + '）', 'ok');
    }
    async function deleteStaged() {
        const name = $('tfStage').value;
        if (!name) return;
        if (!confirm('删除暂存作品 ' + name + '？')) return;
        const r = await api.tfDeleteStaged({ pack: S.pack, name });
        if (!r.ok) return msg(errText(r.error), 'err');
        await refreshStaged();
        msg('已删除作品 ' + name, 'ok');
    }

    // ---------- 贴图库（包内 assets/<ns>/textures/**/*.png） ----------
    async function refreshTextureLib() {
        const sel = $('tfLib');
        sel.innerHTML = '';
        const r = await api.tfListPackTextures(S.pack);
        if (!r.ok) { $('tfLibCount').textContent = ''; return; }
        for (const it of r.data) {
            const o = document.createElement('option');
            o.value = it.ref;
            o.textContent = it.ref;
            sel.appendChild(o);
        }
        $('tfLibCount').textContent = '(' + r.data.length + ')';
    }

    /** 打开包内已有贴图：import 成 spec（无损）后进画布，可直接改 */
    async function openLibTexture(ref) {
        if (!ref) return msg('贴图库为空', 'err');
        const r = await api.tfImportTexture({ ref, pack: S.pack });
        if (!r.ok) return msg('打开失败: ' + errText(r.error) + errHint(r.error), 'err');
        const spec = r.data.spec;
        const name = ref.slice(ref.indexOf('/') + 1).split('/').pop();
        spec.target = { namespace: S.namespace, kind: S.kind, name };
        S.name = name;
        $('tfName').value = name;
        applySpec(spec, null);
        msg('已打开 ' + ref + '（' + r.data.colors + ' 色，可编辑；保存会新建 spec）', 'ok');
    }

    // ---------- 包 / spec ----------
    async function selectPack(name) {
        S.pack = name;
        const opt = Array.from($('tfPack').options).find((o) => o.value === name);
        S.namespace = opt ? opt.dataset.ns : name.replace(/-/g, '_');
        await refreshSpecList();
        await refreshTextureLib();
        await refreshTargets();
        await refreshStaged();
    }
    async function refreshSpecList() {
        const sel = $('tfSpecList');
        const keep = sel.value;
        sel.innerHTML = '';
        const r = await api.tfListSpecs(S.pack);
        if (r.ok) {
            for (const it of r.data) {
                if (!it.ok) continue;
                const o = document.createElement('option');
                o.value = it.file;
                o.textContent = it.file;
                sel.appendChild(o);
            }
        }
        if (keep && Array.from(sel.options).some((o) => o.value === keep)) sel.value = keep;
    }
    async function openSpecFile(file) {
        const r = await api.tfReadSpec({ pack: S.pack, file });
        if (!r.ok) return msg('打开失败: ' + errText(r.error) + errHint(r.error), 'err');
        applySpec(r.data.spec, file);
        msg('已打开 ' + file, 'ok');
    }
    async function saveSpec() {
        let spec;
        try { spec = buildSpec(); } catch (e) { return msg(e.message, 'err'); }
        const file = S.name + '.json';
        const r = await api.tfSaveSpec({ pack: S.pack, file, spec });
        if (!r.ok) return msg('保存失败: ' + errText(r.error) + errHint(r.error), 'err');
        S.specFile = file;
        S.dirty = false;
        msg('已保存 ' + r.data.rel, 'ok');
        showIssues(spec);
        refreshSpecList();
    }
    async function applyToItem() {
        let spec;
        try { spec = buildSpec(); } catch (e) { return msg(e.message, 'err'); }
        const r = await api.tfApplyTexture({ pack: S.pack, spec });
        if (!r.ok) return msg('写入失败: ' + errText(r.error) + errHint(r.error), 'err');
        showIssues(spec);
        const notified = r.data && r.data.applied ? '（已填回物品编辑器）' : '';
        msg('已写入 ' + r.data.rel + notified, 'ok');
        S.dirty = false;
    }

    // ---------- 参考贴图 ----------
    async function loadReference(ref) {
        const r = await api.tfLoadTexture({ ref, pack: S.pack });
        if (!r.ok) return msg('取色失败: ' + errText(r.error) + errHint(r.error), 'err');
        const pal = r.data.palette || [];
        let added = 0;
        for (const e of pal) if (e.hex) { if (!S.palette.some((p) => p.hex === e.hex)) { addColor(e.hex); added++; } }
        S.source = { texture: ref, sha1: r.data.sha1 };
        const box = $('tfRefPreview');
        box.innerHTML = '';
        const img = document.createElement('img');
        img.src = r.data.dataUrl;
        img.width = Math.min(200, r.data.width * 8);
        box.appendChild(img);
        $('tfRefInfo').textContent = r.data.width + '×' + r.data.height + ' · ' + (r.data.distinct || pal.length) + ' 色 · 新增 ' + added;
        msg('已从 ' + ref + ' 取色（新增 ' + added + ' 色）', 'ok');
    }

    // ---------- 打开上下文（从物品/方块编辑器进来） ----------
    async function openForItem(ctx) {
        const id = ctx.id || S.name;
        const specFile = id + '.json';
        const r = await api.tfReadSpec({ pack: S.pack, file: specFile });
        if (r.ok) { applySpec(r.data.spec, specFile); return; }
        const ref = ctx.texture || (S.namespace + ':' + S.kind + '/' + id);
        const imp = await api.tfImportTexture({ ref, pack: S.pack });
        if (imp.ok) {
            const spec = imp.data.spec;
            spec.target = { namespace: S.namespace, kind: S.kind, name: id };
            applySpec(spec, null);
            msg('已从现有贴图 ' + ref + ' 导入（' + imp.data.colors + ' 色）', 'ok');
            return;
        }
        newCanvas(16);
        msg('新建 16×16（未找到该条目的现有贴图）', 'warn');
    }

    // ---------- 事件 ----------
    function bindUI() {
        for (const b of document.querySelectorAll('[data-tool]')) {
            b.addEventListener('click', () => {
                editor.setTool(b.dataset.tool);
                for (const x of document.querySelectorAll('[data-tool]')) x.classList.toggle('active', x === b);
            });
        }
        $('tfBrushSize').addEventListener('change', (e) => editor.setSize(parseInt(e.target.value, 10) || 1));
        $('tfUndo').addEventListener('click', () => { if (editor.undo()) { redraw(); S.dirty = true; } });
        $('tfRedo').addEventListener('click', () => { if (editor.redo()) { redraw(); S.dirty = true; } });
        $('tfZoomIn').addEventListener('click', () => { S.zoom = Math.min(32, (S.zoom || fitZoom()) + 1); redraw(); });
        $('tfZoomOut').addEventListener('click', () => { S.zoom = Math.max(1, (S.zoom || fitZoom()) - 1); redraw(); });
        $('tfFit').addEventListener('click', () => { S.zoom = 0; redraw(); });
        $('tfSwap').addEventListener('click', () => {
            const f = S.fg; S.fg = S.bg; S.bg = f;
            const fh = S.fgHex; S.fgHex = S.bgHex; S.bgHex = fh;
            $('tfFg').style.background = cssOf(S.fgHex);
            $('tfBg').style.background = cssOf(S.bgHex);
            editor.swapColors();
            renderPalette();
        });
        $('tfAddColor').addEventListener('click', () => {
            try { addColor(S.fgHex); msg('已加入色板 ' + S.fgHex, 'ok'); } catch (e) { msg(e.message, 'err'); }
        });
        $('tfPack').addEventListener('change', async (e) => {
            await selectPack(e.target.value);
            msg('');
        });
        $('tfKind').addEventListener('change', (e) => { S.kind = e.target.value; });
        $('tfName').addEventListener('change', (e) => { S.name = e.target.value.trim() || 'texture'; });
        $('tfNew').addEventListener('click', () => {
            if (S.dirty && !confirm('放弃当前未保存的绘制？')) return;
            newCanvas(parseInt($('tfSize').value, 10) || 16);
            msg('新建 ' + $('tfSize').value + '×' + $('tfSize').value, 'ok');
        });
        $('tfSpecList').addEventListener('change', (e) => { if (e.target.value) openSpecFile(e.target.value); });
        $('tfSaveSpec').addEventListener('click', saveSpec);
        $('tfApply').addEventListener('click', applyToItem);
        $('tfLibOpen').addEventListener('click', () => openLibTexture($('tfLib').value));
        $('tfTargetLoad').addEventListener('click', loadTarget);
        $('tfStageSave').addEventListener('click', stageCurrent);
        $('tfStageOpen').addEventListener('click', openStaged);
        $('tfStageExport').addEventListener('click', exportStaged);
        $('tfStageDel').addEventListener('click', deleteStaged);
        $('tfRefBtn').addEventListener('click', () => {
            const ref = $('tfRefInput').value.trim();
            if (!ref) return msg('先填贴图引用，如 minecraft:item/iron_ingot', 'err');
            loadReference(ref);
        });
        $('tfRefFile').addEventListener('click', async () => {
            const r = await api.tfPickTextureFile();
            if (!r.ok) { msg(errText(r.error) + errHint(r.error), 'err'); return; }
            if (!r.data) {
                // 原生 Electron 取消 = 静默；DSH 网页宿主的 showOpenDialog 永远返回 canceled → 给替代路径
                if (window.__cpeShim) msg('当前是网页宿主（DSH）：文件选择不可用，直接填 ns:path，如 minecraft:item/iron_ingot', 'warn');
                return;
            }
            await loadReference(r.data);
        });
        window.addEventListener('resize', () => { if (!S.zoom) redraw(); });
        window.addEventListener('keydown', (e) => {
            const tag = (e.target && e.target.tagName) || '';
            if (tag === 'INPUT' || tag === 'SELECT' || tag === 'TEXTAREA') return;
            const k = e.key.toLowerCase();
            if (e.ctrlKey && k === 'z') { e.preventDefault(); if (editor.undo()) { redraw(); S.dirty = true; } return; }
            if (e.ctrlKey && k === 'y') { e.preventDefault(); if (editor.redo()) { redraw(); S.dirty = true; } return; }
            if (e.ctrlKey && k === 's') { e.preventDefault(); saveSpec(); return; }
            if (e.ctrlKey && k === 'enter') { e.preventDefault(); applyToItem(); return; }
            if (k === 'b') clickTool('brush');
            else if (k === 'e') clickTool('eraser');
            else if (k === 'g') clickTool('fill');
            else if (k === 'i') clickTool('pick');
            else if (k === 'x') $('tfSwap').click();
        });
    }
    function clickTool(t) {
        const b = document.querySelector(`[data-tool="${t}"]`);
        if (b) b.click();
    }

    // ---------- 启动 ----------
    async function boot() {
        bindUI();
        setFG('#FFFFFF');
        setBG('#000000');
        if (!api) return msg('preload 未加载', 'err');
        const r = await api.tfListPacks();
        if (!r.ok) return msg('加载包失败: ' + errText(r.error) + errHint(r.error), 'err');
        for (const p of r.data) {
            const o = document.createElement('option');
            o.value = p.name; o.dataset.ns = p.namespace; o.textContent = p.name;
            $('tfPack').appendChild(o);
        }
        if (!r.data.length) return msg('没有内容包（先在编辑器里新建一个包）', 'err');
        await selectPack(r.data[0].name);

        const ctxRes = await api.tfGetContext();
        const ctx = ctxRes && ctxRes.ok ? ctxRes.data : null;
        S.ctx = ctx;
        if (ctx && ctx.pack && r.data.some((p) => p.name === ctx.pack)) {
            $('tfPack').value = ctx.pack;
            await selectPack(ctx.pack);
            S.namespace = ctx.namespace || S.namespace;
            S.kind = ctx.kind === 'block' ? 'block' : 'item';
            S.name = ctx.id || 'texture';
            $('tfKind').value = S.kind;
            $('tfName').value = S.name;
            await openForItem(ctx);
        } else {
            newCanvas(16);
        }

        // 窗口已开着时从物品编辑器再次「画贴图」→ 主进程推新上下文过来
        if (api.onTextureForgeContext) {
            api.onTextureForgeContext(async (next) => {
                if (!next || !next.pack) return;
                S.ctx = next;
                $('tfPack').value = next.pack;
                await selectPack(next.pack);
                S.namespace = next.namespace || S.namespace;
                S.kind = next.kind === 'block' ? 'block' : 'item';
                S.name = next.id || 'texture';
                $('tfKind').value = S.kind;
                $('tfName').value = S.name;
                await openForItem(next);
            });
        }
    }

    boot().catch((e) => msg('启动失败: ' + errText(e), 'err'));
})();
