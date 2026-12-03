package com.example

import com.example.pes.binary.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class PesBinaryParsersTest {

    @Test
    fun `wesys zlib compress and decompress round trip preserves payload and header`() {
        val payload = "PES2013_VERTEX_BLOCK_TEST_1234567890".repeat(12).toByteArray()
        val wrapped = PesZlibCodec.wrapWesys(payload)
        assertTrue(PesZlibCodec.isWesysZlib(wrapped))

        val unwrapped = PesZlibCodec.unwrapIfCompressed(wrapped)
        assertTrue(unwrapped.wasCompressed)
        assertTrue(unwrapped.hasWesysHeader)
        assertArrayEquals(payload, unwrapped.decompressedBytes)

        val rewrapped = PesZlibCodec.rewrap(unwrapped.decompressedBytes, unwrapped)
        val unwrapped2 = PesZlibCodec.unwrapIfCompressed(rewrapped)
        assertArrayEquals(payload, unwrapped2.decompressedBytes)
    }

    @Test
    fun `afs img archive parse extract and rebuild preserves sector alignment and valid TOC`() {
        val entry0 = "FACE_BINARY_0".repeat(300).toByteArray()
        val entry1 = "HAIR_BINARY_1".repeat(220).toByteArray()
        val imgBytes = AfsImgParser.buildArchive(
            listOf("face_01.bin" to entry0, "hair_01.bin" to entry1),
            includeFilenameDir = true
        )

        val parsed = AfsImgParser.parse(imgBytes)
        assertEquals(ValidationStatus.VERIFIED, parsed.validationStatus)
        assertEquals(2, parsed.fileCount)
        assertEquals("face_01.bin", parsed.entries[0].name)
        assertEquals(0L, parsed.entries[0].offset % AfsImgParser.SECTOR_ALIGNMENT)

        val extracted0 = AfsImgParser.extractEntryFromBytes(imgBytes, parsed.entries[0])
        assertArrayEquals(entry0, extracted0)

        // Streaming rebuild replacing entry 0 with larger payload
        val tempSrc = File.createTempFile("test_src", ".img")
        val tempOut = File.createTempFile("test_out", ".img")
        try {
            tempSrc.writeBytes(imgBytes)
            val newEntry0 = "MODIFIED_FACE_DATA".repeat(500).toByteArray()
            val report = AfsImgParser.rebuildStreaming(
                sourceFile = tempSrc,
                archive = parsed,
                replacements = mapOf(0 to newEntry0),
                outputFile = tempOut
            )
            assertTrue(report.isAllValid)
            val reparsed = AfsImgParser.parseFromFile(tempOut)
            assertEquals(ValidationStatus.VERIFIED, reparsed.validationStatus)
            assertArrayEquals(newEntry0, AfsImgParser.extractEntry(tempOut, reparsed.entries[0]))
            assertArrayEquals(entry1, AfsImgParser.extractEntry(tempOut, reparsed.entries[1]))
        } finally {
            tempSrc.delete()
            tempOut.delete()
        }
    }

    @Test
    fun `dds dxt1 dxt3 dxt5 bmp and tga round trip decode cleanly`() {
        val w = 16
        val h = 16
        val pixels = IntArray(w * h) { i ->
            val r = (i * 11) and 0xFF
            val g = (i * 7) and 0xFF
            val b = (i * 3) and 0xFF
            (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }

        for (fmt in listOf(TextureFormatKind.DDS_DXT1, TextureFormatKind.DDS_DXT3, TextureFormatKind.DDS_DXT5, TextureFormatKind.DDS_BGRA8888)) {
            val dds = DdsAndImageCodec.encodeDds(w, h, pixels, fmt, mipMapCount = 2)
            assertTrue(DdsAndImageCodec.isDds(dds))
            val decoded = DdsAndImageCodec.decodeDds(dds)
            assertNotNull(decoded)
            assertEquals(w, decoded!!.width)
            assertEquals(h, decoded.height)
            assertEquals(2, decoded.mipMapCount)
            assertEquals(fmt, decoded.sourceFormat)
        }

        val bmp = DdsAndImageCodec.encodeBmp(w, h, pixels)
        val bmpDecoded = DdsAndImageCodec.decodeBmp(bmp)
        assertNotNull(bmpDecoded)
        assertArrayEquals(pixels, bmpDecoded!!.argbPixels)

        val tga = DdsAndImageCodec.encodeTga(w, h, pixels)
        val tgaDecoded = DdsAndImageCodec.decodeTga(tga)
        assertNotNull(tgaDecoded)
        assertArrayEquals(pixels, tgaDecoded!!.argbPixels)
    }

    @Test
    fun `3d face mesh direct bin serialization modifies exact vertex floats and preserves structure`() {
        val workspace = PesTestWorkspaceGenerator.generateWorkspace()
        val model = Pes3dMeshCodec.parse(workspace.faceBinBytes)
        assertEquals(ValidationStatus.VERIFIED, model.validationStatus)
        assertEquals(MeshRole.FACE, model.role)
        assertTrue(model.vertexCount > 100)
        assertTrue(model.textures.isNotEmpty())

        val edited = model.cloneGeometry()
        val origX = edited.vertices[0]
        edited.vertices[0] = origX + 0.125f

        val serialized = Pes3dMeshCodec.serializeToBin(edited)
        val reparsed = Pes3dMeshCodec.parse(serialized)
        assertEquals(ValidationStatus.VERIFIED, reparsed.validationStatus)
        assertEquals(origX + 0.125f, reparsed.vertices[0], 0.0001f)
        assertEquals(model.vertexCount, reparsed.vertexCount)
        assertEquals(model.indexCountSafe(), reparsed.indexCountSafe())
    }

    @Test
    fun `unknown format bin refuses automatic mutation`() {
        val randomBytes = byteArrayOf(0x12, 0x34, 0x56, 0x78, 0x9A.toByte(), 0xBC.toByte(), 0x00, 0x11)
        val parsed = Pes3dMeshCodec.parse(randomBytes)
        assertEquals(ValidationStatus.UNKNOWN_FORMAT, parsed.validationStatus)
        assertThrows(IllegalArgumentException::class.java) {
            Pes3dMeshCodec.serializeToBin(parsed)
        }
    }

    @Test
    fun `edit bin parser updates player fields at exact offsets`() {
        val workspace = PesTestWorkspaceGenerator.generateWorkspace()
        val doc = EditBinParser.parse(workspace.editBinBytes)
        assertEquals(ValidationStatus.VERIFIED, doc.validationStatus)
        assertEquals(3, doc.players.size)

        val first = doc.players[0].copy(name = "Edited Striker", shirtName = "MODDED", faceBinId = 77)
        val updatedDoc = EditBinParser.updatePlayer(doc, first)
        val savedBytes = EditBinParser.serialize(updatedDoc)
        val reparsed = EditBinParser.parse(savedBytes)

        assertEquals(ValidationStatus.VERIFIED, reparsed.validationStatus)
        assertEquals("Edited Striker", reparsed.players[0].name)
        assertEquals("MODDED", reparsed.players[0].shirtName)
        assertEquals(77, reparsed.players[0].faceBinId)
    }

    private fun PesMeshModel.indexCountSafe(): Int = indices.size
}
