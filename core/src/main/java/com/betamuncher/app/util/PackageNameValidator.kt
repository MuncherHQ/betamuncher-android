package com.betamuncher.app.util

object PackageNameValidator {
    // Android package name: segments of [a-zA-Z][a-zA-Z0-9_]* separated by dots, at least 2 segments
    private val PACKAGE_NAME_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$")

    fun isValid(packageName: String): Boolean {
        return packageName.length <= 255 && PACKAGE_NAME_REGEX.matches(packageName)
    }
}
