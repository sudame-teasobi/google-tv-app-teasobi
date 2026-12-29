package io.github.sudameteasobi.phone

import android.content.ContentResolver
import android.content.ContentUris
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** [time] は撮影日時(エポックミリ秒)。 */
data class Photo(val id: Long, val time: Long) {
    val uri: Uri get() = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
}

/** 一覧に並ぶもの。日付の見出しか、写真 1 枚。 */
sealed interface Entry {
    val date: LocalDate

    data class Day(override val date: LocalDate) : Entry
    data class Picture(val photo: Photo, override val date: LocalDate) : Entry
}

/** 新しい順の一覧。日付が変わるところに見出しが入る。 */
class Gallery(photos: List<Photo>, zone: ZoneId = ZoneId.systemDefault()) {
    val entries: List<Entry>

    /** 月と、その月で最初の見出しの位置。新しい順。 */
    val months: Map<YearMonth, Int>

    init {
        val entries = ArrayList<Entry>(photos.size + 64)
        val months = LinkedHashMap<YearMonth, Int>()
        for (photo in photos.sortedWith(compareByDescending(Photo::time).thenByDescending(Photo::id))) {
            val date = Instant.ofEpochMilli(photo.time).atZone(zone).toLocalDate()
            if (date != entries.lastOrNull()?.date) {
                months.putIfAbsent(YearMonth.from(date), entries.size)
                entries += Entry.Day(date)
            }
            entries += Entry.Picture(photo, date)
        }
        this.entries = entries
        this.months = months
    }

    /** [time] に見ていた写真の位置。消えていれば、その次に古い写真の位置。 */
    fun indexOf(time: Long): Int {
        val index = entries.indexOfFirst { it is Entry.Picture && it.photo.time <= time }
        return if (index >= 0) index else entries.lastIndex.coerceAtLeast(0)
    }

    /** [index] 以降で最初の写真の撮影日時。 */
    fun timeAt(index: Int): Long? =
        (index..entries.lastIndex).firstNotNullOfOrNull { (entries[it] as? Entry.Picture)?.photo?.time }
}

/** [undated] は、[photos] のうち撮影日時が分からず、ファイルの日時で並べたものの ID。 */
class Loaded(val photos: List<Photo>, val undated: List<Long>)

/** [known] は、[readTaken] で調べてあった撮影日時。撮影日時がないと分かっている写真は 0。 */
fun loadPhotos(resolver: ContentResolver, known: Map<Long, Long>): Loaded {
    val media = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    val columns = arrayOf(
        MediaStore.Images.Media._ID,
        MediaStore.Images.Media.DATE_TAKEN,
        MediaStore.Images.Media.DATE_ADDED,
        MediaStore.Images.Media.DATE_MODIFIED,
        MediaStore.Images.Media.MIME_TYPE,
    )
    val photos = ArrayList<Photo>()
    val undated = ArrayList<Long>()
    resolver.query(media, columns, null, null, null)?.use { cursor ->
        while (cursor.moveToNext()) {
            val id = cursor.getLong(0)
            val taken = if (cursor.isNull(1)) 0 else cursor.getLong(1)
            val found = if (taken > 0) taken else known[id]
            if (found == null && cursor.getString(4) in EXIF_TYPES) undated += id
            photos += Photo(id, found?.takeIf { it > 0 } ?: fileTime(cursor.getLong(2), cursor.getLong(3)))
        }
    }
    return Loaded(photos, undated)
}

/**
 * 撮影日時がないスクリーンショットや受け取った画像を並べる日時(引数は秒、戻り値はミリ秒)。
 * 機種変更で移すと [added] は移した日になるが、[modified] には元の日時が残ることが多いので、古いほうを使う。
 */
fun fileTime(added: Long, modified: Long): Long = (if (modified > 0) minOf(added, modified) else added) * 1000

private val EXIF_TYPES = setOf("image/jpeg", "image/heic", "image/heif")

/**
 * 写真の EXIF から撮影日時を読む。なければ 0、写真を開けなければ null。
 * 別のスマホから移した写真などは、時差の情報がないと Android が撮影日時を空にするので、自分で読む。
 */
fun readTaken(resolver: ContentResolver, id: Long): Long? = try {
    resolver.openInputStream(Photo(id, 0).uri)?.use { stream ->
        val exif = ExifInterface(stream)
        val text = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
        parseTaken(text, exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL), ZoneId.systemDefault()) ?: 0
    }
} catch (_: IOException) {
    null
} catch (_: SecurityException) {
    null
}

/** EXIF の `2026:12:29 16:40:00` を読む。時差 [offset] がなければ [zone] の時刻とみなす。 */
fun parseTaken(text: String?, offset: String?, zone: ZoneId): Long? = try {
    val local = LocalDateTime.parse(text.orEmpty().trim(), EXIF_TIME)
    val exact = if (offset.isNullOrBlank()) zone else ZoneOffset.of(offset.trim())
    local.atZone(exact).toInstant().toEpochMilli().takeIf { it > 0 }
} catch (_: DateTimeException) {
    null
}

private val EXIF_TIME = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss")

/** TV の画面に収まる大きさの JPEG にする。位置情報などの付加情報もここで落ちる。 */
fun toJpeg(resolver: ContentResolver, uri: Uri): ByteArray {
    val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
        val scale = minOf(1920f / info.size.width, 1080f / info.size.height, 1f)
        decoder.setTargetSize(
            (info.size.width * scale).toInt().coerceAtLeast(1),
            (info.size.height * scale).toInt().coerceAtLeast(1),
        )
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    }
    return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
}
