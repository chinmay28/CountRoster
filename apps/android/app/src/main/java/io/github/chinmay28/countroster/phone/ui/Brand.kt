package io.github.chinmay28.countroster.phone.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.chinmay28.countroster.R
import kotlinx.coroutines.delay

/** apps/web/public/icon.svg: the notepad and pen on its rounded ink backdrop. */
@Composable
fun BrandLogo(size: Dp) {
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size * 0.23f)).background(LocalTokens.current.ink),
        contentAlignment = Alignment.Center,
    ) {
        Image(painterResource(R.drawable.ic_launcher_foreground), contentDescription = null, modifier = Modifier.fillMaxSize())
    }
}

/** The header's developer mark: a quiet disk that throws the full badge up when tapped. */
@Composable
fun DevBadgeButton(onClick: () -> Unit) {
    Image(
        painterResource(R.drawable.dev_badge),
        contentDescription = "Show the developer badge",
        modifier = Modifier.size(30.dp).clip(CircleShape)
            .border(1.dp, LocalTokens.current.border, CircleShape)
            .clickable(onClick = onClick),
    )
}

/** How long the full-screen badge stays (the web's DEV_FLASH_MS). */
private const val DEV_FLASH_MS = 3000L

/** The developer badge, full screen for three seconds; a tap ends it early. */
@Composable
fun DevFlash(visible: Boolean, onDone: () -> Unit) {
    if (!visible) return
    LaunchedEffect(Unit) {
        delay(DEV_FLASH_MS)
        onDone()
    }
    Dialog(onDismissRequest = onDone, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        AnimatedVisibility(true, enter = fadeIn(), exit = fadeOut()) {
            Column(
                Modifier.fillMaxSize().background(LocalTokens.current.bg.copy(alpha = 0.96f)).clickable(onClick = onDone)
                    .semantics { contentDescription = "Built by CM Hegday — 0x434d" },
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Image(
                    painterResource(R.drawable.dev_badge_full), contentDescription = null,
                    modifier = Modifier.fillMaxWidth(0.64f).clip(CircleShape).border(1.dp, LocalTokens.current.border, CircleShape),
                )
                Text(
                    "github.com/chinmay28",
                    style = TextStyle(fontFamily = Mono, fontSize = 15.sp, letterSpacing = 1.2.sp, color = LocalTokens.current.muted),
                    modifier = Modifier.semantics { },
                )
            }
        }
    }
}
