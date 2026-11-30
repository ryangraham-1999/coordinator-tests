package com.streamlinemyjob.inspect.photo

import android.graphics.BitmapFactory
import com.streamlinemyjob.inspect.AppContainer
import com.streamlinemyjob.inspect.data.Ok

/**
 * S4.8b (designs/stage-4-home-and-theme.md 4.9a): adds the damage type to the stamp of a finding's photos once it is saved. A photo
 * taken before the damage type was picked is stamped `<reg> · <date> · <area list> › <area>`; the damage is the stamp's last part, so
 * after this it reads `... › <area> · <damage>`, with ` · <damage>` drawn on the end of the strip already there and nothing else
 * drawn again ([PhotoEncoder.appendDamage]). The photo replaces the old file
 * ([com.streamlinemyjob.inspect.data.Repository.replaceStampedPhoto]). Blocking: run it off the main thread. A photo that cannot be
 * done (file missing, folder gone) is left as it was and tried again the next time the finding is saved. A stamp that already shows a
 * damage type is never changed.
 */
object PhotoDamageLabel {
    /** How many photos had the damage type added. */
    fun run(container: AppContainer, findingId: String): Int {
        val repository = container.repository()
        val stamp = repository.stampInfo(findingId) ?: return 0
        val damageId = stamp.damageValueId ?: return 0
        val damageName = stamp.damageName ?: return 0
        var done = 0
        for (photo in repository.photosToAddDamage(findingId)) {
            val end = photo.stampEndPx ?: continue
            val font = photo.stampFontPx ?: continue
            val bitmap = try {
                if (container.photoFolder.exists(photo.relPath)) container.photoFolder.open(photo.relPath).use { BitmapFactory.decodeStream(it) } else null
            } catch (e: Exception) {
                null
            } ?: continue
            try {
                val encoded = PhotoEncoder.appendDamage(bitmap, damageName, end, font) as? PhotoEncoder.Encoded ?: continue
                val result = repository.replaceStampedPhoto(
                    photo.id, encoded.bytes, encoded.width, encoded.height, encoded.quality, encoded.reduced, damageId, encoded.stampEndPx,
                )
                if (result is Ok) done++
            } finally {
                bitmap.recycle()
            }
        }
        return done
    }
}
