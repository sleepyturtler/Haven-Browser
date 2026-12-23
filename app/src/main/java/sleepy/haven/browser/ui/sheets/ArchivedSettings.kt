package sleepy.haven.browser.ui.sheets

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import sleepy.haven.browser.R
import sleepy.haven.browser.data.ArchivedPage
import sleepy.haven.browser.data.ArchivedPagesStore
import sleepy.haven.browser.ui.components.Favicon
import sleepy.haven.browser.ui.theme.LocalZenColors
import sleepy.haven.browser.ui.theme.ZenType

/** Cards per row in the archive. */
private const val ARCHIVE_COLUMNS = 2

/** The widest a preview is ever drawn, in pixels; larger pictures are read at a smaller size. */
private const val PREVIEW_DECODE_WIDTH = 520

/**
 * The Archived sub-screen: pages nobody touched for the chosen time, each a
 * card with its picture, name and address. Tapping a card brings the page back
 * as an open page; the small cross deletes it for good. [onUnarchive] gets the
 * page already taken out of the archive and opens it.
 */
@Composable
internal fun SettingsArchivedBody(onUnarchive: (ArchivedPage) -> Unit) {
    val context = LocalContext.current
    val store = remember { ArchivedPagesStore.shared(context) }
    val pages by store.pages.collectAsState()

    // A page that went past its month while the screen was away is gone before it is drawn.
    LaunchedEffect(Unit) { store.purgeExpired() }

    val zen = LocalZenColors.current
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(
            text = stringResource(R.string.settings_archived_explainer),
            style = MaterialTheme.typography.bodyMedium,
            color = zen.ink.copy(alpha = 0.6f),
            modifier = Modifier.padding(horizontal = 4.dp),
        )

        if (pages.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.settings_archived_empty),
                    style = MaterialTheme.typography.bodyLarge,
                    color = zen.ink.copy(alpha = 0.5f),
                )
            }
        } else {
            // Two cards a row. The sheet scrolls as one page, so the rows are
            // plain rows rather than a lazy grid, which cannot sit inside it.
            pages.chunked(ARCHIVE_COLUMNS).forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    row.forEach { page ->
                        key(page.id) {
                            ArchivedCard(
                                page = page,
                                previewFile = store.previewFile(page.id),
                                daysLeft = store.daysLeft(page),
                                onOpen = { store.unarchive(page.id)?.let(onUnarchive) },
                                onDelete = { store.remove(page.id) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    // A lone card in the last row keeps its width.
                    repeat(ARCHIVE_COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun ArchivedCard(
    page: ArchivedPage,
    previewFile: File,
    daysLeft: Int,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val zen = LocalZenColors.current
    val preview = rememberArchivedPreview(previewFile, page.hasPreview)
    val deleteLabel = stringResource(R.string.settings_archived_delete)

    Surface(
        onClick = onOpen,
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        color = zen.lift,
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.92f)
                    .background(zen.ink.copy(alpha = 0.06f)),
                contentAlignment = Alignment.Center,
            ) {
                if (preview != null) {
                    // The top of the page is what identifies it.
                    Image(
                        bitmap = preview,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        alignment = Alignment.TopCenter,
                        modifier = Modifier.fillMaxWidth().aspectRatio(0.92f),
                    )
                } else {
                    Favicon(urlString = page.url, size = 36.dp)
                }

                // The small cross: delete for good, without opening the page.
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.5f))
                        .clickable(onClick = onDelete)
                        .semantics { contentDescription = deleteLabel },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }

            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.Top) {
                    Favicon(urlString = page.url, size = 14.dp, modifier = Modifier.padding(top = 2.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = page.title.ifBlank { page.url.displayAddress() },
                        style = ZenType.rounded(13, FontWeight.SemiBold),
                        color = zen.ink,
                        maxLines = 2,
                        // Two lines always, so the cards in a row end at the same height.
                        minLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = page.url.displayAddress(),
                    style = ZenType.rounded(11, FontWeight.Normal),
                    color = zen.ink.copy(alpha = 0.5f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
                Text(
                    text = if (daysLeft <= 1) {
                        stringResource(R.string.settings_archived_deletes_soon)
                    } else {
                        stringResource(R.string.settings_archived_deletes_in, daysLeft)
                    },
                    style = ZenType.rounded(10, FontWeight.Medium),
                    color = zen.ink.copy(alpha = 0.38f),
                    maxLines = 1,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

/** An address without its scheme and `www.`, for one line under a name. */
private fun String.displayAddress(): String =
    substringAfter("://").removePrefix("www.").trimEnd('/')

/**
 * Reads an archived page's picture off the main thread, at the size a card
 * draws it: a card does not need a full-screen picture in memory.
 */
@Composable
private fun rememberArchivedPreview(file: File, hasPreview: Boolean): ImageBitmap? {
    var image by remember(file.path) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(file.path, hasPreview) {
        if (!hasPreview) return@LaunchedEffect
        image = withContext(Dispatchers.IO) { decodePreview(file) }
    }
    return image
}

private fun decodePreview(file: File): ImageBitmap? {
    if (!file.exists()) return null
    return runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= PREVIEW_DECODE_WIDTH) sample *= 2
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            // Pictures are opaque: 565 needs half the memory at the same size.
            inPreferredConfig = android.graphics.Bitmap.Config.RGB_565
        }
        BitmapFactory.decodeFile(file.path, options)?.asImageBitmap()
    }.getOrNull()
}
