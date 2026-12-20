// The document editor the app runs in a WebView: the web's TipTap editor with the same schema - so nothing the web
// writes is dropped when the phone saves - and a toolbar above the keyboard. The page talks to the app through
// `window.OrknuxEditor` (ready, changed, unreadable, openDocument, openLink) and is driven through `window.orknux`.
import { Editor, Mark, Node, getSchema, mergeAttributes } from '@tiptap/core';
import { NodeSelection } from '@tiptap/pm/state';
import { StarterKit } from '@tiptap/starter-kit';
import { Table, TableCell, TableHeader, TableRow } from '@tiptap/extension-table';
import { TaskItem } from '@tiptap/extension-task-item';
import { TaskList } from '@tiptap/extension-task-list';
import { Color, TextStyle } from '@tiptap/extension-text-style';

import undoIcon from './icons/undo.svg';
import redoIcon from './icons/redo.svg';
import boldIcon from './icons/bold.svg';
import italicIcon from './icons/italic.svg';
import underlineIcon from './icons/underline.svg';
import strikeIcon from './icons/strikethrough.svg';
import paletteIcon from './icons/palette.svg';
import bulletIcon from './icons/list.svg';
import orderedIcon from './icons/list-ordered.svg';
import todoIcon from './icons/list-todo.svg';
import linkIcon from './icons/link.svg';
import tableIcon from './icons/table.svg';
import ruleIcon from './icons/minus.svg';
import eraserIcon from './icons/eraser.svg';
import typeIcon from './icons/type.svg';
import chevronIcon from './icons/chevron-down.svg';
import openIcon from './icons/external-link.svg';

const INDENT = '<svg viewBox="0 0 24 24" fill="none" stroke="white" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M21 6H11M21 12H11M21 18H11M3 8l4 4-4 4"/></svg>';
const OUTDENT = '<svg viewBox="0 0 24 24" fill="none" stroke="white" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M21 6H11M21 12H11M21 18H11M7 8l-4 4 4 4"/></svg>';

/** The web's text colours (DocumentColour.tsx), chosen for its white paper, which this page is too. */
const TEXT_COLOURS = ['#1f1f23', '#6b6b74', '#c00000', '#e36c09', '#b8860b', '#2e7d32', '#00838f', '#1d4ed8', '#6a1b9a', '#ad1457'];

const app = window.OrknuxEditor;
function tell(name, ...args) {
  try {
    if (app && typeof app[name] === 'function') app[name](...args);
  } catch {
    // The app went away; nothing to tell.
  }
}

let workspaceId = '';

// -- The schema: the web's documentExtensions, without its React views --------------------------------------------

/** A picture, at its width in percent of the text, with its caption under it; changed on the web. */
const DocumentImage = Node.create({
  name: 'image',
  group: 'block',
  atom: true,
  addAttributes() {
    return { artifact: { default: null }, src: { default: null }, alt: { default: null }, caption: { default: null }, width: { default: null } };
  },
  parseHTML() {
    return [{ tag: 'figure[data-artifact]', getAttrs: (dom) => ({ artifact: dom.getAttribute('data-artifact') }) }];
  },
  renderHTML({ HTMLAttributes }) {
    return ['figure', mergeAttributes({ 'data-artifact': HTMLAttributes.artifact }), ['img', { src: HTMLAttributes.src, alt: HTMLAttributes.alt ?? '' }]];
  },
  addNodeView() {
    return ({ node }) => {
      const figure = document.createElement('figure');
      figure.className = 'picture';
      figure.contentEditable = 'false';
      const img = document.createElement('img');
      const artifact = node.attrs.artifact;
      img.src = node.attrs.src || (artifact ? `/api/workspaces/${workspaceId}/document-images/${artifact}` : '');
      img.alt = node.attrs.alt ?? '';
      if (node.attrs.width) img.style.width = `${node.attrs.width}%`;
      figure.append(img);
      if (node.attrs.caption) {
        const caption = document.createElement('figcaption');
        caption.textContent = node.attrs.caption;
        figure.append(caption);
      }
      return { dom: figure };
    };
  },
});

