package com.animeflix.data

import org.junit.Assert.*
import org.junit.Test

class ProviderOriginsTest {
    @Test fun permitsCurrentVoeRedirectWithoutTrustingArbitraryDomains() {
        val origins = ProviderOrigins.forEmbed("https://voe.sx/e/1cg7trzb4ar4")
        assertTrue("https://loritrainingstate.com" in origins)
        assertTrue("https://susanexpectcare.com" in origins)
        assertFalse("https://loritrainingstate.com.evil.invalid" in origins)
        assertTrue(ProviderOrigins.forEmbed("https://loritrainingstate.com/e/1cg7trzb4ar4").isEmpty())
    }
    @Test fun rejectsCredentialsHttpAndNonstandardPorts() {
        for (url in listOf("http://voe.sx/e/example", "https://user:password@voe.sx/e/example",
            "https://voe.sx:8443/e/example", "https://voe.sx.evil.invalid/e/example", "not a URL")) {
            assertTrue(url, ProviderOrigins.forEmbed(url).isEmpty())
        }
        assertFalse(ProviderOrigins.forEmbed("https://voe.sx:443/e/example").isEmpty())
    }
    @Test fun keepsByseVerificationAndOtherProvidersIsolated() {
        val byse = ProviderOrigins.forEmbed("https://byselapuix.com/e/m7fvhjtvmuz7")
        assertEquals(setOf("https://byselapuix.com", "https://n1mwq.org"), byse)
        assertFalse("https://loritrainingstate.com" in byse)
        assertEquals(setOf("https://player.zilla-networks.com"), ProviderOrigins.forEmbed("https://player.zilla-networks.com/play/example"))
        assertEquals(setOf("https://animeav1.uns.bio", "https://turboembed.com"), ProviderOrigins.forEmbed("https://animeav1.uns.bio/#example"))
    }
}
