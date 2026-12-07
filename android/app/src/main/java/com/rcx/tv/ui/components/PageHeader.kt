package com.rcx.tv.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.rcx.tv.theme.Rcx

/**
 * Page title with a one-line subheading, and optional [trailing] controls on the right.
 * Shared by Live Channels and the TV Guide so the two headers look and line up the same.
 * [subtitleAccent] shows the subheading emphasised (amber, semi-bold), e.g. while a channel is being moved.
 */
@Composable
fun PageHeader(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    subtitleAccent: Boolean = false,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val c = Rcx.colors
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            Text(title, style = textStyle(26.sp, FontWeight.Bold), color = c.tx)
            Text(
                subtitle,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = textStyle(14.sp, if (subtitleAccent) FontWeight.SemiBold else FontWeight.Normal),
                color = if (subtitleAccent) c.acc else c.t3,
            )
        }
        trailing()
    }
}
