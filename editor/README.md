# The document editor

The app edits documents with the web's own editor, TipTap, running in a WebView. `src/editor.js` defines the same
document schema as the web's `documentExtensions.tsx` (pictures, links between documents, page breaks, notes, colour,
tables), so a document saved from the phone keeps everything the web put in it. It also draws the toolbar above the
keyboard and merges a save that crossed somebody else's, as the web's editor does.

The page is `app/src/main/assets/editor/index.html`; the built script lands beside it as `editor.js`, which is
committed, so building the app needs no Node.

Rebuild it after changing anything here, with Node 20 or later:

```
cd editor
npm ci
npm run build
```

Keep the `@tiptap/*` versions the same as the web's (`orknux-ui/package.json`).
