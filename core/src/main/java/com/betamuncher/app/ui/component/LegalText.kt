package com.betamuncher.app.ui.component

import android.content.Intent
import android.net.Uri
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withLink
import com.betamuncher.core.R

/** "By continuing, you agree to…" with links, shown wherever the user can start sign-in. */
@Composable
fun LegalText(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val linkStyles = TextLinkStyles(SpanStyle(color = MaterialTheme.colorScheme.primary))

    fun link(tag: String, url: String) = LinkAnnotation.Clickable(tag, linkStyles) {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }

    val prefix = stringResource(R.string.login_legal_prefix)
    val terms = stringResource(R.string.login_legal_terms)
    val and = stringResource(R.string.login_legal_and)
    val privacy = stringResource(R.string.login_legal_privacy)
    Text(
        text = buildAnnotatedString {
            append(prefix)
            withLink(link("terms", "https://betamuncher.com/terms")) { append(terms) }
            append(and)
            withLink(link("privacy", "https://betamuncher.com/privacy")) { append(privacy) }
        },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = modifier,
    )
}
