package io.github.uni404x64.synthkit404.models

import io.github.uni404x64.synthkit404.models.AddModel.Engine
import io.github.uni404x64.synthkit404.models.AddModel.Failure
import io.github.uni404x64.synthkit404.models.AddModel.FailureException
import io.github.uni404x64.synthkit404.models.AddModel.Paste
import io.github.uni404x64.synthkit404.models.AddModel.Slot
import io.github.uni404x64.synthkit404.models.AddModel.withChoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** + Add model logic against recorded Hugging Face answers (no network). Repo names are made up. */
class AddModelTest {

    // ---- Paste forms -------------------------------------------------------------------------

    @Test fun bareRepo() = assertEquals(Paste.Repo("someone/music-gguf", null), AddModel.parse("someone/music-gguf"))

    @Test fun bareRepoWithQuant() = assertEquals(Paste.Repo("someone/music-gguf", "Q8_0"), AddModel.parse("  someone/music-gguf @q8_0  "))

    @Test fun repoLinkForms() {
        for (u in listOf(
            "https://huggingface.co/someone/music-gguf",
            "https://huggingface.co/someone/music-gguf/tree/main",
            "https://huggingface.co/someone/music-gguf/blob/main/README.md",
        )) assertEquals(u, Paste.Repo("someone/music-gguf", null), AddModel.parse(u))
        assertEquals(Paste.Repo("someone/music-gguf", "Q6_K"), AddModel.parse("Use https://huggingface.co/someone/music-gguf @Q6_K"))
        assertEquals(Paste.Repo("someone/music-gguf", "Q5_K_M"), AddModel.parse("https://huggingface.co/someone/music-gguf Q5_K_M tier"))
    }

    @Test fun ggufLinks() {
        val a = "https://huggingface.co/someone/music-gguf/resolve/main/dit-Q8_0.gguf"
        val b = "https://huggingface.co/someone/music-gguf/resolve/main/lm-Q8_0.gguf"
        assertEquals(Paste.Files(listOf(a, b), "someone/music-gguf"), AddModel.parse("Get these:\n$a\n$b."))
        assertEquals(Paste.File(a, "someone/music-gguf"), AddModel.parse("Here: $a"))
        val c = "https://example.com/files/x-Q8_0.gguf"
        assertEquals(Paste.Files(listOf(a, c), null), AddModel.parse("$a and $c"))
    }

    @Test fun chatbotAnswerWithProse() {
        val answer = """
            Your phone has a strong CPU/GPU and 16 GB of RAM, so it runs Android 10/11 era models easily.
            The best pick is a split GGUF made for acestep.cpp. It is MIT licensed.
            CPU/GPU
            `someone/music-gguf @Q8_0`
        """.trimIndent()
        assertEquals(Paste.Repo("someone/music-gguf", "Q8_0"), AddModel.parse(answer))
        assertEquals(Paste.Nothing, AddModel.parse("Runs fine on CPU/GPU and Android 10/11.\nCPU/GPU\nand/or"))
        assertEquals(Paste.Nothing, AddModel.parse(""))
    }

    private val cited = """
        I looked on Hugging Face. The original weights are at https://huggingface.co/someone-else/original-model
        and the card at https://huggingface.co/someone-else/original-model/blob/main/README.md explains the license.
        For your 16 GB phone the best fit is the Q8_0 split GGUF, which is MIT licensed.
    """.trimIndent()

    @Test fun lastLineWinsOverACitedLink() {
        val want = Paste.Repo("someone/music-gguf", "Q8_0")
        assertEquals(want, AddModel.parse("$cited\n\nsomeone/music-gguf @Q8_0"))
        assertEquals(want, AddModel.parse("$cited\n**someone/music-gguf @Q8_0**"))
        assertEquals(want, AddModel.parse("$cited\n`someone/music-gguf @Q8_0`"))
        assertEquals(want, AddModel.parse("$cited\n- `someone/music-gguf @Q8_0`\n\nEnjoy!"))
        assertEquals(want, AddModel.parse("$cited\n> \"https://huggingface.co/someone/music-gguf @Q8_0\""))
    }

