# HnessLink (Android, Honda CB350 H'ness)

A personal Android app that talks to the H'ness's Bluetooth unit the way Honda RoadSync does, turns
the handlebar buttons into media controls, and shows big, glanceable "faces" on the phone
(navigation from Google Maps, music, bike status). Port of the iOS ScooterLink in `../App`.

## Status: read this first

- ✅ Builds (`./gradlew assembleDebug`) and passes 32 JVM unit tests: the crypto, assignment bytes,
  button decoding, gesture engine, navigation-text parser, survey report and display probes.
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

## Survey: collect everything about the bike

Diagnostics → **Survey** is a guided data-collection run that ends in one text report you can send
back, so the bike's display and protocol can be worked out from real data:

1. **Connect** with the existing pairing method (delete RoadSync's pairing on the dash, Forget the
   bike in Android, then Scan/Connect). On connect the app reads **every readable characteristic**
   once (device info, the six vehicle-information values, battery, etc.) and records the
   security and button-setup results.
2. **Capture the four buttons**: tap Capture, press that button 3 times, tap Apply. The most common
   byte is assigned, and every byte seen is recorded.
3. **Mark events** (ignition, call, SMS, navigation, music, your own notes). Marks land in the
   timeline next to the bytes the bike sends, so cause and effect can be matched.
4. **Display probes (optional, advanced):** two tiny, confirmed-one-at-a-time commands, "request
   phone screen" and a header-only "HI" screen using only the built-in black/white. The bike's
   receipt (accepted, or refused with an error position) plus what you see tells us whether this
   display accepts text screens. The worst case seen on the PCX was a re-pair.
5. **Export report**: one `.txt` with the GATT table, vehicle info next to the PCX reference
   values, security result, button bytes, probe answers and the timeline. The bike's address is
   left out.

What the survey can and cannot tell you: it records what the bike says to *this app*. It cannot see
what RoadSync writes to the bike (call, message and navigation commands) and it cannot measure the
display directly; for RoadSync's own traffic use the HCI snoop log steps in the Survey tab. The
display's capability comes from the vehicle-info value, the probe receipts and your photos.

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

## Download

A prebuilt debug APK is in [`releases/HnessLink-0.1-debug.apk`](releases/HnessLink-0.1-debug.apk)
(Android 13+, built from source commit `b323050`, debug-signed). SHA-256:

```
296c328b188df0c9c11f4c4de7d2f122a6495739aa5af9c30fe5871b7c3c5218
```

Open the file on your phone and allow installs from that source, or `adb install -r` it. Treat it as
a test build: it has not been run against a bike yet.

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
  Probes.kt       the two gated display probes
  SurveyReport.kt report builder (plain text)
  Export.kt       writes the report and opens the share sheet
  Ui.kt           Compose: ride screen, faces, diagnostics, survey
app/src/test/…    JVM unit tests
```

## Safety

Do not use the phone while riding; set a route and faces before you go. Never write to the bike's
firmware-update service. If the bike ever stops behaving, delete the pairing on the dash, Forget it
in Android Bluetooth settings, and pair again. This project is not affiliated with Honda; it
contains no Honda code. Derived from the MIT-licensed ScooterLink: keep the licence notice.
