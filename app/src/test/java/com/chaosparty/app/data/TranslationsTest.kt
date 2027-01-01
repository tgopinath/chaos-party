package com.chaosparty.app.data

import com.chaosparty.app.core.locale.AppLocale
import com.chaosparty.app.data.content.ContentSeeder
import com.chaosparty.app.data.content.PromptI18n
import com.chaosparty.app.data.content.RawPrompt
import com.chaosparty.app.data.repository.hasTranslation
import com.chaosparty.app.data.repository.toPrompt
import com.chaosparty.app.domain.engine.games.BluffRules
import com.chaosparty.app.features.charades.CharadesDecks
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * All 18 languages are complete: every UI string (strings, plurals, arrays in every values/strings*.xml), every prompt
 * pack item, every trivia question and every charades deck exists in every language, in the right script, with
 * matching placeholders and no leftover English (proper nouns aside). Translations are machine-written; see README.
 */
class TranslationsTest {
    private val root = listOf(File("src/main"), File("app/src/main")).first { it.exists() }
    private val json = Json { ignoreUnknownKeys = true }

    /** Language code → resource folder. Portuguese (Brazil) uses values-pt, Indonesian the legacy values-in. */
    private val resDirs = mapOf(
        "ta" to "values-ta", "hi" to "values-hi", "te" to "values-te", "kn" to "values-kn", "ml" to "values-ml",
        "bn" to "values-bn", "mr" to "values-mr", "es" to "values-es", "pt" to "values-pt", "id" to "values-in", "fr" to "values-fr",
        "de" to "values-de", "ru" to "values-ru", "ar" to "values-ar", "zh" to "values-zh", "ja" to "values-ja", "ko" to "values-ko",
    )
    private val scripts = mapOf(
        "ta" to ('஀'..'௿'), "hi" to ('ऀ'..'ॿ'), "mr" to ('ऀ'..'ॿ'), "te" to ('ఀ'..'౿'),
        "kn" to ('ಀ'..'೿'), "ml" to ('ഀ'..'ൿ'), "bn" to ('ঀ'..'৿'),
        "ru" to ('Ѐ'..'ӿ'), "ar" to ('؀'..'ۿ'), "zh" to ('一'..'鿿'), "ja" to ('぀'..'鿿'), "ko" to ('가'..'힣'),
    )
    /** English function words that should never survive in a German/Spanish/Portuguese/Indonesian/French text. */
    private val englishWords = ("the and you your what would who with have most likely rather this person which does did ever " +
        "everyone someone when where their they").split(" ").toSet()
    private val nonEnglish = AppLocale.supported - "en"

    // ---------- UI strings ----------

