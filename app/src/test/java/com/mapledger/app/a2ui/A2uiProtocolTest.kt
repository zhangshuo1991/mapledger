package com.mapledger.app.a2ui

import org.junit.Assert.*
import org.junit.Test

class A2uiProtocolTest {
    @Test
    fun parsesV09StreamAndResolvesTemplates() {
        val lines = listOf(
            ": sse keepalive",
            "",
            "data: {\"version\":\"v0.9\",\"createSurface\":{\"surfaceId\":\"s1\",\"catalogId\":\"mapledger.spatial.v1\"}}",
            "data: {\"version\":\"v0.9\",\"updateDataModel\":{\"surfaceId\":\"s1\",\"path\":\"/\",\"value\":{\"city\":\"上海\",\"count\":3}}}",
            "data: {\"version\":\"v0.9\",\"updateComponents\":{\"surfaceId\":\"s1\",\"components\":[{\"id\":\"root\",\"component\":\"Column\",\"children\":[\"t1\"]},{\"id\":\"t1\",\"component\":\"Text\",\"text\":\"欢迎来到\${/city} · \${/count}站\",\"variant\":\"h2\"}]}}",
            "data: [DONE]",
        )
        var surfaces = emptyMap<String, A2uiSurfaceState>()
        for (line in lines) {
            A2uiParser.parseLine(line)?.let { msg ->
                surfaces = A2uiParser.applyMessage(surfaces, msg)
            }
        }
        val s1 = surfaces["s1"]
        assertNotNull(s1)
        assertEquals("mapledger.spatial.v1", s1!!.catalogId)
        assertEquals("root", s1.rootId)
        val t1 = s1.components["t1"]!!
        assertEquals("欢迎来到上海 · 3站", A2uiParser.resolveString(t1.props["text"], s1.dataModel))
    }

    @Test
    fun parsesV08AliasesAndDeleteSurface() {
        val u = A2uiParser.parseLine(
            """{"surfaceUpdate":{"surfaceId":"legacy","components":[{"id":"root","component":{"Text":{"text":{"literalString":"Hi"}}}}]}}"""
        )
        assertTrue(u is A2uiMessage.UpdateComponents)
        val dm = A2uiParser.parseLine(
            """{"dataModelUpdate":{"surfaceId":"legacy","contents":[{"key":"user","valueString":"Alice"}]}}"""
        )
        assertTrue(dm is A2uiMessage.UpdateDataModel)

        var surfaces = emptyMap<String, A2uiSurfaceState>()
        surfaces = A2uiParser.applyMessage(surfaces, u!!)
        surfaces = A2uiParser.applyMessage(surfaces, dm!!)
        assertEquals("Alice", surfaces["legacy"]!!.dataModel["user"])
        assertEquals("Hi", A2uiParser.resolveString(surfaces["legacy"]!!.components["root"]!!.props["text"], surfaces["legacy"]!!.dataModel))

        val del = A2uiParser.parseLine("""{"deleteSurface":{"surfaceId":"legacy"}}""")!!
        surfaces = A2uiParser.applyMessage(surfaces, del)
        assertNull(surfaces["legacy"])
    }
}
