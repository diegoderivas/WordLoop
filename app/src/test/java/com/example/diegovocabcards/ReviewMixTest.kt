package com.example.diegovocabcards

import com.example.diegovocabcards.data.Card
import com.example.diegovocabcards.data.Schedule
import com.example.diegovocabcards.review.*
import org.junit.Assert.*
import org.junit.Test

class ReviewMixTest {
    private fun card(i: Int) = Card("c%02d".format(i), "term $i", "traducción $i", "", emptyList())

    @Test fun comparableQuestionsMixBothDirectionsWithoutRepeatingTheOrder() {
        val ready = studyQueue((1..24).map(::card), emptyList(), null, 0).ready
        val plans = (1..25).map { seed -> planStudyQuestions(ready, emptyList(), 48, true, StudyMix(seed)) }
        assertTrue(plans.map { it.take(10).map(Question::key) }.distinct().size >= 20)
        for (plan in plans) {
            assertTrue(plan.size >= 43)
            var recent = emptyList<String>()
            for (question in plan) {
                assertFalse(question.word in recent.take(5))
                recent = recordStudyRating(question.word, recent, true)
            }
        }
    }

    @Test fun keepsLearningAndOverduePriorityAndHandlesSmallOrSingleDirectionQueues() {
        val cards = (1..8).map(::card)
        val small = studyQueue(cards.take(3), emptyList(), null, 0).copy(adaptive = true)
        assertEquals(3, small.quickBatch(3).size)
        val oneSide = studyQueue(cards, emptyList(), Direction.EN_ES, 0).copy(adaptive = true)
        assertEquals(8, oneSide.quickBatch(7).size)
        val learning = Question(cards[0], 2, Direction.EN_ES, true, 4)
        val older = Question(cards[1], 1, Direction.EN_ES, dueAt = 5)
        val newer = Question(cards[2], 1, Direction.ES_EN, dueAt = 3_600_006)
        val fresh = Question(cards[3], 0, Direction.ES_EN)
        val run = StudyMix(17, List(3) { Direction.EN_ES })
        val pool = listOf(learning, older.copy(overdueRatio = 2.0), newer, fresh)
        val counts = (1..2000).map { nextStudyQuestion(pool, emptyList(), true, StudyMix(it)) }.groupingBy { it }.eachCount()
        assertEquals(pool.toSet(), counts.keys)
        assertTrue(counts.getValue(pool[1]) > counts.getValue(fresh))
        assertTrue(counts.getValue(learning) > counts.getValue(fresh))
        assertTrue((1..2000).count { nextStudyQuestion(pool, emptyList(), true, run.copy(seed = it))!!.direction == Direction.ES_EN } > 1700)
    }

    @Test fun libraryDueOrderPlacesNewBeforeFutureAndOverdueFirst() {
        val cards = (1..4).map(::card)
        val schedules = listOf(Schedule(cards[0].id, Direction.EN_ES, 1, 50),
            Schedule(cards[1].id, Direction.EN_ES, 1, 200), Schedule(cards[3].id, Direction.EN_ES, 1, 100))
        val ordered = organiseLibrary(cards, schedules, "", null, Direction.EN_ES, null, LibraryOrder.Due, now = 100)
        assertEquals(listOf(cards[0], cards[2], cards[3], cards[1]), ordered.map { it.card })
    }
}
