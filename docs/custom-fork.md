# Element X QuickMe nightly

## Install on either Android phone

1. Install [Obtainium](https://obtainium.imranr.dev/) and add
   `https://github.com/BierDav/element-x-android` as a GitHub source.
   Keep the default stable release selection. The published nightlies are marked latest.
   If a filter is needed, use `^Element-X\.apk$`.
2. Allow Obtainium to install apps when Android asks. Install **Element X QuickMe nightly**.
   The same [universal APK](https://github.com/BierDav/element-x-android/releases/latest/download/Element-X.apk)
   also works for a manual installation. No GitHub account or developer key is needed.
3. Sign in and verify the new Matrix device. The separate package
   `at.quickme.element.nightly` has its own data. Keep the official client until you
   have verified the new session and can read encrypted history.
4. Allow notifications. This is the F-Droid flavour with UnifiedPush. Install a
   [distributor](https://unifiedpush.org/users/distributors/) such as ntfy, select it
   in notification settings and run the notification troubleshooter. Check delivery
   with the screen locked. Google's Firebase push service for the official package
   is unavailable. Android can delay background work, so test incoming calls too.

Keep Obtainium checking daily and accept Android's installation prompts. Updates use the
same signing certificate and retain local data. The APK certificate SHA-256 is
`936ff0c8410f64bfb8116f6f30f76b1f97817ca3f6ef7c41a6738221a4606369`.

## Check an over-the-air update

The version in Settings ends in the short Git commit of the running fork code.
Open the app online for at least five seconds, then start a fresh process. For a
manual check use Android's **Force stop** and reopen the app. Swiping the app out
of Recents may leave it running. The commit should change to the published one
while the numeric Android version code stays the same. Never clear storage.

[Overdub](https://github.com/BierDav/overdub) is experimental. It checks signatures
and the native build ID. The server receives a random installation ID and health
reports. A background start does not count as a failed launch. A foreground start
is marked healthy after five seconds resumed. The runtime can roll back a bad
patch. Repository writers can take a rollout back in the
[console](https://overdub.quickme.at/). That returns the phone to the shipped APK.

## Ship a change

* The normal Android Gradle modules stay native. Overdub 0.1.0-beta.2 targets Kotlin
  Multiplatform, so `fork/` is a separate Android KMP build included in the app.
  Put updateable Kotlin and Jetpack Compose code under `fork/src/androidMain/kotlin/`.
  The main content frame and version formatter are examples. Adding new entry
  points to the surrounding app requires an APK.
* Every push to `main` queues a cumulative update. The job compares each release
  with the full pushed tree. It restores the seven latest nightlies up to the
  last native change from their `overdub.zip` release assets. Keep the assets
  with their tags. Each contains the exact Android manifest and library list
  used for that APK. A new revision getter makes even a revert reach phones.
* A library, resource, build script or native app change, a compiler refusal,
  missing release data or a publishing failure leaves the OTA run red and
  requests a [native build](https://github.com/BierDav/element-x-android/actions/workflows/fork-nightly.yml)
  immediately. Check that release on both phones. Devices older than the supported
  set must update their APK. A scheduled build runs every day at 02:17 UTC.
  The serialized builds use Unix seconds as the Android version code.
* The OTA caller lives in `fork-kit.yml` so an expected OTA refusal cannot hold
  the next sync indefinitely. The guard runs only for pull requests. The native
  workflow runs separately and its failures still block automatic merges.
* Run `python3 -B -m unittest discover -s tools/fork/tests` to test release selection.
  With JDK 21 and Android SDK 37.1 installed, run `./gradlew -p fork overdubRelease`,
  edit a function and run `./gradlew -p fork overdubUpdateAndroid -Poverdub.mode=patch` to inspect a local patch.
  Local release data stays out of Git.

## Maintenance

[BierDav/fork-kit](https://github.com/BierDav/fork-kit/actions/workflows/sync-forks.yml)
checks upstream `element-hq/element-x-android:develop` every two hours. Clean changes
merge through a PR to `main` after **Check nightly** and **fork-kit/hold** pass.
Apply `fork-kit:hold` to pause a PR. Resolve conflicts on `fork-kit/sync`.
Review upstream changes to `.github/` before dispatching the central workflow
for this repository with `allow-workflow-changes`. Check for new upstream workflows
and disable them in Actions. The inherited workflows remain unchanged on disk.

Keep GitHub's `apk-signing` and `ota-signing` environments restricted to the branch
`main` only. PR builds are unsigned. The publishing runners never check out app code.
An encrypted external backup holds the PKCS12 keystore, its password and the
Overdub signing key. Restore the original keys if an environment must be recreated.
Changing the APK signer prevents in-place upgrades.
