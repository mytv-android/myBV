package com.github.mytv.bv.entity.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * @param auth [com.github.mytv.bv.entity.AuthData] 的存储文本，Keystore 可用时是密文
 * @param lock 用户锁，格式见 [com.github.mytv.bv.security.LockHasher]；空串表示没上锁
 * @param vip 大会员类型：0 不是，1 月度，2 年度
 * @param expired 登录已失效，要重新登录；账号记录和用户锁仍然保留
 */
@Entity(tableName = "user")
data class UserDB(
    @PrimaryKey(autoGenerate = true) val id: Int? = null,
    @ColumnInfo(name = "uid") val uid: Long,
    @ColumnInfo(name = "username") var username: String,
    @ColumnInfo(name = "avatar") var avatar: String,
    @ColumnInfo(name = "auth") var auth: String,
    @ColumnInfo(name = "lock", defaultValue = "") var lock: String = "",
    @ColumnInfo(name = "vip", defaultValue = "0") val vip: Int = 0,
    @ColumnInfo(name = "expired", defaultValue = "0") val expired: Boolean = false,
) {
    /** 凭证和锁不进日志 */
    override fun toString(): String = "UserDB(id=$id, uid=$uid, expired=$expired)"
}
