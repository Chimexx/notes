# Design check

> Written for the first version. Most of what it lists as not built exists now.

Each screen was compared with its design file (`project/*.dc.html`) by reading the design source and
matching its sizes, colours, icons and press/hover behaviour. Nothing here has been rendered by the
author, so the first run on a device is the real check.

## Android (`android/app/src/main/java/app/notes/`)
| Screen | Design file | Status |
|---|---|---|
| Home | AndroidHomeLight, Main | Built to spec: centered title and count, sticky glass pill (menu, All, six dots), 3-column paper tiles with fold corner, sections, floating search bar and pen button |
| Side menu | AndroidMenu | Built to spec: 318 dp glass panel, gear opens Settings, counts, Manage notebooks, sync footer |
| Editor | AndroidEditor, AndroidNoteOptions | Built, minus attach/image, search in note, tags, history, export, lock |
| Search | AndroidSearch | Built; tabs are All / Notes / Quick notes (no Images/PDFs yet) |
| Trash | AndroidTrash | Built to spec |
| Sign in | AndroidSignIn | Built, plus a "Not now" skip |
| Settings | AndroidSettings | Sync and Appearance only (Locked notes and Markdown files need those features) |

## Mac (`mac/Sources/Notes/`)
| Screen | Design file | Status |
|---|---|---|
| Library | MacLibrary | Flat layout: 236 pt sidebar, title/count, search field, New note button, colour filter, Favorites + Quick notes side by side, six-column month grid |
| Editor | MacEditor | 72 pt rail, 272 pt note list, paper with toolbar and label triangle, 248 pt inspector |

## Not matching the design yet
- Figtree is not bundled (the font download was blocked); system fonts are used.
- Glass is a translucent fill, not true backdrop blur of scrolling content.
- Not built because the features don't exist yet: attachments (image/PDF), locking, tags, version history, Mac search/quick-capture/unlock/history screens, widget.
- Mac editor toolbar has no Image or Attach PDF buttons; the inspector has no Lock, Tags, Attachments or Version history.
