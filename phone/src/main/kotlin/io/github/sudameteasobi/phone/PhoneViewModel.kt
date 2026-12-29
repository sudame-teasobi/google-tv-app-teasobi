package io.github.sudameteasobi.phone

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface Connection {
    /** まだ QR コードを読んでいないか、TV が合言葉を忘れた。 */
    data object NotPaired : Connection
    data object Connecting : Connection
    data class Connected(val people: Int) : Connection
    data object Unreachable : Connection
}

class PhoneViewModel(app: Application) : AndroidViewModel(app) {
    private val saved = app.getSharedPreferences("phone", Context.MODE_PRIVATE)

    /** 写真の ID ごとの、EXIF から読んだ撮影日時。 */
    private val takenTimes = app.getSharedPreferences("taken", Context.MODE_PRIVATE)
    private val client = TvClient(
        saved.getString("client", null)
            ?: UUID.randomUUID().toString().replace("-", "").also { saved.edit { putString("client", it) } },
    )
    private var tv: Tv? = saved.getString("host", null)?.let { Tv(it, saved.getInt("port", 8080)) }
    private var token: String? = saved.getString("token", null)

    var name by mutableStateOf(saved.getString("name", null).orEmpty())
        private set
    var connection by mutableStateOf(if (token == null) Connection.NotPaired else Connection.Connecting)
        private set

    /** null は読み込み中。 */
    var gallery by mutableStateOf<Gallery?>(null)
        private set

    /** TV に映っている、このスマホの写真。 */
    var live by mutableStateOf<Uri?>(null)
        private set
    var sending by mutableStateOf<Uri?>(null)
        private set

    /** 失敗のお知らせ。次の操作まで出しておく。 */
    @get:StringRes
    var notice by mutableStateOf<Int?>(null)
        private set

    /** 送信中にタップされた、次に送る写真(最後の 1 枚だけ)。 */
    private var queued: Uri? = null

    /** 送信や消去をまたいだ古い返事で、表示を巻き戻さないための番号。 */
    private var version = 0

    /** 前回見ていたところの写真の撮影日時。一番上を見ていたら null。 */
    var lastSeen: Long?
        get() = saved.getLong("lastSeen", 0).takeIf { it != 0L }
        set(value) = saved.edit { putLong("lastSeen", value ?: 0) }

    fun rename(value: String) {
        name = value.trim()
        saved.edit { putString("name", name) }
    }

    /** 一覧を先に出し、撮影日時の分からない写真があれば、調べてから並べ直す。 */
    suspend fun loadGallery() {
        val resolver = getApplication<Application>().contentResolver
        val undated = withContext(Dispatchers.IO) {
            val loaded = loadPhotos(resolver, knownTaken())
            val next = Gallery(loaded.photos)
            withContext(Dispatchers.Main) { gallery = next }
            loaded.undated
        }
        if (undated.isEmpty()) return
        gallery = withContext(Dispatchers.IO) {
            // 1 枚ずつファイルを開くので時間がかかる。途中でやめても続きから始められるように、少しずつ保存する。
            for (ids in undated.chunked(100)) {
                val found = ids.mapNotNull { id ->
                    ensureActive()
                    readTaken(resolver, id)?.let { id to it }
                }
                takenTimes.edit { for ((id, time) in found) putLong(id.toString(), time) }
            }
            Gallery(loadPhotos(resolver, knownTaken()).photos)
        }
    }

    private fun knownTaken(): Map<Long, Long> =
        takenTimes.all.entries.associate { (id, time) -> id.toLong() to time as Long }

    fun pair(link: String) {
        val pairing = Pairing.parse(link)
        if (pairing == null) {
            notice = R.string.error_pairing
            return
        }
        notice = null
        version++
        connection = Connection.Connecting
        viewModelScope.launch {
            try {
                val issued = withContext(Dispatchers.IO) { client.pair(pairing.tv, pairing.key, name) }
                token = issued
                saved.edit { putString("token", issued) }
                moveTo(pairing.tv)
                refresh()
            } catch (_: IOException) {
                notice = R.string.error_pairing
                connection = if (token == null) Connection.NotPaired else Connection.Unreachable
            }
        }
    }

    /** 画面が見えている間、TV とのつながりを確かめ続ける。 */
    suspend fun watch() = coroutineScope {
        var finder: Job? = null
        while (true) {
            refresh()
            if (connection == Connection.Unreachable) {
                // TV の IP アドレスが変わったのかもしれないので探す。見つかった住所は次の確認で試す。
                if (finder?.isActive != true) finder = launch { findTvs(getApplication()).collect(::moveTo) }
            } else {
                finder?.cancel()
                finder = null
            }
            delay(2_000)
        }
    }

    private suspend fun refresh() {
        val tv = tv ?: return
        val token = token ?: return
        if (sending != null) return
        val started = version
        try {
            val status = withContext(Dispatchers.IO) { client.status(tv, token, name) }
            if (started == version) apply(status)
        } catch (e: IOException) {
            if (started == version) disconnected(e)
        }
    }

    private fun moveTo(found: Tv) {
        tv = found
        saved.edit { putString("host", found.host).putInt("port", found.port) }
    }

    private fun apply(status: Status) {
        connection = Connection.Connected(status.people)
        if (!status.mine) live = null
    }

    private fun disconnected(error: IOException) {
        connection = if (error is HttpException && error.code == 403) Connection.NotPaired else Connection.Unreachable
    }

    fun send(uri: Uri) {
        notice = null
        val tv = tv
        val token = token
        if (tv == null || token == null) {
            notice = R.string.not_paired
            return
        }
        if (sending != null) {
            queued = uri
            return
        }
        version++
        sending = uri
        viewModelScope.launch {
            val jpeg = withContext(Dispatchers.IO) {
                try {
                    toJpeg(getApplication<Application>().contentResolver, uri)
                } catch (_: IOException) {
                    null
                } catch (_: SecurityException) {
                    null
                }
            }
            if (jpeg == null) {
                notice = R.string.error_unreadable
            } else {
                try {
                    val status = withContext(Dispatchers.IO) { client.show(tv, token, name, jpeg) }
                    live = uri
                    apply(status)
                } catch (e: IOException) {
                    if (e is HttpException && e.code == 415) {
                        notice = R.string.error_format
                    } else {
                        notice = R.string.error_connection
                        disconnected(e)
                    }
                }
            }
            version++
            sending = null
            queued?.let {
                queued = null
                send(it)
            }
        }
    }

    fun clear() {
        val tv = tv ?: return
        val token = token ?: return
        notice = null
        queued = null
        version++
        viewModelScope.launch {
            try {
                val status = withContext(Dispatchers.IO) { client.clear(tv, token, name) }
                version++
                apply(status)
            } catch (e: IOException) {
                notice = R.string.error_clear
                disconnected(e)
            }
        }
    }
}
