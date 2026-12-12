package com.kormi.assistant.core

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import java.util.Locale

data class ResolvedApp(
    val packageName: String,
    val displayNameBn: String,
    val canonicalNameEn: String
)

object MixedAppResolver {

    private data class AppAlias(
        val canonicalEn: String,
        val displayBn: String,
        val packages: List<String>,
        val aliases: List<String>
    )

    private val knownApps = listOf(
        AppAlias("WhatsApp", "হোয়াটসঅ্যাপ", listOf("com.whatsapp", "com.whatsapp.w4b"), listOf("whatsapp", "হোয়াটসঅ্যাপ", "হোয়াটসঅ্যাপ", "ওয়াটসঅ্যাপ", "ওয়াটসঅ্যাপ", "হোয়াটস অ্যাপ", "হোয়াটস অ্যাপ", "হোয়াটসাপ")),
        AppAlias("YouTube", "ইউটিউব", listOf("com.google.android.youtube"), listOf("youtube", "ইউটিউব", "ইউ টিউব", "ইউটুব")),
        AppAlias("Chrome", "ক্রোম", listOf("com.android.chrome"), listOf("chrome", "ক্রোম", "ব্রাউজার", "গুগল ক্রোম")),
        AppAlias("bKash", "বিকাশ", listOf("com.bKash.customerapp"), listOf("bkash", "বিকাশ", "বি কাশ")),
        AppAlias("Nagad", "নগদ", listOf("com.konasl.nagad"), listOf("nagad", "নগদ")),
        AppAlias("Rocket", "রকেট", listOf("com.dbbl.mbs.apps.main"), listOf("rocket", "রকেট")),
        AppAlias("Facebook", "ফেসবুক", listOf("com.facebook.katana", "com.facebook.lite"), listOf("facebook", "fb", "ফেসবুক", "এফবি")),
        AppAlias("Messenger", "মেসেঞ্জার", listOf("com.facebook.orca", "com.facebook.mlite"), listOf("messenger", "মেসেঞ্জার", "ম্যাসেঞ্জার")),
        AppAlias("Instagram", "ইনস্টাগ্রাম", listOf("com.instagram.android"), listOf("instagram", "insta", "ইনস্টাগ্রাম", "ইন্সটাগ্রাম")),
        AppAlias("Gmail", "জিমেইল", listOf("com.google.android.gm"), listOf("gmail", "email", "জিমেইল", "ইমেইল", "মেইল")),
        AppAlias("Messages", "মেসেজ", listOf("com.google.android.apps.messaging", "com.android.mms"), listOf("messages", "sms", "মেসেজ", "এসএমএস")),
        AppAlias("Phone", "ফোন", listOf("com.google.android.dialer", "com.android.dialer", "com.samsung.android.dialer"), listOf("phone", "dialer", "call", "ফোন", "ডায়ালার", "কল")),
        AppAlias("Camera", "ক্যামেরা", listOf("com.android.camera", "com.google.android.GoogleCamera", "com.sec.android.app.camera"), listOf("camera", "ক্যামেরা")),
        AppAlias("Gallery", "গ্যালারি", listOf("com.google.android.apps.photos", "com.sec.android.gallery3d", "com.miui.gallery"), listOf("gallery", "photos", "গ্যালারি", "ছবি", "ফটো")),
        AppAlias("Settings", "সেটিংস", listOf("com.android.settings"), listOf("settings", "সেটিংস", "সেটিং")),
        AppAlias("Maps", "ম্যাপস", listOf("com.google.android.apps.maps"), listOf("maps", "google maps", "ম্যাপস", "ম্যাপ", "গুগল ম্যাপ")),
        AppAlias("Calculator", "ক্যালকুলেটর", listOf("com.google.android.calculator", "com.android.calculator2", "com.sec.android.app.popupcalculator"), listOf("calculator", "ক্যালকুলেটর", "হিসাব")),
        AppAlias("Clock", "ঘড়ি/অ্যালার্ম", listOf("com.google.android.deskclock", "com.android.deskclock", "com.sec.android.app.clockpackage"), listOf("clock", "alarm", "ঘড়ি", "অ্যালার্ম")),
        AppAlias("Telegram", "টেলিগ্রাম", listOf("org.telegram.messenger"), listOf("telegram", "টেলিগ্রাম")),
        AppAlias("Play Store", "প্লে স্টোর", listOf("com.android.vending"), listOf("play store", "প্লে স্টোর"))
    )

    fun normalizeBanglaEnglishText(raw: String): String {
        var text = raw.trim()
        for (app in knownApps) {
            for (alias in app.aliases) {
                if (text.contains(alias, ignoreCase = true)) {
                    // Append canonical hint if Bengali alias was used so AI & actions stay exact
                    if (!text.contains(app.canonicalEn, ignoreCase = true)) {
                        text = "$text (${app.canonicalEn})"
                        break
                    }
                }
            }
        }
        return text
    }

    fun resolveAppFromCommand(context: Context, command: String): ResolvedApp? {
        val lower = command.lowercase(Locale.ROOT)
        val pm = context.packageManager

        // 1. Check known mixed Bangla-English aliases
        for (app in knownApps) {
            if (app.aliases.any { lower.contains(it.lowercase(Locale.ROOT)) }) {
                for (pkg in app.packages) {
                    if (pm.getLaunchIntentForPackage(pkg) != null) {
                        return ResolvedApp(pkg, app.displayBn, app.canonicalEn)
                    }
                }
            }
        }

        // 2. Fallback: scan installed launchable apps by label
        return try {
            val mainIntent = Intent(Intent.ACTION_MAIN, null).addCategory(Intent.CATEGORY_LAUNCHER)
            val resolved = pm.queryIntentActivities(mainIntent, PackageManager.MATCH_ALL)
            for (info in resolved) {
                val label = info.loadLabel(pm).toString()
                if (label.length >= 3 && lower.contains(label.lowercase(Locale.ROOT))) {
                    val pkg = info.activityInfo.packageName
                    return ResolvedApp(pkg, label, label)
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    fun launchApp(context: Context, packageName: String): Boolean {
        return try {
            val intent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }
}
