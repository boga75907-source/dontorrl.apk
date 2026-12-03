package com.example.pes.workspace

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import com.example.pes.binary.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class WorkspaceFileEntry(
    val id: String,
    val name: String,
    val file: File,
    val backupFile: File,
    val sizeBytes: Long,
    val detectedFormat: PesFileFormat,
    val validationStatus: ValidationStatus,
    val importedAtMs: Long,
    val isCalibrationSample: Boolean = false
)

data class ProjectSnapshot(
    val id: String,
    val label: String,
    val timestampMs: Long,
    val modifiedFileCount: Int,
    val totalSizeBytes: Long,
    val faceBinSnapshot: ByteArray?,
    val hairBinSnapshot: ByteArray?,
    val editBinSnapshot: ByteArray?
)

class ProjectWorkspaceManager(private val context: Context) {

    private val rootDir = File(context.filesDir, "pes_studio_workspace").apply { mkdirs() }
    private val importedDir = File(rootDir, "imported").apply { mkdirs() }
    private val backupDir = File(rootDir, "backups").apply { mkdirs() }
    private val exportDir = File(rootDir, "exports").apply { mkdirs() }
    private val projectDir = File(rootDir, "projects").apply { mkdirs() }

    fun getExportDir(): File = exportDir

    fun importFromUri(
        contentResolver: ContentResolver,
        uri: Uri,
        onProgress: (Float) -> Unit = {}
    ): WorkspaceFileEntry {
        val displayName = resolveDisplayName(contentResolver, uri) ?: "imported_${System.currentTimeMillis()}.bin"
        val safeName = displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val uniquePrefix = System.currentTimeMillis().toString()
        val targetFile = File(importedDir, "${uniquePrefix}_$safeName")
        val backupFile = File(backupDir, "${uniquePrefix}_${safeName}.bak")

        val totalKnownSize = resolveFileSize(contentResolver, uri)
        val buffer = ByteArray(65536)
        var copied = 0L

        contentResolver.openInputStream(uri)?.use { input ->
            targetFile.outputStream().use { out ->
                backupFile.outputStream().use { bakOut ->
                    var r: Int
                    while (input.read(buffer).also { r = it } > 0) {
                        out.write(buffer, 0, r)
                        bakOut.write(buffer, 0, r)
                        copied += r
                        if (totalKnownSize > 0) {
                            onProgress((copied.toFloat() / totalKnownSize.toFloat()).coerceIn(0f, 1f))
                        }
                    }
                }
            }
        } ?: error("Unable to open selected file URI")

        val probe = readProbeBytes(targetFile, 256)
        val format = PesSignatureDetector.detectFormat(probe, safeName)
        val unwrappedFmt = if (format == PesFileFormat.PES_WESYS_ZLIB || format == PesFileFormat.RAW_ZLIB) {
            if (targetFile.length() <= 16L * 1024L * 1024L) {
                PesSignatureDetector.detectUnwrappedFormat(targetFile.readBytes(), safeName)
            } else {
                format
            }
        } else {
            format
        }

        val status = when (unwrappedFmt) {
            PesFileFormat.UNKNOWN_FORMAT -> ValidationStatus.UNKNOWN_FORMAT
            PesFileFormat.AFS_IMG -> AfsImgParser.parseFromFile(targetFile).validationStatus
            else -> ValidationStatus.VERIFIED
        }

        return WorkspaceFileEntry(
            id = uniquePrefix + "_" + safeName,
            name = displayName,
            file = targetFile,
            backupFile = backupFile,
            sizeBytes = targetFile.length(),
            detectedFormat = unwrappedFmt,
            validationStatus = status,
            importedAtMs = System.currentTimeMillis(),
            isCalibrationSample = false
        )
    }

    fun createCalibrationWorkspaceFiles(): List<WorkspaceFileEntry> {
        val data = PesTestWorkspaceGenerator.generateWorkspace()
        val ts = System.currentTimeMillis()
        val entries = listOf(
            Triple("dt0c_calibration.img", data.imgBytes, PesFileFormat.AFS_IMG),
            Triple("face_0001_calibration.bin", data.faceBinBytes, PesFileFormat.PES_3D_FACE_BIN),
            Triple("hair_0001_calibration.bin", data.hairBinBytes, PesFileFormat.PES_3D_HAIR_BIN),
            Triple("EDIT_calibration.bin", data.editBinBytes, PesFileFormat.PES_EDIT_BIN)
        )
        return entries.mapIndexed { idx, (name, bytes, fmt) ->
            val f = File(importedDir, "${ts}_${idx}_$name").apply { writeBytes(bytes) }
            val bak = File(backupDir, "${ts}_${idx}_${name}.bak").apply { writeBytes(bytes) }
            WorkspaceFileEntry(
                id = "${ts}_${idx}_$name",
                name = name,
                file = f,
                backupFile = bak,
                sizeBytes = bytes.size.toLong(),
                detectedFormat = fmt,
                validationStatus = ValidationStatus.VERIFIED,
                importedAtMs = ts,
                isCalibrationSample = true
            )
        }
    }

