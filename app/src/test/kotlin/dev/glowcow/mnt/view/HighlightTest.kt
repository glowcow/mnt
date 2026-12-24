package dev.glowcow.mnt.view

import dev.glowcow.mnt.view.code.Languages
import dev.glowcow.mnt.view.code.Lexer
import dev.glowcow.mnt.view.code.Tone
import dev.glowcow.mnt.view.html.CodeHtml
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The colouring of code: which stretch of a line takes which tone, and the HTML made of it. */
class HighlightTest {
    private fun tones(lexer: Lexer, text: String): Map<String, Tone> = lexer.lex(text).associate { text.substring(it.start, it.end) to it.tone }

    @Test
    fun kotlin() {
        val found = tones(Languages.of("a.kt")!!.lexer, "fun main() {\n    // say hi\n    val n = 42\n    println(\"hi \$n\")\n}\n")
        assertEquals(Tone.KEYWORD, found["fun"])
        assertEquals(Tone.FUNC, found["main"])
        assertEquals(Tone.COMMENT, found["// say hi"])
        assertEquals(Tone.NUMBER, found["42"])
        assertEquals(Tone.STRING, found["\"hi \$n\""])
    }

    @Test
    fun python() {
        val found = tones(Languages.of("a.py")!!.lexer, "@cache\ndef f(x=None):\n    return f'{x}' + \"\"\"doc\nmore\"\"\"\n")
        assertEquals(Tone.META, found["@cache"])
        assertEquals(Tone.FUNC, found["f"])
        assertEquals(Tone.LITERAL, found["None"])
        assertEquals(Tone.STRING, found["f'{x}'"])
        assertEquals(Tone.STRING, found["\"\"\"doc\nmore\"\"\""])
    }

    @Test
    fun shell() {
        val found = tones(Languages.of("run.sh")!!.lexer, "#!/bin/sh\nif [ -n \"\$HOME\" ]; then echo \$1 # done\nfi\n")
        assertEquals(Tone.COMMENT, found["#!/bin/sh"])
        assertEquals(Tone.KEYWORD, found["if"])
        assertEquals(Tone.STRING, found["\"\$HOME\""])
        assertEquals(Tone.VARIABLE, found["\$1"])
        assertEquals(Tone.COMMENT, found["# done"])
    }

    @Test
    fun json() {
        val found = tones(Languages.of("a.json")!!.lexer, "{\"name\": \"mnt\", \"n\": 1.5e3, \"ok\": true, \"none\": null}")
        assertEquals(Tone.ATTR, found["\"name\""])
        assertEquals(Tone.STRING, found["\"mnt\""])
        assertEquals(Tone.NUMBER, found["1.5e3"])
        assertEquals(Tone.LITERAL, found["true"])
        assertEquals(Tone.LITERAL, found["null"])
    }

    @Test
    fun yaml() {
        val found = tones(Languages.of("ci.yml")!!.lexer, "# ci\nimage: alpine:3.24\nlist:\n  - name: \"x\"\n    on: true\nscript: |\n  echo one\n  echo two\nport: 8080\n")
        assertEquals(Tone.COMMENT, found["# ci"])
        assertEquals(Tone.ATTR, found["image"])
        assertEquals(Tone.ATTR, found["name"])
        assertEquals(Tone.STRING, found["\"x\""])
        assertEquals(Tone.LITERAL, found["true"])
        assertEquals(Tone.STRING, found["  echo one"])
        assertEquals(Tone.NUMBER, found["8080"])
    }

    @Test
    fun xml() {
        val found = tones(Languages.of("a.xml")!!.lexer, "<?xml version=\"1.0\"?>\n<!-- c --><root id=\"1\">&amp;</root>")
        assertEquals(Tone.META, found["<?xml version=\"1.0\"?>"])
        assertEquals(Tone.COMMENT, found["<!-- c -->"])
        assertEquals(Tone.TAG, found["root"])
        assertEquals(Tone.ATTR, found["id"])
        assertEquals(Tone.STRING, found["\"1\""])
        assertEquals(Tone.LITERAL, found["&amp;"])
    }

    @Test
    fun html() {
        val found = tones(Languages.of("i.html")!!.lexer, "<script>const a = 1;</script><style>p { color: red; }</style>")
        assertEquals(Tone.KEYWORD, found["const"])
        assertEquals(Tone.ATTR, found["color"])
        assertEquals(Tone.TAG, found["p"])
    }

