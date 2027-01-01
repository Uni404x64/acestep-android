package io.github.uni404x64.synthkit404.models

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull

/**
 * "+ Add model": read what someone pasted (often a whole chatbot answer),
 * work out which Hugging Face repo or files it means, and pick one file per
 * engine slot for this phone. Pure Kotlin (no Android, no network): the
 * network side hands in the JSON it fetched and the GGUF architectures it
 * probed, so all of this is unit tested with recorded answers.
 */
object AddModel {

    // ---- What was pasted -----------------------------------------------------------------------

    sealed interface Paste {
        /** Two or more direct .gguf links; [repo] when they all come from one huggingface.co repo. */
        data class Files(val urls: List<String>, val repo: String?) : Paste
        /** A Hugging Face repo, maybe with the quant the AI picked. */
        data class Repo(val repo: String, val quant: String?) : Paste
        /** One direct .gguf link. */
        data class File(val url: String, val repo: String?) : Paste
        data object Nothing : Paste
    }

    private val URL = Regex("""https://[^\s<>"'`)\]]+""")
    private val HF_URL = Regex("""^https://(?:www\.)?huggingface\.co/([A-Za-z0-9][\w.-]*)/([\w.-]+)(?:[/?#].*)?$""")
    private val REPO_SEG_RESERVED = setOf("api", "datasets", "spaces", "models", "docs", "blog", "settings", "organizations", "collections")
    private val QUANT = Regex("""(?<![A-Za-z0-9])@?((?:I?Q\d+(?:_[0-9KSMLXS]+)*)|BF16|F16|F32)(?![A-Za-z0-9])""", RegexOption.IGNORE_CASE)
    private val BARE = Regex("""^[\s`*>"'-]*([A-Za-z0-9][\w.-]{0,95})/([\w.-]{1,95})(?:\s*@\s*([A-Za-z0-9_]+))?[\s`*."']*$""")

    /** The repo ("owner/name") of a huggingface.co link, or null. */
    fun hfRepo(url: String): String? {
        val m = HF_URL.find(url.trimEnd('.', ',', ';', ':')) ?: return null
        val owner = m.groupValues[1]
        if (owner.lowercase() in REPO_SEG_RESERVED) return null
        return "$owner/${m.groupValues[2]}"
    }

    private fun quantOn(line: String): String? {
        // "@Q8_0" wins over a stray token; never read words like CPU/GPU as quants.
        Regex("""@\s*((?:I?Q\d+(?:_[0-9KSMLXS]+)*)|BF16|F16|F32)""", RegexOption.IGNORE_CASE).find(line)?.let { return it.groupValues[1].uppercase() }
        return QUANT.find(line.replace(URL, " "))?.groupValues?.get(1)?.uppercase()
    }

    private val PROSE = setOf("and", "or", "cpu", "gpu", "npu", "ram", "rom", "dsp", "tpu", "with", "without", "on", "off", "yes", "no", "input", "output", "read", "write")

    private fun looksLikeProse(owner: String, name: String): Boolean {
        val o = owner.lowercase(); val n = name.lowercase()
        if (o in PROSE || n in PROSE) return true
        // Two short all-caps words ("TTS/STT", "LM/DiT") read as acronyms, not a repo.
        return owner.length <= 5 && name.length <= 5 && owner.none { it.isLowerCase() } && name.none { it.isLowerCase() }
    }

    private fun isGgufLink(u: String) = u.substringBefore('?').substringBefore('#').lowercase()
        .let { it.endsWith(".gguf") || GgufInfo.isHissyName(it) }

    private val DECOR = Regex("""^[\s>*_`"'“”‘’•·-]*(?:\d+[.)]\s+)?[\s*_`"'“”‘’]*|[\s*_`"'“”‘’.!,;:]*$""")

    /** A line with its markdown and quote decoration (bullets, bold, backticks, quotes) removed. */
    private fun clean(line: String) = line.replace(DECOR, "").replace("**", "").replace("`", "").trim()

