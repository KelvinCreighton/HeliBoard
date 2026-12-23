// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.emoji

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.PlatformImeOptions
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.KeyboardTheme
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.designer.CatalogGroup
import helium314.keyboard.latin.designer.CatalogKey
import helium314.keyboard.latin.designer.KeyCatalog
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.settings.screens.designer.KeyContent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Finds any character by name and writes it, also those that are not on the keyboard. It's shown between app and keyboard and
 * gives back the result like [EmojiSearchActivity].
 */
class CharacterSearchActivity : ComponentActivity() {
    private val colors = Settings.getValues().mColors
    private val handler = Handler(Looper.getMainLooper())
    private var chosen: String? = null
    private var imeVisible = false
    private var imeOpened = false
    private var imeClosed = false
    private var isReady = false
    private val closer = Runnable {
        if (!imeVisible) {
            imeClosed = true
            finish()
        }
    }

    private fun color(type: ColorType) = Color(colors.get(type))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setTheme(KeyboardTheme.getKeyboardTheme(this).mStyleId)
        enableEdgeToEdge()
        KeyboardSwitcher.getInstance().resetKeyboardStateToAlphabet()
        setContent {
            Surface(Modifier.fillMaxSize(), color = Color(0x80000000)) {
                var heightPx by remember { mutableIntStateOf(0) }
                val heightDp = with(LocalDensity.current) { heightPx.toDp() }
                Column(
                    Modifier.fillMaxSize().clickable { finish() }
                        // the keyboard counts this panel as a part of itself, see LatinIME.getEmojiSearchActivityHeight
                        .windowInsetsPadding(WindowInsets.safeDrawing.exclude(WindowInsets(bottom = heightDp))),
                    verticalArrangement = Arrangement.Bottom
                ) {
                    Column(Modifier.background(color(ColorType.MAIN_BACKGROUND)).clickable(false) {}.onGloballyPositioned {
                        heightPx = it.size.height
                        onMoved(it.localToScreen(Offset(0f, it.size.height.toFloat())).y.toInt())
                    }) { Panel(heightPx) }
                }
            }
        }
    }

    /** closes this together with the keyboard */
    private fun onMoved(bottom: Int) {
        @Suppress("DEPRECATION")
        imeVisible = bottom < windowManager.defaultDisplay.height - 100
        if (imeOpened && !imeVisible) handler.postDelayed(closer, 200)
        val isTyping = KeyboardSwitcher.getInstance().keyboardSwitchState !in
            setOf(KeyboardSwitcher.KeyboardSwitchState.EMOJI, KeyboardSwitcher.KeyboardSwitchState.CLIPBOARD)
        if (imeOpened && !isTyping) finish()
        else if (imeVisible && isReady && isTyping) {
            imeOpened = true
            handler.removeCallbacks(closer)
        }
    }

    @Composable
    private fun Panel(heightPx: Int) {
        val ctx = LocalContext.current
        val scope = rememberCoroutineScope()
        val textColor = color(ColorType.EMOJI_KEY_TEXT)
        var term by remember { mutableStateOf("") }
        val recent = remember { RecentCharacters.get(ctx) }
        val groups by produceState<List<CatalogGroup>?>(null) { value = withContext(Dispatchers.Default) { KeyCatalog.characterGroups(ctx) } }
        var found by remember { mutableStateOf<List<CatalogKey>?>(null) }
        LaunchedEffect(term) {
            if (term.isBlank()) { found = null; return@LaunchedEffect }
            delay(150)
            found = withContext(Dispatchers.Default) { KeyCatalog.searchCharacters(ctx, term) }
        }

        Row(Modifier.fillMaxWidth().height(36.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ finish() }) { Icon(painterResource(R.drawable.ic_arrow_back), stringResource(android.R.string.cancel), tint = textColor) }
            Text(stringResource(R.string.character_search_title), color = textColor, fontSize = 18.sp)
        }
        val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
        Box(Modifier.fillMaxWidth().height(if (isLandscape) 64.dp else 200.dp), Alignment.Center) {
            val all = groups
            val result = found
            when {
                term.isNotBlank() && result?.isEmpty() == true ->
                    Text(stringResource(R.string.character_search_nothing), Modifier.padding(16.dp), color = textColor, textAlign = TextAlign.Center)
                term.isNotBlank() && result != null -> LazyVerticalGrid(GridCells.Adaptive(84.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(8.dp)) {
                    items(result) { Character(it, true) }
                }
                all == null || term.isNotBlank() -> CircularProgressIndicator(color = textColor)
                else -> LazyVerticalGrid(GridCells.Adaptive(44.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(8.dp)) {
                    fun group(title: @Composable () -> String, keys: List<CatalogKey>) {
                        item(span = { GridItemSpan(maxLineSpan) }) { Text(title(), Modifier.padding(4.dp), color = textColor.copy(alpha = 0.7f), fontSize = 13.sp) }
                        items(keys) { Character(it, false) }
                    }
                    if (recent.isNotEmpty()) group({ stringResource(R.string.character_search_recent) }, recent)
                    all.forEach { group({ it.title(ctx) }, it.keys) }
                }
            }
        }

        val fieldColor = color(ColorType.EMOJI_SEARCH_TEXT)
        val focus = remember { FocusRequester() }
        Row(Modifier.fillMaxWidth().background(color(ColorType.EMOJI_SEARCH_BACKGROUND)).heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.sym_keyboard_search_rounded), null, Modifier.padding(horizontal = 12.dp), tint = fieldColor)
            BasicTextField(
                value = term,
                onValueChange = { term = it.take(100) },
                modifier = Modifier.weight(1f).focusRequester(focus),
                textStyle = TextStyle(color = fieldColor, fontSize = 16.sp),
                cursorBrush = SolidColor(fieldColor),
                singleLine = true,
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Done,
                    platformImeOptions = PlatformImeOptions(EmojiSearchActivity.encodePrivateImeOptions(EmojiSearchActivity.PrivateImeOptions(heightPx)))),
                // enter takes the first one
                keyboardActions = KeyboardActions(onDone = {
                    val wanted = term
                    if (wanted.isBlank()) finish()
                    else scope.launch { withContext(Dispatchers.Default) { KeyCatalog.searchCharacters(ctx, wanted) }.firstOrNull()?.let { choose(it) } }
                }),
            ) { field ->
                if (term.isEmpty()) Text(stringResource(R.string.character_search_hint), color = fieldColor.copy(alpha = 0.6f), fontSize = 16.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                field()
            }
            if (term.isNotEmpty())
                IconButton({ term = "" }) { Icon(painterResource(R.drawable.ic_close), stringResource(R.string.delete), tint = fieldColor) }
        }
        LaunchedEffect(Unit) { focus.requestFocus() }
    }

    @Composable
    private fun Character(key: CatalogKey, withName: Boolean) {
        val ctx = LocalContext.current
        val textColor = color(ColorType.EMOJI_KEY_TEXT)
        val name = remember(key) { KeyCatalog.describe(ctx, key) }
        Column(
            Modifier.clip(RoundedCornerShape(8.dp)).clickable { choose(key) }.semantics { contentDescription = name }.padding(2.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(Modifier.height(40.dp), Alignment.Center) { KeyContent(key.action, true, textColor, 24.dp) }
            if (withName) Text(name, Modifier.height(28.dp), color = textColor.copy(alpha = 0.7f), fontSize = 10.sp, lineHeight = 12.sp,
                textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }

    private fun choose(key: CatalogKey) {
        if (chosen != null) return
        chosen = key.action.text
        // nothing is stored in incognito mode and password fields
        if (intent.getBooleanExtra(EXTRA_REMEMBER, false)) RecentCharacters.add(this, key)
        finish()
    }

    override fun onEnterAnimationComplete() {
        isReady = true
        if (imeVisible) imeOpened = true
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        imeVisible = false
        imeOpened = false
    }

    override fun onStop() {
        handler.removeCallbacks(closer)
        sendBroadcast(Intent(EmojiSearchActivity.EMOJI_SEARCH_DONE_ACTION).setPackage(packageName)
            .putExtra(EmojiSearchActivity.IME_CLOSED_KEY, imeClosed)
            .putExtra(EXTRA_IS_CHARACTER, true)
            .apply { chosen?.let { putExtra(EmojiSearchActivity.EMOJI_KEY, it) } })
        super.onStop()
    }

    companion object {
        /** the letters should stay after this, not the emojis */
        const val EXTRA_IS_CHARACTER = "IS_CHARACTER"
        const val EXTRA_REMEMBER = "REMEMBER"
    }
}

/** the characters found last, newest first. Part of the profile */
object RecentCharacters {
    private const val PREF = "recent_characters"
    private const val MAX = 24

    fun get(context: Context): List<CatalogKey> = context.prefs().getString(PREF, "")!!.split('\n').filter { it.isNotEmpty() }
        .map { KeyCatalog.ofText(it) }

    fun add(context: Context, key: CatalogKey) {
        val text = key.action.text ?: return
        val new = (listOf(text) + get(context).mapNotNull { it.action.text }).distinct().take(MAX)
        context.prefs().edit { putString(PREF, new.joinToString("\n")) }
    }
}
