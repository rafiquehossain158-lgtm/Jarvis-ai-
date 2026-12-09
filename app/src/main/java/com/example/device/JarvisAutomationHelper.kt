package com.example.device

import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.Settings

class JarvisAutomationHelper(private val context: Context) {

    fun setFlashlight(enabled: Boolean): String {
        return try {
            val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val cameraId = cameraManager.cameraIdList.firstOrNull { id ->
                val characteristics = cameraManager.getCameraCharacteristics(id)
                characteristics.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
            if (cameraId != null) {
                cameraManager.setTorchMode(cameraId, enabled)
                if (enabled) "টর্চলাইট চালু করা হয়েছে স্যার।" else "টর্চলাইট বন্ধ করা হয়েছে স্যার।"
            } else {
                "এই ডিভাইসে ফ্ল্যাশলাইট পাওয়া যায়নি।"
            }
        } catch (e: Exception) {
            "টর্চ নিয়ন্ত্রণ করতে পারছি না, ক্যামেরা পারমিশন চেক করুন।"
        }
    }

    fun makePhoneCall(number: String): String {
        val clean = number.filter { it.isDigit() || it == '+' }
        val uri = if (clean.isNotEmpty()) Uri.parse("tel:$clean") else Uri.parse("tel:")
        val intent = Intent(Intent.ACTION_DIAL, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        return if (clean.isNotEmpty()) "$clean নম্বরে ডায়াল করা হচ্ছে স্যার।" else "ডায়ালার ওপেন করা হয়েছে স্যার।"
    }

    fun sendWhatsAppMessage(message: String = ""): String {
        return try {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                data = Uri.parse("https://wa.me/?text=${Uri.encode(message)}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            "হোয়াটসঅ্যাপ ওপেন করা হয়েছে স্যার।"
        } catch (e: Exception) {
            "হোয়াটসঅ্যাপ চালু করা যাচ্ছে না।"
        }
    }

    fun openSetting(settingType: String): String {
        val action = when (settingType) {
            "wifi" -> Settings.ACTION_WIFI_SETTINGS
            "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "dnd" -> Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS
            else -> Settings.ACTION_SETTINGS
        }
        val intent = Intent(action).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        context.startActivity(intent)
        return "$settingType সেটিংস খোলা হয়েছে স্যার।"
    }

    fun openMediaSearch(query: String): String {
        val q = if (query.isBlank()) "music" else query.trim()
        val intent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://m.youtube.com/results?search_query=${Uri.encode(q)}")
        ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        context.startActivity(intent)
        return "$q চালু করা হচ্ছে স্যার।"
    }

    fun setTimerMinutes(minutes: Int): String {
        val safeMinutes = if (minutes <= 0) 1 else minutes
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, safeMinutes * 60)
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        return "$safeMinutes মিনিটের টাইমার সেট করা হয়েছে স্যার।"
    }

    fun runMacroRoutine(routine: String): String {
        return when (routine) {
            "good_morning" -> {
                setFlashlight(false)
                "গুড মর্নিং স্যার! সিস্টেম সক্রিয় হয়েছে—টর্চ অফ করা হয়েছে এবং দিনের ব্রিফিং প্রস্তুত।"
            }
            "night_mode" -> {
                setFlashlight(false)
                openSetting("dnd")
                "নাইট মোড সক্রিয় করা হয়েছে। শুভরাত্রি স্যার।"
            }
            else -> "ম্যাক্রো রুটিন সম্পন্ন হয়েছে।"
        }
    }

    fun handleCommand(rawCommand: String): String {
        val cmd = rawCommand.lowercase().trim()
        return when {
            cmd.contains("good morning") || cmd.contains("গুড মর্নিং") -> runMacroRoutine("good_morning")
            cmd.contains("night mode") || cmd.contains("নাইট মোড") -> runMacroRoutine("night_mode")
            cmd.contains("টর্চ অন") || cmd.contains("ফ্ল্যাশ অন") || cmd.contains("torch on") || cmd.contains("flashlight on") -> setFlashlight(true)
            cmd.contains("টর্চ অফ") || cmd.contains("টর্চ বন্ধ") || cmd.contains("torch off") || cmd.contains("flashlight off") -> setFlashlight(false)
            cmd.contains("ওয়াইফাই") || cmd.contains("wifi") -> openSetting("wifi")
            cmd.contains("ব্লুটুথ") || cmd.contains("bluetooth") -> openSetting("bluetooth")
            cmd.contains("dnd") || cmd.contains("ডু নট ডিস্টার্ব") || cmd.contains("সাইলেন্ট") -> openSetting("dnd")
            cmd.contains("whatsapp") || cmd.contains("হোয়াটসঅ্যাপ") -> sendWhatsAppMessage("")
            cmd.contains("কল") || cmd.contains("call") -> makePhoneCall(cmd)
            cmd.contains("টাইমার") || cmd.contains("timer") -> {
                val mins = cmd.filter { it.isDigit() }.toIntOrNull() ?: 1
                setTimerMinutes(mins)
            }
            cmd.contains("গান") || cmd.contains("play") || cmd.contains("ইউটিউব") || cmd.contains("youtube") -> {
                val query = cmd.replace("গান", "").replace("চালাও", "").replace("play", "").replace("youtube", "").replace("ইউটিউব", "").trim()
                openMediaSearch(query)
            }
            else -> ""
        }
    }
}