    /** owner/repo, owner/repo @QUANT, or a repo link (+ @QUANT) that is the whole line. */
    private fun repoLine(raw: String): Paste.Repo? {
        val line = clean(raw)
        if (line.isEmpty()) return null
        val link = Regex("""^(https://\S+?)(?:\s*@?\s*((?:I?Q\d+(?:_[0-9KSMLX]+)*)|BF16|F16|F32))?$""", RegexOption.IGNORE_CASE).find(line)
        if (link != null) {
            val u = link.groupValues[1]
            if (isGgufLink(u)) return null
            val repo = hfRepo(u) ?: return null
            return Paste.Repo(repo, link.groupValues[2].takeIf { it.isNotBlank() }?.uppercase() ?: quantOn(line))
        }
        val m = BARE.find(line) ?: return null
        val owner = m.groupValues[1]; val name = m.groupValues[2].trimEnd('.')
        if (owner.lowercase() in REPO_SEG_RESERVED || owner.all { it.isDigit() } || name.all { it.isDigit() }) return null
        if (looksLikeProse(owner, name)) return null
        val q = m.groupValues[3].takeIf { it.isNotBlank() }?.uppercase()?.takeIf { QUANT.matches(it) }
        return Paste.Repo("$owner/$name", q)
    }

    /**
     * The AI's last word wins: scanning up from the bottom, the first line
     * that is just a repo (owner/repo, @QUANT, or its link) is the answer,
     * past a few short sign-off lines like "Enjoy!". A line with any other
     * link stops the scan, so pasted .gguf links keep their place.
     */
    private fun lastRepoLine(text: String): Paste.Repo? {
        var skipped = 0
        for (raw in text.lines().asReversed()) {
            if (raw.isBlank()) continue
            repoLine(raw)?.let { return it }
            if (URL.containsMatchIn(raw) || ++skipped > 3) return null
        }
        return null
    }

    /**
     * Everything the paste could mean, best first: the answer, then the other
     * repos it names (tried in turn when the answer has no usable GGUFs).
     */
    fun parseAll(text: String): List<Paste> {
        val first = lastRepoLine(text) ?: parseOrder(text)
        if (first == Paste.Nothing) return listOf(first)
        val chosen = when (first) { is Paste.Repo -> first.repo; is Paste.Files -> first.repo; is Paste.File -> first.repo; else -> null }
        val others = LinkedHashSet<String>()
        for (raw in text.lines()) {
            repoLine(raw)?.let { others += it.repo }
            URL.findAll(raw).mapNotNull { hfRepo(it.value) }.forEach { others += it }
        }
        chosen?.let { others.remove(it) }
        return listOf(first) + others.take(3).map { Paste.Repo(it, null) }
    }

    fun parse(text: String): Paste = parseAll(text).first()

    /**
     * Strict order: (1) two or more .gguf links; (2) a huggingface.co repo
     * link, with @QUANT or a quant token on the same line; (3) one .gguf
     * link; (4) a bare owner/repo alone on its own line.
     */
    private fun parseOrder(text: String): Paste {
        val urls = URL.findAll(text).map { it.value.trimEnd('.', ',', ';', ':', '!', '?') }.toList()
        val ggufs = urls.filter(::isGgufLink).distinct()
        if (ggufs.size >= 2) {
            val repos = ggufs.map { hfRepo(it) }.toSet()
            return Paste.Files(ggufs, repos.singleOrNull())
        }
        for (line in text.lines()) {
            val repoUrl = URL.findAll(line).map { it.value }.firstOrNull { !isGgufLink(it) && hfRepo(it) != null } ?: continue
            return Paste.Repo(hfRepo(repoUrl)!!, quantOn(line))
        }
        if (ggufs.size == 1) return Paste.File(ggufs[0], hfRepo(ggufs[0]))
        for (line in text.lines().asReversed()) {
            val m = BARE.find(line) ?: continue
            val owner = m.groupValues[1]; val name = m.groupValues[2].trimEnd('.')
            if (owner.lowercase() in REPO_SEG_RESERVED || owner.all { it.isDigit() } || name.all { it.isDigit() }) continue
            // Prose like "CPU/GPU" or "and/or" on a line of its own isn't a repo.
            if (looksLikeProse(owner, name)) continue
            val q = m.groupValues[3].takeIf { it.isNotBlank() }?.uppercase()?.takeIf { QUANT.matches(it) }
            return Paste.Repo("$owner/$name", q)
        }
        return Paste.Nothing
    }

