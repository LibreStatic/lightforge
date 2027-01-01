# ADR-047 — Albums that stay on the user's own servers

Status: accepted  
Date: 2026-12-29  
Amends: ADR-013 (what the network is used for)

## Context

People keep photos on a NAS or a computer at home and want to look at them as if they were on
the device, without copying everything first. Lightforge already connects to the user's own SFTP
and SMB servers for backup (see [remote backup](../flows/remote-backup.md)), but only to write
archives and to read them back.

## Decision

### Scope

- A **remote album** is a folder on a server plus everything below it, except the folders that the
  person leaves out. It appears in Collections and at the first level of the folder explorer.
- What is left out is saved with the album; what is included is not listed one by one. A folder that
  was left out is never listed or read, except while folders are being chosen.
- Remote photos are **not** added to the library: they have no MediaStore row and no Room row, so
  they do not appear in Photos, search, People, Places or memories. The viewer gets a synthetic
  `MediaKey("remote", n)` that is valid only while the process lives and is never stored.
- Protocols: SFTP, SMB 3, WebDAV over HTTPS, FTPS and FTP, the same ones that backups accept.

### Connections

- There is one list of servers for the whole app, and one set of steps to add one. A server that
  backups use can be chosen for albums, and the other way round. The folder of the album is chosen
  separately and the backup folder does not change. Secrets stay in the same vault, by connection id.
- A server that was added only for its albums has no folder for copies. "Copies on your server" asks
  for it, and for what to copy, before the first copy.
- Removing a server also removes its albums from the app, after saying so. Nothing is deleted there.
- FTP connections were first kept only in the albums store, because backups could not use them. They
  now can, so those connections move to the common list when the app starts. Each one leaves the albums
  store only after it is in the list.
- TLS certificates that the system does not trust are pinned after the person confirms them, like
  SSH host keys. A different certificate later stops the connection.
- Plain FTP sends the password and the photos unencrypted. It is allowed because many devices at
  home offer nothing else, and only after a warning. Unencrypted WebDAV (`http://`) stays blocked
  by `network_security_config.xml`.

### Thumbnails

- Opening a folder also prepares the thumbnails of the folders below it: N levels, 2 by default
  (the folder and one level more), 1 to 5 or no limit, with an override per server.
- The network rules are separate for Wi-Fi and mobile data: open full photos, play videos, prepare
  folders ahead. Where full photos are off, only the small picture inside the file is read.
- Up to 2 connections are open to an SFTP or SMB server, one of them kept for whole files, so that a
  large photo never holds back the thumbnails. A server that accepts only one gets everything through
  it. Photos turned into thumbnails at once are limited by the processor and the memory of the device.
- Collections never connects to a server by itself. It shows covers that are already saved.

### What is kept on the device

- Thumbnails, complete photos and the beginnings of videos share **one limit** (`RemoteCache`, 500 MB by
  default, up to 25 GB). What was not seen for longest leaves first. What is on screen, playing, being
  uploaded or being edited never leaves.
- With **No limit** nothing is ever deleted by itself. Saving stops when about 1 GB is free and goes on
  above 1.5 GB. Meanwhile a red button over the photos says so, and what the person opens still opens.
  Deleting to make room was rejected: without a limit the person expects everything to stay.
- By itself the app downloads, in this order: the complete photos on screen, half a screen more on each
  side, the photos under 100 KB of the open folder (or of the whole album in "All files"), and the first
  5 seconds of the videos on screen and a quarter of a screen away. What the person opens goes before all.
- Each of these can be turned off for Wi-Fi, mobile data and roaming. Roaming starts with everything off,
  and videos start off on mobile data. Settings saved before this existed never allow more than they did.
- The beginning of a video is kept in a store of its own and not in the cache of the player, because that
  one has its own limit and could not take part in this one.

### All files

- An album can also be seen whole, with its subfolders, in the timeline of Photos. The timeline is reused, not copied.
- The folder that the person chose is a privacy limit. Nothing outside it is asked for or shown. A link opens
  only by hand and only when the listings of the album show that it stays inside; then the real place is opened. The
  list of folders follows the same rule: it begins at that folder and reads a branch only when it is expanded. A
  server that hides that something is a link cannot be told apart.
- Nothing is added to Room for it. The list lives in memory while it is on screen and is rebuilt from the
  saved listings, because the server is the only one that knows what it holds.
- What a file is comes from its first bytes, not from its name. A server protocol gives no reliable type:
  SFTP, SMB and FTP give none, and WebDAV servers usually derive it from the name.

### Changes on the server

- Uploading is always available and never replaces a file: it writes a hidden temporary file and
  moves it to a free name.
- Renaming, moving and deleting are off until the person turns them on in Settings, after a
  warning. There is no trash on the server, so the confirmation says that deletion is permanent.
  Only empty folders can be deleted.
- Deleting and moving ask to confirm who it is when the app does so for the photos of the device.
  `RemoteFileChanges` needs a `RemoteDestructiveLock.Pass` for both, so no screen can skip it.
- What the person chose for a server stays when its last album is taken away, except this permission,
  which has to be given again.

## Consequences

- `okhttp` and `commons-net` join the network clients of the reviewed list in
  `tools/verify_offline_release.py`.
- "All transfers are encrypted" is no longer true when the person picks plain FTP. The privacy
  policy and the Play declarations say so.
- FTP servers cannot guarantee that a name is still free at the moment of the final move. The app
  checks just before.
- "All files" orders by the date in the name of the file or the one of the server. A photo whose name has no
  date and that was copied without keeping its date appears on the day of the copy.
- An upload that is interrupted because Android ends the app is not resumed. Its hidden temporary
  file can stay on the server.
