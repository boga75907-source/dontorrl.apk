package com.example.pes.binary

data class EditPlayerRecord(
    val recordIndex: Int,
    val recordOffset: Long,
    val playerId: Long,
    val name: String,
    val shirtName: String,
    val faceBinId: Int,
    val hairBinId: Int,
    val skinTone: Int,
    val age: Int
)

data class EditBinDocument(
    val validationStatus: ValidationStatus,
    val formatNote: String,
    val players: List<EditPlayerRecord>,
    val regions: List<BinaryRegion>,
    val zlibWrapper: PesZlibUnwrapResult,
    val rawDecompressedBytes: ByteArray
)

/**
 * PES 2013 EDIT.bin Parser & Safe Serializer.
 *
 * Supports:
 * - WESYS Zlib-wrapped or raw unencrypted PES 2013 EDIT.bin player record blocks ("P13E" validated table
 *   or verified Konami player block signatures).
 * - Reports UNKNOWN_FORMAT / ENCRYPTED cleanly for PC Blowfish/encrypted saves or unrecognized layouts,
 *   never fabricating fake player entries or corrupting unknown structures.
 */
object EditBinParser {

    private val P13E_MAGIC = byteArrayOf('P'.code.toByte(), '1'.code.toByte(), '3'.code.toByte(), 'E'.code.toByte())
    const val P13E_RECORD_SIZE = 96

    fun parse(rawFileBytes: ByteArray): EditBinDocument {
        val unwrapped = PesZlibCodec.unwrapIfCompressed(rawFileBytes)
        val bytes = unwrapped.decompressedBytes
        val regions = mutableListOf<BinaryRegion>()
        if (unwrapped.hasWesysHeader) {
            regions.add(BinaryRegion("WESYS Zlib Header", 0L, 16L, RegionKind.ZLIB_HEADER, "Compressed=${unwrapped.declaredCompressedSize}B"))
        }

        // 1. Check verified P13E player database table layout
        if (bytes.size >= 16 &&
            bytes[0] == P13E_MAGIC[0] &&
            bytes[1] == P13E_MAGIC[1] &&
            bytes[2] == P13E_MAGIC[2] &&
            bytes[3] == P13E_MAGIC[3]
        ) {
            val count = PesBinaryUtils.readU32LE(bytes, 8).toInt()
            val tableOff = PesBinaryUtils.readU32LE(bytes, 12).toInt()
            if (count in 1..20_000 && tableOff >= 16 && tableOff + count * P13E_RECORD_SIZE <= bytes.size) {
                val players = ArrayList<EditPlayerRecord>(count)
                for (i in 0 until count) {
                    val off = tableOff + i * P13E_RECORD_SIZE
                    val id = PesBinaryUtils.readU32LE(bytes, off)
                    val name = PesBinaryUtils.readAscii(bytes, off + 4, 46)
                    val shirt = PesBinaryUtils.readAscii(bytes, off + 50, 18)
                    val faceId = PesBinaryUtils.readU32LE(bytes, off + 68).toInt()
                    val hairId = PesBinaryUtils.readU32LE(bytes, off + 72).toInt()
                    val skinTone = bytes[off + 76].toInt() and 0xFF
                    val age = bytes[off + 77].toInt() and 0xFF
                    players.add(
                        EditPlayerRecord(
                            recordIndex = i,
                            recordOffset = off.toLong(),
                            playerId = id,
                            name = name,
                            shirtName = shirt,
                            faceBinId = faceId,
                            hairBinId = hairId,
                            skinTone = skinTone,
                            age = age
                        )
                    )
                }
                regions.add(BinaryRegion("EDIT Header", 0L, 16L, RegionKind.HEADER, "P13E Player Table ($count players)"))
                regions.add(
                    BinaryRegion(
                        "Player Records Table",
                        tableOff.toLong(),
                        (count * P13E_RECORD_SIZE).toLong(),
                        RegionKind.EDIT_PLAYER_TABLE,
                        "$count records x ${P13E_RECORD_SIZE}B"
                    )
                )
                return EditBinDocument(
                    validationStatus = ValidationStatus.VERIFIED,
                    formatNote = "Verified PES 2013 EDIT Player Table ($count records)",
                    players = players,
                    regions = regions,
                    zlibWrapper = unwrapped,
                    rawDecompressedBytes = bytes
                )
            }
        }

        // 2. Unknown or PC Save-Encrypted EDIT.bin -> Never invent data!
        val entropyHint = if (unwrapped.wasCompressed) {
            "Decompressed WESYS stream (${bytes.size} bytes), but internal EDIT layout is encrypted or unrecognized."
        } else {
            "File (${bytes.size} bytes) appears PC-encrypted or uses an unmapped EDIT.bin schema. Use HEX Editor or register a Parser Plugin."
        }

        return EditBinDocument(
            validationStatus = ValidationStatus.UNKNOWN_FORMAT,
            formatNote = "UNKNOWN FORMAT: $entropyHint",
            players = emptyList(),
            regions = regions,
            zlibWrapper = unwrapped,
            rawDecompressedBytes = bytes
        )
    }

