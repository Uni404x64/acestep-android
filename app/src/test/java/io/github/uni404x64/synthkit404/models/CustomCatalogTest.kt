package io.github.uni404x64.synthkit404.models

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomCatalogTest {
    private fun ok(text: String) = (CustomCatalog.parse(text) as CustomCatalog.Result.Ok).catalog
    private fun bad(text: String) = (CustomCatalog.parse(text) as CustomCatalog.Result.Bad).message

    @Test fun templateIsValid() {
        val c = ok(CustomCatalog.TEMPLATE)
        assertEquals(2, c.entries.size)
        assertEquals(1, c.packs.size)
    }

    @Test fun newEntryIsAddedWithItsEngineRoleAndUrl() {
        val c = ok("""{"schema_version":1,"entries":[{"id":"ft","engine":"acestep","role":"dit",
            "filename":"ft-Q8_0.gguf","url":"https://huggingface.co/owner/repo/resolve/main/model.gguf"}]}""")
        val e = c.added(CustomCatalog.builtinIds()).single()
        assertEquals(ModelRole.DIT, e.aceRole)
        assertEquals("ft", e.variant)
        assertEquals("Q8_0", e.quant)
        assertEquals("Custom", e.licenseLabel)
        val rf = e.toRemote()
        assertEquals("ft-Q8_0.gguf", rf.name)
        assertEquals("https://huggingface.co/owner/repo/resolve/main/model.gguf", rf.url)
        assertEquals(0L, rf.size)  // no size: the server's length is used
    }

    @Test fun builtinIdOverridesOrHides() {
        val c = ok("""{"entries":[
            {"id":"acestep-v15-turbo-Q8_0","url":"https://example.org/mirror/turbo.gguf"},
            {"id":"acestep-v15-base-Q4_K_M","disabled":true}]}""")
        val live = RemoteFile("acestep-v15-turbo-Q8_0.gguf", 100L, "a".repeat(64))
        val r = c.resolve(live.name, live)!!
        assertEquals("https://example.org/mirror/turbo.gguf", r.url)
        assertEquals(100L, r.size)            // not named in the override: kept
        assertEquals(live.sha256, r.sha256)
        assertTrue(c.isDisabled("acestep-v15-base-Q4_K_M.gguf"))
        assertNull(c.resolve("acestep-v15-base-Q4_K_M.gguf", null))
        assertTrue(c.added(CustomCatalog.builtinIds()).isEmpty())
    }

    @Test fun errorsNameTheFieldOrLine() {
        assertTrue(bad("""{"entries":[{"id":"x","engine":"acestep","role":"dit","filename":"x.gguf","url":"ftp://a"}]}""")
            .startsWith("entries[0].url"))
        assertTrue(bad("""{"entries":[{"id":"x","engine":"acestep","role":"dit","filename":"x.gguf","url":"http://a/b.gguf"}]}""")
            .contains("https"))
        assertTrue(bad("""{"entries":[{"id":"x","engine":"nope","role":"dit","filename":"x.gguf"}]}""").startsWith("entries[0].engine"))
        assertTrue(bad("""{"entries":[{"id":"x","engine":"acemusic","role":"vae","filename":"x.gguf"}]}""").startsWith("entries[0].role"))
        assertTrue(bad("""{"entries":[{"id":"x","engine":"acestep","role":"lm","filename":"../x.gguf"}]}""").startsWith("entries[0].filename"))
        assertTrue(bad("""{"entries":[{"id":"x","engine":"acestep","role":"lm"}]}""").startsWith("entries[0].filename"))
        assertTrue(bad("""{"entries":[{"id":"a","engine":"acestep","role":"lm","filename":"a.gguf"},
            {"id":"a","engine":"acestep","role":"lm","filename":"b.gguf"}]}""").contains("twice"))
        assertTrue(bad("""{"entries":[],"packs":[{"id":"p","entries":["nope"]}]}""").startsWith("packs[0].entries[0]"))
        assertTrue(bad("""{"schema_version":2,"entries":[]}""").startsWith("schema_version"))
        assertTrue(bad("""{"entries":[{"id":"x","engine":"acestep","role":"lm","filename":"x.gguf","sha256":"zz"}]}""").contains("sha256"))
        val syntax = bad("{\n  \"entries\": [\n    {\"id\": \"x\",,}\n  ]\n}")
        assertTrue(syntax, syntax.startsWith("JSON syntax error at line 3"))
    }

    @Test fun loadFallsBackOnErrorAndMissingFileIsNone() {
        val none = CustomCatalog.load(null)
        assertFalse(none.present)
        assertNull(none.catalog)
        val broken = CustomCatalog.load("{nope")
        assertTrue(broken.present)
        assertNull(broken.catalog)
        assertNotNull(broken.error)
    }

    @Test fun packsMixCustomAndBuiltinAndSkipSideloadOnly() {
        val c = ok("""{"entries":[
            {"id":"ft","engine":"acestep","role":"dit","filename":"ft-Q8_0.gguf","url":"https://example.org/ft.gguf","size_bytes":5},
            {"id":"local","engine":"acemusic","role":"decoder","filename":"local.gguf","url":null}],
          "packs":[{"id":"p","label":"P","entries":["ft","vae-BF16","local"]}]}""")
        val files = c.packFiles(c.packs.single(), null)
        assertEquals(listOf("ft-Q8_0.gguf", "vae-BF16.gguf"), files.map { it.name })
        assertEquals(5L, files[0].size)
        assertNull(files[1].url)  // built-in: the repo's own url
    }

    @Test fun ggufArchitectureGivesTheRole() {
        assertEquals(ModelRole.DIT, ModelRole.ofArch("acestep-dit"))
        assertEquals(ModelRole.TEXT_ENCODER, ModelRole.ofArch("acestep-text-enc"))
        assertNull(ModelRole.ofArch("acemusic-dit"))
    }
}
