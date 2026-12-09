package com.example.security

import com.example.data.prefs.AppLanguage

/** Turns audit results into readable text in the user's language (chat, UI and voice). */
object SecurityReportFormatter {

    private data class L(val en: String, val bn: String, val hi: String) {
        fun get(lang: AppLanguage): String = when (lang) {
            AppLanguage.ENGLISH -> en
            AppLanguage.BENGALI -> bn
            AppLanguage.HINDI -> hi
        }
    }

    private fun fill(template: String, args: List<String>): String {
        var t = template
        args.forEachIndexed { i, a -> t = t.replace("{$i}", a) }
        return t.replace("{list}", args.drop(1).joinToString(", "))
            .replace("{all}", args.joinToString(", "))
    }

    // ------------------------------------------------------------------ findings

    private fun titleOf(id: String): L = when (id) {
        "screen_lock_ok" -> L("Screen lock is set", "স্ক্রিন লক সেট করা আছে", "स्क्रीन लॉक सेट है")
        "no_screen_lock" -> L("No screen lock (PIN/pattern/biometric)", "কোনো স্ক্রিন লক নেই (পিন/প্যাটার্ন/বায়োমেট্রিক)", "कोई स्क्रीन लॉक नहीं (पिन/पैटर्न/बायोमेट्रिक)")
        "os_ok" -> L("Android {0} is recent", "অ্যান্ড্রয়েড {0} তুলনামূলক নতুন", "एंड्रॉइड {0} अपेक्षाकृत नया है")
        "os_old" -> L("Android {0} is outdated", "অ্যান্ড্রয়েড {0} পুরোনো হয়ে গেছে", "एंड्रॉइड {0} पुराना हो गया है")
        "patch_ok" -> L("Security patch is current ({0})", "সিকিউরিটি প্যাচ হালনাগাদ ({0})", "सुरक्षा पैच अपडेटेड है ({0})")
        "patch_old" -> L("Security patch is {1} days old ({0})", "সিকিউরিটি প্যাচ {1} দিনের পুরোনো ({0})", "सुरक्षा पैच {1} दिन पुराना है ({0})")
        "encryption_ok" -> L("Storage is encrypted", "ডিভাইস স্টোরেজ এনক্রিপ্টেড", "स्टोरेज एन्क्रिप्टेड है")
        "no_encryption" -> L("Storage is not encrypted", "ডিভাইস স্টোরেজ এনক্রিপ্টেড নয়", "स्टोरेज एन्क्रिप्टेड नहीं है")
        "adb_on" -> L("USB debugging (ADB) is on", "ইউএসবি ডিবাগিং (ADB) চালু", "यूएसबी डिबगिंग (ADB) चालू है")
        "dev_options_on" -> L("Developer options are enabled", "ডেভেলপার অপশন চালু", "डेवलपर विकल्प चालू हैं")
        "adb_off" -> L("USB debugging is off", "ইউএসবি ডিবাগিং বন্ধ", "यूएसबी डिबगिंग बंद है")
        "root_found" -> L("Root (su) files detected", "রুট (su) ফাইল পাওয়া গেছে", "रूट (su) फ़ाइलें मिलीं")
        "test_keys" -> L("System is signed with test keys (custom ROM?)", "সিস্টেম টেস্ট-কী দিয়ে সাইন করা (কাস্টম রম?)", "सिस्टम टेस्ट-की से साइन है (कस्टम रोम?)")
        "root_none" -> L("No root indicators found", "রুটের কোনো চিহ্ন পাওয়া যায়নি", "रूट का कोई संकेत नहीं मिला")
        "long_timeout" -> L("Screen stays on for {0} minutes", "স্ক্রিন {0} মিনিট ধরে চালু থাকে", "स्क्रीन {0} मिनट तक चालू रहती है")
        "a11y_ok" -> L("No third-party accessibility services", "কোনো থার্ড-পার্টি অ্যাক্সেসিবিলিটি সার্ভিস নেই", "कोई थर्ड-पार्टी एक्सेसिबिलिटी सर्विस नहीं")
        "a11y_third_party" -> L("Accessibility access granted to: {all}", "অ্যাক্সেসিবিলিটি অ্যাক্সেস দেওয়া আছে: {all}", "एक्सेसिबिलिटी एक्सेस दिया गया: {all}")
        "device_admins" -> L("Device-admin apps: {all}", "ডিভাইস অ্যাডমিন অ্যাপ: {all}", "डिवाइस एडमिन ऐप: {all}")
        "notif_listeners" -> L("Apps that can read notifications: {all}", "নোটিফিকেশন পড়তে পারে এমন অ্যাপ: {all}", "नोटिफ़िकेशन पढ़ सकने वाले ऐप: {all}")
        "vpn_active" -> L("VPN is active", "ভিপিএন চালু আছে", "वीपीएन चालू है")
        "sideload_none" -> L("All apps come from a known app store", "সব অ্যাপ পরিচিত অ্যাপ স্টোর থেকে", "सभी ऐप जाने-पहचाने ऐप स्टोर से हैं")
        "sideloaded" -> L("{0} app(s) not from an app store: {list}", "{0}টি অ্যাপ অ্যাপ স্টোরের বাইরে থেকে ইনস্টল: {list}", "{0} ऐप ऐप स्टोर के बाहर से इंस्टॉल: {list}")
        "sideloaded_risky" -> L("Sideloaded apps with many sensitive permissions: {all}", "স্টোরের বাইরের অ্যাপ, অনেক সংবেদনশীল পারমিশনসহ: {all}", "स्टोर के बाहर के ऐप, कई संवेदनशील अनुमतियों के साथ: {all}")
        "risky_perms" -> L("Apps holding many sensitive permissions: {all}", "অনেক সংবেদনশীল পারমিশন পাওয়া অ্যাপ: {all}", "कई संवेदनशील अनुमतियों वाले ऐप: {all}")
        "overlay_apps" -> L("{0} app(s) can draw over other apps: {list}", "{0}টি অ্যাপ অন্য অ্যাপের ওপর ভেসে থাকতে পারে: {list}", "{0} ऐप दूसरे ऐप के ऊपर दिख सकते हैं: {list}")
        else -> L(id, id, id)
    }

