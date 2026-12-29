package io.github.sudameteasobi.tvdemo

import android.app.Application
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import java.io.IOException
import java.net.Inet4Address
import java.nio.ByteBuffer
import java.security.SecureRandom

/** 写真はここ(メモリ)にだけ置く。画面を離れると [stop] で消える。 */
class PhotoViewModel(app: Application) : AndroidViewModel(app), Screen {
    var photo by mutableStateOf<Bitmap?>(null)
        private set

    /** 映っている写真を送った人の名前。設定していなければ空。 */
    var senderName by mutableStateOf("")
        private set
    var serverFailed by mutableStateOf(false)
        private set
    private var address by mutableStateOf<String?>(null)
    private var port by mutableStateOf<Int?>(null)

    /** スマホで開く URL。Wi-Fi やサーバーの準備ができていなければ null。 */
    val url: String?
        get() = address?.let { a -> port?.let { p -> "http://$a:$p/?key=$key" } }

    // 手で打てる長さにしつつ、紛らわしい文字(0 と o、1 と l など)は使わない。
    private val key = SecureRandom().let { random ->
        String(CharArray(10) { KEY_CHARS[random.nextInt(KEY_CHARS.length)] })
    }
    private val page by lazy { app.assets.open("index.html").bufferedReader().use { it.readText() } }
    private val connectivity = app.getSystemService(ConnectivityManager::class.java)
    private var server: PhotoServer? = null

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) {
            address = properties.linkAddresses.map { it.address }
                .firstOrNull { it is Inet4Address && !it.isLoopbackAddress }?.hostAddress
        }

        override fun onLost(network: Network) {
            address = null
        }
    }

    fun start() {
        if (server != null) return
        connectivity.registerDefaultNetworkCallback(networkCallback)
        // いつものポートがふさがっていたら、空いているところ(0)を使う。
        server = listOf(8080, 8081, 0).firstNotNullOfOrNull { candidate ->
            val next = PhotoServer(candidate, key, page, this)
            try {
                next.start()
                next
            } catch (e: IOException) {
                Log.w(TAG, "ポート $candidate で待ち受けられない", e)
                next.stop()
                null
            }
        }
        port = server?.listeningPort
        serverFailed = server == null
        if (server == null) connectivity.unregisterNetworkCallback(networkCallback)
    }

    fun stop() {
        val running = server ?: return
        server = null
        port = null
        address = null
        connectivity.unregisterNetworkCallback(networkCallback)
        running.close()
    }

    fun people(): Int = server?.people() ?: 0

    fun clearPhoto() {
        server?.clear()
    }

    override fun show(image: ByteArray, name: String): Boolean {
        val decoded = try {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(image))) { decoder, info, _ ->
                val (width, height) = info.size.run { width to height }
                val scale = minOf(MAX_WIDTH / width, MAX_HEIGHT / height, 1f)
                decoder.setTargetSize(
                    (width * scale).toInt().coerceAtLeast(1),
                    (height * scale).toInt().coerceAtLeast(1),
                )
            }
        } catch (e: IOException) {
            Log.w(TAG, "画像として読めない", e)
            return false
        }
        photo = decoded
        senderName = name
        return true
    }

    override fun rename(name: String) {
        senderName = name
    }

    override fun clear() {
        photo = null
        senderName = ""
    }

    override fun onCleared() = stop()

    private companion object {
        const val TAG = "PhotoViewModel"
        const val KEY_CHARS = "abcdefghjkmnpqrstuvwxyz23456789"
        const val MAX_WIDTH = 1920f
        const val MAX_HEIGHT = 1080f
    }
}
