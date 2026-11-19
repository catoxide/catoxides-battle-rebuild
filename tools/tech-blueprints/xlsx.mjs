// 最小 xlsx 读取器：zip 中央目录 + inflateRaw + sheet XML。
// 只覆盖本项目用到的写法（inlineStr / 数字 / 共享字符串），不做样式与公式求值。
import fs from "node:fs";
import zlib from "node:zlib";

const EOCD_SIGNATURE = 0x06054b50;
const CD_SIGNATURE = 0x02014b50;

function readZipEntries(buffer) {
    let eocd = -1;
    const lowerBound = Math.max(0, buffer.length - 22 - 0xffff);
    for (let i = buffer.length - 22; i >= lowerBound; i--) {
        if (buffer.readUInt32LE(i) === EOCD_SIGNATURE) {
            eocd = i;
            break;
        }
    }
    if (eocd < 0) {
        throw new Error("不是合法的 xlsx（找不到 zip 中央目录）");
    }
    const count = buffer.readUInt16LE(eocd + 10);
    const cdOffset = buffer.readUInt32LE(eocd + 16);
    const entries = new Map();
    let p = cdOffset;
    for (let i = 0; i < count; i++) {
        if (buffer.readUInt32LE(p) !== CD_SIGNATURE) {
            throw new Error(`zip 中央目录第 ${i} 项损坏`);
        }
        const method = buffer.readUInt16LE(p + 10);
        const compressedSize = buffer.readUInt32LE(p + 20);
        const nameLength = buffer.readUInt16LE(p + 28);
        const extraLength = buffer.readUInt16LE(p + 30);
        const commentLength = buffer.readUInt16LE(p + 32);
        const localOffset = buffer.readUInt32LE(p + 42);
        const name = buffer.toString("utf8", p + 46, p + 46 + nameLength);
        if (!name.endsWith("/")) {
            const localNameLength = buffer.readUInt16LE(localOffset + 26);
            const localExtraLength = buffer.readUInt16LE(localOffset + 28);
            const dataStart = localOffset + 30 + localNameLength + localExtraLength;
            const raw = buffer.subarray(dataStart, dataStart + compressedSize);
            entries.set(name, method === 0 ? Buffer.from(raw) : zlib.inflateRawSync(raw));
        }
        p += 46 + nameLength + extraLength + commentLength;
    }
    return entries;
}

const NAMED_ENTITIES = { amp: "&", lt: "<", gt: ">", quot: "\"", apos: "'" };

export function decodeXml(text) {
    return text.replace(/&(#x?[0-9a-fA-F]+|[a-zA-Z]+);/g, (match, body) => {
        if (body.startsWith("#")) {
            const hex = body[1] === "x" || body[1] === "X";
            const code = parseInt(hex ? body.slice(2) : body.slice(1), hex ? 16 : 10);
            return Number.isFinite(code) ? String.fromCodePoint(code) : match;
        }
        return NAMED_ENTITIES[body] ?? match;
    });
}

function columnIndex(letters) {
    let index = 0;
    for (const ch of letters) {
        index = index * 26 + (ch.charCodeAt(0) - 64);
    }
    return index - 1;
}

function textOf(xml) {
    // <is> 里可能是 <t> 或若干 <r><t>；拼起来即可
    let out = "";
    for (const match of xml.matchAll(/<t\b[^>]*>([\s\S]*?)<\/t>/g)) {
        out += match[1];
    }
    return decodeXml(out);
}

function parseSheet(xml, sharedStrings) {
    const rows = [];
    for (const rowMatch of xml.matchAll(/<row\b([^>]*)>([\s\S]*?)<\/row>/g)) {
        const rowAttr = rowMatch[1];
        const rowNumber = /r="(\d+)"/.exec(rowAttr);
        const cells = [];
        for (const cellMatch of rowMatch[2].matchAll(/<c\b([^>]*?)(?:\/>|>([\s\S]*?)<\/c>)/g)) {
            const attrs = cellMatch[1] ?? "";
            const body = cellMatch[2] ?? "";
            const ref = /r="([A-Z]+)(\d+)"/.exec(attrs);
            if (!ref) {
                continue;
            }
            const type = /t="([^"]+)"/.exec(attrs)?.[1] ?? "";
            const col = columnIndex(ref[1]);
            let value;
            if (type === "inlineStr") {
                value = textOf(body);
            } else if (type === "s") {
                const index = Number(/<v>([\s\S]*?)<\/v>/.exec(body)?.[1]);
                value = sharedStrings[index] ?? "";
            } else if (type === "str") {
                value = textOf(/<v>([\s\S]*?)<\/v>/.exec(body)?.[1] ?? "");
            } else if (type === "b") {
                value = /<v>1<\/v>/.test(body);
            } else {
                const raw = /<v>([\s\S]*?)<\/v>/.exec(body)?.[1];
                if (raw == null || raw === "") {
                    continue;
                }
                const number = Number(raw);
                value = Number.isFinite(number) ? number : decodeXml(raw);
            }
            cells[col] = value;
        }
        rows[Number(rowNumber?.[1] ?? rows.length + 1) - 1] = cells;
    }
    for (let i = 0; i < rows.length; i++) {
        rows[i] ??= [];
    }
    return rows;
}

/** 读取工作簿：返回 [{ name, rows }]，rows[row][col] 为字符串 / 数字 / undefined。 */
export function readWorkbook(file) {
    const entries = readZipEntries(fs.readFileSync(file));
    const read = (name) => {
        const data = entries.get(name);
        if (!data) {
            throw new Error(`xlsx 缺少条目 ${name}`);
        }
        return data.toString("utf8");
    };

    const sharedStrings = [];
    if (entries.has("xl/sharedStrings.xml")) {
        for (const match of read("xl/sharedStrings.xml").matchAll(/<si\b[^>]*>([\s\S]*?)<\/si>/g)) {
            sharedStrings.push(textOf(match[1]));
        }
    }

    const workbookXml = read("xl/workbook.xml");
    const relsXml = read("xl/_rels/workbook.xml.rels");
    const targets = new Map();
    for (const match of relsXml.matchAll(/<Relationship\b([^>]*)\/>/g)) {
        const attrs = match[1];
        const id = /Id="([^"]+)"/.exec(attrs)?.[1];
        const target = /Target="([^"]+)"/.exec(attrs)?.[1];
        if (id && target) {
            targets.set(id, target.startsWith("/") ? target.slice(1) : `xl/${target}`);
        }
    }

    const sheets = [];
    for (const match of workbookXml.matchAll(/<sheet\b([^>]*)\/>/g)) {
        const attrs = match[1];
        const name = decodeXml(/name="([^"]*)"/.exec(attrs)?.[1] ?? "");
        const relId = /r:id="([^"]+)"/.exec(attrs)?.[1];
        const target = relId ? targets.get(relId) : null;
        if (!target) {
            throw new Error(`工作表 ${name} 找不到 rels 目标`);
        }
        sheets.push({ name, rows: parseSheet(read(target), sharedStrings) });
    }
    return sheets;
}
