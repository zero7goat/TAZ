package com.zero7goat.taz.features.autofill

import com.zero7goat.taz.features.passwords.domain.Categories
import com.zero7goat.taz.features.passwords.presentation.LoginBadge
import com.zero7goat.taz.core.ui.LookBadge
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TextField
import android.app.Activity
import android.content.pm.PackageManager
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import com.zero7goat.taz.core.security.KnownBrowsers
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import android.view.autofill.AutofillId
import android.view.autofill.AutofillManager
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.fragment.app.FragmentActivity
import com.zero7goat.taz.core.AppContainer
import com.zero7goat.taz.core.security.AppLockManager
import com.zero7goat.taz.core.security.ClipboardGuard
import com.zero7goat.taz.core.ui.LockedAppFrame
import com.zero7goat.taz.core.ui.ItemLockGate
import com.zero7goat.taz.core.ui.itemLockKey
import com.zero7goat.taz.core.ui.TazIcons
import com.zero7goat.taz.features.passwords.domain.GeneratorOptions
import com.zero7goat.taz.features.passwords.domain.PasswordGenerator
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import kotlinx.coroutines.launch

/**
 * Opened by Android when the user taps a TAZ suggestion in another app. Shows TAZ's lock screen
 * if TAZ is locked, then the logins that fit (with a search over all of them), and hands the
 * chosen login back to Android to fill in. Screenshots are always blocked here.
 */
class AutofillPickerActivity : FragmentActivity() {

    private lateinit var lock: AppLockManager
    private val vault by lazy { AutofillVault(applicationContext) }

    private var usernameIds: List<AutofillId> = emptyList()
    private var passwordIds: List<AutofillId> = emptyList()
    private var otpIds: List<AutofillId> = emptyList()
    private var newIds: List<AutofillId> = emptyList()
    private var webDomain: String? = null
    private var webScheme: String? = null
    private var targetPackage: String = ""
    private val isBrowser by lazy { KnownBrowsers.isInstalled(applicationContext, targetPackage) }
    private var mode: PickMode = PickMode.LOGIN

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        com.zero7goat.taz.core.security.SecureWindow.blockOverlays(window)
        lock = AppContainer.lockManager(applicationContext)
        usernameIds = IntentCompat.getParcelableArrayListExtra(intent, EXTRA_USERNAME_IDS, AutofillId::class.java).orEmpty()
        passwordIds = IntentCompat.getParcelableArrayListExtra(intent, EXTRA_PASSWORD_IDS, AutofillId::class.java).orEmpty()
        otpIds = IntentCompat.getParcelableArrayListExtra(intent, EXTRA_OTP_IDS, AutofillId::class.java).orEmpty()
        newIds = IntentCompat.getParcelableArrayListExtra(intent, EXTRA_NEW_IDS, AutofillId::class.java).orEmpty()
        webDomain = intent.getStringExtra(EXTRA_WEB_DOMAIN)
        webScheme = intent.getStringExtra(EXTRA_WEB_SCHEME)
        mode = PickMode.entries.firstOrNull { it.name == intent.getStringExtra(EXTRA_MODE) } ?: PickMode.LOGIN
        val webDomain = webDomain
        targetPackage = intent.getStringExtra(EXTRA_PACKAGE).orEmpty()
        val packageName = targetPackage
        val preselected = intent.getStringExtra(EXTRA_CREDENTIAL_ID)
        setResult(Activity.RESULT_CANCELED)
        enableEdgeToEdge()

