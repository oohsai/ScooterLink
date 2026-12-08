# Honda CB350 H'ness: what is known

Findings for the H'ness CB350's Bluetooth unit ("HONDA BTU xxxx"), used by the Android app in
`android/`. Status labels: ✅ read from the bike, 🟡 inferred, ❓ unknown.

Sources so far: (1) a read-only GATT dump taken with nRF Connect (Dec 2026), and (2) an Android
bug report from a phone that has the bike bonded. **No RoadSync traffic has been captured yet**,
so nothing below says what RoadSync writes to the bike or what the buttons send. Bike address and
serial number are deliberately not recorded here.

## Same protocol family as the PCX ✅

The unit exposes the same five custom services as the PCX (see [PROTOCOL.md](PROTOCOL.md)), with the
same characteristic UUIDs and properties:

| Service | Characteristics seen |
|---|---|
| Security `592C1017…` | Status (read), ControlPoint (write), DataSource (read) |
| Data `8536E103…` | Buttons `6C060578…` (notify), ControlPoint `D2E23443…` (notify, write-no-response) |
| Assignment `F0746E98…` | Control `4F5FBE6B…` (notify, write-no-response) |
| Vehicle information `4D87B1EA…` | six read-only characteristics |
| Firmware update `0EA1BD92…` | three characteristics: **never write** |

No Data.DrivingInfo characteristic (same as the PCX). The standard Battery service is present and
reads 100 % (the PCX uses its 10 s notification as a tick).

## Differences from the PCX

| Item | PCX 2025 | H'ness CB350 |
|---|---|---|
| Display capability | `07` ✅ (TFT) | **`01`** ✅ |
| Series code | `AE 05` | **`F5 03`** ✅ |
| Vehicle type / switch type / category / destination | `01` / `00` / `01` / `00` | `01` / `00` / `01` / `00` ✅ |
| Extra custom services | none | **three unknown services** ✅ (below) |
| HID service (0x1812) | not listed | **present** ✅ |

- Display capability `01` is lower than the PCX's `07`. The bit meanings are unknown ❓, but a lower
  value fits the H'ness's semi-digital cluster (analogue speedo, small segment display) 🟡. Honda's
  own pages say turn-by-turn navigation is shown on **TFT** meters; for other meters they disagree
  on whether any navigation is shown.
- Unknown services (no documentation, purpose unknown ❓): `CC036C66-E0C9-42CE-B11F-257C546C5AC2`
  (notify, write, notify), `146A0176-B46F-48E7-AB74-70A7CE1A5341` (notify/write-no-response,
  notify/write, read/write-no-response) and `E95A363A-5A67-437A-88A4-153DBE498BF1`
  (write-no-response).
- The HID service means Android treats the bike as a Bluetooth input device: the bonded-device dump
  lists it with `Battery` and `Hogp` and an enabled HID-host policy ✅. Whether the handlebar
  buttons also arrive as HID key reports is untested ❓. Apps cannot read the HID service
  (`BLUETOOTH_PRIVILEGED`), so the Android app never touches it.

## Device information ✅

Manufacturer "Visteon", model `5801`, hardware `1.00`, firmware/software `10.01`, PnP vendor
Visteon (0x00A7).

## Security behaviour

- With no key on the bike, Security.Status reads `00` ✅. (A pairing reset on the dash clears the key.)
- Reading Security.DataSource before any exchange returned 18 bytes starting `05 00 …` ✅. That is
  not an RSA answer and means nothing yet.
- Android-level bonding is required before protected attributes work: reading the Service Changed
  CCCD and similar failed with `GATT AUTH FAIL (137)` until a "Just Works" pairing prompt was
  accepted, then succeeded ✅. The RSA/AES key exchange from the PCX doc sits on top of that and is
  unverified on this bike ❓.
- The link dropped with `GATT CONN TIMEOUT (8)` about two minutes after connecting, with nothing
  being sent ✅. Cause unknown ❓ (idle timeout, or the bike expecting the validation step).
- Link parameters offered by the bike: 11.25–15 ms interval, latency 0, 2 s supervision timeout.

## RoadSync app facts

From the phone's system log: package `com.honda.ms.dm.sab`, version 26.10.10, running its
**"gen1" runtime** (the older Drivemode "SAB" stack that the PCX protocol was reverse-engineered
from) ✅. The app also contains "gen2" code. It speaks navigation prompts with Android
text-to-speech; nothing was seen being drawn on the bike for navigation (rider report) ✅.

## Still unknown ❓

- Byte values the four handlebar buttons (Up, Down, Next, Previous) send on Data.Buttons.
- Whether the bike needs the PCX assignment registrations (and which) before it forwards buttons.
- What the segment display can show, and which commands drive it, if any.
- Whether RoadSync writes anything for calls, messages or navigation (call/SMS icons are reported
  by Honda's FAQ pages; their wire format is unknown).

To settle these, capture RoadSync's traffic with the Android HCI snoop log while pairing, pressing
each button and taking a call, then take the bug report straight afterwards without toggling
Bluetooth. Or use the app's Diagnostics → Buttons screen, which logs every raw byte.
