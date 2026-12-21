package com.vega.assistant.companion

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Build
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.Manifest
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.vega.assistant.service.WakeBridge
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.vega.assistant.ui.theme.GlassSurface
import com.vega.assistant.ui.theme.GlassSurfaceElevated
import com.vega.assistant.ui.theme.NeonCyan
import com.vega.assistant.ui.theme.NeonPurple
import com.vega.assistant.ui.theme.NeonViolet
import com.vega.assistant.ui.theme.TextPrimary
import com.vega.assistant.ui.theme.TextSecondary
import com.vega.assistant.ui.theme.WarmCoral
import java.util.Locale

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

// ---------------------------------------------------------------------------------------------
// Dashboard toggle
// ---------------------------------------------------------------------------------------------

/**
 * The companion switch shown on the home screen (the function keeps its old name so nothing else has to change).
 * Turning it on the first time opens the registration popup; after that it opens the chat straight away.
 */
@Composable
fun LonelinessToggleCard(vm: CompanionViewModel, onOpenChat: () -> Unit) {
    var showRegister by remember { mutableStateOf(false) }
    val p = vm.profile
    val on = vm.enabled && p != null
    val shape = RoundedCornerShape(18.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(GlassSurfaceElevated.copy(alpha = 0.85f))
            .border(BorderStroke(1.dp, WarmCoral.copy(alpha = if (on) 0.75f else 0.28f)), shape)
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Default.Favorite,
                contentDescription = null,
                tint = WarmCoral,
                modifier = Modifier.size(26.dp)
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "Your companion",
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 16.sp
                )
                Text(
                    if (on && p != null) "${p.characterName} is online. Say hi \uD83D\uDC4B"
                    else "Feeling alone? Chat or talk with an Amma, Nanna, sibling, friend or partner who listens, remembers you and always has time.",
                    color = TextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 16.sp
                )
            }
            Switch(
                checked = on,
                onCheckedChange = { wantOn ->
                    if (wantOn) {
                        if (vm.profile == null) {
                            showRegister = true
                        } else {
                            vm.setCompanionEnabled(true)
                            onOpenChat()
                        }
                    } else {
                        vm.setCompanionEnabled(false)
                    }
                }
            )
        }
        if (on && p != null) {
            Spacer(Modifier.height(10.dp))
            Button(onClick = onOpenChat, modifier = Modifier.fillMaxWidth()) {
                Text("Talk to ${p.characterName} ${p.type.emoji}")
            }
        }
    }

    if (showRegister) {
        CompanionRegistrationDialog(
            initial = null,
            onDismiss = { showRegister = false },
            onSave = { profile ->
                vm.saveProfile(profile)
                showRegister = false
                onOpenChat()
            }
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Registration popup
// ---------------------------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CompanionRegistrationDialog(
    initial: CompanionProfile?,
    onDismiss: () -> Unit,
    onSave: (CompanionProfile) -> Unit
) {
    var userName by remember { mutableStateOf(initial?.userName ?: "") }
    var charName by remember { mutableStateOf(initial?.characterName ?: "") }
    var type by remember { mutableStateOf(initial?.type ?: CompanionType.AMMA) }
    var ageText by remember { mutableStateOf(initial?.age?.toString() ?: "") }
    var langs by remember { mutableStateOf(initial?.languages ?: emptyList<String>()) }
    var profession by remember { mutableStateOf(initial?.profession ?: "") }
    var romantic by remember { mutableStateOf(initial?.romanticMode ?: false) }
    var userGender by remember { mutableStateOf(initial?.userGender) }
    var friendGender by remember { mutableStateOf(initial?.characterGender) }
    var error by remember { mutableStateOf<String?>(null) }

    val age: Int? = ageText.toIntOrNull()
    val isMinor = age != null && age < CompanionPolicy.ADULT_AGE
    val isAdult = age != null && age >= CompanionPolicy.ADULT_AGE

    // A minor can never keep a girlfriend / boyfriend character or flirty mode.
    LaunchedEffect(age) {
        if (age != null && !CompanionPolicy.typeAllowed(type, age)) {
            type = CompanionType.BEST_FRIEND
        }
        if (age == null || !CompanionPolicy.romanticAllowed(type, age)) {
            romantic = false
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = GlassSurface,
            contentColor = TextPrimary,
            modifier = Modifier.fillMaxWidth(0.95f).fillMaxHeight(0.92f)
        ) {
            Column(Modifier.fillMaxSize().padding(18.dp)) {
                Text(
                    if (initial == null) "Meet your companion \uD83D\uDC97" else "Edit your companion",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp
                )
                Text(
                    "Tell me a little about you. This stays only on your phone.",
                    color = TextSecondary,
                    fontSize = 12.sp
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(top = 10.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = userName,
                        onValueChange = { userName = it.take(40) },
                        label = { Text("Your name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = ageText,
                        onValueChange = { ageText = it.filter { ch -> ch.isDigit() }.take(3) },
                        label = { Text("Your age") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("You are", color = NeonPurple, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CompanionGender.values().forEach { g ->
                            FilterChip(
                                selected = userGender == g,
                                onClick = {
                                    userGender = g
                                    // Sensible default: a partner of the other gender (every character is still available).
                                    if (type.romantic && (age == null || CompanionPolicy.typeAllowed(CompanionPolicy.defaultPartnerFor(g), age))) {
                                        type = CompanionPolicy.defaultPartnerFor(g)
                                    }
                                },
                                label = { Text(g.label) }
                            )
                        }
                    }
                    Text(
                        "This picks your character's voice and makes it speak to you with the right words in every language.",
                        color = TextSecondary, fontSize = 11.sp, lineHeight = 15.sp
                    )
                    Text("Who do you want to talk to?", color = NeonPurple, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        CompanionType.values().forEach { t ->
                            val allowed = age == null || CompanionPolicy.typeAllowed(t, age)
                            FilterChip(
                                selected = type == t,
                                onClick = { type = t },
                                enabled = allowed,
                                label = { Text(t.emoji + " " + t.label) }
                            )
                        }
                    }
                    if (type == CompanionType.BEST_FRIEND) {
                        Text("Your best friend is", color = NeonPurple, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CompanionGender.values().forEach { g ->
                                FilterChip(
                                    selected = (friendGender ?: userGender) == g,
                                    onClick = { friendGender = g },
                                    label = { Text(g.label) }
                                )
                            }
                        }
                    }
                    if (isMinor) {
                        Text(
                            "You are under 18, so family and friend characters are available. Girlfriend and boyfriend characters are for adults only.",
                            color = TextSecondary,
                            fontSize = 12.sp,
                            lineHeight = 16.sp
                        )
                    }
                    OutlinedTextField(
                        value = charName,
                        onValueChange = { charName = it.take(40) },
                        label = { Text("Character name (what should I be called?)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (isAdult && type.romantic) {
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { romantic = !romantic },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = romantic, onCheckedChange = { romantic = it })
                            Text(
                                "Flirty and romantic talk (always respectful, never explicit)",
                                color = TextPrimary,
                                fontSize = 13.sp,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    Text("Languages you want to talk in", color = NeonPurple, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    Text(
                        if (langs.isEmpty()) "Tap one or more. Your first pick is the main language, and I will reply in whichever one you speak."
                        else "Main language: ${langs.first()}. I will reply in whichever of these you speak.",
                        color = TextSecondary,
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        COMPANION_LANGUAGES.forEach { l ->
                            val selected = l.name in langs
                            FilterChip(
                                selected = selected,
                                onClick = { langs = if (selected) langs - l.name else langs + l.name },
                                label = { Text(if (l.nativeName == l.name) l.name else l.name + " \u00B7 " + l.nativeName) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = profession,
                        onValueChange = { profession = it.take(60) },
                        label = { Text("Your profession (student, engineer, ...)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        "Privacy: what you share stays encrypted on this phone. It is not uploaded for storage and no one else can read it. " +
                            "Your latest messages are sent to Gemini only to write each reply.",
                        color = TextSecondary,
                        fontSize = 11.sp,
                        lineHeight = 15.sp
                    )
                }
                val err = error
                if (err != null) {
                    Text(err, color = WarmCoral, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss) { Text("Cancel", color = TextSecondary) }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = {
                        val a = ageText.toIntOrNull() ?: -1
                        when {
                            userName.isBlank() -> error = "Please tell me your name."
                            a < 0 -> error = "Please enter your age."
                            a < CompanionPolicy.MIN_AGE -> error = "Sorry, this feature is for people aged 13 and older."
                            a > CompanionPolicy.MAX_AGE -> error = "Please enter a valid age."
                            userGender == null -> error = "Please choose male or female."
                            charName.isBlank() -> error = "Please give your character a name."
                            langs.isEmpty() -> error = "Please pick at least one language."
                            else -> {
                                error = null
                                onSave(
                                    CompanionPolicy.sanitize(
                                        CompanionProfile(
                                            userName = userName,
                                            characterName = charName,
                                            type = type,
                                            age = a,
                                            languages = langs,
                                            profession = profession,
                                            romanticMode = romantic,
                                            userGender = userGender,
                                            characterGender = if (type == CompanionType.BEST_FRIEND) (friendGender ?: userGender) else null
                                        )
                                    )
                                )
                            }
                        }
                    }) {
                        Text(if (initial == null) "Start talking" else "Save")
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Chat screen
// ---------------------------------------------------------------------------------------------

private val MOOD_CHIPS: List<Pair<String, String>> = listOf(
    "\uD83D\uDE0A Happy" to "I'm feeling happy today",
    "\uD83D\uDE14 Sad" to "I'm feeling sad",
    "\uD83D\uDE1F Stressed" to "I'm stressed and worried",
    "\uD83D\uDE34 Tired" to "I'm so tired",
    "\uD83E\uDD70 Missing you" to "I'm missing you",
    "\uD83D\uDCAC Need advice" to "I need your advice"
)

@Composable
private fun ChatBubble(msg: CompanionMessage) {
    val mine = msg.fromUser
    val shape = RoundedCornerShape(
        topStart = 18.dp,
        topEnd = 18.dp,
        bottomStart = if (mine) 18.dp else 4.dp,
        bottomEnd = if (mine) 4.dp else 18.dp
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = 310.dp)
                .clip(shape)
                .background(if (mine) NeonViolet.copy(alpha = 0.55f) else GlassSurfaceElevated)
                .then(if (mine) Modifier else Modifier.border(BorderStroke(1.dp, WarmCoral.copy(alpha = 0.25f)), shape))
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Column {
                if (!mine && msg.speaker != null) {
                    Text(msg.speaker, color = WarmCoral, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
                Text(msg.text, color = TextPrimary, fontSize = 15.sp, lineHeight = 21.sp)
            }
        }
    }
}

@Composable
fun CompanionChatScreen(vm: CompanionViewModel, onBack: () -> Unit, onRunTask: (String, (String) -> Unit) -> Unit = { _, _ -> }) {
    val profile = vm.profile
    if (profile == null) {
        LaunchedEffect(Unit) { onBack() }
        Box(Modifier.fillMaxSize())
        return
    }

    val context = LocalContext.current
    val listState = rememberLazyListState()
    var input by remember { mutableStateOf("") }
    var menuOpen by remember { mutableStateOf(false) }
    var showEdit by remember { mutableStateOf(false) }
    var showClear by remember { mutableStateOf(false) }
    var showDelete by remember { mutableStateOf(false) }
    var showPrivacy by remember { mutableStateOf(false) }
    var showReach by remember { mutableStateOf(false) }
    var ttsReady by remember { mutableStateOf(false) }
    val openedAt = remember { System.currentTimeMillis() }
    // Voice is the main way to talk: open straight into a call (when the microphone is already allowed).
    val autoVoice = remember {
        CompanionStore.voiceFirst(context) &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }
    val primaryLang = profile.languages.firstOrNull() ?: "English"

    // ---- voice mode state ----
    var voiceMode by remember { mutableStateOf(false) }
    var voiceState by remember { mutableStateOf(VoiceState.PAUSED) }
    var heard by remember { mutableStateOf("") }
    var voiceNote by remember { mutableStateOf<String?>(null) }
    var foreground by remember { mutableStateOf(true) }
    val recogHolder = remember { arrayOfNulls<CompanionRecognizer>(1) }
    val troubles = remember { intArrayOf(0) }
    val checkedIn = remember { booleanArrayOf(false) }
    val seqAtSend = remember { intArrayOf(0) }
    // call controls
    var muted by remember { mutableStateOf(false) }
    var onHold by remember { mutableStateOf(false) }
    var speakerOn by remember { mutableStateOf(true) }
    var videoOn by remember { mutableStateOf(false) }
    var callStartedAt by remember { mutableStateOf(0L) }
    var elapsed by remember { mutableStateOf("00:00") }
    var speakingWho by remember { mutableStateOf<String?>(null) }
    var showGuests by remember { mutableStateOf(false) }
    val muteToken = remember { intArrayOf(0) }
    val muteNagged = remember { booleanArrayOf(false) }
    // [0] = hang up, [1] = hold/resume: set further down, used by the speech handler that is defined before them
    val callActions = remember { arrayOf<() -> Unit>({}, {}) }
    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bmp: android.graphics.Bitmap? ->
        if (bmp != null) {
            val out = java.io.ByteArrayOutputStream()
            bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, out)
            val b64 = android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP)
            if (voiceMode && !vm.thinking) { voiceState = VoiceState.THINKING; seqAtSend[0] = vm.replySeq }
            vm.sendPhoto(b64)
        }
    }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    // Private by design: no screenshots / screen recording of this chat, and it never shows over the lock screen.
    DisposableEffect(Unit) {
        val activity = context.findActivity()
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (activity != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            activity.setShowWhenLocked(false)
        }
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            if (activity != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                activity.setShowWhenLocked(true)
            }
        }
    }

    val tts = remember {
        TextToSpeech(context.applicationContext) { status -> ttsReady = status == TextToSpeech.SUCCESS }
    }
    // The natural online voice (falls back to the phone's own voice by itself when it cannot work).
    val cloud = remember { CompanionCloudVoice.Player(context.applicationContext) }
    val cloudScope = rememberCoroutineScope()
    val cloudSeq = remember { intArrayOf(0) }
    val cloudFails = remember { intArrayOf(0) }
    val fillerClips = remember { mutableListOf<CompanionCloudVoice.Clip>() }
    val onSpeechDone = remember { arrayOf<() -> Unit>({}) }
    fun stopSpeech() { cloudSeq[0]++; cloud.stop(); tts.stop() }
    DisposableEffect(Unit) {
        onDispose {
            cloudSeq[0]++
            cloud.stop()
            tts.stop()
            tts.shutdown()
        }
    }

    /** (pitch, speech rate) that suits who the character is. Same phone voice, different person. */
    val voiceFound = remember { booleanArrayOf(false) }
    val charGender = CompanionPolicy.characterGenderOf(profile)
    /** When the phone's voice names do not tell man from woman, shift the pitch so a man still sounds like a man and a woman like a woman. */
    fun genderPitchShift(): Float = when {
        voiceFound[0] || charGender == null -> 0f
        charGender == CompanionGender.FEMALE -> 0.10f
        else -> -0.12f
    }

    fun baseVoiceColour(): Pair<Float, Float> = when (profile.type) {
        CompanionType.AMMA -> 1.08f to 0.92f          // soft, unhurried, motherly
        CompanionType.NANNA -> 0.82f to 0.90f         // calm, steady
        CompanionType.SISTER -> 1.16f to 1.03f        // lively
        CompanionType.BROTHER -> 0.9f to 1.0f
        CompanionType.BEST_FRIEND -> 1.0f to 1.04f    // quick, casual
        CompanionType.GIRLFRIEND -> 1.12f to 0.96f
        CompanionType.BOYFRIEND -> 0.88f to 0.95f
    }

    fun voiceColour(): Pair<Float, Float> {
        val (pt, rt) = baseVoiceColour()
        // A best friend has no fixed gender, so give the friend the pitch of the chosen gender.
        val pitch = if (profile.type == CompanionType.BEST_FRIEND) pt + (if (charGender == CompanionGender.MALE) -0.04f else 0.04f) else pt
        return (pitch + genderPitchShift()).coerceIn(0.6f, 1.5f) to rt
    }

    val missingTag = remember { arrayOfNulls<String>(1) }
    val currentTag = remember { arrayOfNulls<String>(1) }

    fun installedVoices(loc: Locale): List<android.speech.tts.Voice> = runCatching {
        val all = tts.voices.orEmpty().filter {
            it.locale.language == loc.language && !it.features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)
        }
        all.filter { it.locale.country == loc.country }.ifEmpty { all }.sortedBy { it.name }
    }.getOrDefault(emptyList())

    fun voiceKey(loc: Locale) = profile.type.name + "_" + loc.language

    /** Each character gets a voice that fits: the one the user chose, else a man's or woman's voice by name, else the phone default. */
    fun applyCharacterVoice(loc: Locale) {
        runCatching {
            val pool = installedVoices(loc)
            if (pool.isEmpty()) return@runCatching
            val saved = CompanionStore.voiceChoice(context, voiceKey(loc))
            val chosen = pool.firstOrNull { it.name == saved }
                ?: CompanionVoices.pick(pool.map { it.name to it.quality }, profile.type, charGender)?.let { n -> pool.first { it.name == n } }
            voiceFound[0] = chosen != null
            if (chosen != null) tts.voice = chosen
        }
    }
    val installAsked = remember { booleanArrayOf(false) }

    /** The phone voice goes to the speaker or, with the earpiece selected, through the call stream. */
    fun outParams(): android.os.Bundle = com.vega.assistant.voice.VoiceBoost.prepare(context).also {
        it.putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, if (speakerOn) android.media.AudioManager.STREAM_MUSIC else android.media.AudioManager.STREAM_VOICE_CALL)
    }

    fun prepareVoice(text: String): String? {
        val plain = CompanionLang.forSpeech(CompanionLang.speakable(text))
        if (plain.isBlank()) return null
        val tag = CompanionLang.detectTag(plain, profile.languages)
        val loc = Locale.forLanguageTag(tag)
        var res = tts.setLanguage(loc)
        if (res < 0) res = tts.setLanguage(Locale(loc.language))   // some engines only list "te", not "te-IN"
        if (res < 0) { missingTag[0] = tag; return null }
        missingTag[0] = null
        currentTag[0] = tag
        applyCharacterVoice(loc)
        return plain
    }

    /** The character must speak the chosen language. If the phone has no voice for it, say so and open Android's voice-data installer once. */
    fun explainMissingVoice() {
        val tag = missingTag[0] ?: return
        val name = COMPANION_LANGUAGES.firstOrNull { it.tag == tag }?.name ?: tag
        val msg = "This phone has no $name voice installed, so " + profile.characterName + " cannot speak $name yet. " +
            "Install it in Settings > Text-to-speech > Install voice data, then try again."
        voiceNote = msg
        vm.postNotice(msg)
        if (!installAsked[0]) {
            installAsked[0] = true
            runCatching {
                context.startActivity(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }

    /**
     * Speaks like a person, not a reader: one sentence at a time with small natural pauses, a lift in the voice for
     * questions, a quicker pace for excited sentences and a slow, soft trailing off for "...". Only the LAST sentence
     * carries the id that makes the call go back to listening.
     */
    fun speakLocal(text: String): Boolean {
        if (!ttsReady) return false
        val plain = prepareVoice(text) ?: return false
        val (basePitch, baseRate) = voiceColour()
        val parts = plain.split(Regex("(?<=[.!?\\u2026\\u0964])\\s+")).map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { listOf(plain) }
        val params = outParams()
        var ok = true
        parts.forEachIndexed { i, sentence ->
            val question = sentence.endsWith("?")
            val excited = sentence.endsWith("!")
            val trailing = sentence.endsWith("...") || sentence.endsWith("\u2026")
            // each sentence gets its own small feeling (a laugh is brighter, tender words softer) and a tiny natural wobble
            val (dPitch, rMul) = CompanionVoices.prosody(sentence, kotlin.random.Random.nextFloat() * 2f - 1f)
            tts.setPitch((basePitch + dPitch + if (question) 0.06f else 0f).coerceIn(0.6f, 1.5f))
            tts.setSpeechRate((baseRate * rMul * (if (excited) 1.06f else if (trailing) 0.88f else 1f)).coerceIn(0.6f, 1.4f))
            val last = i == parts.lastIndex
            val mode = if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            if (tts.speak(sentence, mode, params, if (last) "companion_reply" else "companion_part$i") != TextToSpeech.SUCCESS) ok = false
            if (!last) tts.playSilentUtterance(if (trailing) 420L else if (question) 300L else 200L, TextToSpeech.QUEUE_ADD, "companion_pause$i")
        }
        return ok
    }

    fun cloudOn(): Boolean = ttsReady && vm.cloudVoice && cloudFails[0] < 3

    /** Speaks with the natural online voice. [onFallback] runs the phone's voice if that cannot work; [onDone] runs when it finished by itself. */
    fun speakCloud(
        text: String, onDone: () -> Unit, onFallback: () -> Unit,
        type: CompanionType = profile.type, gender: CompanionGender? = charGender
    ) {
        val plain = prepareVoice(text) ?: run { onFallback(); return }
        val mine = ++cloudSeq[0]
        val voice = CompanionCloudVoice.voiceFor(type, gender)
        val styled = CompanionCloudVoice.styled(type, plain)
        cloudScope.launch {
            val clip = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val key = vm.geminiKey()
                if (key.isBlank()) null else CompanionCloudVoice.synthesize(styled, voice, key)
            }
            if (cloudSeq[0] != mine) return@launch      // interrupted, or the call ended, while it was being made
            if (clip == null) { cloudFails[0]++; onFallback(); return@launch }
            cloudFails[0] = 0
            cloud.play(clip) { mainHandler.post { if (cloudSeq[0] == mine) onDone() } }
        }
    }

    /** A group call: each person says their line in their own voice, one after another. */
    fun speakLines(lines: List<Pair<String, String>>, idx: Int) {
        if (idx >= lines.size) { onSpeechDone[0](); return }
        val (who, t) = lines[idx]
        speakingWho = who
        val type = if (who.equals(profile.characterName, ignoreCase = true)) profile.type else (vm.guestType(who) ?: profile.type)
        speakCloud(
            t,
            onDone = { speakLines(lines, idx + 1) },
            onFallback = { if (!speakLocal(lines.drop(idx).joinToString(" ") { it.second })) onSpeechDone[0]() },
            type = type,
            gender = if (type == profile.type) charGender else null
        )
    }

    fun speak(text: String): Boolean {
        if (vm.guests.isNotEmpty() && vm.lastLines.isNotEmpty() && text == vm.lastReply && cloudOn()) {
            speakLines(vm.lastLines, 0)
            return true
        }
        if (!cloudOn()) return speakLocal(text)
        speakCloud(
            text,
            onDone = { onSpeechDone[0]() },
            onFallback = { if (!speakLocal(text)) onSpeechDone[0]() }
        )
        return true
    }

    /** The language the character is speaking right now (by what it last said), else the user's main language. */
    fun currentLangName(): String = COMPANION_LANGUAGES.firstOrNull { it.tag == currentTag[0] }?.name ?: primaryLang

    /** Makes two "hmm..." clips in the character's own voice at the start of a call, so a slow answer is never dead air. */
    fun prefetchFillers() {
        if (!cloudOn() || fillerClips.size >= 2) return
        val voice = CompanionCloudVoice.voiceFor(profile.type, charGender)
        val lang = currentLangName()
        cloudScope.launch {
            val key = vm.geminiKey()
            if (key.isBlank()) return@launch
            for (f in CompanionPhrases.fillers(lang).shuffled().take(2)) {
                val clip = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    CompanionCloudVoice.synthesize(CompanionCloudVoice.styled(profile.type, f), voice, key)
                } ?: break
                fillerClips.add(clip)
            }
        }
    }

    /** A small human sound while the answer is being thought of, so the call never goes dead-silent. */
    fun speakFiller() {
        if (!ttsReady) return
        if (cloudOn()) { fillerClips.randomOrNull()?.let { cloud.play(it) {} }; return }
        val plain = prepareVoice(CompanionPhrases.fillers(currentLangName()).random()) ?: return
        val (basePitch, baseRate) = voiceColour()
        tts.setPitch(basePitch); tts.setSpeechRate(baseRate * 0.9f)
        tts.speak(plain, TextToSpeech.QUEUE_FLUSH, outParams(), "companion_filler")
    }

    // ---- live voice conversation: listen -> think -> speak -> listen ... ----
    fun stopListening() {
        recogHolder[0]?.stop()
        recogHolder[0] = null
    }

    /** Muted for a while: a real person says "hello? are you on mute?" once. */
    fun scheduleMuteCheck() {
        if (!muted || muteNagged[0]) return
        val token = muteToken[0]
        mainHandler.postDelayed({
            if (token == muteToken[0] && muted && !onHold && voiceMode && foreground && !muteNagged[0] && voiceState == VoiceState.LISTENING) {
                val line = CompanionPhrases.mutedLine(currentLangName())
                if (line != null) {
                    muteNagged[0] = true
                    voiceState = VoiceState.SPEAKING
                    if (!speak(line)) voiceState = VoiceState.LISTENING
                }
            }
        }, 25_000L)
    }

    fun listenNow() {
        if (!voiceMode || !foreground) return
        speakingWho = null
        if (onHold) { stopListening(); voiceState = VoiceState.PAUSED; return }
        if (muted) { stopListening(); heard = ""; voiceState = VoiceState.LISTENING; scheduleMuteCheck(); return }
        stopListening()
        heard = ""
        voiceState = VoiceState.LISTENING
        val r = CompanionRecognizer(
            ctx = context,
            languageTag = CompanionLang.tagFor(primaryLang),
            otherTags = profile.languages.drop(1).map { CompanionLang.tagFor(it) },
            onPartial = { heard = it },
            onFinal = { text ->
                troubles[0] = 0
                heard = ""
                voiceNote = null
                if (CompanionCall.isHangup(text)) callActions[0]()                              // "okay bye": say goodbye and hang up
                else if (!onHold && CompanionCall.isHoldRequest(text)) callActions[1]()          // "one minute": put the line on hold
                else {
                    voiceState = VoiceState.THINKING
                    seqAtSend[0] = vm.replySeq
                    vm.send(text, companionVoiceHint(profile.languages))
                }
            },
            onSilence = {
                troubles[0]++
                var spokeCheckIn = false
                if (troubles[0] == 3 && !checkedIn[0] && ttsReady) {
                    // the line has been quiet for a while: a caring person says "hello? are you there?" once
                    checkedIn[0] = true
                    val lang = currentLangName()
                    val line = CompanionPhrases.areYouThere(lang).let {
                        // Hindi verbs follow the listener's gender
                        if (lang == "Hindi" && profile.userGender == CompanionGender.FEMALE) it.replace("\u0930\u0939\u0947", "\u0930\u0939\u0940") else it
                    }
                    val plain = prepareVoice(line)
                    if (plain != null) {
                        stopListening()
                        voiceState = VoiceState.SPEAKING
                        val (pt, rt) = voiceColour()
                        tts.setPitch(pt + 0.05f); tts.setSpeechRate(rt)
                        tts.speak(plain, TextToSpeech.QUEUE_FLUSH, outParams(), "companion_reply")
                        spokeCheckIn = true
                    }
                }
                if (spokeCheckIn) {
                    // the end of this line brings the microphone back
                } else
                if (troubles[0] >= 5) {
                    voiceState = VoiceState.PAUSED
                    voiceNote = "I stopped listening because it was quiet. Tap the circle when you want to talk."
                } else {
                    mainHandler.postDelayed({ if (voiceMode && voiceState == VoiceState.LISTENING) listenNow() }, 350L)
                }
            },
            onFatal = { msg ->
                voiceState = VoiceState.PAUSED
                voiceNote = msg
            }
        )
        recogHolder[0] = r
        r.start()
    }

    fun enterVoice() {
        stopSpeech()
        prefetchFillers()
        muted = false; onHold = false; videoOn = false
        callStartedAt = System.currentTimeMillis()
        elapsed = "00:00"
        voiceNote = null
        troubles[0] = 0
        voiceMode = true
        WakeBridge.companionVoiceActive = true
        WakeBridge.pauseWakeListening()
        checkedIn[0] = false
        // A real call rings for a moment, then the person picks up and speaks first ("Hello kanna!").
        if (vm.canPickUp()) {
            voiceState = VoiceState.THINKING
            val incoming = CompanionCallFlag.incoming   // they answered the character's own call: no ringing needed
            if (!incoming) runCatching {
                val tg = android.media.ToneGenerator(android.media.AudioManager.STREAM_VOICE_CALL, 70)
                tg.startTone(android.media.ToneGenerator.TONE_SUP_RINGTONE, 1700)
                mainHandler.postDelayed({ runCatching { tg.release() } }, 2000L)
            }
            mainHandler.postDelayed({
                if (voiceMode) {
                    if (vm.pickUpCall()) { voiceState = VoiceState.THINKING; seqAtSend[0] = vm.replySeq } else listenNow()
                }
            }, if (incoming) 300L else 1900L)
        } else {
            mainHandler.postDelayed({ if (voiceMode) listenNow() }, 600L)
        }
    }

    fun leaveVoice() {
        if (voiceMode) vm.flushMemory()
        voiceMode = false
        muted = false; onHold = false; videoOn = false; speakingWho = null
        muteToken[0]++
        vm.clearGuests()
        stopListening()
        stopSpeech()
        WakeBridge.companionVoiceActive = false
        voiceState = VoiceState.PAUSED
        heard = ""
        voiceNote = null
    }

    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) enterVoice() else vm.postNotice("Please allow the microphone to talk with " + profile.characterName + ". You can still type.")
    }

    fun requestVoice() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) enterVoice()
        else micPermission.launch(Manifest.permission.RECORD_AUDIO)
    }

    val byeActive = remember { booleanArrayOf(false) }

    fun toggleMute() {
        muted = !muted
        muteNagged[0] = false
        muteToken[0]++
        if (muted) { stopListening(); heard = ""; scheduleMuteCheck() }
        else if (!onHold && voiceState != VoiceState.SPEAKING && voiceState != VoiceState.THINKING) { troubles[0] = 0; listenNow() }
    }

    /** Hold: the character is told to wait, goes quiet and nobody listens until you resume. */
    fun toggleHold() {
        if (!voiceMode) return
        val lang = currentLangName()
        if (!onHold) {
            onHold = true
            stopListening(); stopSpeech(); heard = ""
            val line = CompanionPhrases.holdLine(lang)
            if (line != null && ttsReady) { voiceState = VoiceState.SPEAKING; if (!speak(line)) voiceState = VoiceState.PAUSED }
            else voiceState = VoiceState.PAUSED
        } else {
            onHold = false
            troubles[0] = 0
            val line = CompanionPhrases.backLine(lang)
            if (line != null && ttsReady) { voiceState = VoiceState.SPEAKING; if (!speak(line)) listenNow() }
            else listenNow()
        }
    }

    fun toggleSpeaker() {
        speakerOn = !speakerOn
        cloud.speaker = speakerOn
    }

    /** Leaves the call screen and keeps a small "call ended" note with how long it lasted. */
    fun finishCall() {
        if (voiceMode) vm.postNotice("Call ended \u00B7 $elapsed")
        leaveVoice()
        onBack()
    }

    /** Ending a call like a person does: a short "okay, bye, take care" in the character's language, then the line closes. */
    fun endCall() {
        if (byeActive[0]) { byeActive[0] = false; finishCall(); return }
        val talked = voiceMode && vm.lastReplyAt >= openedAt && voiceState != VoiceState.THINKING
        val plain = if (ttsReady && talked) prepareVoice(CompanionPhrases.goodbye(currentLangName())) else null
        if (plain == null) { finishCall(); return }
        stopListening()
        heard = ""
        voiceNote = null
        voiceState = VoiceState.SPEAKING
        byeActive[0] = true
        val localBye = {
            val (pt, rt) = voiceColour()
            tts.setPitch(pt); tts.setSpeechRate(rt)
            tts.speak(plain, TextToSpeech.QUEUE_FLUSH, outParams(), "companion_bye")
            Unit
        }
        val viaCloud = cloudOn()
        if (viaCloud) {
            speakCloud(
                CompanionPhrases.goodbye(currentLangName()),
                onDone = { if (byeActive[0]) { byeActive[0] = false; finishCall() } },
                onFallback = { localBye() }
            )
        } else localBye()
        mainHandler.postDelayed({ if (byeActive[0]) { byeActive[0] = false; finishCall() } }, if (viaCloud) 10_000L else 5000L)
    }

    onSpeechDone[0] = { speakingWho = null; if (voiceMode && voiceState == VoiceState.SPEAKING) listenNow() }
    callActions[0] = { endCall() }
    callActions[1] = { toggleHold() }

    /** Cycles through the installed voices of the language, plays a sample, and remembers the choice for this character. */
    fun changeVoice() {
        if (!ttsReady) return
        val loc = Locale.forLanguageTag(currentTag[0] ?: CompanionLang.tagFor(primaryLang))
        val pool = installedVoices(loc)
        if (pool.isEmpty()) {
            voiceNote = "No other voices are installed for this language. You can add more in Settings > Text-to-speech."
            return
        }
        val cur = runCatching { tts.voice?.name }.getOrNull()
        val next = pool[(pool.indexOfFirst { it.name == cur } + 1).mod(pool.size)]
        CompanionStore.setVoiceChoice(context, voiceKey(loc), next.name)
        runCatching { tts.voice = next }
        voiceNote = "Voice " + (pool.indexOf(next) + 1) + " of " + pool.size + " for " + profile.characterName + ". Tap again to hear the next one."
        stopListening()
        voiceState = VoiceState.SPEAKING
        if (!speak(profile.characterName + ".")) listenNow()
    }

    fun onOrbTap() {
        when (voiceState) {
            VoiceState.SPEAKING -> { stopSpeech(); troubles[0] = 0; listenNow() }   // interrupt and talk
            VoiceState.LISTENING -> { stopListening(); voiceState = VoiceState.PAUSED }
            VoiceState.PAUSED -> { voiceNote = null; troubles[0] = 0; listenNow() }
            VoiceState.THINKING -> {}
        }
    }

    // When the character finishes speaking in voice mode, listen again without a tap.
    DisposableEffect(ttsReady) {
        if (ttsReady) {
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) {
                    if (utteranceId == "companion_bye") {
                        mainHandler.post { if (byeActive[0]) { byeActive[0] = false; finishCall() } }
                        return
                    }
                    if (utteranceId != "companion_reply") return   // a filler or a sentence in the middle: keep going
                    mainHandler.post { if (voiceMode && voiceState == VoiceState.SPEAKING) listenNow() }
                }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    if (utteranceId == "companion_bye") {
                        mainHandler.post { if (byeActive[0]) { byeActive[0] = false; finishCall() } }
                        return
                    }
                    if (utteranceId != null && utteranceId != "companion_reply" && !utteranceId.startsWith("companion_part")) return
                    mainHandler.post { if (voiceMode && voiceState == VoiceState.SPEAKING) listenNow() }
                }
            })
        }
        onDispose {}
    }

    // Free the microphone when the screen closes; pause the call while the app is in the background.
    DisposableEffect(Unit) {
        val owner = context.findActivity() as? LifecycleOwner
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE && voiceMode) {
                foreground = false
                stopListening()
                stopSpeech()
                voiceState = VoiceState.PAUSED
                WakeBridge.companionVoiceActive = false
            } else if (event == Lifecycle.Event.ON_RESUME && voiceMode && !foreground) {
                foreground = true
                WakeBridge.companionVoiceActive = true
                WakeBridge.pauseWakeListening()
                mainHandler.postDelayed({ if (voiceMode) listenNow() }, 600L)
            }
        }
        owner?.lifecycle?.addObserver(observer)
        onDispose {
            owner?.lifecycle?.removeObserver(observer)
            mainHandler.removeCallbacksAndMessages(null)
            stopListening()
            WakeBridge.companionVoiceActive = false
        }
    }

    val speechLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrBlank()) vm.send(spoken)
        }
    }

    fun startListening() {
        val others = ArrayList<String>()
        profile.languages.drop(1).forEach { others.add(CompanionLang.tagFor(it)) }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, CompanionLang.tagFor(primaryLang))
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Talk to " + profile.characterName)
            if (others.isNotEmpty()) putStringArrayListExtra("android.speech.extra.ADDITIONAL_LANGUAGES", others)
        }
        try {
            speechLauncher.launch(intent)
        } catch (e: Exception) {
            vm.postNotice("Voice input is not available on this phone. You can type instead.")
        }
    }

    fun sendTyped() {
        val t = input.trim()
        if (t.isEmpty()) return
        input = ""
        vm.send(t)
    }

    // Welcome the user, once per visit.
    LaunchedEffect(Unit) { vm.reloadFromStore(); if (!autoVoice) vm.greetIfNeeded() }
    LaunchedEffect(ttsReady) { if (ttsReady && autoVoice && !voiceMode) enterVoice() }
    LaunchedEffect(voiceMode, callStartedAt) {
        while (voiceMode) {
            elapsed = CompanionCall.duration(System.currentTimeMillis() - callStartedAt)
            delay(1000)
        }
    }

    // Speak new companion replies out loud (in the language they are written in).
    LaunchedEffect(vm.replySeq, ttsReady) {
        if (vm.replySeq > 0 && vm.lastReply.isNotBlank() && vm.lastReplyAt >= openedAt) {
            if (voiceMode) {
                if (foreground && !onHold) {
                    stopListening()
                    voiceState = VoiceState.SPEAKING
                    if (!speak(vm.lastReply)) { explainMissingVoice(); listenNow() }
                }
            } else if (vm.speakReplies) {
                if (!speak(vm.lastReply)) explainMissingVoice()
            }
        }
    }

    // Thinking takes a moment: a short "hmm..." after about a second and a half, like a person on a call.
    LaunchedEffect(voiceState, voiceMode) {
        if (voiceMode && voiceState == VoiceState.THINKING && ttsReady && foreground && !onHold) {
            delay(1500)
            if (voiceMode && voiceState == VoiceState.THINKING && vm.thinking) speakFiller()
            delay(3500)
            if (voiceMode && voiceState == VoiceState.THINKING && vm.thinking) speakFiller()
        }
    }

    // If a reply could not be written (no internet, busy...), the call goes back to listening instead of freezing.
    LaunchedEffect(vm.thinking) {
        if (voiceMode && !vm.thinking && voiceState == VoiceState.THINKING && vm.replySeq == seqAtSend[0]) {
            delay(1500)
            if (voiceMode && voiceState == VoiceState.THINKING) listenNow()
        }
    }

    // Keep the newest message in view.
    LaunchedEffect(vm.messages.size, vm.thinking) {
        val total = vm.messages.size + (if (vm.thinking) 1 else 0)
        if (total > 0) listState.animateScrollToItem(total - 1)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .imePadding()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp)
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextPrimary)
            }
            Box(
                modifier = Modifier.size(42.dp).clip(CircleShape).background(WarmCoral.copy(alpha = 0.2f)),
                contentAlignment = Alignment.Center
            ) {
                Text(profile.type.emoji, fontSize = 22.sp)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(profile.characterName, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 1)
                Text(
                    if (vm.thinking) "typing\u2026" else profile.type.label.substringBefore(" (") + " \u00B7 online",
                    color = if (vm.thinking) NeonCyan else TextSecondary, fontSize = 11.sp, maxLines = 1
                )
            }
            IconButton(onClick = {
                val turnOn = !vm.speakReplies
                vm.setSpeak(turnOn)
                if (!turnOn) stopSpeech()
            }) {
                Icon(
                    imageVector = if (vm.speakReplies) Icons.Default.VolumeUp else Icons.Default.VolumeOff,
                    contentDescription = "Speak replies",
                    tint = if (vm.speakReplies) NeonCyan else TextSecondary
                )
            }
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Default.MoreVert, contentDescription = "Menu", tint = TextPrimary)
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(text = { Text("Call and message settings") }, onClick = { menuOpen = false; showReach = true })
                    DropdownMenuItem(text = { Text("Edit profile") }, onClick = { menuOpen = false; showEdit = true })
                    DropdownMenuItem(text = { Text("Clear this chat") }, onClick = { menuOpen = false; showClear = true })
                    DropdownMenuItem(text = { Text("Privacy") }, onClick = { menuOpen = false; showPrivacy = true })
                    DropdownMenuItem(text = { Text("Delete all my data") }, onClick = { menuOpen = false; showDelete = true })
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.08f)))

        // Text / Voice
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
        ) {
            FilterChip(
                selected = !voiceMode,
                onClick = { if (voiceMode) leaveVoice() },
                label = { Text("\uD83D\uDCAC Text") }
            )
            FilterChip(
                selected = voiceMode,
                onClick = { if (!voiceMode) requestVoice() },
                label = { Text("\uD83C\uDF99 Voice") }
            )
        }

        if (voiceMode) {
            val participants = buildList {
                add(CallParticipant(profile.characterName, profile.type.emoji, speakingWho == profile.characterName))
                CompanionCall.names(profile, vm.guests).drop(1).forEachIndexed { i, n ->
                    add(CallParticipant(n, vm.guests[i].emoji, speakingWho == n))
                }
            }
            CompanionVoicePanel(
                profile = profile,
                female = charGender != CompanionGender.MALE,
                state = voiceState,
                heard = heard,
                lastReply = vm.lastReply,
                notice = voiceNote ?: vm.notice,
                elapsed = elapsed,
                muted = muted,
                onHold = onHold,
                speakerOn = speakerOn,
                video = videoOn,
                participants = participants,
                canAddPerson = !profile.type.romantic,
                onOrbTap = { onOrbTap() },
                onMute = { toggleMute() },
                onHoldToggle = { toggleHold() },
                onSpeaker = { toggleSpeaker() },
                onVideo = { videoOn = !videoOn },
                onAddPerson = { showGuests = true },
                onShowPhoto = { takePhoto.launch(null) },
                onChangeVoice = { changeVoice() },
                onKeyboard = { leaveVoice() },
                onEnd = { endCall() },
                modifier = Modifier.weight(1f)
            )
        } else {
        // Messages
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (vm.messages.isEmpty() && !vm.thinking) {
                Text(
                    "Say hi to ${profile.characterName} \uD83D\uDC97",
                    color = TextSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.Center)
                )
            }
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 12.dp)
            ) {
                items(vm.messages.size) { i ->
                    val m = vm.messages.getOrNull(i)
                    if (m != null) ChatBubble(m)
                }
                if (vm.thinking) {
                    item {
                        ChatBubble(CompanionMessage(fromUser = false, text = profile.characterName + " is typing\u2026"))
                    }
                }
            }
        }

        val notice = vm.notice
        if (notice != null) {
            Text(
                notice,
                color = WarmCoral,
                fontSize = 12.sp,
                modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp)
            )
        }

        // How are you feeling? quick taps
        LazyRow(
            modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(MOOD_CHIPS) { (label, text) ->
                AssistChip(
                    onClick = {
                        vm.send(
                            text,
                            "The message above was a quick feeling button written in English. Reply in $primaryLang, " +
                                "or in the language the user usually writes in."
                        )
                    },
                    label = { Text(label, fontSize = 12.sp) }
                )
            }
        }

        // Input
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = { Text("Talk to " + profile.characterName + "\u2026", color = TextSecondary) },
                maxLines = 4,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { sendTyped() }),
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = { startListening() }) {
                Icon(Icons.Default.Mic, contentDescription = "Speak", tint = NeonCyan)
            }
            IconButton(onClick = { sendTyped() }) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = WarmCoral)
            }
        }
        }
    }

    // The phone assistant runs the offered task (order, alarm...) only after the user's yes.
    DisposableEffect(Unit) {
        vm.taskRunner = onRunTask
        onDispose { vm.taskRunner = null }
    }
    val offer = vm.pendingAction
    if (offer != null) {
        AlertDialog(
            onDismissRequest = { vm.answerAction(false) },
            title = { Text(offer.title()) },
            text = {
                Text(
                    if (offer.kind == CompanionActions.Kind.ALARM || offer.kind == CompanionActions.Kind.REMINDER) "${profile.characterName} will set this on your phone."
                    else "${profile.characterName} will start this on your phone. It stops before any payment, so you confirm and pay yourself."
                )
            },
            confirmButton = { TextButton(onClick = { vm.answerAction(true) }) { Text("Yes, do it") } },
            dismissButton = { TextButton(onClick = { vm.answerAction(false) }) { Text("No thanks", color = TextSecondary) } }
        )
    }
    if (showGuests) {
        val options = CompanionType.values().filter { CompanionCall.canJoin(profile.type, it, vm.guests) }
        AlertDialog(
            onDismissRequest = { showGuests = false },
            title = { Text("Add to this call") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    vm.guests.forEach { g ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${g.emoji} ${CompanionCall.guestName(g)} is on the call", Modifier.weight(1f))
                            TextButton(onClick = { vm.leaveCall(g) }) { Text("Remove", color = TextSecondary) }
                        }
                    }
                    if (options.isEmpty() && vm.guests.isEmpty()) Text("No one else can join right now.")
                    options.forEach { t ->
                        TextButton(onClick = {
                            showGuests = false
                            if (voiceMode && !vm.thinking) { voiceState = VoiceState.THINKING; seqAtSend[0] = vm.replySeq }
                            vm.joinCall(t, companionVoiceHint(profile.languages))
                        }) { Text("${t.emoji} ${CompanionCall.guestName(t)}  (${CompanionCall.role(t)})") }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showGuests = false }) { Text("Done") } }
        )
    }
    if (showReach) {
        ReachOutDialog(vm = vm, name = profile.characterName, onDismiss = { showReach = false })
    }
    if (showEdit) {
        CompanionRegistrationDialog(
            initial = profile,
            onDismiss = { showEdit = false },
            onSave = { updated ->
                vm.saveProfile(updated)
                showEdit = false
            }
        )
    }
    if (showClear) {
        AlertDialog(
            onDismissRequest = { showClear = false },
            title = { Text("Clear this chat?") },
            text = { Text("The conversation, and what ${profile.characterName} remembered about you, will be erased from this phone. Your profile stays.") },
            confirmButton = {
                TextButton(onClick = { vm.clearChat(); showClear = false }) { Text("Clear", color = WarmCoral) }
            },
            dismissButton = { TextButton(onClick = { showClear = false }) { Text("Cancel") } }
        )
    }
    if (showDelete) {
        AlertDialog(
            onDismissRequest = { showDelete = false },
            title = { Text("Delete all my data?") },
            text = { Text("Your profile, every message and everything ${profile.characterName} remembered about you will be erased from this phone and your companion will be switched off. This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    showDelete = false
                    stopSpeech()
                    vm.deleteEverything()
                    onBack()
                }) { Text("Delete", color = WarmCoral) }
            },
            dismissButton = { TextButton(onClick = { showDelete = false }) { Text("Cancel") } }
        )
    }
    if (showPrivacy) {
        AlertDialog(
            onDismissRequest = { showPrivacy = false },
            title = { Text("Your chat is private") },
            text = {
                Text(
                    "Everything is saved only on this phone, encrypted with your phone's secure key.\n\n" +
                        "It is not uploaded for storage, not shared with anyone and not added to the assistant's memory.\n\n" +
                        "To write each reply, your latest messages and a few private notes ${profile.characterName} keeps about you are sent to Gemini with your own key. This app keeps no other copy.\n\n" +
                        "Screenshots are blocked here and the chat never shows over the lock screen.\n\n" +
                        "You can delete everything any time from the menu."
                )
            },
            confirmButton = { TextButton(onClick = { showPrivacy = false }) { Text("OK") } }
        )
    }
}


