package era.ui.supervisions

import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel

/**
 * SharedViewModel to store and share the values needed for SupervisionsFragment.
 * Holds URL, User, and Password for WebView authentication.
 */
class SharedViewModel : ViewModel() {
    val Url = MutableLiveData<String>()
    val User = MutableLiveData<String>()
    val Password = MutableLiveData<String>()
    val clearTrigger = MutableLiveData<Boolean>(false)
}