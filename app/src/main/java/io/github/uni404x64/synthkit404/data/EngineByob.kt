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
    )

    class Applied(val settings: EngineSettings, val changed: List<String>, val ignored: List<String>, val label: String?)

    private val pretty = Json { prettyPrint = true }

    private val PROMPT_HEAD = """
You are the test operator for SynthKit 404, an offline Android music app that runs ACE-Step 1.5 (5Hz LM planner + DiT music model + VAE audio decoder) on a phone through acestep.cpp's ace-server.
The user is benchmarking speed and audio quality. They will ask for one test configuration at a time ("test 1: CPU reference", "now try hvx", "same but VAE on Vulkan"). For EACH request, respond with ONLY a single ```json``` code block and zero commentary outside it. Never put several tests in one block, and never output a list of tests; the user pastes one block, renders, listens, then asks you for the next.

THE BLOCK (one JSON object):
- Song fields at the top level, the same ones the normal SynthKit BYOB uses: "tags" (array of 3-5 short lowercase strings), "prompt" (comma-separated sound descriptors), "lyrics" (string with [Verse]/[Chorus] markers and \n line breaks; "[Instrumental]" for no vocals), "audio_duration" (int seconds 15-240), "bpm" (int or null), "key_scale" ("A minor" form or null), "time_signature" ("4/4" form or null), "vocal_language" (ISO code like "en" or null). For A/B tests copy these UNCHANGED from the current song fields below unless the user asks to change them, so only the engine differs.
- Generation fields at the top level, allowed here (this overrides the normal prompt's guardrail): "inference_steps" (int, 0 = auto), "guidance_scale" (float, 0 = auto; keep 1.0/auto on turbo), "shift" (float, 0 = auto), "seed" (int, -1 = random; use a FIXED seed like 404 for A/B tests), "audio_format" ("wav" for listening tests, "mp3"), "lm_temperature", "lm_cfg_scale", "lm_top_p", "lm_top_k".
- "engine": an object with ONLY the engine fields you are changing. Settings stay on the phone between tests: a field set in an earlier test keeps that value until a later block sets it again, so to undo a change set it back explicitly. "reset": true first resets every engine field below to its default, then applies the rest of the object.
- "test_label": a short name for this test, e.g. "T2 hvx + encoders on CPU". The app logs it, so the user's copied engine log shows which test made which numbers.

ENGINE FIELDS (inside "engine"):
- "backend": %BACKENDS%. The main device for every stage unless a stage is moved below.
- "threads" (int 1-8): CPU threads for everything that runs on the CPU (CPU backend, CPU fallbacks, CPU VAE). The S25 Ultra has 8 cores; 8 is fastest for a CPU VAE.
- "vae_device": "same" (VAE on the backend above), "cpu", or "vulkan" (Adreno GPU; needs "extra_env" GGML_VK_SERIALIZE_SUBMISSIONS=1 and GGML_VK_MAX_NODES_PER_SUBMIT=6 on this phone or it crashes with DeviceLost).
- "vae_chunk" (int 16-2048) and "vae_overlap" (int 0-256): VAE tile length and overlap in latent frames (25 frames = 1 s of audio). Default 256 / 16.
- "lm_on_cpu" (bool): run the 5Hz LM planner on the CPU even when the backend is a GPU/NPU.
- "skip_lm" (bool): skip the planner entirely (DiT only). Faster, looser song structure, no audio codes. No restart needed.
- "no_flash_attention" (bool, --no-fa): plain matmul + softmax attention instead of flash attention.
- "clamp_fp16" (bool, --clamp-fp16): clamp LM and condition-encoder hidden states to the FP16 range. Only stops infinities; it does not change FP16 matmul precision.
- "no_batch_cfg" (bool, --no-batch-cfg): run the CFG conditional and unconditional passes separately instead of as a batch of 2.
%HEXAGON%- "extra_env" (string): extra ace-server environment variables, "KEY=VALUE" pairs separated by spaces or semicolons, GGML_* and ACE_* names only. "" clears it. Useful ones:
  * ACE_CPU_STAGES=TextEncoder,CondEncoder,Detokenizer : run those stages on the CPU (labels: TextEncoder, CondEncoder, Detokenizer, Tokenizer, LM, DiT, VAE, VAE-Enc).
  * ACE_VAE_WEIGHTS=f16 or f32 : force the VAE conv weight type (f32 is the faster CPU path in this build, f16 is the old one).
  * GGML_VK_SERIALIZE_SUBMISSIONS=1, GGML_VK_MAX_NODES_PER_SUBMIT=<n>, GGML_VK_DISABLE_FUSION=1, GGML_VK_DISABLE_F16=1 : Vulkan debugging.
  * Do NOT set ACE_STAGE_DEVICES here; the app builds it from vae_device and lm_on_cpu.
%MODELS%
RULES:
- Use only the values listed above; the app ignores anything else and tells the user what it ignored.
- Change one or two things per test unless the user asks otherwise, and say what changed in "test_label".
- Booleans are true/false, numbers are numbers, strings are strings.
""".trim()

    private const val STATE_HEADER = "\n\nENGINE SETTINGS ON THE PHONE WHEN THIS PROMPT WAS COPIED:\n"
    private const val SONG_HEADER = "\n\nCURRENT SONG FIELDS (reuse them unchanged for A/B tests):\n"
    private const val FINAL_LINE = "\n\nReply \"ready\" now. From the next message on, output ONLY one ```json``` block per test request."

    /** The text copied to the clipboard from Phone → Engine → Advanced BYOB. */
    fun prompt(current: EngineSettings, opts: Options, song: JsonObject?): String {
        val backends = opts.backends.joinToString(", ") { "\"${it.id}\"" }
        val hexagon = if (Backend.HEXAGON in opts.backends) """
- "hexagon_precision": "fp32" (default: FP16 matrix unit, F32 everything else), "hvx" (no matrix unit, CPU-like 8-bit block math, slower), "fp16" (FP16 everywhere, rendered silence before), "int8" (8-bit matrix unit). Only used when backend is "hexagon".
- "hexagon_power_mode": "balanced", "high_performance", "sustained_high_performance".
- "hexagon_hostbuf" (bool): shared FastRPC host buffers; false for older drivers.
- "hexagon_op_filter" (string regex, "" = none): ggml ops whose name matches stay on the CPU, e.g. "MUL_MAT" or "SOFT_MAX|ROPE|RMS_NORM".
""".trimStart('\n') else ""
        val models = buildString {
            if (opts.ditModels.isNotEmpty()) append("- \"dit_model\": one of ${opts.ditModels.joinToString(", ") { "\"$it\"" }}, or \"\" for the first one found.\n")
            if (opts.lmModels.isNotEmpty()) append("- \"lm_model\": one of ${opts.lmModels.joinToString(", ") { "\"$it\"" }}, or \"\" for the first one found.\n")
        }
        val head = PROMPT_HEAD.replace("%BACKENDS%", backends).replace("%HEXAGON%", hexagon).replace("%MODELS%", models)
        val state = STATE_HEADER + pretty.encodeToString(JsonObject.serializer(), snapshot(current, Backend.HEXAGON in opts.backends))
        val songPart = song?.let { SONG_HEADER + pretty.encodeToString(JsonObject.serializer(), it) }.orEmpty()
        return head + state + songPart + FINAL_LINE
    }

    /** The engine fields with their current values, as the bot should write them. */
    fun snapshot(s: EngineSettings, hexagon: Boolean = true): JsonObject = buildJsonObject {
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
    }

    private val ENGINE_KEYS = setOf(
        "backend", "threads", "vaedevice", "vaechunk", "vaeoverlap", "lmoncpu", "skiplm", "noflashattention",
        "nofa", "clampfp16", "nobatchcfg", "hexagonprecision", "precision", "hexagonpowermode", "powermode",
        "hexagonhostbuf", "hostbuf", "hexagonopfilter", "opfilter", "extraenv", "env", "ditmodel", "lmmodel", "reset",
    )

    private fun norm(k: String) = k.lowercase().filter { it.isLetterOrDigit() }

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
                s = d.copy(sharedModelDir = s.sharedModelDir, packId = s.packId, lmModel = s.lmModel, ditModel = s.ditModel)
                changed += "reset to defaults"
            }
        }
        prim("backend")?.let { p ->
            val v = str(p).lowercase()
            val b = opts.backends.firstOrNull { it.id == v || it.name.lowercase() == v || (v == "npu" && it == Backend.HEXAGON) || (v == "htp0" && it == Backend.HEXAGON) }
            if (b != null) s = s.copy(backend = b) else ignored += "backend \"$v\" (this build has ${opts.backends.joinToString { it.id }})"
        }
        prim("threads")?.let { p -> int(p)?.let { s = s.copy(threads = it.coerceIn(1, 8)) } ?: run { ignored += "threads" } }
        prim("vae_device", "vae")?.let { p ->
            val d = VaeDevice.of(str(p).lowercase())
            if (d != null && (d != VaeDevice.VULKAN || Backend.VULKAN in opts.backends)) s = s.copy(vaeDevice = d)
            else ignored += "vae_device \"${str(p)}\""
        }
        prim("vae_chunk")?.let { p -> int(p)?.let { s = s.copy(vaeChunk = it.coerceIn(16, 2048)) } ?: run { ignored += "vae_chunk" } }
        prim("vae_overlap")?.let { p -> int(p)?.let { s = s.copy(vaeOverlap = it.coerceIn(0, 256)) } ?: run { ignored += "vae_overlap" } }
        fun flag(names: Array<String>, set: (Boolean) -> Unit) {
            prim(*names)?.let { p -> bool(p)?.let(set) ?: run { ignored += names.first() } }
        }
        flag(arrayOf("lm_on_cpu")) { s = s.copy(lmOnCpu = it) }
        flag(arrayOf("skip_lm")) { s = s.copy(skipLm = it) }
        flag(arrayOf("no_flash_attention", "no_fa")) { s = s.copy(noFlashAttention = it) }
        flag(arrayOf("clamp_fp16")) { s = s.copy(clampFp16 = it) }
        flag(arrayOf("no_batch_cfg")) { s = s.copy(noBatchCfg = it) }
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
