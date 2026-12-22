<p align="center">
  <img src="app/src/main/res/drawable-nodpi/gnss_controller_logo_small.png" alt="GNSS Controller logo" width="128">
</p>

# GNSS Controller v1.0

**GNSS Controller** is an open-source Android app that selects which GNSS constellations and individual satellites a smartphone may use. It edits Android's hidden `gnss_satellite_blocklist` setting, checks every change by reading the setting back, and records it in a change history.

It was written for **GNSS research with smartphone raw measurements**, where you need to control which satellites the receiver tracks, for example to compare constellation subsets or to leave more tracking capacity for dual-frequency satellites.

Author: Omer Faruk Atiz, Department of Geomatics Engineering, Necmettin Erbakan University, Konya, Türkiye  
Contact: oatiz@erbakan.edu.tr, or open an [issue](https://github.com/ofatiz/GNSSController/issues) on this repository

<p align="center">
  <img src="docs/home_screen.jpg" alt="Home screen of GNSS Controller: constellation switches and Force dual-frequency" width="300">
  &nbsp;&nbsp;
  <img src="docs/advanced_screen.jpg" alt="Advanced page of GNSS Controller: satellite grid, satellite file and device status" width="300">
</p>
<p align="center"><em>Home screen (left) and Advanced page (right)</em></p>

## What is controlled

| Function | Screen | What it does |
|---|---|---|
| **Constellations** | Home | Turns GLONASS, Galileo, BeiDou, QZSS and NavIC on or off as a whole |
| **Force dual-frequency** | Home | Blocks a predefined set of satellites, chosen from an IGS satellite history file |
| **Satellites** | Advanced | Blocks or unblocks individual satellites |
| **Reset all** | Home | Clears the blocklist, so every constellation and satellite is enabled again |

- **GPS** is always on as a constellation, but individual GPS satellites can be blocked.
- **SBAS** is not listed and always stays on.
- **Independent blocks:** switching constellations keeps the blocks on individual satellites. Undoing Force dual-frequency removes only the blocks it added.

### Force dual-frequency

| System | Blocked | Kept |
|---|---|---|
| GPS | Block IIR-A, IIR-B and IIR-M | All other blocks |
| Galileo | None | All |
| BeiDou | BeiDou-2 (all types) and BeiDou-3 GEO | BeiDou-3 MEO and IGSO, including the experimental C56–C58 |
| GLONASS, QZSS, NavIC | Whole constellation | None |

The GPS and BeiDou satellites are found from the PRN assignments that are active on the current date, so the result changes over time. For example, BeiDou PRNs were reassigned around 10–21 April 2026: BeiDou-3 GEO moved from C59–C62 to C01–C04, and BeiDou-3 IGSO from C38–C40 to C06–C08.

With the bundled file, on 8 December 2026 the blocked satellites are:

```
GPS      G02 G05 G07 G12 G15 G16 G17 G19 G22 G29 G31
BeiDou   C01 C02 C03 C04 C09 C10
```

The ⓘ button on the card lists the satellites blocked today.

### Blocklist format

The setting is a comma-separated list of `constellation,satellite` pairs. Satellite `0` means the whole constellation. For example, `3,0,1,5` blocks all of GLONASS and GPS satellite 5.

| Number | Constellation | Satellite numbers accepted |
|---|---|---|
| 1 | GPS | 1–32 |
| 2 | SBAS | Not editable in the app |
| 3 | GLONASS | 1–25, 93–106 |
| 4 | QZSS | 183–212 (add 192 to the RINEX number: J01 is 193, J02 is 194) |
| 5 | BeiDou | 1–63 |
| 6 | Galileo | 1–36 |
| 7 | NavIC | 1–14 |

Numbers follow Android's `GnssStatus.getSvid()`.

## Outputs

The app keeps its files in `Android/media/com.gnsscontroller/files/GNSS_Controller` on the phone's shared storage, where you can copy them over USB.

| File | Content |
|---|---|
| `gnss-blocklist-changes.csv` | One row per verified blocklist change |
| `formatted_igs20_<GPS week>.batx` | Satellite history files, bundled, downloaded or imported |
| `igs20_<GPS week>.atx.gz` | IGS ANTEX files fetched with **Download IGS** |

### Change history

Each row of `gnss-blocklist-changes.csv` has these columns:

| Column | Content |
|---|---|
| `timestamp_utc` | Time of the change (UTC) |
| `source` | What made the change: `constellation_selection`, `manual_satellite`, `force_dual_frequency_on`, `force_dual_frequency_off` or `reset` |
| `previous_blocklist`, `new_blocklist` | The complete blocklist before and after |
| `added_entries`, `removed_entries` | The entries that were blocked and unblocked |

For example, blocking GPS satellite 5 while GLONASS is off gives:

```
timestamp_utc,source,previous_blocklist,new_blocklist,added_entries,removed_entries
"2026-12-08T09:30:00.123Z","manual_satellite","3,0","3,0,1,5","1,5",""
```

Keep this file with your recordings: it shows which satellites were blocked at any moment.

## Getting started

### Requirements

* A phone with Android 12 or later
* A USB cable and a computer with [adb](https://developer.android.com/tools/releases/platform-tools) (Android SDK Platform-Tools)

### Installation

1. **Enable USB debugging.** On the phone, tap *Settings › About phone › Build number* seven times (on Samsung: *About phone › Software information › Build number*), then turn on *Settings › Developer options › USB debugging*.
2. **Connect the phone** to the computer, accept the *Allow USB debugging?* prompt, and check that it is listed as `device`:

   ```bash
   adb devices
   ```

3. **Install the app.** Download `gnsscontroller-v1.apk` from [Releases](https://github.com/ofatiz/GNSSController/releases) and run:

   ```bash
   adb install -t gnsscontroller-v1.apk
   ```

   `-t` is required because the app is [test-only](#why-the-app-is-test-only). Tapping the APK on the phone will not install it.

4. **Grant the permission** to change the blocklist:

   ```bash
   adb shell pm grant com.gnsscontroller android.permission.WRITE_SECURE_SETTINGS
   ```

5. **Turn on full tracking** for raw measurements: *Developer options › Force full GNSS measurements*.

Open the app. The **Device status** card on the Advanced page should show **All OK**.

### Updating

```bash
adb install -r -t gnsscontroller-v1.apk
```

This keeps the permission and the app's data.

### Uninstallation

1. Tap **Reset all** in the app first. The blocklist is a system setting, so it stays on the phone after the app is removed.
2. Copy `gnss-blocklist-changes.csv` to your computer if you still need it.
3. Remove the app:

   ```bash
   adb uninstall com.gnsscontroller
   ```

If you install the app again later, grant the permission again (step 4 of the installation).

### Usage

The app has two pages, **Home** and **Advanced**. Swipe left or right to move between them. The ⓘ buttons explain each card.

1. **Select constellations.** On the home screen, set the switches and tap **Apply**.
2. **Force dual-frequency.** Tap **Apply dual-frequency**, check the listed satellites and confirm. **Undo dual-frequency** removes these blocks again.
3. **Block individual satellites.** On the Advanced page, choose a constellation in the **Satellites** card and tap satellites to mark them. Nothing is written until you tap **Apply** and confirm; the app first shows the current and the proposed blocklist. A constellation that is turned off on the home screen has to be turned on before its satellites can be edited.
4. **Update the satellite file.** In the **Satellite file** card:
   - **Download IGS** fetches the latest [`igs20.atx.gz`](https://files.igs.org/pub/station/general/igs20.atx.gz) (about 8 MB) and converts it to a `.batx` file.
   - **Select .batx** imports a file you made yourself. Its name must begin with `formatted_`.
   - If Force dual-frequency is active, undo it and apply it again to use the new file.
5. **Review the changes.** In the **Change history** card, **View** lists recent changes and **Share .csv** sends the file. The trash button deletes the history permanently.
6. **Reset all** on the home screen enables everything again.

### Building from source

You need JDK 17 or later and the Android SDK. From the project folder:

```bash
./gradlew :app:assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`; the release file `gnsscontroller-v1.apk` is this file renamed. On Windows, use `gradlew.bat` instead of `./gradlew`. On macOS or Linux, run `chmod +x gradlew` first if you get a "permission denied" error.

If the build reports "SDK location not found", open the project once in Android Studio, or create a file named `local.properties` in the project folder with the path to your Android SDK, for example on Windows:

```properties
sdk.dir=C\:\\Users\\<name>\\AppData\\Local\\Android\\Sdk
```

## Why the app is test-only

- **Reading the blocklist:** Android lets apps read a hidden setting only if it is marked `@Readable`, and `gnss_satellite_blocklist` is not. The check, `enforceSettingReadable()` in [`SettingsProvider`](https://github.com/aosp-mirror/platform_frameworks_base/blob/main/packages/SettingsProvider/src/com/android/providers/settings/SettingsProvider.java), is skipped for test-only apps. Without `android:testOnly="true"`, reading the setting fails with `SecurityException: ... is not readable` (verified on a Samsung Galaxy S24 with Android 17).
- **Writing the blocklist** needs the `WRITE_SECURE_SETTINGS` permission, which is granted through adb.

For these reasons the app is installed with adb and cannot be published on Google Play.

## Notes

* **What is verified:** the app confirms that Android stored the new blocklist, not that the GNSS chipset follows it. Some firmware may ignore some entries, so check the effect in your raw measurement logs.
* **Full tracking** in the Device status card is the value of the Android setting, not a hardware measurement.
* **Blocking GPS satellites** can weaken or stop positioning, including emergency location. **Reset all** restores them.
* **Change history** contains only changes made by this app. Changes made with adb or other tools are not recorded.
* **Android 9–11** are not supported. They use an older setting, `gnss_satellite_blacklist`, which this app does not write.
* **Network access** is used only by **Download IGS**, which contacts `files.igs.org`.

## Citation

If you use GNSS Controller in your work, please cite:

> Atiz, O. F. (2026). GNSS Controller (Version 1.0) [Software]. https://github.com/ofatiz/GNSSController

## License

MIT, see [LICENSE](LICENSE).
