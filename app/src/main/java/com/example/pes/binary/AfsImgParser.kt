package com.example.pes.binary

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest

data class AfsEntry(
    val index: Int,
    val name: String,
    val offset: Long,
    val size: Long,
    val detectedFormat: PesFileFormat = PesFileFormat.UNKNOWN_FORMAT,
    val hasDirectoryMetadata: Boolean = false
)

data class AfsArchive(
    val fileCount: Int,
    val entries: List<AfsEntry>,
    val filenameDirOffset: Long?,
    val filenameDirSize: Long?,
    val totalFileSize: Long,
    val validationStatus: ValidationStatus,
    val regions: List<BinaryRegion>,
    val notes: List<String>
)

object AfsImgParser {

    const val AFS_MAGIC = 0x00534641L // "AFS\0" in LE
    const val SECTOR_ALIGNMENT = 2048L

    fun isAfsHeader(header: ByteArray): Boolean {
        if (header.size < 8) return false
        return header[0] == 'A'.code.toByte() &&
            header[1] == 'F'.code.toByte() &&
            header[2] == 'S'.code.toByte() &&
            header[3] == 0.toByte()
    }

    fun parse(data: ByteArray): AfsArchive {
        if (data.size < 8 || !isAfsHeader(data)) {
            return AfsArchive(
                fileCount = 0,
                entries = emptyList(),
                filenameDirOffset = null,
                filenameDirSize = null,
                totalFileSize = data.size.toLong(),
                validationStatus = ValidationStatus.UNKNOWN_FORMAT,
                regions = emptyList(),
                notes = listOf("Missing AFS\\0 header magic")
            )
        }
        val fileCount = PesBinaryUtils.readU32LE(data, 4).toInt()
        if (fileCount <= 0 || fileCount > 200_000 || 8L + fileCount * 8L > data.size) {
            return AfsArchive(
                fileCount = fileCount,
                entries = emptyList(),
                filenameDirOffset = null,
                filenameDirSize = null,
                totalFileSize = data.size.toLong(),
                validationStatus = ValidationStatus.CORRUPTED,
                regions = emptyList(),
                notes = listOf("Invalid AFS file count: $fileCount")
            )
        }

        val tocEnd = 8 + fileCount * 8
        var dirOffset: Long? = null
        var dirSize: Long? = null
        if (tocEnd + 8 <= data.size) {
            val candOffset = PesBinaryUtils.readU32LE(data, tocEnd)
            val candSize = PesBinaryUtils.readU32LE(data, tocEnd + 4)
            if (candOffset > 0 && candSize >= fileCount * 48L && candOffset + candSize <= data.size) {
                dirOffset = candOffset
                dirSize = candSize
            }
        }

        val notes = mutableListOf<String>()
        var allBoundsValid = true
        val entries = ArrayList<AfsEntry>(fileCount)
        for (i in 0 until fileCount) {
            val entryOffset = PesBinaryUtils.readU32LE(data, 8 + i * 8)
            val entrySize = PesBinaryUtils.readU32LE(data, 8 + i * 8 + 4)
            val valid = entryOffset >= 0 && entrySize >= 0 && entryOffset + entrySize <= data.size
            if (!valid && entrySize > 0) {
                allBoundsValid = false
                notes.add("Entry #$i out of bounds (offset=$entryOffset, size=$entrySize)")
            }
            val rawName = if (dirOffset != null) {
                val nameOff = (dirOffset + i * 48L).toInt()
                PesBinaryUtils.readAscii(data, nameOff, 32).ifBlank { "unnamed_${"%05d".format(i)}.bin" }
            } else {
                "entry_${"%05d".format(i)}.bin"
            }
            val probe = if (valid && entrySize > 0) {
                val probeLen = minOf(64, entrySize.toInt())
                data.copyOfRange(entryOffset.toInt(), entryOffset.toInt() + probeLen)
            } else {
                ByteArray(0)
            }
            val fmt = PesSignatureDetector.detectFormat(probe, rawName)
            entries.add(
                AfsEntry(
                    index = i,
                    name = rawName,
                    offset = entryOffset,
                    size = entrySize,
                    detectedFormat = fmt,
                    hasDirectoryMetadata = dirOffset != null
                )
            )
        }

        val regions = mutableListOf(
            BinaryRegion("AFS Header", 0L, 8L, RegionKind.HEADER, "Magic AFS\\0 + $fileCount entries"),
            BinaryRegion("AFS TOC Index", 8L, fileCount * 8L, RegionKind.TOC_INDEX, "$fileCount x (offset, size) table")
        )
        if (dirOffset != null && dirSize != null) {
            regions.add(
                BinaryRegion("AFS Filename Directory", dirOffset, dirSize, RegionKind.FILENAME_DIR, "48-byte name + timestamp records")
            )
        }

        return AfsArchive(
            fileCount = fileCount,
            entries = entries,
            filenameDirOffset = dirOffset,
            filenameDirSize = dirSize,
            totalFileSize = data.size.toLong(),
            validationStatus = if (allBoundsValid) ValidationStatus.VERIFIED else ValidationStatus.PARTIAL,
            regions = regions,
            notes = notes
        )
    }

