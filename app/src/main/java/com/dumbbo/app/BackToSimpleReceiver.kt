package com.dumbbo.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Target of the notification's "Back to Simple" action. */
class BackToSimpleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        context.dumbBoApp.focus.returnToSimple() // harmless in every mode
    }
}
