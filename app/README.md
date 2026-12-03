# coolwatchy Android app

Install the companion firmware on a Watchy v2.0 and the debug APK on an
Android 8 or newer phone. In the app, tap **Connect** and allow Bluetooth
discovery. Android 8–11 also requires location permission and location
services for scanning.

Type up to 16 printable ASCII characters and tap **Send**. The app saves
the message on the phone. Press **Up** on the watch face.
Select your watch when prompted on the first connection. The app shows the
time it received the watch's hello packet. The oldest queued message appears
on the watch. Press Up again for the next message, or Back to clear the text.
The app sets the watch clock using the phone’s time and
fetches current weather for the OpenWeather city in the firmware settings.
The watch keeps the last reading for up to two hours.
Tap **UTC offsets** to set signed offsets such as `+05:30` for the main
clock or `-05:00` for NYC. A blank field uses the phone time zone for the main
clock or the New York time zone for NYC, including daylight saving.
Press **Up** to apply saved offsets. RIO uses its fixed UTC−03:00 offset.
Each Up press opens a session for at most 10 seconds. Queue messages before
pressing Up. Once you’ve selected the watch, Android can wake the app from a
filtered Bluetooth scan even when it’s closed. Tap **Watch notifications** in the
app to enable alerts for incoming watch check-ins. On Android 10–11, allow
location **all the time** in the app’s Android settings for background
discovery. Reopen the app to resume discovery after a force stop.

## Build

With JDK 17, the Android SDK, and the Arduino CLI on your PATH, run from the
repository root. The first command installs the firmware toolchain once.

```sh
export JAVA_HOME="$HOME/opt/watchy-android/jdk"
export ANDROID_HOME="$HOME/Android/Sdk"
make -C firmware setup
(cd app && ./gradlew assembleDebug lintDebug)
```

The APK is in `app/build/outputs/apk/debug/`. To install on a phone with USB
debugging enabled, run:

```sh
"$ANDROID_HOME/platform-tools/adb" install -r app/build/outputs/apk/debug/coolwatchy-debug.apk
```

Use the firmware build and USB upload instructions in the repository README.
For an application image sized for an existing Minimal SPIFFS OTA slot:

```sh
make -C firmware BUILD_DIR="$PWD/firmware/build/ota"
```

## Publish a signed APK

In GitHub Actions, run **Release signed Android APK** and enter a new Git
tag. The workflow builds from that tag and publishes `coolwatchy-release.apk`.

Configure `OPENWEATHERMAP_APIKEY`, `ANDROID_KEYSTORE_BASE64`,
`ANDROID_STORE_PASSWORD`, and `ANDROID_KEY_PASSWORD` as repository secrets.
The keystore must contain one private key entry. Keep using the same signing
key so Android can install future releases over existing signed installs.
The APK and its bundled firmware contain the supplied OpenWeather API key.

## Bluetooth firmware update from the companion app

The APK includes the Watchy v2.0 Minimal SPIFFS image built from this checkout.
On the watch, select **Update Firmware** and press **Menu** again. In the app,
tap **Firmware update**, then **Find Watchy**, and confirm the installation.
Keep the update screen open until the watch shows **Download completed!** and
reboots. If the link drops, restart update mode and begin the transfer again.

The watch must already have a Minimal SPIFFS partition table and working BLE
OTA firmware. Use USB once to install that layout or update an older build
whose Bluetooth updater drops the connection.

## Bluetooth firmware update from Linux

With Minimal SPIFFS already installed on the watch, select **Update
Firmware** and press **Menu** again to start **Watchy BLE OTA**. Run from the
repository root with `WATCHY_ADDRESS` set to the watch's Bluetooth address:

```sh
firmware/tools/ble-ota.py "$WATCHY_ADDRESS" firmware/build/ota/firmware.ino.bin
```

The uploader uses BlueZ and the system Python bindings for D-Bus and GLib
(`python3-dbus` and `python3-gi` on Debian). It reports the connection stage
and acknowledged bytes. Check the watch for **Download completed!** and a
reboot to confirm the update.

## BLE protocol

The watch advertises service `878c3100-6217-42cb-a03e-e1c491080020`.
After subscribing to notifications on the characteristic beginning with
`878c3101` (same UUID suffix), the phone receives ASCII `hello`.
The phone writes a four-byte big-endian ID followed by the message to
`878c3102` using a write with response. The watch confirms storage with
a four-byte notification containing the same ID. The app then removes
the queue head and disconnects. On a lost acknowledgment it retries the
same ID on the next Up press.

The clock characteristic `878c3103` accepts three big-endian 32-bit values
in seconds: UTC Unix time, the main clock’s signed UTC offset, and the NYC
clock’s signed UTC offset.

The weather characteristic `878c3104` accepts the observation’s UTC Unix
time (32-bit big-endian), OpenWeather condition ID (16-bit big-endian), and
temperature in whole degrees Celsius (signed byte).
