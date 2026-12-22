package com.github.mytv.bv.account

import com.github.mytv.bv.backup.WebDavStore
import com.github.mytv.bv.puremode.PureModeRepository
import com.github.mytv.bv.repository.UserRepository
import com.github.mytv.bv.security.LockHasher
import com.github.mytv.bv.util.AppScope
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.core.annotation.Single
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * 启动后把旧版本存下的明文换掉：登录凭证加密，用户锁改成哈希。
 * 任何一步失败都不影响使用，下次启动再试。
 */
@Single(createdAtStart = true)
class AccountStarter : KoinComponent {
    private val logger = KotlinLogging.logger { }
    private val userRepository: UserRepository by inject()
    private val pureMode: PureModeRepository by inject()

    init {
        AppScope.launch(Dispatchers.Default) {
            // 让出启动阶段：首屏先出来，哈希和 Keystore 都比较慢
            delay(START_DELAY_MS)
            runCatching { hashLocks() }
                .onFailure { logger.warn { "Hash user locks failed: ${it.javaClass.simpleName}" } }
            runCatching {
                userRepository.sealStoredCredentials()
                WebDavStore.sealStored()
            }
                .onFailure { logger.warn { "Seal credentials failed: ${it.javaClass.simpleName}" } }
        }
    }

    private suspend fun hashLocks() {
        // 纯净模式的密码要和守护账号的锁保持同一份文本，它靠相等判断锁有没有改过
        val guard = pureMode.guardLock
        val hashedGuard = guard.takeIf { it.isNotBlank() && !LockHasher.isHashed(it) }
            ?.let { LockHasher.hash(it) }
        userRepository.allUsers()
            .filter { it.lock.isNotBlank() && !LockHasher.isHashed(it.lock) }
            .forEach { user ->
                val hashed = hashedGuard
                    ?.takeIf { user.uid == pureMode.guardUid && user.lock == guard }
                    ?: LockHasher.hash(user.lock)
                userRepository.replaceLock(user.uid, oldLock = user.lock, newLock = hashed)
            }
        hashedGuard?.let { pureMode.onGuardLockChanged(oldLock = guard, newLock = it) }
    }

    private companion object {
        const val START_DELAY_MS = 5_000L
    }
}