    @Test fun otherReposAreFallbacks() {
        val all = AddModel.parseAll("$cited\nsomeone/music-gguf @Q8_0")
        assertEquals(Paste.Repo("someone/music-gguf", "Q8_0"), all.first())
        assertEquals(listOf(Paste.Repo("someone-else/original-model", null)), all.drop(1))
    }

    @Test fun pastedGgufLinksKeepTheirPlace() {
        val a = "https://huggingface.co/someone/music-gguf/resolve/main/dit-Q8_0.gguf"
        val b = "https://huggingface.co/someone/music-gguf/resolve/main/lm-Q8_0.gguf"
        assertEquals(Paste.Files(listOf(a, b), "someone/music-gguf"), AddModel.parse("other/repo\n$a\n$b"))
    }

    @Test fun reservedOwnersAreNotRepos() {
        assertEquals(Paste.Nothing, AddModel.parse("https://huggingface.co/docs/hub"))
        assertEquals(Paste.Nothing, AddModel.parse("https://huggingface.co/spaces/x"))
    }

    // ---- Recorded HF answers -----------------------------------------------------------------

    private val info = """{"id":"someone/music-gguf","gated":false,"cardData":{"license":"mit"},"tags":["gguf","license:mit"]}"""
    private val tree = """[
      {"type":"file","path":"LICENSE","size":1070},
      {"type":"file","path":"README.md","size":900},
      {"type":"directory","path":"extra"},
      {"type":"file","path":"lm-Q5_K_M.gguf","size":10,"lfs":{"oid":"aa","size":1100000000}},
      {"type":"file","path":"lm-Q6_K.gguf","size":10,"lfs":{"oid":"ab","size":1300000000}},
      {"type":"file","path":"lm-Q8_0.gguf","size":10,"lfs":{"oid":"ac","size":1700000000}},
      {"type":"file","path":"lm-BF16.gguf","size":10,"lfs":{"oid":"ad","size":3200000000}},
      {"type":"file","path":"dit-Q5_K_M.gguf","size":10,"lfs":{"oid":"ba","size":2000000000}},
      {"type":"file","path":"dit-Q6_K.gguf","size":10,"lfs":{"oid":"bb","size":2400000000}},
      {"type":"file","path":"dit-Q8_0.gguf","size":10,"lfs":{"oid":"bc","size":3000000000}},
      {"type":"file","path":"te-Q8_0.gguf","size":10,"lfs":{"oid":"ca","size":600000000}},
      {"type":"file","path":"vae-F32.gguf","size":10,"lfs":{"oid":"da","size":330000000}},
      {"type":"file","path":"extra/readme-notes.gguf","size":10,"lfs":{"oid":"ea","size":100}}
    ]"""
    private val arch = mapOf(
        "lm-Q5_K_M.gguf" to "acestep-lm", "lm-Q6_K.gguf" to "acestep-lm", "lm-Q8_0.gguf" to "acestep-lm", "lm-BF16.gguf" to "acestep-lm",
        "dit-Q5_K_M.gguf" to "acestep-dit", "dit-Q6_K.gguf" to "acestep-dit", "dit-Q8_0.gguf" to "acestep-dit",
        "te-Q8_0.gguf" to "acestep-text-enc", "vae-F32.gguf" to "acestep-vae", "extra/readme-notes.gguf" to null,
    )
    private val repo = "someone/music-gguf"

    private fun cands(t: String = tree) = AddModel.parseTree(t).filter { it.path.endsWith(".gguf") }
        .map { AddModel.Candidate(it.path, it.size, it.sha256, AddModel.resolveUrl(repo, it.path)) }

    private fun plan(quant: String?, ram: Int, local: Map<String, Long> = emptyMap(), a: Map<String, String?> = arch,
                     localSlots: Set<Slot> = emptySet(), c: List<AddModel.Candidate> = cands()) =
        AddModel.plan(repo, repo, c, a, quant, false, ram, local, localSlots, "mit", AddModel.licenseUrl(repo, AddModel.parseTree(tree)))

