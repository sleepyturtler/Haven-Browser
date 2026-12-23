package sleepy.haven.browser.ui.screens

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import sleepy.haven.browser.ui.theme.LocalZenColors
import sleepy.haven.browser.ui.theme.ZenType

private class LinkApp(val packageName: String, val label: String, val icon: ImageBitmap)

/** The big sites' own apps, asked for by name; see [appPackageFor]. */
private val SITE_APPS = mapOf(
    "reddit.com" to "com.reddit.frontpage",
    "redd.it" to "com.reddit.frontpage",
    "instagram.com" to "com.instagram.android",
    "youtube.com" to "com.google.android.youtube",
    "youtu.be" to "com.google.android.youtube",
    "x.com" to "com.twitter.android",
    "twitter.com" to "com.twitter.android",
    "tiktok.com" to "com.zhiliaoapp.musically",
    "facebook.com" to "com.facebook.katana",
    "open.spotify.com" to "com.spotify.music",
    "discord.com" to "com.discord",
    "pinterest.com" to "com.pinterest",
    "twitch.tv" to "tv.twitch.android.app",
    "trello.com" to "com.trello",
)

/**
 * The installed app, other than a browser, for a web address, or null.
 *
 * From Android 12 a plain search only finds an app the phone has verified or the
 * person has approved for that site, which is why one site's app showed up and
 * another's did not. Naming the app's package finds it either way.
 */
internal fun appPackageFor(context: Context, url: String): String? {
    if (!url.startsWith("http://") && !url.startsWith("https://")) return null
    return runCatching {
        val manager = context.packageManager
        fun view(address: String) =
            Intent(Intent.ACTION_VIEW, Uri.parse(address)).addCategory(Intent.CATEGORY_BROWSABLE)
        val host = Uri.parse(url).host.orEmpty().lowercase()
        val known = SITE_APPS.entries.firstOrNull { host == it.key || host.endsWith("." + it.key) }?.value
        if (known != null &&
            manager.queryIntentActivities(view(url).setPackage(known), PackageManager.MATCH_DEFAULT_ONLY).isNotEmpty()
        ) {
            return known
        }
        // What also opens a made-up site is a browser.
        val browsers = manager.queryIntentActivities(view("https://example.com"), PackageManager.MATCH_ALL)
            .mapTo(HashSet()) { it.activityInfo.packageName }
        manager.queryIntentActivities(view(url), PackageManager.MATCH_DEFAULT_ONLY)
            .map { it.activityInfo.packageName }
            .firstOrNull { it != context.packageName && it !in browsers }
    }.getOrNull()
}

/** Hands [url] to that app and no other. False when it would not take it. */
internal fun openInApp(context: Context, url: String, packageName: String): Boolean = runCatching {
    context.startActivity(
        Intent(Intent.ACTION_VIEW, Uri.parse(url))
            .setPackage(packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}.isSuccess

private fun appFor(context: Context, url: String): LinkApp? = runCatching {
    val name = appPackageFor(context, url) ?: return@runCatching null
    val manager = context.packageManager
    val info = manager.getApplicationInfo(name, 0)
    LinkApp(
        name,
        manager.getApplicationLabel(info).toString(),
        manager.getApplicationIcon(info).toBitmap(96, 96).asImageBitmap(),
    )
}.getOrNull()

/** "Open in Reddit", with the app's icon, when the page has an app of its own. Nothing otherwise. */
@Composable
internal fun OpenInAppCard(url: String, modifier: Modifier = Modifier, onOpened: () -> Unit) {
    val context = LocalContext.current
    val app = remember(url) { appFor(context, url) } ?: return
    val zen = LocalZenColors.current
    Surface(modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = zen.lift) {
        Row(
            Modifier
                .clickable { if (openInApp(context, url, app.packageName)) onOpened() }
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Image(app.icon, contentDescription = null, modifier = Modifier.size(32.dp))
            Text("Open in ${app.label}", style = ZenType.rounded(15, FontWeight.Medium), color = zen.ink)
        }
    }
}
