# CDR / Tower Dump / IPDR Analyzer (Android, Java + XML)  v1.1

Offline Android app that imports CSV exports of **CDR**, **tower dump** and **IPDR** data and produces
investigative analysis. Pure Java + XML, one dependency (`androidx.appcompat`). The manifest has **no INTERNET
permission**, so case data cannot leave the device. For authorised investigations only.

## What's new in 1.1
* App icon (adaptive icon incl. Android 13 themed icon, plus PNG fallbacks for Android 7.x).
* New 3-step screen: **1 Add data -> 2 Choose analysis -> 3 Results**, light and dark theme.
* Data tiles with file/row counts, per-file remove button, one-tap **demo data**.
* Category selector (CDR / Tower dump / IPDR), analysis description, context-aware filter box.
* Results: copy, share, save as .txt, text-size buttons, auto-scroll to result.
* Loaded files and results survive screen rotation; "Clear all data" with confirmation.
* Logic moved into plain-Java classes (`Runner`, `Importer`, `Session`) and tested on a PC.

## Open and run
1. Android Studio (Koala or newer) -> **File > Open** -> select this folder.
2. Let Gradle sync (AGP 8.5.2 / Gradle 8.7), then **Run** on a device (Android 7.0+, API 24).
3. First try: menu **⋮ > Load sample data** (synthetic data bundled in the app), pick an analysis, **Run analysis**.

## Using the app
1. Tap the **CDR**, **Tower dump** or **IPDR** tile and pick one or more CSV files (add as many as you need).
2. Choose the data type and an analysis. CDR: optional target number (blank = most frequent number).
   IPDR: optional MSISDN / IP / domain filter.
3. **Run analysis**, then **Copy**, **Share** or **Save .txt**.

## Analyses
| Group | Analysis |
|---|---|
| CDR | Summary, top contacts, hourly pattern, IMEI/IMSI handset & SIM changes, tower usage (home/work), impossible travel, night / international / short-code calls, timeline, compare two CDRs (common contacts, shared IMEI) |
| Tower dump | Per-tower summary, numbers on 2+ towers, **common numbers across several dumps**, frequent numbers |
| IPDR | Summary, top destination IPs/domains, session search (MSISDN / IP / domain), public IPs shared by several subscribers (CGNAT) |

## CSV format
Header row is detected automatically (preamble lines are skipped; comma, tab, semicolon or pipe delimiters).
Column names are matched flexibly (case/spaces ignored); see `core/Parsers.java` for the alias lists, e.g.:
* CDR / tower: A Party, B Party, Call Type, Date + Time (or Date Time), Duration, IMEI, IMSI, Cell ID, Latitude, Longitude, Address
* IPDR: MSISDN, Private IP, Public IP, Source Port, Destination IP, Destination Port, Domain/URL, Start Time, End Time, Upload, Download

Excel files (.xlsx) must be saved as **CSV** first. If your provider's headers differ, add the name to the alias arrays.

## Project layout
```
app/src/main/java/com/example/cdranalyzer/
  MainActivity.java   screen: draws Session state, handles taps, file picker, copy/share/save
  Session.java        app state (static, survives rotation, never written to disk)
  Importer.java       CSV stream -> Session (pure Java)
  core/               no Android classes, unit-testable on a PC
    Runner.java       analysis list, descriptions, dispatch, report header
    Parsers.java, TableReader.java      CSV import
    CdrAnalyzer.java, TowerAnalyzer.java, IpdrAnalyzer.java
    Models.java, Util.java
app/src/main/res/     layouts, theme (light + dark), drawables, adaptive icon, mipmap PNGs, menu, strings
app/src/main/assets/samples/   synthetic demo CSVs (also in /samples)
tools/                desktop tests:
    javac -d out app/src/main/java/com/example/cdranalyzer/core/*.java \
        app/src/main/java/com/example/cdranalyzer/Session.java app/src/main/java/com/example/cdranalyzer/Importer.java \
        tools/AllAnalysesTest.java
    java -cp out com.example.cdranalyzer.AllAnalysesTest samples/
```

## Build a signed release APK on GitHub
1. Upload this project to a GitHub repository (the file `.github/workflows/build-apk.yml` must be included).
2. Push to `main`/`master`, or open **Actions > Build Release APK > Run workflow**.
3. When it finishes, download **CdrIpdrAnalyzer-release-apk** from the run's Artifacts, unzip it and install `CdrIpdrAnalyzer-release.apk`.

**Signing key.** Without any setup the workflow creates a throw-away key, so the APK installs fine, but every build gets a
*different* signature and a new build cannot update an older install (uninstall first). For a stable key, create one once:

    keytool -genkeypair -keystore release.jks -storetype PKCS12 -alias myalias -keyalg RSA -keysize 2048 -validity 10000
    base64 -w0 release.jks        # copy this output (on Windows: certutil -encode, or use any base64 tool)

then add four repository secrets (Settings > Secrets and variables > Actions):
`KEYSTORE_BASE64` (the base64 text), `KEYSTORE_PASSWORD`, `KEY_ALIAS` (myalias), `KEY_PASSWORD`.
Keep `release.jks` and its passwords backed up safely and never commit them to the repository.
To ship an update, raise `versionCode` in `app/build.gradle` and build with the same key.

## Limits and cautions
* Results are leads, not proof: always verify against the original records. Tower coordinates are approximate;
  "impossible travel" can also mean two SIMs/handsets, call forwarding or a wrong tower position.
* On CGNAT networks one public IP serves many users: identify a user only by public IP + source port + exact time.
* Whole files are loaded into memory; very large files (millions of rows) may need splitting on low-RAM phones.
* Treat exported reports as case evidence: store them per your department's SOP and data-protection rules.