    private fun fixOf(id: String): L? = when (id) {
        "no_screen_lock" -> L("Settings > Security > Screen lock: set a PIN of 6+ digits or a biometric.", "সেটিংস > সিকিউরিটি > স্ক্রিন লক: ৬ ডিজিটের বেশি পিন বা বায়োমেট্রিক সেট করুন।", "सेटिंग्स > सिक्योरिटी > स्क्रीन लॉक: 6+ अंकों का पिन या बायोमेट्रिक सेट करें।")
        "os_old" -> L("Check for a system update. If none is offered, this phone no longer gets fixes; avoid banking and sensitive logins on it.", "সিস্টেম আপডেট আছে কিনা দেখুন। না থাকলে এই ফোন আর সুরক্ষা আপডেট পায় না; ব্যাংকিং ও জরুরি লগইন এড়িয়ে চলুন।", "सिस्टम अपडेट देखें। न मिले तो फ़ोन को सुरक्षा अपडेट नहीं मिलते; बैंकिंग व संवेदनशील लॉगिन से बचें।")
        "patch_old" -> L("Settings > System > Software update: install the latest security update.", "সেটিংস > সিস্টেম > সফটওয়্যার আপডেট: সর্বশেষ সিকিউরিটি আপডেট ইনস্টল করুন।", "सेटिंग्स > सिस्टम > सॉफ़्टवेयर अपडेट: नवीनतम सुरक्षा अपडेट इंस्टॉल करें।")
        "no_encryption" -> L("Enable encryption in Settings > Security. Back up first.", "সেটিংস > সিকিউরিটি থেকে এনক্রিপশন চালু করুন। আগে ব্যাকআপ নিন।", "सेटिंग्स > सिक्योरिटी में एन्क्रिप्शन चालू करें। पहले बैकअप लें।")
        "adb_on" -> L("Turn off USB debugging in Developer options unless you are developing.", "ডেভেলপ না করলে ডেভেলপার অপশন থেকে ইউএসবি ডিবাগিং বন্ধ করুন।", "डेवलप नहीं कर रहे तो डेवलपर विकल्प में यूएसबी डिबगिंग बंद करें।")
        "dev_options_on" -> L("Turn off Developer options if you do not need them.", "দরকার না হলে ডেভেলপার অপশন বন্ধ করুন।", "ज़रूरत न हो तो डेवलपर विकल्प बंद करें।")
        "root_found" -> L("A rooted phone weakens every app's protection. Only continue if you rooted it on purpose; keep banking apps off it.", "রুট করা ফোনে সব অ্যাপের সুরক্ষা দুর্বল হয়। ইচ্ছা করে রুট না করলে সার্ভিসে নিয়ে যাচাই করুন; ব্যাংকিং অ্যাপ রাখবেন না।", "रूट फ़ोन में हर ऐप की सुरक्षा कमज़ोर होती है। जानबूझकर रूट नहीं किया तो जाँच करवाएँ; बैंकिंग ऐप न रखें।")
        "test_keys" -> L("Make sure the ROM comes from a source you trust.", "রমটি বিশ্বস্ত উৎস থেকে এসেছে কিনা নিশ্চিত করুন।", "सुनिश्चित करें कि रोम भरोसेमंद स्रोत से है।")
        "long_timeout" -> L("Set the screen timeout to 2 minutes or less.", "স্ক্রিন টাইমআউট ২ মিনিট বা কম রাখুন।", "स्क्रीन टाइमआउट 2 मिनट या कम रखें।")
        "a11y_third_party" -> L("Settings > Accessibility: turn off anything you do not recognise. These services can read the screen and tap for you.", "সেটিংস > অ্যাক্সেসিবিলিটি: চেনেন না এমন সার্ভিস বন্ধ করুন। এগুলো স্ক্রিন পড়তে ও আপনার হয়ে ট্যাপ করতে পারে।", "सेटिंग्स > एक्सेसिबिलिटी: जो न पहचानें उसे बंद करें। ये स्क्रीन पढ़ सकते हैं और टैप कर सकते हैं।")
        "device_admins" -> L("Settings > Security > Device admin apps: remove any you do not recognise.", "সেটিংস > সিকিউরিটি > ডিভাইস অ্যাডমিন অ্যাপ: অচেনা কিছু থাকলে সরিয়ে দিন।", "सेटिंग्स > सिक्योरिटी > डिवाइस एडमिन ऐप: अनजान ऐप हटाएँ।")
        "notif_listeners" -> L("Settings > Notifications > Device & app notifications: revoke access for apps that do not need it (OTP codes appear in notifications).", "সেটিংস > নোটিফিকেশন: যে অ্যাপের দরকার নেই তার অ্যাক্সেস বন্ধ করুন (ওটিপি কোড নোটিফিকেশনে আসে)।", "सेटिंग्स > नोटिफ़िकेशन: जिन ऐप को ज़रूरत नहीं उनका एक्सेस हटाएँ (ओटीपी नोटिफ़िकेशन में आते हैं)।")
        "sideloaded" -> L("Uninstall apps you do not recognise; reinstall needed ones from Play Store.", "অচেনা অ্যাপ আনইনস্টল করুন; দরকারি অ্যাপ প্লে স্টোর থেকে আবার নিন।", "अनजान ऐप हटाएँ; ज़रूरी ऐप प्ले स्टोर से दोबारा लें।")
        "sideloaded_risky" -> L("Review these first: uninstall them, or revoke SMS/microphone/contacts permissions in Settings > Apps.", "আগে এগুলো দেখুন: আনইনস্টল করুন, অথবা সেটিংস > অ্যাপস থেকে SMS/মাইক/কন্টাক্ট পারমিশন বন্ধ করুন।", "पहले इन्हें देखें: हटाएँ, या सेटिंग्स > ऐप्स में SMS/माइक/कॉन्टैक्ट अनुमति बंद करें।")
        "risky_perms" -> L("This is not proof of harm. Check Settings > Privacy > Permission manager and remove what the app does not need.", "এটা ক্ষতির প্রমাণ নয়। সেটিংস > প্রাইভেসি > পারমিশন ম্যানেজারে গিয়ে অপ্রয়োজনীয় পারমিশন বন্ধ করুন।", "यह नुकसान का प्रमाण नहीं है। सेटिंग्स > प्राइवेसी > परमिशन मैनेजर में अनावश्यक अनुमति हटाएँ।")
        "overlay_apps" -> L("Settings > Apps > Special access > Display over other apps: allow only apps that truly need it.", "সেটিংস > অ্যাপস > স্পেশাল অ্যাক্সেস > অন্য অ্যাপের ওপর দেখানো: শুধু দরকারি অ্যাপকে অনুমতি দিন।", "सेटिंग्स > ऐप्स > स्पेशल एक्सेस > दूसरे ऐप के ऊपर दिखाएँ: केवल ज़रूरी ऐप को अनुमति दें।")
        else -> null
    }

