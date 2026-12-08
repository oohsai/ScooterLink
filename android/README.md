# HnessLink (Android, Honda CB350 H'ness)

A personal Android app that talks to the H'ness's Bluetooth unit the way Honda RoadSync does, turns
the handlebar buttons into media controls, and shows big, glanceable "faces" on the phone
(navigation from Google Maps, music, bike status). Port of the iOS ScooterLink in `../App`.

## Status: read this first

- ✅ Builds (`./gradlew assembleDebug`) and passes 25 JVM unit tests: the crypto, assignment bytes,
  button decoding, gesture engine and navigation-text parser.
- ❌ **Never run against a real bike.** The H'ness is documented only from a read-only GATT dump
  ([../docs/HNESS.md](../docs/HNESS.md)). The service UUIDs match the PCX, but these are not known:
  the button byte values, whether the key exchange and assignments behave the same, and anything
  about the display.
- The cluster is a semi-digital unit and almost certainly cannot draw custom screens. **Faces are
  drawn on the phone**; the bike's buttons control them.
- The Google Maps parser is a guess at an undocumented notification format. Diagnostics → Nav shows
  the raw fields so it can be fixed from real data.

The app is built to find out, safely: it logs every byte, lets you re-learn each button, and
never writes to the firmware-update service or the Android-owned HID service.

## First run

1. Install the APK (see below) and open it. Allow Bluetooth (and notifications).
2. On the bike's dash, delete RoadSync's phone pairing. In Android Bluetooth settings, Forget the
   `HONDA BTU` entry. (The bike keeps one key; RoadSync and this app cannot share it.)
3. Ignition on. Diagnostics → Devices → **Scan** → **Connect** on `HONDA BTU`. Accept Android's
   pairing prompt.
4. Watch Diagnostics → **Log**. A healthy run reads: services found, vehicle info, key exchange or
   validation, assignments, "Ready". If it stops, **Share** the log.
5. Diagnostics → **Buttons**: press each handlebar button, check the byte it shows, and use **Learn**
   on Up, Down, Next, Previous until each does the right thing.
6. Settings → grant **notification access** (for Maps directions and track info), and set battery
   to **Unrestricted** so Samsung keeps the connection alive.

If a step fails, use the toggles under Settings: *Request phone screen*, *Register colour slots*
and *Explore mode* (listens to the unknown services and logs what they send).

## Using it

| Handlebar | Action |
|---|---|
| Select, Back | play / pause |
| Next, Previous | next / previous track |
| Up, Down | volume up / down (hold to repeat) |
| **Up then Down** within 0.35 s | switch face |

Up/Down wait 0.35 s before acting so a quick pair can mean "switch face". Tapping the screen also
switches face. Faces: **Navigation** (distance, instruction, ETA from Google Maps), **Music**
(track and play state), **Bike** (connection, last button).

Open the app once after the ignition is on; the foreground service then keeps the connection and
reconnects after each stop. Android will not start the app by itself.

## Build and install

Android Studio: open this `android/` folder and run. Command line (JDK 17+, Android SDK 35):

```bash
cd android
echo "sdk.dir=$HOME/Android/Sdk" > local.properties
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Notification access can be greyed out for a sideloaded app: App info → ⋮ → *Allow restricted
settings*, then try again. Requires Android 13+.

## Layout

```
app/src/main/kotlin/dev/hnesslink/
  Sab.kt          UUIDs, button function IDs, assignment registrations
  SabCrypto.kt    RSA-1024 → AES key exchange, validation, CRC-16
  SabClient.kt    BluetoothGatt: bonding, MTU, handshake, assignments, notifications, reconnect
  BleService.kt   foreground service: button bytes → presses → faces / media commands
  Buttons.kt      button map (re-learnable), auto-repeat decoder
  Faces.kt        faces and the Up+Down gesture engine
  NavListener.kt  Google Maps notification + media session reader
  NavParser.kt    instruction / distance / ETA extraction
  MediaActions.kt media keys and volume
  Ui.kt           Compose: ride screen, faces, diagnostics
app/src/test/…    JVM unit tests
```

## Safety

Do not use the phone while riding; set a route and faces before you go. Never write to the bike's
firmware-update service. If the bike ever stops behaving, delete the pairing on the dash, Forget it
in Android Bluetooth settings, and pair again. This project is not affiliated with Honda; it
contains no Honda code. Derived from the MIT-licensed ScooterLink: keep the licence notice.
