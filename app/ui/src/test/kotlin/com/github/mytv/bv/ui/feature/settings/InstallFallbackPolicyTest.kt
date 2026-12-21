package com.github.mytv.bv.ui.feature.settings

import android.content.pm.PackageInstaller
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class InstallFallbackPolicyTest {
    @Test
    fun `session aborted blocked and generic failure fall back to system installer`() {
        assertTrue(shouldFallbackToSystemInstaller(PackageInstaller.STATUS_FAILURE_ABORTED))
        assertTrue(shouldFallbackToSystemInstaller(PackageInstaller.STATUS_FAILURE_BLOCKED))
        assertTrue(shouldFallbackToSystemInstaller(PackageInstaller.STATUS_FAILURE))
    }

    @Test
    fun `legacy android versions hand the apk to the system installer before a session`() {
        assertTrue(preferSystemInstallerBeforeSession(30))
        assertFalse(preferSystemInstallerBeforeSession(31))
    }

    @Test
    fun `package and device failures keep the original reason`() {
        assertFalse(shouldFallbackToSystemInstaller(PackageInstaller.STATUS_FAILURE_INVALID))
        assertFalse(shouldFallbackToSystemInstaller(PackageInstaller.STATUS_FAILURE_CONFLICT))
        assertFalse(shouldFallbackToSystemInstaller(PackageInstaller.STATUS_FAILURE_STORAGE))
        assertFalse(shouldFallbackToSystemInstaller(PackageInstaller.STATUS_FAILURE_INCOMPATIBLE))
        assertFalse(shouldFallbackToSystemInstaller(PackageInstaller.STATUS_SUCCESS))
        assertFalse(shouldFallbackToSystemInstaller(PackageInstaller.STATUS_PENDING_USER_ACTION))
    }
}
