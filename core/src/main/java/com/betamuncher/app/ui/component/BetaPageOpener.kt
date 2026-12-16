package com.betamuncher.app.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.betamuncher.app.util.openBetaEnrollment

/**
 * Returns a function that opens a package's beta page in the browser, and calls [onReturn] with that
 * package once the user is back.
 *
 * Joining or leaving on Play's own page tells this app nothing, and a cached status counts as fresh
 * for hours, so without a recheck the row keeps showing what the user just changed. The package is
 * saved state because Android may kill the app while the browser is in front.
 */
@Composable
fun rememberBetaPageOpener(onReturn: (packageName: String) -> Unit): (packageName: String) -> Unit {
    val context = LocalContext.current
    var openedPackage by rememberSaveable { mutableStateOf<String?>(null) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        openedPackage?.let {
            openedPackage = null
            onReturn(it)
        }
    }

    return { packageName ->
        openedPackage = packageName
        context.openBetaEnrollment(packageName)
    }
}
