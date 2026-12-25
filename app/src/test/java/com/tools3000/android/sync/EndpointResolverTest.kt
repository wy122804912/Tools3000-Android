package com.tools3000.android.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EndpointResolverTest {
    @Test
    fun parseHostAndPortSupportsPlainIpHostPortAndScheme() {
        assertEquals("10.10.0.52" to 18300, EndpointResolver.parseHostAndPort("10.10.0.52", 18300))
        assertEquals("10.10.0.52" to 18301, EndpointResolver.parseHostAndPort("10.10.0.52:18301", 18300))
        assertEquals("10.10.0.52" to 18400, EndpointResolver.parseHostAndPort("http://10.10.0.52:18400/api/v1/health", 18300))
        assertEquals("192.168.3.2" to 18300, EndpointResolver.parseHostAndPort(" 192.168.3.2:badport ", 18300))
        assertEquals("192.168.3.2" to 18300, EndpointResolver.parseHostAndPort("192.168.3.2:99999", 18300))
        assertNull(EndpointResolver.parseHostAndPort("   ", 18300))
        assertNull(EndpointResolver.parseHostAndPort(":18300", 18300))
    }
}
