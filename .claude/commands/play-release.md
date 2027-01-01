---
description: Bump, gate, build and publish a signed Lightforge Studio AAB to Google Play with per-locale release notes
argument-hint: "[patch|minor|major|replace] [alpha (default) | production [rollout fraction]]"
---

# Play Store release: Lightforge Studio: Gallery

Arguments: `$ARGUMENTS`. The first word is the bump size; if it is missing, choose it from the commits since the
last release using the rule in `AGENTS.md`. `replace` keeps `versionName` and only raises `versionCode`. Use it to
swap the build of a release that Google has not approved yet. Any remaining words name the track: `alpha`
(Closed testing - Alpha, the default) or `production`, optionally followed by a staged-rollout fraction such as
`0.2`. Without a fraction a production release rolls out to everyone.

## Repository facts

| Item | Value |
|---|---|
| Package | `com.librestatic.lightforge` (the store build is the `offline` flavor) |
| Play Console app | "Lightforge Studio: Gallery" in the app list of `https://play.google.com/console/u/0/developers/7999945149961326518/app-list` |
| Version | `versionName` and the local `?: <code>` fallback in `app/build.gradle.kts`. The fallback is stale, so pass `-Plightforge.versionCode=<code>` instead of relying on it |
| Tracks | `alpha` (Closed testing - Alpha) and `production`, by API id |
| CI version code | `GITHUB_RUN_NUMBER + 100` (`.github/workflows/release.yml`) |
| Release notes | `store/play/release-notes/<versionName>.txt`, one `<locale>…</locale>` block per folder in `store/play/listings/` |
| Signing | Gradle signs `bundleOfflineRelease` with the upload key from `~/.android/lightforge/keystore.properties` |
| Upload certificate SHA-256 | `1dbd3d04b427de3469e946f3dd87d317fabf6b2ff32ab6925883ed97a9e8ab9c` |
| All files access | Off in every Play build: pass `-Plightforge.allFilesAccess=false`. Play rejected `MANAGE_EXTERNAL_STORAGE` for a gallery on 2026-10-28 ("Not a core feature"), and the listings say no all-files access is needed |
| CI gate | `./gradlew :app:assembleOfflineDebug :app:assembleOfflineRelease test lint :app:bundleOfflineRelease` then `python tools/verify_offline_release.py` |
| Outputs | `app/build/outputs/bundle/offlineRelease/*.aab` and `app/build/outputs/mapping/offlineRelease/mapping.txt` |

## Steps

1. **Preflight.**
   - For production, remind the user and harness to regenerate and present the in-app What's new dialog.
     Follow the production news checklist in `AGENTS.md` before building or promoting the candidate.
     Record both Play endpoints and show the updated preview to the user before deployment.
     Pass `-Plightforge.newsCandidateCode=<code>` matching the production versionCode to every candidate build.
   - You are on `main` and in sync with `origin/main`.
   - The working tree usually holds many uncommitted user files. Stage explicit paths only; never `git add -A`
     or `commit -a`.
   - Run `free -h`, and check swap as well. The gate needs about 10 GB with the flags below. With less free, drop to `--max-workers=2` without `--parallel` (about 5 GB); stop below that,
     or if another Gradle build is running.

2. **Version.**
   - Find the last `versionCode` uploaded to Play with `tools/play-publish.py status` ("highest uploaded versionCode").
   - Find the latest CI code with `gh release list --limit 3`.
   - New code: above both, and equal to the next CI run number + 100 when the Release workflow is enabled
     (`gh workflow list --all`).
   - Set `versionName` (unless `replace`), and set the `?: <code>` fallback to the new code too. A production
     release has no pre-release suffix (`1.0.0`, not `1.0.0-beta`); alpha releases keep `-beta`.
   - Commit the bump alone: `chore(release): bump version to <versionName>`.

3. **Release notes.**
   - Write `store/play/release-notes/<versionName>.txt` from `git log --no-merges <last release>..HEAD`.
   - Cover user-facing changes only, in every listing locale (en-US, es-419 with voseo, es-ES, pt-BR, pt-PT,
     fr-FR, de-DE, it-IT).
   - End each block with `Report problems at github.com/LibreStatic/lightforge/issues`, translated.
   - Use in-app names for features: check `app/src/main/res/values*/strings.xml`.
   - Each block must stay at most 500 characters; check that with a script.
   - Commit: `docs(release): add <versionName> release notes`.

3b. **Baseline and Startup Profiles.**
   - Compare `git log -1 --format=%cd -- app/src/main/baseline-prof.txt` with the commits since the last release.
   - If `app/` or `feature/` code changed since the profiles were last regenerated, regenerate them with
     `scripts/generate-baseline-profile.sh`. It runs on `emulator-5554`; set `ANDROID_SERIAL` to use another device.
     Stale profiles leave new code interpreted on first use, which shows up as jank after install.
   - The script must exit 0. Both `baseline-prof.txt` and `startup-prof.txt` must change only in ways that match the
     code changes; a file that shrinks to a fraction of its size means a journey failed.
   - Commit both files alone: `perf(profile): regenerate baseline and startup profiles`.
   - If no device is available, say so in the final report rather than skipping silently.

