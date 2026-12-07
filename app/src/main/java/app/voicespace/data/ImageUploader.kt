package app.voicespace.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.storage.storage
import io.ktor.http.ContentType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max

enum class ImageBucket(val id: String) { AVATARS("avatars"), COMMUNITY_ICONS("community-icons") }

/** Downscales a picked image to a small square-ish JPEG and uploads it to a public bucket. */
@Singleton
class ImageUploader @Inject constructor(
    @ApplicationContext private val context: Context,
    private val supabase: SupabaseClient,
) {
    suspend fun upload(uri: Uri, bucket: ImageBucket, userId: String): String {
        val bytes = withContext(Dispatchers.Default) { compress(uri) }
        // Files must live under the uploader's uid folder (storage policy + account deletion).
        val path = "$userId/${System.currentTimeMillis()}.jpg"
        val storage = supabase.storage.from(bucket.id)
        storage.upload(path, bytes) {
            upsert = false
            contentType = ContentType.Image.JPEG
        }
        return storage.publicUrl(path)
    }

    private fun compress(uri: Uri, maxSide: Int = 512): ByteArray {
        val bitmap = decode(uri, maxSide)
        val scale = maxSide.toFloat() / max(bitmap.width, bitmap.height)
        val scaled = if (scale < 1f) {
            Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt(), (bitmap.height * scale).toInt(), true)
        } else bitmap
        return ByteArrayOutputStream().use { out ->
            scaled.compress(Bitmap.CompressFormat.JPEG, 85, out)
            out.toByteArray()
        }
    }

    private fun decode(uri: Uri, maxSide: Int): Bitmap =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            // ImageDecoder applies EXIF rotation and lets us decode at a reduced size.
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                val largest = max(info.size.width, info.size.height)
                if (largest > maxSide * 2) {
                    val s = (maxSide * 2).toFloat() / largest
                    decoder.setTargetSize((info.size.width * s).toInt(), (info.size.height * s).toInt())
                }
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            context.contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, opts) }
                ?: error("Couldn't read that image")
        }
}
