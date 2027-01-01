package de.majuwa.android.pdfscan.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadingTest {
    private fun words(content: String) = parseTranscription(content).map { it.text to it.marked }

    @Test
    fun `marks stay with their words`() {
        assertEquals(
            listOf("Die" to false, "Schwäne" to true, "und" to true, "Gänse" to true, null to true, "kommen." to false),
            words("```\nDie [g:Schwäne] [g:und Gänse] [?]\nkommen.\n```"),
        )
    }

    @Test
    fun `a mark within a word marks the whole word, also when it is not closed`() {
        assertEquals(listOf("Schwärme" to true, "ab" to false), words("Schwär[g:me] ab"))
        assertEquals(listOf("zu" to true, "Ende" to true), words("[g:zu Ende"))
        assertEquals(listOf(null to true), words("Vo[?]el"))
        assertEquals(listOf("[1]" to false), words("[1]"))
    }

    @Test
    fun `lines are counted`() {
        assertEquals(listOf(0, 1), parseTranscription("Ab-\nflug").map { it.line })
    }

    @Test
    fun `dropped and changed words are paired where they stand`() {
        val pairs = align(listOf("ein", "stabiles", "Stativ"), listOf("ein", "Stativ"))
        assertEquals(listOf(Pairing(0, 0), Pairing(1, null), Pairing(2, 1)), pairs)

        val changed = align(listOf("um", "abzustellen", "heute"), listOf("um", "ausweichen", "heute"))
        assertEquals(listOf(Pairing(0, 0), Pairing(1, 1), Pairing(2, 2)), changed)

        val quotes = align(listOf("\u201Eja\u201C"), listOf("\"ja\""))
        assertEquals(listOf(Pairing(0, 0)), quotes)
    }

    @Test
    fun `an illegible word takes a place too`() {
        assertEquals(listOf(Pairing(0, 0), Pairing(1, 1)), align(listOf("a", null), listOf("a", "b")))
        assertTrue(similar("Schwärme", "Schwäne"))
        assertTrue(!similar("Schwärme", "und"))
    }
}

class ListedWordsTest {
    @org.junit.Test
    fun `the listed marks are parallel to the text, and words that only a model read are listed`() {
        val base = page(line("eins zwei", 0.1, confidence = 0.3f), line("drei vier", 0.9))
        val region =
            Region(
                emptyList(),
                listOf(
                    de.majuwa.android.pdfscan.text
                        .Box(0.1, 0.5, 0.9, 0.52),
                ),
            )
        val answers = listOf(Step.FIRST, Step.SECOND).map { Answer(it, "m", "nur hier", "stop") }

        val corrected = ModelPage("key", base, emptyList(), listOf(RegionReading(region, answers))).corrected()

        org.junit.Assert.assertEquals(
            corrected.text.lines.map { it.words.size },
            corrected.listed.map { it.size },
        )
        org.junit.Assert.assertEquals(listOf(true, true), corrected.listed[0])
        org.junit.Assert.assertEquals(listOf(false, false), corrected.listed[1])
        org.junit.Assert.assertEquals(listOf(true, true), corrected.listed[2])
    }
}
