package com.rcx.tv.ui.setup

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Phone
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import androidx.compose.ui.res.stringResource
import com.rcx.tv.R
import com.rcx.tv.theme.Rcx
import com.rcx.tv.theme.rcxEnter
import com.rcx.tv.theme.rcxGlass
import com.rcx.tv.ui.components.RcxClickable
import com.rcx.tv.ui.components.KeyHint
import com.rcx.tv.ui.components.textStyle

/**
 * First-boot setup chooser. Presents the ways to sign in as large, focusable, labelled cards:
 *  - **Access code** — RCX-TV Server, no URL needed.
 *  - **Phone** — the existing OTP login on this device.
 *  - **Server** — pull shared credentials from a self-hosted RCX-TV proxy server (log in once, every TV).
 */
@Composable
fun SetupScreen(
    onChoosePhone: () -> Unit,
    onChooseServer: () -> Unit,
    onChooseCode: () -> Unit = {},
    /** Skip JioTV and use only the user's own playlists (JioTV is turned off; Settings turns it back on). */
    onSkip: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val c = Rcx.colors
    val firstCard = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { firstCard.requestFocus() } }

    val options = listOf(
        Triple(stringResource(R.string.setup_code_title), stringResource(R.string.setup_code_card_subtitle), Icons.Default.Lock) to onChooseCode,
        Triple(stringResource(R.string.setup_phone_title), stringResource(R.string.setup_phone_card_subtitle), Icons.Default.Phone) to onChoosePhone,
        Triple(stringResource(R.string.setup_own_server_title), stringResource(R.string.setup_server_subtitle), Icons.Default.Build) to onChooseServer,
    )
    val context = androidx.compose.ui.platform.LocalContext.current
    val appLang = remember { com.rcx.tv.i18n.AppLocale.current(context) }
    val activeLang = if (appLang == com.rcx.tv.i18n.AppLocale.SYSTEM) androidx.compose.ui.platform.LocalConfiguration.current.locales[0].language else appLang

    Box(Modifier.fillMaxSize().background(c.bg)) {
        // Fits the 5 % safe area at 960x540 dp: nothing here may be taller than the screen, so the
        // spacing is tight and the cards size to their text instead of a fixed height (text used to clip).
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(horizontal = 48.dp, vertical = 27.dp)
                .wrapContentSize(Alignment.Center).widthIn(max = 1000.dp).rcxEnter(Unit, offset = 14.dp)
                .rcxGlass(androidx.compose.foundation.shape.RoundedCornerShape(28.dp), c.tx, 0.6f).padding(horizontal = 36.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            // App language: English / हिन्दी, applied at once (the activity restarts; the setup step is stored).
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.focusGroup()) {
                Text(stringResource(R.string.setup_language), style = Rcx.type.caption, color = c.t2)
                listOf("en" to R.string.settings_app_language_en, "hi" to R.string.settings_app_language_hi).forEach { (tag, label) ->
                    val sel = tag == activeLang
                    RcxClickable(
                        onClick = { if (!sel) context.findActivity()?.let { com.rcx.tv.i18n.AppLocale.set(it, tag) } },
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(50),
                        container = if (sel) c.acc.copy(alpha = 0.25f) else c.s2,
                        modifier = Modifier.heightIn(min = 36.dp),
                    ) { focused ->
                        Text(
                            stringResource(label), style = Rcx.type.caption.copy(fontWeight = FontWeight.SemiBold),
                            color = if (focused) c.invTx else c.tx, maxLines = 1,
                            modifier = Modifier.align(Alignment.Center).padding(horizontal = 16.dp, vertical = 6.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.setup_welcome), style = Rcx.type.title1, color = c.tx, maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Spacer(Modifier.height(4.dp))
            Text(stringResource(R.string.setup_how_sign_in), style = Rcx.type.body, color = c.t2)
            Spacer(Modifier.height(20.dp))

            // weight(1f): the three cards share the row width, so they always fit.
            Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                options.forEachIndexed { i, (o, onClick) ->
                    SetupCard(o.first, o.second, o.third, onClick,
                        Modifier.weight(1f).fillMaxHeight().then(if (i == 0) Modifier.focusRequester(firstCard) else Modifier))
                }
            }
            if (onSkip != null) {
                Spacer(Modifier.height(16.dp))
                com.rcx.tv.ui.components.RcxButton(stringResource(R.string.setup_skip_playlists), onSkip, fontSize = Rcx.type.callout.fontSize)
                Spacer(Modifier.height(4.dp))
                Text(stringResource(R.string.setup_skip_playlists_desc), style = Rcx.type.caption, color = c.t3, maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }
}

private tailrec fun android.content.Context.findActivity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun SetupCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val c = Rcx.colors
    RcxClickable(onClick = onClick, modifier = modifier, container = c.s1, focusedScale = 1.03f) { focused ->
        val fg = if (focused) c.invTx else c.tx
        val fg2 = if (focused) c.invTx.copy(alpha = 0.75f) else c.t2
        Column(Modifier.fillMaxWidth().padding(20.dp)) {
            Icon(icon, contentDescription = null, tint = if (focused) c.invTx else c.acc, modifier = Modifier.size(32.dp))
            Spacer(Modifier.height(10.dp))
            Text(title, style = Rcx.type.headline.copy(fontWeight = FontWeight.Bold), color = fg, maxLines = 3)
            Spacer(Modifier.height(4.dp))
            Text(subtitle, style = Rcx.type.caption, color = fg2, maxLines = 5)
        }
    }
}
