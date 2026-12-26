package sleepy.haven.browser.data

/** A tab, folder or split dragged to a new place. [section] is the destination's ids, [id] included. */
data class NodeMove(
    val id: String,
    val spaceId: String,
    val folderId: String?,
    val pinned: Boolean,
    val section: List<String>,
    val index: Int,
)
