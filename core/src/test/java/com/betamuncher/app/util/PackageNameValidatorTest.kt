package com.betamuncher.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PackageNameValidatorTest {

    @Test
    fun `valid standard package names`() {
        assertTrue(PackageNameValidator.isValid("com.google.android.gms"))
        assertTrue(PackageNameValidator.isValid("com.example.app"))
        assertTrue(PackageNameValidator.isValid("org.mozilla.firefox"))
        assertTrue(PackageNameValidator.isValid("com.app123.test_app"))
    }

    @Test
    fun `two segments minimum required`() {
        assertTrue(PackageNameValidator.isValid("com.app"))
        assertFalse(PackageNameValidator.isValid("com"))
    }

    @Test
    fun `single segment is invalid`() {
        assertFalse(PackageNameValidator.isValid("myapp"))
    }

    @Test
    fun `empty string is invalid`() {
        assertFalse(PackageNameValidator.isValid(""))
    }

    @Test
    fun `segment starting with digit is invalid`() {
        assertFalse(PackageNameValidator.isValid("com.1app.test"))
    }

    @Test
    fun `URL traversal attempt is invalid`() {
        assertFalse(PackageNameValidator.isValid("com.example/../../../etc/passwd"))
        assertFalse(PackageNameValidator.isValid("com.example/foo"))
    }

    @Test
    fun `injection characters are invalid`() {
        assertFalse(PackageNameValidator.isValid("com.example\"; DROP TABLE"))
        assertFalse(PackageNameValidator.isValid("com.example<script>"))
        assertFalse(PackageNameValidator.isValid("com.example app"))
    }

    @Test
    fun `query string injection is invalid`() {
        assertFalse(PackageNameValidator.isValid("com.example?foo=bar"))
        assertFalse(PackageNameValidator.isValid("com.example#fragment"))
    }

    @Test
    fun `excessively long name is invalid`() {
        val longName = "com." + "a".repeat(252)
        assertFalse(PackageNameValidator.isValid(longName))
    }

    @Test
    fun `segment starting with underscore is invalid`() {
        assertFalse(PackageNameValidator.isValid("com._test.app"))
    }

    @Test
    fun `uppercase letters are valid`() {
        assertTrue(PackageNameValidator.isValid("com.Example.MyApp"))
    }

    // ---------------------------------------------------------------- user input

    @Test
    fun `user input is trimmed but keeps its case`() {
        // Real package names carry capitals; lowercasing them made these apps impossible to add.
        assertEquals("com.UCMobile.intl", PackageNameValidator.fromUserInput("  com.UCMobile.intl \n"))
        assertEquals("com.Example.MyApp", PackageNameValidator.fromUserInput("com.Example.MyApp"))
        assertTrue(PackageNameValidator.isValid(PackageNameValidator.fromUserInput(" com.UCMobile.intl ")))
    }

    @Test
    fun `user input that is a play link becomes the package it names`() {
        assertEquals(
            "com.UCMobile.intl",
            PackageNameValidator.fromUserInput(" https://play.google.com/store/apps/details?id=com.UCMobile.intl&hl=en "),
        )
    }

    @Test
    fun `user input that is neither a name nor a play link is left for validation to reject`() {
        listOf(
            "not a package",
            "https://example.com/store/apps/details?id=com.example.app",
            "https://play.google.com/store/apps/details?hl=en",
        ).forEach { input ->
            val result = PackageNameValidator.fromUserInput(" $input ")

            assertEquals(input, result)
            assertFalse("expected '$input' to be rejected", PackageNameValidator.isValid(result))
        }
    }

    // ---------------------------------------------------------------- play links

    @Test
    fun `extracts the id from a store listing`() {
        assertEquals(
            "com.UCMobile.intl",
            PackageNameValidator.extractFromPlayUrl("https://play.google.com/store/apps/details?id=com.UCMobile.intl"),
        )
    }

    @Test
    fun `extracts the id from a store listing whatever the parameter order`() {
        listOf(
            "https://play.google.com/store/apps/details?id=com.example.app&hl=en_US&gl=US",
            "https://play.google.com/store/apps/details?hl=en_US&id=com.example.app",
            "https://play.google.com/store/apps/details?hl=en&gl=US&id=com.example.app&pcampaignid=web_share",
            "https://play.google.com/store/apps/details?id=com.example.app#details-reviews",
            "https://play.google.com/store/apps/details/?id=com.example.app",
        ).forEach { url ->
            assertEquals(url, "com.example.app", PackageNameValidator.extractFromPlayUrl(url))
        }
    }

    @Test
    fun `only an exact id parameter counts`() {
        assertEquals(
            "com.right.one",
            PackageNameValidator.extractFromPlayUrl(
                "https://play.google.com/store/apps/details?pid=com.wrong.one&appid=com.wrong.two&id=com.right.one",
            ),
        )
        assertNull(PackageNameValidator.extractFromPlayUrl("https://play.google.com/store/apps/details?appid=com.wrong.one"))
    }

    @Test
    fun `extracts the package from a testing page`() {
        listOf(
            "https://play.google.com/apps/testing/com.example.app",
            "https://play.google.com/apps/testing/com.example.app/",
            "https://play.google.com/apps/testing/com.example.app?hl=en",
        ).forEach { url ->
            assertEquals(url, "com.example.app", PackageNameValidator.extractFromPlayUrl(url))
        }
    }

    @Test
    fun `extracts the id from a market link`() {
        assertEquals("com.example.app", PackageNameValidator.extractFromPlayUrl("market://details?id=com.example.app"))
        assertEquals(
            "com.example.app",
            PackageNameValidator.extractFromPlayUrl("market://details?referrer=utm_source%3Dsite&id=com.example.app"),
        )
    }

    @Test
    fun `scheme and host are case-insensitive but the package keeps its case`() {
        assertEquals(
            "com.Example.MyApp",
            PackageNameValidator.extractFromPlayUrl("HTTPS://Play.Google.COM/store/apps/details?id=com.Example.MyApp"),
        )
        assertEquals("com.example.app", PackageNameValidator.extractFromPlayUrl("http://play.google.com/apps/testing/com.example.app"))
    }

    @Test
    fun `round-trips every play link the app itself builds`() {
        val packageName = "com.UCMobile.intl"
        listOf(
            PlayStoreUrls.testing(packageName),
            PlayStoreUrls.storeListing(packageName),
            PlayStoreUrls.marketDetails(packageName),
        ).forEach { url ->
            assertEquals(url, packageName, PackageNameValidator.extractFromPlayUrl(url))
        }
    }

    @Test
    fun `play links without a package yield nothing`() {
        listOf(
            "https://play.google.com/store/apps/details",
            "https://play.google.com/store/apps/details?hl=en",
            "https://play.google.com/store/apps/details?id=",
            "https://play.google.com/store/apps/details?id&hl=en",
            "https://play.google.com/apps/testing/",
            "https://play.google.com/apps/testing//",
            "market://details",
            "market://details?hl=en",
        ).forEach { url ->
            assertNull(url, PackageNameValidator.extractFromPlayUrl(url))
        }
    }

    @Test
    fun `links to other hosts are not play links`() {
        listOf(
            "https://example.com/store/apps/details?id=com.example.app",
            "https://play.google.com.evil.tld/store/apps/details?id=com.example.app",
            "https://evilplay.google.com/store/apps/details?id=com.example.app",
            "https://google.com/store/apps/details?id=com.example.app",
            "https://example.com/apps/testing/com.example.app",
        ).forEach { url ->
            assertNull(url, PackageNameValidator.extractFromPlayUrl(url))
        }
    }

    @Test
    fun `other play pages and other schemes are not package links`() {
        listOf(
            "https://play.google.com/",
            "https://play.google.com/store/search?q=com.example.app",
            "https://play.google.com/store/apps/dev?id=5700313618786177705",
            "https://play.google.com/apps/testing/com.example.app/extra",
            "ftp://play.google.com/store/apps/details?id=com.example.app",
            "market://search?q=com.example.app",
            "intent://details?id=com.example.app#Intent;scheme=market;end",
        ).forEach { url ->
            assertNull(url, PackageNameValidator.extractFromPlayUrl(url))
        }
    }

    @Test
    fun `junk is not a play link`() {
        listOf(
            "",
            "   ",
            "com.example.app",
            "not a url",
            "https://",
            "http://[::1",
            "%%%",
            "javascript:alert(1)",
        ).forEach { input ->
            assertNull("'$input'", PackageNameValidator.extractFromPlayUrl(input))
        }
    }

    @Test
    fun `an extracted id is still validated`() {
        // Extraction vouches for nothing about the id; the dialog runs the result through isValid.
        val extracted = PackageNameValidator.extractFromPlayUrl("https://play.google.com/apps/testing/not-a-package")

        assertEquals("not-a-package", extracted)
        assertFalse(PackageNameValidator.isValid(extracted.orEmpty()))
    }
}
