package com.example.device

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.Settings
import android.telephony.SmsManager
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.example.data.local.DeviceLogDao
import com.example.data.local.LocalDeviceLogEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class PermissionStatusItem(
    val permission: String,
    val title: String,
    val description: String,
    val granted: Boolean,
    val isSpecialSetting: Boolean = false
)

data class InstalledAppInfo(
    val label: String,
    val packageName: String
)

data class ContactEntry(
    val name: String,
    val phoneNumber: String
)

data class DeviceActionResult(
    val success: Boolean,
    val message: String
)

class DeviceControlManager(
    private val context: Context,
    private val logDao: DeviceLogDao
) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    suspend fun logAction(action: String, status: String, detail: String) {
        withContext(Dispatchers.IO) {
            logDao.insertLog(
                LocalDeviceLogEntity(
                    action = action,
                    status = status,
                    detail = detail
                )
            )
        }
    }

    fun getPermissionSnapshot(): List<PermissionStatusItem> {
        fun has(perm: String): Boolean =
            ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED

        val list = mutableListOf(
            PermissionStatusItem(
                permission = Manifest.permission.RECORD_AUDIO,
                title = "Microphone (Voice Assistant)",
                description = "Hindi/English speech recognition and Hey Harsh AI hands-free mode",
                granted = has(Manifest.permission.RECORD_AUDIO)
            ),
            PermissionStatusItem(
                permission = Manifest.permission.CAMERA,
                title = "Camera (CameraX & Vision)",
                description = "Capture photos for AI vision Q&A and Photo Studio",
                granted = has(Manifest.permission.CAMERA)
            ),
            PermissionStatusItem(
                permission = Manifest.permission.READ_CONTACTS,
                title = "Contacts",
                description = "Look up contacts by name for calls and SMS composition",
                granted = has(Manifest.permission.READ_CONTACTS)
            ),
            PermissionStatusItem(
                permission = Manifest.permission.CALL_PHONE,
                title = "Phone Calls",
                description = "Place calls only after explicit owner confirmation",
                granted = has(Manifest.permission.CALL_PHONE)
            ),
            PermissionStatusItem(
                permission = Manifest.permission.SEND_SMS,
                title = "SMS Messaging",
                description = "Send SMS only after explicit owner confirmation",
                granted = has(Manifest.permission.SEND_SMS)
            )
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            list.add(
                PermissionStatusItem(
                    permission = Manifest.permission.POST_NOTIFICATIONS,
                    title = "Notifications",
                    description = "Reminders, task completion alerts & foreground voice bar",
                    granted = has(Manifest.permission.POST_NOTIFICATIONS)
                )
            )
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            list.add(
                PermissionStatusItem(
                    permission = Manifest.permission.BLUETOOTH_CONNECT,
                    title = "Bluetooth Status",
                    description = "Inspect paired devices and open Bluetooth settings",
                    granted = has(Manifest.permission.BLUETOOTH_CONNECT)
                )
            )
        }
        list.add(
            PermissionStatusItem(
                permission = "FILE_PICKER_SAF",
                title = "Files & Media Access (Zero-Permission Picker)",
                description = "Android Photo Picker, Video Picker & Document SAF work independently without storage permission",
                granted = true,
                isSpecialSetting = true
            )
        )
        list.add(
            PermissionStatusItem(
                permission = "ACCESSIBILITY_SERVICE",
                title = "Accessibility Service",
                description = "Owner-authorized screen understanding and global Android actions",
                granted = HarshAccessibilityService.isConnected.value,
                isSpecialSetting = true
            )
        )
        list.add(
            PermissionStatusItem(
                permission = "NOTIFICATION_LISTENER",
                title = "Notification Access",
                description = "Read and summarize incoming device notifications",
                granted = HarshNotificationListenerService.isConnected.value,
                isSpecialSetting = true
            )
        )
        return list
    }

    fun getInstalledLauncherApps(): List<InstalledAppInfo> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val pm = context.packageManager
        val resolved = pm.queryIntentActivities(intent, 0)
        return resolved.mapNotNull { info ->
            val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
            val label = info.loadLabel(pm).toString().trim()
            if (label.isBlank()) null else InstalledAppInfo(label = label, packageName = pkg)
        }.distinctBy { it.packageName }.sortedBy { it.label.lowercase() }
    }

    suspend fun openInstalledApp(query: String): DeviceActionResult {
        val normalizedHindi = query.lowercase()
            .replace("व्हाट्सएप", "whatsapp")
            .replace("व्हाट्सऐप", "whatsapp")
            .replace("यूट्यूब", "youtube")
            .replace("कैमरा", "camera")
            .replace("सेटिंग्स", "settings")
            .replace("सेटिंग", "settings")
            .replace("क्रोम", "chrome")
            .replace("गैलरी", "gallery")
            .replace("कैलकुलेटर", "calculator")
            .replace("कैलेंडर", "calendar")
            .replace("क्लॉक", "clock")
            .replace("इंस्टाग्राम", "instagram")
            .replace("मैप्स", "maps")
            .replace("जीमेल", "gmail")
            .replace("फोन", "phone")
        val clean = normalizedHindi
            .replace(Regex("(open|launch|start|kholo|khol do|chalao|app|खोलो|खोल दो|चलाओ|ऐप|ओपन|को)"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (clean.isBlank()) {
            return DeviceActionResult(false, "Please specify which app to open.")
        }
        val apps = getInstalledLauncherApps()
        val match = apps.firstOrNull { it.label.equals(clean, ignoreCase = true) }
            ?: apps.firstOrNull { it.label.lowercase().contains(clean) || it.packageName.lowercase().contains(clean) }
            ?: apps.firstOrNull { clean.contains(it.label.lowercase()) && it.label.length >= 3 }

        return if (match != null) {
            val launchIntent = context.packageManager.getLaunchIntentForPackage(match.packageName)
            if (launchIntent != null) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(launchIntent)
                logAction("OPEN_APP", "SUCCESS", "Launched ${match.label} (${match.packageName})")
                DeviceActionResult(true, "Opened ${match.label}.")
            } else {
                logAction("OPEN_APP", "FAILED", "No launch intent for ${match.packageName}")
                DeviceActionResult(false, "Found ${match.label}, but Android cannot launch it directly.")
            }
        } else {
            logAction("OPEN_APP", "NOT_FOUND", "No installed app matched '$clean'")
            DeviceActionResult(false, "No installed app matching '$clean' was found on this device.")
        }
    }

    suspend fun setAlarm(hour: Int, minute: Int, label: String): DeviceActionResult {
        return try {
            val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                putExtra(AlarmClock.EXTRA_HOUR, hour.coerceIn(0, 23))
                putExtra(AlarmClock.EXTRA_MINUTES, minute.coerceIn(0, 59))
                putExtra(AlarmClock.EXTRA_MESSAGE, label.ifBlank { "Harsh AI Alarm" })
                putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            logAction("SET_ALARM", "SUCCESS", "Alarm requested for %02d:%02d (%s)".format(hour, minute, label))
            DeviceActionResult(true, "Alarm set for %02d:%02d — %s.".format(hour, minute, label))
        } catch (e: Exception) {
            logAction("SET_ALARM", "FAILED", e.localizedMessage ?: "No alarm app")
            DeviceActionResult(false, "Could not launch Clock alarm intent: ${e.localizedMessage}")
        }
    }

    suspend fun setTimer(seconds: Int, label: String): DeviceActionResult {
        return try {
            val safeSec = seconds.coerceAtLeast(5)
            val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
                putExtra(AlarmClock.EXTRA_LENGTH, safeSec)
                putExtra(AlarmClock.EXTRA_MESSAGE, label.ifBlank { "Harsh AI Timer" })
                putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            logAction("SET_TIMER", "SUCCESS", "Timer requested for ${safeSec}s ($label)")
            DeviceActionResult(true, "Timer set for $safeSec seconds ($label).")
        } catch (e: Exception) {
            logAction("SET_TIMER", "FAILED", e.localizedMessage ?: "No timer app")
            DeviceActionResult(false, "Could not start Clock timer: ${e.localizedMessage}")
        }
    }

    suspend fun createCalendarReminder(title: String, description: String, startMillis: Long): DeviceActionResult {
        return try {
            val intent = Intent(Intent.ACTION_INSERT).apply {
                data = CalendarContract.Events.CONTENT_URI
                putExtra(CalendarContract.Events.TITLE, title.ifBlank { "Harsh AI Reminder" })
                putExtra(CalendarContract.Events.DESCRIPTION, description)
                putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startMillis)
                putExtra(CalendarContract.EXTRA_EVENT_END_TIME, startMillis + 30 * 60 * 1000L)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            logAction("REMINDER", "SUCCESS", "Opened Calendar event composer for '$title'")
            DeviceActionResult(true, "Opened Calendar reminder composer for '$title'.")
        } catch (e: Exception) {
            logAction("REMINDER", "FAILED", e.localizedMessage ?: "No calendar app")
            DeviceActionResult(false, "Could not open Calendar reminder: ${e.localizedMessage}")
        }
    }

    suspend fun adjustVolume(action: String): DeviceActionResult {
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        return try {
            when (action.uppercase()) {
                "UP" -> audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                "DOWN" -> audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                "MUTE" -> audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, 0, AudioManager.FLAG_SHOW_UI)
                "MAX" -> audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, max, AudioManager.FLAG_SHOW_UI)
                else -> {
                    val pct = action.filter { it.isDigit() }.toIntOrNull()
                    if (pct != null) {
                        val target = ((pct.coerceIn(0, 100) / 100f) * max).toInt()
                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, target, AudioManager.FLAG_SHOW_UI)
                    } else {
                        audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_SAME, AudioManager.FLAG_SHOW_UI)
                    }
                }
            }
            val updated = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            logAction("VOLUME", "SUCCESS", "Action=$action ($current -> $updated / $max)")
            DeviceActionResult(true, "Media volume updated ($updated / $max).")
        } catch (e: Exception) {
            logAction("VOLUME", "FAILED", e.localizedMessage ?: "Volume error")
            DeviceActionResult(false, "Volume control failed: ${e.localizedMessage}")
        }
    }

    fun getMediaVolumePercent(): Int {
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val cur = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        return (cur * 100) / max
    }

    suspend fun setMediaVolumePercent(percent: Int) {
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val target = ((percent.coerceIn(0, 100) / 100f) * max).toInt()
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, target, AudioManager.FLAG_SHOW_UI)
        logAction("VOLUME_SET", "SUCCESS", "Set media volume to $percent%")
    }

    suspend fun controlMediaPlayback(command: String): DeviceActionResult {
        val keyCode = when (command.uppercase()) {
            "PLAY_PAUSE", "PLAY", "PAUSE" -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            "NEXT" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "PREVIOUS", "PREV" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            "STOP" -> KeyEvent.KEYCODE_MEDIA_STOP
            else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
        }
        return try {
            audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
            logAction("MEDIA_CONTROL", "SUCCESS", "Dispatched $command")
            DeviceActionResult(true, "Sent media playback command: $command.")
        } catch (e: Exception) {
            logAction("MEDIA_CONTROL", "FAILED", e.localizedMessage ?: "Media error")
            DeviceActionResult(false, "Media control failed: ${e.localizedMessage}")
        }
    }

    fun searchContacts(query: String): List<ContactEntry> {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return emptyList()
        }
        val results = mutableListOf<ContactEntry>()
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        val selection = if (query.isBlank()) null else "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?"
        val selectionArgs = if (query.isBlank()) null else arrayOf("%${query.trim()}%")
        try {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cursor.moveToNext() && results.size < 25) {
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else ""
                    val num = if (numIdx >= 0) cursor.getString(numIdx).orEmpty() else ""
                    if (name.isNotBlank() && num.isNotBlank()) {
                        results.add(ContactEntry(name, num))
                    }
                }
            }
        } catch (_: Exception) {
        }
        return results
    }

    suspend fun placeCall(phoneOrName: String): DeviceActionResult {
        val number = resolvePhoneNumber(phoneOrName)
            ?: return DeviceActionResult(false, "No valid phone number found for '$phoneOrName'.")
        val hasCallPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) ==
            PackageManager.PERMISSION_GRANTED
        return try {
            val action = if (hasCallPerm) Intent.ACTION_CALL else Intent.ACTION_DIAL
            val intent = Intent(action, Uri.parse("tel:${Uri.encode(number)}")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            logAction("CALL", "SUCCESS", "Initiated ${if (hasCallPerm) "direct call" else "dialer"} to $number")
            DeviceActionResult(
                true,
                if (hasCallPerm) "Calling $number..." else "Opened Phone dialer for $number (grant CALL_PHONE for direct calling)."
            )
        } catch (e: Exception) {
            logAction("CALL", "FAILED", e.localizedMessage ?: "Call failed")
            DeviceActionResult(false, "Call failed: ${e.localizedMessage}")
        }
    }

    suspend fun sendOrComposeSms(recipient: String, message: String, directSendApproved: Boolean): DeviceActionResult {
        val number = resolvePhoneNumber(recipient)
            ?: return DeviceActionResult(false, "No phone number found for '$recipient'.")
        val hasSmsPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) ==
            PackageManager.PERMISSION_GRANTED
        return try {
            if (directSendApproved && hasSmsPerm && message.isNotBlank()) {
                val smsManager = context.getSystemService(SmsManager::class.java)
                smsManager.sendTextMessage(number, null, message, null, null)
                logAction("SMS_SEND", "SUCCESS", "Sent SMS to $number")
                DeviceActionResult(true, "SMS sent to $number.")
            } else {
                val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(number)}")).apply {
                    putExtra("sms_body", message)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                logAction("SMS_COMPOSE", "SUCCESS", "Opened SMS composer for $number")
                DeviceActionResult(true, "Opened SMS app for $number with your message ready.")
            }
        } catch (e: Exception) {
            logAction("SMS", "FAILED", e.localizedMessage ?: "SMS error")
            DeviceActionResult(false, "SMS failed: ${e.localizedMessage}")
        }
    }

    private fun resolvePhoneNumber(input: String): String? {
        val digits = input.filter { it.isDigit() || it == '+' }
        if (digits.length >= 7) return digits
        val match = searchContacts(input).firstOrNull()
        return match?.phoneNumber
    }

    fun openWifiControlPanel(): DeviceActionResult {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
        } else {
            Intent(Settings.ACTION_WIFI_SETTINGS)
        }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            DeviceActionResult(true, "Opened Android Wi-Fi & Internet settings.")
        } catch (_: Exception) {
            try {
                context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                DeviceActionResult(true, "Opened Android Wi-Fi settings.")
            } catch (e: Exception) {
                DeviceActionResult(false, "Could not open Wi-Fi settings: ${e.localizedMessage}")
            }
        }
    }

    fun openBluetoothSettings(): DeviceActionResult {
        return try {
            context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            DeviceActionResult(true, "Opened Android Bluetooth settings.")
        } catch (e: Exception) {
            DeviceActionResult(false, "Could not open Bluetooth settings: ${e.localizedMessage}")
        }
    }

    fun openAccessibilitySettings(): DeviceActionResult {
        return try {
            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            DeviceActionResult(true, "Opened Android Accessibility Settings. Enable 'Harsh AI Device Assistant'.")
        } catch (e: Exception) {
            openAppDetailsSettings("Accessibility Settings unavailable directly (${e.localizedMessage}). Opened App Info instead.")
        }
    }

    fun openNotificationListenerSettings(): DeviceActionResult {
        return try {
            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            DeviceActionResult(true, "Opened Android Notification Access Settings. Enable 'Harsh AI Notification Bridge'.")
        } catch (e: Exception) {
            openAppDetailsSettings("Notification Access screen unavailable directly (${e.localizedMessage}). Opened App Info instead.")
        }
    }

    fun openAppDetailsSettings(note: String = "Opened Harsh AI App Permissions."): DeviceActionResult {
        return try {
            val intent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null)
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            DeviceActionResult(true, note)
        } catch (e: Exception) {
            DeviceActionResult(false, "Could not open Android Settings: ${e.localizedMessage}")
        }
    }

    fun shareFile(file: File, mimeType: String, chooserTitle: String = "Share via Harsh AI"): Boolean {
        return try {
            if (!file.exists()) return false
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val chooser = Intent.createChooser(intent, chooserTitle).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(chooser)
            true
        } catch (_: Exception) {
            false
        }
    }
}
