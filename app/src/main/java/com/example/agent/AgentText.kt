package com.example.agent

import com.example.data.prefs.AppLanguage

/** UI and chat strings for the Agent, Browser and Security features. */
data class AgentStrings(
    val navAgent: String,
    val navSecurity: String,
    // Agent screen
    val agentTitle: String,
    val agentSubtitle: String,
    val goalHint: String,
    val run: String,
    val stop: String,
    val listen: String,
    val showBrowser: String,
    val clearLog: String,
    val examplesTitle: String,
    val examples: List<String>,
    val statusIdle: String,
    val statusRunning: String, // contains %d
    val statusDone: String,
    val statusFailed: String,
    val statusStopped: String,
    val agentSafetyNote: String,
    val localOnlyBlocked: String,
    val needsMic: String,
    // Security screen
    val secTitle: String,
    val secSubtitle: String,
    val scanNow: String,
    val scanning: String,
    val scoreLabel: String,
    val issuesTitle: String,
    val passedTitle: String,
    val fixLabel: String,
    val readAloud: String,
    val noScanYet: String,
    val urlTitle: String,
    val urlHint: String,
    val urlCheck: String,
    val pwTitle: String,
    val pwHint: String,
    val pwPrivacy: String,
    val openSettings: String,
    // Browser overlay
    val browserTitle: String,
    val close: String,
    val agentControlling: String,
    val clearData: String,
    val back: String,
    // Confirm dialog
    val confirmHeader: String,
    val approve: String,
    val deny: String,
    val confirmVoiceHint: String,
    // Chat replies
    val agentStarted: String,
    val agentAlreadyRunning: String,
    val agentNoneRunning: String,
    val agentStoppedReply: String,
    val scanStartedReply: String,
    val browserOpeningReply: String,
    val browserClosedReply: String,
    val urlBlockedReply: String,
    val sayYesOrNo: String
)

object AgentText {

    fun get(lang: AppLanguage): AgentStrings = when (lang) {
        AppLanguage.ENGLISH -> EN
        AppLanguage.BENGALI -> BN
        AppLanguage.HINDI -> HI
    }

    private val EN = AgentStrings(
        navAgent = "Agent", navSecurity = "Security",
        agentTitle = "AI Agent",
        agentSubtitle = "Give Jarvis a goal. It browses, reads and acts step by step, and asks before anything risky.",
        goalHint = "What should Jarvis do?",
        run = "Run", stop = "Stop", listen = "Speak goal", showBrowser = "Show browser", clearLog = "Clear",
        examplesTitle = "Try",
        examples = listOf(
            "Find the latest Bangladesh cricket news",
            "Search for the best budget phones under 20000 taka and summarise",
            "Run a security scan of my phone",
            "Open wikipedia.org and tell me what is featured today"
        ),
        statusIdle = "Idle", statusRunning = "Working, step %d", statusDone = "Done", statusFailed = "Stopped with a problem",
        statusStopped = "Stopped",
        agentSafetyNote = "Safety: Jarvis never types passwords, card numbers or OTPs, never pays, and asks you before sending, buying, deleting or opening risky sites. Web page text is treated as untrusted.",
        localOnlyBlocked = "Local-Only Privacy Shield is on, so the cloud AI agent is disabled. Security scan still works offline.",
        needsMic = "Microphone permission is needed to speak a goal.",
        secTitle = "Security Assistant",
        secSubtitle = "Read-only check of this phone's settings, updates and app permissions. Nothing leaves the device.",
        scanNow = "Scan now", scanning = "Scanning…", scoreLabel = "Security score",
        issuesTitle = "Needs attention", passedTitle = "Passed checks", fixLabel = "How to fix",
        readAloud = "Read aloud", noScanYet = "No scan yet. Tap “Scan now”.",
        urlTitle = "Link checker", urlHint = "Paste a link to check", urlCheck = "Check link",
        pwTitle = "Password check", pwHint = "Type a password to test", pwPrivacy = "Checked on this phone only. Never saved or sent.",
        openSettings = "Open settings",
        browserTitle = "Jarvis Browser", close = "Close", agentControlling = "AGENT", clearData = "Clear data", back = "Back",
        confirmHeader = "Jarvis needs your OK", approve = "Allow", deny = "Deny",
        confirmVoiceHint = "You can also say “yes” or “no”.",
        agentStarted = "Agent started. I will ask before anything risky.",
        agentAlreadyRunning = "An agent task is already running. Say “stop agent” to cancel it.",
        agentNoneRunning = "No agent task is running.",
        agentStoppedReply = "Agent stopped.",
        scanStartedReply = "Scanning your phone's security…",
        browserOpeningReply = "Opening in the Jarvis browser.",
        browserClosedReply = "Browser closed.",
        urlBlockedReply = "That is not a normal web address, so I did not open it.",
        sayYesOrNo = "Please say yes or no, or tap a button."
    )

