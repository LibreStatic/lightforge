# Project Rules

- All commits must be written in English, regardless of the language used in the prompt.
- The application's core strings must be written in English and implemented with full localization support for English, Spanish, French, Portuguese, Italian, and other common languages.
- Bump `versionName` in `app/build.gradle.kts` in its own commit before every store release; never upload a new build under the previous version. Patch (`x.y.Z`) for fixes and small, self-contained changes (including a single small feature), minor (`x.Y.0`) for medium changes (several features, a reworked screen or flow), major (`X.0.0`) for a large overhaul; keep the pre-release suffix (e.g. `-beta`) on alpha releases, and drop it for production (the first was `1.0.0`). The `versionCode` must also be higher than the last uploaded one.
- UI foreground/background combinations must use matching Material semantic color-role pairs (for example, `secondaryContainer` with `onSecondaryContainer`). Custom content must inherit the container content color unless an explicitly validated pair is required. Validate contrast in light, dark, and dynamic color themes; do not use unrelated semantic roles or hard-coded colors.
- User-facing text uses plain, everyday words. Say what happens and what the person can do, not how the app does it internally. Never show internal or platform terms (MediaStore, URI, index/indexing, embeddings, derived data, payload, token, intent, sidecar, decoder, MiB, non-destructive, class names, exception messages or error codes) unless the person needs the term to act, for example a format or codec they choose in an advanced export setting, a server protocol they type in, or a value they must compare. In that case add a plain explanation next to it. Write errors as what went wrong in everyday terms plus the next step; log the technical detail instead of displaying it. Apply this to every locale.

# Working by complete flow

The unit of work is a complete functional flow (for example "back up to a server", from setup to restore), not each small edit. Progress is measured in finished flows, not in how many checks were run.

**While implementing**

- Put working code first. Compile incrementally only the modules you touched, and run only the tests that cover the code you changed (`:module:testDebugUnitTest --tests …`).
- Do not run whole suites, `lint`, signed release builds, emulator passes, benchmarks or profile generation after each change.
- Group the changes of one screen or flow before you open Compose Driver, and reuse the running process, emulator and test data.
- **Exception, never deferred:** a change that could lose or corrupt photos, or that touches permissions, private albums, credentials or any other security boundary, gets a targeted check as soon as it is written: a test that would fail without the change, on a device when the behavior depends on the platform.

**When a flow is finished**

- Do one integrated review: screenshots, accessibility tree, navigation, interaction, light, dark and dynamic color, and the window sizes and font scales that matter for that flow.
- Collect the defects, fix them together, and repeat only the checks those fixes affect.

**Milestones and final acceptance**

- Real emulators or devices, benchmarks, Baseline Profiles and the exhaustive suites belong to the milestones that need them and to final acceptance. A flow that depends on device behavior still needs its device check before it counts as finished.
- Keep valid evidence. A result still counts while the code it covers, its dependencies and the test itself have not changed; note the build or commit it came from. Repeat it when any of those changed or when you cannot tell.
- A store release always runs its complete gate on the final commit (`.claude/commands/play-release.md`). Earlier evidence does not replace it.

**When a check fails**

- First find out whether the problem is in the code, the test or the environment. Then fix that and rerun the failed check, not everything.
- Never reduce coverage, delete or skip a test, or loosen an acceptance criterion to get a green result. Change a test only when the intended behavior changed or the test is wrong, and say so.

**Scope**

- Do not chain general audits or optimizations that the milestone does not need. Write non-blocking findings down with enough detail to act on later, tell the user, and go on.
- Close pending features before opening new work. Report which flows are finished, which are pending and which acceptance criteria are still unmet or unchecked.

# Compose UI visual feedback (Compose Driver)

When changing native Android Jetpack Compose UI, use Compose Driver as the default visual feedback loop when the affected composable can run in the headless environment.

Use it once per finished screen or flow, not after each edit. While implementing, render early only when a layout question blocks you. When the flow is ready:

1. render its screens in one session (`reset` and `variant` switch preview, theme and size without a restart);
2. inspect the semantics trees;
3. inspect the screenshots visually;
4. interact with it if the flow has states, menus, scrolling, dialogs, sheets, or navigation;
5. correct layout, clipping, hierarchy, contrast, or state issues together;
6. render again only the screens those corrections changed.

Do not claim a UI change looks correct without inspecting a rendered result when Compose Driver is available.

Use a real Android emulator/device instead when behavior depends on hardware, OEM behavior, SurfaceView/TextureView, CameraX/camera hardware, codecs/video surfaces, WebView behavior, graphics behavior that Robolectric cannot reproduce, system UI/insets requiring device verification, or anything Compose Driver cannot faithfully execute.

Quick start (full guide, selectors and limitations: `tools/compose-driver/README.md`):

```bash
scripts/compose-driver.sh list                          # renderable previews
scripts/compose-driver.sh start CleanupPreview          # build + serve (≈30–40 s warm); add --dark, --qualifiers w360dp-h640dp, --font-scale 1.3
scripts/compose-driver.sh tree                          # semantics tree (text)
scripts/compose-driver.sh shot cleanup                  # -> build/compose-driver/screenshots/cleanup.png, then Read it
scripts/compose-driver.sh click tag=cleanup-trash-large-videos
scripts/compose-driver.sh reset PhotoEditorPreview      # fresh state or another preview, no rebuild
scripts/compose-driver.sh variant --dark --font-scale 1.3   # other theme, size or font scale, no restart
scripts/compose-driver.sh stop
```

