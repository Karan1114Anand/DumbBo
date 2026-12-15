package com.dumbbo.domain

object DefaultAllowed {
    val KNOWN: Map<String, List<String>> = mapOf(
        "whatsapp" to listOf("com.whatsapp", "com.whatsapp.w4b"),
        "spotify" to listOf("com.spotify.music"),
        "maps" to listOf("com.google.android.apps.maps"),
        // OnePlus / OxygenOS / ColorOS variants follow the Google/AOSP ones (the owner's phone has
        // com.oplus.camera and com.oneplus.gallery).
        "camera" to listOf(
            "com.google.android.GoogleCamera", "com.android.camera2", "com.android.camera",
            "com.oplus.camera", "com.oneplus.camera",
        ),
        "gallery" to listOf(
            "com.google.android.apps.photos", "com.google.android.apps.photosgo", "com.android.gallery3d",
            "com.oneplus.gallery", "com.coloros.gallery3d",
        ),
        "calculator" to listOf(
            "com.google.android.calculator", "com.android.calculator2",
            "com.oneplus.calculator", "com.coloros.calculator",
        ),
        "files" to listOf(
            "com.google.android.apps.nbu.files", "com.google.android.documentsui", "com.android.documentsui",
            "com.oneplus.filemanager", "com.coloros.filemanager",
        ),
        "fit" to listOf("com.google.android.apps.fitness"),
        "browser" to listOf("com.android.chrome", "org.mozilla.firefox", "com.brave.browser"),
        "contacts" to listOf("com.google.android.contacts", "com.android.contacts"),
        "upi" to listOf(
            "com.google.android.apps.nbu.paisa.user",
            "net.one97.paytm",
            "com.phonepe.app",
            "in.org.npci.upiapp",
        ),
    )

    private val knownPackages: Set<String> = KNOWN.values.flatten().toSet()

    /** Known apps plus the Sleep essentials and the system camera handler(s), if installed. */
    fun match(installed: List<AppEntry>, essentials: SleepEssentials, camera: Set<String> = emptySet()): Set<String> {
        val extra = essentials.alarm + essentials.phone + camera
        return installed.map { it.packageName }
            .filter { it in knownPackages || it in extra }
            .toSet()
    }
}
