package io.github.uni404x64.synthkit404.data

import io.github.uni404x64.synthkit404.engine.Backend
import io.github.uni404x64.synthkit404.engine.EngineDefaults
import io.github.uni404x64.synthkit404.engine.EngineEnv
import io.github.uni404x64.synthkit404.engine.VaeDevice
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * Advanced BYOB: the same copy-a-prompt / paste-the-JSON loop as [Byob],
 * for the engine settings the normal one can't touch (backend, threads, VAE
 * device and tiles, NPU precision, planner on/off, debug env...).
 *
 * The bot answers with one block: song fields at the top level, exactly as
 * normal BYOB reads them, plus an "engine" object. Either BYOB box applies
 * both halves, so after the first copy of this prompt everything goes into
 * the normal box. One block per paste; nothing queues or rotates tests.
 * Engine changes take effect on the next render (the engine restarts itself
 * when a launch setting changed).
 */
object EngineByob {

    /** What this phone can actually take, so the prompt and the applier only offer real options. */
    data class Options(
        val backends: List<Backend>,
        val ditModels: List<String> = emptyList(),
        val lmModels: List<String> = emptyList(),
        /** ACE Music Flash GGUFs on the phone, by slot. */
        val flashLm: List<String> = emptyList(),
        val flashDit: List<String> = emptyList(),
        val flashDecoder: List<String> = emptyList(),
        /** Hissyfilter files on the phone: hissyfilter_strength is offered only with one. */
        val flashHissy: List<String> = emptyList(),
        /** Whether this build carries am-server. */
        val flash: Boolean = false,
    )

    class Applied(val settings: EngineSettings, val changed: List<String>, val ignored: List<String>, val label: String?)

    private val pretty = Json { prettyPrint = true }

    private val APPENDIX = """
ADVANCED ENGINE OVERRIDES (the user turned these on for benchmarking; this section overrides the ENGINE GUARDRAIL above):
- Generation fields are allowed at the top level: "inference_steps" (int, 0 = auto), "guidance_scale" (float, 0 = auto; keep auto on turbo), "shift" (float, 0 = auto), "seed" (int, -1 = random; use a FIXED seed like 404 for A/B tests), "audio_format" ("wav" for listening tests, or "mp3"), "lm_temperature", "lm_cfg_scale", "lm_top_p", "lm_top_k".
- "engine": an object with ONLY the engine fields you are changing. Settings stay on the phone between tests: a field set in an earlier test keeps its value until a later block sets it again, so to undo a change set it back explicitly. "reset": true first resets every engine field below to its default, then applies the rest of the object.
- "test_label": a short name for the block, e.g. "T2 hvx + encoders on CPU". The app shows and logs it.
- For A/B tests keep the song fields identical between blocks so only the engine differs. One test per block; when the user asks for several tests, several standalone blocks.

ENGINE FIELDS (inside "engine"):
- "backend": %BACKENDS%. The main device for every stage unless a stage is moved below.
- "threads" (int 1-8): CPU threads for everything on the CPU (CPU backend, CPU fallbacks, CPU VAE). 8 is fastest on the S25.
- "vae_device": "same" (VAE on the backend above; fastest on the Hexagon NPU), "cpu", or "vulkan" (Adreno GPU; needs "extra_env" GGML_VK_SERIALIZE_SUBMISSIONS=1 and GGML_VK_MAX_NODES_PER_SUBMIT=6 on this phone or it crashes with DeviceLost).
- "vae_chunk" (int 16-2048) and "vae_overlap" (int 0-256): VAE tile length and overlap in latent frames (25 frames = 1 s of audio). Default 256 / 16.
- "lm_on_cpu" (bool): run the 5Hz LM planner on the CPU even when the backend is a GPU/NPU.
- "skip_lm" (bool): skip the planner entirely (DiT only). Faster, looser song structure, no audio codes.
- "no_flash_attention" (bool, --no-fa): plain attention instead of flash attention (about 2.5x slower DiT, same result).
- "clamp_fp16" (bool, --clamp-fp16): clamp condition-encoder hidden states to the FP16 range. Leave false: it broke the planner (no end of song, silent audio) in testing.
- "no_batch_cfg" (bool, --no-batch-cfg): run the CFG conditional and unconditional passes separately instead of as a batch of 2.
%HEXAGON%- "extra_env" (string): extra ace-server environment variables, "KEY=VALUE" pairs separated by spaces or semicolons, GGML_* and ACE_* names only. "" clears it. Useful ones:
  * ACE_CPU_STAGES=TextEncoder,CondEncoder,Detokenizer : run those stages on the CPU (labels: TextEncoder, CondEncoder, Detokenizer, Tokenizer, LM, DiT, VAE, VAE-Enc).
  * ACE_VAE_WEIGHTS=f16 or f32 : force the CPU VAE conv weight type (f32 is the faster CPU path).
  * GGML_VK_SERIALIZE_SUBMISSIONS=1, GGML_VK_MAX_NODES_PER_SUBMIT=<n>, GGML_VK_DISABLE_FUSION=1, GGML_VK_DISABLE_F16=1 : Vulkan debugging.
  * Do NOT set ACE_STAGE_DEVICES here; the app builds it from vae_device and lm_on_cpu.
%MODELS%%FLASH%- Use only the values listed; the app rejects anything else and tells the user what it rejected and why. Booleans are true/false, numbers are numbers.
""".trim()

