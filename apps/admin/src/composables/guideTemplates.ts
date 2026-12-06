/**
 * 成套模板（需求书 A6）。
 *
 * 模板就是「一份排好的文档」——套用即整篇替换，运营只改文字。
 * 这里的 id 是固定字符串而不是随机 uid：同一套模板每次打开都是同一份结构，
 * 方便以后按模板 id 做统计（哪套被用得最多）。
 *
 * 五套覆盖五种场景：简约（正式信息）、活泼（招新/活动）、手账（生活攻略）、
 * 正式（通知/须知）、夜间（深色发布）。
 */
import type {Row} from './useGuideDocument'

type Tpl = {id: string; name: string; hint: string; doc: Row}

const STYLES = {
  st_h1: {fontSize: 30, fontWeight: 600, color: '#1F3A2E', lineHeight: 1.3},
  st_lead: {fontSize: 15, color: '#4B6459', lineHeight: 1.8},
  st_body: {fontSize: 16, color: '#333333', lineHeight: 1.9},
  st_tip: {fontSize: 14, color: '#3D5A4C', lineHeight: 1.7},
  st_num: {fontSize: 20, fontWeight: 600, color: '#2E6B4F', lineHeight: 1.2},
}

function el(id: string, type: string, role: string, childIndex: number, rect: Row, style: Row, extra: Row = {}): Row {
  return {
    id,
    type,
    role,
    parentId: null,
    childIndex,
    zOrder: childIndex,
    rect: {y: 0.02, h: null, ...rect},
    hStrategy: 'CONTENT',
    styleRefIds: [],
    inlineStyle: style,
    imageUrl: null,
    locked: false,
    visible: true,
    ...extra,
  }
}

function sentence(id: string, elementId: string, order: number, text: string) {
  return {id, elementId, order, text}
}

/** 简约：深色标题 + 白卡片正文 + 浅绿提示，最稳的一套。 */
const minimal: Row = {
  schema: 'guide-layout/1',
  assets: [],
  styles: STYLES,
  elements: [
    el('t1', 'title', 'body', 0, {x: 0.04, w: 0.92}, {fontSize: 30, fontWeight: 600, color: '#1F3A2E', lineHeight: 1.3}),
    el('d1', 'text', 'body', 1, {x: 0.04, w: 0.92, y: 0.01}, {fontSize: 15, color: '#4B6459', lineHeight: 1.8}),
    el('s1', 'frame', 'decorative', 2, {x: 0.04, w: 0.92, y: 0.02}, {shapeKind: 'divider', shapeFill: '#D9E7DF'}, {name: '分隔线'}),
    el('b1', 'text', 'body', 3, {x: 0.04, w: 0.92, y: 0.02}, {
      fontSize: 16, color: '#333333', lineHeight: 1.9,
      boxBg: '#FFFFFF', boxRadius: 12, boxPad: 16, boxShadow: 2, boxBorder: 1, boxBorderColor: '#EDF2EF',
    }),
    el('n1', 'text', 'body', 4, {x: 0.04, w: 0.92, y: 0.02}, {
      fontSize: 14, color: '#3D5A4C', lineHeight: 1.7,
      boxBg: '#F2F7F4', boxRadius: 8, boxPad: 12, boxBorder: 1, boxBorderColor: '#D9E7DF',
    }),
  ],
  sentences: [
    sentence('s_t1', 't1', 0, '在这里写标题'),
    sentence('s_d1', 'd1', 1, '一句话说明这篇攻略解决什么问题。'),
    sentence('s_b1', 'b1', 2, '第一段正文。一句话写一件事，读者长按就能复制。'),
    sentence('s_b2', 'b1', 3, '第二段正文。'),
    sentence('s_n1', 'n1', 4, '提示：这里放关键提醒，比如截止时间。'),
  ],
  readingOrder: [],
}

