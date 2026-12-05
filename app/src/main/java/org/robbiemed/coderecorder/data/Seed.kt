package org.robbiemed.coderecorder.data

/**
 * Default catalog. These are adult documentation shortcuts for one-tap logging, not dosing guidance.
 * Open item (spec): check every default against AHA 2025 ACLS and the ED's stocked concentrations before clinical use.
 */
object Seed {
    const val EPI = "epi"
    const val AMIO = "amio"
    const val LIDO = "lido"
    const val BICARB = "bicarb"
    val CALCIUM = setOf("cacl", "cagluc")

    const val GROUP_DRUGS = "Drugs"
    const val GROUP_RSI = "RSI"
    const val GROUP_INFUSIONS = "Infusions"
    const val GROUP_FLUIDS = "Fluids and blood"

    // Procedure ids with special handling.
    const val P_ROSC = "out_rosc"
    const val P_REARREST = "out_rearrest"
    const val P_TOD = "out_tod"
    const val P_TRANSFER = "out_transfer"
    const val P_SYNC = "el_sync"
    const val P_PACING = "el_pacing"
    const val P_DSED = "el_dsed"
    const val P_VECTOR = "el_vector"
    const val P_CPR_PAUSE = "cpr_pause"
    /** Procedures that mean compressions are running again. */
    val CPR_RESUMING = setOf("cpr_start", "mcpr_on")
    /** "CPR paused" reasons that become a rhythm/pulse check. */
    val CHECK_REASONS = setOf("Rhythm check", "Pulse check")

    /** Bump when default items are added, so existing installs get them (without touching user edits). */
    const val VERSION = 3

    /** v3: bicarbonate, calcium and magnesium moved from separate quick chips into the electrolytes menu. */
    val ELECTROLYTE_IDS = listOf(BICARB, "cacl", "cagluc", "mag")

    val rhythms = listOf("VF", "pVT", "PEA", "Asystole", "Pulse present", "Unclear")
    const val PULSE_PRESENT = "Pulse present"
    val energies = listOf(120, 150, 200, 300, 360)
    val routes = listOf("IV/IO", "IV", "IO", "IN", "IM", "ETT", "SQ", "PO")
    val units = listOf("mg", "g", "mcg", "mEq", "units", "mL", "L", "unit", "mcg/min", "mcg/kg/min", "units/min", "mL/h")