    fun title(f: SecurityFinding, lang: AppLanguage): String = fill(titleOf(f.id).get(lang), f.args)

    fun fix(f: SecurityFinding, lang: AppLanguage): String = fixOf(f.id)?.get(lang).orEmpty()

    fun severityLabel(s: Severity, lang: AppLanguage): String = when (s) {
        Severity.INFO -> L("OK", "ঠিক আছে", "ठीक").get(lang)
        Severity.LOW -> L("Low", "কম", "कम").get(lang)
        Severity.MEDIUM -> L("Medium", "মাঝারি", "मध्यम").get(lang)
        Severity.HIGH -> L("High", "বেশি", "उच्च").get(lang)
        Severity.CRITICAL -> L("Critical", "গুরুতর", "गंभीर").get(lang)
    }

    // ------------------------------------------------------------------ report text

    /** Multi-line text for the chat window. */
    fun chatText(report: SecurityReport, lang: AppLanguage): String = buildString {
        append(headline(report, lang))
        val issues = report.issues
        if (issues.isEmpty()) {
            append("\n").append(L("No problems found.", "কোনো সমস্যা পাওয়া যায়নি।", "कोई समस्या नहीं मिली।").get(lang))
        } else {
            issues.take(6).forEachIndexed { i, f ->
                append("\n").append(i + 1).append(". [").append(severityLabel(f.severity, lang)).append("] ")
                append(title(f, lang))
                val fx = fix(f, lang)
                if (fx.isNotEmpty()) append("\n   → ").append(fx)
            }
            if (issues.size > 6) {
                append("\n").append(
                    L("…and ${issues.size - 6} more. Open the Security tab for all.",
                        "…আরও ${issues.size - 6}টি। সবকিছু দেখতে সিকিউরিটি ট্যাব খুলুন।",
                        "…और ${issues.size - 6}। सब देखने के लिए सिक्योरिटी टैब खोलें।").get(lang)
                )
            }
        }
        append("\n").append(scopeNote(report, lang))
    }

