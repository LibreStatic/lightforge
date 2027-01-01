# MP4 recovery checks

Use an isolated Android emulator. The loopback WebDAV fixture serves only the two test videos under `/Camera`. Both come from the app's existing motion fixture. The server never writes files and requires no credentials.

Build the viewer test APK with `:feature:viewer:assembleDebugAndroidTest`. Install it on the test emulator. Build and install the app and its test APK together with `-Plightforge.pdfAcceptance=true :app:assembleOfflineDebug :app:assembleOfflineDebugAndroidTest`. This selects the existing isolated acceptance package. The app test refuses to run against the production package.

Run `python3 tools/mp4-repair/fixture.py` on the host. In another terminal, set `ANDROID_SERIAL` to the test emulator and run

```sh
adb -s "${ANDROID_SERIAL:?}" shell am instrument -w -e repairScreenshots true \
  -e class com.librestatic.lightforge.feature.viewer.RepairDeviceTest \
  com.librestatic.lightforge.feature.viewer.test/androidx.test.runner.AndroidJUnitRunner

adb -s "${ANDROID_SERIAL:?}" shell am instrument -w -e mp4Fixture loopback \
  -e class com.librestatic.lightforge.RepairPickerDeviceTest \
  com.librestatic.lightforge.pdfacceptance.test/androidx.test.runner.AndroidJUnitRunner
```

The second test uses the emulator's host address `10.0.2.2:23947`. Stop the fixture with Ctrl+C after both directions pass. Screenshots are in each test target's cache under `repair-*.png`. Use `adb exec-out run-as` with the target package to copy them.

The viewer test checks recovery with and without playback tables, seeking, rendering past a damaged stretch, original bytes, successful publication and an interrupted write. The app test uses the production picker with a local source and server reference, then the reverse. Neither test modifies an existing gallery item.
