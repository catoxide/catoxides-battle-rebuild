// inputEcho.js - 输入框「悬浮延长条」（Excel 单元格越界显示的同款思路）
//
// 问题：id 比输入框宽时，框里只能看到前半段（`catoxidesbattlerebuild:long...`），
// 想核对尾部就得点进去左右拖光标。
//
// 做法：鼠标悬浮在输入框上时，如果内容比框宽，就在**框的右侧**浮出一条只读延长条，
// 显示完整内容；鼠标移开即消失。延长条不接收鼠标事件（pointer-events:none），
// 所以不会打断点击/输入。
//
// 边界（用户要求"除非出屏去了"）：
//   · 右侧空间不足时先把宽度压到屏幕内（mode='clamped'）；
//   · 压到比最小宽度还窄（贴着屏幕右边）时，改为向左铺、贴着右边缘显示尾部（mode='shifted'）；
//   · 连最小宽度都放不下 → 不显示（show=false）。
//
// 纯几何逻辑在 computeEchoLayout() 里，Node 可单测；DOM 胶水只负责取 rect/字体。
'use strict';

/** 最小可读宽度：小于这个值就不弹（弹出来也看不清） */
const MIN_WIDTH = 60;
/** 离屏幕右边缘至少留这么多 */
const MARGIN = 8;
/** 与输入框之间的间隙 */
const GAP = 2;

/**
 * 计算延长条的位置与宽度（纯函数）。
 * @param {{left:number,right:number,top:number,height:number}} rect 输入框屏幕矩形
 * @param {number} contentWidth 内容自然宽度（input.scrollWidth）
 * @param {number} viewportW 视口宽度
 * @param {{gap?:number,margin?:number,minWidth?:number}} [opts]
 * @returns {{show:boolean,left:number,top:number,width:number,height:number,mode:string}}
 *   mode: 'right' 右侧展开 | 'clamped' 压到屏幕内 | 'shifted' 向右贴边、向左铺 | 'hidden' 不显示
 */
function computeEchoLayout(rect, contentWidth, viewportW, opts = {}) {
    const gap = opts.gap == null ? GAP : opts.gap;
    const margin = opts.margin == null ? MARGIN : opts.margin;
    const minWidth = opts.minWidth == null ? MIN_WIDTH : opts.minWidth;
    const top = rect.top;
    const height = rect.height;
    // +16：输入框左右 padding，让文字不贴边
    const needed = Math.max(contentWidth + 16, minWidth);
    const maxRight = viewportW - margin;

    let left = rect.right + gap;
    let width = needed;
    let mode = 'right';

    if (left + width > maxRight) {
        width = maxRight - left;
        mode = 'clamped';
        if (width < minWidth) {
            // 右边几乎没空间：贴着屏幕右侧，向左铺（可能盖住输入框右半，但能看全尾部）
            width = Math.min(needed, maxRight - margin);
            left = Math.max(margin, maxRight - width);
            mode = 'shifted';
        }
    }
    if (width < minWidth || width < 20) {
        return { show: false, left: rect.right + gap, top, width: 0, height, mode: 'hidden' };
    }
    return { show: true, left, top, width, height, mode };
}

/**
 * 开始监听（幂等）。没有 DOM 时直接返回（Node 测试只 require 纯函数）。
 * @param {object} [doc] 注入 document（测试用；默认 window.document）
 */
