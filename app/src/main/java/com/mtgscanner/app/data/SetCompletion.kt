package com.mtgscanner.app.data

import com.mtgscanner.app.data.db.SetCard
import com.mtgscanner.app.data.db.SetProgress
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** One space to fill in a set: a card in any version, or one exact version. */
data class SetSlot(val card: Card, val quantity: Int) {
    val owned get() = quantity > 0
}

/** The set in collector number order. Without [everyVersion], versions of a card share one slot. */
fun setSlots(cards: List<SetCard>, everyVersion: Boolean): List<SetSlot> {
    val sorted = cards.sortedWith(
        compareBy({ it.card.collectorNumber.filter(Char::isDigit).toIntOrNull() ?: Int.MAX_VALUE }, { it.card.collectorNumber })
    )
    if (everyVersion) return sorted.map { SetSlot(it.card, it.quantity) }
    return sorted.groupBy { it.card.name }.values.map { versions ->
        SetSlot((versions.firstOrNull { it.quantity > 0 } ?: versions.first()).card, versions.sumOf { it.quantity })
    }
}

/** Cheapest way to fill the missing slots. Cards without a price are left out. */
fun costToFinish(cards: List<SetCard>, everyVersion: Boolean): Double {
    val slots = if (everyVersion) cards.map { listOf(it) } else cards.groupBy { it.card.name }.values
    return slots.filter { versions -> versions.none { it.quantity > 0 } }
        .sumOf { versions -> versions.mapNotNull { it.card.eurValue }.minOrNull() ?: 0.0 }
}

/** Lists of sets that aren't long out can still grow, so those are fetched again now and then. */
fun SetProgress.needsDownload(now: Long = System.currentTimeMillis()): Boolean {
    val fetched = fetchedAt ?: return true
    if (now - fetched < 3 * DAY_MS) return false
    val release = runCatching { LocalDate.parse(released) }.getOrNull() ?: return false
    return ChronoUnit.DAYS.between(release, LocalDate.ofEpochDay(fetched / DAY_MS)) < 60
}

private const val DAY_MS = 24 * 60 * 60 * 1000L