/** A link to another of the workspace's documents, by its id, drawn with its name. */
const DocumentLink = Node.create({
  name: 'documentLink',
  group: 'inline',
  inline: true,
  atom: true,
  selectable: true,
  addAttributes() {
    return {
      document: {
        default: null,
        parseHTML: (element) => Number(element.getAttribute('data-document')) || null,
        renderHTML: (attributes) => ({ 'data-document': String(attributes.document ?? '') }),
      },
      name: { default: '', parseHTML: (element) => element.textContent ?? '', renderHTML: () => ({}) },
      missing: { default: false, rendered: false },
    };
  },
  parseHTML() {
    return [{ tag: 'a[data-document-link]' }];
  },
  renderHTML({ node, HTMLAttributes }) {
    return ['a', mergeAttributes(HTMLAttributes, { 'data-document-link': '', class: node.attrs.missing ? 'doc-link gone' : 'doc-link' }), node.attrs.name || `Document ${node.attrs.document ?? ''}`];
  },
});

/** What follows starts on a new page, in every export; a phone has no pages, so it is a line. */
const PageBreak = Node.create({
  name: 'pageBreak',
  group: 'block',
  atom: true,
  selectable: true,
  parseHTML() {
    return [{ tag: 'div[data-page-break]' }];
  },
  renderHTML() {
    return ['div', { 'data-page-break': '', class: 'page-break' }];
  },
});

/** A highlight with a note written on it; the note itself is read and written on the web. */
const Note = Mark.create({
  name: 'note',
  inclusive: false,
  addAttributes() {
    return {
      note: { default: '', parseHTML: (element) => element.getAttribute('data-note') ?? '', renderHTML: (attributes) => ({ 'data-note': attributes.note }) },
      id: {
        default: null,
        parseHTML: (element) => element.getAttribute('data-note-id'),
        renderHTML: (attributes) => (attributes.id ? { 'data-note-id': attributes.id } : {}),
      },
    };
  },
  parseHTML() {
    return [{ tag: 'mark[data-note-id]' }];
  },
  renderHTML({ HTMLAttributes }) {
    return ['mark', mergeAttributes(HTMLAttributes, { class: 'note' }), 0];
  },
});

const extensions = [
  StarterKit.configure({
    link: { openOnClick: false, autolink: true, HTMLAttributes: { rel: 'noopener noreferrer nofollow', target: '_blank' } },
    heading: { levels: [1, 2, 3, 4, 5, 6] },
    codeBlock: { defaultLanguage: 'plaintext' },
  }),
  Table.configure({ resizable: false }),
  TableRow,
  TableHeader,
  TableCell,
  // The web's to-do list: a box before each item, ticked with a press; [ ] typed at the start of a line makes one.
  TaskList,
  TaskItem.configure({ nested: true, HTMLAttributes: { 'data-type': 'taskItem' } }),
  TextStyle,
  Color,
  Note,
  DocumentImage,
  DocumentLink,
  PageBreak,
];

/** What the page can hold: a document with anything else in it - from a newer web - is not opened for writing. */
const schema = getSchema(extensions);

function readable(doc) {
  try {
    schema.nodeFromJSON(doc).check();
    return true;
  } catch {
    return false;
  }
}

// -- Saving: the document as compared and merged, as the web does it ----------------------------------------------

function parse(content) {
  try {
    const read = typeof content === 'string' ? JSON.parse(content) : content;
    if (read && typeof read === 'object' && read.type === 'doc') return read;
  } catch {
    // An empty document below.
  }
  return { type: 'doc', content: [{ type: 'paragraph' }] };
}

/** Without the empty paragraphs the editor adds at the end, which alone would make an untouched document save itself. */
function settled(doc) {
  const blocks = [...(doc.content ?? [])];
  while (blocks.length > 1) {
    const last = blocks[blocks.length - 1];
    if (last.type !== 'paragraph' || (last.content?.length ?? 0) > 0) break;
    blocks.pop();
  }
  return { ...doc, content: blocks };
}

/**
 * The web's three-way merge of a document's blocks (LiveRoom.tsx): a stretch only one side changed takes that side's,
 * one both changed keeps theirs and then this one's, so nobody's writing is lost. Never inside a block.
 */