    // ---- Quants and tiers ----------------------------------------------------------------------

    /** Quality order, best first. */
    private val ORDER = listOf("F32", "BF16", "F16", "Q8_0", "Q6_K", "Q5_K_M", "Q5_K_S", "Q5_1", "Q5_0",
        "Q4_K_M", "Q4_K_S", "Q4_1", "Q4_0", "IQ4_NL", "IQ4_XS", "Q3_K_L", "Q3_K_M", "Q3_K_S", "IQ3_M", "IQ3_XS", "Q2_K", "IQ2_M")

    /** Lower = better quality. Unknown quants sit between Q4 and Q3. */
    fun qualityRank(quant: String): Int = ORDER.indexOf(quant.uppercase()).let { if (it < 0) ORDER.indexOf("IQ4_XS") else it }

    private val FILE_QUANT = Regex("""[-_.]((?:I?Q\d+(?:_[0-9KSMLX]+)*)|BF16|F16|F32)\.gguf$""", RegexOption.IGNORE_CASE)

    /** "x-Q8_0.gguf", "x.Q8_0.gguf" or "x_Q8_0.gguf" -> "Q8_0"; null when the name has no quant. */
    fun quantOf(fileName: String): String? = FILE_QUANT.find(fileName.substringAfterLast('/'))?.groupValues?.get(1)?.uppercase()

    /** The tier a phone of [ramGb] aims for when the paste named none. Never Q5 on a 12 GB+ phone. */
    fun targetFor(ramGb: Int): String = when {
        ramGb >= 12 -> "Q8_0"
        ramGb >= 8 -> "Q6_K"
        else -> "Q5_K_M"
    }

    data class Candidate(val path: String, val size: Long, val sha256: String?, val url: String) {
        val name: String get() = path.substringAfterLast('/')
        val quant: String? get() = quantOf(name)
    }

    /**
     * One file for a slot: the only file; the asked-for quant; else the best
     * quality at or below the target; else (only bigger ones exist, like a
     * native F32 decoder) the smallest of those.
     */
    fun pickTier(files: List<Candidate>, requested: String?, ramGb: Int): Candidate? {
        if (files.isEmpty()) return null
        if (files.size == 1) return files[0]
        requested?.let { q -> files.firstOrNull { it.quant.equals(q, ignoreCase = true) }?.let { return it } }
        val target = qualityRank(requested ?: targetFor(ramGb))
        val ranked = files.sortedWith(compareBy({ qualityRank(it.quant ?: "") }, { it.size }))
        return ranked.firstOrNull { qualityRank(it.quant ?: "") >= target } ?: ranked.last()
    }

    // ---- Engines and slots ---------------------------------------------------------------------

    enum class Engine(val id: String, val label: String) {
        ACESTEP("acestep", "ACE-Step 1.5"), ACEMUSIC("acemusic", "ACE Music Flash")
    }

    /** One place a file goes: engine + role ("text_encoder", "lm", "dit", "vae" / "lm", "dit", "decoder"). */
    data class Slot(val engine: Engine, val role: String) {
        val label: String get() = when (role) {
            "text_encoder" -> "Text encoder"
            "lm" -> "Language model"
            "dit" -> "DiT (music)"
            "vae" -> "VAE (audio decoder)"
            "decoder" -> "Audio decoder"
            "hissyfilter" -> "De-hiss filter (optional)"
            else -> role
        }
    }

    /** Slot of a file from its GGUF general.architecture, as both servers sort files. */
    fun slotOf(arch: String?): Slot? = when (arch) {
        "acestep-text-enc" -> Slot(Engine.ACESTEP, "text_encoder")
        "acestep-lm" -> Slot(Engine.ACESTEP, "lm")
        "acestep-dit" -> Slot(Engine.ACESTEP, "dit")
        "acestep-vae" -> Slot(Engine.ACESTEP, "vae")
        "acemusic-lm" -> Slot(Engine.ACEMUSIC, "lm")
        "acemusic-dit" -> Slot(Engine.ACEMUSIC, "dit")
        "acemusic-decoder" -> Slot(Engine.ACEMUSIC, "decoder")
        GgufInfo.HISSY_ARCH -> Slot(Engine.ACEMUSIC, "hissyfilter")
        else -> null
    }

