# Nodkin

A private nap and feed tracker for one parent on one Android phone. It works offline, with no account, server, ads or analytics.

Nap times are estimates. Your baby's sleepy cues come first.

- [Requirements](docs/requirements.md)
- [Build plan](docs/plan.md)
- [Roadmap](docs/roadmap.md)
- [Tests on your phone](docs/phone-tests.md)

## Set up a Mac to build it

1. Install JDK 17 and the [Android command-line tools](https://developer.android.com/studio#command-line-tools-only).
2. Install the SDK packages: `platform-tools`, `platforms/android-37.1`, `build-tools/36.0.0`.
3. Tell Gradle where they are:

   ```sh
   export JAVA_HOME=$(/usr/libexec/java_home -v 17)
   echo "sdk.dir=$HOME/Library/Android/sdk" > local.properties
   ```

## Build and test

```sh
./gradlew :core:test :app:testDebugUnitTest   # unit tests
./gradlew :app:lintDebug                      # lint
./gradlew :app:assembleRelease                # signed APK to install
```

The APK is written to `app/build/outputs/apk/release/app-release.apk`.

Debug builds are named "Nodkin dev" and use a separate app id, so testing can't touch real data. Run device tests only on an emulator.

## Install on the phone

1. On the phone, open **Settings > About phone** and tap **Build number** seven times.
2. In **Settings > System > Developer options**, turn on **USB debugging**.
3. Connect the phone by USB and accept the prompt on its screen.
4. Run:

   ```sh
   ~/Library/Android/sdk/platform-tools/adb install -r app/build/outputs/apk/release/app-release.apk
   ```

`-r` updates the app and keeps its data. **Don't uninstall to fix a failed update: uninstalling deletes every nap and feed.**

## The signing key

Android only accepts an update signed with the same key as the installed app. The key is kept outside this repository:

- `~/.nodkin/nodkin.jks`: the key
- `~/.nodkin/signing.properties`: its password

**Back up both files in your password manager.** If either is lost, updates can't be installed over the app. You would have to export your data, uninstall, install again and restore.

Never commit these files or paste the password anywhere.

## Private test data

Tests that use a real Huckleberry export read it from `private-fixtures/`, which git ignores. Without it, they skip and say so.

## Good to know

- **Swiping the app away is safe.** Timers and alerts keep working.
- **"Force stop" in Android Settings cancels alerts** until the app is opened again. No app can avoid this.
