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
locked: false
tags: home, travel
trashed: <ms epoch or empty>
created: 1766000000000
updated: 1766000000000
---

Markdown body here.
```

- `notebooks.json` — `[{"id","name","updated","deleted","locked","color"}]`, merged by newest `updated`.
- `reminders.json` — the reminders, merged the same way.
- `attachments.json` — which note each file belongs to, its name, type, size and the text read from it.
- `att-<blob>.<ext>` — a picture or file, named by the start of its SHA-256. `att-<blob>-t.jpg` is its thumbnail.

A note shows a file with a link on its own line: `![Room.jpg](att-<blob>.webp)` for a picture, `[Budget.xlsx](att-<blob>.xlsx)` for anything else.
A web address on its own line is shown as a card.

Rules
- A note is re-uploaded when its local `dirty` flag is set. It is downloaded when Drive's `modifiedTime` differs from the one stored at the last sync.
- If both sides changed the words, this device keeps its version and the other version is saved as a new note titled "... (other device)".
- Deleting forever removes the Drive file (a local tombstone remembers it until the delete succeeds). When a note's file is no longer in Drive:
  - the folder itself is checked first; if it is gone or replaced, every note is uploaded again;
  - a note in the Trash is removed here too;
  - if most notes are missing at once, they are uploaded again;
  - any other note is moved to the Trash, never dropped.
- A file in Drive is only deleted once every attachment using it was removed. One without an entry may still be on its way.
- Poll every 15 s while the app is open; push about 2 s after an edit.
