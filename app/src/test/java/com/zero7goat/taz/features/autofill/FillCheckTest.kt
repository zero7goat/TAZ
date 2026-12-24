package com.zero7goat.taz.features.autofill

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FillCheckTest {
    private fun check(login: String = "bank.example", web: String? = "www.bank.example", scheme: String? = "https", browser: Boolean = true, used: Boolean = false, code: Boolean = false) =
        FillCheck.warning(login, web, scheme, browser, used, code)

    @Test fun theUsualCaseIsNotInterrupted() {
        assertNull(check())
        assertNull(check(web = "login.bank.example", scheme = null))
        assertNull("a login without a website can be used anywhere", check(login = ""))
        assertNull("an app used before", check(web = null, browser = false, used = true))
    }

    @Test fun aLookAlikeSiteIsPointedOut() {
        assertEquals(FillWarning.OTHER_SITE, check(web = "bank-example.test"))
        assertEquals("also in an app used before", FillWarning.OTHER_SITE, check(web = "bank-example.test", browser = false, used = true))
    }

    @Test fun anAppIsAskedAboutOnce() {
        assertEquals(FillWarning.NEW_APP, check(web = null, browser = false))
        assertEquals("an app that claims to show the site", FillWarning.NEW_APP, check(browser = false))
        assertNull(check(browser = false, used = true))
    }

    @Test fun unencryptedPagesAreMentionedExceptAtHome() {
        assertEquals(FillWarning.NOT_ENCRYPTED, check(scheme = "http"))
        assertNull(check(scheme = "http", code = true))
        for (host in listOf("192.168.1.1", "10.0.0.2", "172.20.1.1", "router", "nas.local", "127.0.0.1")) {
            assertNull(host, check(login = host, web = host, scheme = "http"))
        }
        assertEquals(FillWarning.NOT_ENCRYPTED, check(login = "8.8.8.8", web = "8.8.8.8", scheme = "http"))
        assertEquals(FillWarning.NOT_ENCRYPTED, check(login = "172.32.1.1", web = "172.32.1.1", scheme = "http"))
    }
}
