# Code Recorder: Spec Sheet

04DEC2026

(Saved from the request that started this project. The README lists the decisions taken where this spec was open.)

## Purpose and scope

Code Recorder is an Android app for the person recording an adult cardiac arrest in the ED. It runs the code clocks, logs every intervention in one tap, undoes anything, and exports a timeline that pastes cleanly into the EMR.

Version 1 includes: code, CPR cycle and epinephrine clocks with running counts; one-tap logging of drugs, shocks, rhythm checks and procedures, with no dose or count limits; undo and edit for every event, including its time; EMS handoff fields; optional audio recording, off by default; export as plain text, CSV and JSON.

Version 1 excludes a metronome, pediatric weight-based mode, voice-command logging, team sync across devices, defibrillator data import, and any patient identifiers.

## Platform and stack

Native Android in Kotlin and Jetpack Compose, AndroidX and Kotlin libraries only, no network access. Android 10 (API 29) minimum, current target SDK; primary test device is a Pixel on GrapheneOS. Room (SQLite WAL) in app-private storage. Foreground service type specialUse from START CODE to END CODE; same service adds type microphone; MediaRecorder writing Opus in Ogg. Alert audio: SoundPool on USAGE_ALARM plus Vibrator. kotlinx.serialization. Share sheet via FileProvider; clipboard for plain text. Permissions: RECORD_AUDIO (asked only when audio is first turned on), POST_NOTIFICATIONS, FOREGROUND_SERVICE, FOREGROUND_SERVICE_SPECIAL_USE, FOREGROUND_SERVICE_MICROPHONE, WAKE_LOCK, VIBRATE. Not included: INTERNET, Play Services, analytics, crash reporting, ads. Gradle with a version catalog, reproducible builds for F-Droid.

## Design rules

The timestamp is captured on the first touch, and details come after.

1. One tap logs each main event: epinephrine, shock, rhythm check, amiodarone.
2. No confirmation dialogs during a code. Detail sheets open after the event is already logged; dismissing a sheet keeps the event with its defaults.
3. Every event can be undone or edited, including its time.
4. No limits: no dose caps, no maximum counts, no "too soon" warnings.
5. Clocks show elapsed time only, never instructions.
6. Main buttons at least 72 dp, usable with nitrile gloves and one hand.
7. Code clock at least 56 sp, dark high-contrast theme by default.
8. Screen stays on and portrait is locked while a code runs.
9. Color is never the only signal: every color state also has a label; alert states also have sound and vibration.

## Main screen

Start screen: full-width START CODE, a Handoff button, small links to Settings and Past codes; recording indicator if automatic audio is on.

Running screen: header (code clock, wall clock, ARREST/ROSC, recording dot and time); clock strip (CPR cycle clock and cycle number, epi clock and dose count, shock count and time since last); primary grid EPI, SHOCK, RHYTHM CHECK / AMIO, DRUGS, EVENTS; quick drug row (default Bicarb, Calcium chloride, Magnesium, Lidocaine, Dextrose 50%, Naloxone); live log (last 3, newest on top, each with Undo); footer ROSC (RE-ARREST after ROSC) and END CODE (1.5 s press).

| Control | Single tap | Press and hold |
| --- | --- | --- |
| EPI | Logs epinephrine 1 mg IV/IO, restarts the epi clock | Logs it and opens the edit sheet |
| SHOCK | Logs a shock at the last energy used (200 J default) | Logs it and opens energy presets 120/150/200/300/360 J |
| RHYTHM CHECK | Stamps the time, restarts the cycle clock, opens the rhythm sheet | Same |
| AMIO | First tap 300 mg, later 150 mg | Logs it and opens the edit sheet |
| DRUGS | Full catalog with search; favorites and recent on top | None |
| EVENTS | Procedures, outcomes and free-text note | None |
| Quick drug chip | Logs at default dose | Logs and opens the edit sheet |
| ROSC | Logs ROSC, pauses cycle and epi alerts | None |
| END CODE | Nothing | Asks for outcome, then opens the summary |

"Started earlier" backdates the code clock in 1-minute steps.

## Clocks

