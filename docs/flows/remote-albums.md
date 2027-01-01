# Albums on your own servers

A remote album is a folder on the user's SFTP, SMB, WebDAV or FTP server that is browsed as if it were on the device. Nothing is imported: folders are listed when they are opened, small pictures are kept in a local store, and a full file is downloaded only when it is opened, shared or edited. The decisions behind it are in [ADR-047](../adr/ADR-047-remote-albums.md).

## Where it lives

- `core/remotestorage`, package `browse`: `RemoteBrowser` (list, read, write, move, delete), `RemotePath`, `RemoteItem` and `OwnStorageBrowserFactory`, which picks the SFTP, SMB, WebDAV or FTP browser.
- `feature/remotealbums`:
  - `RemoteAlbumsEngine`: one per process, owned by `LightforgeApplication` through `RemoteAlbumsHost`.
  - `RemoteAlbumsStore`: albums, settings and overrides per server, in one JSON file. Connections are in the list that backups use (`RemoteBackupProfiles`). FTP connections saved here by earlier builds are moved there at the start (`moveConnections`).
  - `RemoteSessions`: connections reused and closed when idle: up to 3 for FTP, up to 2 for SFTP and SMB (one of them for whole files), and one for WebDAV, which opens its own as needed. If the server refuses the second one, everything goes through the first. The folder that was just opened gets the next free one, before covers and thumbnails.
  - `RemoteFolders` and `RemoteFolderCache`: listings, saved so that a folder opens without a connection.
  - `RemoteThumbnails`, `RemoteThumbnailStore` and `RemoteTiles`: small pictures, their store and the loader the grids use.
  - `RemoteFileTypes` and `RemoteMediaHeader`: what each file really is, from its first bytes, saved for each folder.
  - `RemoteLibrary`: goes through the folder of an album, and only that, for "All files". `RemoteTimeline` orders and groups what it finds, and `RemoteTimelinePager` gives it to the timeline of Photos page by page. The pager keeps its rows loaded also while nobody looks: a newer list that nobody collects is empty, and the grid would come back from the viewer at the top.
  - `RemoteJoined`: several albums as one, each with its own `RemoteLibrary`.
  - `RemoteNearest`: the newest pictures of a folder, from the nearest folders below it that have some.
  - `RemoteSorts`: the orders each kind of server offers.
  - `RemoteFolderTree` and `RemoteFolderPane`: the list of folders of the open album, on wide screens.
  - `RemoteLoadAhead`: prepares the folders below the open one, level by level.
  - `RemoteDecodes`: how many whole photos become thumbnails at once, on screen first.
  - `RemoteCache`: the one limit for thumbnails, complete photos and beginnings of videos.
  - `RemoteOriginals`: full files in the cache directory. `RemoteVideoStarts`: the first seconds of videos.
  - `RemoteAutoLoader`: what is downloaded without being asked for.
  - `RemoteFoundFolders` and `RemoteAllFoldersContent`: every folder of the album in one grid.
  - `RemoteFileChanges` and `RemoteTransfers`: uploads, downloads, moves and deletions, one group at a time. `RemoteDestructiveLock` gives the pass that moves and deletions need.
  - `RemoteAlbumsController`: screens, selection and dialogs.
  - `RemoteMediaProvider`: lends one downloaded file to another app or to the editor.
  - `RemoteVideoSource`: gives the app's own player a server video directly (`OwnVideos` in `feature/viewer`). The player and the frame strip never open the streamed address of the app's own provider, and "Open with" does not offer the app itself: a process that reads an open file that it serves itself cannot end while a piece is on its way, and then the app does not start again until the phone restarts.
- `app`: `RemoteAlbumsRoute`, `RemoteAlbumsViewModel` and `RemoteTransferWorker`.

## Adding an album

```mermaid
flowchart LR
    A[Add] --> B{Any server connected?}
    B -- yes --> C[Choose one or connect another]
    B -- no --> D[Address and password]
    C -- another --> D
    D --> E[Is this your server?]
    E --> F[Saved in the common list]
    F --> G[Choose folders]
    C -- chosen --> G
```

