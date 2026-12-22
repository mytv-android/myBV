package com.github.mytv.bv.harness

import com.github.mytv.bv.BVApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import org.koin.core.annotation.Single
import java.io.File

/** 会话只存本机私有目录；不进入 Room、备份或日志。损坏文件会保留为 .broken 供排查。 */
@Single
class HarnessSessionStore {
    companion object {
        private const val MAX_SESSIONS = 30
        private const val MAX_TURNS_PER_SESSION = 120
    }

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = false }
    private val lock = Mutex()
    private val file: File get() = File(BVApp.context.filesDir, "myharness/sessions.json")

    suspend fun load(): List<HarnessSession> = withContext(Dispatchers.IO) {
        lock.withLock { readLocked() }.sessions
    }

    suspend fun save(session: HarnessSession) = withContext(Dispatchers.IO) {
        lock.withLock {
            val compact = session.copy(turns = session.turns.takeLast(MAX_TURNS_PER_SESSION))
            val sessions = (readLocked().sessions.filterNot { it.id == session.id } + compact)
                .sortedByDescending { it.updatedAt }
                .take(MAX_SESSIONS)
            writeLocked(HarnessSessionArchive(sessions = sessions))
        }
        Unit
    }

    suspend fun delete(id: String) = withContext(Dispatchers.IO) {
        lock.withLock {
            val current = readLocked()
            writeLocked(current.copy(sessions = current.sessions.filterNot { it.id == id }))
        }
        Unit
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        lock.withLock { File(BVApp.context.filesDir, "myharness").deleteRecursively() }
        Unit
    }

    private fun readLocked(): HarnessSessionArchive {
        val source = file
        if (!source.isFile) return HarnessSessionArchive()
        return runCatching {
            json.decodeFromString(HarnessSessionArchive.serializer(), source.readText())
        }.getOrElse {
            runCatching { source.copyTo(File(source.parentFile, "sessions.broken"), overwrite = true) }
            HarnessSessionArchive()
        }
    }

    private fun writeLocked(archive: HarnessSessionArchive) {
        val target = file
        target.parentFile?.mkdirs()
        val temp = File(target.parentFile, "sessions.tmp")
        temp.writeText(json.encodeToString(HarnessSessionArchive.serializer(), archive))
        if (!temp.renameTo(target)) {
            target.writeText(temp.readText())
            temp.delete()
        }
    }
}