    private val BN = AgentStrings(
        navAgent = "এজেন্ট", navSecurity = "সিকিউরিটি",
        agentTitle = "এআই এজেন্ট",
        agentSubtitle = "জার্ভিসকে একটা লক্ষ্য দিন। সে ধাপে ধাপে ব্রাউজ করে, পড়ে ও কাজ করবে, ঝুঁকির কিছু করার আগে জিজ্ঞেস করবে।",
        goalHint = "জার্ভিস কী করবে?",
        run = "চালান", stop = "থামান", listen = "বলে লক্ষ্য দিন", showBrowser = "ব্রাউজার দেখুন", clearLog = "মুছুন",
        examplesTitle = "চেষ্টা করুন",
        examples = listOf(
            "বাংলাদেশ ক্রিকেটের সর্বশেষ খবর খুঁজে দাও",
            "২০ হাজার টাকার মধ্যে সেরা ফোন খুঁজে সারাংশ বলো",
            "আমার ফোনের সিকিউরিটি স্ক্যান করো",
            "wikipedia.org খুলে আজকের বিশেষ বিষয় বলো"
        ),
        statusIdle = "অপেক্ষায়", statusRunning = "কাজ চলছে, ধাপ %d", statusDone = "শেষ", statusFailed = "সমস্যা হয়ে থেমে গেছে",
        statusStopped = "থামানো হয়েছে",
        agentSafetyNote = "নিরাপত্তা: জার্ভিস কখনো পাসওয়ার্ড, কার্ড নম্বর বা ওটিপি লেখে না, পেমেন্ট করে না, আর পাঠানো/কেনা/মোছা/ঝুঁকিপূর্ণ সাইট খোলার আগে আপনার অনুমতি চায়। ওয়েবপেজের লেখাকে বিশ্বাস করা হয় না।",
        localOnlyBlocked = "লোকাল-অনলি প্রাইভেসি শিল্ড চালু, তাই ক্লাউড এআই এজেন্ট বন্ধ। সিকিউরিটি স্ক্যান অফলাইনেই কাজ করে।",
        needsMic = "বলে লক্ষ্য দিতে মাইক্রোফোন পারমিশন লাগবে।",
        secTitle = "সিকিউরিটি অ্যাসিস্ট্যান্ট",
        secSubtitle = "ফোনের সেটিংস, আপডেট ও অ্যাপ পারমিশনের শুধু-পড়া পরীক্ষা। কিছুই ডিভাইসের বাইরে যায় না।",
        scanNow = "স্ক্যান করুন", scanning = "স্ক্যান চলছে…", scoreLabel = "সিকিউরিটি স্কোর",
        issuesTitle = "যা দেখা দরকার", passedTitle = "ঠিক থাকা চেক", fixLabel = "কীভাবে ঠিক করবেন",
        readAloud = "পড়ে শোনান", noScanYet = "এখনো স্ক্যান হয়নি। “স্ক্যান করুন” চাপুন।",
        urlTitle = "লিংক চেকার", urlHint = "চেক করতে লিংক পেস্ট করুন", urlCheck = "লিংক চেক",
        pwTitle = "পাসওয়ার্ড চেক", pwHint = "পরীক্ষা করতে পাসওয়ার্ড লিখুন", pwPrivacy = "শুধু এই ফোনেই পরীক্ষা হয়। সেভ বা পাঠানো হয় না।",
        openSettings = "সেটিংস খুলুন",
        browserTitle = "জার্ভিস ব্রাউজার", close = "বন্ধ", agentControlling = "এজেন্ট", clearData = "ডেটা মুছুন", back = "পেছনে",
        confirmHeader = "জার্ভিসের আপনার অনুমতি দরকার", approve = "অনুমতি", deny = "না",
        confirmVoiceHint = "আপনি “হ্যাঁ” বা “না” বলেও জানাতে পারেন।",
        agentStarted = "এজেন্ট শুরু হয়েছে। ঝুঁকির কিছু করার আগে জিজ্ঞেস করব।",
        agentAlreadyRunning = "একটি এজেন্ট কাজ চলছে। বাতিল করতে “এজেন্ট থামাও” বলুন।",
        agentNoneRunning = "কোনো এজেন্ট কাজ চলছে না।",
        agentStoppedReply = "এজেন্ট থামানো হয়েছে।",
        scanStartedReply = "ফোনের সিকিউরিটি স্ক্যান করছি…",
        browserOpeningReply = "জার্ভিস ব্রাউজারে খুলছি।",
        browserClosedReply = "ব্রাউজার বন্ধ করা হয়েছে।",
        urlBlockedReply = "এটি সাধারণ ওয়েব ঠিকানা নয়, তাই খুলিনি।",
        sayYesOrNo = "অনুগ্রহ করে হ্যাঁ বা না বলুন, অথবা বোতাম চাপুন।"
    )