function init(doc) {
    const document_ = doc || (typeof document !== 'undefined' ? document : null);
    if (!document_ || document_.__inputEchoReady) return;
    document_.__inputEchoReady = true;

    let echo = null;
    let current = null;

    const isTextInput = (el) => {
        if (!el || el.tagName !== 'INPUT') return false;
        const t = (el.getAttribute('type') || 'text').toLowerCase();
        return ['text', 'search', 'url', 'email', 'tel'].includes(t);
    };

    const ensureEcho = () => {
        if (echo && echo.isConnected) return echo;
        echo = document_.createElement('div');
        echo.className = 'inp-echo';
        echo.setAttribute('aria-hidden', 'true');
        document_.body.appendChild(echo);
        return echo;
    };

    const hide = () => { if (echo) echo.style.display = 'none'; current = null; };

    /**
     * 这个元素被截断时该显示什么：输入框取 value；其它元素取 title（列表行/表格单元格
     * 都是把完整 id 挂 title）或显式的 data-echo。
     */
    const echoTextOf = (el) => {
        if (isTextInput(el)) return el.value || '';
        if (el.dataset && el.dataset.echo) return el.dataset.echo;
        return el.getAttribute ? (el.getAttribute('title') || '') : '';
    };

    const showFor = (el) => {
        if (!el) return hide();
        const text = echoTextOf(el);
        if (!text) return hide();
        // 内容没超出可见宽度就不用弹（短 id / 短名字 / 没被截断的元素）
        const contentW = el.scrollWidth;
        if (contentW <= el.clientWidth + 1) return hide();

        const rect = el.getBoundingClientRect();
        const vw = (document_.defaultView && document_.defaultView.innerWidth) || 0;
        const layout = computeEchoLayout(rect, contentW, vw);
        if (!layout.show) return hide();

        const box = ensureEcho();
        const cs = document_.defaultView.getComputedStyle(el);
        box.textContent = text;
        // 逐项复制字体（font 简写在部分环境下取不到值，会退回默认字体）
        box.style.fontFamily = cs.fontFamily;
        box.style.fontSize = cs.fontSize;
        box.style.fontWeight = cs.fontWeight;
        box.style.letterSpacing = cs.letterSpacing;
        box.style.display = 'block';
        box.style.left = layout.left + 'px';
        box.style.top = layout.top + 'px';
        box.style.width = layout.width + 'px';
        box.style.height = layout.height + 'px';
        box.style.lineHeight = layout.height + 'px';
        box.title = text;
        // 空间被压过（clamped）时整串仍放不下：中间省略，保证头尾都能看到
        if (window.IdDisplay && box.scrollWidth > box.clientWidth + 1) {
            const ratio = box.clientWidth / Math.max(1, box.scrollWidth);
            const approx = Math.max(8, Math.floor(text.length * ratio) - 1);
            box.textContent = window.IdDisplay.middleEllipsis(text, approx);
        }
        current = el;
    };

    document_.addEventListener('mouseover', (e) => {
        const t = e.target;
        if (t && t.nodeType === 1) showFor(t);
    }, true);

    document_.addEventListener('mouseout', (e) => {
        const t = e.target;
        if (t === current) hide();
    }, true);

    // 键盘用户 / 点进窄输入框：聚焦也延长（看着和悬停一样）
    document_.addEventListener('focusin', (e) => {
        const t = e.target;
        if (isTextInput(t)) showFor(t);
    }, true);

    // 拖列宽 / 拖分隔条：鼠标按在分隔条上时不是 input，拖完松手再按焦点框重算一次，
    // 否则「拉窄以后延长条不出现」——这是空间受限场景的主要形态。
    document_.addEventListener('pointerup', () => {
        const active = document_.activeElement;
        if (isTextInput(active)) showFor(active);
    }, true);

    // 输入 / 失焦 / 滚动 / 改窗口 → 位置或内容已变，直接收起（再次悬浮会重新计算）
    document_.addEventListener('input', (e) => { if (e.target === current) showFor(current); }, true);
    document_.addEventListener('focusout', (e) => { if (e.target === current) hide(); }, true);
    document_.addEventListener('scroll', hide, true);
    if (document_.defaultView) document_.defaultView.addEventListener('resize', hide);
}

const InputEcho = { computeEchoLayout, init, MIN_WIDTH, MARGIN, GAP };

if (typeof module === 'object' && module.exports) module.exports = InputEcho;
if (typeof window !== 'undefined') {
    window.InputEcho = InputEcho;
    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', () => init());
    } else {
        init();
    }
}