All clocks derive from the event log. Code: MM:SS then H:MM:SS, never restarts. CPR cycle: starts at START CODE, restarts at each rhythm check or a tap on the clock; amber with tone and vibration at 1:45, red with double tone at 2:00. Epinephrine: time since last dose and count; neutral under 3:00, amber with tone at 3:00, red with tone at 5:00. Shock: count and time since last. Other drugs: "Last given X ago". Summary totals: epinephrine doses, shocks, cycles, amiodarone mg, lidocaine mg. Intervals come from SystemClock.elapsedRealtime(); wall time is captured once at START CODE for display and export. Alerts use the alarm stream, never need dismissing, and pause during ROSC; RE-ARREST resumes them and starts a new cycle.

## Drugs

Every drug within three taps, main ones in one. No caps, no count limits, no interval warnings. Every dose, unit and route editable. Weight-based or variable drugs open a number pad. Infusions log start (rate), rate change, stop. Catalog user-editable: add, rename, hide, reorder, set defaults, pin to the quick row. Defaults (adult documentation shortcuts, not dosing guidance): Epinephrine 1 mg; Amiodarone 300 then 150 mg; Sodium bicarbonate 50 mEq; Calcium chloride 1 g; Magnesium sulfate 2 g; Lidocaine 100 then 50 mg; Dextrose 50% 25 g; Naloxone 2 mg (IV/IO/IN); Calcium gluconate 3 g; Vasopressin 40 units; Atropine 1 mg; Adenosine 6 then 12 mg; Alteplase 50 mg bolus; Tenecteplase number pad (mg); Insulin regular 10 units; Push-dose epinephrine 10 mcg; Tranexamic acid 1 g; Lipid emulsion 20% number pad (mL); Hydroxocobalamin 5 g; Glucagon number pad (mg); RSI group (etomidate, ketamine, propofol, rocuronium, succinylcholine, fentanyl mcg, midazolam) number pad; infusions (norepinephrine mcg/min, epinephrine mcg/min, vasopressin units/min, dopamine mcg/kg/min) start rate by number pad; fluids and blood (NS 1 L, LR 1 L, PRBC 1 unit, plasma 1 unit, platelets 1 unit).

Open item: check every default against AHA 2025 ACLS and the ED's stocked concentrations before first clinical use.

## Rhythms, shocks and procedures

Rhythm sheet: VF, pVT, PEA, Asystole, Pulse present (logs ROSC), Unclear; optional POCUS chip (cardiac activity yes/no). Shocks: presets 120–360 J; synchronized cardioversion and transcutaneous pacing (rate, mA) are separate event types. EVENTS groups: CPR (compressions started, compressor switch, mechanical CPR on/off, CPR paused with reason); Airway (BVM, SGA, intubation with tube size and attempt, waveform confirmation, EtCO2 mmHg); Access (IV, IO with site, central line, arterial line); Diagnostics (POCUS finding, blood gas, potassium, glucose); Procedures (needle decompression L/R, finger thoracostomy, pericardiocentesis); Team (physician at bedside, EMS handoff complete, family at bedside, consultant called); Outcome (ROSC, re-arrest, time of death, transfer to cath lab/ICU/OR/CT); Note (free text with time offset).

## Event log and undo

The log is the single source of truth. Each tap writes its row before the UI confirms. Undo snackbar for 8 s plus Undo per live-log row. Full log sorted by event time; any row editable or deletable. Edit dose, unit, route, energy, rhythm, value, note and time (−30 s, −1 min, −2 min or exact time). Late entry via "happened earlier" offsets. Soft deletes: gone from clocks, summary and plain text, kept in JSON. Undoing the last epi rolls the epi clock back; moving a rhythm check recomputes the cycle clock.

Data model: Session (id, startWallTime, startElapsed, backdateMs, endWallTime, outcome, monitorOffsetMs, appVersion); Event (id, sessionId, type DRUG/INFUSION/SHOCK/RHYTHM/PROCEDURE/HANDOFF/NOTE/STATE, catalogItemId, label, dose, unit, route, energyJ, rhythm, value, note, eventOffsetMs, enteredOffsetMs, deleted, revision); EventRevision (eventId, revision, snapshot JSON, changedAt); CatalogItem (id, kind, name, firstDose, laterDose, unit, route, placement, order, hidden, numberPad); AudioFile (id, sessionId, path, startElapsed, durationMs, sizeBytes).

## EMS handoff

Handoff card from the start and running screens; all fields optional, each logged as a HANDOFF event when entered: arrest time (clock time or X min ago), witnessed yes/no and by EMS or bystander, bystander CPR, AED used, EMS initial rhythm, prehospital shocks and epinephrine counts, other meds, airway and access placed, ROSC in the field, note. Total downtime computed from the arrest time. Export puts these in a Prehospital block above the timeline.

