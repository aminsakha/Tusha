<p align="center">
  <img src="docs/tusha-logo.png" alt="Tusha app logo" width="112">
</p>

<h1 align="center">Tusha · توشا</h1>
<p align="center"><strong>پول امروز، توشه فردا</strong></p>

Tusha is an open-source Android finance app with a Persian, right-to-left interface. It helps you review bank SMS transactions, track spending, and plan your budget around a Jalali financial cycle.

## Features

<table>
  <tr>
    <td width="50%" valign="top">
      <strong>Bank SMS review</strong><br>
      Confirm and categorize transactions detected in bank SMS before they count in reports.
    </td>
    <td width="50%" valign="top">
      <strong>Spending reports</strong><br>
      Track income and expenses, see trends, and explore totals by category.
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <strong>Jalali monthly planning</strong><br>
      Plan commitments, savings, and daily spending from the 10th of each Jalali month. Drafts and previous plans stay on your device.
    </td>
    <td width="50%" valign="top">
      <strong>Backups and exports</strong><br>
      Create encrypted backups or export confirmed transactions as CSV.
    </td>
  </tr>
</table>

## Build and run

Use Android Studio, Android SDK 37, and the checked-in Gradle wrapper. The Gradle daemon uses the Java 25 toolchain declared in the repository. The app supports Android 8.0 and later.

```sh
./gradlew :app:assembleDebug :app:testDebugUnitTest
./gradlew :app:connectedDebugAndroidTest
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. This repo includes no signing keys. To import SMS, install using an installer that can grant Android’s restricted SMS permissions. Configure your bank accounts in Settings before importing. You can also enter transactions manually.

## Privacy and security

The ledger and original SMS are stored in the app’s private Room database. Exported backups are encrypted with a passphrase. CSV exports are plain text. Room schema files in `app/schemas` describe table structure and are used by upgrade tests.

Monthly Planning can request gold and USD quotes over HTTPS from Wallex and TGJU. Quote requests send no ledger data, account numbers, or planned amounts. Public builds need no API keys. Planning works offline when quotes are unavailable.

See [SECURITY.md](SECURITY.md) for private vulnerability reporting.

## Contributing

Open an issue for reproducible bugs or feature requests. Use synthetic values in reports, screenshots, and tests. Run the unit tests before opening a pull request. For database changes, include an additive migration, its exported Room schema, and an upgrade test.

## License

Tusha’s original code is available under the [MIT License](LICENSE). Vazirmatn uses the [SIL Open Font License](docs/Vazirmatn-OFL.txt). Google Material Symbols use [Apache 2.0](app/src/main/assets/licenses/material-symbols.txt). Tusha is independent of the banks and quote providers it supports.
