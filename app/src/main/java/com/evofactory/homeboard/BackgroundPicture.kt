package com.evofactory.homeboard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream

private const val TAG = "Background"

// Sampled down to about a screen's width: a 4K photo is 33 MB in memory as it comes, which the
// smaller boxes haven't got to spare. RGB_565 halves it again - a picture behind the cards has
// nothing to do with the alpha channel.
private const val PICTURE_WIDTH = 1920

/** How much black goes over the picture, so the white text and the cards stay readable */
const val PICTURE_SCRIM = 0.45f

/**
 * The picture chosen in HomeBoard settings › Background, decoded off the main thread.
 *
 * Null while it loads, and if it can't be read any more - the file was deleted, or the USB stick
 * it came from is gone. The background then stays the plain colour instead of going blank.
 */
@Composable
fun rememberBackgroundPicture(uri: String): ImageBitmap? {
    val context = LocalContext.current
    var picture by remember(uri) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(uri) {
        picture = if (uri.isEmpty()) null else withContext(Dispatchers.IO) { loadPicture(context, uri) }
    }
    return picture
}

/** Slow: call off the main thread. Null if the picture can't be read or decoded. */
private fun loadPicture(context: Context, uri: String): ImageBitmap? {
    val parsed = Uri.parse(uri)
    // First pass for the size only, so the second one can sample a big photo down as it decodes
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    val width = read(context, parsed) { BitmapFactory.decodeStream(it, null, bounds); bounds.outWidth }
    if (width == null || width <= 0) return null
    var sample = 1
    while (width / (sample * 2) >= PICTURE_WIDTH) sample *= 2
    val options = BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.RGB_565
    }
    return read(context, parsed) { BitmapFactory.decodeStream(it, null, options) }?.asImageBitmap()
}

/** Opens the picture; null when the provider is gone, refuses us, or the address is nonsense */
private fun <T> read(context: Context, uri: Uri, block: (InputStream) -> T): T? = try {
    context.contentResolver.openInputStream(uri)?.use(block)
} catch (e: IOException) {
    AppLog.d(TAG, "No background picture: $e")
    null
} catch (e: RuntimeException) {
    // A SecurityException once the grant is gone, or a provider that throws on its own
    AppLog.d(TAG, "No background picture: $e")
    null
}
