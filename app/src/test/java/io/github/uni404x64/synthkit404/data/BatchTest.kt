package io.github.uni404x64.synthkit404.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class BatchTest {
    private val ws = Workspace(prompt = "old", lyrics = "[verse]\nla", pauseAfterDraft = true)

    @Test fun promptsSkipBlanksAndFixSeeds() {
        val p = Batch.prompts(ws, listOf("dark synthwave", " ", "lofi piano", "punk"), Random(1))
        assertEquals(3, p.items.size)
        assertEquals("lofi piano", p.items[1].workspace.prompt)
        assertEquals("[verse]\nla", p.items[1].workspace.lyrics)
        assertTrue(p.items.all { it.workspace.gen.seed.toLong() >= 0 && !it.workspace.pauseAfterDraft })
        assertTrue(Batch.prompts(ws, listOf("one", ""), Random(1)).notes.any { "at least" in it })
        assertEquals(5, Batch.prompts(ws, List(7) { "p$it" }).items.size)
    }

    @Test fun seedSweepCountsUpFromTheWorkspaceSeed() {
        val p = Batch.seeds(ws.copy(gen = ws.gen.copy(seed = "404")), 4)
        assertEquals(listOf("404", "405", "406", "407"), p.items.map { it.workspace.gen.seed })
        assertEquals(5, Batch.seeds(ws, 9, Random(2)).items.size)
        val r = Batch.seeds(ws, 2, Random(2)).items.map { it.workspace.gen.seed.toLong() }
        assertEquals(r[0] + 1, r[1])
    }

    @Test fun byobSplitsFencedAndBareBlocks() {
        val fenced = "Here you go\n```json\n{\"test_label\":\"A\",\"prompt\":\"rock {loud}\"}\n```\ntext\n```json\n{\"prompt\":\"jazz\",\"seed\":7,\"engine\":{\"threads\":8}}\n```"
        val p = Batch.byob(ws, fenced, Random(3))
        assertEquals(2, p.items.size)
        assertEquals("A", p.items[0].label)
        assertEquals("rock {loud}", p.items[0].workspace.prompt)
        assertEquals("7", p.items[1].workspace.gen.seed)
        assertTrue(p.notes.any { "engine fields skipped" in it })
        val bare = "{\"prompt\":\"a \\\"}\\\" b\"} junk {\"prompt\":\"c\"} {not json"
        assertEquals(listOf("{\"prompt\":\"a \\\"}\\\" b\"}", "{\"prompt\":\"c\"}"), Batch.splitBlocks(bare))
        assertFalse(Batch.byob(ws, "{\"prompt\":\"solo\"}").items.size >= Batch.MIN)
    }
}