## Audio recording

"Record audio automatically" is off on fresh install; when on, recording starts when the app opens. Manual record/stop on start and running screens. Red dot with recording time on every screen. Runs in the foreground service (microphone) with screen locked or app in background. Stops manually or 5 min after END CODE (configurable); never on its own during a code. Opus/Ogg, mono, 24 kbps. Recording start stored as elapsedRealtime so each event carries an audio offset. App-private storage; deleting a session deletes its audio; retention 7 days default. RECORD_AUDIO requested the first time the setting or record button is used.

Open item: confirm hospital policy on recording with a personal device.

## Export

END CODE asks for the outcome, then opens the summary (outcome, start/end, duration, epi doses, shocks, cycles, amiodarone total, initial ED rhythm, Prehospital block, full timeline). Plain text (copy for Cerner, no markdown), CSV (one row per event incl. deleted flag and revision), JSON (full session with revisions and catalog snapshot; backup and re-import), audio files via share sheet. Times as 24-hour wall time plus elapsed from code start; dates as DDMMMYYYY. Per-session monitor clock offset shifts exported times; JSON keeps both.

```text
CODE RECORD 04DEC2026
Start 21:14:05  End 21:52:40  Duration 38:35
Outcome: ROSC, to cath lab
Epinephrine x5  Shocks x3  Amiodarone 450 mg  Cycles 14

Prehospital
Arrest 20:58, witnessed by bystander, bystander CPR yes
EMS rhythm VF, shocks x2, epinephrine x2, IO left tibia, supraglottic airway

Timeline
21:14:05  T+00:00  Code start
21:14:20  T+00:15  Rhythm check: VF
21:14:31  T+00:26  Shock 200 J
21:15:02  T+00:57  Epinephrine 1 mg IV/IO
```

## Settings (defaults)

Record audio automatically off; stop recording 5 min after END CODE; audio retention 7 days; CPR cycle 2:00; cycle pre-alert 15 s; epi thresholds amber 3:00, red 5:00; epi tones on; built-in CC0 chime; volume follows alarm volume (optional force max); vibration on; default shock 200 J; quick row as above; undo window 8 s; monitor offset 0:00 per session; keep screen on; dark high-contrast theme.

## Reliability, privacy, regulatory

Accurate time through a locked screen, a killed process and airplane mode; never store a patient identifier. No INTERNET. Each event persisted before the UI confirms; reopening after process death restores the session with correct clocks. Foreground service keeps alerts firing with the screen locked. Unaffected by clock or time-zone changes, battery saver and DND. No name, MRN, DOB or room fields; sessions labeled by date and start time. Timer and event logger only, no CPR feedback or treatment directives (FDA CPR aid without feedback: Class I, 510(k) exempt). Supplements the official code record.

## Acceptance tests

- [ ] Fresh install: audio setting off, no microphone permission requested.
- [ ] Launch to running code in 1 tap.
- [ ] EPI, SHOCK, RHYTHM CHECK and AMIO each log in 1 tap.
- [ ] Any catalog drug logs in 3 taps or fewer.
- [ ] 25 epinephrine doses log with no cap or warning.
- [ ] Undoing the last epinephrine returns the epi clock to time since the previous dose.
- [ ] Moving an event back 2 minutes re-sorts the log and recomputes the clocks.
- [ ] Force-stop mid-code and reopen restores the same session, clocks within 1 s.
- [ ] Screen locked 10 minutes: cycle and epi alerts still fire; code clock within 1 s of a stopwatch.
- [ ] Alerts audible on silent and in Do Not Disturb.
- [ ] Full test passes in airplane mode.
- [ ] Audio on: recording starts within 1 s of launch, survives 60 min screen-locked, plays after a force-stop.
- [ ] Event audio offsets within 1 s of the spoken event.
- [ ] Plain text pastes into Cerner as clean text with aligned columns.
- [ ] Monitor offset +0:47 shifts every exported time by 47 s.
- [ ] Every primary button registers reliably with nitrile gloves.
- [ ] Three simulated codes end to end, checked against a written record.

## Later versions

Metronome (prompting only); on-device Whisper transcription; pediatric mode; voice-command logging; Wear OS tile; PDF export; compression fraction; shared team-leader view. Prior art: CPR Beat (F-Droid, GPL-3.0), Code Blue: CPR & ACLS Timer, Code Blue Flow (iOS), Code Blue - CPR Timer reviews. Open: final name, license, tablet layout.
