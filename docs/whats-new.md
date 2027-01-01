# Lightforge release news

The interactive design study in [whats-new.html](whats-new.html) uses sample content. It is never used by the app. Review the actual Android dialog with `scripts/compose-driver.sh start WhatsNewPreview`, then `scripts/compose-driver.sh shot news tag=release-news`.

## Draft in build 259 (private testing)

Build 259 is a signed build for private testing, not a Play candidate. The Play release must repeat the mapping below against its own candidate.

Endpoints:

- Previous Play production: 1.0.2 (140), `89e09cc458620ba4fd199176e8d80bfbc5937b2a`, as reported by `tools/play-publish.py status` on 2026-12-31. It was not queried again for this draft. That release branch diverges from `main`; reconcile the production-only changes before publishing.
- Draft candidate: build 259, `9b8e8b4494659c4c8e37fa28d4b4afe688c519dd` plus the uncommitted working tree of 2027-01-01. It has no commit of its own yet.

Every new feature since 1.0.2 gets a page; people can skip. "Absent in 1.0.2" and "present in 1.0.2" were checked by searching the code at `89e09cc45`.

### Feature inventory

| Feature | Source | What's new |
| --- | --- | --- |
| Floating navigation panel | uncommitted `NavigationPanelHost` | Page |
| Server albums | uncommitted `feature/remotealbums` | Page |
| Automatic copies to a server | 82d3f09bb to 965ea8d39 | Page |
| Easier memories | 9a0e46ce7, `MomentEditContent` | Page |
| Memory cards in Photos | uncommitted `MemoryCardsRoute` | Page |
| Draw on photos, emoji stickers | 4427def82 to 513acd1a8, b597d5ff8 | Page |
| Editor split and layouts | 1095e071d, 03a172c43, 7cf0ce467 | Page |
| Saving in the background, interrupted saves | b44c448ed to 2954401e1, uncommitted `PendingWork` | Page |
| Save a video frame | facdaffa1 to 81bff453f | Page |
| Cast to TV | b5b66b6f7 to e22b171dd | Page |
| Viewer gestures | uncommitted, `viewer_gestures.xml` | Page |
| Audio tracks and subtitles | 58c188c48 to c9dda6157 | Page |
| Speed, A-B loop, picture in picture, background sound | 813dd4b0b, 5f5eb07d7, d7c2f7107, d9ee5b50a | Page |
| Slideshow | 06ae6109a to eb14b3c4d | Page |
| 360° and panoramas | b9f60725d to 97322d4a2 | Page |
| JPEG XL | e43268a37 to 6733759bd | Page |
| Ultra HDR photos | c6ebe41ae, 60838790c | Page |
| Damaged MP4 repair, phone and server | uncommitted `Repair*` | Page |
| Audio files and mini player | uncommitted `feature/audioplayer` | Page |
| Day headers and day menu | e5aa14a2b, aaa3b6952, 769cb3b2d | Page |
| Grid spacing, size per screen, fast scroller, sort orders | uncommitted | Page (one) |
| Burst stacks and stack strip | bb376bc1e, uncommitted `PhotoStackStrip` | Page |
| Album folders | dca407189 to 76e3a642a | Page |
| Collections with sections and See all | d3571fa62, d7def6794 | Page |
| Drag to other apps | f6379da35 to 8bb038d76 | Page |
| Search by date | d135819f4, 9a25bce2a | Page |
| Suggestions, recent searches, match reason, RAW and selfies | 6a579479b, d8da94044, bba78d918, 636f844d1 | Page (one) |
| Tags, stars, description | 7b1026b31 to 56ecd85b6 | Page |
| QR codes | da93d1a8a to 59f7efcbf | Page |
| Text in photos | 5b6e94c09, c2e8b9f92 | Page |
| Batch date and location | 37c5da595 to ce5f8599b | Page |
| Batch rename | c0f5890da to bc6add5e0 | Page |
| Trash undo, restore all, expiry order | 86e54b1a6, 09e262c71, 7dc4cda03 | Page |
| Storage chart and kept duplicate | ac156e230 to e3f2a5fb8, 1f869d1c4 | Page |
| Smart album examples and rules | 41ef01f1a to 7e5060853 | Page |
| Import from camera or card | 6686e2d16 to 8f0e4cb17 | Page |
| Maps in details and heat map | uncommitted `DetailsMapRoute`, `PhotoHeatMap` | Page |
| Large screens | 27ea03013 to bdd830d76, f38f5361b, 782032ff4 | Page |
| On this day and Person widgets | 54574c0bf | Page |
| Launcher shortcuts, quick settings, private album shortcut | ec9208c92 to 4240215b1 | Page (one) |
| Private album recovery code | uncommitted `PrivateRecovery*` | Page |
| Settings search and summaries | 93ec35dc7, 9862fc9c4 | Page |
| Server viewer, upload, delete, statistics, list view, load-ahead, cache | uncommitted | Part of server albums |
| Pets grid, infinite scroll, disabled reasons | fca5f1962 to 63f8b9c66 | No page: rework of an existing screen; pet search existed in 1.0.2 |
| Updates grouped by day | 828504b1b | No page: covered by saving in the background |
| Empty Documents and Collections states | 574378c96 | No page: status text only |
| Show whole photos, slow motion, grid columns, start screen, face to face, offline maps, local sharing | various | No page: already in 1.0.2 |
| Compose Driver previews, design system plumbing, tests | various | No page: nothing visible |

