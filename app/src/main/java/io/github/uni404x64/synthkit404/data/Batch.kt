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

    /** [flashLock]: this song's own "Keep my description", for the Flash lock test; null = the Tune setting. */
    data class Item(val label: String, val workspace: Workspace, val flashLock: Boolean? = null, val freshEngine: Boolean? = null)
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
     * Is the second song worse because of the first? The same song and seed
     * three times: on a new engine, on that engine again, and on a new one.
     * All three must have the same fingerprint (Library, Details). If only the
     * middle one differs, the engine carried something over.
     */
    fun repeatTest(ws: Workspace, rnd: Random = Random.Default): Plan {
        val seed = fixedSeed(ws, rnd)
        val name = ws.title.trim().ifEmpty { "Repeat test" }.take(60)
        val w = ws.copy(gen = ws.gen.copy(seed = seed.toString()))
        return Plan(listOf("1 new engine" to true, "2 same engine" to false, "3 new engine" to true).map { (label, fresh) ->
            Item(label, unattended(w.copy(title = "$name $label")), freshEngine = fresh)
        }, emptyList())
    }

    /**
     * Flash: the current song on two seeds, each once with the description kept
     * as written and once with Flash's own rewrite. The order inside a pair is
     * shuffled and the names don't say which is which, so it can be judged by
     * ear; the Library's Details show it afterwards.
     */
    fun lockTest(ws: Workspace, rnd: Random = Random.Default): Plan {
        val seed = fixedSeed(ws, rnd)
        val name = ws.title.trim().ifEmpty { "Lock test" }.take(60)
        val items = (0 until 2).flatMap { pair ->
            val w = ws.copy(gen = ws.gen.copy(seed = (seed + pair).toString()))
            val first = rnd.nextBoolean()
            listOf("A" to first, "B" to !first).map { (letter, lock) ->
                Item("Pair ${pair + 1}$letter", unattended(w.copy(title = "$name ${pair + 1}$letter")), lock)
            }
        }
        val notes = if (io.github.uni404x64.synthkit404.engine.FlashEngine.lockCaption(ws.toRequest().copy(flashLock = true), EngineSettings())) emptyList()
        else listOf("The description is too short to keep as written, so each pair would come out the same. Add instruments and a voice")
        return Plan(items, notes)
    }

    /**
     * Each ```json block (or each top-level {...} when there are no fences)
     * is one song on a blank slate. Engine fields are not applied in a batch:
     * every song renders on the engine settings in use when it was queued.
     * [flash]: the settings in use while Flash is the engine, for its own rules.
     */
    fun byob(ws: Workspace, raw: String, rnd: Random = Random.Default, flash: EngineSettings? = null): Plan {
        val notes = mutableListOf<String>()
        val blocks = splitBlocks(raw)
        if (blocks.size > MAX) notes += "Only the first $MAX blocks are queued (found ${blocks.size})"
        val items = mutableListOf<Item>()
        blocks.take(MAX).forEachIndexed { i, text ->
            val obj = runCatching { Byob.parse(text) }.getOrNull()
            if (obj == null) { notes += "Block ${i + 1}: not valid JSON, skipped"; return@forEachIndexed }
            val engineKeys = obj.keys.filter { EngineByob.norm(it).let { k -> k == "engine" || k in EngineByob.ENGINE_KEYS } }
            if (engineKeys.isNotEmpty()) notes += "Block ${i + 1}: engine fields skipped in a batch (${engineKeys.joinToString()})"
            val block = JsonObject(obj - engineKeys.toSet())
            val flashSong = if (flash != null) FlashByob.apply(block, ws, includeSettings = false) else null
            val song = flashSong?.song ?: Byob.apply(block, ws, includeSettings = false)
            if (song.applied.isEmpty()) { notes += "Block ${i + 1}: nothing usable, skipped"; return@forEachIndexed }
            val w = song.workspace
            if (flash != null) FlashByob.check(w, flash, flashSong?.avoid.orEmpty()).forEach { notes += "Block ${i + 1}: $it" }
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
