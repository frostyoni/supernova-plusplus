package com.supernova.launcher.ui

import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import java.util.Calendar

// Whether a title of today's calendar events holds the keyword. Needs
// READ_CALENDAR; false without it. Blocking: call it off the main thread.
internal object CalendarKeyword {
    fun matchesToday(context: Context, keyword: String): Boolean {
        if (ContextCompat.checkSelfPermission(context, android.Manifest.permission.READ_CALENDAR) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        val today = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val begin = today.timeInMillis
        val end = begin + 24 * 60 * 60 * 1000L - 1
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
            .also { ContentUris.appendId(it, begin); ContentUris.appendId(it, end) }
            .build()
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(CalendarContract.Instances.TITLE),
                "${CalendarContract.Instances.TITLE} LIKE ?",
                arrayOf("%$keyword%"),
                null
            )?.use { cursor ->
                val title = cursor.getColumnIndexOrThrow(CalendarContract.Instances.TITLE)
                while (cursor.moveToNext()) {
                    if (cursor.getString(title).contains(keyword, ignoreCase = true)) return@runCatching true
                }
                false
            } ?: false
        }.getOrDefault(false)
    }
}