    private fun picked(p: AddModel.Plan) = p.picks.associate { it.slot.role to it.file.name }

    @Test fun repoInfo() {
        assertEquals(AddModel.RepoInfo("mit", false), AddModel.parseRepoInfo(info))
        assertEquals(AddModel.RepoInfo("my-license", true),
            AddModel.parseRepoInfo("""{"gated":"manual","cardData":{"license":"other","license_name":"my-license"}}"""))
        assertEquals(AddModel.RepoInfo("apache-2.0", true), AddModel.parseRepoInfo("""{"gated":"auto","tags":["license:apache-2.0"]}"""))
        assertEquals(AddModel.RepoInfo("See repo", false), AddModel.parseRepoInfo("""{"gated":false}"""))
    }

    @Test fun treeAndLinks() {
        val t = AddModel.parseTree(tree)
        assertFalse(t.any { it.path == "extra" })
        assertEquals(1_700_000_000L, t.first { it.path == "lm-Q8_0.gguf" }.size)
        assertEquals("ac", t.first { it.path == "lm-Q8_0.gguf" }.sha256)
        assertEquals("https://huggingface.co/$repo/blob/main/LICENSE", AddModel.licenseUrl(repo, t))
        assertEquals("https://huggingface.co/$repo", AddModel.licenseUrl(repo, t.filter { it.path != "LICENSE" }))
        assertEquals("https://huggingface.co/$repo/resolve/main/sub%20dir/a%2Bb.gguf", AddModel.resolveUrl(repo, "sub dir/a+b.gguf"))
    }

    @Test fun sixteenGbPicksQ8ByQuantAndByRepoAlone() {
        val byQuant = plan("Q8_0", 16).getOrThrow()
        val byRam = plan(null, 16).getOrThrow()
        for (p in listOf(byQuant, byRam)) {
            assertEquals(Engine.ACESTEP, p.engine)
            assertEquals(mapOf("text_encoder" to "te-Q8_0.gguf", "lm" to "lm-Q8_0.gguf", "dit" to "dit-Q8_0.gguf", "vae" to "vae-F32.gguf"), picked(p))
            assertTrue(p.missing.isEmpty())
        }
        assertEquals("Q8_0 / F32", byRam.tierLabel)
        assertEquals(600_000_000L + 1_700_000_000 + 3_000_000_000 + 330_000_000, byRam.downloadBytes)
    }

    @Test fun tiersByRam() {
        assertEquals("lm-Q6_K.gguf", picked(plan(null, 8).getOrThrow())["lm"])
        assertEquals("lm-Q6_K.gguf", picked(plan(null, 11).getOrThrow())["lm"])
        assertEquals("lm-Q5_K_M.gguf", picked(plan(null, 6).getOrThrow())["lm"])
        assertEquals("lm-Q8_0.gguf", picked(plan(null, 12).getOrThrow())["lm"])
    }

    @Test fun missingQuantTakesClosestThatFits() {
        // Q6_K asked, the text encoder only has Q8_0 (single file: taken as is); others get Q6_K.
        assertEquals("lm-Q6_K.gguf", picked(plan("Q6_K", 16).getOrThrow())["lm"])
        // Q4_K_M asked but nothing that small: the smallest above it.
        assertEquals("lm-Q5_K_M.gguf", picked(plan("Q4_K_M", 16).getOrThrow())["lm"])
    }

    @Test fun onlyHighPrecisionStillWorks() {
        val files = listOf(AddModel.Candidate("v-F32.gguf", 4, null, "u1"), AddModel.Candidate("v-BF16.gguf", 2, null, "u2"))
        assertEquals("v-BF16.gguf", AddModel.pickTier(files, null, 6)?.name)
        val low = listOf(AddModel.Candidate("x-Q4_K_M.gguf", 4, null, "u1"), AddModel.Candidate("x-Q3_K_M.gguf", 2, null, "u2"))
        assertEquals("x-Q4_K_M.gguf", AddModel.pickTier(low, null, 16)?.name)
    }