    fun parseFromFile(file: File): AfsArchive {
        val totalSize = file.length()
        if (totalSize < 8) {
            return AfsArchive(0, emptyList(), null, null, totalSize, ValidationStatus.UNKNOWN_FORMAT, emptyList(), listOf("File too small"))
        }
        RandomAccessFile(file, "r").use { raf ->
            val header = ByteArray(8)
            raf.readFully(header)
            if (!isAfsHeader(header)) {
                return AfsArchive(0, emptyList(), null, null, totalSize, ValidationStatus.UNKNOWN_FORMAT, emptyList(), listOf("Not an AFS\\0 file"))
            }
            val fileCount = PesBinaryUtils.readU32LE(header, 4).toInt()
            if (fileCount <= 0 || fileCount > 200_000 || 8L + fileCount * 8L > totalSize) {
                return AfsArchive(fileCount, emptyList(), null, null, totalSize, ValidationStatus.CORRUPTED, emptyList(), listOf("Invalid AFS entry count: $fileCount"))
            }

            val tocBytes = ByteArray(fileCount * 8)
            raf.readFully(tocBytes)

            val tail8 = ByteArray(8)
            var dirOffset: Long? = null
            var dirSize: Long? = null
            if (8L + tocBytes.size + 8L <= totalSize) {
                raf.readFully(tail8)
                val candOffset = PesBinaryUtils.readU32LE(tail8, 0)
                val candSize = PesBinaryUtils.readU32LE(tail8, 4)
                if (candOffset > 0 && candSize >= fileCount * 48L && candOffset + candSize <= totalSize) {
                    dirOffset = candOffset
                    dirSize = candSize
                }
            }

            val dirBytes = if (dirOffset != null && dirSize != null && dirSize <= 32_000_000L) {
                ByteArray(dirSize.toInt()).also { buf ->
                    raf.seek(dirOffset)
                    raf.readFully(buf)
                }
            } else {
                null
            }

            val notes = mutableListOf<String>()
            var allBoundsValid = true
            val entries = ArrayList<AfsEntry>(fileCount)
            val probe = ByteArray(64)

            for (i in 0 until fileCount) {
                val entryOffset = PesBinaryUtils.readU32LE(tocBytes, i * 8)
                val entrySize = PesBinaryUtils.readU32LE(tocBytes, i * 8 + 4)
                val valid = entryOffset >= 0 && entrySize >= 0 && entryOffset + entrySize <= totalSize
                if (!valid && entrySize > 0) {
                    allBoundsValid = false
                    notes.add("Entry #$i exceeds file bounds")
                }
                val rawName = if (dirBytes != null && i * 48 + 32 <= dirBytes.size) {
                    PesBinaryUtils.readAscii(dirBytes, i * 48, 32).ifBlank { "unnamed_${"%05d".format(i)}.bin" }
                } else {
                    "entry_${"%05d".format(i)}.bin"
                }
                val fmt = if (valid && entrySize > 0) {
                    val toRead = minOf(64, entrySize.toInt())
                    raf.seek(entryOffset)
                    raf.readFully(probe, 0, toRead)
                    PesSignatureDetector.detectFormat(probe.copyOf(toRead), rawName)
                } else {
                    PesFileFormat.UNKNOWN_FORMAT
                }
                entries.add(
                    AfsEntry(
                        index = i,
                        name = rawName,
                        offset = entryOffset,
                        size = entrySize,
                        detectedFormat = fmt,
                        hasDirectoryMetadata = dirBytes != null
                    )
                )
            }

            val regions = mutableListOf(
                BinaryRegion("AFS Header", 0L, 8L, RegionKind.HEADER, "Magic AFS\\0 + $fileCount entries"),
                BinaryRegion("AFS TOC Index", 8L, fileCount * 8L, RegionKind.TOC_INDEX, "$fileCount x (offset, size)")
            )
            if (dirOffset != null && dirSize != null) {
                regions.add(BinaryRegion("AFS Filename Directory", dirOffset, dirSize, RegionKind.FILENAME_DIR, "48-byte filename records"))
            }

            return AfsArchive(
                fileCount = fileCount,
                entries = entries,
                filenameDirOffset = dirOffset,
                filenameDirSize = dirSize,
                totalFileSize = totalSize,
                validationStatus = if (allBoundsValid) ValidationStatus.VERIFIED else ValidationStatus.PARTIAL,
                regions = regions,
                notes = notes
            )
        }
    }

