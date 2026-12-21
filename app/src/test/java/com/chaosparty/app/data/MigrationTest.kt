package com.chaosparty.app.data

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import com.chaosparty.app.data.db.ChaosDatabase
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MigrationTest {
    @get:Rule val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), ChaosDatabase::class.java)

    @Test fun `v1 to v2 keeps custom questions and moves everyone to kids`() {
        helper.createDatabase("m.db", 1).use { db ->
            db.execSQL(
                "INSERT INTO question (gameId, packId, category, type, content, altContent, difficulty, language, contentRating, isPremium, isActive, isCustom) " +
                    "VALUES ('most_likely','custom','custom','','Who is most likely to sing?','','medium','en','everyone',0,1,1)," +
                    "('most_likely','couples','couples','','Who is most likely to plan a surprise date?','','medium','en','teen',0,1,0)"
            )
        }
        helper.runMigrationsAndValidate("m.db", 2, true, ChaosDatabase.MIGRATION_1_2).use { db ->
            db.query("SELECT contentRating, contentTa, altHi FROM question ORDER BY questionId").use { c ->
                c.moveToFirst(); assertEquals("kids", c.getString(0)); assertEquals("", c.getString(1)); assertEquals("", c.getString(2))
                c.moveToNext(); assertEquals("teen", c.getString(0))
            }
        }
    }
}
