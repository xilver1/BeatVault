package com.beatvault.engine.export

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class UsbStateCodecTest {

    private val sample = state(
        listOf(UsbPlaylist("6f1c", "Techno Peak", listOf(h(1), h(2)), "2026-12-01T20:00:00Z")),
        files = mapOf(UsbLayout.EXPORT_PDB to FileRecord(245760, "9f00000000000000")),
    )

    @Test
    fun roundTrip() {
        val decoded = UsbStateCodec.decode(UsbStateCodec.encode(sample))
        assertEquals(UsbStateCodec.Decoded.Ok(sample), decoded)
    }

    @Test
    fun usesDocumentedFieldNames() {
        val text = UsbStateCodec.encode(sample)
        for (key in listOf("\"format\": 2", "\"user_id\"", "\"exported_at\"", "\"app_version\"", "\"source_id\"", "\"synced_at\"")) {
            assert(key in text) { "missing $key in\n$text" }
        }
    }

    @Test
    fun newerFormatIsReportedNotParsed() =
        assertEquals(UsbStateCodec.Decoded.UnsupportedFormat(3), UsbStateCodec.decode("""{"format":3,"whatever":true}"""))

    @Test
    fun garbageIsCorrupt() {
        assertEquals(UsbStateCodec.Decoded.Corrupt, UsbStateCodec.decode("not json"))
        assertEquals(UsbStateCodec.Decoded.Corrupt, UsbStateCodec.decode("""{"server":"x"}"""))
        assertEquals(UsbStateCodec.Decoded.Corrupt, UsbStateCodec.decode("""{"format":1}"""))
    }
}

class ManifestSerializationTest {
    @Test
    fun decodesBothSourceKindsAsTheServerSendsThem() {
        val json = """
            {"entries":[
              {"usb_path":"PIONEER/rekordbox/export.pdb","size":4096,"source":{"kind":"staging"}},
              {"usb_path":"PIONEER/DEVSETTING.DAT","size":160,"source":{"kind":"staging","hash":"00000000000000aa"}},
              {"usb_path":"Contents/ab12cd34ef56ab78.flac","size":41234567,"source":{"kind":"raw","hash":"ab12cd34ef56ab78"}}
            ]}
        """.trimIndent()
        val m = Json.decodeFromString(Manifest.serializer(), json)
        assertEquals(Source.Staging(null), m.entries[0].source)
        assertEquals(Source.Staging("00000000000000aa"), m.entries[1].source)
        assertEquals(Source.Raw("ab12cd34ef56ab78"), m.entries[2].source)
    }
}