    fun extractEntry(file: File, entry: AfsEntry): ByteArray {
        if (entry.size <= 0L) return ByteArray(0)
        require(entry.size <= 128L * 1024L * 1024L) { "Entry too large for direct RAM edit (${entry.size} bytes)" }
        val result = ByteArray(entry.size.toInt())
        RandomAccessFile(file, "r").use { raf ->
            raf.seek(entry.offset)
            raf.readFully(result)
        }
        return result
    }

    fun extractEntryFromBytes(archiveBytes: ByteArray, entry: AfsEntry): ByteArray {
        val start = entry.offset.toInt()
        val end = (entry.offset + entry.size).toInt()
        if (start < 0 || end > archiveBytes.size || start > end) return ByteArray(0)
        return archiveBytes.copyOfRange(start, end)
    }

    fun buildArchive(entries: List<Pair<String, ByteArray>>, includeFilenameDir: Boolean = true): ByteArray {
        val count = entries.size
        val tocTableEnd = 8L + count * 8L + 8L // +8 for directory pointer slot
        var cursor = PesBinaryUtils.alignUp(tocTableEnd, SECTOR_ALIGNMENT)

        val offsets = LongArray(count)
        val sizes = LongArray(count)
        for (i in 0 until count) {
            val payload = entries[i].second
            offsets[i] = cursor
            sizes[i] = payload.size.toLong()
            cursor = PesBinaryUtils.alignUp(cursor + payload.size.toLong(), SECTOR_ALIGNMENT)
        }

        val dirOffset = if (includeFilenameDir) cursor else 0L
        val dirSize = if (includeFilenameDir) count * 48L else 0L
        val totalSize = if (includeFilenameDir) {
            PesBinaryUtils.alignUp(dirOffset + dirSize, SECTOR_ALIGNMENT)
        } else {
            cursor
        }

        val out = ByteArray(totalSize.toInt())
        out[0] = 'A'.code.toByte()
        out[1] = 'F'.code.toByte()
        out[2] = 'S'.code.toByte()
        out[3] = 0
        PesBinaryUtils.writeU32LE(out, 4, count.toLong())

        for (i in 0 until count) {
            PesBinaryUtils.writeU32LE(out, 8 + i * 8, offsets[i])
            PesBinaryUtils.writeU32LE(out, 8 + i * 8 + 4, sizes[i])
            val payload = entries[i].second
            System.arraycopy(payload, 0, out, offsets[i].toInt(), payload.size)
        }

        if (includeFilenameDir) {
            val dirPtrPos = 8 + count * 8
            PesBinaryUtils.writeU32LE(out, dirPtrPos, dirOffset)
            PesBinaryUtils.writeU32LE(out, dirPtrPos + 4, dirSize)
            for (i in 0 until count) {
                val recOff = (dirOffset + i * 48L).toInt()
                PesBinaryUtils.writeNullTerminatedAscii(out, recOff, 32, entries[i].first)
                // Standard AFS metadata fields (year=2013, month=1, day=1, size at +44)
                PesBinaryUtils.writeU16LE(out, recOff + 32, 2013)
                PesBinaryUtils.writeU16LE(out, recOff + 34, 1)
                PesBinaryUtils.writeU16LE(out, recOff + 36, 1)
                PesBinaryUtils.writeU32LE(out, recOff + 44, sizes[i])
            }
        }
        return out
    }

