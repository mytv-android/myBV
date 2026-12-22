package com.github.mytv.bv.offline

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Dao
interface OfflineDao {
    @Query("SELECT * FROM offline_group WHERE owner_mid = :mid ORDER BY created_at DESC")
    fun observeGroups(mid: Long): Flow<List<OfflineGroup>>

    @Query("SELECT * FROM offline_item WHERE owner_mid = :mid ORDER BY sort_index, id")
    fun observeItems(mid: Long): Flow<List<OfflineItem>>

    @Query("SELECT * FROM offline_group WHERE id = :id")
    suspend fun group(id: String): OfflineGroup?

    @Query("SELECT * FROM offline_item WHERE id = :id")
    suspend fun item(id: Long): OfflineItem?

    @Query("SELECT * FROM offline_item WHERE id IN (:ids)")
    suspend fun items(ids: List<Long>): List<OfflineItem>

    @Query("SELECT * FROM offline_item WHERE group_id = :groupId ORDER BY sort_index, id")
    suspend fun itemsOfGroup(groupId: String): List<OfflineItem>

    @Query("SELECT * FROM offline_item WHERE owner_mid = :mid AND state = 'Queued' ORDER BY created_at, sort_index, id")
    suspend fun queued(mid: Long): List<OfflineItem>

    @Query("SELECT COUNT(*) FROM offline_item WHERE owner_mid = :mid AND state IN ('Queued', 'Downloading')")
    fun observePending(mid: Long): Flow<Int>

    /** 存过东西的存储（全部账号），拔掉的 U 盘也在里面 */
    @Query("SELECT DISTINCT volume_id FROM offline_item")
    suspend fun usedVolumes(): List<String>

    @Query("SELECT cid FROM offline_item WHERE owner_mid = :mid")
    suspend fun cidsOf(mid: Long): List<Long>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertGroup(group: OfflineGroup): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertItems(items: List<OfflineItem>): List<Long>

    /** 上次进程被杀时正在下的，重新排队 */
    @Query("UPDATE offline_item SET state = 'Queued' WHERE state = 'Downloading'")
    suspend fun requeueInterrupted()

    @Query("UPDATE offline_item SET state = 'Downloading', error = 'None', error_detail = '' WHERE id = :id AND state = 'Queued'")
    suspend fun setDownloading(id: Long): Int

    /** 下到一半停下来（断网、换号），重新排队 */
    @Query("UPDATE offline_item SET state = 'Queued' WHERE id = :id AND state = 'Downloading'")
    suspend fun requeue(id: Long)

    /** [error] 是 [OfflineError] 的名字 */
    @Query("UPDATE offline_item SET state = 'Failed', error = :error, error_detail = :detail WHERE id = :id")
    suspend fun setFailed(id: Long, error: String, detail: String)

    @Query("UPDATE offline_item SET state = 'Paused' WHERE id IN (:ids) AND state IN ('Queued', 'Downloading')")
    suspend fun pause(ids: List<Long>)

    /** 继续和重试：回到队列里 */
    @Query("UPDATE offline_item SET state = 'Queued', error = 'None', error_detail = '' WHERE id IN (:ids) AND state IN ('Paused', 'Failed')")
    suspend fun resume(ids: List<Long>)

    @Query(
        "UPDATE offline_item SET quality = :quality, audio = :audio, codec = :codec, width = :width, height = :height, " +
            "video_key = :videoKey, audio_key = :audioKey, video_size = :videoSize, audio_size = :audioSize, " +
            "duration_ms = CASE WHEN duration_ms > 0 THEN duration_ms ELSE :durationMs END WHERE id = :id"
    )
    suspend fun setStreams(
        id: Long,
        quality: Int,
        audio: Int,
        codec: Int,
        width: Int,
        height: Int,
        videoKey: String,
        audioKey: String,
        videoSize: Long,
        audioSize: Long,
        durationMs: Long,
    )

    @Query("UPDATE offline_item SET done_size = :done WHERE id = :id")
    suspend fun setDone(id: Long, done: Long)

    @Query("UPDATE offline_item SET state = 'Completed', error = 'None', error_detail = '', done_size = video_size + audio_size, completed_at = :at WHERE id = :id")
    suspend fun setCompleted(id: Long, at: Long)

    @Query("UPDATE offline_item SET extras_at = :at WHERE id = :id")
    suspend fun setExtrasAt(id: Long, at: Long)

    @Query("UPDATE offline_item SET volume_id = :volumeId WHERE id = :id")
    suspend fun setVolume(id: Long, volumeId: String)

    @Query("UPDATE offline_item SET allow_metered = 1 WHERE id IN (:ids)")
    suspend fun allowMetered(ids: List<Long>)

    @Query("UPDATE offline_item SET position_ms = :positionMs, finished = :finished, last_play_at = :at WHERE id = :id")
    suspend fun setPlayed(id: Long, positionMs: Long, finished: Boolean, at: Long)

    @Query("DELETE FROM offline_item WHERE id IN (:ids)")
    suspend fun deleteItems(ids: List<Long>)

    @Query("DELETE FROM offline_group WHERE id NOT IN (SELECT DISTINCT group_id FROM offline_item)")
    suspend fun deleteEmptyGroups()
}

/** 离线缓存自己的库，和 AppDatabase 互不影响。 */
@Database(entities = [OfflineGroup::class, OfflineItem::class], version = 1, exportSchema = true)
abstract class OfflineDatabase : RoomDatabase() {
    abstract fun offlineDao(): OfflineDao

    companion object {
        @Volatile
        private var instance: OfflineDatabase? = null

        fun get(context: Context): OfflineDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                OfflineDatabase::class.java,
                "OfflineDatabase.db",
            ).build().also { instance = it }
        }
    }
}
