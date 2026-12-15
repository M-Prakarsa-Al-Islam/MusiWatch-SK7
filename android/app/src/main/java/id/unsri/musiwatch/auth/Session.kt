package id.unsri.musiwatch.auth

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

object Session {
    private val _loggedIn = MutableStateFlow(false)
    val loggedIn: StateFlow<Boolean> = _loggedIn

    fun init(store: TokenStore) {
        _loggedIn.value = store.load() != null
    }

    fun set(value: Boolean) {
        _loggedIn.value = value
    }
}
