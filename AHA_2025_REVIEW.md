# Drug and electrical defaults vs AHA 2025

Checked 04DEC2026 against the guideline text of **Part 9: Adult Advanced Life Support** (Wigginton et al, *Circulation* 2025;152(suppl 2):S538–S577, doi:10.1161/CIR.0000000000001376), extracted from the published PDF.

Part 10 (Special Circumstances, doi:10.1161/CIR.0000000000001380) and the 2025 algorithm PDFs refused automated download (HTTP 403). Lines marked "secondary" below come from search summaries of those documents or from a poison-centre teaching handout that cites Part 10, not from the AHA text itself.

The defaults are documentation shortcuts, not dosing guidance. Each one is a single editable tap, and the app never blocks or warns on doses or intervals (per spec).

## Cardiac arrest

| Default | AHA 2025 | Verdict |
| --- | --- | --- |
| Epinephrine 1 mg IV/IO, epi clock amber 3:00, red 5:00 | "It is reasonable to administer epinephrine (1 mg) every 3 to 5 min" (2a, B-R). Nonshockable rhythm: give as soon as feasible (2a, B-NR). Shockable rhythm: give after initial defibrillation attempts have failed (2a, B-NR). High-dose epinephrine not recommended (3: No Benefit). | Matches. The thresholds are the guideline's 3 to 5 minute window. |
| Amiodarone 300 mg, then 150 mg | Amiodarone or lidocaine "may be considered" for VF/pVT unresponsive to defibrillation (2b, B-R). Algorithm doses: 300 mg, then 150 mg (secondary). | Matches. |
| Lidocaine 100 mg, then 50 mg | Algorithm doses: 1 to 1.5 mg/kg, then 0.5 to 0.75 mg/kg (secondary). | 100 mg and 50 mg fall inside that range for roughly 67 to 100 kg. For other weights, edit the dose or switch the item to the number pad in Catalog. |
| Vasopressin 40 units (catalog only, not on the quick row) | Vasopressin alone or with epinephrine "offers no advantage as a substitute for epinephrine" (3: No Benefit, B-R). | Kept so it can be logged if given. Not promoted to the quick row. |
| Sodium bicarbonate 50 mEq, calcium chloride 1 g, calcium gluconate 3 g, magnesium 2 g (one quick-row chip, "Bicarb · Ca · Mg ▾", which opens a dropdown) | Routine calcium, routine sodium bicarbonate and routine magnesium are each "not recommended" in cardiac arrest (3: No Benefit, B-R). Magnesium "may be considered" for torsades (2b, C-LD) and is not recommended for polymorphic VT with a normal QT (3: No Benefit). Hyperkalaemia and toxicology are exceptions covered in Part 10. Resolved 04DEC2026 at your request: the separate chips became one dropdown, so they're within reach for hyperkalaemia, torsades and tox without three chips on the screen. The dropdown always shows "Never give bicarbonate and calcium together: they precipitate. Use separate lines, or flush well between them." If the other drug was logged in the last 10 minutes, its row turns amber ("Ca chloride given 0:02 ago: flush the line first"), and logging it anyway shows the same warning above the undo bar. A dose is never blocked. |
| Steroids | Of uncertain benefit (2b, C-LD). | Not in the defaults. |
| Shock 200 J, presets 120/150/200/300/360 J | Use the manufacturer's recommended first-shock energy; if unknown, the maximum may be considered (2b, C-LD). Fixed or escalating per manufacturer (C-LD). If the device escalates, higher energy for later shocks may be considered (B-R). | Matches. 200 J is a reasonable default for most biphasic devices, and the presets cover both fixed and escalating ones. Set the default in Settings to your defibrillator's recommended energy. |
| CPR cycle 2:00, pre-alert at 1:45 | 2-minute CPR intervals between rhythm checks are standard in the algorithm. | Matches. |
| **Added:** vector change and double sequential defibrillation (EVENTS → Electrical, and the shock edit sheet) | For VF/pVT persisting after ≥3 shocks, the usefulness of vector change and of double sequential defibrillation "has not been established" (2b, B-R each). | New in 2025 and used in some EDs, so they can now be logged. A DSED counts as a shock but doesn't change the next default energy. |
| Vascular access (IV, IO, central line in EVENTS) | IV first (1, A). IO if IV fails (2a, A). Central access if both fail (2b, C-LD). | Matches. |
| EtCO2, arterial line, POCUS (EVENTS) | EtCO2 and arterial pressure to monitor CPR and detect ROSC (2b). POCUS for reversible causes "not well established" (2b, C-LD). | Matches. These are documentation items. |
| Head-up CPR | Not recommended outside trials (3: No Benefit). | Not in the app. |

## Peri-arrest and special circumstances

| Default | AHA 2025 | Verdict |
| --- | --- | --- |
| Atropine 1 mg | Reasonable for bradycardia with hemodynamic compromise (2a, B-NR). Algorithm: 1 mg, repeat every 3 to 5 min, maximum 3 mg (secondary). Not for nonshockable arrest. | Matches (bradycardia use). |
| Adenosine 6 mg, then 12 mg | Tachycardia algorithm: 6 mg rapid push, then 12 mg (secondary). | Matches. |
| Synchronized cardioversion presets 50 to 360 J | Atrial fibrillation: start at ≥200 J biphasic, then increase (2a, B-R). Atrial flutter: start at 200 J (2b, C-LD). A Part 9 key point: "Higher first-shock energy settings (≥200 J) are preferable to lower settings for cardioversion of atrial fibrillation and atrial flutter." | Covered by the presets. For AF, choose 200 J or more. |
| Transcutaneous pacing | For bradycardia unresponsive to atropine (2b, C-LD). | Matches. |
| Naloxone 2 mg | Opioid-associated arrest: an antagonist may be given if it doesn't interrupt high-quality CPR (secondary, Part 10). | Matches. |
| Lipid emulsion 20%, number pad (mL) | Local anaesthetic toxicity: 1.5 mL/kg bolus (100 mL if over 70 kg), then an infusion; maximum 10 mL/kg (secondary, Part 10). | Matches. The number pad suits weight-based dosing. |
| Calcium gluconate 3 g, insulin 10 units, D50 25 g | Hyperkalaemic arrest: the treatment recommendation is weak (2b, C-LD) (secondary, Part 10). | Kept as documentation shortcuts. |
| Alteplase 50 mg | Part 10 covers PE-associated arrest. **I could not get the recommendation text or any stated dose.** | Unverified. 50 mg is a common bolus for PE-associated arrest. Confirm it against your ED's protocol. |

Hydroxocobalamin 5 g, glucagon, push-dose epinephrine 10 mcg, TXA 1 g, RSI drugs and infusions have no dose in the AHA ALS text. They are documentation defaults, and the RSI drugs and infusions use the number pad.

Still needed before clinical use: compare against your ED's stocked concentrations (for example, bicarbonate 8.4% 50 mEq/50 mL, calcium chloride 10% 1 g/10 mL).