### Fixes

| Fix | Source | Faulty code in 1.0.2 |
| --- | --- | --- |
| Wrong name ending shows as the other kind | uncommitted `MislabelledMedia.kt` | Type taken from Android's index only |
| Correcting the ending kept the old one behind | uncommitted `ScopedMediaOperations.rename` | `rename` only updated `DISPLAY_NAME` |
| First move to the private album from the viewer failed | uncommitted `PrivatePendingImport.kt` | Picker opened on unlock without waiting for setup |
| Whole-photo setting ignored outside Photos | uncommitted tile settings | Only Photos read `cropToFill`; trash cropped always |
| Opening a folder showed the previous one for a moment | GRID, uncommitted | One flow over `albumRequest` in `GalleryViewModel.albumMedia` |
| A folder said it was empty while loading | GRID, uncommitted | `AlbumContent` showed `album_empty` on `itemCount == 0` |
| Renaming to a taken name added “(1)” without telling | uncommitted (rename work) | No check for a taken name |
| A filter with no results said the album was empty | uncommitted (album filters) | Same message for an empty album and an empty filter |
| Folder sync showed internal addresses | uncommitted (sync work) | Stored folder and server addresses shown as they are |
| A full server was reported as unreachable | uncommitted (backup and sync work) | No separate case for a server with no space left |
| Folder sync reported unfinished files after copying everything | uncommitted (sync work) | Finished files still counted as unfinished |
| Preview size changed between photo tools | 615134c21 | Panel weights 1.5 and 0.8 per tool |
| Edited copy of a dateless photo landed on the edit day | uncommitted `EditedCopyPlacement.kt` | No placement step |
| Filter thumbnails squashed | 7e2f2e469 | Frame scaled straight to the tile |
| Reset to original hard to read | d3277b591 | Default button colors on `secondaryContainer` |
| Messages hard to see over the viewer | 493984c38 | Snackbar without an outline |
| Days left cut off in the trash | 3a1e746c7 | Badge limited to one line |
| Photos sort button cut off on wide screens with large text | `PhotosFilterBar.kt` | Wide layout measured the chips before the sort button |
| Results matched by looks ignored the favorites, photo/video and date filters | `SearchHitFilters.kt`, `GalleryViewModel.search` | Looks matches were added unfiltered |
| Words such as “coast” or “playa”, alone or with others, missed photos with that word written in them | `SearchQueryParser.kt`, `MediaSearchRepository.kt` | Confirmed by reading 89e09cc45 |
| A server that refused saving in a folder was reported as a missing phone permission | OwnSyncRunner.kt, RemoteBackupRunner.kt | Confirmed by reading 89e09cc45 |
| Settings value cut off with large text | 04878e773 | Value limited to two lines |