    @Test fun missingParts() {
        // ACE-Step repo with only a DiT: the rest comes from the built-in MIT files.
        val ditOnly = cands().filter { it.path.startsWith("dit-") }
        val p = plan(null, 16, c = ditOnly).getOrThrow()
        assertEquals(mapOf("text_encoder" to "Qwen3-Embedding-0.6B-Q8_0.gguf", "lm" to "acestep-5Hz-lm-0.6B-Q8_0.gguf",
            "dit" to "dit-Q8_0.gguf", "vae" to "vae-BF16.gguf"), picked(p))
        assertTrue(p.picks.filter { it.slot.role != "dit" }.all { it.builtin })
        // Already on the phone: no fill.
        val have = setOf(Slot(Engine.ACESTEP, "text_encoder"), Slot(Engine.ACESTEP, "lm"), Slot(Engine.ACESTEP, "vae"))
        assertEquals(listOf("dit"), plan(null, 16, c = ditOnly, localSlots = have).getOrThrow().picks.map { it.slot.role })

        // Flash repo without a decoder, none on the phone: named as missing.
        val flash = listOf(AddModel.Candidate("f-lm-Q8_0.gguf", 5, null, "u1"), AddModel.Candidate("f-dit-Q8_0.gguf", 6, null, "u2"))
        val fa = mapOf("f-lm-Q8_0.gguf" to "acemusic-lm", "f-dit-Q8_0.gguf" to "acemusic-dit")
        val fp = AddModel.plan("x", repo, flash, fa, null, false, 16, emptyMap(), emptySet(), "See repo", null).getOrThrow()
        assertEquals(Engine.ACEMUSIC, fp.engine)
        assertEquals(listOf(Slot(Engine.ACEMUSIC, "decoder")), fp.missing)
        assertEquals("Audio decoder", fp.missing.single().label)
        val withDecoder = AddModel.plan("x", repo, flash, fa, null, false, 16, emptyMap(), setOf(Slot(Engine.ACEMUSIC, "decoder")), "See repo", null).getOrThrow()
        assertTrue(withDecoder.missing.isEmpty())
    }

    @Test fun errors() {
        fun fail(r: Result<AddModel.Plan>) = (r.exceptionOrNull() as FailureException).failure
        assertEquals(Failure.NoGguf, fail(plan(null, 16, c = emptyList())))
        assertEquals(Failure.WrongEngine, fail(plan(null, 16, a = arch.mapValues { "llama" })))
        assertEquals("Can't find that one. Check the name. It might also be private.", AddModel.message(Failure.NotFound))
        assertEquals("That model is gated on Hugging Face. SynthKit can't sign in to accept gated repos.", AddModel.message(Failure.Gated))
        assertEquals("That repo has no GGUF files, so SynthKit can't use it.", AddModel.message(Failure.NoGguf))
        assertEquals("Those files aren't for ACE-Step or ACE Music Flash.", AddModel.message(Failure.WrongEngine))
        assertEquals("No connection. Try again when you're online.", AddModel.message(Failure.Offline))
    }

    @Test fun nameClashAndPresent() {
        val p = plan(null, 16, local = mapOf("lm-Q8_0.gguf" to 999L, "dit-Q8_0.gguf" to 3_000_000_000L)).getOrThrow()
        val lm = p.picks.first { it.slot.role == "lm" }
        assertEquals("someone--lm-Q8_0.gguf", lm.localName)
        assertFalse(lm.present)
        assertTrue(p.picks.first { it.slot.role == "dit" }.present)
        assertFalse(p.toDownload.any { it.slot.role == "dit" })
    }