    fun writeExtractedBinEntry(name: String, bytes: ByteArray): WorkspaceFileEntry {
        val ts = System.currentTimeMillis()
        val safeName = name.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val f = File(importedDir, "${ts}_$safeName").apply { writeBytes(bytes) }
        val bak = File(backupDir, "${ts}_${safeName}.bak").apply { writeBytes(bytes) }
        val fmt = PesSignatureDetector.detectUnwrappedFormat(bytes, safeName)
        val status = when (fmt) {
            PesFileFormat.PES_3D_FACE_BIN, PesFileFormat.PES_3D_HAIR_BIN -> Pes3dMeshCodec.parse(bytes).validationStatus
            PesFileFormat.PES_EDIT_BIN -> EditBinParser.parse(bytes).validationStatus
            PesFileFormat.UNKNOWN_FORMAT -> ValidationStatus.UNKNOWN_FORMAT
            else -> ValidationStatus.VERIFIED
        }
        return WorkspaceFileEntry(
            id = "${ts}_$safeName",
            name = name,
            file = f,
            backupFile = bak,
            sizeBytes = bytes.size.toLong(),
            detectedFormat = fmt,
            validationStatus = status,
            importedAtMs = ts
        )
    }

    fun saveProjectSnapshot(
        label: String,
        faceBytes: ByteArray?,
        hairBytes: ByteArray?,
        editBytes: ByteArray?
    ): ProjectSnapshot {
        val ts = System.currentTimeMillis()
        val stamp = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(ts))
        val snapDir = File(projectDir, "snap_$ts").apply { mkdirs() }
        faceBytes?.let { File(snapDir, "face.bin").writeBytes(it) }
        hairBytes?.let { File(snapDir, "hair.bin").writeBytes(it) }
        editBytes?.let { File(snapDir, "edit.bin").writeBytes(it) }

        val count = listOfNotNull(faceBytes, hairBytes, editBytes).size
        val size = (faceBytes?.size ?: 0) + (hairBytes?.size ?: 0) + (editBytes?.size ?: 0)
        return ProjectSnapshot(
            id = "snap_$ts",
            label = "$label ($stamp)",
            timestampMs = ts,
            modifiedFileCount = count,
            totalSizeBytes = size.toLong(),
            faceBinSnapshot = faceBytes,
            hairBinSnapshot = hairBytes,
            editBinSnapshot = editBytes
        )
    }

    fun decodeImageWithBitmapFallback(bytes: ByteArray, fileName: String = ""): DecodedTexture? {
        if (DdsAndImageCodec.isDds(bytes)) return DdsAndImageCodec.decodeDds(bytes)
        if (DdsAndImageCodec.isBmp(bytes)) return DdsAndImageCodec.decodeBmp(bytes)
        if (DdsAndImageCodec.isTga(bytes, fileName)) return DdsAndImageCodec.decodeTga(bytes)
        if (DdsAndImageCodec.isPng(bytes)) {
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
            val argb = IntArray(bmp.width * bmp.height)
            bmp.getPixels(argb, 0, bmp.width, 0, 0, bmp.width, bmp.height)
            val w = bmp.width
            val h = bmp.height
            bmp.recycle()
            return DecodedTexture(w, h, argb, TextureFormatKind.PNG, originalBytes = bytes)
        }
        return null
    }

    fun encodeTextureToPng(tex: DecodedTexture): ByteArray {
        val bmp = Bitmap.createBitmap(tex.argbPixels, tex.width, tex.height, Bitmap.Config.ARGB_8888)
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        bmp.recycle()
        return out.toByteArray()
    }

    private fun readProbeBytes(file: File, maxBytes: Int): ByteArray {
        val len = minOf(maxBytes.toLong(), file.length()).toInt()
        val buf = ByteArray(len)
        file.inputStream().use { it.read(buf) }
        return buf
    }

    private fun resolveDisplayName(cr: ContentResolver, uri: Uri): String? {
        cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) return cursor.getString(idx)
            }
        }
        return uri.lastPathSegment
    }

    private fun resolveFileSize(cr: ContentResolver, uri: Uri): Long {
        cr.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (idx >= 0) return cursor.getLong(idx)
            }
        }
        return -1L
    }
}
