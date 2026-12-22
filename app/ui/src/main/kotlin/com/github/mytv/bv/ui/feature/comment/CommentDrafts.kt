package com.github.mytv.bv.ui.feature.comment

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import dev.aaa1115910.biliapi.entity.reply.Comment
import dev.aaa1115910.biliapi.entity.reply.UploadedImage
import dev.aaa1115910.biliapi.http.WriteAccount
import java.io.IOException

/** 往哪发、谁发的。[account] 是打开输入框时的账号，中途换号就不发。 */
internal data class CommentComposeTarget(
    val account: WriteAccount,
    val oid: Long,
    val type: Long,
    val replyTo: Comment? = null,
)

/** 选好的图。传过的记下结果，重发时不再传一遍。 */
internal class DraftPicture(val uri: Uri) {
    var uploaded: UploadedImage? = null
}

@Stable
internal class CommentDraftState {
    var field by mutableStateOf(TextFieldValue())
    val mentions = mutableStateMapOf<String, Long>()
    val pictures = mutableStateListOf<DraftPicture>()
    var syncToDynamic by mutableStateOf(false)

    val isEmpty: Boolean get() = this.field.text.isBlank() && pictures.isEmpty()

    /** 插到光标处，替换掉选中的文字 */
    fun insert(text: String) {
        val start = field.selection.min
        field = TextFieldValue(
            text = field.text.replaceRange(start, field.selection.max, text),
            selection = TextRange(start + text.length),
        )
    }
}

/** 草稿按账号、评论区、回复对象分开放，App 没退出就一直在。 */
internal object CommentDrafts {
    private data class Key(val mid: Long, val oid: Long, val type: Long, val replyTo: Long)

    private val drafts = HashMap<Key, CommentDraftState>()

    private fun key(target: CommentComposeTarget) =
        Key(target.account.mid, target.oid, target.type, target.replyTo?.rpid ?: 0L)

    fun of(target: CommentComposeTarget): CommentDraftState = drafts.getOrPut(key(target)) { CommentDraftState() }

    fun clear(target: CommentComposeTarget) {
        drafts.remove(key(target))
    }
}

internal class PickedImage(val bytes: ByteArray, val mimeType: String, val name: String) {
    /** jpeg / png / gif / webp */
    val format: String get() = mimeType.substringAfter('/')
}

/** 读出选中的图。在 IO 线程调用。 */
internal fun Context.readPickedImage(uri: Uri, maxBytes: Long): PickedImage {
    val mime = contentResolver.getType(uri) ?: "image/jpeg"
    var name = "image.${mime.substringAfter('/')}"
    var size = -1L
    runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    cursor.getString(0)?.takeIf { it.isNotBlank() }?.let { name = it }
                    if (!cursor.isNull(1)) size = cursor.getLong(1)
                }
            }
    }
    val limit = "图片不能超过 ${maxBytes / 1024 / 1024} MB"
    if (size > maxBytes) throw IOException(limit)
    val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
        ?: throw IOException("图片读不出来，请重新选一张")
    if (bytes.size > maxBytes) throw IOException(limit)
    return PickedImage(bytes, mime, name)
}
