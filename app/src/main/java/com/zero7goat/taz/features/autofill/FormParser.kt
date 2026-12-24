package com.zero7goat.taz.features.autofill

import android.app.assist.AssistStructure
import android.view.View
import android.view.autofill.AutofillId

/**
 * The login form found on screen: which boxes take the username and password, the website (for
 * browsers) and the app. Values are read only for saving and live only in memory.
 */
class ParsedForm(
    val packageName: String,
    val webDomain: String?,
    val usernameIds: List<AutofillId>,
    /** The boxes a saved password goes in. On a page that only makes a new password, those. */
    val passwordIds: List<AutofillId>,
    /** The boxes asking for a new password: signing up, or changing one. */
    val newPasswordIds: List<AutofillId>,
    val otpIds: List<AutofillId>,
    val usernameValue: String,
    val passwordValue: String,
    /** "http" or "https", when the browser says so (Android 9+). */
    val webScheme: String? = null
) {
    val fillableIds: List<AutofillId> get() = usernameIds + passwordIds
    /** Making an account: there is no box for a password that exists already. */
    val isSignUp: Boolean get() = newPasswordIds.isNotEmpty() && passwordIds.all { it in newPasswordIds }
    val isLoginForm: Boolean get() = passwordIds.isNotEmpty() || usernameIds.isNotEmpty()

    override fun toString(): String = "ParsedForm(package=$packageName, values=hidden)"
}

object FormParser {

    private class Frame(val domain: String, val scheme: String?)

    fun parse(structure: AssistStructure): ParsedForm {
        val usernames = mutableListOf<Pair<AutofillId, String>>()
        val passwords = mutableListOf<Triple<AutofillId, String, FieldTraits>>()
        val otps = mutableListOf<AutofillId>()
        // The last plain text box seen before a password box: on many forms that is the username.
        var lastText: Pair<AutofillId, String>? = null
        var guessedUsername: Pair<AutofillId, String>? = null
        // A page can hold frames of other sites: a box belongs to the frame it is in.
        val frames = HashMap<AutofillId, Frame>()
        var firstFrame: Frame? = null

        fun visit(node: AssistStructure.ViewNode, outer: Frame?) {
            val frame = node.webDomain?.takeIf { it.isNotBlank() }
                ?.let { Frame(it.lowercase().removePrefix("www."), if (android.os.Build.VERSION.SDK_INT >= 28) node.webScheme else null) } ?: outer
            if (firstFrame == null) firstFrame = frame
            val id = node.autofillId
            if (id != null && node.autofillType == View.AUTOFILL_TYPE_TEXT &&
                (android.os.Build.VERSION.SDK_INT < 28 || node.importantForAutofill != View.IMPORTANT_FOR_AUTOFILL_NO) &&
                node.visibility == View.VISIBLE
            ) {
                if (frame != null) frames[id] = frame
                val html = node.htmlInfo
                val attrs = html?.attributes.orEmpty().associate { (it.first ?: "").lowercase() to (it.second ?: "") }
                val traits = FieldTraits(
                    autofillHints = node.autofillHints?.toList().orEmpty(),
                    inputType = node.inputType,
                    htmlTag = html?.tag.orEmpty(),
                    htmlType = attrs["type"].orEmpty(),
                    htmlAutocomplete = attrs["autocomplete"].orEmpty(),
                    htmlName = listOf(attrs["name"], attrs["id"]).filterNotNull().joinToString(" "),
                    idEntry = node.idEntry.orEmpty(),
                    hint = node.hint.orEmpty()
                )
                val value = node.autofillValue?.takeIf { it.isText }?.textValue?.toString().orEmpty()
                when (FieldClassifier.classify(traits)) {
                    FieldKind.PASSWORD -> {
                        passwords += Triple(id, value, traits)
                        if (usernames.isEmpty() && guessedUsername == null) guessedUsername = lastText
                    }
                    FieldKind.USERNAME -> usernames += id to value
                    FieldKind.OTP -> otps += id
                    FieldKind.OTHER -> if (FieldClassifier.isPlainTextInput(traits)) lastText = id to value
                }
            }
            for (i in 0 until node.childCount) visit(node.getChildAt(i), frame)
        }

        for (i in 0 until structure.windowNodeCount) visit(structure.getWindowNodeAt(i).rootViewNode, null)

        if (usernames.isEmpty()) guessedUsername?.let { usernames += it }
        // One site only: the one asking for the password. Boxes of other frames are left alone.
        fun domainOf(id: AutofillId) = (frames[id] ?: firstFrame)?.domain
        val lead = passwords.firstOrNull()?.first ?: usernames.firstOrNull()?.first ?: otps.firstOrNull()
        val page = if (lead == null) firstFrame else frames[lead] ?: firstFrame
        passwords.removeAll { domainOf(it.first) != page?.domain }
        usernames.removeAll { domainOf(it.first) != page?.domain }
        otps.removeAll { domainOf(it) != page?.domain }
        val boxes = passwords.take(3)
        val isNew = FieldClassifier.newPasswordBoxes(boxes.map { it.third })
        val newBoxes = boxes.filterIndexed { i, _ -> isNew[i] }
        val savedBoxes = boxes.filterIndexed { i, _ -> !isNew[i] }
        return ParsedForm(
            packageName = structure.activityComponent?.packageName.orEmpty(),
            webDomain = page?.domain,
            webScheme = page?.scheme,
            usernameIds = usernames.map { it.first }.take(2),
            passwordIds = savedBoxes.ifEmpty { newBoxes }.map { it.first },
            newPasswordIds = newBoxes.map { it.first },
            otpIds = otps.take(8),
            usernameValue = usernames.firstOrNull { it.second.isNotBlank() }?.second.orEmpty(),
            // When a password is being changed, the new one is the one to keep.
            passwordValue = (newBoxes + savedBoxes).firstOrNull { it.second.isNotEmpty() }?.second.orEmpty()
        )
    }
}