1. The steps to connect are the ones of backups (`ServerSteps` in `ServerBackupRoute`), driven by another `ServerBackupModel` through `connectFor`. They end when the person confirms the server, and then it is saved.
2. The certificate or key is shown to be compared before it is trusted. Turning protection off shows a warning.
3. When the albums are saved, all these screens close and Collections opens at its home, also when the first step came from "See all" or from the folder explorer. It scrolls to the new card and lights it up twice (`CollectionArrival`). This happens once for each album, only after it is saved: not after going back, a failure to save, a rename or a rotation. With animations turned off the card gets a still outline. If the section is hidden, the page with all the albums from servers opens instead and lights up the new one (`ServerAlbumsContent`).
4. Without albums the section of Collections stays, with **Add server**. It follows the order and the visibility chosen in Manage.
   - The flow also starts from **+** next to the title (`AddCollectionMenu`) and from the shortcut `server-albums`, which has its own order and visibility. With albums, that shortcut opens the page that lists them all.
   - An order saved before that shortcut existed keeps its first shortcuts, and the new one goes last (`normalizedCollectionLayoutOrder`).
5. A server saved this way has the folder `/` and no schedule. `ServerSummary.withoutPlan` makes backups ask for the folder and what to copy before copying anything.
6. Only one server can be chosen, so a tap on it goes on to the folders.

## Choosing folders

The last step (`RemoteFoldersContent`) shows what is in Collections already and can change it. It also opens from **Folders in Collections** in the settings of a server, and then it returns there. `RemoteFolderSelection` holds what is being chosen until it is saved in one write (`RemoteAlbumsController.saveFolders`).

- An album is a folder plus the folders inside it that were left out (`RemoteAlbum.excluded`). The ones that are included are not kept one by one: for any folder, the nearest one, itself or above it, that was chosen or left out decides its box.
- The box of a chosen folder with something left out is half marked. A tap marks it whole, the next one takes it out.
- Taking out an album that is inside another one also leaves it out of the other. Otherwise the outer one would still show it.
- A tap on a folder never changes an album that is inside it, nor what that album leaves out. When the folder is taken out, its row says that something inside is chosen.
- A folder inside one that was left out becomes an album of its own.
- Taking an album away never shows more: if another album is around it, that one keeps leaving out the same folders.
- Folders left out follow a rename made from the app. One that is renamed on the server by someone else counts as a new folder and is shown.
- **`RemoteFolders` takes what was left out from every listing**, also saved ones. Covers, the tree, thumbnails made ahead of time, links and "All files" start from a listing, so none of them asks for those folders. Only the step that chooses folders reads them (`all = true`).
- Nothing here changes anything on the server.

## Opening a folder

```mermaid
sequenceDiagram
    participant UI as RemoteFolderContent
    participant C as RemoteAlbumsController
    participant F as RemoteFolders
    participant S as RemoteSessions
    participant A as RemoteLoadAhead
    participant T as RemoteTiles
    UI->>C: openFolder(path), only inside the album
    C->>F: saved listing
    F-->>UI: show it at once, if there is one
    C->>F: load(connectionId, path)
    F->>S: use a connection
    S-->>F: listing
    F-->>UI: replace the saved listing
    C->>A: enter(folder, levels)
    UI->>T: visible photos first
    A->>T: the rest, then the folders below
```

1. Without a connection the saved listing stays on screen with a notice and a retry.
2. The pictures on screen go before the ones prepared ahead.
3. Leaving the folder for another one restarts the preparation from there.
4. A small notice over the photos says one thing at a time (`RemoteFolderStatus`): connecting, reading the folder, what is new, or how many thumbnails are saved. Nothing moves when it comes or goes, and what ends at once is not said.
5. The tiles of the folders are there as soon as the listing is, with blank sheets in the folder. Up to three of their newest photos come later into their own place, so nothing moves. The saved ones come first, and at most 2 folders are read at once for this. `RemoteFolders.previews` asks for nothing through a link, outside the album or in a folder that was left out.
6. Preparation stops when the store is full, when the network does not allow it and when the app goes to the background.
7. A folder that is not there any more says so, offers to try again and to go to the folder above, and is looked for again every minute.

## What is downloaded by itself

`RemoteAutoLoader` gets what is on screen from the grids and works in this order. The rules of the network of the moment (`RemoteAutoLoads`: Wi-Fi, mobile data, roaming) can turn off each one, and a change of network applies at once.

1. The complete photos on screen, up to the largest size chosen for that network.
2. The ones half a screen above and below.
3. The photos under 100 KB of the open folder. In "All files", the ones of the whole album. It never goes through other folders for this.
4. The first 5 seconds of the videos on screen or a quarter of a screen away.

Everything waits while the person opens or sends something. A download that is no longer wanted stops, and goes on from there later. When a complete photo arrives, the tile or the viewer fades to it (`SmoothPicture`).

## What is kept on the device

