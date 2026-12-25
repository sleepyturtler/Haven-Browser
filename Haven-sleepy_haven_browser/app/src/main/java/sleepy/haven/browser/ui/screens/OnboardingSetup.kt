package sleepy.haven.browser.ui.screens

import sleepy.haven.browser.data.SyncKind
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import sleepy.haven.browser.ai.AiMode
import sleepy.haven.browser.ai.AiSettings
import sleepy.haven.browser.data.ContentBlockingSettings
import sleepy.haven.browser.ui.components.DefaultBrowser
import sleepy.haven.browser.ui.components.rememberIsDefaultBrowser
import sleepy.haven.browser.ui.theme.ZenColors
import sleepy.haven.browser.ui.theme.ZenListGroup
import sleepy.haven.browser.ui.theme.ZenPrimaryButton
import sleepy.haven.browser.ui.theme.ZenSwitchListItem

/** Three soft colour pools that drift slowly behind every onboarding page. */
internal fun Modifier.onboardingGradient(zen: ZenColors): Modifier = composed {
    val drift by rememberInfiniteTransition(label = "onboarding").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(9_000), RepeatMode.Reverse),
        label = "drift",
    )
    val strength = if (zen.isDark) 0.38f else 0.45f
    drawBehind {
        drawRect(zen.paper)
        fun pool(color: Color, x: Float, y: Float) {
            val centre = Offset(size.width * x, size.height * y)
            drawRect(Brush.radialGradient(listOf(color.copy(alpha = strength), Color.Transparent), centre, size.width * 1.1f))
        }
        pool(Color(0xFF7C4DFF), 0.1f + 0.3f * drift, 0.05f)
        pool(Color(0xFF22A7C9), 0.95f - 0.25f * drift, 0.35f + 0.1f * drift)
        pool(zen.coral, 0.2f + 0.4f * drift, 0.85f)
    }
}

@Composable
private fun SetupPage(zen: ZenColors, title: String, body: String, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 56.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(title, color = zen.ink, fontSize = 30.sp, lineHeight = 35.sp, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
        Text(body, color = zen.ink60, fontSize = 16.sp)
        content()
    }
}

/** Which browser the computer runs, and what of it to bring to the phone. */
internal data class SyncSetup(
    val zen: Boolean = true,
    val firefox: Boolean = false,
    val passwords: Boolean = true,
    val history: Boolean = true,
) {
    fun choices(): Map<SyncKind, Boolean> = mapOf(
        SyncKind.SPACES to zen,
        SyncKind.TABS to firefox,
        SyncKind.PASSWORDS to passwords,
        SyncKind.ACTIVITY to history,
    )
}

@Composable
internal fun SyncSetupPage(zen: ZenColors, setup: SyncSetup, onChange: (SyncSetup) -> Unit) {
    SetupPage(zen, "Your computer", "Which browser are you syncing from? Pick both if you use both.") {
        ZenListGroup {
            ZenSwitchListItem("Zen", setup.zen, { onChange(setup.copy(zen = it)) }, supportingText = "Spaces, pinned tabs and essentials")
            ZenSwitchListItem("Firefox", setup.firefox, { onChange(setup.copy(firefox = it)) }, supportingText = "Open tabs and tab groups")
        }
        Text("Also sync", color = zen.ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        ZenListGroup {
            ZenSwitchListItem("Passwords", setup.passwords, { onChange(setup.copy(passwords = it)) })
            ZenSwitchListItem("Browsing history", setup.history, { onChange(setup.copy(history = it)) })
        }
    }
}

@Composable
internal fun PrivacySetupPage(zen: ZenColors, choice: ContentBlockingSettings, onChange: (ContentBlockingSettings) -> Unit) {
    SetupPage(zen, "Your privacy", "Choose what Haven blocks. You can change this in Settings.") {
        ZenListGroup {
            ZenSwitchListItem("Block ads", choice.ads, { onChange(choice.copy(ads = it)) })
            ZenSwitchListItem("Block trackers", choice.trackers, { onChange(choice.copy(trackers = it)) })
        }
    }
}

@Composable
internal fun AiSetupPage(zen: ZenColors) {
    val context = LocalContext.current
    val settings = remember { AiSettings(context) }
    var summarize by remember { mutableStateOf(settings.enabled(AiMode.SUMMARIZE)) }
    var ask by remember { mutableStateOf(settings.enabled(AiMode.ASK)) }
    var voice by remember { mutableStateOf(settings.voice) }
    SetupPage(zen, "AI, if you want it", "Everything starts off. Pick models and providers in Settings.") {
        ZenListGroup {
            ZenSwitchListItem("Summarize pages", summarize, { summarize = it; settings.setEnabled(AiMode.SUMMARIZE, it) }, supportingText = "Pinch a page")
            ZenSwitchListItem("Ask about a page", ask, { ask = it; settings.setEnabled(AiMode.ASK, it) })
            ZenSwitchListItem("Voice", voice, { voice = it; settings.voice = it }, supportingText = "Talk instead of typing")
        }
    }
}

@Composable
internal fun BrowserSetupPage(zen: ZenColors) {
    val context = LocalContext.current
    val isDefault by rememberIsDefaultBrowser()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {}
    SetupPage(zen, "Make it yours", "Open links from other apps straight in Haven.") {
        if (isDefault) {
            Text("Haven is your default browser.", color = zen.ink, fontSize = 17.sp)
        } else {
            ZenPrimaryButton(
                text = "Set as default browser",
                onClick = { runCatching { launcher.launch(DefaultBrowser.requestIntent(context)) } },
            )
        }
    }
}