    @Test fun pickFilesMyself() {
        val p = plan(null, 16).getOrThrow()
        val slot = Slot(Engine.ACESTEP, "lm")
        assertEquals(4, p.choices.getValue(slot).size)
        assertFalse(p.choices.values.flatten().any { it.path.contains("readme") })
        val q = p.withChoice(slot, p.choices.getValue(slot).first { it.quant == "Q5_K_M" }, emptyMap())
        assertEquals("lm-Q5_K_M.gguf", picked(q)["lm"])
        assertEquals(listOf("text_encoder", "lm", "dit", "vae"), q.picks.map { it.slot.role })
    }

    @Test fun quantOfNames() {
        assertEquals("Q8_0", AddModel.quantOf("a/b-Q8_0.gguf"))
        assertEquals("Q4_K_M", AddModel.quantOf("model.q4_k_m.gguf"))
        assertEquals("BF16", AddModel.quantOf("vae_BF16.gguf"))
        assertEquals(null, AddModel.quantOf("model.gguf"))
    }

    @Test fun sourcesRoundTrip() {
        val s = AddModel.Source("someone/music-gguf", "someone/music-gguf", "someone/music-gguf", "acestep",
            listOf("lm" to "lm-Q8_0.gguf", "dit" to "someone--dit-Q8_0.gguf"), "mit", 123L)
        assertEquals(listOf(s), AddModel.sourcesFromJson(AddModel.sourcesToJson(listOf(s))))
        assertEquals(emptyList<AddModel.Source>(), AddModel.sourcesFromJson("{not json"))
        assertEquals(emptyList<AddModel.Source>(), AddModel.sourcesFromJson(null))
    }

    @Test fun aiPromptHasThePhone() {
        val t = AddModel.aiPrompt("Snapdragon 8 Elite", 16, "Hexagon NPU", 40)
        assertTrue(t.contains("Snapdragon 8 Elite, 16 GB RAM, Hexagon NPU, 40 GB free storage"))
        assertTrue(t.lines().last().contains("owner/repo @QUANT"))
        assertTrue(t.contains("Only recommend acestep.cpp GGUFs"))
        val f = AddModel.aiPrompt("Snapdragon 8 Elite", 16, "Hexagon NPU", 40, flash = true)
        assertTrue(f.contains("Only recommend acemusic.cpp GGUFs") && f.contains("fenced code block"))
    }

    @Test fun anAnswerInACodeBlockPastes() {
        assertEquals(Paste.Repo("someone/flash-gguf", "Q8_0"),
            AddModel.parse("It's a solid pick.\n\n```\nsomeone/flash-gguf @Q8_0\n```"))
    }

    @Test fun dehissFilterIsAnOptionalFlashSlot() {
        assertEquals(Slot(AddModel.Engine.ACEMUSIC, "hissyfilter"), AddModel.slotOf("hissyfilter"))
        val c = listOf("lm-Q8_0.gguf", "dit-Q8_0.gguf", "decoder-F16.gguf", "hissyfilter-F16.gguf").map {
            AddModel.Candidate(it, 100, null, AddModel.resolveUrl("someone/flash", it))
        }
        val a = mapOf("lm-Q8_0.gguf" to "acemusic-lm", "dit-Q8_0.gguf" to "acemusic-dit", "decoder-F16.gguf" to "acemusic-decoder",
            "hissyfilter-F16.gguf" to "hissyfilter")
        val p = AddModel.plan("t", "someone/flash", c, a, null, false, 12, emptyMap(), emptySet(), "other", null).getOrThrow()
        assertEquals(listOf("lm", "dit", "decoder", "hissyfilter"), p.picks.map { it.slot.role })
        assertTrue(p.missing.isEmpty())
        val without = AddModel.plan("t", "someone/flash", c.take(3), a, null, false, 12, emptyMap(), emptySet(), "other", null).getOrThrow()
        assertTrue(without.missing.isEmpty())
        // a pasted link to the official safetensors release is read as a file link
        val paste = AddModel.parse("https://huggingface.co/someone/filter/resolve/main/hissyfilter.safetensors")
        assertTrue(paste is AddModel.Paste.File)
    }
}
