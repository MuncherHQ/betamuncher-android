package com.betamuncher.app.ui.component

/** What the user chose on [FirstRunSetupScreen]. Data sharing is opt-in; notifications start on. */
data class SetupChoices(
    val notifications: Boolean = true,
    val crowdsource: Boolean = false,
    val crashReporting: Boolean = false,
    val analytics: Boolean = false,
)
