package com.example.core

data class UiStrings(
    val appTitle: String,
    val navDashboard: String,
    val navCreate: String,
    val navScriptVoice: String,
    val navEditor: String,
    val navLibrary: String,
    val navSettings: String,
    val totalProjects: String,
    val completedVideos: String,
    val processingJobs: String,
    val storageUsed: String,
    val recentProjects: String,
    val quickActions: String,
    val generateVideo: String,
    val imageToVideo: String,
    val aiVoice: String,
    val aiScript: String,
    val serviceStatusTitle: String,
    val signOut: String
)

object StudioStrings {
    val supportedLanguages = listOf(
        "en" to "English",
        "ur" to "اردو (Urdu)",
        "ar" to "العربية (Arabic)",
        "hi" to "हिन्दी (Hindi)",
        "es" to "Español"
    )

    fun forLanguage(code: String): UiStrings = when (code) {
        "ur" -> UiStrings(
            appTitle = "عروج ویڈیو میکر",
            navDashboard = "ڈیش بورڈ",
            navCreate = "تخلیق",
            navScriptVoice = "اسکرپٹ و آواز",
            navEditor = "ایڈیٹر",
            navLibrary = "لائبریری",
            navSettings = "ترتیبات",
            totalProjects = "کل پروجیکٹس",
            completedVideos = "مکمل ویڈیوز",
            processingJobs = "جاری کام",
            storageUsed = "اسٹوریج",
            recentProjects = "حالیہ پروجیکٹس",
            quickActions = "فوری ٹولز",
            generateVideo = "ٹیکسٹ سے ویڈیو",
            imageToVideo = "تصویر سے ویڈیو",
            aiVoice = "AI آواز",
            aiScript = "AI اسکرپٹ",
            serviceStatusTitle = "سروس کی حیثیت",
            signOut = "سائن آؤٹ"
        )
        "ar" -> UiStrings(
            appTitle = "Urooj Video Maker",
            navDashboard = "لوحة التحكم",
            navCreate = "إنشاء",
            navScriptVoice = "النص والصوت",
            navEditor = "المحرر",
            navLibrary = "المكتبة",
            navSettings = "الإعدادات",
            totalProjects = "إجمالي المشاريع",
            completedVideos = "مقاطع مكتملة",
            processingJobs = "قيد المعالجة",
            storageUsed = "التخزين",
            recentProjects = "المشاريع الأخيرة",
            quickActions = "أدوات سريعة",
            generateVideo = "نص إلى فيديو",
            imageToVideo = "صورة إلى فيديو",
            aiVoice = "صوت AI",
            aiScript = "سيناريو AI",
            serviceStatusTitle = "حالة الخدمات",
            signOut = "تسجيل الخروج"
        )
        "hi" -> UiStrings(
            appTitle = "Urooj Video Maker",
            navDashboard = "डैशबोर्ड",
            navCreate = "बनाएं",
            navScriptVoice = "स्क्रिप्ट और वॉइस",
            navEditor = "एडिटर",
            navLibrary = "लाइब्रेरी",
            navSettings = "सेटिंग्स",
            totalProjects = "कुल प्रोजेक्ट्स",
            completedVideos = "पूर्ण वीडियो",
            processingJobs = "प्रोसेसिंग",
            storageUsed = "स्टोरेज",
            recentProjects = "हालिया प्रोजेक्ट्स",
            quickActions = "त्वरित टूल्स",
            generateVideo = "टेक्स्ट से वीडियो",
            imageToVideo = "इमेज से वीडियो",
            aiVoice = "AI वॉइस",
            aiScript = "AI स्क्रिप्ट",
            serviceStatusTitle = "सर्विस स्थिति",
            signOut = "साइन आउट"
        )
        "es" -> UiStrings(
            appTitle = "Urooj Video Maker",
            navDashboard = "Panel",
            navCreate = "Crear",
            navScriptVoice = "Guion y Voz",
            navEditor = "Editor",
            navLibrary = "Biblioteca",
            navSettings = "Ajustes",
            totalProjects = "Proyectos",
            completedVideos = "Completados",
            processingJobs = "En proceso",
            storageUsed = "Almacenamiento",
            recentProjects = "Proyectos recientes",
            quickActions = "Acciones rápidas",
            generateVideo = "Texto a Video",
            imageToVideo = "Imagen a Video",
            aiVoice = "Voz IA",
            aiScript = "Guion IA",
            serviceStatusTitle = "Estado de servicios",
            signOut = "Cerrar sesión"
        )
        else -> UiStrings(
            appTitle = "Urooj Video Maker",
            navDashboard = "Dashboard",
            navCreate = "Create",
            navScriptVoice = "Script & Voice",
            navEditor = "Editor",
            navLibrary = "Library",
            navSettings = "Settings",
            totalProjects = "Total Projects",
            completedVideos = "Completed",
            processingJobs = "Processing",
            storageUsed = "Storage",
            recentProjects = "Recent Projects",
            quickActions = "Studio Tools",
            generateVideo = "Text to Video",
            imageToVideo = "Image to Video",
            aiVoice = "AI Voice",
            aiScript = "AI Script",
            serviceStatusTitle = "Engine & Service Status",
            signOut = "Sign Out"
        )
    }
}