/** 活泼：大色块标题带 + 圆形标记 + 两段卡片，适合招新/活动。 */
const lively: Row = {
  schema: 'guide-layout/1',
  assets: [],
  styles: STYLES,
  elements: [
    el('hero', 'text', 'body', 0, {x: 0.04, w: 0.92}, {
      fontSize: 26, fontWeight: 600, color: '#FFFFFF', lineHeight: 1.35,
      boxBg: '#2E6B4F', boxRadius: 16, boxPad: 20, boxShadow: 3,
    }),
    el('dot', 'frame', 'decorative', 1, {x: 0.44, w: 0.12, y: 0.02}, {shapeKind: 'circle', shapeFill: '#F2C14E', aspectRatio: 1}, {name: '圆形贴纸'}),
    el('b1', 'text', 'body', 2, {x: 0.04, w: 0.92, y: 0.03}, {
      fontSize: 16, color: '#333333', lineHeight: 1.9,
      boxBg: '#FFFFFF', boxRadius: 14, boxPad: 16, boxShadow: 2, boxBorder: 1, boxBorderColor: '#EDF2EF',
    }),
    el('tip', 'text', 'body', 3, {x: 0.04, w: 0.92, y: 0.02}, {
      fontSize: 14, color: '#7A4B00', lineHeight: 1.7,
      boxBg: '#FFF7E6', boxRadius: 12, boxPad: 12, boxBorder: 1, boxBorderColor: '#F0D9A8',
    }),
  ],
  sentences: [
    sentence('s_hero', 'hero', 0, '招新｜我们在找你'),
    sentence('s_b1', 'b1', 1, '先写「谁适合来」，一句话说清门槛。'),
    sentence('s_b2', 'b1', 2, '再写「来了做什么」，两三句就够。'),
    sentence('s_tip', 'tip', 3, '报名截止：10 月 20 日，扫码进群。'),
  ],
  readingOrder: [],
}

/** 手账：米白底、细框、编号步骤，适合流程类攻略。 */
const journal: Row = {
  schema: 'guide-layout/1',
  assets: [],
  styles: STYLES,
  elements: [
    el('t1', 'title', 'body', 0, {x: 0.06, w: 0.88}, {fontSize: 26, fontWeight: 600, color: '#4A3A22', lineHeight: 1.35}),
    el('s1', 'frame', 'decorative', 1, {x: 0.06, w: 0.88, y: 0.015}, {shapeKind: 'divider', shapeFill: '#E3D5BC'}, {name: '分隔线'}),
    el('n1', 'text', 'body', 2, {x: 0.06, w: 0.88, y: 0.02}, {fontSize: 20, fontWeight: 600, color: '#8A6100', lineHeight: 1.2}),
    el('b1', 'text', 'body', 3, {x: 0.06, w: 0.88, y: 0.01}, {
      fontSize: 16, color: '#3F3628', lineHeight: 1.95,
      boxBg: '#FFFDF7', boxRadius: 6, boxPad: 16, boxBorder: 1, boxBorderColor: '#E3D5BC',
    }),
    el('n2', 'text', 'body', 4, {x: 0.06, w: 0.88, y: 0.03}, {fontSize: 20, fontWeight: 600, color: '#8A6100', lineHeight: 1.2}),
    el('b2', 'text', 'body', 5, {x: 0.06, w: 0.88, y: 0.01}, {
      fontSize: 16, color: '#3F3628', lineHeight: 1.95,
      boxBg: '#FFFDF7', boxRadius: 6, boxPad: 16, boxBorder: 1, boxBorderColor: '#E3D5BC',
    }),
  ],
  sentences: [
    sentence('s_t1', 't1', 0, '手账式标题'),
    sentence('s_n1', 'n1', 1, '第 1 步'),
    sentence('s_b1', 'b1', 2, '这一步要做的事，一句话。'),
    sentence('s_n2', 'n2', 3, '第 2 步'),
    sentence('s_b2', 'b2', 4, '这一步要做的事，一句话。'),
  ],
  readingOrder: [],
}

