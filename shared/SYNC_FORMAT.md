# Sync format

Drive holds one visible folder named **Notes** (created by the app, `drive.file` scope).

- `<note-id>.md` — one file per note. Front matter, then the Markdown body:

```
---
title: "Flat viewing"
notebook: <notebook-id or empty>
label: 0
paper: 3
favorite: false
quick: false
trashed: <ms epoch or empty>
created: 1766000000000
updated: 1766000000000
---

Markdown body here.
```

- `notebooks.json` — `[{"id","name","updated","deleted"}]`, merged by newest `updated`.

Rules
- A note is re-uploaded when its local `dirty` flag is set. It is downloaded when Drive's `modifiedTime` differs from the one stored at the last sync.
- If both sides changed, this device keeps its version and the other version is saved as a new note titled "... (other device)".
- Deleting forever removes the Drive file (a local tombstone remembers it until the delete succeeds). A file that disappears from Drive deletes the local copy unless it has unsynced edits.
- Poll every 15 s while the app is open; push about 2 s after an edit.
