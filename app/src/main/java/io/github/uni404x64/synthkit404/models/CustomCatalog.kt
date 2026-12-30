package io.github.uni404x64.synthkit404.models

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

/**
 * The person's own catalog.json, read from the model folder and merged over
 * the built-in catalog by entry id. Pure Kotlin (no Android) so it's unit
 * tested.
 *
 * - A new id adds an entry under its engine / group / variant.
 * - A built-in id (a built-in file's name without ".gguf") overrides that
 *   file's url, filename, size, sha256, license label or recommended flag;
 *   "disabled": true hides it. Nothing is deleted.
 * - "packs" are download bundles of entry ids (custom or built-in).
 *
 * Any error makes the whole file count as absent: the app falls back to the
 * built-in catalog and shows the error with its line or field.
 */
object CustomCatalog {
    const val FILE_NAME = "catalog.json"
    const val SCHEMA_VERSION = 1

    /** Engine ids as EngineSettings.engineType has them, and the roles each one loads. */
    val ENGINES: Map<String, Set<String>> = mapOf(
        "acestep" to setOf("text_encoder", "lm", "dit", "vae"),
        "acemusic" to setOf("lm", "dit", "decoder"),
    )

    data class Entry(
        val id: String,
        val engine: String = "",
        val role: String = "",
        val group: String = "",
        val variant: String = "",
        val quant: String = "",
        val filename: String = "",
        /** null = local only: sideload the file into the model folder. */
        val url: String? = null,
        val sizeBytes: Long? = null,
        val sha256: String? = null,
        val licenseLabel: String = "Custom",
        val recommended: Boolean = false,
        val disabled: Boolean = false,
        /** The JSON carried these keys (an override changes only what it names). */
        val given: Set<String> = emptySet(),
    ) {
        /** The ModelRole for an ACE-Step entry; null for Flash and unknown roles. */
        val aceRole: ModelRole?
            get() = if (engine != "acestep") null else when (role) {
                "text_encoder" -> ModelRole.TEXT_ENCODER
                "lm" -> ModelRole.LM
                "dit" -> ModelRole.DIT
                "vae" -> ModelRole.VAE
                else -> null
            }

        fun toRemote(): RemoteFile = RemoteFile(filename, sizeBytes ?: 0L, sha256, url)
    }

    data class Pack(val id: String, val label: String, val note: String, val entryIds: List<String>)

    data class Catalog(val entries: List<Entry>, val packs: List<Pack>) {
        private val byId = entries.associateBy { it.id }

        /** A built-in file's id is its name without ".gguf". */
        fun builtinId(fileName: String) = fileName.removeSuffix(".gguf")

        fun isDisabled(builtinFile: String): Boolean = byId[builtinId(builtinFile)]?.disabled == true

        /**
         * The file to download and show for a built-in name: null when disabled,
         * the override's fields on top of the live (or built-in) file otherwise.
         */
        fun resolve(builtinFile: String, live: RemoteFile?): RemoteFile? {
            val o = byId[builtinId(builtinFile)] ?: return live
            if (o.disabled) return null
            val base = live ?: RemoteFile(builtinFile, 0L, null)
            return base.copy(
                name = if ("filename" in o.given) o.filename else base.name,
                size = if ("size_bytes" in o.given) (o.sizeBytes ?: 0L) else base.size,
                sha256 = if ("sha256" in o.given) o.sha256 else base.sha256,
                url = if ("url" in o.given) o.url else base.url,
            )
        }

        fun overrideFor(builtinFile: String): Entry? = byId[builtinId(builtinFile)]?.takeIf { !it.disabled }

        /** Entries that aren't overrides of a built-in file: shown in their own section. */
        fun added(builtinIds: Set<String>): List<Entry> = entries.filter { !it.disabled && it.id !in builtinIds }

        /** The files a pack downloads, in its order. Built-in ids resolve like a catalog row. */
        fun packFiles(pack: Pack, live: List<RemoteFile>?): List<RemoteFile> = pack.entryIds.mapNotNull { id ->
            val e = byId[id]
            // A custom entry with no url is sideload-only: nothing to download.
            if (e != null && e.engine.isNotBlank() && e.filename.isNotBlank()) e.takeIf { it.url != null }?.toRemote()
            else {
                val name = "$id.gguf"
                // Offline or not in the live list: the built-in repo url, size from the download.
                resolve(name, live?.firstOrNull { it.name == name } ?: RemoteFile(name, 0L, null))
            }
        }
    }

    /** What reading catalog.json gave: no file, a catalog, or an error (built-in catalog in use). */
    data class Loaded(val text: String?, val catalog: Catalog?, val error: String?) {
        val present: Boolean get() = text != null
        companion object {
            val NONE = Loaded(null, null, null)
        }
    }