    // The same switch while Flash is the engine: only what Flash reads, so the bot isn't taught
    // ACE-Step's steps, guidance and planner fields, which do nothing here.
    private val FLASH_APPENDIX = """
ADVANCED ENGINE OVERRIDES (the user turned these on for A/B tests; the engine is ACE Music Flash):
- At the top level you may also set "seed" (int, -1 = random; use a FIXED seed like 404 for A/B tests) and "audio_format" ("wav" for listening tests, or "mp3").
- "engine": an object with ONLY the engine fields you are changing. Settings stay on the phone between tests, so to undo a change set it back explicitly. "reset": true first resets every engine field to its default (also the engine, so add "engine_type": "acemusic").
- Keep the song fields identical between blocks so only the engine differs. One test per block, each with its own "test_label".

ENGINE FIELDS (inside "engine"):
- "engine_type": "acemusic" (Flash, in use) or "acestep" (ACE-Step 1.5).
- "lock_caption" (bool, default true): Flash's plan keeps "prompt" as written. false lets Flash rewrite it, which can drop instruments or change the style. A/B it on a fixed seed.
- "abc" (bool, default false): the LM writes an ABC score before the music.
- "flash_steps" (int 0-50, 0 = the engine's default), "redo" (12, 16 or 32), "lm_seed" (int, -1 = same as seed; leave it at -1 for normal use).
- Sampling of the music codes, 0 or -1 = the release recipe: "flash_temperature" (0.05 to 2, release 1.0), "flash_top_k" (1 to 1000, release 100), "flash_top_p" (0.01 to 1, release 0.95), "flash_repetition_penalty" (1 to 2, release 1.2), "flash_penalty_window" (0 to 100 tokens, release 50; -1 = release).
- "reuse_music_codes" (bool): true renders every next song from the newest Flash song's music codes, so "prompt" and "lyrics" are ignored and only the engine side changes. Set it back to false when the test is over.
%HISSY%- "backend": %BACKENDS%. "threads" (int 1-8). "low_vram" (bool, one model resident at a time). "lm_device" ("same" | "cpu"), "decoder_device" ("cpu" | "same").
- "vae_chunk" (int 16-2048) and "vae_overlap" (int 0-256): decoder tiles, default 96 / 16. Keep the overlap at 16 or more.
- "no_flash_attention" (bool): plain attention, slower, same result.
%HEXAGON%- "extra_env" (string): GGML_* and ACE_* variables only, "KEY=VALUE" separated by spaces. "" clears it.
%MODELS%- Use only the values listed; the app rejects anything else and tells the user why. Booleans are true/false, numbers are numbers.
""".trim()

    private const val STATE_HEADER = "\n\nENGINE SETTINGS ON THE PHONE WHEN THIS PROMPT WAS COPIED:\n"

