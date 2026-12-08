package com.exerciseinstructor.calendar

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import com.exerciseinstructor.domain.BusyWindow
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

data class DeviceCalendarInfo(
    val id: Long,
    val displayName: String,
    val accountName: String
)

class CalendarMeetingChecker(private val context: Context) {

    fun hasCalendarPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CALENDAR
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun listDeviceCalendars(): List<DeviceCalendarInfo> {
        if (!hasCalendarPermission()) return emptyList()

        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.ACCOUNT_NAME
        )

        val result = mutableListOf<DeviceCalendarInfo>()
        runCatching {
            context.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                projection,
                "${CalendarContract.Calendars.VISIBLE} = 1",
                null,
                "${CalendarContract.Calendars.CALENDAR_DISPLAY_NAME} ASC"
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars._ID)
                val nameIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME)
                val accountIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.ACCOUNT_NAME)
                while (cursor.moveToNext()) {
                    result += DeviceCalendarInfo(
                        id = cursor.getLong(idIdx),
                        displayName = cursor.getString(nameIdx) ?: "Calendar",
                        accountName = cursor.getString(accountIdx) ?: ""
                    )
                }
            }
        }
        return result
    }

    /**
     * Queries busy calendar instances between [from] and [to].
     * Ignores all-day events, free/available events, and declined meetings.
     */
    fun getBusyWindows(
        from: ZonedDateTime,
        to: ZonedDateTime,
        selectedCalendarIds: Set<Long>
    ): List<BusyWindow> {
        if (!hasCalendarPermission()) return emptyList()

        val startMillis = from.toInstant().toEpochMilli()
        val endMillis = to.toInstant().toEpochMilli()

        val builder = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(builder, startMillis)
        ContentUris.appendId(builder, endMillis)

        val projection = arrayOf(
            CalendarContract.Instances.CALENDAR_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.AVAILABILITY,
            CalendarContract.Instances.SELF_ATTENDEE_STATUS
        )

        val zone = ZoneId.systemDefault()
        val windows = mutableListOf<BusyWindow>()

        runCatching {
            context.contentResolver.query(
                builder.build(),
                projection,
                null,
                null,
                "${CalendarContract.Instances.BEGIN} ASC"
            )?.use { cursor ->
                val calIdIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.CALENDAR_ID)
                val titleIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.TITLE)
                val beginIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.BEGIN)
                val endIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.END)
                val allDayIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.ALL_DAY)
                val availIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.AVAILABILITY)
                val statusIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.SELF_ATTENDEE_STATUS)

                while (cursor.moveToNext()) {
                    val calId = cursor.getLong(calIdIdx)
                    if (selectedCalendarIds.isNotEmpty() && calId !in selectedCalendarIds) continue

                    val isAllDay = cursor.getInt(allDayIdx) == 1
                    if (isAllDay) continue

                    val availability = cursor.getInt(availIdx)
                    if (availability == CalendarContract.Events.AVAILABILITY_FREE) continue

                    val attendeeStatus = cursor.getInt(statusIdx)
                    if (attendeeStatus == CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED) continue

                    val begin = cursor.getLong(beginIdx)
                    val end = cursor.getLong(endIdx)
                    if (end <= begin) continue

                    windows += BusyWindow(
                        start = Instant.ofEpochMilli(begin).atZone(zone),
                        end = Instant.ofEpochMilli(end).atZone(zone),
                        title = cursor.getString(titleIdx) ?: "Meeting"
                    )
                }
            }
        }
        return windows
    }
}