    private val json = Json { isLenient = false }

    /** Every built-in file id, from the variants and their built-in quants. */
    fun builtinIds(live: List<RemoteFile>? = null): Set<String> =
        (ModelVariants.VARIANTS.flatMap { v -> v.fallbackQuants.map { q -> ModelVariants.fileName(v.base, q) } } +
            live.orEmpty().map { it.name }).map { it.removeSuffix(".gguf") }.toSet()

    fun load(text: String?): Loaded {
        if (text == null) return Loaded.NONE
        return when (val r = parse(text)) {
            is Result.Ok -> Loaded(text, r.catalog, null)
            is Result.Bad -> Loaded(text, null, r.message)
        }
    }

    sealed interface Result {
        data class Ok(val catalog: Catalog) : Result
        data class Bad(val message: String) : Result
    }

    private val HEX64 = Regex("^[0-9a-fA-F]{64}$")
    private val ID = Regex("^[A-Za-z0-9._-]{1,120}$")

    /** Parse and check a catalog.json text. The first problem found is reported, with its line or field. */
    fun parse(text: String, builtin: Set<String> = builtinIds()): Result {
        val root = try {
            json.parseToJsonElement(text)
        } catch (t: Throwable) {
            return Result.Bad(syntaxMessage(text, t.message.orEmpty()))
        }
        if (root !is JsonObject) return Result.Bad("The file must be one JSON object: { \"schema_version\": 1, \"entries\": [...] }")
        val ver = root["schema_version"]
        if (ver != null && (ver as? JsonPrimitive)?.longOrNull != SCHEMA_VERSION.toLong()) {
            return Result.Bad("schema_version: must be $SCHEMA_VERSION")
        }
        val entriesEl = root["entries"] ?: return Result.Bad("entries: missing (an array of model entries)")
        if (entriesEl !is JsonArray) return Result.Bad("entries: must be an array")
        val entries = mutableListOf<Entry>()
        val seen = mutableSetOf<String>()
        entriesEl.forEachIndexed { i, el ->
            val at = "entries[$i]"
            val o = el as? JsonObject ?: return Result.Bad("$at: must be an object")
            val id = o.str("id") ?: return Result.Bad("$at.id: missing")
            if (!ID.matches(id)) return Result.Bad("$at.id: use letters, digits, '.', '_' or '-' (\"${id.take(40)}\")")
            if (!seen.add(id)) return Result.Bad("$at.id: \"$id\" is used twice")
            val disabled = o.bool("disabled") ?: return Result.Bad("$at.disabled: must be true or false")
            val recommended = o.bool("recommended") ?: return Result.Bad("$at.recommended: must be true or false")
            val isBuiltin = id in builtin
            val given = o.keys.toSet()

            val url: String? = when (val u = o["url"]) {
                null, is JsonNull -> null
                is JsonPrimitive -> u.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
                else -> return Result.Bad("$at.url: must be a string or null")
            }
            if (url != null && url.startsWith("http://")) {
                return Result.Bad("$at.url: use https://. Android blocks plain http downloads in this app")
            }
            if (url != null && !url.startsWith("https://")) {
                return Result.Bad("$at.url: must start with https://, or be null for a sideloaded file")
            }
            val size: Long? = when (val s = o["size_bytes"]) {
                null, is JsonNull -> null
                is JsonPrimitive -> s.longOrNull?.takeIf { it > 0 } ?: return Result.Bad("$at.size_bytes: must be a whole number above 0, or null")
                else -> return Result.Bad("$at.size_bytes: must be a number or null")
            }
            val sha = when (val h = o["sha256"]) {
                null, is JsonNull -> null
                is JsonPrimitive -> h.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
                else -> return Result.Bad("$at.sha256: must be a string or null")
            }
            if (sha != null && !HEX64.matches(sha)) return Result.Bad("$at.sha256: must be 64 hex characters, or null")

            val filename = o.str("filename").orEmpty()
            if (filename.isNotEmpty() && (!filename.endsWith(".gguf") || filename.contains('/') || filename.contains('\\') ||
                    filename.startsWith(".") || filename.length > 200)) {
                return Result.Bad("$at.filename: a plain file name ending in .gguf (\"${filename.take(60)}\")")
            }
            val engine = o.str("engine").orEmpty()
            val role = o.str("role").orEmpty()
            if (!isBuiltin && !disabled) {
                if (engine.isEmpty()) return Result.Bad("$at.engine: missing (one of ${ENGINES.keys.joinToString()})")
                if (role.isEmpty()) return Result.Bad("$at.role: missing")
                if (filename.isEmpty()) return Result.Bad("$at.filename: missing")
            }
            if (engine.isNotEmpty()) {
                val roles = ENGINES[engine] ?: return Result.Bad("$at.engine: \"$engine\" isn't an engine here (${ENGINES.keys.joinToString()})")
                if (role.isNotEmpty() && role !in roles) return Result.Bad("$at.role: \"$role\" isn't a $engine role (${roles.joinToString()})")
            }
            if (!isBuiltin && disabled && engine.isEmpty()) {
                return Result.Bad("$at.disabled: \"$id\" isn't a built-in entry, so there's nothing to hide")
            }
            val split = ModelVariants.split(filename)
            entries += Entry(
                id = id, engine = engine, role = role,
                group = o.str("group")?.ifBlank { null } ?: "Custom",
                variant = o.str("variant")?.ifBlank { null } ?: (split?.first ?: filename.removeSuffix(".gguf")),
                quant = o.str("quant")?.ifBlank { null } ?: (split?.second ?: ""),
                filename = filename, url = url, sizeBytes = size, sha256 = sha,
                licenseLabel = o.str("license_label")?.ifBlank { null } ?: "Custom",
                recommended = recommended, disabled = disabled, given = given,
            )
        }
        val packs = mutableListOf<Pack>()
        when (val p = root["packs"]) {
            null, is JsonNull -> {}
            is JsonArray -> p.forEachIndexed { i, el ->
                val at = "packs[$i]"
                val o = el as? JsonObject ?: return Result.Bad("$at: must be an object")
                val id = o.str("id") ?: return Result.Bad("$at.id: missing")
                val list = o["entries"] as? JsonArray ?: return Result.Bad("$at.entries: must be an array of entry ids")
                val ids = list.mapIndexed { j, x ->
                    (x as? JsonPrimitive)?.contentOrNull ?: return Result.Bad("$at.entries[$j]: must be an entry id")
                }
                if (ids.isEmpty()) return Result.Bad("$at.entries: empty")
                ids.forEachIndexed { j, ref ->
                    val e = entries.firstOrNull { it.id == ref }
                    if (e == null && ref !in builtin) return Result.Bad("$at.entries[$j]: no entry \"$ref\" in this file or the built-in catalog")
                    if (e?.disabled == true) return Result.Bad("$at.entries[$j]: \"$ref\" is disabled")
                }
                packs += Pack(id, o.str("label")?.ifBlank { null } ?: id, o.str("note").orEmpty(), ids)
            }
            else -> return Result.Bad("packs: must be an array")
        }
        return Result.Ok(Catalog(entries, packs))
    }

