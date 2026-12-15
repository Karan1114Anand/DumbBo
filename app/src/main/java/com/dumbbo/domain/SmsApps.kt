package com.dumbbo.domain

/**
 * SMS stays off the UI (spec §5/§6), but only the real SMS app: the system's default SMS app.
 * Messengers such as WhatsApp or Truecaller also handle `SENDTO smsto:` and must stay visible,
 * so "handles smsto:" is deliberately not the test. A default SMS app that is also the dialer or
 * the alarm (a combined phone app) stays visible, because those are Sleep essentials.
 */
object SmsApps {
    fun classify(defaultSmsPackage: String?, essentials: SleepEssentials): Set<String> =
        setOfNotNull(defaultSmsPackage) - essentials.phone - essentials.alarm
}
