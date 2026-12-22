package com.github.mytv.bv.viewmodel.message

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.aaa1115910.biliapi.entity.message.MessageUnread
import dev.aaa1115910.biliapi.repositories.MessageRepository
import com.github.mytv.bv.util.fWarn
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.annotation.KoinViewModel

/**
 * 消息未读数，给「我的」页角标用。数字存在仓库里全 App 共用，消息页看过之后这里会跟着变；
 * 进页面和回到前台时调 [refresh]。
 */
@KoinViewModel
class MessageUnreadViewModel(private val repository: MessageRepository) : ViewModel() {
    private val logger = KotlinLogging.logger { }

    val unread: StateFlow<MessageUnread> = repository.unread

    /** 失败时保留原来的数字，不打扰用户 */
    fun refresh() {
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { repository.refreshUnread() } }.onFailure {
                if (it is CancellationException) throw it
                logger.fWarn { "Refresh unread failed: ${it.localizedMessage}" }
            }
        }
    }
}
