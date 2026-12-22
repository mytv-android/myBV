package dev.aaa1115910.biliapi.repositories

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AccountRoleScopeTest {
    private val alt = RequestIdentity("alt", "altJct", "altMd5", "altSid", "altToken", 2L)

    private fun repository() = AuthRepository().apply {
        sessionData = "main"
        mid = 1L
        accessToken = "mainToken"
        roleIdentity = { role ->
            when (role) {
                AccountRole.Record -> null
                AccountRole.Recommend -> RequestIdentity.Guest
                AccountRole.Play -> alt
            }
        }
    }

    @Test
    fun `role without its own account follows the current one`() = runBlocking {
        val auth = repository()
        assertEquals("main", auth.withRole(AccountRole.Record) { auth.sessionData })
    }

    @Test
    fun `guest role reads empty credentials`() = runBlocking {
        val auth = repository()
        auth.withRole(AccountRole.Recommend) {
            assertTrue(auth.isGuest)
            assertEquals(0L, auth.mid)
        }
        assertEquals("main", auth.sessionData)
    }

    @Test
    fun `identity follows dispatcher switches and child coroutines`() = runBlocking {
        val auth = repository()
        auth.withRole(AccountRole.Play) {
            assertEquals("alt", withContext(Dispatchers.IO) { auth.sessionData })
            withContext(Dispatchers.Default) {
                assertEquals(2L, async { auth.mid }.await())
            }
        }
        assertEquals(1L, auth.mid)
    }

    @Test
    fun `outer identity wins over nested roles`() = runBlocking {
        val auth = repository()
        auth.withIdentity(alt) {
            assertEquals("alt", auth.withRole(AccountRole.Recommend) { auth.sessionData })
        }
    }

    @Test
    fun `writes inside a scope still go to the main account`() = runBlocking {
        val auth = repository()
        auth.withIdentity(alt) { auth.sessionData = "renewed" }
        assertEquals("renewed", auth.sessionData)
    }
}
