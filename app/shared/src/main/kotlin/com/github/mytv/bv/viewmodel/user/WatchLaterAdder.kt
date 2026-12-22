package com.github.mytv.bv.viewmodel.user

import com.github.mytv.bv.tv.TvLauncherPublisher
import com.github.mytv.bv.util.WidgetSignals
import dev.aaa1115910.biliapi.http.WriteAccount
import dev.aaa1115910.biliapi.http.entity.BiliApiException
import dev.aaa1115910.biliapi.http.entity.BiliErrorKind
import dev.aaa1115910.biliapi.repositories.ToViewLibraryRepository
import kotlinx.coroutines.CancellationException
import org.koin.core.annotation.Single

/** 一次做几件事的结果。[error] 是第一个失败的原因 */
class BatchResult(val done: Int, val failed: Int, val error: Throwable?)

/** 几个视频一起加到稍后再看：接口一次只收一个，逐个加，分别数成功和失败。 */
@Single
class WatchLaterAdder(
    private val repository: ToViewLibraryRepository,
    private val tvPublisher: TvLauncherPublisher,
) {
    suspend fun add(account: WriteAccount, aids: List<Long>): BatchResult {
        var done = 0
        var error: Throwable? = null
        for (aid in aids) {
            try {
                repository.add(aid, account)
                done++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = error ?: e
                // 掉线、限流时后面的也不会成功，不接着发
                if (e !is BiliApiException || e.kind in stopKinds) break
            }
        }
        if (done > 0) notifyChanged()
        return BatchResult(done, aids.size - done, error)
    }

    /** 稍后再看变了：刷新桌面小组件和电视桌面频道 */
    suspend fun notifyChanged() {
        WidgetSignals.notifyChanged()
        runCatching { tvPublisher.syncToView(force = true) }
    }

    private companion object {
        val stopKinds = setOf(
            BiliErrorKind.NotLoggedIn,
            BiliErrorKind.RateLimited,
            BiliErrorKind.Network,
            BiliErrorKind.Captcha,
            BiliErrorKind.Unknown,
        )
    }
}