    fun rebuildStreaming(
        sourceFile: File,
        archive: AfsArchive,
        replacements: Map<Int, ByteArray>,
        outputFile: File,
        onProgress: (Float) -> Unit = {}
    ): ValidationReport {
        val count = archive.fileCount
        val includeDir = archive.filenameDirOffset != null && archive.filenameDirSize != null
        val tocHeaderSize = 8L + count * 8L + 8L
        var cursor = PesBinaryUtils.alignUp(tocHeaderSize, SECTOR_ALIGNMENT)

        val newOffsets = LongArray(count)
        val newSizes = LongArray(count)
        for (i in 0 until count) {
            val sz = replacements[i]?.size?.toLong() ?: archive.entries[i].size
            newOffsets[i] = cursor
            newSizes[i] = sz
            cursor = PesBinaryUtils.alignUp(cursor + sz, SECTOR_ALIGNMENT)
        }

        val newDirOffset = if (includeDir) cursor else 0L
        val newDirSize = if (includeDir) count * 48L else 0L

        val beforeDigest = MessageDigest.getInstance("SHA-256")
        val afterDigest = MessageDigest.getInstance("SHA-256")

        // Compute before SHA-256 in streaming chunks
        val buf = ByteArray(65536)
        sourceFile.inputStream().use { ins ->
            var r: Int
            while (ins.read(buf).also { r = it } > 0) {
                beforeDigest.update(buf, 0, r)
            }
        }

        RandomAccessFile(sourceFile, "r").use { srcRaf ->
            outputFile.outputStream().use { out ->
                val headerBlock = ByteArray(PesBinaryUtils.alignUp(tocHeaderSize, SECTOR_ALIGNMENT).toInt())
                headerBlock[0] = 'A'.code.toByte()
                headerBlock[1] = 'F'.code.toByte()
                headerBlock[2] = 'S'.code.toByte()
                headerBlock[3] = 0
                PesBinaryUtils.writeU32LE(headerBlock, 4, count.toLong())
                for (i in 0 until count) {
                    PesBinaryUtils.writeU32LE(headerBlock, 8 + i * 8, newOffsets[i])
                    PesBinaryUtils.writeU32LE(headerBlock, 8 + i * 8 + 4, newSizes[i])
                }
                if (includeDir) {
                    PesBinaryUtils.writeU32LE(headerBlock, 8 + count * 8, newDirOffset)
                    PesBinaryUtils.writeU32LE(headerBlock, 8 + count * 8 + 4, newDirSize)
                }
                out.write(headerBlock)
                afterDigest.update(headerBlock)

                val zeroPad = ByteArray(SECTOR_ALIGNMENT.toInt())
                for (i in 0 until count) {
                    val replaced = replacements[i]
                    val size = newSizes[i]
                    if (replaced != null) {
                        out.write(replaced)
                        afterDigest.update(replaced)
                    } else if (size > 0) {
                        srcRaf.seek(archive.entries[i].offset)
                        var remaining = size
                        while (remaining > 0) {
                            val toRead = minOf(buf.size.toLong(), remaining).toInt()
                            srcRaf.readFully(buf, 0, toRead)
                            out.write(buf, 0, toRead)
                            afterDigest.update(buf, 0, toRead)
                            remaining -= toRead
                        }
                    }
                    val alignedEnd = PesBinaryUtils.alignUp(newOffsets[i] + size, SECTOR_ALIGNMENT)
                    val padLen = (alignedEnd - (newOffsets[i] + size)).toInt()
                    if (padLen > 0) {
                        out.write(zeroPad, 0, padLen)
                        afterDigest.update(zeroPad, 0, padLen)
                    }
                    onProgress((i + 1).toFloat() / maxOf(1, count).toFloat())
                }

                if (includeDir && archive.filenameDirOffset != null && archive.filenameDirSize != null) {
                    val dirBytes = ByteArray(newDirSize.toInt())
                    val origLen = minOf(archive.filenameDirSize.toInt(), dirBytes.size)
                    srcRaf.seek(archive.filenameDirOffset)
                    srcRaf.readFully(dirBytes, 0, origLen)
                    for (i in 0 until count) {
                        PesBinaryUtils.writeU32LE(dirBytes, i * 48 + 44, newSizes[i])
                    }
                    out.write(dirBytes)
                    afterDigest.update(dirBytes)
                    val alignedEnd = PesBinaryUtils.alignUp(newDirOffset + newDirSize, SECTOR_ALIGNMENT)
                    val padLen = (alignedEnd - (newDirOffset + newDirSize)).toInt()
                    if (padLen > 0) {
                        out.write(zeroPad, 0, padLen)
                        afterDigest.update(zeroPad, 0, padLen)
                    }
                }
            }
        }

        val reparsed = parseFromFile(outputFile)
        val changedRanges = replacements.keys.sorted().map { idx ->
            BinaryDiffRange(newOffsets[idx], newSizes[idx].toInt(), "Replaced entry #$idx (${archive.entries[idx].name})")
        }
        return ValidationReport(
            headerValid = reparsed.validationStatus != ValidationStatus.CORRUPTED && reparsed.fileCount == count,
            sizeValid = outputFile.length() >= cursor,
            offsetsValid = reparsed.validationStatus == ValidationStatus.VERIFIED,
            indexValid = reparsed.entries.size == count,
            structureValid = reparsed.validationStatus == ValidationStatus.VERIFIED,
            messages = listOf(
                "Rebuilt AFS\\0 archive with $count entries (${replacements.size} modified)",
                "2048-byte sector alignment preserved"
            ),
            beforeSize = sourceFile.length(),
            afterSize = outputFile.length(),
            beforeSha256 = beforeDigest.digest().joinToString("") { "%02x".format(it) },
            afterSha256 = afterDigest.digest().joinToString("") { "%02x".format(it) },
            changedRanges = changedRanges
        )
    }
}
