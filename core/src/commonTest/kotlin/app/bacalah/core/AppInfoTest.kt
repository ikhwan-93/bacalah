package app.bacalah.core

import kotlin.test.Test
import kotlin.test.assertEquals

class AppInfoTest {
    @Test fun user_agent_names_app_version_and_platform() {
        assertEquals("Bacalah/0.1.0 (Android)", AppInfo.userAgent("Android"))
    }
}