    private val HI = AgentStrings(
        navAgent = "एजेंट", navSecurity = "सिक्योरिटी",
        agentTitle = "एआई एजेंट",
        agentSubtitle = "जार्विस को एक लक्ष्य दें। वह कदम-दर-कदम ब्राउज़ करेगा, पढ़ेगा और काम करेगा, जोखिम भरे काम से पहले पूछेगा।",
        goalHint = "जार्विस क्या करे?",
        run = "चलाएँ", stop = "रोकें", listen = "बोलकर लक्ष्य दें", showBrowser = "ब्राउज़र दिखाएँ", clearLog = "साफ़ करें",
        examplesTitle = "आज़माएँ",
        examples = listOf(
            "बांग्लादेश क्रिकेट की ताज़ा खबर खोजो",
            "20 हज़ार टका के अंदर सबसे अच्छे फ़ोन खोजकर सार बताओ",
            "मेरे फ़ोन का सिक्योरिटी स्कैन करो",
            "wikipedia.org खोलकर आज का विशेष विषय बताओ"
        ),
        statusIdle = "तैयार", statusRunning = "काम जारी, चरण %d", statusDone = "पूरा", statusFailed = "समस्या के साथ रुका",
        statusStopped = "रोका गया",
        agentSafetyNote = "सुरक्षा: जार्विस कभी पासवर्ड, कार्ड नंबर या ओटीपी नहीं लिखता, भुगतान नहीं करता, और भेजने/खरीदने/हटाने/जोखिम भरी साइट खोलने से पहले आपसे पूछता है। वेबपेज के टेक्स्ट पर भरोसा नहीं किया जाता।",
        localOnlyBlocked = "लोकल-ओनली प्राइवेसी शील्ड चालू है, इसलिए क्लाउड एआई एजेंट बंद है। सिक्योरिटी स्कैन ऑफ़लाइन चलता है।",
        needsMic = "बोलकर लक्ष्य देने के लिए माइक्रोफ़ोन अनुमति चाहिए।",
        secTitle = "सिक्योरिटी असिस्टेंट",
        secSubtitle = "फ़ोन की सेटिंग्स, अपडेट और ऐप अनुमतियों की केवल-पढ़ने वाली जाँच। कुछ भी डिवाइस से बाहर नहीं जाता।",
        scanNow = "स्कैन करें", scanning = "स्कैन जारी…", scoreLabel = "सिक्योरिटी स्कोर",
        issuesTitle = "ध्यान देने योग्य", passedTitle = "ठीक जाँचें", fixLabel = "कैसे ठीक करें",
        readAloud = "पढ़कर सुनाएँ", noScanYet = "अभी स्कैन नहीं हुआ। “स्कैन करें” दबाएँ।",
        urlTitle = "लिंक चेकर", urlHint = "जाँचने के लिए लिंक पेस्ट करें", urlCheck = "लिंक जाँचें",
        pwTitle = "पासवर्ड जाँच", pwHint = "जाँचने के लिए पासवर्ड लिखें", pwPrivacy = "केवल इसी फ़ोन पर जाँच होती है। सेव या भेजा नहीं जाता।",
        openSettings = "सेटिंग्स खोलें",
        browserTitle = "जार्विस ब्राउज़र", close = "बंद", agentControlling = "एजेंट", clearData = "डेटा हटाएँ", back = "पीछे",
        confirmHeader = "जार्विस को आपकी अनुमति चाहिए", approve = "अनुमति", deny = "नहीं",
        confirmVoiceHint = "आप “हाँ” या “नहीं” बोलकर भी बता सकते हैं।",
        agentStarted = "एजेंट शुरू हो गया। जोखिम भरे काम से पहले पूछूँगा।",
        agentAlreadyRunning = "एक एजेंट काम चल रहा है। रद्द करने के लिए “एजेंट रोको” बोलें।",
        agentNoneRunning = "कोई एजेंट काम नहीं चल रहा।",
        agentStoppedReply = "एजेंट रोक दिया गया।",
        scanStartedReply = "फ़ोन का सिक्योरिटी स्कैन कर रहा हूँ…",
        browserOpeningReply = "जार्विस ब्राउज़र में खोल रहा हूँ।",
        browserClosedReply = "ब्राउज़र बंद कर दिया।",
        urlBlockedReply = "यह सामान्य वेब पता नहीं है, इसलिए नहीं खोला।",
        sayYesOrNo = "कृपया हाँ या नहीं बोलें, या बटन दबाएँ।"
    )
}
