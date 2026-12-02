package com.example.diegovocabcards.review

import androidx.room.Entity
import androidx.room.PrimaryKey
import io.github.openspacedrepetition.Rating
import io.github.openspacedrepetition.State
import kotlin.math.abs
import kotlin.random.Random

@Entity
internal data class SmartReviewSettings(
    @PrimaryKey val id: Int = 1,
    val dispersion: Boolean = false,
    val fuzz: Boolean = false,
    val adaptiveSpacing: Boolean = false
) {
    companion object {
        val NewInstallation = SmartReviewSettings(dispersion = true, fuzz = true, adaptiveSpacing = true)
    }
}

internal const val REVIEW_DAY = 86_400_000L
private const val MAX_INTERVAL_DAYS = 36_500
private const val MAX_RECALL_DROP = 0.01

// WordLoop applies a single, conservative whole-day window around the FSRS interval.
internal fun reviewWindow(days: Int, previousDays: Int = 0): IntRange {
    if (days < 3) return days..days
    val margin = (days / 20).coerceIn(1, 14)
    val min = if (days > previousDays) previousDays + 1 else 1
    return (days - margin).coerceAtLeast(min)..(days + margin).coerceAtMost(MAX_INTERVAL_DAYS)
}

private fun separationTarget(days: Long): Int = when {
    days < 1 -> 0
    days <= 3 -> 1
    days <= 7 -> 2
    days <= 14 -> 3
    days <= 30 -> 5
    days <= 60 -> 10
    else -> 14
}

internal fun scheduleRating(
    previous: Memory?, inverse: Memory?, rating: Rating, revealedAt: Long, ratedAt: Long,
    review: ReviewSettings, smart: SmartReviewSettings, seed: Int
): Memory {
    val calculated = Fsrs.rate(previous, rating, revealedAt, review)
    val interval = calculated.dueAt - revealedAt
    val nominal = calculated.copy(reviewedAt = ratedAt, dueAt = ratedAt + interval)
    if ((!smart.fuzz && !smart.dispersion) || rating == Rating.AGAIN || calculated.phase != State.REVIEW ||
        (previous != null && previous.phase != State.REVIEW) || interval % REVIEW_DAY != 0L ||
        interval !in REVIEW_DAY..(MAX_INTERVAL_DAYS * REVIEW_DAY)
    ) return nominal

    val days = (interval / REVIEW_DAY).toInt()
    val previousDays = previous?.let { ((it.dueAt - it.reviewedAt) / REVIEW_DAY).coerceIn(0, MAX_INTERVAL_DAYS.toLong()).toInt() } ?: 0
    val range = reviewWindow(days, previousDays)
    if (range.first == range.last) return nominal
    val sibling = inverse?.takeIf { smart.dispersion && it.phase == State.REVIEW && it.dueAt > ratedAt }
    val siblingDays = sibling?.let { (it.dueAt - it.reviewedAt) / REVIEW_DAY } ?: 0
    val target = separationTarget(minOf(days.toLong(), siblingDays)) * REVIEW_DAY
    fun separation(candidate: Int): Long = if (sibling == null) 0 else
        minOf(target, abs(ratedAt + candidate * REVIEW_DAY - sibling.dueAt))

    val recallFloor = Fsrs.estimatedRecall(nominal, days) - MAX_RECALL_DROP
    val admissible = range.filter { it <= days || Fsrs.estimatedRecall(nominal, it) >= recallFloor }
    val best = admissible.maxOf(::separation)
    val candidates = admissible.filter { separation(it) == best }
    val selected = if (smart.fuzz) candidates.random(Random(seed))
        else candidates.minWith(compareBy({ abs(it - days) }, { it }))
    return nominal.copy(dueAt = ratedAt + selected * REVIEW_DAY)
}

internal fun reviewSeed(id: String, direction: Direction, turn: Int, rating: Rating): Int =
    31 * (31 * (31 * id.hashCode() + direction.ordinal) + turn) + rating.ordinal

internal fun Direction.inverse(): Direction = if (this == Direction.EN_ES) Direction.ES_EN else Direction.EN_ES
