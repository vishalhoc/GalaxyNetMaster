package com.galaxynetmaster

import org.junit.Assert.assertEquals
import org.junit.Test

class RootShellTest {
    @Test
    fun quoteWrapsPlainText() {
        assertEquals("'status'", RootShell.quote("status"))
    }

    @Test
    fun quoteEscapesSingleQuotesForPosixShell() {
        assertEquals("'a'\\''b'", RootShell.quote("a'b"))
    }

    @Test
    fun quotePreservesShellMetacharactersAsLiteralText() {
        assertEquals("'$(reboot); *'", RootShell.quote("$(reboot); *"))
    }

    @Test
    fun wildcardAdbListenerRecognizesIpv4AndIpv6Sockets() {
        assertEquals(true, AdbManager.hasWildcardListener("LISTEN 0 4 *:5555 *:*", 5555))
        assertEquals(true, AdbManager.hasWildcardListener("LISTEN 0 4 0.0.0.0:5037 0.0.0.0:*", 5037))
        assertEquals(true, AdbManager.hasWildcardListener("LISTEN 0 4 [::]:5555 [::]:*", 5555))
    }

    @Test
    fun loopbackOnlyAdbListenerIsNotNetworkReady() {
        assertEquals(false, AdbManager.hasWildcardListener("LISTEN 0 4 127.0.0.1:5555 *:*", 5555))
        assertEquals(false, AdbManager.hasWildcardListener("LISTEN 0 4 *:5555 *:*", 5037))
    }
}