- A thumbnail is saved with the date the photo or video says it was taken. It comes from what is read for the picture anyway: nothing is read only for the date. The ones saved up to version 252 have none (`dateRead` is false) and are still used.
- `RemoteCache` counts the files of the three stores and removes the ones not seen for longest when the limit is passed. It only knows files named after a `RemoteMediaRef.key` in the folders of the app.
- What is held (on screen, playing, being sent or edited) is not removed.
- The limit is 2 GB unless the person chooses another. Up to version 252 it was 500 MB, and every saved file held the number whether or not it was chosen; a stored 500 becomes 2 GB once (`limitChosen` marks files written since).
- With any limit, and with none, below 1 GB free `paused` turns on and nothing new is saved until 1.5 GB are free; the queue of work ahead is kept. What is on screen or opened still loads.
- With no limit nothing is removed. `RemoteSpaceStatus` is the red button at the bottom left. A photo opened meanwhile is a temporary file that goes away when it is closed.
- "Used" in the settings is the size of these files, also for each kind.

## When a folder is read again

1. When it is opened.
2. When the person taps the button in the bar at the top or pulls down.
3. By itself, when what is on screen was read 10 minutes ago or more (`RefreshAfterMillis`), or 5 where the server says by itself whether the folder changed (`CompareAfterMillis`): while it is looked at, checked once a minute, and when the app comes back to it. After a problem, also when the app comes back. A password that was refused is not sent again by itself.
4. "All files" goes through the whole album, so it does this only when it is opened or the app comes back to it.

"Updated 5 min. ago" is always under the number of items. After reading, a notice says how many photos, videos and folders are new (`RemoteNews`); "Nothing new" is only said to who asked.

## Going through the folders

The switch at the top has three ways to see the album or the open folder: **Folders**, **Files** ("All files" below) and **Subfolders** ("All folders"). The way that is chosen stays when the person goes to another folder from the list at the side or upwards, when they go back, and after a restart (`RemoteAlbum.mode`, `goingTo`, `seenAs`). Opening a tile of "Subfolders" shows that folder.

`RemoteAlbumFrame` draws the three. The bar, the switch, the filters, the count and the order stay composed and still; only the grid changes, and the one before stays until the next has something to show (`HeldMillis` at most). Each view gives its grid as a lambda made inside a `key` of its place. Without that key the page that is leaving would draw the next folder with the same `LazyGridState`, and a finger could not scroll it.

`ReturningHeader` hides the switch, the filters and the count as the list goes down, and brings them back over the grid with a short pull, without moving the photos. In an order of dates the grids have the titles of days, months or years (`GridDays`, chosen in **Group by** and saved for each album) and the handle of Photos (`GridScrubber`). Local albums and the folder explorer use the same pieces.

| Way | What it shows |
| --- | --- |
| **Folders** | One grid: the folders first, as tiles with up to three of their newest photos standing in the folder, in the order chosen for the photos, and then the photos. With **Folders apart from photos**, in the menu, the folders have their own part above. From 840 dp of width, also the list of folders at the side. |
| **All folders** | Every folder of the album that has photos or videos of its own, at any level, as tiles in one grid, each with the folder that holds it. They come from the listings that "All files" reads, with the same limits. |
| **All files** | Everything in the album, see below. |

1. The button of the list, in the bar at the top, makes it full, compact or hidden. It stays there while the list is hidden. The choice and **Folders apart from photos** are saved for all albums (`RemoteFolderView`, in `RemoteAlbumsStore`).
2. `RemoteTreeState` keeps the names that are known by path and which folders are expanded. Opening a folder only selects it and expands the way to it: the folders beside it and the other expanded branches stay. It lives while the album is open.
3. The arrow of a line shows or hides what is inside without opening it. Only then is a folder read, from its saved listing when it is less than 10 minutes old. Until then the line has an arrow, because nobody asked whether there is something inside.
4. The list only takes names from the listings of the album, and nothing is read before its parent has listed it as a folder. The links are lines without an arrow. Tapping one calls `openLink`, whatever folder is open, and `openFolder` also sends there any path that goes through a known link.
5. The top is the folder of the album that was opened (`rootOf`), also inside another album that is in it.
6. **Back** goes up one folder at a time to the folder of the album, and then leaves it (`goingTo`), wherever in the list the person tapped. After a link it goes back to the folder with the link.
7. Hidden folders follow **Show hidden folders**, which is also in the menu of the folder. An album whose own folder is hidden opens in any case: the person chose it. **Hide empty folders** (`hideEmptyFolders`, on by default, also for each server) leaves out the ones that `RemoteFolders.emptyOnes` knows to be empty.
8. Empty folders leave the grid and the list at the side about once a second at most, and not while the grid is scrolling (`watchEmpty`, `rememberLeftOut`). The open folder, the way to it, the ones that are selected and the ones just created here stay; the last ones until the person goes to another folder. When all of them are hidden the folder says how many, with a button to see them until the album is closed. Destinations for moving, and the choice of folders of an album, always show them all.