        setContent {
            LockedAppFrame {
                if (mode == PickMode.NEW) NewPasswordScreen(
                    where = webDomain ?: AutofillMatcher.nameForPackage(packageName),
                    onUse = ::finishWithNew,
                    onClose = ::finish
                ) else PickerScreen(
                    where = webDomain ?: AutofillMatcher.nameForPackage(packageName),
                    webDomain = webDomain,
                    packageName = packageName,
                    preselected = preselected,
                    onPick = ::finishWith,
                    onClose = ::finish
                )
            }
        }
    }

    @Composable
    private fun PickerScreen(
        where: String,
        webDomain: String?,
        packageName: String,
        preselected: String?,
        onPick: suspend (String) -> Unit,
        onClose: () -> Unit
    ) {
        val scope = rememberCoroutineScope()
        var query by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(preselected != null) }
        // Every login, and the ones that fit this app or site.
        val loaded by produceState<Pair<List<AutofillEntry>, List<AutofillEntry>>?>(null) {
            val all = vault.all()
            value = all to vault.matches(all, webDomain, packageName)
        }
        val entries = loaded?.first

        // A suggestion for one particular login was tapped: fill it straight away (TAZ is unlocked here).
        // A login with its own lock asks for the passcode again before it is filled.
        var gateFor by remember { mutableStateOf<AutofillEntry?>(null) }
        var askFor by remember { mutableStateOf<Pair<AutofillEntry, FillWarning>?>(null) }
        val usedHere by produceState<Set<String>?>(null) { value = vault.usedIn(packageName) }
        fun choose(entry: AutofillEntry, asked: Boolean = false) {
            val warning = if (asked) null else FillCheck.warning(
                entry.domain, webDomain, webScheme, isBrowser, usedHere = entry.id in usedHere.orEmpty(), codeOnly = mode == PickMode.CODE
            )
            if (warning != null) {
                askFor = entry to warning
            } else if (entry.isLocked) {
                gateFor = entry
            } else {
                busy = true
                scope.launch { onPick(entry.id) }
            }
        }
        LaunchedEffect(preselected, entries, usedHere) {
            val all = entries ?: return@LaunchedEffect
            if (usedHere == null) return@LaunchedEffect
            if (preselected == null) return@LaunchedEffect
            val entry = all.firstOrNull { it.id == preselected }
            busy = false
            if (entry == null) onClose() else choose(entry)
        }

        askFor?.let { (entry, warning) ->
            FillWarningDialog(
                entry, warning, webDomain,
                onFill = { askFor = null; choose(entry, asked = true) },
                onCancel = { askFor = null; if (preselected != null) onClose() }
            )
        }

        val scheme = MaterialTheme.colorScheme
        Column(
            Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .imePadding()
        ) {
            // Header: TAZ's mark, what is being filled, and where.
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier.size(44.dp).background(scheme.primaryContainer, RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(if (mode == PickMode.CODE) TazIcons.Shield else TazIcons.Key, contentDescription = null, tint = scheme.onPrimaryContainer)
                }
                Spacer(Modifier.size(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        if (mode == PickMode.CODE) "Fill a code with TAZ" else "Fill with TAZ",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold)
                    )
                    Row(
                        Modifier
                            .padding(top = 4.dp)
                            .background(scheme.surface, RoundedCornerShape(50))
                            .padding(horizontal = 10.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(TazIcons.Globe, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.size(6.dp))
                        Text(where, color = scheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                IconButton(onClick = onClose) { Icon(TazIcons.Close, contentDescription = "Close") }
            }
            TextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                placeholder = { Text("Search your logins") },
                leadingIcon = { Icon(TazIcons.Search, contentDescription = null) },
                trailingIcon = if (query.isNotEmpty()) {
                    { IconButton(onClick = { query = "" }) { Icon(TazIcons.Close, contentDescription = "Clear search") } }
                } else null,
                singleLine = true,
                shape = RoundedCornerShape(50),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = scheme.surface,
                    unfocusedContainerColor = scheme.surface,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent
                )
            )
            val gate = gateFor
            val all = entries
            if (gate != null) {
                ItemLockGate(locked = true, itemKey = itemLockKey("LOGIN", gate.id), title = gate.serviceName) {
                    LaunchedEffect(gate.id) { onPick(gate.id) }
                    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                }
            } else if (all == null || usedHere == null || busy) {
                Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else if (all.isEmpty()) {
                PickerEmpty("No logins yet", "Add one in TAZ, or sign in here and let TAZ save it for you.")
            } else {
                val q = query.trim().lowercase()
                val shown = if (q.isEmpty()) {
                    val suggested = loaded?.second.orEmpty()
                    val ids = suggested.map { it.id }.toSet()
                    listOf("Suggested for $where" to suggested, "All logins" to all.filterNot { it.id in ids }.sortedBy { it.serviceName.lowercase() })
                } else {
                    listOf(
                        "Results" to all.filter {
                            it.serviceName.lowercase().contains(q) || it.domain.contains(q) || it.username.lowercase().contains(q)
                        }
                    )
                }
                if (shown.all { it.second.isEmpty() }) {
                    PickerEmpty("Nothing matches \"${query.trim()}\"", "Try the site's name or your username.")
                } else {
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp)) {
                        shown.forEach { (title, list) ->
                            if (list.isEmpty()) return@forEach
                            item(key = "h-$title") {
                                Text(
                                    title,
                                    modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 8.dp),
                                    color = scheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            itemsIndexed(list, key = { _, it -> "$title-${it.id}" }) { i, entry ->
                                // One rounded card per group: round only the outer corners.
                                val top = if (i == 0) 18.dp else 4.dp
                                val bottom = if (i == list.lastIndex) 18.dp else 4.dp
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(bottom = 2.dp)
                                        .clip(RoundedCornerShape(top, top, bottom, bottom))
                                        .background(scheme.surface)
                                        .clickable(onClickLabel = "Fill") { choose(entry) }
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    if (entry.isLocked) {
                                        LookBadge(TazIcons.Lock, color = 8, size = 40.dp)
                                    } else {
                                        LoginBadge(entry.serviceName, entry.icon, entry.color, Categories.LOGIN, size = 40.dp)
                                    }
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            entry.serviceName,
                                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        val sub = when {
                                            entry.isLocked -> "Locked \u00b7 passcode to fill"
                                            entry.username.isNotEmpty() -> entry.username
                                            else -> entry.domain
                                        }
                                        if (sub.isNotEmpty()) {
                                            Text(sub, color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                    Icon(TazIcons.ChevronRight, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                        item { Spacer(Modifier.size(24.dp)) }
                    }
                }
            }
        }
    }

    @Composable
    private fun FillWarningDialog(entry: AutofillEntry, warning: FillWarning, webDomain: String?, onFill: () -> Unit, onCancel: () -> Unit) {
        val app = remember { appName() }
        AlertDialog(
            onDismissRequest = onCancel,
            title = {
                Text(
                    when (warning) {
                        FillWarning.OTHER_SITE -> "This is a different site"
                        FillWarning.NEW_APP -> "Fill ${entry.serviceName} in $app?"
                        FillWarning.NOT_ENCRYPTED -> "This page isn't encrypted"
                    }
                )
            },
            text = {
                Text(
                    when (warning) {
                        FillWarning.OTHER_SITE -> "The login is for ${entry.domain}, but the page is $webDomain. Fake sites often look like the real one."
                        FillWarning.NEW_APP ->
                            if (webDomain.isNullOrBlank()) "It's the first time you use this login in this app. Only continue if you trust the app."
                            else "The app says it shows $webDomain, but TAZ can't check that. Only continue if you trust the app."
                        FillWarning.NOT_ENCRYPTED -> "Others on the same network could read what you send to $webDomain."
                    }
                )
            },
            confirmButton = { TextButton(onClick = onFill) { Text(if (warning == FillWarning.NEW_APP) "Fill" else "Fill anyway") } },
            dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } }
        )
    }

    /** The app being filled, with its package name when that is all there is to go by. */
    private fun appName(): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(targetPackage, 0)).toString()
    } catch (e: PackageManager.NameNotFoundException) {
        targetPackage.ifEmpty { "this app" }
    }

    /** No box on the page wants a password that exists already. */
    private val isSignUp get() = passwordIds.all { it in newIds }

    /** The username typed on the page so far. Android sends the page along when it opens this. */
    private fun typedUsername(): String = try {
        IntentCompat.getParcelableExtra(intent, AutofillManager.EXTRA_ASSIST_STRUCTURE, android.app.assist.AssistStructure::class.java)
            ?.let { FormParser.parse(it).usernameValue }.orEmpty()
    } catch (e: Exception) {
        ""
    }

    @Composable
    private fun NewPasswordScreen(where: String, onUse: suspend (username: String, password: String) -> Unit, onClose: () -> Unit) {
        val scope = rememberCoroutineScope()
        val scheme = MaterialTheme.colorScheme
        var username by remember { mutableStateOf(typedUsername()) }
        var easy by remember { mutableStateOf(false) }
        var password by remember { mutableStateOf(PasswordGenerator.generate(GeneratorOptions())) }
        var busy by remember { mutableStateOf(false) }
        // Changing a password: the page rarely says whose, but there may be only one login it can be.
        LaunchedEffect(Unit) {
            if (isSignUp || username.isNotBlank()) return@LaunchedEffect
            val fitting = vault.matches(vault.all(), webDomain, targetPackage)
            val recent = RecentFills.recent(webDomain, targetPackage)
            val login = fitting.firstOrNull { it.id == recent } ?: fitting.singleOrNull()
            if (login != null && !login.isLocked && username.isBlank()) username = login.username
        }
        fun another() { password = PasswordGenerator.generate(GeneratorOptions(speakable = easy)) }
        Column(
            Modifier.fillMaxSize().systemBarsPadding().imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Strong password", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold))
                    Text("For $where", color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = onClose) { Icon(TazIcons.Close, contentDescription = "Close") }
            }
            Column(
                Modifier.fillMaxWidth().background(scheme.surface, RoundedCornerShape(24.dp)).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(password, style = MaterialTheme.typography.headlineSmall.copy(fontFamily = com.zero7goat.taz.core.ui.AppFonts.monospace))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.FilterChip(
                        selected = easy,
                        onClick = { easy = !easy; another() },
                        label = { Text("Easy to say") }
                    )
                    Spacer(Modifier.weight(1f))
                    androidx.compose.material3.TextButton(onClick = { another() }) { Text("Another one") }
                }
            }
            androidx.compose.material3.OutlinedTextField(
                value = username,
                onValueChange = { username = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Username or email") },
                supportingText = { Text("Saved with the password. You can add it later.") },
                singleLine = true
            )
            androidx.compose.material3.Button(
                onClick = { busy = true; scope.launch { onUse(username, password) } },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Save in TAZ and fill") }
        }
    }

    /** Saves the new password first, so it can never be on the page and nowhere else, then fills it. */
    private suspend fun finishWithNew(username: String, password: String) {
        try {
            AutofillSaver(vault).save(webDomain, targetPackage, username, password, asNew = isSignUp && username.isBlank())
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Toast.makeText(this, "The password couldn't be saved, so it wasn't filled", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        Toast.makeText(this, "Saved in TAZ", Toast.LENGTH_SHORT).show()
        setResult(Activity.RESULT_OK, Intent().putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT, AutofillDatasets.newPassword(this, newIds, password)))
        finish()
    }

    @Composable
    private fun PickerEmpty(title: String, body: String) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                Modifier.size(64.dp).background(MaterialTheme.colorScheme.surfaceVariant, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(TazIcons.Key, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(28.dp))
            }
            Spacer(Modifier.size(16.dp))
            Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            Spacer(Modifier.size(6.dp))
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }

    /** Decrypts the chosen login and returns it (or just its code) to Android, which fills the form. */
    private suspend fun finishWith(id: String) {
        val detail = vault.detail(id)
        if (detail == null) {
            Toast.makeText(this, "This login couldn't be opened", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        if (mode == PickMode.CODE) {
            val dataset = AutofillDatasets.codeOnly(this, otpIds, detail)
            if (dataset == null) {
                Toast.makeText(this, "This login has no two-factor code", Toast.LENGTH_SHORT).show()
                finish()
                return
            }
            setResult(Activity.RESULT_OK, Intent().putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT, dataset))
            finish()
            return
        }
        val dataset = AutofillDatasets.filled(this, usernameIds, passwordIds, otpIds, detail)
        RecentFills.record(webDomain, targetPackage, detail.id)
        // Picked for an app: suggest this login there first next time, and don't ask again.
        if (!isBrowser) vault.remember(targetPackage, detail.id)
        // No code box on this screen: the next step of many sign-ins is the code, so have it ready.
        if (otpIds.isEmpty()) {
            currentCode(detail)?.let { code ->
                ClipboardGuard.copySensitive(this, code)
                Toast.makeText(this, "Two-factor code copied", Toast.LENGTH_SHORT).show()
            }
        }
        setResult(Activity.RESULT_OK, Intent().putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT, dataset))
        finish()
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        lock.onUserInteraction()
    }

    override fun onStart() {
        super.onStart()
        // Same auto-lock rule as opening TAZ itself.
        lock.onAppStarted()
    }

    override fun onStop() {
        if (!isChangingConfigurations) lock.onAppStopped()
        super.onStop()
        // Never left lying around behind other apps.
        if (!isChangingConfigurations) finish()
    }

    companion object {
        const val EXTRA_USERNAME_IDS = "com.zero7goat.taz.autofill.USERNAME_IDS"
        const val EXTRA_PASSWORD_IDS = "com.zero7goat.taz.autofill.PASSWORD_IDS"
        const val EXTRA_WEB_DOMAIN = "com.zero7goat.taz.autofill.WEB_DOMAIN"
        const val EXTRA_WEB_SCHEME = "com.zero7goat.taz.autofill.WEB_SCHEME"
        const val EXTRA_PACKAGE = "com.zero7goat.taz.autofill.PACKAGE"
        const val EXTRA_CREDENTIAL_ID = "com.zero7goat.taz.autofill.CREDENTIAL_ID"
        const val EXTRA_NEW_IDS = "com.zero7goat.taz.autofill.NEW_IDS"
        const val EXTRA_OTP_IDS = "com.zero7goat.taz.autofill.OTP_IDS"
        const val EXTRA_MODE = "com.zero7goat.taz.autofill.MODE"
    }
}
