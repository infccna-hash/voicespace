package app.voicespace.ui.session

import androidx.lifecycle.ViewModel
import app.voicespace.data.SessionManager
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class SessionViewModel @Inject constructor(private val session: SessionManager) : ViewModel() {
    val state = session.state
    fun refresh() = session.refresh()
    fun signOut() = session.signOut()
}