    /**
     * The engine half of the main BYOB prompt, appended while "Allow engine
     * overrides in BYOB (Advanced)" is on. Lists only what this build has.
     */
    fun appendix(current: EngineSettings, opts: Options): String {
        val backends = opts.backends.joinToString(", ") { "\"${it.id}\"" }
        val hexagon = if (Backend.HEXAGON in opts.backends) """
- "hexagon_precision": "fp32" (recommended: HMX FP16 matrix unit with F32 activations), "hvx" (no matrix unit, slower), "fp16" (FP16 everywhere, rendered silence), "int8" (8-bit matrix unit). Only used when backend is "hexagon".
- "hexagon_power_mode": "balanced", "high_performance", "sustained_high_performance".
- "hexagon_hostbuf" (bool): shared FastRPC host buffers; false for older drivers.
- "hexagon_op_filter" (string regex, "" = none): ggml ops whose name matches stay on the CPU, e.g. "MUL_MAT".
""".trimStart('\n') else ""
        if (current.isFlash && opts.flash) {
            fun pick(key: String, list: List<String>) = if (list.isEmpty()) "" else "- \"$key\": one of ${list.joinToString(", ") { "\"$it\"" }}.\n"
            val text = FLASH_APPENDIX.replace("%BACKENDS%", backends).replace("%HEXAGON%", hexagon)
                .replace("%HISSY%", if (opts.flashHissy.isEmpty()) "" else "- \"hissyfilter_strength\" (float 0 to 1.5, release 1, 0 = off): the de-hiss pass after the decoder.\n")
                .replace("%MODELS%", pick("flash_lm_model", opts.flashLm) + pick("flash_dit_model", opts.flashDit) + pick("flash_decoder_model", opts.flashDecoder))
            val all = snapshot(current, Backend.HEXAGON in opts.backends, true, opts.flashHissy.isNotEmpty())
            return "\n\n" + text + STATE_HEADER + pretty.encodeToString(JsonObject.serializer(), flashSnapshot(all, current))
        }
        val models = buildString {
            if (opts.ditModels.isNotEmpty()) append("- \"dit_model\": one of ${opts.ditModels.joinToString(", ") { "\"$it\"" }}, or \"\" for the first one found.\n")
            if (opts.lmModels.isNotEmpty()) append("- \"lm_model\": one of ${opts.lmModels.joinToString(", ") { "\"$it\"" }}, or \"\" for the first one found.\n")
        }
        val flash = if (!opts.flash) "" else buildString {
            append("- \"engine_type\": \"acestep\" (ACE-Step 1.5, built in) or \"acemusic\" (ACE Music Flash via acemusic.cpp). Flash is text + lyrics to music only, its LM writes 25 music codes per second, and the fields below apply to it; vae_chunk / vae_overlap set the tiles of whichever engine is in use (Flash default 96 / 16, keep the overlap at 16 or more).\n")
            append("- Flash only: \"low_vram\" (bool, one model resident at a time), \"lm_device\" (\"same\" | \"cpu\"), \"decoder_device\" (\"cpu\" | \"same\"; the decoder is sin-heavy, CPU is the default), \"abc\" (bool, the LM writes an ABC score first), \"redo\" (12, 16 or 32), \"lm_seed\" (int, -1 = same as seed), \"flash_steps\" (int, 0 = the engine's default; ACE-Step's inference_steps don't apply to Flash).\n")
            if (opts.flashLm.isNotEmpty()) append("- \"flash_lm_model\": one of ${opts.flashLm.joinToString(", ") { "\"$it\"" }}.\n")
            if (opts.flashDit.isNotEmpty()) append("- \"flash_dit_model\": one of ${opts.flashDit.joinToString(", ") { "\"$it\"" }}.\n")
            if (opts.flashDecoder.isNotEmpty()) append("- \"flash_decoder_model\": one of ${opts.flashDecoder.joinToString(", ") { "\"$it\"" }}.\n")
            append("- Flash LM sampling of the music codes (0 or -1 = the release recipe): \"flash_temperature\" (0.05 to 2, release 1.0), \"flash_top_k\" (1 to 1000, release 100), \"flash_top_p\" (0.01 to 1, release 0.95), \"flash_repetition_penalty\" (1 to 2, release 1.2), \"flash_penalty_window\" (0 to 100 tokens, release 50; -1 = release). The plan stage keeps its own recipe.\n")
            append("- \"reuse_music_codes\" (bool, Flash only): true renders every next song from the music codes, plan and seeds of the newest Flash song in the Library, so the LM doesn't run and only the engine side changes. Use it for A/B tests of the DiT, decoder, de-hiss, steps or backend. It stays on until a block sets it false; the LM sampling fields do nothing while it is on.\n")
            if (opts.flashHissy.isNotEmpty()) append("- \"hissyfilter_strength\" (float 0 to 1.5, Flash only): the de-hiss pass after the decoder. 1 is the release's setting, 0 turns it off. A/B 0, 0.5 and 1 on a FIXED seed.\n")
        }
        val head = APPENDIX.replace("%BACKENDS%", backends).replace("%HEXAGON%", hexagon).replace("%MODELS%", models).replace("%FLASH%", flash)
        return "\n\n" + head + STATE_HEADER + pretty.encodeToString(JsonObject.serializer(), snapshot(current, Backend.HEXAGON in opts.backends, opts.flash, opts.flashHissy.isNotEmpty()))
    }

    /** The engine fields with their current values, as the bot should write them. */
    fun snapshot(s: EngineSettings, hexagon: Boolean = true, flash: Boolean = false, hissy: Boolean = false): JsonObject = buildJsonObject {
        put("backend", s.backend.id)
        put("threads", s.threads)
        put("vae_device", s.vaeDevice.id)
        put("vae_chunk", s.vaeChunk)
        put("vae_overlap", s.vaeOverlap)
        put("lm_on_cpu", s.lmOnCpu)
        put("skip_lm", s.skipLm)
        put("no_flash_attention", s.noFlashAttention)
        put("clamp_fp16", s.clampFp16)
        put("no_batch_cfg", s.noBatchCfg)
        if (hexagon) {
            put("hexagon_precision", s.hexagonPrecision)
            put("hexagon_power_mode", s.hexagonPowerMode)
            put("hexagon_hostbuf", s.hexagonHostBuf)
            put("hexagon_op_filter", s.hexagonOpFilter)
        }
        put("extra_env", s.extraEnv)
        put("dit_model", s.ditModel)
        put("lm_model", s.lmModel)
        if (flash) {
            put("engine_type", s.engineType)
            put("low_vram", s.flashLowVram)
            put("lm_device", s.flashLmDevice)
            put("decoder_device", s.flashDecoderDevice)
            put("abc", s.flashAbc)
            put("redo", s.flashRedo)
            put("lm_seed", s.flashLmSeed)
            put("flash_steps", s.flashSteps)
            put("flash_lm_model", s.flashLm)
            put("flash_dit_model", s.flashDit)
            put("flash_decoder_model", s.flashDecoder)
            if (hissy) put("hissyfilter_strength", s.flashHissyStrength.toDouble())
            put("flash_temperature", s.flashTemperature.toDouble())
            put("flash_top_k", s.flashTopK)
            put("flash_top_p", s.flashTopP.toDouble())
            put("flash_repetition_penalty", s.flashPenalty.toDouble())
            put("flash_penalty_window", s.flashWindow)
            put("reuse_music_codes", s.flashReuseCodes)
        }
    }

    private val ACE_STEP_ONLY = setOf("vae_device", "lm_on_cpu", "skip_lm", "clamp_fp16", "no_batch_cfg", "dit_model", "lm_model")

    /** [snapshot] as Flash sees it: its own tiles, and none of ACE-Step's launch fields. */
    private fun flashSnapshot(all: JsonObject, s: EngineSettings): JsonObject = buildJsonObject {
        all.filterKeys { it !in ACE_STEP_ONLY }.forEach { (k, v) -> put(k, v) }
        put("vae_chunk", s.flashVaeChunk)
        put("vae_overlap", s.flashVaeOverlap)
        put("lock_caption", s.flashLockCaption)
    }

    val ENGINE_KEYS = setOf(
        "backend", "threads", "vaedevice", "vaechunk", "vaeoverlap", "lmoncpu", "skiplm", "noflashattention",
        "nofa", "clampfp16", "nobatchcfg", "hexagonprecision", "precision", "hexagonpowermode", "powermode",
        "hexagonhostbuf", "hostbuf", "hexagonopfilter", "opfilter", "extraenv", "env", "ditmodel", "lmmodel", "reset",
        "enginetype", "lowvram", "lmdevice", "decoderdevice", "flashlmmodel", "flashditmodel", "flashdecodermodel",
        "lmseed", "abc", "redo", "hissyfilterstrength", "flashsteps", "flashtemperature", "flashtopk", "flashtopp",
        "flashrepetitionpenalty", "flashpenaltywindow", "reusemusiccodes", "lockcaption",
    )

    fun norm(k: String) = k.lowercase().filter { it.isLetterOrDigit() }

    /**
     * The engine half of a pasted block: its "engine" object, or, for a block
     * pasted into Advanced BYOB with no "engine" key, the top level itself
     * when it names engine fields. Null when there is nothing for the engine.
     */
    fun section(obj: JsonObject, allowTopLevel: Boolean): JsonObject? {
        val key = obj.keys.firstOrNull { norm(it) == "engine" }
        (key?.let { obj[it] } as? JsonObject)?.let { return it }
        if (allowTopLevel && obj.keys.any { norm(it) in ENGINE_KEYS }) return obj
        return null
    }

    /** The bot's "test_label", if any. */
    fun label(obj: JsonObject): String? {
        val k = obj.keys.firstOrNull { norm(it) in setOf("testlabel", "label", "testname") } ?: return null
        return (obj[k] as? JsonPrimitive)?.contentOrNull?.trim()?.take(120)?.ifEmpty { null }
    }

    /**
     * Apply an engine object onto [current]. Unknown keys and values outside
     * what this phone offers are skipped and named in [Applied.ignored];
     * nothing outside these fields (model folder, model pack) can change.
     */
    fun apply(engine: JsonObject, current: EngineSettings, opts: Options, label: String? = null): Applied {
        val changed = mutableListOf<String>()
        val ignored = mutableListOf<String>()
        val keys = engine.keys.associateBy(::norm)
        fun prim(vararg names: String): JsonPrimitive? {
            for (n in names) {
                val k = keys[norm(n)] ?: continue
                val el = engine[k] ?: continue
                if (el is JsonNull) return JsonPrimitive("")
                return el as? JsonPrimitive ?: run { ignored += "$k (not a plain value)"; null }
            }
            return null
        }
        fun str(p: JsonPrimitive) = p.contentOrNull.orEmpty().trim()
        fun bool(p: JsonPrimitive): Boolean? = p.booleanOrNull ?: when (str(p).lowercase()) {
            "1", "on", "yes", "true" -> true
            "0", "off", "no", "false" -> false
            else -> null
        }
        fun int(p: JsonPrimitive): Int? = str(p).toDoubleOrNull()?.toInt()

        var s = current
        prim("reset")?.let { p ->
            if (bool(p) == true) {
                val d = EngineSettings()
                s = d.copy(sharedModelDir = s.sharedModelDir, packId = s.packId, lmModel = s.lmModel, ditModel = s.ditModel,
                    flashLm = s.flashLm, flashDit = s.flashDit, flashDecoder = s.flashDecoder, flashHissy = s.flashHissy)
                changed += "reset to defaults"
            }
        }
        prim("backend")?.let { p ->
            val v = str(p).lowercase()
            val b = opts.backends.firstOrNull { it.id == v || it.name.lowercase() == v || (v == "npu" && it == Backend.HEXAGON) || (v == "htp0" && it == Backend.HEXAGON) }
            if (b != null) s = s.copy(backend = b) else ignored += "backend \"$v\" (this build has ${opts.backends.joinToString { it.id }})"
        }
        prim("engine_type", "engine")?.let { p ->
            when (str(p).lowercase()) {
                "acestep", "ace-step", "acestep15", "ace_step" -> s = s.copy(engineType = EngineSettings.ENGINE_ACESTEP)
                "acemusic", "flash", "ace-music", "ace_music" ->
                    if (opts.flash) s = s.copy(engineType = EngineSettings.ENGINE_ACEMUSIC)
                    else ignored += "engine_type \"acemusic\" (not in this build)"
                else -> ignored += "engine_type \"${str(p)}\" (acestep or acemusic)"
            }
        }
        prim("threads")?.let { p -> int(p)?.let { s = s.copy(threads = it.coerceIn(1, 8)) } ?: run { ignored += "threads" } }
        prim("vae_device", "vae")?.let { p ->
            val d = VaeDevice.of(str(p).lowercase())
            if (d != null && (d != VaeDevice.VULKAN || Backend.VULKAN in opts.backends)) s = s.copy(vaeDevice = d)
            else ignored += "vae_device \"${str(p)}\""
        }
        // VAE tiles belong to the engine in use (after engine_type above): each engine keeps its own.
        prim("vae_chunk")?.let { p -> int(p)?.let { v -> s = if (s.isFlash) s.copy(flashVaeChunk = v.coerceIn(16, 2048)) else s.copy(vaeChunk = v.coerceIn(16, 2048)) } ?: run { ignored += "vae_chunk" } }
        prim("vae_overlap")?.let { p -> int(p)?.let { v -> s = if (s.isFlash) s.copy(flashVaeOverlap = v.coerceIn(0, 256)) else s.copy(vaeOverlap = v.coerceIn(0, 256)) } ?: run { ignored += "vae_overlap" } }
        fun device(names: Array<String>, set: (String) -> Unit) {
            prim(*names)?.let { p ->
                val v = str(p).lowercase()
                if (v == "same" || v == "cpu") set(v) else ignored += "${names.first()} \"$v\" (same or cpu)"
            }
        }
        device(arrayOf("lm_device")) { s = s.copy(flashLmDevice = it) }
        device(arrayOf("decoder_device")) { s = s.copy(flashDecoderDevice = it) }
        prim("redo")?.let { p -> int(p)?.takeIf { it in setOf(12, 16, 32) }?.let { s = s.copy(flashRedo = it) } ?: run { ignored += "redo (12, 16 or 32)" } }
        prim("flash_steps")?.let { p -> int(p)?.let { s = s.copy(flashSteps = it.coerceIn(0, 50)) } ?: run { ignored += "flash_steps (0 to 50)" } }
        prim("hissyfilter_strength")?.let { p ->
            str(p).toDoubleOrNull()?.takeIf { it.isFinite() }?.let {
                s = s.copy(flashHissyStrength = (Math.round(it.coerceIn(0.0, HISSY_MAX.toDouble()) * 100.0) / 100.0).toFloat())
            } ?: run { ignored += "hissyfilter_strength (a number from 0 to 1.5)" }
        }
        fun num(names: Array<String>, range: ClosedFloatingPointRange<Double>, set: (Double) -> Unit) {
            prim(*names)?.let { p ->
                val v = str(p).toDoubleOrNull()?.takeIf { it.isFinite() }
                when {
                    v == null -> ignored += "${names.first()} (a number)"
                    v <= 0.0 -> set(0.0)
                    else -> set(v.coerceIn(range.start, range.endInclusive))
                }
            }
        }
        num(arrayOf("flash_temperature"), 0.05..2.0) { s = s.copy(flashTemperature = (Math.round(it * 100.0) / 100.0).toFloat()) }
        num(arrayOf("flash_top_k"), 1.0..1000.0) { s = s.copy(flashTopK = it.toInt()) }
        num(arrayOf("flash_top_p"), 0.01..1.0) { s = s.copy(flashTopP = (Math.round(it * 100.0) / 100.0).toFloat()) }
        num(arrayOf("flash_repetition_penalty"), 1.0..2.0) { s = s.copy(flashPenalty = (Math.round(it * 1000.0) / 1000.0).toFloat()) }
        prim("flash_penalty_window")?.let { p ->
            int(p)?.let { s = s.copy(flashWindow = if (it < 0) -1 else it.coerceIn(0, 100)) } ?: run { ignored += "flash_penalty_window (-1 to 100)" }
        }
        prim("lm_seed")?.let { p -> str(p).toDoubleOrNull()?.let { s = s.copy(flashLmSeed = it.toLong().coerceAtLeast(-1)) } ?: run { ignored += "lm_seed" } }
        fun flag(names: Array<String>, set: (Boolean) -> Unit) {
            prim(*names)?.let { p -> bool(p)?.let(set) ?: run { ignored += names.first() } }
        }
        flag(arrayOf("lm_on_cpu")) { s = s.copy(lmOnCpu = it) }
        flag(arrayOf("reuse_music_codes")) { s = s.copy(flashReuseCodes = it) }
        flag(arrayOf("lock_caption")) { s = s.copy(flashLockCaption = it) }
        flag(arrayOf("skip_lm")) { s = s.copy(skipLm = it) }
        flag(arrayOf("no_flash_attention", "no_fa")) { s = s.copy(noFlashAttention = it) }
        flag(arrayOf("clamp_fp16")) { s = s.copy(clampFp16 = it) }
        flag(arrayOf("no_batch_cfg")) { s = s.copy(noBatchCfg = it) }
        flag(arrayOf("low_vram")) { s = s.copy(flashLowVram = it) }
        flag(arrayOf("abc")) { s = s.copy(flashAbc = it) }
        prim("hexagon_precision", "precision")?.let { p ->
            val v = str(p).lowercase()
            if (v in EngineDefaults.HEXAGON_PRECISIONS) s = s.copy(hexagonPrecision = v) else ignored += "hexagon_precision \"$v\""
        }
        prim("hexagon_power_mode", "power_mode")?.let { p ->
            val v = str(p).lowercase()
            if (v in EngineDefaults.HEXAGON_POWER_MODES) s = s.copy(hexagonPowerMode = v) else ignored += "hexagon_power_mode \"$v\""
        }
        flag(arrayOf("hexagon_hostbuf", "hostbuf")) { s = s.copy(hexagonHostBuf = it) }
        prim("hexagon_op_filter", "op_filter")?.let { p ->
            val v = str(p).take(200)
            if (v.isEmpty() || runCatching { Regex(v) }.isSuccess) s = s.copy(hexagonOpFilter = v) else ignored += "hexagon_op_filter (bad regex)"
        }
        prim("extra_env", "env")?.let { p ->
            val v = str(p).take(2000)
            val parsed = EngineEnv.parseExtraEnv(v)
            parsed.rejected.forEach { ignored += "extra_env $it (only GGML_* / ACE_* names)" }
            if (parsed.vars.keys.any { it == "ACE_STAGE_DEVICES" }) ignored += "extra_env ACE_STAGE_DEVICES (use vae_device / lm_on_cpu)"
            val kept = parsed.vars.filterKeys { it != "ACE_STAGE_DEVICES" }
            s = s.copy(extraEnv = kept.entries.joinToString(" ") { "${it.key}=${it.value}" })
        }
        fun model(names: Array<String>, list: List<String>, set: (String) -> Unit) {
            prim(*names)?.let { p ->
                val v = str(p)
                if (v.isEmpty() || v in list) set(v) else ignored += "${names.first()} \"$v\" (not on the phone)"
            }
        }
        model(arrayOf("dit_model", "dit"), opts.ditModels) { s = s.copy(ditModel = it) }
        model(arrayOf("lm_model", "lm"), opts.lmModels) { s = s.copy(lmModel = it) }
        model(arrayOf("flash_lm_model"), opts.flashLm) { s = s.copy(flashLm = it) }
        model(arrayOf("flash_dit_model"), opts.flashDit) { s = s.copy(flashDit = it) }
        model(arrayOf("flash_decoder_model"), opts.flashDecoder) { s = s.copy(flashDecoder = it) }
        keys.keys.filter { it !in ENGINE_KEYS && it !in setOf("vae", "dit", "lm") }.forEach { ignored += "${keys[it]} (unknown)" }

        changed += diff(current, s)
        return Applied(s, changed.distinct(), ignored, label)
    }

    /** Human-readable list of what moved, for the toast and the engine log. */
    fun diff(a: EngineSettings, b: EngineSettings): List<String> = buildList {
        if (a.backend != b.backend) add("backend ${b.backend.id}")
        if (a.threads != b.threads) add("threads ${b.threads}")
        if (a.vaeDevice != b.vaeDevice) add("VAE ${b.vaeDevice.id}")
        if (a.vaeChunk != b.vaeChunk || a.vaeOverlap != b.vaeOverlap) add("VAE tiles ${b.vaeChunk}/${b.vaeOverlap}")
        if (a.lmOnCpu != b.lmOnCpu) add("LM on CPU ${onOff(b.lmOnCpu)}")
        if (a.skipLm != b.skipLm) add("skip planner ${onOff(b.skipLm)}")
        if (a.noFlashAttention != b.noFlashAttention) add("--no-fa ${onOff(b.noFlashAttention)}")
        if (a.clampFp16 != b.clampFp16) add("--clamp-fp16 ${onOff(b.clampFp16)}")
        if (a.noBatchCfg != b.noBatchCfg) add("--no-batch-cfg ${onOff(b.noBatchCfg)}")
        if (a.hexagonPrecision != b.hexagonPrecision) add("NPU precision ${b.hexagonPrecision}")
        if (a.hexagonPowerMode != b.hexagonPowerMode) add("NPU power ${b.hexagonPowerMode}")
        if (a.hexagonHostBuf != b.hexagonHostBuf) add("NPU hostbuf ${onOff(b.hexagonHostBuf)}")
        if (a.hexagonOpFilter != b.hexagonOpFilter) add("NPU op filter \"${b.hexagonOpFilter}\"")
        if (a.extraEnv != b.extraEnv) add("extra env \"${b.extraEnv}\"")
        if (a.ditModel != b.ditModel) add("DiT ${b.ditModel.ifEmpty { "auto" }}")
        if (a.lmModel != b.lmModel) add("LM ${b.lmModel.ifEmpty { "auto" }}")
        if (a.engineType != b.engineType) add("engine ${b.engineType}")
        if (a.flashVaeChunk != b.flashVaeChunk || a.flashVaeOverlap != b.flashVaeOverlap) add("Flash tiles ${b.flashVaeChunk}/${b.flashVaeOverlap}")
        if (a.flashLowVram != b.flashLowVram) add("low VRAM ${onOff(b.flashLowVram)}")
        if (a.flashLmDevice != b.flashLmDevice) add("Flash LM on ${b.flashLmDevice}")
        if (a.flashDecoderDevice != b.flashDecoderDevice) add("Flash decoder on ${b.flashDecoderDevice}")
        if (a.flashAbc != b.flashAbc) add("ABC score ${onOff(b.flashAbc)}")
        if (a.flashRedo != b.flashRedo) add("redo ${b.flashRedo}")
        if (a.flashLmSeed != b.flashLmSeed) add("lm_seed ${b.flashLmSeed}")
        if (a.flashLm != b.flashLm) add("Flash LM ${b.flashLm.ifEmpty { "auto" }}")
        if (a.flashDit != b.flashDit) add("Flash DiT ${b.flashDit.ifEmpty { "auto" }}")
        if (a.flashDecoder != b.flashDecoder) add("Flash decoder ${b.flashDecoder.ifEmpty { "auto" }}")
        if (a.flashSteps != b.flashSteps) add("Flash steps ${if (b.flashSteps <= 0) "auto" else b.flashSteps.toString()}")
        fun auto(v: Float) = if (v <= 0f) "auto" else "%.2f".format(v)
        if (a.flashTemperature != b.flashTemperature) add("Flash temperature ${auto(b.flashTemperature)}")
        if (a.flashTopK != b.flashTopK) add("Flash top_k ${if (b.flashTopK <= 0) "auto" else b.flashTopK.toString()}")
        if (a.flashTopP != b.flashTopP) add("Flash top_p ${auto(b.flashTopP)}")
        if (a.flashPenalty != b.flashPenalty) add("Flash repetition penalty ${if (b.flashPenalty <= 0f) "auto" else "%.3f".format(b.flashPenalty)}")
        if (a.flashWindow != b.flashWindow) add("Flash penalty window ${if (b.flashWindow < 0) "auto" else b.flashWindow.toString()}")
        if (a.flashReuseCodes != b.flashReuseCodes) add("reuse music codes ${onOff(b.flashReuseCodes)}")
        if (a.flashLockCaption != b.flashLockCaption) add("keep my description ${onOff(b.flashLockCaption)}")
        if (a.flashHissyStrength != b.flashHissyStrength) add("de-hiss ${if (b.flashHissyStrength <= 0f) "off" else "%.2f".format(b.flashHissyStrength)}")
    }

    private fun onOff(v: Boolean) = if (v) "on" else "off"

    /** Song + generation fields to show the bot, so A/B tests keep them identical. */
    fun songSnapshot(ws: Workspace): JsonObject {
        val base = Byob.snapshot(ws)
        val g = ws.gen
        return buildJsonObject {
            base.forEach { (k, v) -> put(k, v) }
            put("inference_steps", g.steps.trim().toIntOrNull() ?: 0)
            put("guidance_scale", g.guidance.trim().toDoubleOrNull() ?: 0.0)
            put("shift", g.shift.trim().toDoubleOrNull() ?: 0.0)
            put("seed", g.seed.trim().toLongOrNull() ?: -1L)
            put("audio_format", if (g.format == "mp3") "mp3" else "wav")
        }
    }
}
