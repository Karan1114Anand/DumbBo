package com.dumbbo.domain

data class DockItem(val label: String, val app: AppEntry)

/**
 * The four dock slots: Phone, WhatsApp, UPI, Camera, each the first visible match for its role.
 * Camera falls back to the system camera handler ([cameraPackages]) so it fills on any phone.
 */
object Dock {
    private val KNOWN_ROLES = listOf("whatsapp", "upi", "camera")
    val DEFAULT_ORDER = listOf("phone") + KNOWN_ROLES

    /** [items] in the owner's [order] of labels; labels missing from it keep their default place at the end. */
    fun arrange(items: List<DockItem>, order: List<String>): List<DockItem> =
        items.sortedBy { item -> order.indexOf(item.label).let { if (it < 0) order.size + DEFAULT_ORDER.indexOf(item.label) else it } }

    /** The full order after [a] and [b] trade places. */
    fun swapped(order: List<String>, a: String, b: String): List<String> {
        val full = order.filter { it in DEFAULT_ORDER }.distinct().let { kept -> kept + DEFAULT_ORDER.filter { it !in kept } }
        return full.map { if (it == a) b else if (it == b) a else it }
    }

    fun pick(visible: List<AppEntry>, phonePackages: Set<String>, cameraPackages: Set<String> = emptySet(), upiApp: AppEntry? = null): List<DockItem> {
        val byPackage = visible.associateBy { it.packageName }
        val phone = visible.firstOrNull { it.packageName in phonePackages }?.let { DockItem("phone", it) }
        // For known roles the preference order in DefaultAllowed.KNOWN wins over list order.
        val known = KNOWN_ROLES.mapNotNull { role ->
            // The owner's selected UPI app wins the UPI slot (even if it is not in the visible list).
            val app = if (role == "upi" && upiApp != null) upiApp else DefaultAllowed.KNOWN.getValue(role).firstNotNullOfOrNull { byPackage[it] }
                ?: if (role == "camera") visible.firstOrNull { it.packageName in cameraPackages } else null
            app?.let { DockItem(role, it) }
        }
        return listOfNotNull(phone) + known
    }
}
