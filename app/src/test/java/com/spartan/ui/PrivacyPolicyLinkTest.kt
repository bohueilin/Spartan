package com.spartan.ui

import com.spartan.ui.screens.configuredPrivacyPolicyUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PrivacyPolicyLinkTest {
    @Test
    fun absentMalformedNonHttpsAndCredentialLinks_areNotOffered() {
        listOf("", "  ", "http://policy.example.test/privacy", "file:///privacy.html",
            "javascript:alert(1)", "https:///privacy", "https://user:pass@policy.example.test/privacy",
            "https://policy.example.test/a b").forEach { assertNull(it, configuredPrivacyPolicyUrl(it)) }
    }

    @Test
    fun explicitHttpsDestination_isPreservedAfterWhitespaceRemoval() {
        assertEquals("https://policy.example.test/privacy?lang=en",
            configuredPrivacyPolicyUrl(" https://policy.example.test/privacy?lang=en "))
    }
}
