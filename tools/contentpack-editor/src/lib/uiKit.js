// uiKit.js - 编辑器里反复出现的 DOM 小工具（掉落表编辑器先从自己抽起）
//
//   UI.el(tag, class, text)                 建元素
//   UI.btn(label, className, onClick, title) 建按钮
//   UI.clear(node)                          清空子节点
//   UI.copyText(text) → Promise<boolean>    复制（Electron 里 navigator.clipboard 可用；
//                                           失败回退隐藏 textarea + execCommand）
//   UI.openTextDialog({title,label,value,rows,placeholder,confirmLabel,validate})
//       → Promise<string|null>              多行文本对话框；validate 返回错误字符串时保留窗口并提示
//
// 不依赖第三方库；对话框样式在 styles.css 的 .ui-dialog*。

'use strict';

(function () {
    function el(tag, cls, text) {
        const e = document.createElement(tag);
        if (cls) e.className = cls;
        if (text !== undefined) e.textContent = text;
        return e;
    }

    function btn(label, cls, onClick, title) {
        const b = el('button', 'btn ' + (cls || 'ghost small'), label);
        if (title) b.title = title;
        if (onClick) b.addEventListener('click', onClick);
        return b;
    }

    function clear(node) {
        if (!node) return;
        while (node.firstChild) node.removeChild(node.firstChild);
    }

    function fallbackCopy(text) {
        try {
            const ta = document.createElement('textarea');
            ta.value = text;
            ta.setAttribute('readonly', 'readonly');
            ta.style.position = 'fixed';
            ta.style.left = '-9999px';
            ta.style.top = '0';
            document.body.appendChild(ta);
            ta.select();
            const ok = document.execCommand('copy');
            document.body.removeChild(ta);
            return !!ok;
        } catch {
            return false;
        }
    }

    function copyText(text) {
        const s = String(text === undefined || text === null ? '' : text);
        if (navigator.clipboard && typeof navigator.clipboard.writeText === 'function') {
            return navigator.clipboard.writeText(s).then(() => true).catch(() => fallbackCopy(s));
        }
        return Promise.resolve(fallbackCopy(s));
    }

    let activeDialog = false;

    /**
     * 多行文本对话框（替代 askText 的单行输入；用于批量物品、children JSON、组件值）。
     * @param {{title?:string,label?:string,value?:string,rows?:number,placeholder?:string,
     *          confirmLabel?:string,cancelLabel?:string,
     *          validate?:(text:string)=>(string|null|undefined)}} opts
     * @returns {Promise<string|null>}
     */
    function openTextDialog(opts) {
        const o = opts || {};
        return new Promise((resolve) => {
            if (activeDialog) { resolve(null); return; }
            activeDialog = true;
            const overlay = el('div', 'ui-dialog-overlay');
            const card = el('div', 'ui-dialog-card');
            const title = el('div', 'ui-dialog-title', o.title || '');
            card.appendChild(title);
            if (o.label) card.appendChild(el('div', 'ui-dialog-label', o.label));
            const ta = el('textarea', 'ui-dialog-textarea');
            ta.rows = Number(o.rows) > 0 ? Number(o.rows) : 8;
            ta.value = o.value === undefined || o.value === null ? '' : String(o.value);
            if (o.placeholder) ta.placeholder = o.placeholder;
            ta.spellcheck = false;
            card.appendChild(ta);
            const err = el('div', 'ui-dialog-error');
            card.appendChild(err);
            const actions = el('div', 'ui-dialog-actions');
            const cancel = btn(o.cancelLabel || '取消', 'ghost', () => finish(null));
            const ok = btn(o.confirmLabel || '确定', 'accent', () => {
                const text = ta.value;
                if (typeof o.validate === 'function') {
                    const msg = o.validate(text);
                    if (msg) { err.textContent = String(msg); return; }
                }
                finish(text);
            });
            actions.appendChild(cancel);
            actions.appendChild(ok);
            card.appendChild(actions);
            overlay.appendChild(card);
            document.body.appendChild(overlay);

            let done = false;
            function finish(value) {
                if (done) return;
                done = true;
                activeDialog = false;
                document.removeEventListener('keydown', onKey);
                overlay.remove();
                resolve(value);
            }
            function onKey(e) {
                if (e.key === 'Escape') { e.preventDefault(); finish(null); }
                else if (e.key === 'Enter' && (e.ctrlKey || e.metaKey)) { e.preventDefault(); ok.click(); }
            }
            document.addEventListener('keydown', onKey);
            overlay.addEventListener('mousedown', (e) => { if (e.target === overlay) finish(null); });
            requestAnimationFrame(() => { ta.focus(); ta.select(); });
        });
    }

    window.UI = { el, btn, clear, copyText, openTextDialog };
})();