    /** Short text meant to be read aloud (no lists, no arrows). */
    fun speakable(report: SecurityReport, lang: AppLanguage): String = buildString {
        append(headline(report, lang))
        val issues = report.issues
        if (issues.isEmpty()) {
            append(" ").append(L("I found no problems.", "কোনো সমস্যা পাইনি।", "कोई समस्या नहीं मिली।").get(lang))
        } else {
            append(" ").append(L("Biggest issues:", "প্রধান সমস্যাগুলো:", "मुख्य समस्याएँ:").get(lang)).append(" ")
            append(issues.take(3).joinToString(". ") { title(it, lang) }).append(".")
            append(" ").append(L("Details are in the Security tab.", "বিস্তারিত সিকিউরিটি ট্যাবে আছে।", "विवरण सिक्योरिटी टैब में है।").get(lang))
        }
    }

    private fun headline(report: SecurityReport, lang: AppLanguage): String = when (lang) {
        AppLanguage.ENGLISH -> "Device security score: ${report.score} out of 100, grade ${report.grade}. ${report.issues.size} issue(s), ${report.passed.size} check(s) passed."
        AppLanguage.BENGALI -> "ডিভাইস সিকিউরিটি স্কোর: ১০০-র মধ্যে ${report.score}, গ্রেড ${report.grade}। ${report.issues.size}টি সমস্যা, ${report.passed.size}টি চেক ঠিক আছে।"
        AppLanguage.HINDI -> "डिवाइस सिक्योरिटी स्कोर: 100 में ${report.score}, ग्रेड ${report.grade}। ${report.issues.size} समस्या, ${report.passed.size} जाँच ठीक।"
    }

