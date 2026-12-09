package space.sgu.next.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import space.sgu.next.core.storage.JsonCodec
import space.sgu.next.core.storage.obj
import space.sgu.next.core.storage.string
import space.sgu.next.data.character.CardCodec
import space.sgu.next.data.character.CardFields
import space.sgu.next.data.character.RisuCardExporter
import space.sgu.next.data.character.RisuExportFormat
import java.io.ByteArrayInputStream
import java.io.File
import java.util.Base64
import java.util.zip.ZipInputStream

class RisuCardExporterTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val tinyPng: ByteArray = Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNkYAAAAAYAAjCB0C8AAAAASUVORK5CYII=",
    )

    private fun sampleCard(): JsonObject {
        val base = CardCodec.blankCard("리네", "작성자")
        val data = base.obj("data")!!
        val withDesc = CardCodec.setAt(data, CardFields.DESCRIPTION, JsonPrimitive("기사단장 리네"))
        val withRegex = CardCodec.setAt(
            withDesc,
            CardFields.REGEX_SCRIPTS,
            JsonArray(
                listOf(
                    buildJsonObject {
                        put("comment", "테스트 정규식")
                        put("in", "foo")
                        put("out", "bar")
                        put("type", "editdisplay")
                        put("flag", "g")
                    },
                ),
            ),
        )
        return JsonObject(base + ("data" to withRegex))
    }

    @Test
    fun charxExportContainsCardJsonModuleRisumAndMainIcon() {
        val charDir = tmp.newFolder("c1")
        File(charDir, "icon.png").writeBytes(tinyPng)

        val result = RisuCardExporter.export(
            characterId = "c1",
            card = sampleCard(),
            characterDir = charDir,
            imageDoc = null,
            imageGenRepository = null,
            format = RisuExportFormat.Charx,
        )

        assertEquals("리네.charx", result.fileName)
        assertTrue(CardCodec.isZip(result.bytes))

        val entries = mutableMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(result.bytes)).use { zis ->
            while (true) {
                val e = zis.nextEntry ?: break
                entries[e.name] = zis.readBytes()
                zis.closeEntry()
            }
        }
        assertTrue("card.json" in entries)
        assertTrue("module.risum" in entries)
        assertTrue(entries.keys.any { it.startsWith("assets/icon/image/main.") })

        // module.risum magic header: 0x6F, 0x00
        val risum = entries.getValue("module.risum")
        assertEquals(111.toByte(), risum[0])
        assertEquals(0.toByte(), risum[1])

        // card.json in CHARX must strip triggerscript & customScripts (moved to module.risum)
        val parsedCard = JsonCodec.parseObjectOrNull(String(entries.getValue("card.json"), Charsets.UTF_8))!!
        val risuai = parsedCard.obj("data")?.obj("extensions")?.obj("risuai")!!
        assertFalse("triggerscript" in risuai)
        assertFalse("customScripts" in risuai)
    }

    @Test
    fun pngExportRoundTripsThroughCardCodecReadPngCard() {
        val charDir = tmp.newFolder("c2")
        File(charDir, "icon.png").writeBytes(tinyPng)

        val result = RisuCardExporter.export(
            characterId = "c2",
            card = sampleCard(),
            characterDir = charDir,
            imageDoc = null,
            imageGenRepository = null,
            format = RisuExportFormat.Png,
        )

        assertEquals("리네.png", result.fileName)
        assertTrue(CardCodec.isPng(result.bytes))
        val parsed = CardCodec.readPngCard(result.bytes)
        assertEquals("리네", parsed.obj("data")?.string("name"))
        assertEquals("기사단장 리네", parsed.obj("data")?.string("description"))
    }

    @Test
    fun jsonExportInlinesIconAsBase64DataUri() {
        val charDir = tmp.newFolder("c3")
        File(charDir, "icon.png").writeBytes(tinyPng)

        val result = RisuCardExporter.export(
            characterId = "c3",
            card = sampleCard(),
            characterDir = charDir,
            imageDoc = null,
            imageGenRepository = null,
            format = RisuExportFormat.Json,
        )

        assertEquals("리네_export.json", result.fileName)
        val parsed = JsonCodec.parseObjectOrNull(String(result.bytes, Charsets.UTF_8))!!
        val assets = parsed.obj("data")?.get("assets") as JsonArray
        assertTrue(assets.isNotEmpty())
        val firstUri = (assets[0] as JsonObject).string("uri")
        assertTrue(firstUri.startsWith("data:application/octet-stream;base64,"))
    }
}
