package sleepy.haven.browser.engine

import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.Dialog
import android.app.TimePickerDialog
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.view.View
import android.widget.GridLayout
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import org.mozilla.geckoview.Autocomplete
import android.content.Context
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.PromptDelegate.AlertPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.AuthPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.BeforeUnloadPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.ButtonPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.ChoicePrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.ColorPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.DateTimePrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.FilePrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.PromptResponse
import org.mozilla.geckoview.GeckoSession.PromptDelegate.TextPrompt

/**
 * The saved logins Gecko offers for the field that was focused. The screen
 * shows [usernames] in a bar above the keyboard; [select] fills the page with
 * the chosen one (Gecko enters the username and the password), [dismiss] fills
 * nothing. Only the first of the two counts.
 */
class LoginChoices(
    val usernames: List<String>,
    private val onSelect: (Int) -> Unit,
    private val onDismiss: () -> Unit,
) {
    private var answered = false

    fun select(index: Int) {
        if (answered || index !in usernames.indices) return
        answered = true
        onSelect(index)
    }

    fun dismiss() {
        if (answered) return
        answered = true
        onDismiss()
    }
}

/**
 * The page dialogs Gecko leaves to the app: alert, confirm and prompt, lists
 * for `<select>`, HTTP sign-in, the file, date, time and colour pickers, and
 * saving or choosing a login. Plain system dialogs. beforeunload never holds
 * a page back.
 */
class GeckoPrompts(private val context: () -> Context?) : GeckoSession.PromptDelegate {
    private val open = mutableListOf<Dialog>()

    /**
     * Where the saved logins go for the screen to show. Null (or unset) falls
     * back to a plain dialog. Called with null when the offer is over.
     */
    var onLoginChoices: ((LoginChoices?) -> Unit)? = null
    private var pendingLogins: LoginChoices? = null

    /** Ends the offer of logins, if one is up, without filling anything. */
    fun dismissLoginChoices() {
        pendingLogins?.dismiss()
    }

    /**
     * The system's file screen, set by the screen that owns the page: mime
     * types the input accepts, whether several files are allowed, and what to
     * do with the answer. Returns false when the screen could not open.
     */
    var chooseFiles: ((mimeTypes: List<String>, multiple: Boolean, done: (List<Uri>) -> Unit) -> Boolean)? = null

    /**
     * The system's folder screen, for `<input webkitdirectory>`. [done] gets
     * null if the reader backed out. Returns false when the screen could not open.
     */
    var chooseFolder: ((done: (Uri?) -> Unit) -> Boolean)? = null

    /** Closes whatever is showing, for a page that is going away. Gecko's own answers are dropped. */
    fun dismissAll() {
        dismissLoginChoices()
        open.toList().forEach { runCatching { it.dismiss() } }
        open.clear()
    }

    override fun onAlertPrompt(session: GeckoSession, prompt: AlertPrompt): GeckoResult<PromptResponse>? {
        val ctx = context() ?: return GeckoResult.fromValue(prompt.dismiss())
        val result = GeckoResult<PromptResponse>()
        show(
            AlertDialog.Builder(ctx)
                .setTitle(prompt.title)
                .setMessage(prompt.message)
                .setPositiveButton(android.R.string.ok) { _, _ -> result.complete(prompt.dismiss()) }
                .setOnCancelListener { result.complete(prompt.dismiss()) },
        )
        return result
    }

    override fun onButtonPrompt(session: GeckoSession, prompt: ButtonPrompt): GeckoResult<PromptResponse>? {
        val ctx = context() ?: return GeckoResult.fromValue(prompt.dismiss())
        val result = GeckoResult<PromptResponse>()
        show(
            AlertDialog.Builder(ctx)
                .setTitle(prompt.title)
                .setMessage(prompt.message)
                .setPositiveButton(android.R.string.ok) { _, _ -> result.complete(prompt.confirm(ButtonPrompt.Type.POSITIVE)) }
                .setNegativeButton(android.R.string.cancel) { _, _ -> result.complete(prompt.confirm(ButtonPrompt.Type.NEGATIVE)) }
                .setOnCancelListener { result.complete(prompt.dismiss()) },
        )
        return result
    }

