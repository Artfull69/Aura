package com.example.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val reminderId = intent.getLongExtra(EXTRA_REMINDER_ID, 0L)
        val task = intent.getStringExtra(EXTRA_REMINDER_TASK) ?: "Check in with Aura"
        ReminderNotificationHelper.showNotification(context, reminderId.toInt(), task)
    }

    companion object {
        const val EXTRA_REMINDER_ID = "extra_reminder_id"
        const val EXTRA_REMINDER_TASK = "extra_reminder_task"
    }
}
