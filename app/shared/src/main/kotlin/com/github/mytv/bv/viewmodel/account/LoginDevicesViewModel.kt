package com.github.mytv.bv.viewmodel.account

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.mytv.bv.account.AccountLogin
import com.github.mytv.bv.entity.AuthData
import com.github.mytv.bv.entity.db.UserDB
import com.github.mytv.bv.repository.AccountUnreadableException
import com.github.mytv.bv.util.fInfo
import dev.aaa1115910.biliapi.entity.login.LoginDevice
import dev.aaa1115910.biliapi.repositories.LoginRepository
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.koin.android.annotation.KoinViewModel

/** 一个账号登录过的设备 */
@KoinViewModel
class LoginDevicesViewModel(
    private val loginRepository: LoginRepository,
    private val accountLogin: AccountLogin,
) : ViewModel() {
    private val logger = KotlinLogging.logger { }

    /** null 表示还没读到 */
    var devices by mutableStateOf<List<LoginDevice>?>(null)
        private set
    var error by mutableStateOf<Throwable?>(null)
        private set
    private var job: Job? = null

    fun load(user: UserDB) {
        job?.cancel()
        devices = null
        error = null
        job = viewModelScope.launch {
            try {
                val auth = runCatching { AuthData.fromJson(user.auth) }.getOrNull()
                    ?.takeIf { it.sessData.isNotBlank() }
                    ?: throw AccountUnreadableException()
                devices = accountLogin.asGuest { loginRepository.loginDevices(auth.toCredentials()) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.fInfo { "Load login devices failed: ${e.javaClass.simpleName}" }
                error = e
            }
        }
    }
}
