package sleepy.haven.browser.engine.ext

import android.content.Context
import android.graphics.Bitmap
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import sleepy.haven.browser.engine.GeckoPage
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController

/** An extension the user added, as the Extensions page lists it. */
data class InstalledExtension(
    val id: String,
    val name: String,
    val description: String,
    val version: String,
    val enabled: Boolean,
    val allowedInPrivate: Boolean,
)

/**
 * An install waiting for the user's answer: what the extension is, and what it
 * asks to be allowed to do. The Extensions page shows it as a dialog and calls
 * [decide].
 */
class PendingInstall(
    val name: String,
    val permissions: List<String>,
    val origins: List<String>,
    private val answer: (allow: Boolean, allowInPrivate: Boolean) -> Unit,
) {
    fun decide(allow: Boolean, allowInPrivate: Boolean = false) = answer(allow, allowInPrivate)
}

/** An extension's toolbar button, as the page menu shows it. */
data class ExtensionActionInfo(
    val extensionId: String,
    val title: String,
    /** The small text on the button, such as a count; null for none. */
    val badge: String?,
    val enabled: Boolean,
    val icon: Bitmap?,
)

/**
 * Extension support on GeckoView: list, add, switch on and off, remove, and
 * show the buttons and popups extensions ask for.
 *
 * Extensions that work on pages (content blockers, dark mode, userscripts)
 * run as they do in Firefox. An extension's button is listed in [actions] and
 * pressed with [click]; a popup it opens is in [popup]. Only an extension's
 * default button is followed: a per-tab change (a count that differs by page)
 * is not shown.
 *
 * Everything that touches the GeckoView extension API is in this file and in
 * [HavenCore], so a change in a GeckoView release stays in two places.
 */
object HavenExtensions {
    private val _installed = MutableStateFlow<List<InstalledExtension>>(emptyList())

    private val _installing = MutableStateFlow(false)

    /** True from tapping Add until Gecko has finished or failed. */
    val installing: StateFlow<Boolean> = _installing

    /** The user's extensions, not Haven's own. */
    val installed: StateFlow<List<InstalledExtension>> = _installed

    private val _pending = MutableStateFlow<PendingInstall?>(null)

    /** An install asking for permission, or null. */
    val pending: StateFlow<PendingInstall?> = _pending

    /** The last install or removal that failed, in words, until the next action. */
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    private val handles = ConcurrentHashMap<String, WebExtension>()

    private val actionHandles = ConcurrentHashMap<String, WebExtension.Action>()
    private val actionIcons = ConcurrentHashMap<String, Bitmap>()

    private val _actions = MutableStateFlow<List<ExtensionActionInfo>>(emptyList())

    /** The buttons of the extensions that have one, in the order of their names. */
    val actions: StateFlow<List<ExtensionActionInfo>> = _actions

    private val _popup = MutableStateFlow<GeckoPage?>(null)

    /** The popup an extension opened, or null. The screen shows it and calls [closePopup]. */
    val popup: StateFlow<GeckoPage?> = _popup

    private val actionDelegate = object : WebExtension.ActionDelegate {
        override fun onBrowserAction(extension: WebExtension, session: GeckoSession?, action: WebExtension.Action) {
            // A change for one tab only is not followed; the default button is.
            if (session != null) return
            actionHandles[extension.id] = action
            action.icon?.getBitmap(ICON_SIZE_PX)?.accept(
                { bitmap ->
                    if (bitmap != null) actionIcons[extension.id] = bitmap
                    publishActions()
                },
                { },
            )
            publishActions()
        }

        override fun onOpenPopup(extension: WebExtension, action: WebExtension.Action): GeckoResult<GeckoSession>? {
            // Gecko opens the popup's session itself, as it does for a window a page opens.
            val page = GeckoPage(isPrivate = false, isPopup = true)
            _popup.value?.close()
            _popup.value = page
            return GeckoResult.fromValue(page.session)
        }
    }

    private fun publishActions() {
        val names = handles.mapValues { (_, ext) -> ext.metaData?.name ?: ext.id }
        _actions.value = actionHandles
            .filterKeys { id -> handles[id]?.let { it.metaData?.enabled != false } == true }
            .map { (id, action) ->
                ExtensionActionInfo(
                    extensionId = id,
                    title = action.title?.takeIf { it.isNotBlank() } ?: names[id].orEmpty(),
                    badge = action.badgeText?.takeIf { it.isNotBlank() },
                    enabled = action.enabled ?: true,
                    icon = actionIcons[id],
                )
            }
            .sortedBy { it.title.lowercase() }
    }