Left out, because 1.0.2 did not have the fault: server album defects (B251, B252), drawing strokes, split handle, import resume, video controls after a panel, renaming onto a taken name, and the album row crash (it needs a move into an album folder; 1.0.2 read the album only after checking the count).

The dialog waits while the memory recovery, storage access or hidden folder notices are open. Its automatic trigger only works in a build made with `-Plightforge.newsCandidateCode=<code>`.

For each production candidate, replace this evidence with the verified Play endpoints and mapping. Use the release procedure in [AGENTS.md](../AGENTS.md). Compare final trees as well as history, since reverts, cherry-picks and release-only commits can change what actually ships.

```sh
bash tools/release-news-range.sh "$previousPlayRef" "$candidateRef"
git diff --stat "$previousPlayRef" "$candidateRef"
```

Group verified fixes by task in the localized arrays listed in `ReleaseFixes.kt`. Keep each array in the same order across languages. Counts come from the arrays. Add each highlight to `Highlight` (`WhatsNewHighlights.kt`), write its texts in the page format below and draw its action in `WhatsNewDemosMedia.kt` or `WhatsNewDemosLibrary.kt`. Set the previous code in `GalleryReleaseNews.kt`. Pass `-Plightforge.newsCandidateCode=<code>` alongside the matching `-Plightforge.versionCode=<code>` for the new production build. Only that candidate can appear, on a normal launch after an update. Skipping, dismissing or finishing marks the edition seen. The checkbox also suppresses all future editions on this installation.

## Page format

Write each page in this format, in every locale (the same rule as step 3 in AGENTS.md):

- Title: what the person gains, up to about five words.
- Lead: one short sentence that says what is new. No second paragraph.
- Actions: up to three short rows, one action each, that start with the action in **bold** ("**Scroll up** to bring it back").
- Every control named in the text is in **bold** with its icon to the left, as in "<search icon> **Search**". Use the same icon and the same label the app shows, and keep them together on one line. A control without an icon is only bold. Never invent an icon.
- Bold is only for actions and control names. The icon is decorative for screen readers, which read the name once.
- The whole page fits without scrolling on a regular phone at the default text size. Large text may scroll.
- The list of fixes stays plain: one sentence per fix.

### Strings and markup

Each page has `news_<page>_title`, `news_<page>_lead` and the string array `news_<page>_rows`. Lead and rows take `**bold**`, `{key}` and `{key:Label}`. The keys, their icons and where each label comes from are in `WhatsNewControls.kt`: `{key}` when the settings module can read the string, `{key:Label}` otherwise, repeating that string in each language. `WhatsNewMarkupTest` checks the markup, the keys, the row counts and the labels. `WhatsNewText.kt` draws it.

## Dialog size

- In a given window the card has one height on every page, fixes included, and is centred. Neither edge, the header nor the buttons move between pages.
- The page area is as tall as the tallest feature page is in that window, language and font size: in one column the natural illustration, 14 dp and the text; in two columns the taller of the two. Only the texts are measured, once, before the first frame (`NewsPageArea`, `WhatsNewLayout.kt`).
- The only limit is what the window leaves after the header and the buttons. Then the pages that need it scroll; in one column the illustration first shrinks, down to 72 dp high. The fix list scrolls inside the same height.
- Short pages: in one column the content starts at the top with the illustration at its natural size; in two columns both columns are centred.
- Windows under 700 dp high use tighter margins (8 dp instead of 16 dp).
- Two columns from 600 dp wide (open foldable, tablet), or under 480 dp high and at least 560 dp wide (phone on its side): illustration on the left, text on the right, 32 dp apart. The columns are equal, so the gap is on the fold; in short windows the text takes 0.7 of the room. The card is up to 720 dp wide, 840 dp in short windows, and 380 dp in one column. The fix list is at most 480 dp wide.
- The three labels of the forward button share one minimum width, and the back button keeps its room on the first page. The checkbox and the buttons share a row when they fit; otherwise the buttons go below.
- Check 360x640, 360x800, 412x915, a foldable inner screen both ways and a phone in landscape.