    /** name → list of texts (a string is one text; plurals and arrays are several). */
    private fun resources(dir: String): Map<String, List<String>> {
        val files = File(root, "res/$dir").listFiles { f -> f.name.startsWith("strings") && f.name.endsWith(".xml") }.orEmpty()
        val out = LinkedHashMap<String, List<String>>()
        files.forEach { f ->
            val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f)
            val res = doc.documentElement.childNodes
            for (i in 0 until res.length) {
                val e = res.item(i) as? Element ?: continue
                if (e.getAttribute("translatable") == "false") continue
                val name = e.getAttribute("name")
                val texts = when (e.tagName) {
                    "string" -> listOf(e.textContent)
                    "plurals" -> e.getElementsByTagName("item").let { l -> (0 until l.length).map { l.item(it).textContent } }
                    "string-array" -> e.getElementsByTagName("item").let { l -> (0 until l.length).map { l.item(it).textContent } }
                    else -> continue
                }
                assertNull("$dir: duplicate resource $name", out.put("${e.tagName}/$name", texts))
            }
        }
        return out
    }

    private fun placeholders(s: String) = Regex("%(\\d\\$)?[sd]").findAll(s).map { it.value }.toSortedSet()

    @Test fun `every UI string exists in all 18 languages with matching placeholders and no leftover English`() {
        val en = resources("values")
        assertTrue(en.size > 400)
        resDirs.forEach { (lang, dir) ->
            val tr = resources(dir)
            assertEquals("$dir missing", emptySet<String>(), en.keys - tr.keys)
            assertEquals("$dir extra", emptySet<String>(), tr.keys - en.keys)
            en.forEach { (k, enTexts) ->
                val trTexts = tr.getValue(k)
                if (k.startsWith("string-array/")) assertEquals("$dir/$k item count", enTexts.size, trTexts.size)
                val enPh = enTexts.flatMap { placeholders(it) }.toSet()
                val trPh = trTexts.flatMap { placeholders(it) }.toSet()
                // Plural "one" forms may drop the number (e.g. "un jugador"), so only extra placeholders are an error there.
                if (k.startsWith("plurals/")) assertTrue("$dir/$k placeholders $trPh ⊄ $enPh", enPh.containsAll(trPh))
                else assertEquals("$dir/$k placeholders", enPh, trPh)
                trTexts.forEachIndexed { i, t -> checkText("$dir/$k[$i]", lang, enTexts.getOrElse(i) { enTexts.last() }, t, isUi = true) }
            }
        }
    }

    // ---------- Prompt packs, trivia, charades ----------

    private fun read(path: String): String? = File(root, "assets/$path").takeIf { it.exists() }?.readText()
    private fun english(file: String): List<RawPrompt> = json.decodeFromString(read("content/$file.json")!!)

    @Test fun `every pack item, trivia question and charades deck exists in all 18 languages`() {
        val counts = sortedMapOf<String, Int>()
        nonEnglish.forEach { lang ->
            PromptI18n.files.forEach { (file, _) ->
                val src = english(file)
                val tr = json.parseToJsonElement(read("content/i18n/$lang/$file.json") ?: error("$lang/$file.json missing")).jsonObject
                assertEquals("$lang/$file unknown ids", emptySet<String>(), tr.keys - src.map { it.id }.toSet())
                src.forEach { x ->
                    val t = tr[x.id] ?: return@forEach fail("$lang/$file/${x.id} missing")
                    when (file) {
                        "would_you_rather" -> {
                            val o = t as JsonObject
                            checkText("$lang/${x.id}.a", lang, x.a, o.str("a"))
                            checkText("$lang/${x.id}.b", lang, x.b, o.str("b"))
                        }
                        "trivia" -> {
                            val o = t as JsonObject
                            checkText("$lang/${x.id}.text", lang, x.text, o.str("text"))
                            val answer = o.str("answer")
                            checkText("$lang/${x.id}.answer", lang, x.answer, answer, properNounOk = true)
                            assertTrue("$lang/${x.id} answer too long", answer.length <= 30)
                            assertTrue("$lang/${x.id} alts", o["alts"] == null || o["alts"] is JsonArray)
                            assertFalse("$lang/${x.id} gives the answer away",
                                BluffRules.key(answer).length > 2 && BluffRules.key(o.str("text")).contains(BluffRules.key(answer)))
                        }
                        else -> checkText("$lang/${x.id}", lang, x.text, (t as JsonPrimitive).content)
                    }
                }
                counts["$lang/$file"] = src.size
            }
            val decks = json.parseToJsonElement(read("content/i18n/$lang/charades.json") ?: error("$lang/charades.json missing")).jsonObject
            CharadesDecks.all.forEach { d ->
                val o = decks[d.id] as? JsonObject ?: return@forEach fail("$lang charades/${d.id} missing")
                checkText("$lang/charades/${d.id}.name", lang, d.name, o.str("name"), properNounOk = true)
                val words = (o["words"] as JsonArray).map { it.jsonPrimitive.content }
                assertEquals("$lang/charades/${d.id} word count", d.words.size, words.size)
                assertEquals("$lang/charades/${d.id} duplicate words", words.size, words.toSet().size)
                words.forEachIndexed { i, w -> checkText("$lang/charades/${d.id}[$i]", lang, d.words[i], w, properNounOk = true) }
            }
        }
        assertEquals(17 * 5, counts.size)
    }

    @Test fun `the runtime serves a translation for every bundled prompt and deck in every language`() {
        PromptI18n.install { path -> read(path) }
        PromptI18n.files.forEach { (file, game) ->
            val rows = ContentSeeder.parse(english(file), game)
            nonEnglish.forEach { lang ->
                rows.forEach { q ->
                    assertTrue("$lang ${q.content}", q.hasTranslation(lang))
                    val p = q.toPrompt(lang)
                    assertNotEquals("$lang ${q.content}", "", p.text)
                    if (file == "trivia") {
                        val accepted = p.alt.orEmpty().split('|').map(BluffRules::key)
                        // The English answer stays accepted, so it can't be used as a "fake".
                        q.altContent.split('|').forEach { a -> assertTrue("$lang ${q.content}: $a", BluffRules.key(a) in accepted) }
                    }
                }
            }
            rows.forEach { assertEquals(it.content, it.toPrompt("en").text) }
        }
        nonEnglish.forEach { lang ->
            CharadesDecks.forTier(com.chaosparty.app.domain.model.AgeTier.KIDS, lang).zip(CharadesDecks.all).forEach { (l, e) ->
                assertEquals(e.words.size, l.words.size)
                assertNotEquals("$lang ${e.id}", e.words, l.words)
            }
        }
        PromptI18n.install { null }
    }

    // ---------- Language picker / per-app language settings ----------

    @Test fun `locales_config, resource folders and the picker list the same 18 languages`() {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(root, "res/xml/locales_config.xml"))
        val nodes = doc.getElementsByTagName("locale")
        val tags = (0 until nodes.length).map { (nodes.item(it) as Element).getAttribute("android:name") }
        assertEquals(AppLocale.languages.map { it.tag }, tags)
        assertEquals(18, AppLocale.languages.size)
        resDirs.values.forEach { assertTrue(it, File(root, "res/$it").isDirectory) }
        assertTrue(File(root, "AndroidManifest.xml").readText().contains("@xml/locales_config"))
    }

    @Test fun `language resolution follows the choice, then the phone, then English`() {
        assertEquals("ml", AppLocale.resolve("ml", "en"))
        assertEquals("pt", AppLocale.resolve("pt-BR", "en"))
        assertEquals("pt", AppLocale.resolve(AppLocale.SYSTEM, "pt"))
        assertEquals("id", AppLocale.resolve(AppLocale.SYSTEM, "in")) // Android reports Indonesian as legacy "in"
        assertEquals("bn", AppLocale.resolve(AppLocale.SYSTEM, "bn"))
        assertEquals("en", AppLocale.resolve(AppLocale.SYSTEM, "it"))
        assertEquals("en", AppLocale.resolve(AppLocale.SYSTEM, "en"))
    }

    @Test fun `bluff answers keep Indic vowel signs but ignore Latin accents and articles`() {
        assertEquals(BluffRules.key("Pélé"), BluffRules.key("pele"))
        assertEquals(BluffRules.key("La Paz"), BluffRules.key("paz"))
        assertNotEquals(BluffRules.key("கல்"), BluffRules.key("கால்")) // different words that differ only in a vowel sign
        assertEquals(BluffRules.key("ஜெய்ப்பூர்"), BluffRules.key(" ஜெய்ப்பூர் !"))
    }

    // ---------- helpers ----------

    private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.content.orEmpty()

    /**
     * Non-Latin text must contain its own script (numbers-only answers aside). Latin-script languages must not contain
     * English function words, and may equal the English only for proper nouns (charades words, trivia answers, deck
     * names) or UI strings with no words at all.
     */
    private fun checkText(where: String, lang: String, en: String, tr: String, properNounOk: Boolean = false, isUi: Boolean = false) {
        assertTrue("$where blank", tr.isNotBlank())
        val script = scripts[lang]
        val letters = en.replace(Regex("%(\\d\\$)?[sd]"), "").any { it.isLetter() }
        if (script != null) {
            if (!letters && isUi) return
            val numeric = tr.all { it.isDigit() || it.isWhitespace() || it in ".,%-:/+" }
            assertTrue("$where: no $lang script: $tr", tr.any { it in script } || (properNounOk && numeric))
        } else {
            val words = Regex("[a-z]+").findAll(tr.lowercase()).map { it.value }.toSet()
            // "Person" is a German word too.
            assertEquals("$where: English words in $tr", emptySet<String>(), words intersect (if (lang == "de") englishWords - "person" else englishWords))
            // One-word UI labels may be true cognates ("Normal", "Total", "Pause").
            val oneWord = isUi && !en.trim().contains(' ')
            if (!properNounOk && letters && !oneWord) assertNotEquals("$where: identical to English", en.trim().lowercase(), tr.trim().lowercase())
        }
    }
}