/** 正式：无大色块、细描边白卡片、灰色提示条，适合通知/须知。 */
const formal: Row = {
  schema: 'guide-layout/1',
  assets: [],
  styles: STYLES,
  elements: [
    el('t1', 'title', 'body', 0, {x: 0.07, w: 0.86}, {fontSize: 28, fontWeight: 600, color: '#2B2F36', lineHeight: 1.35}),
    el('img1', 'image', 'decorative', 1, {x: 0.07, w: 0.86, y: 0.02}, {imgFit: 'aspectFill', imgRatio: '16:9'}, {
      name: '图片位', imageUrl: 'https://example.invalid/replace-with-your-image.png',
    }),
    el('b1', 'text', 'body', 2, {x: 0.07, w: 0.86, y: 0.03}, {
      fontSize: 16, color: '#2B2F36', lineHeight: 1.9,
      boxBg: '#FFFFFF', boxRadius: 4, boxPad: 16, boxShadow: 1, boxBorder: 1, boxBorderColor: '#E5E7EB',
    }),
    el('n1', 'text', 'body', 3, {x: 0.07, w: 0.86, y: 0.02}, {
      fontSize: 14, color: '#4B5563', lineHeight: 1.7,
      boxBg: '#F5F6F7', boxRadius: 4, boxPad: 12, boxBorder: 1, boxBorderColor: '#E5E7EB',
    }),
  ],
  sentences: [
    sentence('s_t1', 't1', 0, '在这里写标题'),
    sentence('s_b1', 'b1', 1, '第一段正文，写清什么时候、在哪、谁能办。'),
    sentence('s_b2', 'b1', 2, '第二段正文，一句话一件事，读者长按就能复制。'),
    sentence('s_n1', 'n1', 3, '提示：这里放注意事项，比如截止时间或需要带的材料。'),
  ],
  readingOrder: [],
}

/** 夜间：深灰底 + 冷色文字 + 深色分隔线，不跟随主题换色。 */
const dark: Row = {
  schema: 'guide-layout/1',
  assets: [],
  styles: STYLES,
  elements: [
    el('t1', 'title', 'body', 0, {x: 0.06, w: 0.88}, {fontSize: 30, fontWeight: 600, color: '#EDEFF2', lineHeight: 1.3}),
    el('img1', 'image', 'decorative', 1, {x: 0.06, w: 0.88, y: 0.02}, {imgFit: 'aspectFill', imgRatio: '16:9'}, {
      name: '图片位', imageUrl: 'https://example.invalid/replace-with-your-image.png',
    }),
    el('b1', 'text', 'body', 2, {x: 0.06, w: 0.88, y: 0.03}, {
      fontSize: 16, color: '#EDEFF2', lineHeight: 1.95,
      boxBg: '#1E2228', boxRadius: 10, boxPad: 16, boxBorder: 1, boxBorderColor: '#333A44',
    }),
    el('d1', 'frame', 'decorative', 3, {x: 0.06, w: 0.88, y: 0.02}, {shapeKind: 'divider', shapeFill: '#11151A'}, {name: '分隔线'}),
    el('n1', 'text', 'body', 4, {x: 0.06, w: 0.88, y: 0.02}, {
      fontSize: 14, color: '#C9D1DB', lineHeight: 1.7,
      boxBg: '#262B33', boxRadius: 8, boxPad: 12, boxBorder: 1, boxBorderColor: '#3A424D',
    }),
  ],
  sentences: [
    sentence('s_t1', 't1', 0, '在这里写标题'),
    sentence('s_b1', 'b1', 1, '第一段正文，深色版适合夜间发布的活动和提醒。'),
    sentence('s_b2', 'b1', 2, '第二段正文，文字尽量短，深底上长段落不好读。'),
    sentence('s_n1', 'n1', 3, '提示：这里放关键提醒，比如集合时间和地点。'),
  ],
  readingOrder: [],
}

export const GUIDE_TEMPLATES: Tpl[] = [
  {id: 'minimal', name: '简约', hint: '深色标题 + 白卡片正文 + 提示块，信息类攻略最稳', doc: minimal},
  {id: 'lively', name: '活泼', hint: '绿色大标题带 + 圆形贴纸，招新、活动用', doc: lively},
  {id: 'journal', name: '手账', hint: '米白细框 + 编号步骤，流程类攻略用', doc: journal},
  {id: 'formal', name: '正式', hint: '无大色块 + 细描边白卡片 + 灰色提示条，通知、须知用', doc: formal},
  {id: 'dark', name: '夜间', hint: '深灰底 + 冷色文字 + 深色分隔线，夜间发布用（不随主题换色）', doc: dark},
]
