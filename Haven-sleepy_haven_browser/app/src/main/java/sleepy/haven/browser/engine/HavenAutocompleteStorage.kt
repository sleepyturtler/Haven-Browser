package sleepy.haven.browser.engine

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.mozilla.geckoview.Autocomplete
import org.mozilla.geckoview.GeckoResult
import sleepy.haven.browser.data.LoginInput
import sleepy.haven.browser.data.LoginStore
import sleepy.haven.browser.sync.LoginRecord

/**
 * Gecko's login manager, backed by [LoginStore]. Fetches answer from memory on
 * the UI thread; saves and use counts write to disk off it.
 */
class HavenAutocompleteStorage(context: Context) : Autocomplete.StorageDelegate {
    private val app = context.applicationContext
    private val store get() = LoginStore.shared(app)
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onLoginFetch(domain: String): GeckoResult<Array<Autocomplete.LoginEntry>>? =
        GeckoResult.fromValue(store.forDomain(domain).map { it.toEntry() }.toTypedArray())

    override fun onLoginFetch(): GeckoResult<Array<Autocomplete.LoginEntry>>? =
        GeckoResult.fromValue(store.logins.value.map { it.toEntry() }.toTypedArray())

    override fun onLoginSave(login: Autocomplete.LoginEntry) {
        io.launch {
            runCatching {
                val guid = login.guid
                if (guid != null && store.find(guid) != null) {
                    store.update(guid, login.username, login.password)
                } else {
                    store.save(
                        LoginInput(
                            origin = login.origin,
                            formSubmitUrl = login.formActionOrigin,
                            httpRealm = login.httpRealm,
                            username = login.username,
                            password = login.password,
                        ),
                    )
                }
            }
        }
    }

    override fun onLoginUsed(login: Autocomplete.LoginEntry, usedFields: Int) {
        val guid = login.guid ?: return
        io.launch { runCatching { store.markUsed(guid) } }
    }

    private fun LoginRecord.toEntry(): Autocomplete.LoginEntry = Autocomplete.LoginEntry.Builder()
        .guid(guid)
        .origin(origin)
        .formActionOrigin(formSubmitUrl)
        .httpRealm(httpRealm)
        .username(username)
        .password(password)
        .build()
}
