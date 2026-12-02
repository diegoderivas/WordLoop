package com.example.diegovocabcards

import android.content.Context
import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry
import com.example.diegovocabcards.data.BackupFormat
import com.example.diegovocabcards.data.LibrarySettings
import com.example.diegovocabcards.data.VocabularyDatabase
import com.example.diegovocabcards.review.*
import io.github.openspacedrepetition.Rating
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

/** Run seedOnVersionOne before adb install -r, then compareOnVersionTwo. */
class ProductionUpgradeTest {
    private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val file = "synthetic-v1-upgrade.dvc"
    private val at = 1_800_002_000_000L
    private val legacy = LibrarySettings(theme = "dark", automaticSpeech = false,
        voice = "synthetic-local-voice", review = ReviewSettings(93, 2, 13, 17), language = "ja")

    private fun requireFixtureMode(version: Long) {
        assumeTrue(InstrumentationRegistry.getArguments().getString("wordloopUpgrade") == "emulator-fixture")
        check(Build.HARDWARE in setOf("ranchu", "goldfish"))
        @Suppress("DEPRECATION")
        check(context.packageManager.getPackageInfo(context.packageName, 0).versionCode.toLong() == version)
    }

    @Test fun seedOnVersionOne() = runBlocking { seed(1) }
    @Test fun seedOnVersionThree() = runBlocking { seed(3) }
    @Test fun seedOnVersionFive() = runBlocking { seed(5) }
    @Test fun seedOnVersionTwo() = runBlocking { seed(2) }

    private suspend fun seed(version: Long) {
        requireFixtureMode(version)
        val database = VocabularyDatabase.get(context)
        val backup = database.backup()
        check(backup.countSenses() == 0 && backup.countEvents() == 0)
        database.vocabulary().save("stubborn-es", "stubborn", "terco", "The latch was stubborn.",
            "home,adjectives", "Difficult to change.", "inflexible", "adjective", "fixture-source",
            "Meaning: Difficult to change.", "The stain was stubborn.", "/ˈstʌbən/", "fixture-ipa")
        database.vocabulary().save("stubborn-ja", "stubborn", "頑固な", "It was a stubborn mark.",
            "home", language = "ja")
        backup.configure(legacy)
        if (version >= 2L) backup.configureSmartReview(SmartReviewSettings(fuzz = true))
        val prefs = context.getSharedPreferences("review", Context.MODE_PRIVATE)
        check(prefs.edit().putInt("retention", 87).putBoolean("automatic_voice", false).commit())
        val sql = database.openHelper.writableDatabase
        fun history(id: String, direction: Direction, grades: List<Rating>) {
            var previous: Memory? = null
            var whenRated = at
            for ((i, rating) in grades.withIndex()) {
                val m = Fsrs.rate(previous, rating, whenRated, legacy.review)
                sql.execSQL("""INSERT INTO ReviewEvent
                    (senseId,direction,turn,rating,phase,step,stability,difficulty,dueAt,reviewedAt)
                    VALUES (?,?,?,?,?,?,?,?,?,?)""",
                    arrayOf<Any?>(id, direction.name, i + 1, rating.name, m.phase.name, m.step,
                        m.stability, m.difficulty, m.dueAt, m.reviewedAt))
                previous = m
                whenRated = m.dueAt
            }
        }
        sql.beginTransaction()
        try {
            history("stubborn-es", Direction.EN_ES, listOf(Rating.EASY, Rating.GOOD))
            history("stubborn-es", Direction.ES_EN, listOf(Rating.GOOD))
            history("stubborn-ja", Direction.EN_ES, listOf(Rating.EASY, Rating.AGAIN))
            sql.setTransactionSuccessful()
        } finally {
            sql.endTransaction()
        }
        context.openFileOutput(file, Context.MODE_PRIVATE).use { BackupFormat.write(backup.snapshot(legacy), it) }
    }

    @Test fun preservesAllFieldsOnVersionThree() = runBlocking {
        requireFixtureMode(5)
        val dao = VocabularyDatabase.get(context).backup()
        val before = context.openFileInput(file).use(BackupFormat::read)
        assertEquals(2, before.senses.size)
        assertEquals(5, before.history.size)
        assertEquals(SmartReviewSettings(fuzz = true), before.smartReview)
        assertEquals(before, dao.snapshot(legacy))
        assertEquals(87, context.getSharedPreferences("review", Context.MODE_PRIVATE).getInt("retention", 0))
    }

    @Test fun compareOnVersionTwo() = runBlocking {
        requireFixtureMode(2)
        val database = VocabularyDatabase.get(context)
        val dao = database.backup()
        val before = context.openFileInput(file).use(BackupFormat::read)
        assertEquals(before, dao.snapshot(legacy))
        assertEquals(2, before.senses.size)
        assertEquals(5, before.history.size)
        assertEquals(87, context.getSharedPreferences("review", Context.MODE_PRIVATE).getInt("retention", 0))
        assertEquals(SmartReviewSettings(), dao.smartReview())
        dao.configureSmartReview(SmartReviewSettings.NewInstallation)
        assertEquals(before.copy(smartReview = SmartReviewSettings.NewInstallation), dao.snapshot(legacy))

        val previous = database.reviews().latest("stubborn-es", Direction.EN_ES)!!
        val inverse = database.reviews().latest("stubborn-es", Direction.ES_EN)!!
        val ratingAt = previous.memory.dueAt
        val plan = scheduleRating(previous.memory, inverse.memory, Rating.GOOD, ratingAt, ratingAt, legacy.review,
            SmartReviewSettings.NewInstallation, reviewSeed("stubborn-es", Direction.EN_ES, previous.turn, Rating.GOOD))
        database.reviews().rate("stubborn-es", Direction.EN_ES, previous.turn, Rating.GOOD, ratingAt,
            legacy.review, ratingAt, SmartReviewSettings.NewInstallation)
        assertEquals(plan, database.reviews().latest("stubborn-es", Direction.EN_ES)!!.memory)
        assertEquals(inverse, database.reviews().latest("stubborn-es", Direction.ES_EN))
        val time = Instant.ofEpochMilli(ratingAt).atZone(ZoneOffset.UTC).toLocalDate()
        val start = time.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
        assertTrue("stubborn" in database.reviews().reviewedWordsOnDay(start, start + REVIEW_DAY).first())
        assertTrue(database.reviews().reviewedWordsOnDay(start + REVIEW_DAY, start + 2 * REVIEW_DAY).first().isEmpty())

        val snapshot = dao.snapshot(legacy)
        val bytes = java.io.ByteArrayOutputStream().also { BackupFormat.write(snapshot, it) }.toByteArray()
        dao.restore(BackupFormat.read(bytes.inputStream()))
        assertEquals(snapshot, dao.snapshot(legacy))
        context.openFileOutput("synthetic-v2-reopen.dvc", Context.MODE_PRIVATE).use { BackupFormat.write(snapshot, it) }
    }

    @Test fun reopensVersionTwo() = runBlocking {
        requireFixtureMode(2)
        val snapshot = context.openFileInput("synthetic-v2-reopen.dvc").use(BackupFormat::read)
        assertEquals(snapshot, VocabularyDatabase.get(context).backup().snapshot(legacy))
    }
}
