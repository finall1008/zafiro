package com.niki914.zafiro.app.screen

import com.niki914.zafiro.accessibility.driver.SystemAccessibilityDriver
import com.niki914.zafiro.business.permission.Permission
import com.niki914.zafiro.business.permission.PermissionManager
import com.niki914.zafiro.business.permission.PermissionState
import com.niki914.zafiro.service.requireService
import kotlinx.coroutines.delay

open class PhoneScreenAccess {
    private val permissions: PermissionManager get() = requireService()

    protected open fun connected(): Boolean = SystemAccessibilityDriver.isConnected

    protected open suspend fun waitUntilConnected(): Boolean =
        waitForDriverConnected { connected() }

    open suspend fun prepare(): PhoneScreenDenial? {
        if (connected()) return null
        if (permissions.status(Permission.ACCESSIBILITY) != PermissionState.GRANTED) {
            return PhoneScreenDenial(
                code = "ACCESSIBILITY_UNAVAILABLE",
                message = "Accessibility is unavailable. Stop screen operations without requesting permission.",
            )
        }
        if (waitUntilConnected()) return null
        return PhoneScreenDenial(
            code = "SERVICE_NOT_CONNECTED",
            message = "Accessibility is granted, but the service did not connect. Retry in a moment.",
        )
    }
}

data class PhoneScreenDenial(
    val code: String,
    val message: String,
)

// WHY: accessibility service binding after grant is asynchronous; poll up to 10x at 300ms intervals.
internal suspend fun waitForDriverConnected(connected: () -> Boolean): Boolean {
    if (connected()) return true
    delay(300)
    repeat(9) {
        if (connected()) return true
        delay(300)
    }
    return connected()
}
