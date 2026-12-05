package org.robbiemed.coderecorder.domain

import org.robbiemed.coderecorder.data.Seed

/**
 * Sodium bicarbonate and calcium (chloride or gluconate) precipitate as calcium carbonate when they meet
 * in the same line. The app never blocks a dose; it shows this warning in the electrolytes menu and,
 * when the other drug was logged recently, on the row and in the confirmation bar.
 */
object Precipitates {
    const val WARNING = "Never give bicarbonate and calcium together: they precipitate. Use separate lines, or flush well between them."

    /** "Recently" for the per-dose flag; the static warning is always shown. */
    const val WINDOW_MS = 10 * 60_000L

    fun isBicarb(itemId: String?) = itemId == Seed.BICARB
    fun isCalcium(itemId: String?) = itemId in Seed.CALCIUM

    /**
     * If [itemId] is bicarbonate or calcium and the other was logged within [WINDOW_MS] before [nowOffsetMs],
     * returns the other drug's catalog id and how long ago it was given. [history] is CodeState.drugHistory.
     */
    fun recentConflict(itemId: String?, history: Map<String, Pair<Int, Long>>, nowOffsetMs: Long): Pair<String, Long>? {
        val others = when {
            isBicarb(itemId) -> Seed.CALCIUM
            isCalcium(itemId) -> setOf(Seed.BICARB)
            else -> return null
        }
        return others.mapNotNull { id -> history[id]?.let { id to nowOffsetMs - it.second } }
            .filter { it.second in 0..WINDOW_MS }
            .minByOrNull { it.second }
    }

    /** One-line flag, e.g. "Calcium given 1:20 ago: flush the line first". */
    fun flag(otherName: String, agoMs: Long) = "$otherName given ${Fmt.ago(agoMs)} ago: flush the line first"
}
