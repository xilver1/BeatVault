package com.beatvault.app

import androidx.datastore.core.DataStore
import com.beatvault.core.auth.AuthService
import com.beatvault.core.network.AppError
import com.beatvault.core.network.Outcome
import com.beatvault.core.server.ServerUrl
import com.beatvault.core.session.SessionManager
import com.beatvault.core.session.StoredSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.rules.TestWatcher
import org.junit.runner.Description

@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(val dispatcher: TestDispatcher = StandardTestDispatcher()) : TestWatcher() {
    override fun starting(description: Description) = Dispatchers.setMain(dispatcher)
    override fun finished(description: Description) = Dispatchers.resetMain()
}

class InMemoryDataStore<T>(initial: T) : DataStore<T> {
    private val state = MutableStateFlow(initial)
    override val data: Flow<T> = state
    override suspend fun updateData(transform: suspend (t: T) -> T): T =
        transform(state.value).also { state.value = it }
}

fun sessionManager(initial: StoredSession? = null, scope: CoroutineScope) =
    SessionManager(InMemoryDataStore(initial), scope)

class FakeAuthService(private val sessions: SessionManager? = null) : AuthService {
    var health: Outcome<Unit> = Outcome.Success(Unit)
    var loginResult: Outcome<StoredSession>? = null
    val checked = mutableListOf<ServerUrl>()
    val selected = mutableListOf<ServerUrl>()
    val logins = mutableListOf<Triple<ServerUrl, String, String>>()
    var loggedOut = false

    override suspend fun checkServer(server: ServerUrl): Outcome<Unit> = health.also { checked += server }
    override suspend fun selectServer(server: ServerUrl) { selected += server }
    override suspend fun login(server: ServerUrl, username: String, password: String): Outcome<StoredSession> {
        logins += Triple(server, username, password)
        val result = loginResult ?: Outcome.Failure(AppError.Unauthorized)
        if (result is Outcome.Success) sessions?.save(result.value)
        return result
    }
    override suspend fun logout() { loggedOut = true }
}