## Grid or list

The menu of the view has **Show as list** (the folders) and **Show files as list**, with the same rows (`FolderListRow`) and the same words as the folder explorer of the device. **Folders** has both, **All files** the one for files and **All folders** the one for folders. Grid is the start. Each place keeps its own choice, and a place without one takes the one made last (`RemoteFolderView.choiceAt`, saved by `RemoteAlbumsStore`, 200 places at most).

- A file row has its picture, its name, its size and its date. A folder row has the number of photos and videos and the newest date, when they are known.
- A list has no titles of dates, as on the device. The handle on the right still says the date, the first letters or the size.
- Selection, dragging to select, filters, orders, hidden empty folders and the thumbnails ahead of what is in sight work as in the grid.
- Changing between grid and list keeps the file in sight: both use the same keys and the same scroll state.

## What stays where it was

- **Files** and **Subfolders** keep their place for each folder and each way of seeing it (`RemoteTimelinePlaces`).
- Opening an album waits for the saved answer about empty folders, 700 ms at most, so they are not drawn and then taken away.
- The final order of a large folder arrives without moving what is in sight (`rememberInPlace`): the old list stays until the grid is still.

## Whole photos, spacing and corners

**Show whole photos in the grid** fits each picture inside its square tile without cutting it. It is off at the start and is also in the menu of the grid. **Thumbnail spacing** (none, small, medium, large; small is the start) and **Rounded corners** (off at the start) are in Settings, under the thumbnails. The spacing never changes the number of columns. With whole photos the corners round the picture, not the tile. Covers of folders and albums stay cut to a square. A list always shows a small square picture.

## What a file is

The end of a name can be wrong or missing, so the first 4 KB of each file decide (setting `readTypes`, on by default, with an override per server).

1. The folder is shown at once with the types of the names.
2. Files whose name does not look like a photo or video are looked at first, on any network: without this they would be missing.
3. The rest are looked at after the thumbnails, and only where `loadAhead` is allowed.
4. The result is saved by name, size and date. A changed file is looked at again.
5. A file that turns out to be of another type gets another `RemoteMediaRef.key`, so a thumbnail made with the wrong type is not reused.
6. A photo or video that is not recognized keeps the type of its name. Only text, documents, archives and sound are hidden.

## Links

The folder of the album is a privacy limit, and a link can lead out of it. SFTP and FTP say what is a link.

1. Listing a folder never asks about the place a link leads to. `RemoteItem` carries `link` and `target`, the text of the link, and neither type nor size. Over SFTP this takes one `READLINK` for each link; over FTP the text comes in the listing.
2. `RemoteFolder.links` is apart from `folders`, `media` and `unchecked`. So covers, thumbnails, the preparation of folders, the reading of file types and "All files" do not use links, whether they lead to a folder or to a file. The card shows a link icon and no photo.
3. Tapping one calls `RemoteFolders.follow`. It follows the text of the link through the listings of the album, one folder at a time, up to 8 links. It ends with nothing when a step goes above the album, when an absolute path does not begin with the path of the album, when something is missing, or when the server does not say where the link leads. `..` above the album ends it too, also when the rest would come back in.
4. With a result, the app opens the real folder or photo inside the album, not the link. Without one it says that the link cannot be opened, and nothing was asked for outside the album.
5. A server can show other paths than the ones its links are written with (a NAS that shows `/photo` for `/volume1/photo`). An absolute link then counts as leading out, even when it does not.
6. The folder where files are moved to does not offer links. The step where albums are chosen does, because there is no album yet: opening one is a choice of the person. The folder for the backups follows links as before (`listFollowingLinks`).

## All files

`RemoteLibraryContent` is `AdaptivePagedPhotosTimeline` and `PhotosFilterBar` from `feature/photos` over the files of one album: the same filters, orders, groups, date scrubber and selection. Filters that need the content of a photo to be analyzed (text, codes, documents, people) do not exist here.

