package com.librestatic.lightforge.core.database

/** One category of the storage chart; [key] is what the aggregate query emits. */
enum class StorageCategory(val key: String) {
    Photos("Photos"),
    Videos("Videos"),
    Screenshots("Screenshots"),
    Raw("Raw"),
    Documents("Documents"),
    Trash("Trash"),
}

/** Item count and bytes of one [StorageCategory] key; categories without items are not emitted. */
data class StorageCategoryRow(val category: String, val itemCount: Long, val totalBytes: Long)

/** One folder of the "biggest folders" list: the same grouping as [FolderSummaryRow], bytes first. */
data class StorageFolderRow(
    val volumeName: String,
    val relativePath: String?,
    val bucketId: Long?,
    val displayName: String?,
    val itemCount: Long,
    val totalBytes: Long,
)

internal const val ScreenshotPredicate =
    "(LOWER(COALESCE(m.bucketDisplayName,'')) LIKE '%screenshot%' " +
        "OR LOWER(COALESCE(m.relativePath,'')) LIKE '%screenshot%' " +
        "OR LOWER(COALESCE(m.displayName,'')) LIKE '%screenshot%')"

/** Lowercase file name of the `m` row; its extension is the trailing run of letters and digits after a dot. */
private const val NameLower = "LOWER(COALESCE(m.displayName,''))"
private const val NameStem = "RTRIM($NameLower,'abcdefghijklmnopqrstuvwxyz0123456789')"

/**
 * RAW rule of `RawFormats` (MIME and extension) over the `m` alias. Room needs compile-time constants, so the
 * lists are written out; `StorageBreakdownQueryTest` fails when they drift from `RawFormats`. Extensions are
 * looked up in one comma list instead of a chain of LIKEs, which Room's SQL parser cannot validate in time.
 */
internal const val StorageRawExtensions =
    "," +
        "3fr,ari,arw,bay,bmq,cap,cine,cr2,cr3,crw,cs1,dc2,dcr,dng,drf,eip,erf,fff,iiq,k25,kdc,mdc," +
        "mef,mos,mrw,nef,nrw,obm,orf,pef,ptx,pxn,r3d,raf,raw,rdc,rw2,rwl,rwz,sr2,srf,srw,x3f," +
        ""

internal const val StorageRawMimeTypes =
    "'image/x-adobe-dng', 'image/x-canon-cr2', 'image/x-canon-cr3', 'image/x-canon-crw', " +
    "'image/x-epson-erf', 'image/x-fuji-raf', 'image/x-hasselblad-3fr', 'image/x-kodak-dcr', " +
    "'image/x-kodak-kdc', 'image/x-leaf-mos', 'image/x-leica-rwl', 'image/x-minolta-mrw', " +
    "'image/x-nikon-nef', 'image/x-olympus-orf', 'image/x-panasonic-rw2', " +
    "'image/x-pentax-pef', 'image/x-phaseone-iiq', 'image/x-samsung-srw', 'image/x-sigma-x3f', " +
    "'image/x-sony-arw'" +
    ""

internal const val StorageRawPredicate =
    "(LOWER(COALESCE(m.mimeType,'')) IN (" + StorageRawMimeTypes + ") " +
        "OR LOWER(COALESCE(m.mimeType,'')) LIKE '%raw%' " +
        "OR (SUBSTR($NameStem,-1)='.' AND INSTR('" + StorageRawExtensions + "', " +
        "',' || SUBSTR($NameLower,LENGTH($NameStem)+1) || ',')>0))"

/**
 * One aggregate over the accessible rows: every item lands in exactly one category by priority
 * Trash > Screenshots > Documents > RAW > Videos > Photos, so the segments add up to the library total.
 */
internal const val StorageBreakdownSql =
    "SELECT category, COUNT(*) AS itemCount, COALESCE(SUM(sizeBytes),0) AS totalBytes FROM (" +
        "SELECT m.sizeBytes AS sizeBytes, CASE " +
        "WHEN m.isTrashed=1 THEN 'Trash' " +
        "WHEN m.mediaType=1 AND " + ScreenshotPredicate + " THEN 'Screenshots' " +
        "WHEN m.mediaType=1 AND 1=1" + DocumentEligible + "THEN 'Documents' " +
        "WHEN m.mediaType=1 AND " + StorageRawPredicate + " THEN 'Raw' " +
        "WHEN m.mediaType=3 THEN 'Videos' " +
        "ELSE 'Photos' END AS category " +
        "FROM media_items m " +
        "LEFT JOIN document_annotations c ON c.volumeName=m.volumeName AND c.mediaStoreId=m.mediaStoreId " +
        "LEFT JOIN media_ocr o ON o.volumeName=m.volumeName AND o.mediaStoreId=m.mediaStoreId " +
        "AND o.generationModified=m.generationModified " +
        "WHERE m.isAccessible=1) GROUP BY category"
