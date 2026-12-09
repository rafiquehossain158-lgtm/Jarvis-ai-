package com.example.skills

/** What a skill does when opened / run. PROMPT skills run through the Jarvis AI chat path. */
enum class SkillKind { PROMPT, IMAGE, VIDEO, VOICE, FILES, CODING }

/**
 * Modular skill definition. Adding a future skill = adding one entry here;
 * the Skills Center and detail screen pick it up automatically.
 */
data class SkillDefinition(
    val id: String,
    val titleEn: String,
    val titleBn: String,
    val subtitleEn: String,
    val subtitleBn: String,
    val hintEn: String,
    val hintBn: String,
    val kind: SkillKind,
    val promptTemplate: String? = null
)

val JarvisSkills: List<SkillDefinition> = listOf(
    SkillDefinition(
        "web_research", "Web Research", "ওয়েব রিসার্চ",
        "Research a topic and summarize clearly", "বিষয় গবেষণা করে সারাংশ দিন",
        "e.g. Benefits of solar energy in Bangladesh", "যেমন: বাংলাদেশে সৌরশক্তির সুবিধা",
        SkillKind.PROMPT,
        "Research this topic from reliable knowledge and give a clear, accurate summary with key points. If live web facts are needed, say so honestly instead of inventing: %s"
    ),
    SkillDefinition(
        "ai_writer", "AI Writer", "AI লেখক",
        "Write essays, posts and letters", "প্রবন্ধ, পোস্ট ও চিঠি লিখুন",
        "What should I write?", "কী লিখতে চান?",
        SkillKind.PROMPT,
        "Write a polished piece on this topic in a natural human style: %s"
    ),
    SkillDefinition(
        "story_writer", "Story Writer", "গল্প লেখক",
        "Short stories in EN/BN/HI", "ছোট গল্প লিখুন",
        "A story about a robot learning to laugh", "একটি রোবটের হাসি শেখার গল্প",
        SkillKind.PROMPT,
        "Write an engaging short story about: %s"
    ),
    SkillDefinition(
        "email_writer", "Email Writer", "ইমেইল লেখক",
        "Professional email drafts", "প্রফেশনাল ইমেইল খসড়া",
        "Leave request to manager for 3 days", "ম্যানেজারের কাছে ৩ দিনের ছুটির ইমেইল",
        SkillKind.PROMPT,
        "Write a professional email draft for this purpose (subject + body): %s"
    ),
    SkillDefinition(
        "translator", "Translator", "অনুবাদক",
        "Translate between EN / BN / HI", "EN / BN / HI অনুবাদ",
        "Text to translate", "অনুবাদের লেখা দিন",
        SkillKind.PROMPT,
        "Translate the following text naturally into the other language (detect the source language; if it is English translate to Bengali, if Bengali/Hindi translate to English). Text: %s"
    ),
    SkillDefinition(
        "pdf_reader", "PDF Reader", "PDF রিডার",
        "Open and read saved PDF/documents", "সংরক্ষিত PDF/ডকুমেন্ট পড়ুন",
        "", "",
        SkillKind.FILES
    ),
    SkillDefinition(
        "doc_summarizer", "Document Summarizer", "ডকুমেন্ট সারাংশ",
        "Summarize a saved document with AI", "সংরক্ষিত ডকুমেন্টের সারাংশ",
        "Pick a text file in File Manager, then Summarize", "ফাইল ম্যানেজারে টেক্সট ফাইল সিলেক্ট করে Summarize চাপুন",
        SkillKind.FILES
    ),
    SkillDefinition(
        "study", "Study Assistant", "পড়াশোনা সহায়ক",
        "Explain lessons simply, quiz you", "সহজ করে পড়ান, কুইজ ধরুন",
        "Explain photosynthesis simply", "সালোকসংশ্লেষণ সহজ করে বোঝাও",
        SkillKind.PROMPT,
        "Act as a friendly study assistant. Teach this simply with an example, then ask me one quiz question: %s"
    ),
    SkillDefinition(
        "math", "Math Solver", "গণিত সমাধান",
        "Step-by-step math solutions", "ধাপে ধাপে গণিত সমাধান",
        "Solve: 12 × 15 + 48 ÷ 6", "সমাধান করো: 12 × 15 + 48 ÷ 6",
        SkillKind.PROMPT,
        "Solve this math problem step by step and double-check the answer: %s"
    ),
    SkillDefinition(
        "coding", "Coding Assistant", "কোডিং সহায়ক",
        "Generate and explain code", "কোড তৈরি ও ব্যাখ্যা",
        "Kotlin function to reverse a string", "Kotlin-এ স্ট্রিং উল্টানোর ফাংশন",
        SkillKind.CODING
    ),
    SkillDefinition(
        "app_dev", "App Development Assistant", "অ্যাপ ডেভেলপমেন্ট সহায়ক",
        "Plan and build Android app features", "Android অ্যাপ ফিচার পরিকল্পনা ও কোড",
        "Feature idea to build", "যে ফিচার বানাতে চান",
        SkillKind.CODING
    ),
    SkillDefinition(
        "image_gen", "Image Generation", "ছবি তৈরি",
        "Text-to-image with real providers", "আসল Provider দিয়ে ছবি তৈরি",
        "", "",
        SkillKind.IMAGE
    ),
    SkillDefinition(
        "video_gen", "Video Generation", "ভিডিও তৈরি",
        "Text-to-video (API key required)", "ভিডিও তৈরি (API Key প্রয়োজন)",
        "", "",
        SkillKind.VIDEO
    ),
    SkillDefinition(
        "voice", "Voice Assistant", "ভয়েস সহায়ক",
        "Talk to Jarvis hands-free", "হাতে না ছুঁয়ে জার্ভিসের সঙ্গে কথা",
        "", "",
        SkillKind.VOICE
    ),
    SkillDefinition(
        "file_analysis", "File Analysis", "ফাইল বিশ্লেষণ",
        "Analyze saved text files with AI", "সংরক্ষিত টেক্সট ফাইল AI দিয়ে বিশ্লেষণ",
        "", "",
        SkillKind.FILES
    )
)

fun skillById(id: String): SkillDefinition? = JarvisSkills.firstOrNull { it.id == id }
