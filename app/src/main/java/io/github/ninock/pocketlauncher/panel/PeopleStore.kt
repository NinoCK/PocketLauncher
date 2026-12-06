package io.github.ninock.pocketlauncher.panel

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.ContactsContract
import android.util.Log
import androidx.annotation.WorkerThread
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import io.github.ninock.pocketlauncher.core.panel.Person
import io.github.ninock.pocketlauncher.core.panel.peoplePhotoName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * What the people card keeps of a contact (L14), without the contacts permission. The system's contact picker
 * (`ACTION_PICK` on phone numbers) hands the launcher a URI it may read just for now; [read] copies from it the name,
 * number, lookup URI and the photo thumbnail while that lasts, and the card never asks the contacts provider again. The
 * photos are small PNGs in the app's own `people` folder, one per person ([peoplePhotoName]).
 */
class PeopleStore(context: Context) {
    private val app = context.applicationContext
    private val folder = File(app.filesDir, FOLDER)

    /**
     * The person behind [picked], a row of the picker's reply, as [id]: its name, number, lookup URI and, when the
     * contact has one, its photo saved. Null when the row can't be read or has no number. Blocking: call it on IO.
     */
    @WorkerThread
    fun read(picked: Uri, id: String): Person? {
        val columns = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
            ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
            ContactsContract.CommonDataKinds.Phone.LOOKUP_KEY,
            ContactsContract.CommonDataKinds.Phone.PHOTO_THUMBNAIL_URI,
        )
        val row = try {
            app.contentResolver.query(picked, columns, null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                Row(
                    name = cursor.getString(0).orEmpty(),
                    number = cursor.getString(1).orEmpty(),
                    contactId = if (cursor.isNull(2)) null else cursor.getLong(2),
                    lookupKey = cursor.getString(3),
                    photo = cursor.getString(4),
                )
            }
        } catch (e: RuntimeException) {
            // A reply the picker gave no read grant for, or a provider that went away.
            Log.w(TAG, "The picked contact couldn't be read", e)
            null
        } ?: return null
        if (row.number.isBlank()) return null
        val lookup = if (row.contactId != null && !row.lookupKey.isNullOrEmpty()) {
            ContactsContract.Contacts.getLookupUri(row.contactId, row.lookupKey)?.toString()
        } else {
            null
        }
        val saved = row.photo?.let { savePhoto(Uri.parse(it), id) } == true
        return Person(id, row.name.trim().ifEmpty { row.number }, row.number.trim(), lookup, saved)
    }

    private class Row(val name: String, val number: String, val contactId: Long?, val lookupKey: String?, val photo: String?)

    /** Saves the picture at [source] as [id]'s photo, at most [PHOTO_PX] on its longer side; false when there is none to save. */
    private fun savePhoto(source: Uri, id: String): Boolean = try {
        val decoded = app.contentResolver.openInputStream(source)?.use(BitmapFactory::decodeStream)
        if (decoded == null) {
            false
        } else {
            val scale = PHOTO_PX.toFloat() / maxOf(decoded.width, decoded.height)
            val small = if (scale < 1f) Bitmap.createScaledBitmap(decoded, (decoded.width * scale).toInt().coerceAtLeast(1), (decoded.height * scale).toInt().coerceAtLeast(1), true) else decoded
            folder.mkdirs()
            File(folder, peoplePhotoName(id)).outputStream().use { small.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    } catch (e: IOException) {
        Log.w(TAG, "A contact's photo couldn't be saved", e)
        false
    } catch (e: RuntimeException) {
        // The photo's URI wasn't covered by the picker's grant.
        Log.w(TAG, "A contact's photo couldn't be read", e)
        false
    }

    /** [id]'s saved photo, or null when there is none. */
    suspend fun loadPhoto(id: String): ImageBitmap? = withContext(Dispatchers.IO) {
        val file = File(folder, peoplePhotoName(id))
        if (file.isFile) BitmapFactory.decodeFile(file.path)?.asImageBitmap() else null
    }

    /** Deletes the saved photos named [names] ([peoplePhotoName]). */
    suspend fun delete(names: Collection<String>) {
        if (names.isEmpty()) return
        withContext(Dispatchers.IO) { names.forEach { File(folder, it).delete() } }
    }

    private companion object {
        const val TAG = "PeopleStore"
        const val FOLDER = "people"

        /** The longer side of a saved photo: ample for an avatar of about 56 dp. */
        const val PHOTO_PX = 192
    }
}