    fun catalog(): List<CatalogItem> {
        var order = 0
        fun bolus(
            id: String, name: String, first: Double?, later: Double? = null, unit: String, route: String,
            placement: String = Placement.CATALOG, group: String = GROUP_DRUGS, short: String? = null, pad: Boolean = false,
            kind: String = CatalogKind.BOLUS,
        ) = CatalogItem(
            id = id, kind = kind, name = name, shortName = short, group = group, firstDose = if (pad) null else first,
            laterDose = if (pad) null else later, unit = unit, route = route, placement = placement,
            sortOrder = order++, numberPad = pad,
        )

        fun proc(id: String, group: String, name: String, options: String = "", inputs: String = "") = CatalogItem(
            id = id, kind = CatalogKind.PROCEDURE, name = name, group = group, sortOrder = order++,
            options = options, inputs = inputs,
        )

        return listOf(
            bolus(EPI, "Epinephrine", 1.0, unit = "mg", route = "IV/IO", placement = Placement.PRIMARY),
            bolus(AMIO, "Amiodarone", 300.0, 150.0, "mg", "IV/IO", placement = Placement.PRIMARY),
            bolus(BICARB, "Sodium bicarbonate", 50.0, unit = "mEq", route = "IV/IO", placement = Placement.ELECTROLYTES, short = "Bicarb"),
            bolus("cacl", "Calcium chloride", 1.0, unit = "g", route = "IV/IO", placement = Placement.ELECTROLYTES, short = "Ca chloride"),
            bolus("cagluc", "Calcium gluconate", 3.0, unit = "g", route = "IV/IO", placement = Placement.ELECTROLYTES, short = "Ca gluconate"),
            bolus("mag", "Magnesium sulfate", 2.0, unit = "g", route = "IV/IO", placement = Placement.ELECTROLYTES, short = "Magnesium"),
            bolus(LIDO, "Lidocaine", 100.0, 50.0, "mg", "IV/IO", placement = Placement.QUICK),
            bolus("d50", "Dextrose 50%", 25.0, unit = "g", route = "IV/IO", placement = Placement.QUICK, short = "D50"),
            bolus("naloxone", "Naloxone", 2.0, unit = "mg", route = "IV/IO", placement = Placement.QUICK),
            bolus("vaso", "Vasopressin", 40.0, unit = "units", route = "IV/IO"),
            bolus("atropine", "Atropine", 1.0, unit = "mg", route = "IV/IO"),
            bolus("adenosine", "Adenosine", 6.0, 12.0, "mg", "IV"),
            bolus("alteplase", "Alteplase", 50.0, unit = "mg", route = "IV"),
            bolus("tnk", "Tenecteplase", null, unit = "mg", route = "IV", pad = true),
            bolus("insulin", "Insulin regular", 10.0, unit = "units", route = "IV"),
            bolus("epi_push", "Push-dose epinephrine", 10.0, unit = "mcg", route = "IV"),
            bolus("txa", "Tranexamic acid", 1.0, unit = "g", route = "IV"),
            bolus("lipid", "Lipid emulsion 20%", null, unit = "mL", route = "IV", pad = true),
            bolus("hydroxocobalamin", "Hydroxocobalamin", 5.0, unit = "g", route = "IV"),
            bolus("glucagon", "Glucagon", null, unit = "mg", route = "IV", pad = true),
            bolus("etomidate", "Etomidate", null, unit = "mg", route = "IV", group = GROUP_RSI, pad = true),
            bolus("ketamine", "Ketamine", null, unit = "mg", route = "IV", group = GROUP_RSI, pad = true),
            bolus("propofol", "Propofol", null, unit = "mg", route = "IV", group = GROUP_RSI, pad = true),
            bolus("rocuronium", "Rocuronium", null, unit = "mg", route = "IV", group = GROUP_RSI, pad = true),
            bolus("succinylcholine", "Succinylcholine", null, unit = "mg", route = "IV", group = GROUP_RSI, pad = true),
            bolus("fentanyl", "Fentanyl", null, unit = "mcg", route = "IV", group = GROUP_RSI, pad = true),
            bolus("midazolam", "Midazolam", null, unit = "mg", route = "IV", group = GROUP_RSI, pad = true),
            bolus("norepi_inf", "Norepinephrine infusion", null, unit = "mcg/min", route = "IV", group = GROUP_INFUSIONS, pad = true, kind = CatalogKind.INFUSION),
            bolus("epi_inf", "Epinephrine infusion", null, unit = "mcg/min", route = "IV", group = GROUP_INFUSIONS, pad = true, kind = CatalogKind.INFUSION),
            bolus("vaso_inf", "Vasopressin infusion", null, unit = "units/min", route = "IV", group = GROUP_INFUSIONS, pad = true, kind = CatalogKind.INFUSION),
            bolus("dopa_inf", "Dopamine infusion", null, unit = "mcg/kg/min", route = "IV", group = GROUP_INFUSIONS, pad = true, kind = CatalogKind.INFUSION),
            bolus("ns", "Normal saline", 1.0, unit = "L", route = "IV/IO", group = GROUP_FLUIDS, kind = CatalogKind.FLUID),
            bolus("lr", "Lactated Ringer's", 1.0, unit = "L", route = "IV/IO", group = GROUP_FLUIDS, kind = CatalogKind.FLUID),
            bolus("prbc", "Packed red cells", 1.0, unit = "unit", route = "IV/IO", group = GROUP_FLUIDS, kind = CatalogKind.FLUID),
            bolus("ffp", "Plasma", 1.0, unit = "unit", route = "IV/IO", group = GROUP_FLUIDS, kind = CatalogKind.FLUID),
            bolus("plt", "Platelets", 1.0, unit = "unit", route = "IV/IO", group = GROUP_FLUIDS, kind = CatalogKind.FLUID),

            proc("cpr_start", "CPR", "Compressions started"),
            proc("cpr_switch", "CPR", "Compressor switch"),
            proc("mcpr_on", "CPR", "Mechanical CPR on"),
            proc("mcpr_off", "CPR", "Mechanical CPR off"),
            proc(P_CPR_PAUSE, "CPR", "CPR paused", options = "Rhythm check|Pulse check|Shock|Intubation|Line placement|Mechanical CPR|Transport|Other"),
            proc("bvm", "Airway", "BVM"),
            proc("sga", "Airway", "Supraglottic airway"),
            proc("intubation", "Airway", "Intubation", inputs = "Tube size:mm;Attempt:#"),
            proc("etco2_confirm", "Airway", "Tube confirmed by waveform"),
            proc("etco2", "Airway", "EtCO2", inputs = "EtCO2:mmHg"),
            proc("iv", "Access", "IV", options = "L AC|R AC|L forearm|R forearm|L hand|R hand|EJ|Other"),
            proc("io", "Access", "IO", options = "L tibia|R tibia|L humerus|R humerus|Sternal"),
            proc("cvc", "Access", "Central line", options = "R IJ|L IJ|R femoral|L femoral|R subclavian|L subclavian"),
            proc("art", "Access", "Arterial line", options = "R radial|L radial|R femoral|L femoral"),
            proc("pocus", "Diagnostics", "POCUS", options = "Cardiac activity|No cardiac activity|Pericardial effusion|RV dilation|No lung sliding"),
            proc("gas", "Diagnostics", "Blood gas drawn", options = "Arterial|Venous"),
            proc("k", "Diagnostics", "Potassium result", inputs = "K:mEq/L"),
            proc("glucose", "Diagnostics", "Glucose result", inputs = "Glucose:mg/dL"),
            proc("needle", "Procedures", "Needle decompression", options = "Left|Right"),
            proc("finger", "Procedures", "Finger thoracostomy", options = "Left|Right"),
            proc("pericardio", "Procedures", "Pericardiocentesis"),
            proc(P_SYNC, "Electrical", "Synchronized cardioversion", options = "50 J|100 J|120 J|150 J|200 J|300 J|360 J"),
            proc(P_PACING, "Electrical", "Transcutaneous pacing", inputs = "Rate:/min;Current:mA"),
            // AHA 2025 Part 9: vector change and DSED after >=3 shocks for persisting VF/pVT (2b, B-R).
            proc(P_VECTOR, "Electrical", "Vector change (pad position)", options = "Anterior-posterior|Anterior-lateral"),
            proc(P_DSED, "Electrical", "Double sequential defibrillation"),
            proc("md_bedside", "Team", "Physician at bedside"),
            proc("ems_done", "Team", "EMS handoff complete"),
            proc("family", "Team", "Family at bedside"),
            proc("consult", "Team", "Consultant called", options = "Cardiology|ICU|Surgery|Anesthesia|Other"),
            proc(P_ROSC, "Outcome", "ROSC"),
            proc(P_REARREST, "Outcome", "Re-arrest"),
            proc(P_TOD, "Outcome", "Time of death"),
            proc(P_TRANSFER, "Outcome", "Transfer", options = "Cath lab|ICU|OR|CT"),
        )
    }
}
