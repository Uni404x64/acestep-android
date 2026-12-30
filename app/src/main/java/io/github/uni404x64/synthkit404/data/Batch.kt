package io.github.uni404x64.synthkit404.data

import kotlinx.serialization.json.JsonObject
import kotlin.random.Random

/**
 * Multi-song queue: turn one workspace into 2-5 workspaces that render one
 * after another with nobody watching. Pure, so the planner is unit-tested.
 * Every item gets a fixed seed up front, so the Library shows which seed
 * made which song and any of them can be redone.
 */
object Batch {
    const val MIN = 2
    const val MAX = 5

    data class Item(val label: String, val workspace: Workspace)
    data class Plan(val items: List<Item>, val notes: List<String>)

    private fun unattended(ws: Workspace) = ws.copy(pauseAfterDraft = false)

    private fun fixedSeed(ws: Workspace, rnd: Random): Long =
        ws.gen.seed.trim().toLongOrNull()?.takeIf { it >= 0 } ?: rnd.nextLong(0, Int.MAX_VALUE.toLong())

    /** Same settings, a different description per song; blank lines are skipped. */
    fun prompts(ws: Workspace, prompts: List<String>, rnd: Random = Random.Default): Plan {
        val list = prompts.map { it.trim() }.filter { it.isNotEmpty() }
        val notes = mutableListOf<String>()
        if (list.size > MAX) notes += "Only the first $MAX prompts are queued"
        val items = list.take(MAX).mapIndexed { i, p ->
            val seed = fixedSeed(ws, rnd)
            Item("Prompt ${i + 1}: ${p.take(40)}", unattended(ws.copy(prompt = p, gen = ws.gen.copy(seed = seed.toString()))))
        }
        if (items.size < MIN) notes += "Write at least $MIN prompts"
        return Plan(items, notes)
    }

    /** One song, [count] seeds in a row from the workspace seed (or a random start). */
    fun seeds(ws: Workspace, count: Int, rnd: Random = Random.Default): Plan {
        val n = count.coerceIn(MIN, MAX)
        val base = fixedSeed(ws, rnd)
        val items = (0 until n).map { i ->
            val seed = base + i
            Item("Seed $seed", unattended(ws.copy(gen = ws.gen.copy(seed = seed.toString()))))
        }
        return Plan(items, emptyList())
    }

    /**
     * Each ```json block (or each top-level {...} when there are no fences)
     * is one song on a blank slate. Engine fields are not applied in a batch:
     * every song renders on the engine settings in use when it was queued.
     */
    fun byob(ws: Workspace, raw: String, rnd: Random = Random.Default): Plan {
        val notes = mutableListOf<String>()
        val blocks = splitBlocks(raw)
        if (blocks.size > MAX) notes += "Only the first $MAX blocks are queued (found ${blocks.size})"
        val items = mutableListOf<Item>()
        blocks.take(MAX).forEachIndexed { i, text ->
            val obj = runCatching { Byob.parse(text) }.getOrNull()
            if (obj == null) { notes += "Block ${i + 1}: not valid JSON, skipped"; return@forEachIndexed }
            val engineKeys = obj.keys.filter { EngineByob.norm(it).let { k -> k == "engine" || k in EngineByob.ENGINE_KEYS } }
            if (engineKeys.isNotEmpty()) notes += "Block ${i + 1}: engine fields skipped in a batch (${engineKeys.joinToString()})"
            val song = Byob.apply(JsonObject(obj - engineKeys.toSet()), ws, includeSettings = false)
            if (song.applied.isEmpty()) { notes += "Block ${i + 1}: nothing usable, skipped"; return@forEachIndexed }
            val w = song.workspace
            val seed = fixedSeed(w, rnd)
            val label = EngineByob.label(obj) ?: w.prompt.take(40).ifBlank { "Block ${i + 1}" }
            items += Item(label, unattended(w.copy(gen = w.gen.copy(seed = seed.toString()))))
        }
        if (items.size < MIN && blocks.size < MIN) notes += "Paste at least $MIN blocks (found ${blocks.size})"
        return Plan(items, notes)
    }

    private val FENCED = Regex("```[a-zA-Z]*\\s*\\n?(.*?)```", RegexOption.DOT_MATCHES_ALL)

    /** Fenced blocks first; else balanced top-level objects, minding strings. */
    fun splitBlocks(raw: String): List<String> {
        val fenced = FENCED.findAll(raw).map { it.groupValues[1].trim() }.filter { '{' in it }.toList()
        // A fence may hold one object or an array of them: each object is a track.
        if (fenced.isNotEmpty()) return fenced.flatMap { f -> objects(f).ifEmpty { listOf(f) } }
        return objects(raw)
    }

    /** Balanced top-level {...} objects, minding strings. */
    private fun objects(raw: String): List<String> {
        val out = mutableListOf<String>()
        var depth = 0; var start = -1; var inStr = false; var esc = false
        raw.forEachIndexed { i, c ->
            if (inStr) {
                if (esc) esc = false else if (c == '\\') esc = true else if (c == '"') inStr = false
                return@forEachIndexed
            }
            when (c) {
                '"' -> if (depth > 0) inStr = true
                '{' -> { if (depth == 0) start = i; depth++ }
                '}' -> if (depth > 0) { depth--; if (depth == 0 && start >= 0) { out += raw.substring(start, i + 1); start = -1 } }
            }
        }
        return out
    }
}
