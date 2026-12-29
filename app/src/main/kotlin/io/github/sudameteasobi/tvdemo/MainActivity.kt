package io.github.sudameteasobi.tvdemo

import android.graphics.Bitmap
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import androidx.tv.material3.darkColorScheme
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private val model by viewModels<PhotoViewModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // リモコンを触らずに眺めるアプリなので、スクリーンセーバーに切り替わらないようにする。
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(modifier = Modifier.fillMaxSize(), shape = RectangleShape) {
                    App(model)
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        model.start()
    }

    override fun onStop() {
        super.onStop()
        // ホームに戻ったら写真を消し、受け取りも止める。
        if (!isChangingConfigurations) model.stop()
    }
}

@Composable
private fun App(model: PhotoViewModel) {
    BackHandler(enabled = model.photo != null) { model.clearPhoto() }
    Crossfade(model.photo, animationSpec = tween(400), label = "photo") { photo ->
        if (photo == null) WaitingScreen(model) else PhotoScreen(photo, model.url)
    }
}

@Composable
private fun WaitingScreen(model: PhotoViewModel) {
    var people by remember { mutableIntStateOf(0) }
    LaunchedEffect(model) {
        while (true) {
            people = model.people()
            delay(1_000)
        }
    }

    Row(
        modifier = Modifier.fillMaxSize().padding(horizontal = 64.dp, vertical = 36.dp),
        horizontalArrangement = Arrangement.spacedBy(48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(stringResource(R.string.title), style = MaterialTheme.typography.displaySmall)
            Text(
                stringResource(R.string.step_scan),
                modifier = Modifier.padding(top = 12.dp),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(stringResource(R.string.step_pick), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.step_tap), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.people, people),
                modifier = Modifier.padding(top = 12.dp),
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                stringResource(R.string.remote_help),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        val url = model.url
        if (url != null) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                QrCode(url, stringResource(R.string.qr_description), Modifier.size(300.dp))
                Text(url, style = MaterialTheme.typography.bodyMedium)
            }
        } else {
            Text(
                stringResource(if (model.serverFailed) R.string.server_failed else R.string.no_network),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }
}

@Composable
private fun PhotoScreen(photo: Bitmap, url: String?) {
    var showQr by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focus)
            .clickable(interactionSource = null, indication = null) { showQr = !showQr },
    ) {
        Image(
            photo.asImageBitmap(),
            contentDescription = stringResource(R.string.photo_description),
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Fit,
        )
        if (showQr && url != null) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(36.dp)
                    .background(Color.White)
                    .padding(bottom = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                QrCode(url, stringResource(R.string.qr_description), Modifier.size(180.dp))
                Text(
                    stringResource(R.string.join),
                    modifier = Modifier.padding(horizontal = 10.dp),
                    color = Color.Black,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
    }
}