    /** Flash's optional slots: filled when a repo carries them, never missing. */
    val OPTIONAL: Map<Engine, List<String>> = mapOf(Engine.ACEMUSIC to listOf("hissyfilter"))

    /** Display order of a plan's picks: the required slots, then the optional ones. */
    fun order(engine: Engine, role: String): Int =
        (REQUIRED.getValue(engine) + OPTIONAL[engine].orEmpty()).indexOf(role).let { if (it < 0) 99 else it }

    val REQUIRED: Map<Engine, List<String>> = mapOf(
        Engine.ACESTEP to listOf("text_encoder", "lm", "dit", "vae"),
        Engine.ACEMUSIC to listOf("lm", "dit", "decoder"),
    )

    /** Built-in MIT files that fill an ACE-Step slot a repo doesn't carry (the Fast pack's). */
    val BUILTIN_FILL: Map<String, String> = mapOf(
        "text_encoder" to "Qwen3-Embedding-0.6B-Q8_0.gguf",
        "lm" to "acestep-5Hz-lm-0.6B-Q8_0.gguf",
        "vae" to "vae-BF16.gguf",
    )

    // ---- Hugging Face answers ------------------------------------------------------------------

    data class RepoInfo(val license: String, val gated: Boolean)

    private val json = Json { ignoreUnknownKeys = true }