    private fun scopeNote(report: SecurityReport, lang: AppLanguage): String = when (lang) {
        AppLanguage.ENGLISH -> "Scope: ${report.scannedApps} user apps visible to Jarvis. This is a settings and permissions audit, not a virus scanner."
        AppLanguage.BENGALI -> "পরিসর: জার্ভিস ${report.scannedApps}টি ইউজার অ্যাপ দেখতে পেয়েছে। এটি সেটিংস ও পারমিশন অডিট, ভাইরাস স্ক্যানার নয়।"
        AppLanguage.HINDI -> "दायरा: जार्विस को ${report.scannedApps} यूज़र ऐप दिखे। यह सेटिंग्स व अनुमतियों की जाँच है, वायरस स्कैनर नहीं।"
    }

    /**
     * Compact English text for the AI agent. App names are included only if the user allowed
     * sharing device details with the AI.
     */
    fun compactForAi(report: SecurityReport, includeAppNames: Boolean): String = buildString {
        append("score=").append(report.score).append("/100 grade=").append(report.grade)
        append("; scanned_user_apps=").append(report.scannedApps)
        append("; issues=")
        if (report.issues.isEmpty()) append("none")
        report.issues.take(8).forEach { f ->
            append("\n- [").append(f.severity.name).append("] ")
            append(
                if (includeAppNames) title(f, AppLanguage.ENGLISH)
                else titleOf(f.id).en.replace(Regex("""\{[^}]*\}"""), "…")
            )
        }
    }

    // ------------------------------------------------------------------ URL + password

    fun urlReason(id: String, lang: AppLanguage): String = when (id) {
        "bad_scheme" -> L("Not a normal web address (blocked)", "সাধারণ ওয়েব ঠিকানা নয় (ব্লক করা হয়েছে)", "सामान्य वेब पता नहीं (ब्लॉक)")
        "userinfo" -> L("Contains '@' before the real host, a classic trick to hide the true site", "আসল সাইটের আগে '@' আছে, আসল সাইট লুকানোর পুরোনো কৌশল", "असली होस्ट से पहले '@' है, असली साइट छिपाने की चाल")
        "no_https" -> L("Not encrypted (http, not https)", "এনক্রিপ্টেড নয় (https নয়, http)", "एन्क्रिप्टेड नहीं (https नहीं, http)")
        "ip_host" -> L("Uses a raw IP address instead of a site name", "সাইটের নামের বদলে সরাসরি আইপি ঠিকানা", "साइट के नाम की जगह सीधा आईपी पता")
        "punycode" -> L("Contains look-alike international characters", "দেখতে একই রকম আন্তর্জাতিক অক্ষর আছে", "मिलते-जुलते अंतर्राष्ट्रीय अक्षर हैं")
        "shortener" -> L("Shortened link hides the real destination", "ছোট করা লিংক আসল গন্তব্য লুকায়", "छोटा लिंक असली गंतव्य छिपाता है")
        "deep_subdomain" -> L("Unusually many subdomains", "অস্বাভাবিক সংখ্যক সাবডোমেইন", "असामान्य रूप से कई सबडोमेन")
        "risky_tld" -> L("Domain ending often abused for scams", "এই ডোমেইন শেষাংশ প্রায়ই প্রতারণায় ব্যবহৃত হয়", "यह डोमेन अंत अक्सर ठगी में इस्तेमाल होता है")
        "many_hyphens" -> L("Many hyphens in the name", "নামে অনেক হাইফেন", "नाम में कई हाइफ़न")
        "long_url" -> L("Very long address", "অনেক লম্বা ঠিকানা", "बहुत लंबा पता")
        "brand_lookalike" -> L("Uses a well-known brand name but is not that brand's real domain", "পরিচিত ব্র্যান্ডের নাম আছে, কিন্তু এটি সেই ব্র্যান্ডের আসল ডোমেইন নয়", "जाना-माना ब्रांड नाम है, पर यह उसका असली डोमेन नहीं")
        "phishing_words" -> L("Contains several login/verify-style words", "লগইন/ভেরিফাই ধরনের কয়েকটি শব্দ আছে", "लॉगिन/वेरिफ़ाई जैसे कई शब्द हैं")
        else -> L(id, id, id)
    }.get(lang)

