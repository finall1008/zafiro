package com.niki914.zafiro.app.notification

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.niki914.logging.Logger
import com.niki914.zafiro.runtime.service.AgentRuntimeService

/**
 * 常驻保活开关：驱动 [AgentRuntimeService] 的前台服务启停。
 */
object ResidentNotificationManager {

    private const val TAG = "niki914_zafiro_ResidentNotificationManager"

    fun start(context: Context) {
        Logger.i(TAG, "Starting resident notification")
        val intent = Intent(context, AgentRuntimeService::class.java).apply {
            action = AgentRuntimeService.ACTION_START_RESIDENT
        }
        try {
            ContextCompat.startForegroundService(context, intent)
        } catch (e: Throwable) {
            Logger.e(TAG, "Failed to startForegroundService for AgentRuntimeService", e)
        }
    }

    fun stop(context: Context) {
        Logger.i(TAG, "Stopping resident notification")
        val intent = Intent(context, AgentRuntimeService::class.java).apply {
            action = AgentRuntimeService.ACTION_STOP_RESIDENT
        }
        try {
            context.startService(intent)
        } catch (e: Throwable) {
            Logger.e(TAG, "Failed to send stop action to AgentRuntimeService", e)
        }
    }
}