```mermaid
flowchart TD
    A[Saved listings] --> B[Show them]
    B --> C{Folder of the album readable?}
    C -- yes --> F[Read folders, 3 at a time]
    C -- no --> E[Say so and stop]
    F --> G[Add photos and folders found]
    G --> F
    F --> H[Look at what the files are]
    H --> G
```

- **The folder of the album is the limit.** The person chose that folder and no other. Nothing above or beside it is asked for: not its parent, not the top of the server to know whether it answers, not other albums of the same server. `RemoteScreen.AllFiles.root` carries the folder, and saved listings from outside it are not used. In a subfolder, "All files" is still about the album that holds it; the title is the name of the album.
- Links are not followed: they are listed in "What is missing". See "Links".
- **What the server hides cannot be known.** Some servers resolve links themselves and show them as ordinary folders: Samba, WebDAV servers and rclone, among others. What is behind such a link then looks like part of the album and is shown. The search still ends: a folder equal to one above it is skipped, and the limits below apply. ProFTPD links do not appear in listings at all. To keep something out, take the link out of the folder on the server.
- FTP reads one folder at a time and looks at one file at a time, so that one connection stays free for pictures.
- The timeline is updated about once a second, less often when it is large. A new version opens at the photo that was on screen, so nothing jumps.
- The date is the one in the file name (`IMG_20240512_101530.jpg`), otherwise the one the server gives. The date inside the photo is not read: it would mean opening every file.
- A folder with the same contents as one above it is a link that leads back: it is skipped.
- Limits: 100,000 files, 30,000 folders, 40 levels and 20,000 items in one folder.
- How the search goes is in a small button over the photos (`RemoteSearchStatus`), which unfolds to tell more. It takes no room from the filters or the grid, and it stays above a transfer under way. It hides while photos are selected.
- When the connection fails, each folder is tried 3 times. If the server is gone, what was found stays with a notice and a retry.
- What could not be shown is always listed, with the reason: no permission, too many items, could not be opened, a link, or a system folder of the server.
- The search stops when the screen is left. Listings and types stay saved, so the next search goes on quickly.
- The viewer gets the 300 photos on each side of the open one.

## Audio

Audio files are not photos or videos: they are in `RemoteFolder.sounds` and never in `media`, so the viewer, thumbnails and "All files" have none. The **Audio** filter of a folder shows them, in the order chosen, and a tap plays the file and queues the ones around it (`playServerAudio`). A folder with only audio says so and offers to show it. The bar of what plays hides while something is selected.

Audio can be selected like other files, by a long press, a drag or all at once, to save (to `Music/<album>`), share, move, rename and delete it. What is deleted, moved or renamed leaves the queue of the player (`engine.onGone`). It is always shared as it is: removing the location is for photos and videos.

## All albums together

With two albums or more, `RemoteScreen.Joined` shows them as one timeline: the ones of one server, from the menu of an album or the top of its list of folders, or the ones of every server, from the card **All your servers** in Collections.

- `RemoteJoined` goes through each album with the same limits and rules as "All files", so nothing outside the albums is asked for. The albums of one server go one after another, and the servers at the same time.
- What is saved shows first, also without a connection. A server that does not answer keeps what is saved of it and holds up no other. The notice about it comes when the others end.
- A photo that is in an album and in another one inside it shows once.
- All together there are up to 100,000 files, shared between the albums, with at least 5,000 for each.
- The orders are the ones that all the servers in it offer.
- Moving, renaming and deleting are not offered here. They are done in each album.
- A photo of a server among the ones of the device, in Photos, has a small server icon.

## Opening, sharing and editing

- A photo shows its small picture at once, with a thin line while the full file comes, and then fades to it. A message appears only when it fails or where the network rules do not allow full files; then the viewer offers to open it anyway.
- The viewer uses the settings of the viewer of the device, and opens and closes with the same animation. The player of a video is made after the animation.
- **Share** follows "share without location" of the app and **Share without location** is also in the menu. The copy without location is a separate file (`RemoteSharing`); if it cannot be made, the photo is not shared as it is.
- Sharing and editing download the files first, then hand over a `RemoteMediaProvider` address with a temporary read permission.
- Editing opens the normal editor as for a photo from another app. It saves a new photo on the device and never writes on the server.

## Uploading

```mermaid
flowchart LR
    A[Picker] --> B[Hidden temporary file on the server]
    B --> C{Size matches?}
    C -- no --> D[Remove the temporary file and report]
    C -- yes --> E[Move to a free name]
    E --> F[Refresh the folder]
```

`RemoteTransferWorker` keeps the app running, with a notification, while a group is uploaded or saved. It does not own the work: if Android ends the app, the rest is not resumed.