function mergeLines(base, mine, theirs) {
  const key = (one) => JSON.stringify(one);
  const b = base.map(key);
  const aligned = (other) => {
    const rows = b.length + 1;
    const cols = other.length + 1;
    const table = Array.from({ length: rows }, () => new Array(cols).fill(0));
    for (let i = b.length - 1; i >= 0; i--)
      for (let j = other.length - 1; j >= 0; j--) table[i][j] = b[i] === other[j] ? table[i + 1][j + 1] + 1 : Math.max(table[i + 1][j], table[i][j + 1]);
    const pairs = new Map();
    for (let i = 0, j = 0; i < b.length && j < other.length; ) {
      if (b[i] === other[j]) {
        pairs.set(i, j);
        i++;
        j++;
      } else if (table[i + 1][j] >= table[i][j + 1]) i++;
      else j++;
    }
    return pairs;
  };
  const inMine = aligned(mine.map(key));
  const inTheirs = aligned(theirs.map(key));
  const stable = b.map((_, i) => i).filter((i) => inMine.has(i) && inTheirs.has(i));
  const merged = [];
  let mAt = 0;
  let tAt = 0;
  let bAt = 0;
  for (const i of [...stable, b.length]) {
    const mEnd = i === b.length ? mine.length : inMine.get(i);
    const tEnd = i === b.length ? theirs.length : inTheirs.get(i);
    const baseChunk = b.slice(bAt, i).join('\n');
    const mineChunk = mine.slice(mAt, mEnd);
    const theirChunk = theirs.slice(tAt, tEnd);
    const mineSame = mineChunk.map(key).join('\n') === baseChunk;
    const theirSame = theirChunk.map(key).join('\n') === baseChunk;
    if (mineSame) merged.push(...theirChunk);
    else if (theirSame) merged.push(...mineChunk);
    else if (mineChunk.map(key).join('\n') === theirChunk.map(key).join('\n')) merged.push(...mineChunk);
    else merged.push(...theirChunk, ...mineChunk);
    if (i < b.length) merged.push(base[i]);
    mAt = mEnd + 1;
    tAt = tEnd + 1;
    bAt = i + 1;
  }
  return merged;
}

// -- The page -----------------------------------------------------------------------------------------------------

let editor = null;
let telling = null;
const current = () => JSON.stringify(settled(editor.getJSON()));
const normal = (doc) => editor.schema.nodeFromJSON(doc).toJSON();

/** Puts [doc] on the page without moving the caret further than the page now reaches. */
function show(doc) {
  const { from, to } = editor.state.selection;
  editor.commands.setContent(doc, { emitUpdate: false });
  const most = editor.state.doc.content.size;
  editor.commands.setTextSelection({ from: Math.min(from, most), to: Math.min(to, most) });
}

function create(doc) {
  editor = new Editor({
    element: document.getElementById('paper'),
    extensions,
    content: doc,
    editorProps: { attributes: { spellcheck: 'true', autocapitalize: 'sentences' } },
    onUpdate: () => {
      // Told a moment after the last key, as one change rather than one per letter.
      window.clearTimeout(telling);
      telling = window.setTimeout(() => tell('changed', current()), 400);
    },
    onTransaction: () => refresh(),
    onFocus: () => document.body.classList.add('writing'),
    onBlur: () => window.setTimeout(() => {
      if (!editor.isFocused && !bar.contains(document.activeElement)) document.body.classList.remove('writing');
    }, 150),
  });
}

window.orknux = {
  /** Opens [content] (ProseMirror JSON) of a document in [workspace]; says `ready` with it as the page writes it. */
  load(content, workspace) {
    workspaceId = workspace;
    const doc = parse(content);
    // TipTap would open such a document empty, and a word typed into it would save over everything: it is not opened.
    if (!readable(doc)) {
      tell('unreadable');
      return;
    }
    if (editor === null) create(doc);
    else editor.commands.setContent(doc, { emitUpdate: false });
    tell('ready', current());
    refresh();
    // Nothing written yet: the caret is put on the page, and the app brings up the keyboard.
    if (editor.isEmpty) {
      editor.commands.focus('end');
      tell('wantsKeyboard');
    }
  },
  /** The document as it is now, as it is saved. */
  current: () => current(),
  /** Puts somebody else's saved [content] on the page, where nothing was changed here. */
  show(content) {
    const doc = parse(content);
    if (!readable(doc)) {
      tell('unreadable');
      return null;
    }
    show(normal(doc));
    return current();
  },
  /** Merges what is on the page, written over [base], into [theirs], shows it and gives it back to be saved. */
  merge(base, theirs) {
    const merged = { type: 'doc', content: mergeLines(settled(parse(base)).content ?? [], settled(editor.getJSON()).content ?? [], settled(normal(parse(theirs))).content ?? []) };
    show(merged);
    return current();
  },
  /** Puts the keyboard away. */
  blur() {
    editor?.commands.blur();
  },
};

// -- The toolbar --------------------------------------------------------------------------------------------------

const bar = document.getElementById('bar');
const panel = document.getElementById('panel');
const tools = [];

function icon(svg) {
  return svg.replace(/stroke="white"/g, 'stroke="currentColor"').replace(/<svg /, '<svg class="icon" ');
}

