package io.github.ninock.pocketlauncher.icons

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import androidx.annotation.WorkerThread
import io.github.ninock.pocketlauncher.core.icons.IconEntryHeader
import io.github.ninock.pocketlauncher.core.icons.IconStamp
import io.github.ninock.pocketlauncher.core.icons.iconEntryName
import io.github.ninock.pocketlauncher.core.icons.iconFoldersToPrune
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import androidx.core.util.AtomicFile
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * App icons on disk (spec §6.5), so a cold start reads them instead of loading every app's resources again:
 * - one folder per [io.github.ninock.pocketlauncher.core.icons.IconStyle.signature] (shape, themed icons, size, density,
 *   dark theme, colours), so a settings change renders into a new folder; the folder of the style used before is
 *   kept, so switching back is instant, and older ones are deleted;
 * - inside, a folder per package, so an update evicts that package alone, in every kept style;
 * - each entry is its [IconStamp] (the APK path and the package's last update time) and a PNG; one whose stamp no
 *   longer matches the app is rendered again;
 * - entries are written to a new file, synced and renamed into place (AtomicFile), and carry their image's length,
 *   so neither a crash nor a power loss leaves half an entry that would be read.
 *
 * Not thread-safe: the icon cache uses it from its one icon dispatcher only. Every failure is logged and treated as
 * a miss; the cache never breaks an icon.
 */
class IconDiskCache(private val root: File) {
    /** Starts using [signature]'s folder, keeping the previous one and deleting the others. */
    @WorkerThread
    fun use(signature: String) {
        try {
            val folder = File(root, signature)
            if (!folder.isDirectory && !folder.mkdirs()) return
            val used = root.listFiles { file -> file.isDirectory }.orEmpty().associate { it.name to it.lastModified() }
            iconFoldersToPrune(used, signature).forEach { File(root, it).deleteRecursively() }
            folder.setLastModified(System.currentTimeMillis())
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't prepare the icon folder", e)
        }
    }

    /** The icon stored for this app in [signature]'s folder when it was rendered from [stamp]; null otherwise. */
    @WorkerThread
    fun read(signature: String, packageName: String, activityName: String, userSerial: Long, stamp: IconStamp, sizePx: Int): Bitmap? {
        val file = entry(signature, packageName, activityName, userSerial)
        if (!file.isFile) return null
        return try {
            DataInputStream(BufferedInputStream(AtomicFile(file).openRead())).use { input ->
                val entry = IconEntryHeader.read(input)?.takeIf { it.stamp == stamp } ?: return null
                // Exactly the image's length, or nothing: an entry cut short is never decoded halfway.
                val image = IconEntryHeader.readImage(input, entry) ?: return null
                BitmapFactory.decodeByteArray(image, 0, image.size)?.takeIf { it.width == sizePx && it.height == sizePx }
            }
        } catch (e: IOException) {
            Log.w(TAG, "Couldn't read the icon of $packageName", e)
            null
        } catch (e: RuntimeException) {
            Log.w(TAG, "Couldn't decode the icon of $packageName", e)
            null
        }
    }

    /**
     * Stores [bitmap] as this app's icon in [signature]'s folder, rendered from [stamp]: written to a new file, synced
     * to the disk, then renamed over the old entry (AtomicFile), so neither a crash nor a power loss leaves half an
     * entry under the real name.
     */
    @WorkerThread
    fun write(signature: String, packageName: String, activityName: String, userSerial: Long, stamp: IconStamp, bitmap: Bitmap) {
        val file = entry(signature, packageName, activityName, userSerial)
        val parent = file.parentFile ?: return
        val atomic = AtomicFile(file)
        var stream: FileOutputStream? = null
        try {
            if (!parent.isDirectory && !parent.mkdirs()) return
            val image = ByteArrayOutputStream()
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, image)) throw IOException("PNG compression failed")
            stream = atomic.startWrite()
            val out = DataOutputStream(BufferedOutputStream(stream))
            IconEntryHeader.write(out, stamp, image.size())
            image.writeTo(out)
            out.flush()
            atomic.finishWrite(stream)
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't store the icon of $packageName", e)
            if (stream != null) atomic.failWrite(stream)
        }
    }

    /** Deletes [packageName]'s icons from every kept folder: its app was updated, changed or removed. */
    @WorkerThread
    fun evict(packageName: String) {
        try {
            root.listFiles { file -> file.isDirectory }.orEmpty().forEach { File(it, packageName).deleteRecursively() }
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't evict the icons of $packageName", e)
        }
    }

    /** Deletes every stored icon. */
    @WorkerThread
    fun clear() {
        root.deleteRecursively()
    }

    private fun entry(signature: String, packageName: String, activityName: String, userSerial: Long): File =
        File(File(File(root, signature), packageName), iconEntryName(activityName, userSerial))

    private companion object {
        const val TAG = "IconDiskCache"
    }
}
