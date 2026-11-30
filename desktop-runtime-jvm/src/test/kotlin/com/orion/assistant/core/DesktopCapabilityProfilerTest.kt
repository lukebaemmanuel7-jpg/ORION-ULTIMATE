package com.orion.assistant.core

import java.nio.file.Paths
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopCapabilityProfilerTest {
    @Test fun reportsPlatformAndLogicalCpuCount() {
        val profile = DesktopCapabilityProfiler.collect(Paths.get(System.getProperty("java.io.tmpdir")))
        assertTrue(profile.platform in setOf("WINDOWS", "LINUX", "OTHER"))
        assertTrue(profile.logicalProcessors >= 1)
        assertTrue(profile.hasKnownStorage)
    }
}