    fun urlVerdict(risk: UrlRisk, lang: AppLanguage): String = buildString {
        val head = when {
            risk.blocked -> L("Blocked: this is not a safe web address.", "ব্লক: এটি নিরাপদ ওয়েব ঠিকানা নয়।", "ब्लॉक: यह सुरक्षित वेब पता नहीं है।")
            risk.level == Severity.HIGH -> L("High risk. Do not enter any password or code.", "ঝুঁকি বেশি। কোনো পাসওয়ার্ড বা কোড দেবেন না।", "जोखिम ज़्यादा। कोई पासवर्ड या कोड न डालें।")
            risk.level == Severity.MEDIUM -> L("Be careful with this link.", "এই লিংকে সতর্ক থাকুন।", "इस लिंक से सावधान रहें।")
            risk.level == Severity.LOW -> L("Minor warning signs.", "ছোটখাটো সতর্কসংকেত আছে।", "छोटे चेतावनी संकेत हैं।")
            else -> L("No warning signs found. That does not guarantee the site is safe.", "কোনো সতর্কসংকেত পাওয়া যায়নি। তবে সাইট নিরাপদ, এর নিশ্চয়তা নয়।", "कोई चेतावनी संकेत नहीं मिला। इसका मतलब सुरक्षित होने की गारंटी नहीं।")
        }.get(lang)
        append(head)
        risk.reasons.forEach { append("\n• ").append(urlReason(it, lang)) }
    }

    fun passwordIssue(id: String, lang: AppLanguage): String = when (id) {
        "empty" -> L("Type a password to check", "চেক করতে একটি পাসওয়ার্ড লিখুন", "जाँचने के लिए पासवर्ड लिखें")
        "short" -> L("Too short: use at least 12 characters", "খুব ছোট: অন্তত ১২ অক্ষর দিন", "बहुत छोटा: कम से कम 12 अक्षर रखें")
        "medium_length" -> L("Longer is better: aim for 12+ characters", "আরও লম্বা ভালো: ১২+ অক্ষর রাখুন", "और लंबा बेहतर: 12+ अक्षर रखें")
        "few_classes" -> L("Mix upper/lower case, numbers and symbols", "বড়/ছোট হাতের অক্ষর, সংখ্যা ও চিহ্ন মেশান", "बड़े/छोटे अक्षर, अंक और चिह्न मिलाएँ")
        "common" -> L("Contains a very common password or word", "খুব প্রচলিত পাসওয়ার্ড বা শব্দ আছে", "बहुत आम पासवर्ड या शब्द है")
        "repeats" -> L("Repeated characters", "একই অক্ষর বারবার", "वही अक्षर बार-बार")
        "sequence" -> L("Contains a sequence like abcd or 1234", "abcd বা 1234 ধরনের ক্রম আছে", "abcd या 1234 जैसा क्रम है")
        "low_variety" -> L("Too few different characters", "ভিন্ন অক্ষর খুব কম", "अलग अक्षर बहुत कम")
        else -> L(id, id, id)
    }.get(lang)

    fun passwordLabel(score: Int, lang: AppLanguage): String = when (score.coerceIn(0, 4)) {
        0 -> L("Very weak", "খুব দুর্বল", "बहुत कमज़ोर")
        1 -> L("Weak", "দুর্বল", "कमज़ोर")
        2 -> L("Fair", "মোটামুটি", "ठीक-ठाक")
        3 -> L("Good", "ভালো", "अच्छा")
        else -> L("Strong", "শক্তিশালী", "मज़बूत")
    }.get(lang)
}
