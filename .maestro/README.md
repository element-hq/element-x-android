# Maestro

Maestro is a framework that we are using to test navigation across the application.
To setup, please refer at [https://maestro.mobile.dev](https://maestro.mobile.dev)

<!--- TOC -->

* [Run test](#run-test)
  * [Output](#output)
* [Write test](#write-test)
* [CI](#ci)
* [iOS](#ios)
* [Future](#future)

<!--- END -->

## Run test

From root dir of the project

*Note: Since Element X does not allow account creation, we have to use existing accounts to run the Maestro test suite. To run locally, replace the values below with your own test accounts on matrix.org:*

- *`MAESTRO_USERNAME`, `MAESTRO_PASSWORD` and `MAESTRO_RECOVERY_KEY`: the credentials and the recovery key of the main test account;*
- *`MAESTRO_ROOM_NAME`: the name of a room this account has joined. Note that the test will send messages to this room;*
- *`MAESTRO_INVITEE1_MXID` and `MAESTRO_INVITEE2_MXID`: the Matrix IDs of 2 other accounts that will be invited to the rooms created by the test. The display name of the first invitee must be the localpart of its Matrix ID.*

```shell
maestro test \
    -e MAESTRO_APP_ID=io.element.android.x.debug \
    -e MAESTRO_USERNAME=user1 \
    -e MAESTRO_PASSWORD=123 \
    -e MAESTRO_RECOVERY_KEY=ABC \
    -e MAESTRO_ROOM_NAME="MyRoom" \
    -e MAESTRO_INVITEE1_MXID=user2 \
    -e MAESTRO_INVITEE2_MXID=user3 \
    .maestro/allTests.yaml
```

### Output

Test result will be printed on the console, and screenshots will be generated at `./build/maestro`

## Write test

Tests are yaml files. Generally each yaml file should leave the app in the same screen than at the beginning.

Start the Element X app and run this command to help writing test.

```shell
maestro studio
```

Note that sometimes, this prevent running the test. So kill the `maestro studio` process to be able to run the test again.

Also, if updating the application code, do not forget to deploy again the application before running the maestro tests.

Some tips to write robust tests:

- The test account is on matrix.org, so server operations can be slow. Use `extendedWaitUntil` with a generous timeout rather than `waitForAnimationToEnd` with a fixed timeout.
- A `runFlow` with a `when` condition is evaluated only once. If the screen may not be displayed yet, first wait for any of the possible outcomes using a regex, for instance `extendedWaitUntil: visible: "First outcome|Second outcome"`, then use the conditions.
- Text selectors are regexes, so escape special characters such as `?`.
- Prefer ids (test tags, see `TestTags.kt`) to texts when available, for instance `dialog-positive` for the positive button of a dialog.
- When asserting that some content has been sent, use a unique value (see `output.runId` in `timeline.yaml`), so that some content sent by a previous run cannot satisfy the assertion.

## CI

The CI is running the Maestro test suite using the workflow `.github/workflows/maestro-local.yml`, on each pull request opened from the main repository and on demand. The workflow:

- builds the `gplayDebug` APK;
- starts an Android emulator, installs the APK and runs `.maestro/allTests.yaml` using the script `.github/workflows/scripts/maestro/maestro-local-with-screen-recording.sh`, which also records the screen and the logcat of the Rust SDK;
- ends all the remaining sessions of the test account using `tools/mas/delete_all_sessions.py`;
- uploads the Maestro logs and screenshots, the screen recordings and the logcat as the `test-results` artifact. In case of failure, the end of the Maestro log is also added to the summary of the run.

Only one run can happen at a time, since all the runs use the same test accounts.

The test account is `@maestroelement:matrix.org`. It contains a room `MyRoom` to be able to run the Maestro test suite. The GitHub secrets `MATRIX_MAESTRO_ACCOUNT_PASSWORD` and `MATRIX_MAESTRO_ACCOUNT_RECOVERY_KEY` contain its password and its recovery key. The invitees are `@maestroelement2:matrix.org` and `@maestroelement3:matrix.org`.

## iOS

Need to install `idb-companion` first

```shell
brew install idb-companion
```

Also:
https://github.com/mobile-dev-inc/maestro/issues/146
https://github.com/mobile-dev-inc/maestro/issues/107
So you have to change your input keyboard to QWERTY for it to work properly.

## Future

- run on Element X iOS. This is already working but it need some change on the test to make it works. Could pass a PLATFORM parameter to have unique test and use conditional test.
- run specific test on both iOS and Android devices to make them communicate together. Could be possible to test room invite and join, verification, call, etc. To be done when Element X will be able to create account and create room. A main script would be able to detect the Android device and the iOS device, and run several maestro tests sequentially, using `--device` parameter to perform a global test.