## What the analysis finds in photos of servers

- `ServerPhotoAnalyzer` (`core/ml`) looks for faces, labels and codes in the photos that Photos shows. It only gets files that `RemoteOriginals.saved` already has, and it knows no server, so it asks none for anything.
- It needs a charger, also with the app open. The request is made when the person leaves the app, and the system starts it when there is a charger. The switches are the ones of the photos of the device.
- What it finds goes by the id in `server_items`. It goes away when the size or the date of the file changes, or when its server is taken out of the app (`AnalysedPhotos`). What the person decided stays with a changed file: the kind of document, and favourite or archived.
- People, the dog and cat collections, Documents and "Photos with QR codes" show both kinds of photos together, the ones of servers with their mark. A collection that is hidden from Photos is not in any of them, nor in Memories.
- A person left out of memories stays out in photos of servers too, also after the face analysis is deleted (`memory_person_sources`).
- Documents: a photo of the device is one when text was found in it. No text is read in photos of servers, so there it takes the labels for paper or a receipt. The kind of document and the archive work for both. A PDF and a new memory are made from files of the device, so they leave the ones of servers alone and say so. Archiving documents by itself never touches them.

## Servers in backups

`RemoteServersBackup` writes the servers, albums, general and per-server settings (with the permission to change files), space, order and where albums show, as an optional `remoteServers` part. Passwords, keys, passphrases, saved thumbnails, statistics and history are never written; `RemoteServersBackupTest` searches the files for them.

- It is in the settings export and in the settings of the complete backup, on the phone and to a server (all through `GalleryBackupCodec`). The format version did not change: version 252 skips the part.
- Restoring first shows the servers and albums (`RemoteRestorePreviewDialog`), and the permission to change files can be left out. It works without a connection. Each problem is a note and the rest goes on.
- A server is the same when type, address, port and user match (and the shared folder for SMB). It keeps its own settings, password and identity. A new one always gets a new id, so a saved password can never go to an address from a file.
- Albums added this way are looked at when their server can be reached (`RemoteAlbumChecks`): folder missing, no access, no answer or password missing is shown on the album. Opening a server without a password asks for it.
- Limits: 100 servers, 500 albums, 200 left-out folders per album, and 1 MiB for the settings of a complete backup; what does not fit is left out whole and counted.

## Statistics

- Entry points: "Statistics" in the menu of an album and of the joined view, and a row with the total in the settings of a server. Looking starts and stops no work.
- From an album only that album is shown. From a server all its albums are added up, and one can be chosen. What belongs to no album (search across albums, choosing folders, backups) is "Not in any album" and is part of the total.
- "Now": speed down and up, the last minute, what was used since the app was opened, and what is under way in each folder, with done and total when known and why something waits.
- "History": the total since counting began, by network, by activity and by day (7, 30 or 90 days). Choosing a network filters the rest. Reset is for one network or all, on every server, and asks first. Photos and saved data stay.
- Bytes are counted where the connection sends and receives them, so the overhead of the protocol is part of them (`RemoteTraffic`). HTTPS WebDAV is an estimate. When two things share a connection, how it is split between them is approximate and the total is exact.
- The history is in `remote-statistics`, outside backups, without any file name (`RemoteTrafficBook`).
- From 700 dp of width "Now" and "History" are side by side (`RemoteStatisticsDialog`).
- A screen reader hears each figure with what it is. The speeds are not read aloud when they change. The bars of the days are a slider.

## Known limits

- Search by text, search by what a photo looks like, and smart albums do not look in photos of servers. Text in them is not read.
- Videos made from a memory, backups of memories and memories made by hand only use photos of the device.
- Some orders of Photos are slow with 100,000 photos of servers (measured on a computer, not on a phone): by name with groups by year takes 156 to 669 ms for each page; opening the viewer by name with groups by day takes 979 ms; by size, date changed, folder and random sort everything again for each page.

## Invariants

- No remote file is ever replaced.
- Nothing is renamed, moved or deleted unless `allowChanges` is on for that server.
- Nothing is moved or deleted without a `RemoteDestructiveLock.Pass`.
- Without a limit for the space, nothing is removed from the device by itself.
- Collections and the folder explorer never open a connection.
- A synthetic `MediaKey("remote", n)` never reaches Room, MediaStore or a saved state.

## Related decisions

- [ADR-013](../adr/ADR-013-no-internet-release.md), [ADR-047](../adr/ADR-047-remote-albums.md)
