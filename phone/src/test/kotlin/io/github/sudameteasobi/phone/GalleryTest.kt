package io.github.sudameteasobi.phone

import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class GalleryTest {
    private fun photo(id: Long, time: String) = Photo(id, Instant.parse(time).toEpochMilli())

    private val newest = photo(3, "2026-12-31T15:00:00Z") // 日本では 2027 年の元日
    private val middle = photo(2, "2026-12-31T14:59:00Z")
    private val oldest = photo(1, "2019-05-01T00:00:00Z")
    private val gallery = Gallery(listOf(middle, oldest, newest), ZoneId.of("Asia/Tokyo"))

    @Test fun `新しい順に並べ、月の変わり目に見出しを入れる`() {
        assertEquals(
            listOf(
                Entry.Month(YearMonth.of(2027, 1)),
                Entry.Picture(newest, YearMonth.of(2027, 1)),
                Entry.Month(YearMonth.of(2026, 12)),
                Entry.Picture(middle, YearMonth.of(2026, 12)),
                Entry.Month(YearMonth.of(2019, 5)),
                Entry.Picture(oldest, YearMonth.of(2019, 5)),
            ),
            gallery.entries,
        )
        assertEquals(listOf(0, 2, 4), gallery.months.values.toList())
    }

    @Test fun `前回見ていた写真の位置に戻る`() {
        assertEquals(3, gallery.indexOf(gallery.timeAt(2)!!))
        // その写真が消えていたら、次に古い写真に戻る。
        assertEquals(5, gallery.indexOf(middle.time - 1))
        assertEquals(5, gallery.indexOf(0))
        assertEquals(0, Gallery(emptyList()).indexOf(0))
    }
}
