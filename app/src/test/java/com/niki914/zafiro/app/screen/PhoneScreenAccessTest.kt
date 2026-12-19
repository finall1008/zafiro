package com.niki914.zafiro.app.screen

import com.niki914.zafiro.api.screen.ActResult
import com.niki914.zafiro.api.screen.ScreenAction
import com.niki914.zafiro.api.screen.ScreenImageUnavailable
import com.niki914.zafiro.api.screen.ScreenTreeUnavailable
import com.niki914.zafiro.business.permission.Channel
import com.niki914.zafiro.business.permission.Permission
import com.niki914.zafiro.business.permission.PermissionManager
import com.niki914.zafiro.business.permission.PermissionResult
import com.niki914.zafiro.business.permission.PermissionScope
import com.niki914.zafiro.business.permission.PermissionState
import com.niki914.zafiro.service.ServiceRegistry
import com.niki914.zafiro.service.installService
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

// 保护：后台任务缺少权限时直接失败，已授权时允许等待无障碍服务绑定。
class PhoneScreenAccessTest {

    @After
    fun tearDown() {
        ServiceRegistry.clearForTest()
    }

    @Test
    fun connectedServiceIsReadyImmediately() = runTest {
        withTimeout(2_000) {
            val permissions = permissions(granted = false)
            val access = access(
                permissions = permissions,
                connected = { true },
            )

            assertNull(access.prepare())
            assertTrue(permissions.requested.isEmpty())
        }
    }

    @Test
    fun grantedButUnboundServiceIsNotTreatedAsReady() = runTest {
        withTimeout(2_000) {
            val permissions = permissions(granted = true)
            val access = access(
                permissions = permissions,
                connected = { false },
                waitUntilConnected = { false },
            )

            val denial = access.prepare()
            assertEquals("SERVICE_NOT_CONNECTED", denial?.code)
            assertTrue(permissions.requested.isEmpty())
        }
    }

    @Test
    fun screenReadAndTapStopAtTheGate() = runTest {
        withTimeout(2_000) {
            val denial = PhoneScreenDenial("ACCESSIBILITY_UNAVAILABLE", "blocked-by-gate")
            val access = object : PhoneScreenAccess() {
                override suspend fun prepare() = denial
            }
            val screen = PhoneDisplayScreen(access = access)

            try {
                screen.snapshot()
                fail("snapshot should stop at the gate")
            } catch (error: ScreenTreeUnavailable) {
                assertEquals("blocked-by-gate", error.message)
            }

            try {
                screen.image()
                fail("screenshot should stop at the gate")
            } catch (error: ScreenImageUnavailable) {
                assertEquals("ACCESSIBILITY_UNAVAILABLE", error.code)
                assertEquals("blocked-by-gate", error.message)
            }

            val acted = screen.act(ScreenAction.Key(4))
            assertEquals(ActResult.Failed("ACCESSIBILITY_UNAVAILABLE", null), acted)
        }
    }

    @Test
    fun missingAccessibilityFailsWithoutLaunchingPermissionUi() = runTest {
        val permissions = permissions(granted = false)
        val access = access(permissions, connected = { false })

        assertEquals("ACCESSIBILITY_UNAVAILABLE", access.prepare()?.code)
        assertTrue(permissions.requested.isEmpty())
    }

    @Test
    fun grantedServiceCanFinishBindingAfterColdStart() = runTest {
        val permissions = permissions(granted = true)
        val access = access(permissions, connected = { false }, waitUntilConnected = { true })

        assertNull(access.prepare())
        assertTrue(permissions.requested.isEmpty())
    }

    private fun access(
        permissions: RecordingPermissions,
        connected: () -> Boolean,
        waitUntilConnected: suspend () -> Boolean = { false },
    ): PhoneScreenAccess {
        installService<PermissionManager>(permissions)
        val connectedFn = connected
        val waitFn = waitUntilConnected
        return object : PhoneScreenAccess() {
            override fun connected(): Boolean = connectedFn()
            override suspend fun waitUntilConnected(): Boolean = waitFn()
        }
    }

    private fun permissions(
        granted: Boolean,
        grantOnRequest: Boolean = false,
    ): RecordingPermissions = RecordingPermissions(
        initial = if (granted) PermissionState.GRANTED else PermissionState.DENIED_BY_USER,
        grantOnRequest = grantOnRequest,
    )

    private class RecordingPermissions(
        initial: PermissionState,
        private val grantOnRequest: Boolean,
    ) : PermissionManager {
        private val states = Permission.entries.associateWith { initial }.toMutableMap()
        val requested = mutableListOf<Permission>()

        override fun status(permission: Permission): PermissionState = states.getValue(permission)

        override suspend fun request(permission: Permission): PermissionResult {
            requested += permission
            val next = if (grantOnRequest) PermissionState.GRANTED else PermissionState.DENIED_BY_USER
            states[permission] = next
            return PermissionResult(permission, next, emptyList())
        }

        override suspend fun request(
            permission: Permission,
            vararg channels: Channel,
        ): PermissionResult = request(permission)

        override fun applyScope(vararg channels: Channel): PermissionScope =
            throw UnsupportedOperationException("not used")
    }
}
