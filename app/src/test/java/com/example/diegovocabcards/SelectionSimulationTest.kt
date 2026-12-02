package com.example.diegovocabcards

import com.example.diegovocabcards.data.Card
import com.example.diegovocabcards.review.*
import com.example.diegovocabcards.data.Schedule
import io.github.openspacedrepetition.State
import org.junit.Test
import org.junit.Assert.*
import kotlin.math.abs

class SelectionSimulationTest {
    @Test fun compareImportedPairs() {
        for (size in listOf(4, 50, 100)) {
            val cards = (1..size).map { Card(it.toString().padStart(3, '0'), "term $it", "translation $it", "", emptyList()) }
            val ready = studyQueue(cards, emptyList(), null, 0).ready
            val gaps = mutableListOf<Int>()
            val runs = mutableListOf<Int>()
            val first = mutableSetOf<String>()
            var blocks = 0
            var positions = 0
            var indexCorrelation = 0.0
            var draws = 0
            var time = 0L
            repeat(100) { seed ->
                val start = System.nanoTime()
                val plan = planStudyQuestions(ready, emptyList(), ready.size, true, StudyMix(seed))
                time += System.nanoTime() - start
                draws += plan.size
                first += plan.first().card.id
                val windows = mutableSetOf<List<String>>()
                for (group in plan.windowed(3)) {
                    val words = group.map { it.word }
                    if (!windows.add(words)) blocks++
                    positions++
                }
                val firstSeen = mutableMapOf<String, Int>()
                var run = 0
                for ((i, q) in plan.withIndex()) {
                    firstSeen.put(q.word, i)?.let { last -> gaps += plan.subList(last + 1, i).distinctBy { it.word }.size }
                    if (i > 0 && q.direction != plan[i - 1].direction) { runs += run; run = 0 }
                    run++
                }
                runs += run
                val order = plan.distinctBy { it.word }.map { it.card.id.toInt() }
                val n = order.size
                val sum = order.mapIndexed { i, id -> (id - i - 1).toDouble() * (id - i - 1) }.sum()
                indexCorrelation += abs(1 - 6 * sum / (n.toDouble() * (n * n - 1)))
                if (seed == 0) println("sample $size " + plan.take(12).joinToString { it.card.id + "/" + it.direction })
            }
            gaps.sort()
            println("words=$size draws=$draws deferred=${200*size-draws} gap(min/p50/mean/max)=${gaps.firstOrNull()}/${gaps.getOrNull(gaps.size/2)}/${gaps.average()}/${gaps.lastOrNull()} bins5-9/10-19/20+=${gaps.count { it<10 }}/${gaps.count { it in 10..19 }}/${gaps.count { it>=20 }} runs=${runs.size} longRuns=${runs.count { it>=5 }} maxRun=${runs.max()} repeats3=$blocks/$positions firstWords=${first.size} absRho=${indexCorrelation/100} usPerDraw=${time/1000/draws}")
            assertTrue(gaps.all { it >= 5 })
            if (size >= 50) {
                assertTrue(indexCorrelation / 100 < 0.25)
                assertTrue(first.size >= size / 2)
                assertTrue(blocks < positions / 500)
                assertTrue(runs.count { it >= 5 } < 5)
                assertTrue(gaps[gaps.size / 2] >= 20)
            } else assertEquals(400, draws)
        }
    }

    @Test fun newlyDueQuestionsJoinEitherModeAndWaitingTimesStayDistributed() {
        val cards = (0 until 40).map { Card("$it", "term $it", "訳$it", "", emptyList(), language = "ja") }
        val now = 100_000_000L
        val rows = cards.flatMapIndexed { index, card ->
            // Only five reverse directions are due. The other 35 must never leak into the pool.
            val reverseDue = if (index < 5) now else now + 86_400_000L
            val reverse = Schedule(card.id, Direction.ES_EN, 1, reverseDue)
            if (index >= 30) listOf(reverse) else {
                val phase = listOf(State.LEARNING, State.RELEARNING, State.REVIEW)[index % 3]
                val due = if (index < 5) now + 60_000L else now - index * 60_000L
                listOf(reverse, Schedule(card.id, Direction.EN_ES, 2, due, phase, due - 300_000))
            }
        }
        val early = studyQueue(cards, rows, null, now)
        val due = studyQueue(cards, rows, null, now + 60_000)
        val arriving = due.ready.map { it.key }.toSet() - early.ready.map { it.key }.toSet()
        assertEquals(5, arriving.size)
        var quickAdmissions = 0
        val waits = mutableListOf<Int>()
        val starts = mutableSetOf<String>()
        repeat(200) { seed ->
            val first = nextStudyQuestion(early.ready, emptyList(), true, StudyMix(seed))!!
            val recent = listOf(first.word)
            for (limit in listOf(9, due.ready.size)) {
                val rest = planStudyQuestions(due.ready - first, recent, limit, true, StudyMix(seed).after(first.direction))
                assertTrue(rest.none { it.dueAt > now + 60_000 })
                if (limit == 9) {
                    assertEquals(9, rest.size)
                    if (rest.any { it.key in arriving }) quickAdmissions++
                } else {
                    val index = rest.indexOfFirst { it.key in arriving }
                    assertTrue(index >= 0)
                    waits += index
                    starts += rest.first().key
                }
            }
        }
        assertTrue(quickAdmissions in 1..199)
        assertTrue(starts.size > 20)
        println("Mixed pool (40 English-first, 5 translation-first), 200 seeds: new arrivals in quick sessions=$quickAdmissions; turns until first newly due choice mean=${waits.average()}, max=${waits.max()}")
    }
}
