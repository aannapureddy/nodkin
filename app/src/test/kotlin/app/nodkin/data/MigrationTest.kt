package app.nodkin.data

import android.app.Application
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import app.nodkin.core.feed.FeedKind
import app.nodkin.core.feed.FeedSource
import app.nodkin.core.feed.Side
import app.nodkin.core.sleep.Mood
import app.nodkin.core.sleep.Place
import app.nodkin.core.sleep.SleepType
import java.io.File
import java.time.Duration
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Updating the app must never lose a nap, so every old version is upgraded from its saved schema. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class MigrationTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()

    private fun create(version: Int, vararg inserts: String) {
        val schema = File("schemas/app.nodkin.data.NodkinDatabase/$version.json").readText()
        val database = Json.parseToJsonElement(schema).jsonObject.getValue("database").jsonObject
        val path = app.getDatabasePath("nodkin.db").apply { parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(path, null).use { db ->
            database.getValue("entities").jsonArray.map { it.jsonObject }.forEach { entity ->
                val name = entity.getValue("tableName").jsonPrimitive.content
                fun run(sql: String) = db.execSQL(sql.replace("\${TABLE_NAME}", name))
                run(entity.getValue("createSql").jsonPrimitive.content)
                entity["indices"]?.jsonArray?.forEach { run(it.jsonObject.getValue("createSql").jsonPrimitive.content) }
            }
            database.getValue("setupQueries").jsonArray.forEach { db.execSQL(it.jsonPrimitive.content) }
            inserts.forEach(db::execSQL)
            db.version = version
        }
    }

    @Test
    fun `version 1 keeps every sleep and the baby`() = runTest {
        create(
            1,
            "INSERT INTO baby VALUES (1, 'Test', '2030-01-15', NULL, 0, '07:00', NULL, 5)",
            "INSERT INTO sleep VALUES ('a', 1000, 'America/Los_Angeles', 900123, 'Asia/Kolkata', 'NIGHT', 'CAR', 'HAPPY', 'note', 5, 6)",
            "INSERT INTO sleep VALUES ('b', 2000000, 'America/Los_Angeles', NULL, NULL, 'NAP', NULL, NULL, '', 7, 8)",
        )
        val db = NodkinDatabase.open(app)
        assertEquals("Test", db.baby().get()?.name)
        val (first, second) = db.sleeps().all()
        assertEquals(SleepEntity("a", 1000, "America/Los_Angeles", 900123, "Asia/Kolkata", SleepType.NIGHT, Place.CAR, Mood.HAPPY, "note", 5, 6), first)
        assertEquals("b" to null, second.id to second.endMs)
        assertEquals(false to null, second.upForDay to second.importId)
        db.close()
    }

    @Test
    fun `version 2 keeps everything and starts with no feeds`() = runTest {
        create(
            2,
            "INSERT INTO baby VALUES (1, 'Test', '2030-01-15', NULL, 0, '07:00', NULL, 5)",
            "INSERT INTO sleep VALUES ('a', 1000, 'America/Los_Angeles', 900123, 'Asia/Kolkata', 'NIGHT', 'CAR', 'HAPPY', 'note', 5, 6, 1, 'i')",
            "INSERT INTO `import` VALUES ('i', 50, 1, '[]')",
            "INSERT INTO prediction VALUES ('a', 900123, 900200, 5000000, NULL, NULL, 5, 81.5, 1, 0, 6000)",
        )
        val db = NodkinDatabase.open(app)
        assertEquals(
            listOf(SleepEntity("a", 1000, "America/Los_Angeles", 900123, "Asia/Kolkata", SleepType.NIGHT, Place.CAR, Mood.HAPPY, "note", 5, 6, true, "i")),
            db.sleeps().all(),
        )
        assertEquals("Test", db.baby().get()?.name)
        assertEquals(1, db.imports().all().single().count)
        assertEquals(81.5, db.predictions().all().single().medianMinutes)
        assertEquals(emptyList<FeedEntity>(), db.feeds().all())
        db.close()
    }

    @Test
    fun `version 3 keeps feeds and imports`() = runTest {
        create(
            3,
            "INSERT INTO `import` VALUES ('i', 50, 1, '[]')",
            "INSERT INTO feed VALUES ('f', 'BREAST', 1000, 'America/Los_Angeles', 900000, 840, 540, 'RIGHT', NULL, NULL, NULL, 'note', 'TIMED', 5, 6, NULL, NULL, NULL)",
        )
        val db = NodkinDatabase.open(app)
        assertEquals(ImportEntity("i", 50, 1, "[]", 0), db.imports().all().single())
        val feed = db.feeds().all().single()
        assertEquals(listOf<Any?>("f", 840L, 540L, Side.RIGHT, "note"), listOf(feed.id, feed.leftSeconds, feed.rightSeconds, feed.lastSide, feed.notes))
        db.close()
    }

    @Test
    fun `version 4 keeps every label, and estimates go by it`() = runTest {
        create(
            4,
            "INSERT INTO sleep VALUES ('a', 1000, 'America/Los_Angeles', 900123, 'Asia/Kolkata', 'NIGHT', 'CAR', 'HAPPY', 'note', 5, 6, 1, 'i')",
            "INSERT INTO sleep VALUES ('b', 1000000, 'America/Los_Angeles', NULL, NULL, 'NAP', NULL, NULL, '', 7, 8, 0, NULL)",
            "INSERT INTO `import` VALUES ('i', 50, 1, '[]', 3)",
            "INSERT INTO feed VALUES ('f', 'BREAST', 1000, 'America/Los_Angeles', 900000, 840, 540, 'RIGHT', NULL, NULL, NULL, 'note', 'TIMED', 5, 6, NULL, NULL, NULL)",
        )
        val db = NodkinDatabase.open(app)
        assertEquals(
            listOf(
                SleepEntity("a", 1000, "America/Los_Angeles", 900123, "Asia/Kolkata", SleepType.NIGHT, Place.CAR, Mood.HAPPY, "note", 5, 6, true, "i"),
                SleepEntity("b", 1000000, "America/Los_Angeles", null, null, SleepType.NAP, null, null, "", 7, 8),
            ),
            db.sleeps().all(),
        )
        assertEquals(listOf(SleepType.NIGHT, SleepType.NAP), db.sleeps().all().map { it.toModel().typeForEstimates })
        assertEquals(3, db.imports().all().single().feedCount)
        assertEquals("f", db.feeds().all().single().id)
        db.close()
    }

    @Test
    fun `version 5 keeps the minutes of every feed`() = runTest {
        create(
            5,
            "INSERT INTO sleep VALUES ('a', 1000, 'America/Los_Angeles', 900123, 'Asia/Kolkata', 'NIGHT', 'CAR', 'HAPPY', 'note', 5, 6, 1, 'i', 'NAP')",
            "INSERT INTO `import` VALUES ('i', 50, 1, '[]', 3)",
            "INSERT INTO feed VALUES ('f', 'BREAST', 1000, 'America/Los_Angeles', 900000, 840, 540, 'RIGHT', NULL, NULL, NULL, 'note', 'TIMED', 5, 6, NULL, NULL, NULL)",
            "INSERT INTO feed VALUES ('g', 'BREAST', 2000000, 'America/Los_Angeles', 2000000, 0, 0, 'LEFT', NULL, NULL, NULL, '', 'TIMED', 5, 6, 'i', NULL, NULL)",
            "INSERT INTO feed VALUES ('h', 'BOTTLE', 3000000, 'America/Los_Angeles', NULL, 0, 0, NULL, 3.5, 'OZ', 'FORMULA', '', 'TYPED', 5, 6, NULL, NULL, NULL)",
        )
        val db = NodkinDatabase.open(app)
        assertEquals(SleepType.NAP, db.sleeps().all().single().clockType)
        val (both, tapped, bottle) = db.feeds().all()
        assertEquals(
            FeedEntity("f", FeedKind.BREAST, 1000, "America/Los_Angeles", 900000, 840, 540, Side.RIGHT, null, null, null, "note", FeedSource.TIMED, 5, 6, null, null, null),
            both,
        )
        // Measured as nothing, which is not the same as not recorded.
        assertEquals(listOf<Any?>(0L, "i", true), listOf(tapped.leftSeconds, tapped.importId, tapped.toModel().timeRecorded))
        assertEquals(3.5, bottle.amount)
        db.close()
    }

    @Test
    fun `version 6 keeps every estimate, shown with 15 minutes either side`() = runTest {
        create(
            6,
            "INSERT INTO sleep VALUES ('a', 1000, 'America/Los_Angeles', 900123, 'Asia/Kolkata', 'NIGHT', 'CAR', 'HAPPY', 'note', 5, 6, 1, 'i', 'NAP')",
            "INSERT INTO prediction VALUES ('a', 900123, 900200, 5000000, 4900000, 2000000, 5, 81.5, 1, 0, 6000)",
            "INSERT INTO feed VALUES ('f', 'BREAST', 1000, 'America/Los_Angeles', 1000, NULL, NULL, 'RIGHT', NULL, NULL, NULL, '', 'TYPED', 5, 6, NULL, NULL, NULL)",
        )
        val db = NodkinDatabase.open(app)
        val made = db.predictions().all()
        assertEquals(listOf(PredictionEntity("a", 900123, 900200, 5000000, 4900000, 2000000, 5, 81.5, true, false, 6000, null)), made)
        assertEquals(Duration.ofMinutes(15), made.shown().getValue("a").margin)
        assertEquals(SleepType.NAP, db.sleeps().all().single().clockType)
        assertEquals(false, db.feeds().all().single().toModel().timeRecorded)
        db.close()
    }

    @Test
    fun `version 7 keeps every sleep and range, with no waking marked as added`() = runTest {
        create(
            7,
            "INSERT INTO sleep VALUES ('a', 1000, 'America/Los_Angeles', 900123, 'Asia/Kolkata', 'NIGHT', 'CAR', 'HAPPY', 'note', 5, 6, 1, 'i', 'NAP')",
            "INSERT INTO sleep VALUES ('b', 960123, 'Asia/Kolkata', NULL, NULL, 'NIGHT', NULL, NULL, '', 7, 8, 0, NULL, NULL)",
            "INSERT INTO prediction VALUES ('a', 900123, 900200, 5000000, 4900000, 2000000, 5, 81.5, 1, 0, 6000, 35, '1970-01-01')",
        )
        val db = NodkinDatabase.open(app)
        val (a, b) = db.sleeps().all().sortedBy { it.startMs }
        assertEquals(SleepEntity("a", 1000, "America/Los_Angeles", 900123, "Asia/Kolkata", SleepType.NIGHT, Place.CAR, Mood.HAPPY, "note", 5, 6, true, "i", SleepType.NAP), a)
        assertEquals(SleepEntity("b", 960123, "Asia/Kolkata", null, null, SleepType.NIGHT, null, null, "", 7, 8), b)
        assertEquals(listOf(PredictionEntity("a", 900123, 900200, 5000000, 4900000, 2000000, 5, 81.5, true, false, 6000, 35, "1970-01-01")), db.predictions().all())
        db.close()
    }
}