    override fun onTextPrompt(session: GeckoSession, prompt: TextPrompt): GeckoResult<PromptResponse>? {
        val ctx = context() ?: return GeckoResult.fromValue(prompt.dismiss())
        val result = GeckoResult<PromptResponse>()
        val input = EditText(ctx).apply { setText(prompt.defaultValue.orEmpty()) }
        show(
            AlertDialog.Builder(ctx)
                .setTitle(prompt.title)
                .setMessage(prompt.message)
                .setView(input)
                .setPositiveButton(android.R.string.ok) { _, _ -> result.complete(prompt.confirm(input.text.toString())) }
                .setNegativeButton(android.R.string.cancel) { _, _ -> result.complete(prompt.dismiss()) }
                .setOnCancelListener { result.complete(prompt.dismiss()) },
        )
        return result
    }

    override fun onChoicePrompt(session: GeckoSession, prompt: ChoicePrompt): GeckoResult<PromptResponse>? {
        val ctx = context() ?: return GeckoResult.fromValue(prompt.dismiss())
        val result = GeckoResult<PromptResponse>()
        val choices = flatten(prompt.choices.toList())
        val labels = choices.map { it.label.orEmpty() }.toTypedArray()
        val builder = AlertDialog.Builder(ctx).setOnCancelListener { result.complete(prompt.dismiss()) }
        prompt.title?.takeIf { it.isNotEmpty() }?.let { builder.setTitle(it) }
        if (prompt.type == ChoicePrompt.Type.MULTIPLE) {
            val checked = BooleanArray(choices.size) { choices[it].selected }
            builder
                .setMultiChoiceItems(labels, checked) { _, which, isChecked -> checked[which] = isChecked }
                .setPositiveButton(android.R.string.ok) { _, _ ->
                    val ids = choices.filterIndexed { i, _ -> checked[i] }.map { it.id }.toTypedArray()
                    result.complete(prompt.confirm(ids))
                }
                .setNegativeButton(android.R.string.cancel) { _, _ -> result.complete(prompt.dismiss()) }
        } else {
            builder.setItems(labels) { _, which -> result.complete(prompt.confirm(choices[which])) }
        }
        show(builder)
        return result
    }