Renderable entry points are zero-argument `*DriverPreviews.kt` files in a feature's `src/debug` source set that feed fake state into the real production composable. Add one there for the screen you are changing (never duplicate production UI, never put fake state in `src/main`) and list the feature in `tools/compose-driver/build.gradle.kts`.

# Measuring performance

Never judge jank, startup or frame times on a debug build or in Compose Driver. Both run Compose interpreted and without R8, and Compose Driver also runs under Robolectric, so they can be several times slower than what users get. Measure on the `benchmark` build type (Macrobenchmark, `docs/benchmarks/README.md`) or on the minified `remoteacceptance` release (`-Plightforge.remoteReleaseAcceptance=true`) with Perfetto. A debug build is fine for finding *what* recomposes, not for deciding *whether* it is slow.

The Baseline Profile (`app/src/main/baseline-prof.txt`) and Startup Profile (`startup-prof.txt`) are generated from the journeys in `:baselineprofile`. When you add or rework a screen users reach often, add it to a journey there. Regenerate both profiles once per store release (step 3b of `.claude/commands/play-release.md`) or when a milestone is about startup or scrolling performance, not after each screen: run `scripts/generate-baseline-profile.sh` and commit them on their own.

# Publishing to Google Play

`tools/play-publish.py` publishes through the Play Developer API, so a release needs no Console clicks and no manual upload.

- The key is the organisation-wide LibreStatic service account `play-publisher@librestatic-publisher.iam.gserviceaccount.com`. Its JSON key lives in `~/.android/librestatic/` (override the path with `LIBRESTATIC_PLAY_KEY`). Never copy it into a repository, print it or paste it anywhere.
- The script only needs the standard library and the system `openssl`.
- `tools/play-publish.py status` lists every track with its releases.
- `tools/play-publish.py publish --aab <offline release aab> --mapping app/build/outputs/mapping/offlineRelease/mapping.txt [--track alpha|production] [--rollout 0.2] [--dry-run] [--no-review]` does the following:
  1. uploads the bundle and its R8 mapping;
  2. puts one release named `<versionCode> (<versionName>)` on the track, with the notes from `store/play/release-notes/<versionName>.txt`;
  3. commits the edit, which sends it for review.
- Run `--dry-run` first: it validates the edit and discards it.
- If the commit says the changes cannot be sent automatically, rerun with `--no-review`, then send them from Publishing overview.
- `tools/play-publish.py listings [--dry-run] [--no-review]` sets the title, short and full description of every locale folder under `store/play/listings/` (images and other locales are untouched) and prints which locales changed. Run `python3 store/play/check_listings.py` first.
- Build every Play bundle with `-Plightforge.allFilesAccess=false`. Play rejected `MANAGE_EXTERNAL_STORAGE` for this app on 2026-10-28 ("Not a core feature"); the advanced storage mode stays in non-Play builds only.
- The package is read from `applicationId` (`com.librestatic.lightforge`).
- The closed track is `alpha`; production is `--track production` (add `--rollout 0.2` for a staged rollout). Production must target countries first, which only the Console can set; `publish` checks it before uploading.
- If the API answers 403, the service account lacks access in Play Console > Users and permissions. Ask the user; do not grant it yourself.

## What's new before every Google Play production release

Before building the production candidate or promoting an existing bundle, explicitly remind both the user and the harness that a new in-app What's new dialog must be regenerated and shown to the user before deployment. Record that reminder in the release checklist and report the result to both.

1. Run `python3 tools/play-publish.py status`. Identify the last published **production** versionName, versionCode and corresponding Git ref. Record those, the new Play versionName, versionCode and candidate ref in the release evidence. If either endpoint is unclear, resolve it before publishing.
2. Map only the changes in the previous Play production release (exclusive) through the new Play production release (inclusive). Run `bash tools/release-news-range.sh "$previousPlayRef" "$candidateRef"`. Review the full diff and commits, including cherry-picks and reverts. Exclude changes already shipped. Never use an alpha, the last build, a fixed number of commits or the user's installed version as the baseline.
3. Regenerate the localized `whats_new.xml` resources and `WhatsNewDialog.kt` pages for that range. Show how each UI/UX change works with a simple animated illustration and a reduced-motion state. Keep the final scrolling list exclusively for verified fixes. Update `PREVIOUS_PLAY_CODE` in `GalleryReleaseNews.kt` and build with `-Plightforge.newsCandidateCode=<new production versionCode>` matching the candidate.
   Write each page in this format, in every locale:
   - Title: what the person gains, up to about five words.
   - Lead: one short sentence that says what is new. No second paragraph.
   - Actions: up to three short rows, one action each, that start with the action in **bold** ("**Scroll up** to bring it back").
   - Every control named in the text is in **bold** with its icon to the left, as in "<search icon> **Search**". Use the same icon and the same label the app shows, and keep them together on one line. A control without an icon is only bold. Never invent an icon.
   - Bold is only for actions and control names. The icon is decorative for screen readers, which read the name once.
   - The whole page fits without scrolling on a regular phone at the default text size. Large text may scroll.
   - The list of fixes stays plain: one sentence per fix.
4. Render the new dialog with `WhatsNewPreview` and present the actual preview and release range to the user before uploading or promoting to production. Verify skip, completion and permanent opt-out. Recheck the mapping if the candidate changes. Never ship the draft or reuse an older release's dialog.
