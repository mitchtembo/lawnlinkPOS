# Lawnlink Butchery POS — Android project

Version 1.1, cash-only, USD, single-device, offline. The native Android activity hosts a bundled local HTML/JavaScript interface. No network permission is required.

## Build an installable APK
1. Install Android Studio (https://developer.android.com/studio) with the Android SDK Platform 35 and JDK 17 (bundled Android Studio JDK is suitable).
2. Extract this ZIP and use File > Open to open the folder containing `settings.gradle`. Allow Gradle sync to download the Android Gradle Plugin 8.7.3 and its dependencies. A local Gradle wrapper is not included; use a compatible Gradle 8.9 installation or let Android Studio configure Gradle. If needed, run `gradle wrapper --gradle-version 8.9` in the project directory.
3. Select Build > Generate App Bundles or APKs > Generate APKs (wording may vary). The debug APK is normally at `app/build/outputs/apk/debug/app-debug.apk`. Copy it to your Android device and allow installation from your chosen file manager. For a long-term deployment, use Build > Generate Signed App Bundle or APK and retain your signing key securely for upgrades.
4. Launch Lawnlink POS. In Products, update selling prices and stock. Then mark prices reviewed on the Sell page.

## Browser demonstration
Open `app/src/main/assets/index.html` in desktop Chrome to test the workflow. This file is self-contained; do not treat file-URL browser storage as reliable production storage. The installed Android app uses its own private WebView storage. Browser and app data do not sync.

## Import format
Use comma-delimited UTF-8 CSV with headers: SKU, Product Name, Category, Unit, Selling Price, Cost Price, Stock Quantity, Barcode. The included `sample-products.csv` is a starting point. Unit must be `kg` or `each`. Prices use a decimal point. Stock is optional; a blank stock value disables stock tracking for that item. Import updates matching SKUs and adds new ones; existing rows not listed remain unchanged. Review prices after importing. For a tracked item, importing blank stock clears stock tracking. Sales history stays unchanged when products are edited or deleted.

## Checkout and backups
Choose product and enter weight in kg (up to 3 decimal places) or whole item quantity. Cash received must cover total. Line amounts round to the nearest cent. Each completed sale saves a numbered receipt and deducts any tracked stock. Print receipts, save them as text or share them via Android's share menu. For new receipts, company details are saved with the sale, so changing store settings will not change the original receipt on reprint. Receipts created in v1.0 lack a company snapshot and use current settings when reprinted. Sales export is a CSV of receipt line items for the selected local date. Settings > Save full backup exports products and all receipts to JSON; save daily to a separate location. Restore replaces all current saved data. Removing the app or clearing its data erases local records. No cloud sync or multiple tills.

## Receipt printing (new in 1.1)
1. Open Settings > Receipt & printer settings. Confirm the prefilled trading name, Chitungwiza location and 0780684337 phone number. Enter exact branch address, registered company name, email, TIN and VAT number if applicable. Choose 58 mm (32 columns) or 80 mm (48 columns). Save.
2. For direct printing, use a Classic Bluetooth ESC/POS printer with Serial Port Profile (SPP); pair it in Android system Bluetooth settings first. BLE-only printers, proprietary protocols and some integrated printers are not supported. Printer line width and font must match the selected layout. No cutter command is sent; tear manually if necessary.
3. Use Preview / test print in Settings, tap Print Bluetooth, grant Nearby Devices permission if prompted, then choose the paired printer. A test print is not recorded as a sale. The printer must be powered on and loaded with paper. The app reports when data is sent, not whether paper physically printed.
4. At checkout, press Print Bluetooth or Other printer / PDF. The latter opens the Android print service (supports installed compatible print services or Save as PDF; uses A4 by default). Browser version uses the browser's print dialog only. Sales > View allows reprints.
5. The updated Android app uses the same package and storage key as v1.0; install an update with the same signing key to retain records. Export a backup first. An APK is not included; the source project must be built and tested in Android Studio.

## Limitations
This is a prototype, not a fiscal device. It does not implement ZIMRA FDMS, VAT breakdowns, refunds, cashier permissions, barcode camera scanning, scale integration or automatic scale integration. Review local compliance requirements before using for live sales. The bundled 69 prices are illustrative. The JavaScript calculation, CSV parsing, stock/receipt data and backup validation logic passed automated Node tests with mock storage in v1.0. In v1.1, receipt layout at both widths, cash change, store settings, old backup compatibility and receipt snapshots passed additional automated Node tests. Native printing has not been compiled or tested on hardware. End-to-end browser and Android testing were blocked by the environment (browser navigation restricted; Android SDK and Gradle unavailable). Test on the target device before use and use an appropriate fiscal solution if required.
