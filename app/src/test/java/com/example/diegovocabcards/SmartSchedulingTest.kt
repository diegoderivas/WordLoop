package com.example.diegovocabcards

import com.example.diegovocabcards.data.Card
import com.example.diegovocabcards.data.Schedule
import com.example.diegovocabcards.review.*
import io.github.openspacedrepetition.Rating
import io.github.openspacedrepetition.State
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class SmartSchedulingTest {
    private val now = 1_800_000_000_000L
    private val off = SmartReviewSettings()
    private val on = SmartReviewSettings.NewInstallation
    private val fsrs = ReviewSettings()
    private val easy = Rating.EASY

    @Test fun sameRatingUsesOneWindowAndPreservesMemory() {
        val nominal = scheduleRating(null, null, easy, now, now, fsrs, off, 0)
        val days = ((nominal.dueAt - now) / REVIEW_DAY).toInt()
        val separated = scheduleRating(null, nominal, easy, now, now, fsrs, off.copy(dispersion = true), 0)
        assertNotEquals(nominal.dueAt, separated.dueAt)
        assertEquals(nominal, separated.copy(dueAt = nominal.dueAt))
        assertTrue(scheduleRating(null, nominal, easy, now, now, fsrs, off, 7) == nominal)
        val variants = (1..100).map { seed ->
            val fuzzed = scheduleRating(null, nominal, easy, now, now, fsrs, off.copy(fuzz = true), seed)
            val combined = scheduleRating(null, nominal, easy, now, now, fsrs, on, seed)
            for (next in listOf(fuzzed, combined)) {
                val actual = ((next.dueAt - now) / REVIEW_DAY).toInt()
                assertTrue(actual in reviewWindow(days))
                assertTrue(Fsrs.estimatedRecall(nominal, days) - Fsrs.estimatedRecall(next, actual) <= 0.01000001)
                assertEquals(nominal, next.copy(dueAt = nominal.dueAt))
            }
            assertNotEquals(nominal.dueAt, combined.dueAt)
            assertEquals(combined, scheduleRating(null, nominal, easy, now, now, fsrs, on, seed))
            fuzzed.dueAt
        }
        assertTrue(variants.distinct().size > 1)
        assertEquals(1..1, reviewWindow(1))
        assertEquals(2..2, reviewWindow(2))
        assertEquals(30..31, reviewWindow(30, 29))
        assertEquals(36_500, reviewWindow(36_500).last)
    }

    @Test fun dispersionSkipsAbsentDistantShortAndOverdueSiblings() {
        val disperse = off.copy(dispersion = true)
        val nominal = Fsrs.rate(null, easy, now, fsrs)
        val siblings = listOf(null, nominal.copy(dueAt = nominal.dueAt + 45 * REVIEW_DAY),
            nominal.copy(dueAt = now), nominal.copy(phase = State.LEARNING),
            nominal.copy(reviewedAt = nominal.dueAt - 45_000))
        for (sibling in siblings) {
            assertEquals(nominal, scheduleRating(null, sibling, easy, now, now, fsrs, disperse, 0))
        }
        val shorter = nominal.copy(dueAt = nominal.dueAt + REVIEW_DAY,
            reviewedAt = nominal.dueAt - REVIEW_DAY)
        assertEquals(nominal, scheduleRating(null, shorter, easy, now, now, fsrs, disperse, 0))
    }

    @Test fun shortStepsAndAgainKeepExactlyTheFsrsResult() {
        val reviewed = Fsrs.rate(null, easy, now - 30 * REVIEW_DAY)
        val learning = Fsrs.rate(null, Rating.GOOD, now - 600_000)
        val relearning = Fsrs.rate(reviewed, Rating.AGAIN, now - 600_000)
        for (previous in listOf(null, learning, relearning, reviewed)) {
            for (rating in listOf(Rating.AGAIN, Rating.GOOD, easy)) {
                if (rating != Rating.AGAIN && (previous == reviewed || previous == null && rating == easy)) continue
                assertEquals(Fsrs.rate(previous, rating, now),
                    scheduleRating(previous, reviewed, rating, now, now, fsrs, on, 12))
            }
        }
    }

    private fun card(i: Int) = Card("$i", "word $i", "traducción $i", "", emptyList())

    @Test fun sharesTheFiveWordFloorAndHonoursUrgencyAtDifferentQueueSizes() {
        for (size in listOf(1, 5, 10, 11, 55)) {
            val cards = (1..size).map(::card)
            val initial = studyQueue(cards, emptyList(), null, now).copy(adaptive = true)
            val plan = planStudyQuestions(initial.ready, emptyList(), initial.ready.size, adaptive = true)
            val recent = mutableListOf<String>()
            for (question in plan) {
                assertFalse(question.word in recent.asReversed().distinct().take(5))
                recent += question.word
            }
            if (size <= 5) assertEquals(size, plan.size)
            else assertTrue(plan.size >= size * 2 - 5)
            assertEquals(minOf(10, plan.size), initial.quickBatch().size)
            val nextSession = initial.copy(recent = studyHistory(recent.asReversed()))
            assertEquals(size >= 6, nextSession.canStart)
            assertTrue(nextSession.copy(recent = emptyList()).canStart)
        }

        val repetition = Question(card(1), 1, Direction.ES_EN, dueAt = now - 5)
        val untouched = Question(card(2), 1, Direction.EN_ES, dueAt = now - 1)
        val recent = (1..10).map { "other $it" } + repetition.word
        assertEquals(repetition, nextStudyQuestion(listOf(repetition), recent, true))
        assertEquals(untouched, nextStudyQuestion(listOf(repetition, untouched), listOf(repetition.word), true))
        val scheduled = listOf(Schedule("1", Direction.EN_ES, 1, now + 60_000, State.LEARNING))
        val eligible = studyQueue(listOf(card(1)), scheduled, Direction.EN_ES, now)
        assertTrue(eligible.ready.isEmpty())
        assertEquals(now + 60_000, eligible.nextDue)
        assertTrue(studyQueue(emptyList(), scheduled, Direction.EN_ES, now + 60_000).ready.isEmpty())
    }

    @Test fun simulatesQuickAndFullSessionsAcrossThirtyStudyDays() {
        fun simulate(size: Int, adaptive: Boolean): List<Double> {
            val cards = (1..size).map(::card)
            val history = mutableMapOf<Pair<String, Direction>, Memory>()
            val turns = mutableMapOf<Pair<String, Direction>, Int>()
            var deferred = 0
            var overdue = 0
            var saved = 0
            val gaps = mutableListOf<Int>()
            val firstDay = now - now % REVIEW_DAY
            repeat(30) { day ->
                val midnight = firstDay + day * REVIEW_DAY
                var today = emptyList<String>()
                repeat(2) { session ->
                    val at = midnight + (9 + session * 8) * 3_600_000
                    fun queue(): StudyQueue {
                        val schedules = history.map { (key, memory) ->
                            Schedule(key.first, key.second, turns.getValue(key), memory.dueAt,
                                memory.phase, memory.reviewedAt)
                        }
                        return studyQueue(cards, schedules, null, at)
                    }
                    overdue += queue().ready.count { it.turn > 0 && it.dueAt < at }
                    val recent = if (adaptive) today else emptyList()
                    val seen = mutableListOf<String>()
                    val limit = if (day % 7 == 0) size * 2 else 10
                    val planned = planStudyQuestions(queue().ready, recent, limit, adaptive)
                    for (question in planned) {
                        val last = seen.lastIndexOf(question.word)
                        if (last >= 0) gaps += seen.subList(last + 1, seen.size).distinct().size
                        seen += question.word
                        val key = question.card.id to question.direction
                        val index = turns.getOrDefault(key, 0)
                        val rating = if ((question.card.id.toInt() + index) % 11 == 0) Rating.AGAIN else easy
                        history[key] = Fsrs.rate(history[key], rating, at)
                        turns[key] = index + 1
                        today = recordStudyRating(question.word, today, adaptive)
                        saved++
                    }
                    val blocked = studyHistory(seen.asReversed() + recent).take(5)
                    deferred += queue().ready.count { it.word in blocked }
                }
            }
            assertTrue(gaps.all { it >= 5 })
            assertEquals(size * 2, history.size)
            return listOf(saved.toDouble(), deferred.toDouble(), overdue.toDouble(), gaps.average())
        }
        for (size in listOf(3, 10, 50)) {
            println("Session study, $size words [rated, deferred, late at entry, mean gap]: " +
                "${simulate(size, false)} / ${simulate(size, true)}")
        }
    }

    @Test fun simulatesRepeatedIdenticalRatingsOnFiftyPairs() {
        fun simulate(config: SmartReviewSettings): List<Double> {
            val pairs = List(50) { arrayOfNulls<Memory>(2) }
            var collisions = 0
            var separation = 0.0
            var deviation = 0.0
            var recall = 0.0
            var late = 0
            for ((index, pair) in pairs.withIndex()) {
                val turns = intArrayOf(0, 0)
                repeat(12) {
                    val side = Direction.entries.filter { turns[it.ordinal] < 6 }
                        .minBy { pair[it.ordinal]?.dueAt ?: now }
                    val i = side.ordinal
                    val previous = pair[i]
                    val due = previous?.dueAt ?: now
                    val at = ((due - now + REVIEW_DAY - 1) / REVIEW_DAY) * REVIEW_DAY + now
                    if (at > due) late++
                    val baseline = Fsrs.rate(previous, easy, at)
                    val next = scheduleRating(previous, pair[1 - i], easy, at, at, fsrs, config,
                        reviewSeed("$index", side, turns[i], easy))
                    assertEquals(baseline, next.copy(dueAt = baseline.dueAt))
                    deviation += abs(next.dueAt - baseline.dueAt).toDouble() / REVIEW_DAY
                    recall += Fsrs.estimatedRecall(next, ((next.dueAt - at) / REVIEW_DAY).toInt())
                    pair[i] = next
                    turns[i]++
                    // Observe both due dates once each balanced review cycle has completed.
                    if (turns[0] == turns[1]) {
                        val gap = abs(pair[0]!!.dueAt - pair[1]!!.dueAt).toDouble() / REVIEW_DAY
                        separation += gap
                        if (gap == 0.0) collisions++
                    }
                }
            }
            return listOf(collisions.toDouble(), separation / 300, deviation / 600, recall / 600, late.toDouble())
        }
        val baseline = simulate(off)
        val smart = simulate(on)
        println("Baseline / smart [coincidences/300, mean gap days, mean drift days, recall, overdue]: $baseline / $smart")
        assertTrue(smart[0] < baseline[0])
        assertTrue(baseline[3] - smart[3] < 0.01)
    }
}