/** A button that does [action] without taking the caret away from the words. */
function button(where, html, label, action, isOn) {
  const one = document.createElement('button');
  one.type = 'button';
  one.innerHTML = html;
  one.setAttribute('aria-label', label);
  one.addEventListener('pointerdown', (event) => event.preventDefault());
  one.addEventListener('click', () => action(one));
  where.append(one);
  if (isOn) tools.push({ one, isOn });
  return one;
}

function separator() {
  const line = document.createElement('span');
  line.className = 'sep';
  bar.append(line);
}

const chain = () => editor.chain().focus();
let open = null;

/** A panel above the toolbar with [fill]'s contents; the same button closes it. */
function toggle(name, fill) {
  if (open === name) return close();
  open = name;
  panel.innerHTML = '';
  fill(panel);
  panel.hidden = false;
}

function close() {
  open = null;
  panel.hidden = true;
  panel.innerHTML = '';
}

function chip(where, text, action, on = false, style = '') {
  const one = document.createElement('button');
  one.type = 'button';
  one.className = on ? 'chip on' : 'chip';
  one.textContent = text;
  if (style) one.setAttribute('style', style);
  one.addEventListener('pointerdown', (event) => event.preventDefault());
  one.addEventListener('click', () => {
    action();
    close();
  });
  where.append(one);
  return one;
}

const STYLES = [
  ['Text', () => chain().setParagraph().run(), () => editor.isActive('paragraph') && !editor.isActive('blockquote')],
  ['Heading 1', () => chain().setHeading({ level: 1 }).run(), () => editor.isActive('heading', { level: 1 })],
  ['Heading 2', () => chain().setHeading({ level: 2 }).run(), () => editor.isActive('heading', { level: 2 })],
  ['Heading 3', () => chain().setHeading({ level: 3 }).run(), () => editor.isActive('heading', { level: 3 })],
  ['Quote', () => chain().toggleBlockquote().run(), () => editor.isActive('blockquote')],
  ['Code', () => chain().toggleCodeBlock().run(), () => editor.isActive('codeBlock')],
];

const style = button(bar, `<span class="label">Text</span>${icon(chevronIcon)}`, 'Paragraph style', () =>
  toggle('style', (where) => STYLES.forEach(([name, run, on]) => chip(where, name, run, on()))),
);
style.classList.add('wide');
separator();
button(bar, icon(boldIcon), 'Bold', () => chain().toggleBold().run(), () => editor.isActive('bold'));
button(bar, icon(italicIcon), 'Italic', () => chain().toggleItalic().run(), () => editor.isActive('italic'));
button(bar, icon(underlineIcon), 'Underline', () => chain().toggleUnderline().run(), () => editor.isActive('underline'));
button(bar, icon(strikeIcon), 'Strikethrough', () => chain().toggleStrike().run(), () => editor.isActive('strike'));
button(bar, icon(paletteIcon), 'Text colour', () =>
  toggle('colour', (where) => {
    chip(where, 'None', () => chain().unsetColor().run(), !editor.getAttributes('textStyle').color);
    TEXT_COLOURS.forEach((colour) => {
      const swatch = chip(where, '', () => chain().setColor(colour).run(), editor.isActive('textStyle', { color: colour }), `background:${colour}`);
      swatch.classList.add('swatch');
      swatch.setAttribute('aria-label', colour);
    });
  }),
  () => Boolean(editor.getAttributes('textStyle').color),
);
separator();
button(bar, icon(bulletIcon), 'Bulleted list', () => chain().toggleBulletList().run(), () => editor.isActive('bulletList'));
button(bar, icon(orderedIcon), 'Numbered list', () => chain().toggleOrderedList().run(), () => editor.isActive('orderedList'));
button(bar, icon(todoIcon), 'To-do list', () => chain().toggleTaskList().run(), () => editor.isActive('taskList'));
const item = () => (editor.isActive('taskItem') ? 'taskItem' : 'listItem');
const indent = button(bar, icon(INDENT), 'Indent', () => chain().sinkListItem(item()).run());
const outdent = button(bar, icon(OUTDENT), 'Outdent', () => chain().liftListItem(item()).run());
separator();
button(bar, icon(linkIcon), 'Link', () => toggle('link', linkPanel), () => editor.isActive('link'));
button(bar, icon(tableIcon), 'Table', () => toggle('table', tablePanel), () => editor.isActive('table'));
button(bar, icon(ruleIcon), 'Line across', () => chain().setHorizontalRule().run());
button(bar, icon(eraserIcon), 'Clear formatting', () => chain().unsetAllMarks().clearNodes().run());
separator();
const undo = button(bar, icon(undoIcon), 'Undo', () => chain().undo().run());
const redo = button(bar, icon(redoIcon), 'Redo', () => chain().redo().run());

