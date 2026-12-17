# Smart CSF Shunt – Android app (v2)

Native Android app (Java, no extra libraries) that connects directly to the
XIAO nRF52840 Sense over BLE and shows:

1. **Valve & motor encoder** – valve state, encoder count, counts per revolution (CPR),
   revolutions, shaft angle (dial), % open, open cycles, manual Open / Close / Auto / Home
2. **Pressure** – P1, P2, ΔP, height-compensated ICP estimate, live chart with normal band
3. **IMU angle** – pitch, roll, posture, live chart
4. **Flow rate** – µl/min and ml/h, live chart

Extras: BLE link quality (RSSI, packet loss – for the through-skin test), alarms with
vibration, height compensation settings, CSV export to Downloads, demo mode, auto-reconnect.

Android 8.0 or newer, phone must have Bluetooth LE.

## Get the APK – option A: GitHub (no Android Studio needed)
1. Create a new GitHub repository and upload **everything in this folder**
   (including the hidden `.github` folder and `gradlew`).
2. Open the repo's **Actions** tab → "Build APK" runs automatically (about 5 min).
3. Open the finished run → **Artifacts** → download `SmartShunt-apk` (a zip with `app-release.apk`).

## Get the APK – option B: Android Studio
1. File → Open → select this folder, wait for Gradle sync.
2. Build → Build App Bundle(s) / APK(s) → **Build APK(s)**.
3. APK: `app/build/outputs/apk/debug/app-debug.apk`.

## Install on the phone
Copy the APK to the phone → tap it → allow "Install unknown apps" for your file manager.
On first Connect, allow the **Nearby devices** (Bluetooth) permission.

## Firmware
`firmware/SmartShunt_BLE_XIAO_v2.ino` – sends the 20-byte v2 packet the app expects.
Set your pins (`PIN_MOTOR_IN1/2`, `PIN_ENC_A/B`), `CPR` and `OPEN_DEG`, and replace the
`readPressure1/2()` and `readFlowMlMin()` placeholders with the ADS1220 and SLF3S code.

| Byte | Type | Field |
|---|---|---|
| 0 | int16 | P1, mmHg × 100 |
| 2 | int16 | P2, mmHg × 100 |
| 4 | int16 | flow, 0.1 µl/min |
| 6 | int32 | encoder count |
| 10 | uint16 | CPR |
| 12 | int16 | pitch, deg × 10 |
| 14 | int16 | roll, deg × 10 |
| 16 | uint8 | valve 0 closed / 1 open / 2 moving / 3 fault |
| 17 | uint8 | flags: b0 high, b1 low, b2 blockage, b3 sensor err, b4 manual, b5–7 posture |
| 18 | uint16 | sequence number |

Commands: `0x01` open, `0x02` close, `0x03` auto, `0x04` home (zero encoder),
`0x10` + 4 × int16 ranges (mmHg × 10).

In-vitro proof-of-concept – not a medical device.