    /** Presses an extension's button: its own handler runs, or its popup opens. */
    fun click(extensionId: String) {
        actionHandles[extensionId]?.click()
    }

    fun closePopup() {
        _popup.value?.close()
        _popup.value = null
    }

    @Volatile
    private var runtime: GeckoRuntime? = null

    /** Called once when the runtime starts: hooks the install question and reads the list. */
    fun bind(runtime: GeckoRuntime, @Suppress("UNUSED_PARAMETER") app: Context) {
        this.runtime = runtime
        runtime.webExtensionController.promptDelegate = object : WebExtensionController.PromptDelegate {
            // GeckoView changes this signature between releases (the data collection
            // list and the private browsing answer were added in 2024-2025). If a
            // newer or older GeckoView refuses to compile it, this is the one place.
            override fun onInstallPromptRequest(
                extension: WebExtension,
                permissions: Array<String>,
                origins: Array<String>,
                dataCollectionPermissions: Array<String>,
            ): GeckoResult<WebExtension.PermissionPromptResponse>? {
                val result = GeckoResult<WebExtension.PermissionPromptResponse>()
                _pending.value = PendingInstall(
                    name = extension.metaData?.name ?: extension.id,
                    permissions = permissions.toList(),
                    origins = origins.toList(),
                ) { allow, allowInPrivate ->
                    _pending.value = null
                    result.complete(WebExtension.PermissionPromptResponse(allow, allowInPrivate, false))
                }
                return result
            }
        }
        refresh()
    }

    /** Whether the runtime is up: extensions only exist once Gecko has started. */
    val isAvailable: Boolean get() = runtime != null

    /** Reads the installed extensions from Gecko again. */
    fun refresh() {
        val controller = runtime?.webExtensionController ?: return
        controller.list().then<Void>(
            { list ->
                val mine = list.orEmpty().filter { (!it.isBuiltIn || it.id == UBlock.ID) && it.id != HavenCore.ID }
                handles.clear()
                mine.forEach { handles[it.id] = it }
                actionHandles.keys.retainAll(handles.keys)
                // Delivers the extension's current button, now and on every change.
                mine.forEach { if (it.metaData?.enabled != false) it.setActionDelegate(actionDelegate) }
                publishActions()
                _installed.value = mine.map { it.toInfo() }.sortedBy { it.name.lowercase() }
                null
            },
            { null },
        )
    }

    private fun WebExtension.toInfo() = InstalledExtension(
        id = id,
        name = metaData?.name ?: id,
        description = metaData?.description.orEmpty(),
        version = metaData?.version.orEmpty(),
        enabled = metaData?.enabled ?: true,
        allowedInPrivate = metaData?.allowedInPrivateBrowsing ?: false,
    )

    /** Installs from a signed `.xpi` address. Gecko asks the user through [pending] first. */
    fun install(uri: String) {
        val controller = runtime?.webExtensionController
        if (controller == null) {
            _error.value = "The browser engine has not started yet. Try again."
            return
        }
        _error.value = null
        _installing.value = true
        controller.install(uri, WebExtensionController.INSTALLATION_METHOD_MANAGER).then<Void>(
            {
                _installing.value = false
                refresh()
                null
            },
            { failure ->
                _installing.value = false
                // Saying no to the permission question is not a failure.
                val code = (failure as? WebExtension.InstallException)?.code
                if (code != WebExtension.InstallException.ErrorCodes.ERROR_USER_CANCELED) {
                    _error.value = failure?.message
                        ?: "The extension could not be installed (error ${code ?: "unknown"})."
                }
                null
            },
        )
    }

    fun setEnabled(id: String, enabled: Boolean) {
        val controller = runtime?.webExtensionController ?: return
        val ext = handles[id] ?: return
        val result = if (enabled) {
            controller.enable(ext, WebExtensionController.EnableSource.USER)
        } else {
            controller.disable(ext, WebExtensionController.EnableSource.USER)
        }
        result.then<Void>({ refresh(); null }, { null })
    }

    fun setAllowedInPrivate(id: String, allowed: Boolean) {
        val controller = runtime?.webExtensionController ?: return
        val ext = handles[id] ?: return
        controller.setAllowedInPrivateBrowsing(ext, allowed).then<Void>({ refresh(); null }, { null })
    }

    fun uninstall(id: String) {
        val controller = runtime?.webExtensionController ?: return
        val ext = handles[id] ?: return
        controller.uninstall(ext).then<Void>({ refresh(); null }, { null })
    }

    fun clearError() {
        _error.value = null
    }

    private const val ICON_SIZE_PX = 96
}
