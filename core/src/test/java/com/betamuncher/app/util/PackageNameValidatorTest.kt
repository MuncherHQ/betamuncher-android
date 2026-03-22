package com.betamuncher.app.util

import org.junit.Assert.assertFalse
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
}