    private fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()

    /** Missing = false; a non-boolean returns null so the caller can report it. */
    private fun JsonObject.bool(k: String): Boolean? = when (val v = this[k]) {
        null, is JsonNull -> false
        is JsonPrimitive -> v.booleanOrNull
        else -> null
    }

    /** kotlinx reports "at offset N"; turn that into line and column. */
    internal fun syntaxMessage(text: String, raw: String): String {
        val off = Regex("""offset (\d+)""").find(raw)?.groupValues?.get(1)?.toIntOrNull()
        val first = raw.lineSequence().firstOrNull().orEmpty()
            .replace(Regex("""^Unexpected JSON token at offset \d+:\s*"""), "")
            .take(140)
        if (off == null) return "JSON syntax error: $first"
        val upto = text.take(off.coerceIn(0, text.length))
        val line = upto.count { it == '\n' } + 1
        val col = off - (upto.lastIndexOf('\n') + 1) + 1
        return "JSON syntax error at line $line, column $col: $first"
    }

    /** What Copy template gives when there's no catalog.json yet. Generic placeholders only. */
    val TEMPLATE: String = """
{
  "schema_version": 1,
  "entries": [
    {
      "id": "my-finetune-dit-q8",
      "engine": "acestep",
      "role": "dit",
      "group": "Community",
      "variant": "My fine-tune",
      "quant": "Q8_0",
      "filename": "my-finetune-dit-Q8_0.gguf",
      "url": "https://huggingface.co/owner/repo/resolve/main/model.gguf",
      "size_bytes": null,
      "sha256": null,
      "license_label": "Custom",
      "recommended": false
    },
    {
      "id": "acestep-v15-base-Q4_K_M",
      "disabled": true
    }
  ],
  "packs": [
    {
      "id": "my-pack",
      "label": "My pack",
      "note": "The fine-tune plus the built-in text encoder and VAE",
      "entries": ["my-finetune-dit-q8", "Qwen3-Embedding-0.6B-Q8_0", "vae-BF16"]
    }
  ]
}
""".trimStart()
}