    @Test
    fun ini() {
        val found = tones(Languages.of("app.service")!!.lexer, "[Unit]\n; note\nDescription=Mnt \${HOME}\nRestart=on\n")
        assertEquals(Tone.SECTION, found["[Unit]"])
        assertEquals(Tone.COMMENT, found["; note"])
        assertEquals(Tone.ATTR, found["Description"])
        assertEquals(Tone.VARIABLE, found["\${HOME}"])
        assertEquals(Tone.LITERAL, found["on"])
    }

    @Test
    fun routeros() {
        val found = tones(Languages.of("export.rsc")!!.lexer, "# by RouterOS\n/ip firewall filter\nadd action=accept chain=input comment=\"ok\" dst-port=22\n:local x \$y\n")
        assertEquals(Tone.COMMENT, found["# by RouterOS"])
        assertEquals(Tone.SECTION, found["/ip"])
        assertEquals(Tone.SECTION, found["firewall"])
        assertEquals(Tone.FUNC, found["add"])
        assertEquals(Tone.ATTR, found["action"])
        assertEquals(Tone.STRING, found["\"ok\""])
        assertEquals(Tone.NUMBER, found["22"])
        assertEquals(Tone.KEYWORD, found[":local"])
        assertEquals(Tone.VARIABLE, found["\$y"])
    }

    @Test
    fun diffAndLog() {
        val diff = tones(Languages.of("a.diff")!!.lexer, "--- a\n+++ b\n@@ -1 +1 @@\n-old\n+new\n")
        assertEquals(Tone.REMOVED, diff["-old"])
        assertEquals(Tone.ADDED, diff["+new"])
        assertEquals(Tone.SECTION, diff["@@ -1 +1 @@"])
        val log = tones(Languages.of("app.log")!!.lexer, "2026-10-14 22:33:12 ERROR boom\n10:00:01 WARN slow")
        assertEquals(Tone.NUMBER, log["2026-10-14 22:33:12"])
        assertEquals(Tone.ERROR, log["ERROR"])
        assertEquals(Tone.WARNING, log["WARN"])
    }

    @Test
    fun namesAndScripts() {
        assertEquals("Dockerfile", Languages.of("Dockerfile")!!.name)
        assertEquals("Makefile", Languages.of("Makefile")!!.name)
        assertEquals("Shell", Languages.of(".bashrc")!!.name)
        assertEquals("Properties", Languages.of(".env.local")!!.name)
        assertEquals("Python", Languages.ofScript("#!/usr/bin/env python3")!!.name)
        assertNull(Languages.of("photo.jpg"))
        assertEquals(Format.TEXT, Format.of("main.go"))
        assertEquals(Format.UNKNOWN, Format.of("NOTES"))
        assertNull(Format.of("movie.mkv"))
        assertEquals(Format.DJVU, Format.of("book.djvu"))
    }

    @Test
    fun codeHtml() {
        val html = CodeHtml.render("a = \"\"\"x\ny\"\"\"\n\nb", Languages.PYTHON, first = 7)
        // A string over a line break is closed before it and opened again after; the breaks stay in the text.
        assertTrue(html, html.contains("<span class=\"s\">\"\"\"x</span>\n</span><span class=\"r\"><span class=\"s\">y\"\"\"</span>"))
        assertEquals(4, Regex("class=\"r\"").findAll(html).count())
        assertTrue(html.contains("--first:6;--gw:2ch"))
        assertTrue(CodeHtml.render("<b>&", Languages.PYTHON).contains("&lt;b&gt;&amp;"))
    }

    @Test
    fun encodings() {
        val cyrillic = "Привет, мир".toByteArray(charset("windows-1251"))
        assertEquals("windows-1251", Texts.charset(cyrillic).name())
        assertEquals("UTF-8", Texts.charset("Привет".toByteArray()).name())
        // A character cut at the end of what was read does not turn UTF-8 into something else.
        val cut = "Привет".toByteArray().copyOf(5)
        assertEquals("UTF-8", Texts.charset(cut).name())
        assertTrue(Texts.isText("plain text\n".toByteArray()))
        assertTrue(!Texts.isText(byteArrayOf(0x50, 0x4B, 3, 4, 0, 0, 0)))
    }
}
