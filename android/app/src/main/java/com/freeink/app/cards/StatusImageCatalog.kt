package com.freeink.app.cards

import androidx.annotation.DrawableRes
import com.freeink.app.BoardType
import com.freeink.app.R

/**
 * Bitmap status cards shipped with the app. To add another image later:
 *  1. drop the PNG into `res/drawable-nodpi/` (use the exact panel pixels);
 *  2. append one entry below.
 */
data class StatusImageCard(
    val id: String,
    val title: String,
    val board: BoardType,
    @DrawableRes val resourceId: Int,
) {
    val panelLabel: String
        get() = when (board) {
            BoardType.ZKC42V -> "4.2\""
            BoardType.ZKC21V -> "2.1\""
        }
}

object StatusImageCatalog {
    val cards: List<StatusImageCard> = listOf(
        StatusImageCard(
            id = "working",
            title = "工作中",
            board = BoardType.ZKC42V,
            resourceId = R.drawable.status_working_42,
        ),
        StatusImageCard(
            id = "toilet",
            title = "上厕所中",
            board = BoardType.ZKC21V,
            resourceId = R.drawable.status_toilet_21,
        ),
        StatusImageCard(
            id = "eating",
            title = "吃饭中",
            board = BoardType.ZKC21V,
            resourceId = R.drawable.status_eating_21,
        ),
    )
}