    /** GET /api/models/{repo}: license from the card, and whether it's gated. */
    fun parseRepoInfo(body: String): RepoInfo {
        val o = json.parseToJsonElement(body).jsonObject
        val card = o["cardData"] as? JsonObject
        fun s(x: JsonObject?, k: String) = (x?.get(k) as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        val license = s(card, "license_name") ?: s(card, "license")
            ?: ((o["tags"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                ?.firstOrNull { it.startsWith("license:") }?.removePrefix("license:"))
            ?: "See repo"
        val g = o["gated"] as? JsonPrimitive
        val gated = when {
            g == null -> false
            g.booleanOrNull != null -> g.booleanOrNull!!
            else -> g.contentOrNull.let { it != null && it != "false" }
        }
        return RepoInfo(license, gated)
    }

    data class TreeFile(val path: String, val size: Long, val sha256: String?)

    /** GET /api/models/{repo}/tree/main?recursive=true: every file, with LFS size and SHA-256. */
    fun parseTree(body: String): List<TreeFile> =
        (json.parseToJsonElement(body) as? JsonArray).orEmpty().mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            if ((o["type"] as? JsonPrimitive)?.contentOrNull != "file") return@mapNotNull null
            val path = (o["path"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            val lfs = o["lfs"] as? JsonObject
            TreeFile(
                path,
                (lfs?.get("size") as? JsonPrimitive)?.longOrNull ?: (o["size"] as? JsonPrimitive)?.longOrNull ?: 0L,
                (lfs?.get("oid") as? JsonPrimitive)?.contentOrNull,
            )
        }

    fun resolveUrl(repo: String, path: String) = "https://huggingface.co/$repo/resolve/main/" +
        path.split('/').joinToString("/") { java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20") }

    /** Where "License" opens: the repo's LICENSE file when it has one, else the repo page. */
    fun licenseUrl(repo: String, tree: List<TreeFile>): String {
        val lic = tree.map { it.path }.firstOrNull { it.substringAfterLast('/').uppercase().let { n -> n == "LICENSE" || n.startsWith("LICENSE.") } && !it.contains('/') }
        return if (lic != null) "https://huggingface.co/$repo/blob/main/$lic" else "https://huggingface.co/$repo"
    }

    // ---- The plan --------------------------------------------------------------------------------

    data class Pick(
        val slot: Slot,
        val file: Candidate,
        /** The name it gets in the model folder (owner--name on a clash). */
        val localName: String,
        /** Already in the model folder: nothing to download. */
        val present: Boolean,
        /** Comes from the built-in MIT repo to complete an ACE-Step set. */
        val builtin: Boolean = false,
    )

    data class Plan(
        val title: String,
        val repo: String?,
        val engine: Engine,
        val picks: List<Pick>,
        /** Every usable file per slot, for Pick files myself. */
        val choices: Map<Slot, List<Candidate>>,
        val license: String,
        val licenseUrl: String?,
        /** Slots nothing fills (Flash: the repo lacks it and the phone has none). */
        val missing: List<Slot>,
        val requestedQuant: String?,
    ) {
        val toDownload: List<Pick> get() = picks.filter { !it.present }
        val downloadBytes: Long get() = toDownload.sumOf { it.file.size }
        /** "Q8_0 (6.0 GB)": the tier of the main file(s) this plan picked. */
        val tierLabel: String get() = picks.filter { !it.builtin }.mapNotNull { it.file.quant }.distinct().joinToString(" / ").ifBlank { "As named" }
    }

    sealed interface Failure {
        data object NotFound : Failure
        data object Gated : Failure
        data object NoGguf : Failure
        data object WrongEngine : Failure
        data object Offline : Failure
        data object NothingPasted : Failure
        data class Other(val message: String) : Failure
    }

    fun message(f: Failure): String = when (f) {
        Failure.NotFound -> "Can't find that one. Check the name. It might also be private."
        Failure.Gated -> "That model is gated on Hugging Face. SynthKit can't sign in to accept gated repos."
        Failure.NoGguf -> "That repo has no GGUF files, so SynthKit can't use it."
        Failure.WrongEngine -> "Those files aren't for ACE-Step or ACE Music Flash."
        Failure.Offline -> "No connection. Try again when you're online."
        Failure.NothingPasted -> "Paste a Hugging Face repo (owner/repo), its link, or .gguf links."
        is Failure.Other -> f.message
    }

    /**
     * Build the plan from probed files. [arch] maps a candidate's path to its
     * GGUF architecture (null when the probe failed: the file is skipped).
     * [local] is name -> size for files already in the model folder;
     * [localSlots] the slots of those files (by GGUF), so a part the phone
     * already has isn't asked for.
     */
    fun plan(
        title: String,
        repo: String?,
        candidates: List<Candidate>,
        arch: Map<String, String?>,
        requestedQuant: String?,
        explicit: Boolean,
        ramGb: Int,
        local: Map<String, Long>,
        localSlots: Set<Slot>,
        license: String,
        licenseUrl: String?,
    ): Result<Plan> {
        if (candidates.isEmpty()) return Result.failure(FailureException(Failure.NoGguf))
        val bySlot = candidates.mapNotNull { c -> slotOf(arch[c.path])?.let { it to c } }
            .groupBy({ it.first }, { it.second })
        if (bySlot.isEmpty()) return Result.failure(FailureException(Failure.WrongEngine))
        // The engine with the most slots covered; ties go to ACE-Step.
        val engine = Engine.entries.maxByOrNull { e -> bySlot.keys.count { it.engine == e } * 2 + if (e == Engine.ACESTEP) 1 else 0 }!!
        val choices = bySlot.filterKeys { it.engine == engine }
        val owner = repo?.substringBefore('/')
        val picks = mutableListOf<Pick>()
        for ((slot, files) in choices) {
            val chosen = if (explicit) files else listOfNotNull(pickTier(files, requestedQuant, ramGb))
            for (f in chosen) picks += pickFor(slot, f, owner, local)
        }
        val missing = mutableListOf<Slot>()
        for (role in REQUIRED.getValue(engine)) {
            val slot = Slot(engine, role)
            if (slot in choices || slot in localSlots) continue
            val fill = if (engine == Engine.ACESTEP) BUILTIN_FILL[role] else null
            if (fill != null) {
                val c = Candidate(fill, 0L, null, ModelCatalog.downloadUrl(fill))
                picks += Pick(slot, c, fill, fill in local, builtin = true)
            } else missing += slot
        }
        return Result.success(Plan(title, repo, engine, picks.sortedBy { order(engine, it.slot.role) },
            choices, license, licenseUrl, missing, requestedQuant))
    }

    /** Same name already here with another size or SHA: save it as owner--name instead. */
    fun pickFor(slot: Slot, f: Candidate, owner: String?, local: Map<String, Long>): Pick {
        val have = local[f.name]
        val same = have != null && (f.size <= 0 || have == f.size)
        val name = if (have != null && !same && owner != null) "$owner--${f.name}" else f.name
        return Pick(slot, f, name, same || (name != f.name && local[name]?.let { f.size <= 0 || it == f.size } == true))
    }

    /** Swap one slot's file (Pick files myself). */
    fun Plan.withChoice(slot: Slot, f: Candidate, local: Map<String, Long>): Plan =
        copy(picks = picks.filterNot { it.slot == slot } + pickFor(slot, f, repo?.substringBefore('/'), local))
            .let { p -> p.copy(picks = p.picks.sortedBy { order(engine, it.slot.role) }) }

    class FailureException(val failure: Failure) : Exception(message(failure))

    // ---- sources.json ------------------------------------------------------------------------

    data class Source(val id: String, val title: String, val repo: String?, val engine: String,
                      val files: List<Pair<String, String>>, val license: String, val addedAt: Long)

    const val SOURCES_FILE = "sources.json"

    fun sourcesToJson(list: List<Source>): String = kotlinx.serialization.json.buildJsonObject {
        put("version", JsonPrimitive(1))
        put("sources", JsonArray(list.map { s ->
            kotlinx.serialization.json.buildJsonObject {
                put("id", JsonPrimitive(s.id)); put("title", JsonPrimitive(s.title))
                put("repo", JsonPrimitive(s.repo)); put("engine", JsonPrimitive(s.engine))
                put("license", JsonPrimitive(s.license)); put("added_at", JsonPrimitive(s.addedAt))
                put("files", JsonArray(s.files.map { (role, name) ->
                    kotlinx.serialization.json.buildJsonObject { put("role", JsonPrimitive(role)); put("name", JsonPrimitive(name)) }
                }))
            }
        }))
    }.toString()

    /** Unreadable or missing = no sources; never throws. */
    fun sourcesFromJson(text: String?): List<Source> = runCatching {
        val arr = json.parseToJsonElement(text ?: return emptyList()).jsonObject["sources"] as? JsonArray ?: return emptyList()
        arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            fun s(k: String) = (o[k] as? JsonPrimitive)?.contentOrNull
            Source(
                id = s("id") ?: return@mapNotNull null, title = s("title").orEmpty(), repo = s("repo"),
                engine = s("engine") ?: "acestep",
                files = (o["files"] as? JsonArray).orEmpty().mapNotNull { f ->
                    val fo = f as? JsonObject ?: return@mapNotNull null
                    val r = (fo["role"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
                    val n = (fo["name"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
                    r to n
                },
                license = s("license") ?: "See repo",
                addedAt = (o["added_at"] as? JsonPrimitive)?.longOrNull ?: 0L,
            )
        }
    }.getOrDefault(emptyList())

    /**
     * The prompt for Ask an AI, with this phone's real numbers, for the engine
     * picked in Settings only (naming both made bots answer with ACE-Step repos
     * to someone shopping for Flash). The answer ends in a fenced block: one tap
     * copies it, and the paste box reads the repo line inside it.
     */
    fun aiPrompt(chip: String, ramGb: Int, accel: String, freeGb: Int, flash: Boolean = false): String {
        val engine = if (flash) {
            "I use its ACE Music Flash engine (acemusic.cpp), so I need GGUFs converted for acemusic.cpp: its LM, DiT and audio decoder " +
                "(the De-hiss filter is optional). Only recommend acemusic.cpp GGUFs; ACE-Step 1.5 / acestep.cpp models don't run on this engine."
        } else {
            "I use its ACE-Step 1.5 engine (acestep.cpp), so I need split GGUFs converted for acestep.cpp. " +
                "Only recommend acestep.cpp GGUFs; ACE Music Flash / acemusic.cpp models don't run on this engine."
        }
        return """
I make music offline on my Android phone with SynthKit 404.
My phone: $chip, $ramGb GB RAM, $accel, $freeGb GB free storage.
$engine
Search Hugging Face for the best compatible GGUF repo for my phone. Tell me in one sentence what it's good at and what its license allows, then pick the best quality tier (e.g. Q8_0, Q6_K, Q5_K_M) that fits my phone's RAM and storage.
End your answer with ONE fenced code block (three backticks) holding ONLY the repo and chosen quant as `owner/repo @QUANT`, or the exact `https://...gguf` file links one per line, so I can copy it in one tap and paste it straight into the app. Nothing else goes in that block.
""".trim()
    }
}
