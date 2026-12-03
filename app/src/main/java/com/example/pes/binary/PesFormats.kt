package com.example.pes.binary

enum class PesFileFormat(
    val displayName: String,
    val extensionHint: String,
    val isEditableDirectly: Boolean
) {
    AFS_IMG("PES 2013 AFS IMG Archive", ".img", true),
    PES_WESYS_ZLIB("PES WESYS Zlib BIN", ".bin", true),
    RAW_ZLIB("Raw Zlib Compressed BIN", ".bin", true),
    PES_3D_FACE_BIN("PES 2013 3D Face Model BIN", ".bin", true),
    PES_3D_HAIR_BIN("PES 2013 3D Hair Model BIN", ".bin", true),
    PES_MULTIPART_BIN("PES Multi-Part Container BIN", ".bin", true),
    PES_EDIT_BIN("PES 2013 EDIT.bin", ".bin", true),
    DDS_TEXTURE("DirectDraw Surface (DDS)", ".dds", true),
    PNG_IMAGE("PNG Image", ".png", true),
    BMP_IMAGE("BMP Image", ".bmp", true),
    TGA_IMAGE("TGA Image", ".tga", true),
    UNKNOWN_FORMAT("UNKNOWN FORMAT", ".bin", false)
}

enum class ValidationStatus(val label: String) {
    VERIFIED("VERIFIED"),
    PARTIAL("PARTIAL"),
    UNKNOWN_FORMAT("UNKNOWN FORMAT"),
    CORRUPTED("CORRUPTED")
}

enum class RegionKind {
    HEADER,
    TOC_INDEX,
    FILENAME_DIR,
    ZLIB_HEADER,
    ZLIB_PAYLOAD,
    SUB_CONTAINER_TABLE,
    MESH_HEADER,
    VERTEX_BUFFER,
    INDEX_BUFFER,
    DDS_HEADER,
    DDS_PIXELS,
    EDIT_PLAYER_TABLE,
    UNKNOWN
}

data class BinaryRegion(
    val name: String,
    val startOffset: Long,
    val length: Long,
    val kind: RegionKind,
    val description: String
)

data class BinaryDiffRange(
    val offset: Long,
    val length: Int,
    val label: String
)

data class ValidationReport(
    val headerValid: Boolean,
    val sizeValid: Boolean,
    val offsetsValid: Boolean,
    val indexValid: Boolean,
    val structureValid: Boolean,
    val messages: List<String>,
    val beforeSize: Long,
    val afterSize: Long,
    val beforeSha256: String,
    val afterSha256: String,
    val changedRanges: List<BinaryDiffRange>
) {
    val isAllValid: Boolean
        get() = headerValid && sizeValid && offsetsValid && indexValid && structureValid
}