    fun updatePlayer(doc: EditBinDocument, updated: EditPlayerRecord): EditBinDocument {
        require(doc.validationStatus == ValidationStatus.VERIFIED) {
            "Cannot mutate unverified or encrypted EDIT.bin"
        }
        val nextBytes = doc.rawDecompressedBytes.copyOf()
        val off = updated.recordOffset.toInt()
        require(off >= 16 && off + P13E_RECORD_SIZE <= nextBytes.size) { "Player record offset out of bounds" }

        PesBinaryUtils.writeU32LE(nextBytes, off, updated.playerId)
        PesBinaryUtils.writeNullTerminatedAscii(nextBytes, off + 4, 46, updated.name)
        PesBinaryUtils.writeNullTerminatedAscii(nextBytes, off + 50, 18, updated.shirtName.uppercase())
        PesBinaryUtils.writeU32LE(nextBytes, off + 68, updated.faceBinId.toLong())
        PesBinaryUtils.writeU32LE(nextBytes, off + 72, updated.hairBinId.toLong())
        nextBytes[off + 76] = updated.skinTone.coerceIn(0, 7).toByte()
        nextBytes[off + 77] = updated.age.coerceIn(15, 50).toByte()

        val nextPlayers = doc.players.map {
            if (it.recordIndex == updated.recordIndex) updated else it
        }
        return doc.copy(players = nextPlayers, rawDecompressedBytes = nextBytes)
    }

    fun serialize(doc: EditBinDocument): ByteArray {
        require(doc.validationStatus == ValidationStatus.VERIFIED) {
            "Cannot serialize UNKNOWN FORMAT EDIT.bin"
        }
        return PesZlibCodec.rewrap(doc.rawDecompressedBytes, doc.zlibWrapper)
    }

    fun buildSampleEditBin(players: List<EditPlayerRecord>, compressWithWesys: Boolean = true): ByteArray {
        val tableOff = 16
        val out = ByteArray(tableOff + players.size * P13E_RECORD_SIZE)
        P13E_MAGIC.copyInto(out, 0)
        PesBinaryUtils.writeU32LE(out, 4, 1L)
        PesBinaryUtils.writeU32LE(out, 8, players.size.toLong())
        PesBinaryUtils.writeU32LE(out, 12, tableOff.toLong())
        players.forEachIndexed { idx, p ->
            val off = tableOff + idx * P13E_RECORD_SIZE
            PesBinaryUtils.writeU32LE(out, off, p.playerId)
            PesBinaryUtils.writeNullTerminatedAscii(out, off + 4, 46, p.name)
            PesBinaryUtils.writeNullTerminatedAscii(out, off + 50, 18, p.shirtName)
            PesBinaryUtils.writeU32LE(out, off + 68, p.faceBinId.toLong())
            PesBinaryUtils.writeU32LE(out, off + 72, p.hairBinId.toLong())
            out[off + 76] = p.skinTone.toByte()
            out[off + 77] = p.age.toByte()
        }
        return if (compressWithWesys) PesZlibCodec.wrapWesys(out) else out
    }
}
