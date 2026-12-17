# GateOpener 2.0

GateOpener lets you control Home Assistant devices from your phone or Android Auto.
Install one app on a phone running Android 9 or later. Set up your devices on the phone
and choose which shortcuts appear on the car display.

The interface is in English. GateOpener keeps the device names you enter and the names
it receives from Home Assistant in their original language.

## Set up the connection

1. In Home Assistant, open your profile, go to **Security**, and create a long-lived access token for GateOpener.
2. On your phone, tap **Connect to Home Assistant**. Enter the HTTPS address you use away from home,
   such as `https://ha.example.com`. Omit the `/api/` suffix. Paste the token without the `Bearer` prefix.
3. Tap **Test connection** to check the address and token using `GET /api/`. Tap **Verify and save**
   to repeat the check and save the connection. If the check fails, your previous settings stay in place.

If you are upgrading from a version that stored the token in the APK, set up the connection
and add the gate on each phone. Once everyone using the old token has switched to a new one,
revoke the old token in Home Assistant. The build no longer reads `secrets.properties`.

## Add and organize devices

1. Tap **Add device** and search for a Home Assistant entity by name or entity ID.
2. Choose a tile name, action, and icon. Turn on **Show in Android Auto** to include the shortcut
   on the car display, then tap **Save device**.
3. To add another action for the same entity, create a separate shortcut.
4. Open the **⋮** menu on a device card to **Edit**, **Move up**, or **Move down**.
   To delete a shortcut, select **Edit** and then **Remove device**. The entity stays in Home Assistant.

| Home Assistant domain | Available actions |
| --- | --- |
| `cover` | Open, Close, Stop, Toggle, depending on the features the entity reports |
| `switch`, `light` | Turn on, Turn off, Toggle |
| `button` | Press |
| `scene` | Activate |
| `script` | Run |

The original gate shortcut used **Toggle** (`cover.toggle`), which can also close or stop the gate.
If the controller supports a dedicated opening command, choose **Open** (`cover.open_cover`).
Test the action while parked with the gate in view.

## Use the shortcuts

On your phone, tap the action on a device card and confirm the command.
In Android Auto, tapping a tile runs the action immediately. Select **More** to see additional pages.
The car display limits how many shortcuts it can show, so put the ones you use most at the top.

The phone shows the last state reported by `GET /api/states`. Tap **Refresh** to request an update.
Home Assistant can take time to report a physical change, including an automatic gate closure.
A command confirmation means Home Assistant accepted the request. Check the gate itself to verify
its position. If you get no confirmation, check the device before trying again.
GateOpener does not queue or automatically retry commands.

## Change or remove the connection

To replace the token, open **Settings**, paste the new token, and tap **Verify and save**.
Both the phone and Android Auto will use it for subsequent requests. Your shortcuts stay in place.

Changing the server address requires a new token and confirmation that you want to remove
the previous server’s shortcuts. **Remove connection** clears the token and shortcuts from
this phone. To revoke the token, open your Home Assistant profile.

GateOpener encrypts the configuration with AES-GCM using a key held in Android Keystore.
DataStore saves it in a directory excluded from backups. If the key is lost or the file
is corrupted, set up the connection and shortcuts again.

## Build and test

Install Android SDK Platform 37.2 and Android SDK Build-Tools 36.0.0. GateOpener targets
Android 16 (API 36) and supports Android 9 (API 28) and later.

Use [Android Studio with Android Gradle Plugin 9.5 support](https://developer.android.com/studio/releases).
The Gradle wrapper runs Gradle 9.6.1 and `gradle/gradle-daemon-jvm.properties` selects JDK 25.
Android Studio Rabbit 3 includes a compatible JDK. Java and Kotlin both compile to JVM 17 bytecode.
AGP provides Kotlin support, and the Compose and serialization plugins use the same
Kotlin version in `gradle/libs.versions.toml`.

For command-line builds, set `JAVA_HOME` to your JDK 25 directory. From the project
directory on Windows, run the following commands.

```powershell
.\gradlew.bat --version
.\gradlew.bat test lintDebug lintRelease assembleDebug assembleRelease :automotive:bundleRelease
```

The `test` task runs the unit tests for both debug and release.
The debug APK is written to `automotive/build/outputs/apk/debug/automotive-debug.apk`.
The command also builds an unsigned release APK and an unsigned Android App Bundle at
`automotive/build/outputs/bundle/release/automotive-release.aab`.

With a dedicated Android emulator running, use `.\gradlew.bat connectedDebugAndroidTest`
to run the instrumented tests. The test suite uses a local HTTPS server and test doubles,
including `TestCarContext` for Android Auto templates. It requires no private credentials
or access to your Home Assistant server.

## Publish to Google Play internal testing

1. Check that `versionCode` in `automotive/build.gradle.kts` is higher than the last code
   uploaded to Google Play.
2. In Android Studio, sync the project and choose **Build → Generate Signed Bundle / APK → Android App Bundle**.
3. Select the `automotive` module, use the existing upload key and its alias, and build the `release` variant.
4. Upload the signed `.aab` from the destination you selected to the internal testing track in Play Console.

[Home Assistant REST API](https://contributors.home-assistant.io/core/internals/rest-api/) ·
[Cover actions](https://www.home-assistant.io/integrations/cover/) ·
[Android Auto for IoT apps](https://developer.android.com/training/cars/apps/iot)
