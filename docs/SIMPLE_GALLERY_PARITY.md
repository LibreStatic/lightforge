# Simple Gallery compatible-parity ledger

Reference: `SimpleMobileTools/Simple-Gallery` at `a356401`. This is a behavioral,
clean-room inventory; no GPL source code, resources, names, or visual assets are copied.

| Capability group | Lightforge implementation | Status |
|---|---|---|
| Timeline, albums, favorites, search, details, sharing, trash | MediaStore + Room/AppSearch production paths | Existing |
| GIF/WebP, RAW, large images, video, motion photos | Native decoder and Media3 pipelines with explicit fallbacks | Existing |
| Crop, rotate, flip, tone, filters, video trim/speed/audio | Non-destructive editors and verified pending publication | Existing |
| Collage, GIF creation, widget, private album | Isolated local feature modules | Existing |
| Slideshow | Not implemented | Missing |
| Autoplay, mute, looping, brightness and remembered-position policy | Typed settings plus Room-backed per-video resume checkpoints | Implemented |
| Viewer gestures: pinch and double-tap zoom, brightness, volume, double tap at the sides of a video to skip | One viewer for photos and videos, each gesture with its switch | Implemented |
| Tap at a side of the screen for the item before or after | A band of a seventh of the width (40 to 120 dp), on by default; photos change at once, videos after the double-tap wait unless the tap goes on with quick side taps. A light at the side marks the first and last item | Implemented |
| Second double tap to the real size (1:1) | Off by default; the first double tap keeps its zoom | Implemented, limited by the largest zoom chosen; the picture is the one decoded for the screen, so it gains no detail |
| Zoom with one finger, tap on the video times to skip, sideways drag to move through a video | Switches in the viewer settings; the sideways drag is off by default because it takes the place of the swipe between items | Implemented |
| Swipe down to close from anywhere | From the middle third, and from a side that has no brightness or volume of its own | Implemented with that difference |
| Double tap in the middle of a video plays or pauses | Zooms by default; play or pause can be chosen for each third | Different by choice |
| Thumbnail crop/animation/badges/density | Typed defaults wired into the production timeline | Implemented |
| Whole photos (not cropped to a square) | Switch, off by default, in Photos, device folders and server folders; the picture keeps its shape inside its square, and marks and corners follow the picture. Folder covers stay cropped | Implemented |
| Thumbnail spacing and rounded corners | Settings choices; defaults look as before and spacing never changes the number of columns | Implemented |
| List view for files and folders | Same list and switch in device folders and server folders, remembered for each place on a server | Implemented |
| App/destructive locks | BiometricPrompt with strong biometric or device credential | Implemented |
| Settings backup/restore | Versioned Lightforge JSON through SAF, with legacy settings-only import | Implemented |
| Favorites backup/restore | Fingerprinted media records resolved against the current index, restored through chunked platform approval | Implemented |
| Sort/filter/group and included/excluded folders | Persistent bound Room paging queries over MediaStore volume/bucket identities, shared by timeline, viewer navigation and select-all | Implemented |
| Rename/copy/move/open-with/set-as/print/date repair | Write/delete requests, SAF tree copies, framework intents and local print adapter | Partial: single item from the viewer only; no batch copy/move/rename from the grid selection |
| Hidden (`.nomedia`) folders, hide/unhide, in-place moves, folder operations | Opt-in advanced storage mode, `:core:storage-advanced` (ADR-046) | Implemented behind the mode; SAF fallback and rename benchmark deferred |

## Explicit compatibility mappings

- Hidden/locked folders map to the encrypted Private Album.
- Recycle Bin maps to `MediaStore` trash and its platform expiry behavior.
- Included/excluded folders map to indexed volume/bucket identities.
- PIN/pattern authentication maps to the device credential; Lightforge stores no reusable PIN.
- File operations remain chunked and recoverable and never bypass Android authorization.
  `MANAGE_MEDIA` and the advanced storage mode are platform grants the user gives
  explicitly (ADR-046).

## Explicit exclusions

- Requiring `MANAGE_EXTERNAL_STORAGE`, or silently bypassing platform confirmations. All-files
  access, `.nomedia` mutation and deleting empty folders are allowed only in the opt-in,
  removable advanced storage mode (ADR-046); MediaStore stays the default model.
- Simple Gallery themes, app-icon/color replacement, legacy alternate layouts, and its
  separate video-player screen, because the Lightforge visual contract remains authoritative.
- Importing Simple Gallery settings/favorites files; Lightforge uses its own versioned format.
