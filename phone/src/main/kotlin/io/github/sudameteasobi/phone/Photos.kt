package io.github.sudameteasobi.phone

import android.content.ContentResolver
import android.content.ContentUris
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.MediaStore
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId

/** [time] は撮影日時(エポックミリ秒)。 */
data class Photo(val id: Long, val time: Long) {
    val uri: Uri get() = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
}

/** 一覧に並ぶもの。月の見出しか、写真 1 枚。 */
sealed interface Entry {
    data class Month(val month: YearMonth) : Entry
    data class Picture(val photo: Photo, val month: YearMonth) : Entry
}

/** 新しい順の一覧。月が変わるところに見出しが入る。 */
class Gallery(photos: List<Photo>, zone: ZoneId = ZoneId.systemDefault()) {
    val entries: List<Entry>

    /** 月と、その見出しの位置。新しい順。 */
    val months: Map<YearMonth, Int>

    init {
        val entries = ArrayList<Entry>(photos.size + 64)
        val months = LinkedHashMap<YearMonth, Int>()
        for (photo in photos.sortedWith(compareByDescending(Photo::time).thenByDescending(Photo::id))) {
            val month = YearMonth.from(Instant.ofEpochMilli(photo.time).atZone(zone))
            if (month !in months) {
                months[month] = entries.size
                entries += Entry.Month(month)
            }
            entries += Entry.Picture(photo, month)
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

fun loadPhotos(resolver: ContentResolver): List<Photo> {
    val media = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    val columns = arrayOf(
        MediaStore.Images.Media._ID,
        MediaStore.Images.Media.DATE_TAKEN,
        MediaStore.Images.Media.DATE_ADDED,
    )
    return resolver.query(media, columns, null, null, null)?.use { cursor ->
        buildList(cursor.count) {
            while (cursor.moveToNext()) {
                // 受け取った画像などは撮影日時がないので、スマホに入った日時(秒)で並べる。
                val taken = if (cursor.isNull(1)) 0 else cursor.getLong(1)
                add(Photo(cursor.getLong(0), if (taken > 0) taken else cursor.getLong(2) * 1000))
            }
        }
    }.orEmpty()
}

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