    override fun onAuthPrompt(session: GeckoSession, prompt: AuthPrompt): GeckoResult<PromptResponse>? {
        val ctx = context() ?: return GeckoResult.fromValue(prompt.dismiss())
        val result = GeckoResult<PromptResponse>()
        val user = EditText(ctx).apply { inputType = InputType.TYPE_CLASS_TEXT }
        val pass = EditText(ctx).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val form = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (20 * ctx.resources.displayMetrics.density).toInt()
            setPadding(pad, pad / 2, pad, 0)
            addView(user)
            addView(pass)
        }
        show(
            AlertDialog.Builder(ctx)
                .setTitle(prompt.title)
                .setMessage(prompt.message)
                .setView(form)
                .setPositiveButton(android.R.string.ok) { _, _ ->
                    result.complete(prompt.confirm(user.text.toString(), pass.text.toString()))
                }
                .setNegativeButton(android.R.string.cancel) { _, _ -> result.complete(prompt.dismiss()) }
                .setOnCancelListener { result.complete(prompt.dismiss()) },
        )
        return result
    }

    override fun onFilePrompt(session: GeckoSession, prompt: FilePrompt): GeckoResult<PromptResponse>? {
        val ctx = context()
        if (ctx != null && prompt.type == FilePrompt.Type.FOLDER) {
            val chooseDir = chooseFolder ?: return GeckoResult.fromValue(prompt.dismiss())
            val folderResult = GeckoResult<PromptResponse>()
            val opened = chooseDir { uri ->
                folderResult.complete(if (uri == null) prompt.dismiss() else prompt.confirm(ctx, uri))
            }
            if (!opened) folderResult.complete(prompt.dismiss())
            return folderResult
        }
        val choose = chooseFiles
        if (ctx == null || choose == null) {
            return GeckoResult.fromValue(prompt.dismiss())
        }
        val result = GeckoResult<PromptResponse>()
        val multiple = prompt.type == FilePrompt.Type.MULTIPLE
        // The input may list extensions (".pdf"); the system screen takes mime types only.
        val types = prompt.mimeTypes.orEmpty().filter { it.contains('/') }
        val started = choose(types, multiple) { uris ->
            result.complete(
                when {
                    uris.isEmpty() -> prompt.dismiss()
                    multiple -> prompt.confirm(ctx, uris.toTypedArray())
                    else -> prompt.confirm(ctx, uris.first())
                },
            )
        }
        if (!started) result.complete(prompt.dismiss())
        return result
    }

    override fun onDateTimePrompt(session: GeckoSession, prompt: DateTimePrompt): GeckoResult<PromptResponse>? {
        val ctx = context() ?: return GeckoResult.fromValue(prompt.dismiss())
        val result = GeckoResult<PromptResponse>()
        val type = prompt.type
        val pattern = when (type) {
            DateTimePrompt.Type.DATE -> "yyyy-MM-dd"
            DateTimePrompt.Type.MONTH -> "yyyy-MM"
            DateTimePrompt.Type.WEEK -> "YYYY-'W'ww"
            DateTimePrompt.Type.TIME -> "HH:mm"
            DateTimePrompt.Type.DATETIME_LOCAL -> "yyyy-MM-dd'T'HH:mm"
            else -> return GeckoResult.fromValue(prompt.dismiss())
        }
        // HTML weeks are ISO weeks: Monday first, the first one holding four days.
        fun format() = SimpleDateFormat(pattern, Locale.US).apply {
            calendar = Calendar.getInstance().apply {
                firstDayOfWeek = Calendar.MONDAY
                minimalDaysInFirstWeek = 4
            }
        }
        fun parse(text: String?): Calendar? {
            if (text.isNullOrBlank()) return null
            val plain = if (type == DateTimePrompt.Type.WEEK) return null else format()
            return runCatching { Calendar.getInstance().apply { time = plain.parse(text)!! } }.getOrNull()
        }

        val chosen = parse(prompt.defaultValue) ?: Calendar.getInstance()
        val min = parse(prompt.minValue)
        val max = parse(prompt.maxValue)
        var answered = false
        fun finish(value: Calendar) {
            answered = true
            result.complete(prompt.confirm(format().format(value.time)))
        }
        fun onCancel() {
            if (!answered) {
                answered = true
                result.complete(prompt.dismiss())
            }
        }
        fun pickTime(base: Calendar) {
            val dialog = TimePickerDialog(
                ctx,
                { _, hour, minute ->
                    base.set(Calendar.HOUR_OF_DAY, hour)
                    base.set(Calendar.MINUTE, minute)
                    finish(base)
                },
                chosen.get(Calendar.HOUR_OF_DAY),
                chosen.get(Calendar.MINUTE),
                android.text.format.DateFormat.is24HourFormat(ctx),
            )
            dialog.setOnCancelListener { onCancel() }
            showDialog(dialog)
        }

        if (type == DateTimePrompt.Type.TIME) {
            pickTime(Calendar.getInstance().apply { time = chosen.time })
        } else {
            val dialog = DatePickerDialog(
                ctx,
                { _, year, month, day ->
                    val picked = Calendar.getInstance().apply {
                        time = chosen.time
                        set(year, month, day)
                    }
                    if (type == DateTimePrompt.Type.DATETIME_LOCAL) pickTime(picked) else finish(picked)
                },
                chosen.get(Calendar.YEAR),
                chosen.get(Calendar.MONTH),
                chosen.get(Calendar.DAY_OF_MONTH),
            )
            min?.let { dialog.datePicker.minDate = it.timeInMillis }
            max?.let { dialog.datePicker.maxDate = it.timeInMillis }
            dialog.setOnCancelListener { onCancel() }
            showDialog(dialog)
        }
        return result
    }

    override fun onColorPrompt(session: GeckoSession, prompt: ColorPrompt): GeckoResult<PromptResponse>? {
        val ctx = context() ?: return GeckoResult.fromValue(prompt.dismiss())
        val result = GeckoResult<PromptResponse>()
        val density = ctx.resources.displayMetrics.density
        fun px(dp: Int) = (dp * density).toInt()
        val swatches = listOf(
            "#000000", "#FFFFFF", "#F44336", "#E91E63", "#9C27B0", "#3F51B5", "#2196F3", "#03A9F4",
            "#009688", "#4CAF50", "#CDDC39", "#FFEB3B", "#FF9800", "#795548", "#607D8B", "#9E9E9E",
        )
        val grid = GridLayout(ctx).apply {
            columnCount = 4
            setPadding(px(16), px(12), px(16), px(4))
        }
        val dialog = AlertDialog.Builder(ctx)
            .setView(grid)
            .setNegativeButton(android.R.string.cancel) { _, _ -> result.complete(prompt.dismiss()) }
            .setOnCancelListener { result.complete(prompt.dismiss()) }
            .create()
        swatches.forEach { hex ->
            val chip = View(ctx).apply {
                layoutParams = GridLayout.LayoutParams().apply {
                    width = px(48)
                    height = px(48)
                    setMargins(px(6), px(6), px(6), px(6))
                }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor(hex))
                    setStroke(px(1), 0x55000000)
                }
                setOnClickListener {
                    result.complete(prompt.confirm(hex.lowercase()))
                    dialog.dismiss()
                }
            }
            grid.addView(chip)
        }
        showDialog(dialog)
        return result
    }

    override fun onLoginSave(
        session: GeckoSession,
        request: GeckoSession.PromptDelegate.AutocompleteRequest<Autocomplete.LoginSaveOption>,
    ): GeckoResult<PromptResponse>? {
        val ctx = context() ?: return GeckoResult.fromValue(request.dismiss())
        val option = request.options.firstOrNull() ?: return GeckoResult.fromValue(request.dismiss())
        val login = option.value
        val result = GeckoResult<PromptResponse>()
        val who = login.username.takeIf { it.isNotBlank() } ?: login.origin
        show(
            AlertDialog.Builder(ctx)
                .setTitle(ctx.getString(sleepy.haven.browser.R.string.login_save_title))
                .setMessage(ctx.getString(sleepy.haven.browser.R.string.login_save_message, who, login.origin))
                .setPositiveButton(sleepy.haven.browser.R.string.login_save_action) { _, _ ->
                    result.complete(request.confirm(option))
                }
                .setNegativeButton(sleepy.haven.browser.R.string.login_save_not_now) { _, _ ->
                    result.complete(request.dismiss())
                }
                .setOnCancelListener { result.complete(request.dismiss()) },
        )
        return result
    }

    override fun onLoginSelect(
        session: GeckoSession,
        request: GeckoSession.PromptDelegate.AutocompleteRequest<Autocomplete.LoginSelectOption>,
    ): GeckoResult<PromptResponse>? {
        val ctx = context() ?: return GeckoResult.fromValue(request.dismiss())
        val options = request.options
        if (options.isEmpty()) return GeckoResult.fromValue(request.dismiss())
        val result = GeckoResult<PromptResponse>()
        val labels = options.map { it.value.username.ifBlank { it.value.origin } }.toTypedArray()
        val sink = onLoginChoices
        if (sink != null) {
            // A newer offer replaces an older one that was never answered.
            pendingLogins?.dismiss()
            lateinit var choices: LoginChoices
            choices = LoginChoices(
                usernames = labels.toList(),
                onSelect = { index ->
                    if (pendingLogins === choices) pendingLogins = null
                    sink(null)
                    result.complete(request.confirm(options[index]))
                },
                onDismiss = {
                    if (pendingLogins === choices) pendingLogins = null
                    sink(null)
                    result.complete(request.dismiss())
                },
            )
            pendingLogins = choices
            sink(choices)
            return result
        }
        show(
            AlertDialog.Builder(ctx)
                .setTitle(ctx.getString(sleepy.haven.browser.R.string.login_select_title))
                .setItems(labels) { _, index -> result.complete(request.confirm(options[index])) }
                .setNegativeButton(android.R.string.cancel) { _, _ -> result.complete(request.dismiss()) }
                .setOnCancelListener { result.complete(request.dismiss()) },
        )
        return result
    }

    // Leaving a page is never held up by its own question.
    override fun onBeforeUnloadPrompt(session: GeckoSession, prompt: BeforeUnloadPrompt): GeckoResult<PromptResponse>? =
        GeckoResult.fromValue(prompt.confirm(org.mozilla.geckoview.AllowOrDeny.ALLOW))

    private fun flatten(choices: List<ChoicePrompt.Choice>): List<ChoicePrompt.Choice> =
        choices.flatMap { choice ->
            val nested = choice.items
            when {
                choice.separator -> emptyList()
                nested != null && nested.isNotEmpty() -> flatten(nested.toList())
                choice.disabled -> emptyList()
                else -> listOf(choice)
            }
        }

    private fun show(builder: AlertDialog.Builder) = showDialog(builder.create())

    private fun showDialog(dialog: Dialog) {
        open += dialog
        dialog.setOnDismissListener { open -= dialog }
        dialog.show()
    }
}
