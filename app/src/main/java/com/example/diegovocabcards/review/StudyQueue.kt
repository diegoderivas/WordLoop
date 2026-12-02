package com.example.diegovocabcards.review

import com.example.diegovocabcards.data.Card
import com.example.diegovocabcards.data.Schedule
import io.github.openspacedrepetition.State
import java.util.Locale
import kotlin.random.Random

internal data class Question(
    val card: Card, val turn: Int, val direction: Direction, val learning: Boolean = false,
    val dueAt: Long = 0, val reviewedAt: Long = 0, val overdueRatio: Double = 0.0
) {
    val word: String = studyWord(card.english)
    val key: String get() = "${direction.name}:$turn:${card.id}"
}
internal data class StudyQueue(
    val ready: List<Question>,
    val newCount: Int,
    val dueCount: Int,
    val nextDue: Long?,
    val recent: List<String> = emptyList(),
    val adaptive: Boolean = false,
    val rollover: Long? = null
) {
    val canStart get() = ready.any { it.word !in recent.take(STUDY_WORD_GAP) }
    fun quickBatch(seed: Int = 0): List<String> =
        planStudyQuestions(ready, recent, limit = 10, adaptive, StudyMix(seed)).map(Question::key)
}

internal const val STUDY_WORD_GAP = 5
private const val STUDY_HISTORY_LIMIT = 20
private const val RUN_WINDOW = 4
private val whitespace = Regex("\\s+")

internal data class StudyMix(val seed: Int = 0, val directions: List<Direction> = emptyList(), val draws: Int = 0) {
    fun after(direction: Direction) = copy(directions = (listOf(direction) + directions).take(RUN_WINDOW), draws = draws + 1)
}

internal fun studyWord(english: String): String =
    english.trim().replace(whitespace, " ").lowercase(Locale.ROOT)

internal fun studyHistory(words: List<String>): List<String> =
    words.asSequence().map(::studyWord).filter(String::isNotBlank).distinct().take(STUDY_HISTORY_LIMIT).toList()

internal fun recordStudyRating(word: String, recent: List<String>, adaptive: Boolean = false): List<String> =
    (listOf(word) + recent.filterNot { it == word }).take(if (adaptive) STUDY_HISTORY_LIMIT else STUDY_WORD_GAP)

internal fun nextStudyQuestion(
    ready: List<Question>, recent: List<String>, adaptive: Boolean = false, mix: StudyMix = StudyMix()
): Question? {
    val distance = recent.withIndex().associate { it.value to it.index }
    val eligible = ready.filter { (distance[it.word] ?: STUDY_HISTORY_LIMIT) >= STUDY_WORD_GAP }
    if (eligible.isEmpty()) return null

    // A fresh draw for each committed rating. Recomposition and planning reproduce the same draw.
    val random = Random(mix.seed.toLong() shl 32 xor mix.draws.toLong() xor recent.hashCode().toLong())
    val pendingEnglish = ready.count { it.direction == Direction.EN_ES }
    val surplus = 2 * pendingEnglish - ready.size
    val counts = eligible.groupingBy { it.direction }.eachCount()
    val last = mix.directions.firstOrNull()
    val run = mix.directions.takeWhile { it == last }.size
    val spacingTarget = eligible.size.coerceIn(STUDY_WORD_GAP + 1, STUDY_HISTORY_LIMIT)
    val weights = DoubleArray(eligible.size)
    var total = 0.0
    for ((index, question) in eligible.withIndex()) {
        val age = distance[question.word] ?: STUDY_HISTORY_LIMIT
        val fraction = ((age - STUDY_WORD_GAP).toDouble() / (spacingTarget - STUDY_WORD_GAP)).coerceIn(0.0, 1.0)
        val spacing = if (adaptive) 0.15 + 0.85 * fraction else 1.0
        // Scale the group penalty to the available odds, including imbalanced pools.
        val same = counts.getValue(question.direction)
        val other = eligible.size - same
        val extra = if (question.direction == Direction.EN_ES) surplus else -surplus
        // Consume a surplus early, while there are still opposite-direction turns for breaks.
        val supply = 1.0 + extra.coerceIn(0, 6) * 0.45
        val directionWeight = if (!adaptive || other == 0) 1.0
        else if (question.direction != last) supply
        else when (run) {
            1 -> supply * 0.9
            2 -> supply * 0.55
            3 -> minOf(supply, 0.012 * other / same)
            else -> minOf(supply, 0.001 * other / same)
        }
        val urgency = 1.0 + question.overdueRatio.coerceIn(0.0, 2.0)
        val state = if (question.learning) 1.5 else 1.0
        weights[index] = spacing * directionWeight * urgency * state
        total += weights[index]
    }
    var target = random.nextDouble() * total
    for (index in weights.indices) {
        target -= weights[index]
        if (target < 0) return eligible[index]
    }
    return eligible.last()
}

internal fun planStudyQuestions(
    ready: List<Question>, recent: List<String>, limit: Int, adaptive: Boolean = false,
    mix: StudyMix = StudyMix()
): List<Question> {
    val pending = ready.toMutableList()
    var rated = recent
    var context = mix
    return buildList {
        repeat(limit) {
            val next = nextStudyQuestion(pending, rated, adaptive, context) ?: return@buildList
            add(next)
            pending.remove(next)
            rated = recordStudyRating(next.word, rated, adaptive)
            context = context.after(next.direction)
        }
    }
}

/** Null direction selects both independent FSRS histories. */
internal fun studyQueue(cards: List<Card>, schedules: List<Schedule>, direction: Direction?, now: Long): StudyQueue {
    val byId = cards.associateBy { it.id }
    val included = schedules.filter { it.senseId in byId && (direction == null || it.direction == direction) }
    val seen = included.mapTo(mutableSetOf()) { it.senseId to it.direction }
    val due = included.filter { it.dueAt <= now }.sortedWith(compareBy<Schedule>(
        { it.phase == State.REVIEW }, { it.dueAt }, { it.senseId }, { it.direction.ordinal }
    )).map { Question(byId.getValue(it.senseId), it.turn, it.direction, it.phase != State.REVIEW, it.dueAt, it.reviewedAt,
        (now.toDouble() - it.dueAt) / (it.dueAt - it.reviewedAt).coerceAtLeast(60_000L)) }
    val new = buildList {
        for (card in cards.sortedBy { it.id }) for (side in Direction.entries) {
            if ((direction == null || side == direction) && (card.id to side) !in seen) {
                add(Question(card, 0, side))
            }
        }
    }
    return StudyQueue(due + new, new.size, due.size, included.filter { it.dueAt > now }.minOfOrNull { it.dueAt })
}
