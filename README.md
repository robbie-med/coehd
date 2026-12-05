# Code Recorder

Android app for the person recording an adult cardiac arrest in the ED. It runs the code clocks, logs each intervention in one tap, can undo or edit anything, and exports a timeline that pastes into the EMR. The spec is `SPEC.md` (04DEC2026).

Kotlin, Jetpack Compose (Material 3), Room (WAL), kotlinx.serialization. AndroidX and Kotlin libraries only. The app has no INTERNET permission, no Play Services, no analytics and no crash reporting.

## Build

```
./gradlew :app:testDebugUnitTest      # clock engine + export tests (JVM)
./gradlew :app:assembleDebug          # app/build/outputs/apk/debug/app-debug.apk  (id org.robbiemed.coderecorder.debug)
./gradlew :app:assembleRelease        # minified, signed if keystore.properties exists (see Signing)
```

### Signing

Release builds are signed with `~/.android/coehd-release.jks` (alias `coehd`, RSA 4096, 100-year validity). Its passwords are in `keystore.properties` at the project root. Both files are gitignored. Without `keystore.properties` the release build comes out unsigned.

Certificate SHA-256: `9D:8E:6B:9A:C5:9E:18:0B:70:C1:6F:26:3E:92:FA:71:0F:8D:09:5A:27:7A:F4:1A:9D:01:81:FE:31:26:D5:25`

Back up the keystore and `keystore.properties` somewhere safe. If they are lost, installed copies can't be updated, only uninstalled and reinstalled, which deletes their codes.

Toolchain: AGP 9.0.1, Kotlin 2.3.20, Gradle 9.3.1, JDK 17, compileSdk/targetSdk 36, minSdk 29. `versionCode` and `versionName` are fixed in `app/build.gradle.kts`, with no build dates and no VCS info, so builds stay reproducible for F-Droid.

Test emulator (ports claimed in `~/Projects/PORTS.md`):
`emulator -avd Medium_Phone_API_36.1 -read-only -no-window -ports 3974,3975`

## Layout

| Path | What |
| --- | --- |
| `data/Entities.kt` | Session, Event, EventRevision, CatalogItem, AudioFile (spec data model, plus a few fields noted below) |
| `data/Seed.kt` | Default drug catalog and EVENTS list (documentation shortcuts, not dosing guidance) |
| `data/Repository.kt` | Every write: each event is in the database before the UI shows it |
| `domain/CodeEngine.kt` | Derives all clocks, counts and totals from the event log. Nothing is stored separately |
| `domain/Export.kt`, `Format.kt`, `Handoff.kt` | Plain text, CSV and JSON exports, the Prehospital block, and event wording |
| `service/CodeService.kt` | Foreground service (specialUse while a code runs, microphone while recording). Holds a partial wake lock, fires alerts, records Opus/Ogg |
| `service/AlertPlayer.kt` | SoundPool on USAGE_ALARM plus vibration with alarm attributes |
| `ui/` | Start and running screens, sheets, summary/export, full log, past codes, settings, catalog editor |
| `tools/make_sounds.py` | Generates the alert chimes (synthesized here, CC0) |
| `site/` | Landing page at https://coehd.robbiemed.org (static Cloudflare Worker; `cd site && npx wrangler@4 deploy`, Node ≥ 22). The APK link is `releases/latest/download/CodeRecorder.apk`, so every release must attach the APK under that exact name |

## Decisions the spec left open

- **Time base.** Event offsets count from the START CODE tap (`startElapsed`). "Started earlier" sets `backdateMs`, and T+ equals offset + backdate, so backdating never moves logged events. If the phone reboots mid-code (elapsedRealtime resets, detected through `bootCount`), times fall back to wall clock.
- **Handoff before START CODE.** Entering handoff on the start screen creates a PENDING session. START CODE rebases it, so those entries land at negative offsets (T−).
- **First touch.** Buttons record `elapsedRealtime()` at finger-down, not at release, and that is the event time. A gloved finger that slides inside a button still counts as a tap.
- **Extra fields.** Events have `subtype` (DEFIB/DSED/SYNC/PACING, infusion START/RATE/STOP, ROSC/REARREST/TOD/TRANSFER/CYCLE, and the handoff field key). Sessions have `status`, `bootCount`, `zoneId` and `endOffsetMs`. Catalog items have `shortName`, `group`, `favorite`, `options` and `inputs`, which drive the EVENTS detail sheets.
- **Number-pad drugs** log on the tap with no dose and open the big-key number pad. Dismissing the pad keeps the event without a dose.
- **Electrolytes menu.** Bicarbonate, calcium chloride, calcium gluconate and magnesium share one quick-row chip that opens a dropdown (placement `ELECTROLYTES`, editable in Catalog). The dropdown always shows the bicarbonate/calcium precipitation warning. When the other drug was logged in the last 10 minutes, the row is flagged amber, and so is the undo bar after logging (`domain/Precipitates.kt`). This is the one deliberate exception to the spec's "no interval warnings", and it never blocks a dose.
- **CPR pauses.** A rhythm check is a CPR pause, and so is EVENTS → CPR paused. Choosing Rhythm check or Pulse check there turns the event into a check and opens the check sheet. While paused, RHYTHM CHECK becomes **RESUME CPR**, showing the hands-off time. From 10 s it flashes red, and the service beeps (`pause_beep.wav`), then beeps again every 10 s. Tapping RESUME CPR logs "CPR resumed", and after a check the next cycle runs from that moment. If nobody taps it, the cycle still runs from the check, so the 2:00 alert is never lost.
- **Pulse present** on the rhythm sheet logs ROSC at the rhythm-check time.
- **Alerts** use two sounds: higher chimes for the CPR cycle and lower chimes for epinephrine. If a code is restored after process death, thresholds that were already crossed do not replay.
- **Tapping the cycle clock** restarts it and logs "CPR cycle clock restarted", so the restart is recorded in the log.
- **Lock screen.** While a code runs the app may show over the lock screen. It never shows patient identifiers.
- **Backups.** Backup and device transfer are disabled. Code data and audio never leave the phone except through the share sheet or clipboard, and the clipboard copy is flagged sensitive.

## Open items (from the spec)

- Drug defaults have been checked against AHA 2025: see `AHA_2025_REVIEW.md`. Still to do: confirm the alteplase dose and check against the ED's stocked concentrations.
- Confirm hospital policy on recording audio with a personal device.
- Final app name, license (GPL-3.0 if any CPR Beat code is reused), and tablet layout.
- Doze: **tested 04DEC2026 on a Pixel 7a (Android 17, API 37), signed release build.** I started a code and logged epinephrine at T+00:01. Then I locked the screen, unplugged the charger in software (`dumpsys battery unplug`) and forced deep idle (`dumpsys deviceidle force-idle`). It stayed in deep IDLE for the whole 10-minute locked run. All four alerts fired on the alarm stream (sound and vibration), each within 0.25 s of its expected time: cycle 1:45 (+0.23 s), cycle 2:00 (+0.09 s), epi 3:00 (+0.10 s) and epi 5:00 (+0.15 s). The process was never frozen or killed. On wake the code showed over the secure lock screen with the clock correct, and it went back behind the lock screen after END CODE. Ringer was on silent, and the alarm stream still played.
- Still to test on the device: the 60-minute locked run, the gloved-hand test, DND, audio offsets against spoken events, and pasting into Cerner.

## Contact

robbie-med@users.noreply.github.com