// ---------------------------------------------------------------------------------------------
// "Let the character message first" setting (OFF by default)
// ---------------------------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReachOutDialog(vm: CompanionViewModel, name: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) vm.setReachOut(true)
    }
    var voiceFirst by remember { mutableStateOf(CompanionStore.voiceFirst(context)) }
    var speakNudge by remember { mutableStateOf(CompanionStore.speakNudges(context)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Call and message settings") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Start with a voice call", fontWeight = FontWeight.SemiBold)
                        Text("$name rings, picks up and talks to you. Turn off to open the text chat instead.", fontSize = 12.sp, lineHeight = 16.sp)
                    }
                    Switch(checked = voiceFirst, onCheckedChange = { voiceFirst = it; CompanionStore.setVoiceFirst(context, it) })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Natural online voice", fontWeight = FontWeight.SemiBold)
                        Text("A much more human voice for $name. Needs internet; if it cannot work, your phone's own voice is used automatically.", fontSize = 12.sp, lineHeight = 16.sp)
                    }
                    Switch(checked = vm.cloudVoice, onCheckedChange = { vm.setCloudVoiceOn(it) })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Let $name message me first", fontWeight = FontWeight.SemiBold)
                        Text(
                            "Off by default. By default $name only talks when you do and never messages or calls on their own.",
                            fontSize = 12.sp, lineHeight = 16.sp
                        )
                    }
                    Switch(
                        checked = vm.reachOut,
                        onCheckedChange = { on ->
                            if (!on) vm.setReachOut(false)
                            else if (Build.VERSION.SDK_INT >= 33 &&
                                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                            ) askPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                            else vm.setReachOut(true)
                        }
                    )
                }
                if (vm.reachOut) {
                    Text("How often?", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = vm.nudgesPerDay == 1, onClick = { vm.setNudgesPerDayChoice(1) }, label = { Text("Once a day (evening)") })
                        FilterChip(selected = vm.nudgesPerDay == 2, onClick = { vm.setNudgesPerDayChoice(2) }, label = { Text("Morning and evening") })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Say it out loud", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            Text("$name speaks the message in their voice too, not only a notification. Silent when your phone is on silent or vibrate, in Do Not Disturb, in a call or playing music.", fontSize = 12.sp, lineHeight = 16.sp)
                        }
                        Switch(checked = speakNudge, onCheckedChange = { speakNudge = it; CompanionStore.setSpeakNudges(context, it) })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Ring me in the evening", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            Text("Off by default. Instead of a text, you get a call-style notification; tap Answer to talk. $name never calls without this on.", fontSize = 12.sp, lineHeight = 16.sp)
                        }
                        Switch(checked = vm.callMe, onCheckedChange = { vm.setCallMeOn(it) })
                    }
                    Text(
                        "$name writes at a slightly different time each day, never at night (10 pm to 8 am), never right after you chatted, " +
                            "and stops after two messages you did not answer until you write back. The message is a notification (and spoken if you leave \"Say it out loud\" on), and its text is hidden on the lock screen.",
                        fontSize = 12.sp, lineHeight = 16.sp
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } }
    )
}