4. **Local CI gate, before pushing.**
   - Create a clean worktree:
     `git worktree add --detach ~/.cache/claude-tmp/ugallery/release-wt main`. Never use /tmp or /dev/shm.
   - The worktree has no `local.properties`, so export `ANDROID_HOME=ANDROID_SDK_ROOT=$HOME/Android/Sdk`.
   - Run the CI gate there with `--continue -Plightforge.versionCode=<code> -Plightforge.allFilesAccess=false --max-workers=4 --parallel`,
     `-Dorg.gradle.jvmargs="-Xmx3g -XX:MaxMetaspaceSize=768m"` and `-Pkotlin.compiler.execution.strategy=in-process`.
   - Use the system JDK (`/usr/lib/jvm/java-27-openjdk`): on Java 17, Robolectric's SDK 36 tests and lint fail.
   - Run it from a script file in the background; the context-mode hook blocks raw `./gradlew` in Bash.
   - Redirect output to a log and print `exit=$?`. Never pipe Gradle through `rtk err`, which hides failures.
     Grep the log for `^e:|FAILED`.
   - For each failure, find out first whether the code, the test or the environment is at fault. Fix it in its own
     commit and rerun only the failed task or test until it passes. Never skip, delete or loosen a check to pass.
   - The complete gate must then pass once on the final commit; Gradle reuses the tasks whose inputs did not change.

5. **Push** `main`. If any workflow is `disabled_manually`, say so and do not enable it without asking.

6. **Verify and stage the bundle.**
   - Check that `jarsigner -verify` passes on the AAB.
   - Check that `keytool -printcert -jarfile <aab>` shows the upload certificate SHA-256 above.
   - Check that the bundle's manifest has no `MANAGE_EXTERNAL_STORAGE`: `unzip -p <aab> base/manifest/AndroidManifest.xml | grep -a -c MANAGE_EXTERNAL_STORAGE` must print 0 (the same command finds `MANAGE_MEDIA`, so it reads the protobuf manifest).
   - Copy it to `~/Downloads/lightforge-<versionName>-<code>.aab` and write a `.sha256` next to it.
   - Copy `mapping.txt` too, renamed to `lightforge-<versionName>-<code>-mapping.txt`.
   - Remove the older bundles there.

7. **Publish through the API.** See "Publishing to Google Play" in `AGENTS.md`.
   - Always pass `--mapping app/build/outputs/mapping/offlineRelease/mapping.txt` and the track:
     `--track production` for production, plus `--rollout <fraction>` for a staged rollout.
   - Production first: the track must target countries, which only the Console can set (Production >
     Countries / regions). The script checks it before uploading; if it fails, ask the user to add them.
   - `tools/play-publish.py publish --aab <aab> --mapping <mapping> --track <track> --dry-run`: it must print the
     country count, the new versionCode, the rollout, notes for 8 languages and "edit validated".
   - Rerun it without `--dry-run`. If the commit refuses to send changes automatically, rerun with `--no-review`
     and finish from Publishing overview (Submit, then Send changes for review).
   - `tools/play-publish.py status` must show the track with the new release.
   - In the Console's release review page, *devices no longer supported* must stay 0. Check it with Claude in Chrome
     when the manifest or dependencies changed.
   - Fall back to the Console flow below only if the API is unavailable (for example a 403: the service account
     lacks access, so ask the user).

7b. **Console fallback.** Use Claude in Chrome (`mcp__claude-in-chrome__*`) and work on the DOM first.
   - Open the app, then Test and release > Testing > Closed testing > the track > **Create new release**.
   - **The upload is the user's step.** `file_upload` caps at 10 MB, and injecting the file with JS or a localhost
     server needs the user's explicit authorization. Otherwise ask the user to click Upload and pick the AAB in `~/Downloads`.
     Wait until `find` reports the bundle row with the new code.
   - Release name: keep the suggested `<code> (<versionName>)`.
   - Release notes:
     - fill the textarea with `form_input`, using the file contents without the trailing newline;
     - click it, then press `ctrl+End`, type a space and press Backspace, so Angular registers the change;
     - check that the counter reads "Release notes provided for 8 of 8 languages".
   - Click **Next**.
     - Expand the warnings. A native-debug-symbols warning is expected.
     - In the supported-devices table, *devices no longer supported* must be 0.
     - Stop on any error, or on any other warning or device drop, and report it.
   - Click **Save**, then **Go to overview**. The list must show only the intended track change, "Start full rollout".
   - Click **Submit N changes for review**, then **Send changes for review**. Check that the heading becomes
     "Changes in review".
   - Afterwards, the mapping file can go into App bundle explorer > the new version > Downloads >
     ReTrace mapping file, if it is under 10 MB (`file_upload`). Otherwise ask the user.
   - Clicking by `ref` often does nothing in the Console. Click coordinates from a fresh scaled screenshot instead.
     The viewport height changes, so re-read the bottom bar before clicking it.

7c. **Staged production rollout.** To widen it later, rerun nothing: raise the fraction or complete it from the
   Console (Production > Releases > Manage rollout). Halt a bad rollout there too.

7d. **Store listing.** When a release changes what the app offers, update `store/play/listings/*/` (run
   `python3 store/play/check_listings.py`), then `tools/play-publish.py listings --dry-run` and without it.

8. **Replace a build already in review** (`replace`).
   - Publishing overview > **Remove changes** > confirm.
   - On the track, click **Create new release**, which supersedes the unsent draft.
   - Repeat step 7. "Edit release details" only changes the name and the notes.

9. **Close out.**
   - Remove the worktree only if nothing else needs it.
   - Report: the commits pushed, whether the profiles were regenerated, the gate result, the AAB path and versionCode, and the Console state.
   - Update `store/play/closed-testing.md` only if the user asks; it is their uncommitted file.
