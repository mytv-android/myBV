package com.github.mytv.bv.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.github.mytv.bv.entity.db.UserDB
import kotlinx.coroutines.flow.Flow

@Dao
interface UserDao {
    @Query("SELECT * FROM user")
    suspend fun getAll(): List<UserDB>

    @Query("SELECT * FROM user")
    fun observeAll(): Flow<List<UserDB>>

    @Query("SELECT * FROM user WHERE uid = :uid LIMIT 1")
    suspend fun findUserByUid(uid: Long): UserDB?

    @Insert
    suspend fun insert(vararg userDB: UserDB)

    @Delete
    suspend fun delete(vararg userDB: UserDB)

    @Update
    suspend fun update(userDB: UserDB)

    // 下面几个只改自己那一列：续期、改锁、更新头像可能同时发生，整行写回会互相覆盖

    @Query("UPDATE user SET auth = :auth WHERE uid = :uid")
    suspend fun updateAuth(uid: Long, auth: String)

    @Query("UPDATE user SET lock = :lock WHERE uid = :uid")
    suspend fun updateLock(uid: Long, lock: String)

    @Query("UPDATE user SET lock = :newLock WHERE uid = :uid AND lock = :oldLock")
    suspend fun replaceLock(uid: Long, oldLock: String, newLock: String)

    @Query("UPDATE user SET username = :username, avatar = :avatar, vip = :vip WHERE uid = :uid")
    suspend fun updateProfile(uid: Long, username: String, avatar: String, vip: Int)

    @Query("UPDATE user SET expired = :expired WHERE uid = :uid")
    suspend fun updateExpired(uid: Long, expired: Boolean)

    @Query("DELETE FROM user WHERE uid = :uid")
    suspend fun deleteByUid(uid: Long)
}
