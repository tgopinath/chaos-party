package com.chaosparty.app.online

import com.chaosparty.app.core.locale.AppLocale
import com.chaosparty.app.domain.engine.games.BluffRules
import com.chaosparty.app.domain.model.AgeTier
import com.chaosparty.app.domain.model.PartyType
import com.chaosparty.app.online.room.Nickname
import com.chaosparty.app.online.room.OnlineGame
import com.chaosparty.app.online.room.OnlinePrompts
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import kotlin.random.Random

/** Nicknames and per-language prompts for online rooms. */
class OnlineContentTest {
    private val root = listOf(File("src/main/assets"), File("app/src/main/assets")).first { it.exists() }
    private val prompts = OnlinePrompts { p -> File(root, p).takeIf { it.exists() }?.readText() }

    @Test fun `nicknames - length, characters and the block list`() {
        listOf("Asha", "Meenakshi", "மீனாட்சி", "राहुल", "José", "DJ Kiran_2", "Kshitij", "Cassandra", "Dickens", "Draper", "Closer",
            "Badminton", "Ashita", "Scarlett", "Robin", "Rob", "Glasshopper").forEach { assertNull(it, Nickname.check(it)) }
        assertEquals(Nickname.Problem.TOO_SHORT, Nickname.check(" A "))
        assertEquals(Nickname.Problem.TOO_LONG, Nickname.check("Abcdefghijklmnopq"))
        assertEquals(Nickname.Problem.BAD_CHARACTERS, Nickname.check("<script>"))
        assertEquals(Nickname.Problem.BAD_CHARACTERS, Nickname.check("1234"))
        assertEquals(Nickname.Problem.BAD_CHARACTERS, Nickname.check("hi 😀"))
        listOf("idiot", "Big Idiot", "1d10t", "i d i o t", "fuuuck", "FUCK", "shit", "dumb guy", "admin", "Chutiya", "bitch_99", "n1gga",
            "ass", "sexy boy").forEach { assertEquals(it, Nickname.Problem.BLOCKED, Nickname.check(it)) }
        assertEquals("Asha K", Nickname.clean("  Asha    K "))
    }

    @Test fun `every online prompt id resolves in all 18 languages`() {
        OnlineGame.entries.forEach { g ->
            val ids = prompts.all(g).keys
            assertTrue("${g.id} has prompts", ids.size > 200)
            AppLocale.supported.forEach { lang ->
                ids.forEach { id ->
                    val p = prompts.get(g, id, lang)!!
                    assertTrue("$lang $id", p.text.isNotBlank())
                    if (g == OnlineGame.WOULD_YOU_RATHER || g == OnlineGame.BLUFF_TRIVIA) assertTrue("$lang $id alt", p.alt.isNotBlank())
                }
            }
        }
    }

    @Test fun `the same prompt id shows each phone its own language`() {
        val en = prompts.get(OnlineGame.MOST_LIKELY, "ml-0001", "en")!!
        val ta = prompts.get(OnlineGame.MOST_LIKELY, "ml-0001", "ta")!!
        val es = prompts.get(OnlineGame.MOST_LIKELY, "ml-0001", "es")!!
        assertNotEquals(en.text, ta.text)
        assertNotEquals(en.text, es.text)
        assertTrue(ta.text.any { it in '஀'..'௿' })
        // Bluff Trivia: the English answer stays accepted in every language, so it can't be used as a fake.
        val tv = prompts.get(OnlineGame.BLUFF_TRIVIA, "tv-0001", "hi")!!
        assertTrue(BluffRules.key("Jaipur") in tv.accepted)
        assertTrue(BluffRules.key(tv.alt) in tv.accepted)
        assertNull(prompts.get(OnlineGame.MOST_LIKELY, "nope", "en"))
    }

    @Test fun `picking never goes above the room's age tier, even when the packs run dry`() {
        val r = Random(3)
        OnlineGame.entries.forEach { g ->
            AgeTier.entries.forEach { tier ->
                val types = if (g == OnlineGame.TRUTH_OR_DARE) listOf("truth", "dare") else listOf(null)
                types.forEach { type ->
                    val used = mutableSetOf<String>()
                    repeat(600) {
                        val id = prompts.pick(g, tier, setOf("couples"), premium = false, used = used, random = r, type = type)!!
                        val raw = prompts.all(g).getValue(id)
                        assertTrue("$tier got ${raw.rating} ($id)", tier.allows(raw.rating))
                        if (type != null) assertEquals(type, raw.type)
                        assertTrue(prompts.allowed(g, id, tier))
                        used += id
                    }
                }
            }
        }
    }

    @Test fun `picking prefers the room's packs and skips used and premium prompts`() {
        val packs = OnlinePrompts.packsFor(PartyType.FAMILY)
        val used = mutableSetOf<String>()
        repeat(40) {
            val id = prompts.pick(OnlineGame.MOST_LIKELY, AgeTier.KIDS, packs, premium = false, used = used, random = Random(it))!!
            val raw = prompts.all(OnlineGame.MOST_LIKELY).getValue(id)
            assertTrue(raw.pack in packs)
            assertNotEquals("ultimate", raw.pack)
            assertFalse(id in used)
            used += id
        }
        assertEquals(setOf("cricket"), OnlinePrompts.packsFor(PartyType.FRIENDS, setOf("cricket")))
        val trivia = prompts.pick(OnlineGame.BLUFF_TRIVIA, AgeTier.KIDS, packs, false, emptyList(), Random(1))!!
        assertTrue(trivia.startsWith("tv-"))
    }

    @Test fun `a prompt above the room's tier is refused on every phone`() {
        val adult = prompts.all(OnlineGame.MOST_LIKELY).values.first { it.rating == "adult" }.id
        assertFalse(prompts.allowed(OnlineGame.MOST_LIKELY, adult, AgeTier.KIDS))
        assertFalse(prompts.allowed(OnlineGame.MOST_LIKELY, adult, AgeTier.TEENS))
        assertTrue(prompts.allowed(OnlineGame.MOST_LIKELY, adult, AgeTier.ADULTS))
    }
}