/** A link's address: typed or changed, followed, or taken off. */
function linkPanel(where) {
  const href = editor.getAttributes('link').href ?? '';
  const field = document.createElement('input');
  field.type = 'url';
  field.placeholder = 'https://…';
  field.value = href;
  field.autocapitalize = 'off';
  const apply = () => {
    const address = field.value.trim();
    if (address === '') chain().extendMarkRange('link').unsetLink().run();
    else if (editor.state.selection.empty && !editor.isActive('link'))
      chain().insertContent({ type: 'text', text: address, marks: [{ type: 'link', attrs: { href: address } }] }).run();
    else chain().extendMarkRange('link').setLink({ href: address }).run();
    close();
  };
  field.addEventListener('keydown', (event) => {
    if (event.key === 'Enter') {
      event.preventDefault();
      apply();
    }
  });
  where.append(field);
  const save = document.createElement('button');
  save.type = 'button';
  save.className = 'chip on';
  save.textContent = 'Apply';
  save.addEventListener('click', apply);
  where.append(save);
  if (href !== '') {
    chip(where, 'Open', () => tell('openLink', href));
    chip(where, 'Remove', () => chain().extendMarkRange('link').unsetLink().run());
  }
  window.setTimeout(() => field.focus(), 0);
}

function tablePanel(where) {
  if (!editor.isActive('table')) {
    chip(where, 'Insert a 3 × 3 table', () => chain().insertTable({ rows: 3, cols: 3, withHeaderRow: true }).run());
    return;
  }
  chip(where, 'Row below', () => chain().addRowAfter().run());
  chip(where, 'Column right', () => chain().addColumnAfter().run());
  chip(where, 'Delete row', () => chain().deleteRow().run());
  chip(where, 'Delete column', () => chain().deleteColumn().run());
  chip(where, 'Delete table', () => chain().deleteTable().run());
}

/** Under the caret: the style's name on its button, each mark's button lit, and a linked document to open. */
const follow = document.getElementById('follow');
function refresh() {
  if (editor === null) return;
  paper.classList.toggle('empty', editor.isEmpty);
  tools.forEach(({ one, isOn }) => one.classList.toggle('on', Boolean(isOn())));
  const named = STYLES.find(([, , on]) => on());
  style.querySelector('.label').textContent = named ? named[0] : editor.isActive('heading') ? `Heading ${editor.getAttributes('heading').level}` : 'Text';
  const inList = editor.isActive('listItem') || editor.isActive('taskItem');
  indent.disabled = !inList || !editor.can().sinkListItem(item());
  outdent.disabled = !inList || !editor.can().liftListItem(item());
  undo.disabled = !editor.can().undo();
  redo.disabled = !editor.can().redo();
  const { selection } = editor.state;
  const linked = selection instanceof NodeSelection && selection.node.type.name === 'documentLink' && !selection.node.attrs.missing ? selection.node : null;
  if (linked) {
    follow.innerHTML = `${icon(openIcon)}<span>Open ${escapeHtml(linked.attrs.name || 'the document')}</span>`;
    follow.onclick = () => tell('openDocument', String(linked.attrs.document));
    follow.hidden = false;
  } else {
    follow.hidden = true;
  }
}

function escapeHtml(text) {
  return text.replace(/[&<>"]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' })[c]);
}

follow.addEventListener('pointerdown', (event) => event.preventDefault());
// Below the last line is still the page: a tap there writes on at the end, as on paper.
const paper = document.getElementById('paper');
// A to-do box ticked while the words have no caret: TipTap focuses the editor inside the same change on Android, the
// focus is a transaction of its own, and the tick is then refused as stale. Focused first, before its handler runs.
paper.addEventListener(
  'change',
  (event) => {
    if (editor !== null && event.target instanceof HTMLInputElement && event.target.type === 'checkbox' && !editor.view.hasFocus()) {
      editor.view.dom.focus({ preventScroll: true });
    }
  },
  true,
);
paper.addEventListener('click', (event) => {
  if (editor !== null && !editor.view.dom.contains(event.target)) editor.commands.focus('end');
});
// The keyboard coming up makes the page shorter: the caret stays in sight.
window.addEventListener('resize', () => editor?.commands.scrollIntoView());
document.addEventListener('pointerdown', (event) => {
  if (open !== null && !panel.contains(event.target) && !bar.contains(event.target)) close();
});

tell('loaded');
