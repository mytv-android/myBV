package com.github.mytv.bv.offline

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class OfflineGroupKind { Video, UgcSeason, Pgc }

enum class OfflineState { Queued, Downloading, Paused, Completed, Failed }

/** 失败原因；[Preview]、[Region]、[Encrypted] 重试也没用，界面分别写明。 */
enum class OfflineError {
    None,

    /** 只有试看片段 */
    Preview,

    /** 地区限制 */
    Region,

    /** 加密内容 */
    Encrypted,

    /** 空间不足，缺多少写在 errorDetail（字节） */
    NoSpace,

    /** 播放地址取了两次都打不开 */
    Address,
    Network,

    /** 存储读写失败 */
    Storage,

    /** 文件丢失 */
    Missing,
    Unknown,
}

/** 一个作品：稿件、合集或剧集。 */
@Entity(tableName = "offline_group", indices = [Index("owner_mid")])
data class OfflineGroup(
    /** `<账号>:<类型>:<aid 或 season_id>`，见 [OfflineGroup.idOf] */
    @PrimaryKey val id: String,
    @ColumnInfo(name = "owner_mid") val ownerMid: Long,
    val kind: OfflineGroupKind,
    val title: String,
    val cover: String,
    val author: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
) {
    companion object {
        fun idOf(ownerMid: Long, kind: OfflineGroupKind, key: Long): String {
            val type = when (kind) {
                OfflineGroupKind.Video -> "av"
                OfflineGroupKind.UgcSeason -> "ugc"
                OfflineGroupKind.Pgc -> "ss"
            }
            return "$ownerMid:$type:$key"
        }
    }
}

/** 一个缓存条目（一个 P / 一集）。同一账号下同一个 cid 只存一份。 */
@Entity(
    tableName = "offline_item",
    indices = [Index("group_id"), Index(value = ["owner_mid", "cid"], unique = true)],
)
data class OfflineItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    /** 所属账号，0 = 没登录时缓存的 */
    @ColumnInfo(name = "owner_mid") val ownerMid: Long,
    @ColumnInfo(name = "group_id") val groupId: String,
    val aid: Long,
    val cid: Long,
    val epid: Int,
    @ColumnInfo(name = "season_id") val seasonId: Int,
    @ColumnInfo(name = "sub_type") val subType: Int,
    /** ProxyArea 的序号，港台番剧要按播放时的区域取地址 */
    @ColumnInfo(name = "proxy_area") val proxyArea: Int,
    val title: String,
    val label: String,
    val cover: String,
    /** 在作品里的顺序 */
    @ColumnInfo(name = "sort_index") val sortIndex: Int,
    @ColumnInfo(name = "duration_ms") val durationMs: Long,

    /** 选的清晰度 / 音质 / 编码；片源没有时下载时会退一档，并改写成实际的 */
    val quality: Int,
    val audio: Int,
    /** VideoCodec 的序号 */
    val codec: Int,
    val width: Int = 0,
    val height: Int = 0,

    val state: OfflineState = OfflineState.Queued,
    val error: OfflineError = OfflineError.None,
    @ColumnInfo(name = "error_detail") val errorDetail: String = "",
    /** 选集时估的大小，下载开始后以实际大小为准 */
    @ColumnInfo(name = "estimated_size") val estimatedSize: Long = 0L,
    @ColumnInfo(name = "video_size") val videoSize: Long = 0L,
    @ColumnInfo(name = "audio_size") val audioSize: Long = 0L,
    /** 已下载的字节数（视频 + 音频） */
    @ColumnInfo(name = "done_size") val doneSize: Long = 0L,
    /** 流的身份（地址里的文件名），续传前核对，不一致就从头下 */
    @ColumnInfo(name = "video_key") val videoKey: String = "",
    @ColumnInfo(name = "audio_key") val audioKey: String = "",

    @ColumnInfo(name = "volume_id") val volumeId: String,
    @ColumnInfo(name = "with_extras") val withExtras: Boolean,
    /** 用户同意过这一条用流量下载 */
    @ColumnInfo(name = "allow_metered") val allowMetered: Boolean,

    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "completed_at") val completedAt: Long = 0L,
    @ColumnInfo(name = "extras_at") val extrasAt: Long = 0L,

    @ColumnInfo(name = "position_ms") val positionMs: Long = 0L,
    val finished: Boolean = false,
    @ColumnInfo(name = "last_play_at") val lastPlayAt: Long = 0L,
) {
    val completed: Boolean get() = state == OfflineState.Completed

    /** 总大小；还没开始下载时是估算值 */
    val totalSize: Long get() = (videoSize + audioSize).takeIf { it > 0L } ?: estimatedSize

    val hasAudio: Boolean get() = audioSize > 0L
}
