package sleepy.haven.browser.ui.screens

import sleepy.haven.browser.sync.ZenSpaces

/**
 * Two spaces share one pinned essentials grid exactly when their effective tab
 * lists match: same-container spaces in container-specific mode, any two
 * spaces in shared mode.
 */
internal fun essentialsGridsMatch(
    a: List<ZenSpaces.ZenTab>,
    b: List<ZenSpaces.ZenTab>,
): Boolean = a.size == b.size && a.indices.all { a[it].id == b[it].id }
