package com.vega.assistant.core

import androidx.room.Entity
import androidx.room.PrimaryKey
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import com.vega.assistant.ui.components.ParrotPrefs
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.Icon
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioRecord
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

// --- Merged from AssistantModels.kt ---
enum class AssistantState {
    IDLE, LISTENING, THINKING, SPEAKING
}

enum class AiEngineMode(val label: String) {
    GEMINI_CLOUD("Gemini Cloud"),
    GEMINI_LIVE("Gemini Live"),
    QWEN_OFFLINE("Qwen Offline"),
    AUTO_HYBRID("Auto (Online + Offline Fallback)")
}

enum class FeatureStatus(val label: String) {
    READY("Ready"),
    NEEDS_SETUP("Needs Setup"),
    PERMISSION_REQUIRED("Permission Required"),
    UNAVAILABLE("Unavailable")
}

enum class FeatureCategory(val label: String) {
    AI_VOICE("AI & Voice"),
    DEVICE_CONTROL("Device Control"),
    PHONE_CALLS("Phone & Calls"),
    MESSAGING_PAY("WhatsApp & Payments"),
    MEDIA_PRODUCTIVITY("Media, Reels & Notes"),
    SYSTEM_PRIVACY("Settings & Security")
}

data class VegaSettings(
    val assistantName: String = "Vega",
    val ownerName: String = "RK",
    val wakeWordEnabled: Boolean = true,
    val wakePhrase: String = "Hey Vega",
    val silentAutoListen: Boolean = true,
    val muteSpeechCueStreams: Boolean = true,
    val engineMode: AiEngineMode = AiEngineMode.AUTO_HYBRID,
    val geminiModel: String = "gemini-2.5-flash",
    val languageTag: String = "te-IN",
    val speechRate: Float = 1.04f,
    val speechPitch: Float = 1.02f,
    val selectedVoicePreset: String = "Google Studio",
    val selectedDeviceVoiceName: String = "",
    val onlyOwnerVoice: Boolean = true,
    val ownerVoiceEnergyBaseline: Float = 0f,
    val ownerVoiceprintCsv: String = "",
    val defaultCity: String = "Hanamkonda",
    val preferredMusicApp: String = "Spotify",
    val preferredUpiApp: String = "Google Pay",
    val reducedMotion: Boolean = false,
    val lowPerformanceMode: Boolean = false,
    val announceIncomingCalls: Boolean = true,
    val parrotCount: Int = 2,
    val parrotSpeed: Float = 1.0f,
    val onboardingCompleted: Boolean = false
)

data class FeatureItem(
    val id: String,
    val title: String,
    val category: FeatureCategory,
    val description: String,
    val voiceExamples: List<String>,
    val permissions: List<String>,
    val status: FeatureStatus,
    val statusReason: String
)

data class PendingActionProposal(
    val id: String,
    val kind: ActionKind,
    val title: String,
    val detail: String,
    val targetPackageOrUri: String? = null,
    val recipient: String? = null,
    val amount: String? = null,
    val messageBody: String? = null
)

enum class ActionKind {
    UPI_PAYMENT,
    WHATSAPP_MESSAGE,
    WHATSAPP_CALL,
    PHONE_CALL
}

@Entity(tableName = "chat_messages")
data class ChatMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sender: String,
    val text: String,
    val engineUsed: String = "Vega Core",
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "notes_reminders")
data class NoteReminderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: String,
    val content: String,
    val triggerAtMillis: Long? = null,
    val isCompleted: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "saved_contacts")
data class SavedContactEntity(
    @PrimaryKey val normalizedName: String,
    val displayName: String,
    val phoneNumber: String
)


data class VegaVoicePreset(
    val id: String,
    val title: String,
    val category: String,
    val rate: Float,
    val pitch: Float,
    val preferredLang: String? = null
)

val VEGA_VOICE_PRESETS: List<VegaVoicePreset> = listOf(
    VegaVoicePreset("google_studio", "Google Studio Voice", "Google Voice", 1.02f, 1.02f),
    VegaVoicePreset("google_neural", "Google Neural2 Clear", "Google Voice", 1.05f, 1.05f),
    VegaVoicePreset("google_wavenet", "Google WaveNet Warm", "Google Voice", 0.98f, 0.96f),
    VegaVoicePreset("google_chirp", "Google Chirp Conversational", "Google Voice", 1.06f, 1.04f),
    VegaVoicePreset("google_telugu", "Google Telugu Natural", "Google Voice", 0.96f, 1.04f, "te-IN"),
    VegaVoicePreset("google_hindi", "Google Hindi Expressive", "Google Voice", 1.00f, 1.02f, "hi-IN"),
    VegaVoicePreset("crisp_style", "Crisp Assistant", "Assistant Style", 1.06f, 1.08f, "en-IN"),
    VegaVoicePreset("smooth_style", "Smooth Assistant", "Assistant Style", 1.01f, 1.03f, "en-IN"),
    VegaVoicePreset("calm_style", "Calm Conversational", "Assistant Style", 1.00f, 0.98f, "en-IN"),
    VegaVoicePreset("vega_deep", "Vega Deep Resonant", "Assistant Style", 0.95f, 0.88f)
)

// --- Merged from KeystoreCryptoManager.kt ---
class KeystoreCryptoManager {
    private val keyAlias = "vega_secrets_aes_gcm_v1"
    private val keyStore: KeyStore by lazy { KeyStore.getInstance("AndroidKeyStore").apply { load(null) } }

    private fun getOrCreateKey(): SecretKey {
        val existing = try {
            keyStore.getEntry(keyAlias, null) as? KeyStore.SecretKeyEntry
        } catch (_: Exception) {
            // Key became unusable (e.g. restored backup / changed lock settings): recreate it.
            runCatching { keyStore.deleteEntry(keyAlias) }
            null
        }
        if (existing != null) return existing.secretKey

        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            "AndroidKeyStore"
        )
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    fun encrypt(plainText: String): String {
        if (plainText.isBlank()) return ""
        return try {
            doEncrypt(plainText)
        } catch (_: Exception) {
            // Retry once with a fresh key; never crash the app on Keystore problems.
            runCatching { keyStore.deleteEntry(keyAlias) }
            try { doEncrypt(plainText) } catch (_: Exception) { "" }
        }
    }

    private fun doEncrypt(plainText: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val cipherBytes = cipher.doFinal(plainText.toByteArray(StandardCharsets.UTF_8))
        val combined = ByteArray(1 + iv.size + cipherBytes.size)
        combined[0] = iv.size.toByte()
        System.arraycopy(iv, 0, combined, 1, iv.size)
        System.arraycopy(cipherBytes, 0, combined, 1 + iv.size, cipherBytes.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    fun decrypt(encoded: String): String {
        if (encoded.isBlank()) return ""
        return try {
            val combined = Base64.decode(encoded, Base64.NO_WRAP)
            val ivSize = combined[0].toInt() and 0xFF
            val iv = combined.copyOfRange(1, 1 + ivSize)
            val cipherBytes = combined.copyOfRange(1 + ivSize, combined.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(cipherBytes), StandardCharsets.UTF_8)
        } catch (_: Exception) {
            ""
        }
    }
}

// --- Merged from VegaDatabase.kt ---
@Dao
interface ChatDao {
    @Query("SELECT * FROM chat_messages ORDER BY id ASC LIMIT 250")
    fun observeMessages(): Flow<List<ChatMessageEntity>>

    @Insert
    suspend fun insert(msg: ChatMessageEntity)

    @Query("DELETE FROM chat_messages")
    suspend fun clearAll()
}

@Dao
interface NoteReminderDao {
    @Query("SELECT * FROM notes_reminders ORDER BY id DESC")
    fun observeAll(): Flow<List<NoteReminderEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: NoteReminderEntity): Long

    @Query("SELECT * FROM notes_reminders WHERE type = :type AND isCompleted = 0 ORDER BY id ASC")
    suspend fun getOpenByType(type: String): List<NoteReminderEntity>

    @Query("DELETE FROM notes_reminders WHERE type = :type")
    suspend fun deleteByType(type: String)

    @Query("SELECT * FROM notes_reminders WHERE type = 'reminder' AND isCompleted = 0 AND triggerAtMillis IS NOT NULL ORDER BY triggerAtMillis ASC")
    suspend fun getPendingReminders(): List<NoteReminderEntity>

    @Query("UPDATE notes_reminders SET isCompleted = 1 WHERE id = :id")
    suspend fun markCompleted(id: Long)

    @Query("DELETE FROM notes_reminders WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM notes_reminders")
    suspend fun clearAll()
}

@Dao
interface ContactDao {
    @Query("SELECT * FROM saved_contacts ORDER BY displayName ASC")
    fun observeContacts(): Flow<List<SavedContactEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(contact: SavedContactEntity)

    @Query("DELETE FROM saved_contacts")
    suspend fun clearAll()
}

@Database(
    entities = [ChatMessageEntity::class, NoteReminderEntity::class, SavedContactEntity::class],
    version = 1,
    exportSchema = false
)
abstract class VegaDatabase : RoomDatabase() {
    abstract fun chatDao(): ChatDao
    abstract fun noteReminderDao(): NoteReminderDao
    abstract fun contactDao(): ContactDao

    companion object {
        @Volatile
        private var INSTANCE: VegaDatabase? = null

        fun get(context: Context): VegaDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    VegaDatabase::class.java,
                    "vega_assistant.db"
                ).fallbackToDestructiveMigration().build().also { INSTANCE = it }
            }
    }
}

// --- Merged from SettingsDataStore.kt ---
private val Context.dataStore by preferencesDataStore(name = "vega_settings")

class SettingsDataStore(
    private val context: Context,
    private val crypto: KeystoreCryptoManager
) {
    private object Keys {
        val ASSISTANT_NAME = stringPreferencesKey("assistant_name")
        val NAME_MIGRATED = booleanPreferencesKey("assistant_name_migrated")
        val VOICE_PRESET = stringPreferencesKey("voice_preset")
        val DEVICE_VOICE_NAME = stringPreferencesKey("device_voice_name")
        val ONLY_OWNER_VOICE = booleanPreferencesKey("only_owner_voice")
        val OWNER_VOICE_ENERGY = floatPreferencesKey("owner_voice_energy")
        val OWNER_VOICEPRINT_CSV = stringPreferencesKey("owner_voiceprint_v2")
        val OWNER_NAME = stringPreferencesKey("owner_name")
        val WAKE_ENABLED = booleanPreferencesKey("wake_enabled")
        val WAKE_PHRASE = stringPreferencesKey("wake_phrase")
        val SILENT_AUTO_LISTEN = booleanPreferencesKey("silent_auto_listen")
        val MUTE_CUE_STREAMS = booleanPreferencesKey("mute_cue_streams")
        val ENGINE_MODE = stringPreferencesKey("engine_mode")
        val GEMINI_MODEL = stringPreferencesKey("gemini_model")
        val GEMINI_API_KEY_ENC = stringPreferencesKey("gemini_api_key_enc")
        val OPENAI_API_KEY_ENC = stringPreferencesKey("openai_api_key_enc")
        val VAULT_PASS_ENC = stringPreferencesKey("vault_pass_enc")
        val DEVICE_PIN_ENC = stringPreferencesKey("device_pin_enc")
        val LANG_TAG = stringPreferencesKey("lang_tag")
        val SPEECH_RATE = floatPreferencesKey("speech_rate")
        val SPEECH_PITCH = floatPreferencesKey("speech_pitch")
        val DEFAULT_CITY = stringPreferencesKey("default_city")
        val MUSIC_APP = stringPreferencesKey("music_app")
        val UPI_APP = stringPreferencesKey("upi_app")
        val REDUCED_MOTION = booleanPreferencesKey("reduced_motion")
        val LOW_PERF = booleanPreferencesKey("low_perf")
        val ANNOUNCE_CALLS = booleanPreferencesKey("announce_calls")
        val PARROT_COUNT = intPreferencesKey("parrot_count")
        val PARROT_SPEED = floatPreferencesKey("parrot_speed")
        val ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
    }

    val settingsFlow: Flow<VegaSettings> = context.dataStore.data.map { p: Preferences ->
        VegaSettings(
            assistantName = (p[Keys.ASSISTANT_NAME] ?: "Vega").ifBlank { "Vega" },
            selectedVoicePreset = p[Keys.VOICE_PRESET] ?: "Google Studio Voice",
            selectedDeviceVoiceName = p[Keys.DEVICE_VOICE_NAME] ?: "",
            onlyOwnerVoice = p[Keys.ONLY_OWNER_VOICE] ?: true,
            ownerVoiceEnergyBaseline = p[Keys.OWNER_VOICE_ENERGY] ?: 0f,
            ownerVoiceprintCsv = p[Keys.OWNER_VOICEPRINT_CSV] ?: "",
            ownerName = p[Keys.OWNER_NAME] ?: "RK",
            wakeWordEnabled = p[Keys.WAKE_ENABLED] ?: true,
            wakePhrase = p[Keys.WAKE_PHRASE] ?: "Hey Vega",
            silentAutoListen = p[Keys.SILENT_AUTO_LISTEN] ?: true,
            muteSpeechCueStreams = p[Keys.MUTE_CUE_STREAMS] ?: true,
            engineMode = runCatching {
                AiEngineMode.valueOf(p[Keys.ENGINE_MODE] ?: AiEngineMode.AUTO_HYBRID.name)
            }.getOrDefault(AiEngineMode.AUTO_HYBRID),
            geminiModel = p[Keys.GEMINI_MODEL] ?: "gemini-2.5-flash",
            languageTag = p[Keys.LANG_TAG] ?: "te-IN",
            speechRate = p[Keys.SPEECH_RATE] ?: 1.02f,
            speechPitch = p[Keys.SPEECH_PITCH] ?: 1.0f,
            defaultCity = p[Keys.DEFAULT_CITY] ?: "Hanamkonda",
            preferredMusicApp = p[Keys.MUSIC_APP] ?: "Spotify",
            preferredUpiApp = p[Keys.UPI_APP] ?: "Google Pay",
            reducedMotion = p[Keys.REDUCED_MOTION] ?: false,
            lowPerformanceMode = p[Keys.LOW_PERF] ?: false,
            announceIncomingCalls = p[Keys.ANNOUNCE_CALLS] ?: true,
            parrotCount = (p[Keys.PARROT_COUNT] ?: 2).coerceIn(ParrotPrefs.MIN_COUNT, ParrotPrefs.MAX_COUNT),
            parrotSpeed = (p[Keys.PARROT_SPEED] ?: 1.0f).coerceIn(ParrotPrefs.MIN_SPEED, ParrotPrefs.MAX_SPEED),
            onboardingCompleted = p[Keys.ONBOARDING_DONE] ?: false
        )
    }.onEach {
        AppName.set(it.assistantName)
        ParrotPrefs.set(it.parrotCount, it.parrotSpeed)
    }

    suspend fun getDecryptedApiKey(): String =
        crypto.decrypt(context.dataStore.data.first()[Keys.GEMINI_API_KEY_ENC] ?: "")

    suspend fun getOpenAiKey(): String =
        crypto.decrypt(context.dataStore.data.first()[Keys.OPENAI_API_KEY_ENC] ?: "")

    suspend fun saveOpenAiKey(plainKey: String) {
        context.dataStore.edit { p ->
            if (plainKey.isBlank()) p.remove(Keys.OPENAI_API_KEY_ENC)
            else p[Keys.OPENAI_API_KEY_ENC] = crypto.encrypt(plainKey.trim())
        }
    }

    suspend fun saveApiKey(plainKey: String) {
        context.dataStore.edit { p ->
            if (plainKey.isBlank()) p.remove(Keys.GEMINI_API_KEY_ENC)
            else p[Keys.GEMINI_API_KEY_ENC] = crypto.encrypt(plainKey.trim())
        }
    }

    suspend fun saveVaultPassphrase(plainPassphrase: String) {
        context.dataStore.edit { p ->
            if (plainPassphrase.isBlank()) p.remove(Keys.VAULT_PASS_ENC)
            else p[Keys.VAULT_PASS_ENC] = crypto.encrypt(plainPassphrase.trim())
        }
    }

    suspend fun saveDevicePin(plainPin: String) {
        context.dataStore.edit { p ->
            if (plainPin.isBlank()) p.remove(Keys.DEVICE_PIN_ENC)
            else p[Keys.DEVICE_PIN_ENC] = crypto.encrypt(plainPin.trim())
        }
    }

    suspend fun getDevicePin(): String =
        crypto.decrypt(context.dataStore.data.first()[Keys.DEVICE_PIN_ENC] ?: "")

    suspend fun hasVaultPassphrase(): Boolean =
        crypto.decrypt(context.dataStore.data.first()[Keys.VAULT_PASS_ENC] ?: "").isNotEmpty()

    suspend fun verifyVaultPassphrase(candidate: String): Boolean {
        val saved = crypto.decrypt(context.dataStore.data.first()[Keys.VAULT_PASS_ENC] ?: "")
        if (saved.isEmpty()) return true
        return saved.equals(candidate.trim(), ignoreCase = true)
    }

    suspend fun updateSettings(transform: (VegaSettings) -> VegaSettings) {
        val current = settingsFlow.first()
        val next = transform(current)
        context.dataStore.edit { p ->
            p[Keys.ASSISTANT_NAME] = next.assistantName
            p[Keys.NAME_MIGRATED] = true
            p[Keys.VOICE_PRESET] = next.selectedVoicePreset
            p[Keys.DEVICE_VOICE_NAME] = next.selectedDeviceVoiceName
            p[Keys.ONLY_OWNER_VOICE] = next.onlyOwnerVoice
            p[Keys.OWNER_VOICE_ENERGY] = next.ownerVoiceEnergyBaseline
            p[Keys.OWNER_VOICEPRINT_CSV] = next.ownerVoiceprintCsv
            p[Keys.OWNER_NAME] = next.ownerName
            p[Keys.WAKE_ENABLED] = next.wakeWordEnabled
            p[Keys.WAKE_PHRASE] = next.wakePhrase
            p[Keys.SILENT_AUTO_LISTEN] = next.silentAutoListen
            p[Keys.MUTE_CUE_STREAMS] = next.muteSpeechCueStreams
            p[Keys.ENGINE_MODE] = next.engineMode.name
            p[Keys.GEMINI_MODEL] = next.geminiModel
            p[Keys.LANG_TAG] = next.languageTag
            p[Keys.SPEECH_RATE] = next.speechRate
            p[Keys.SPEECH_PITCH] = next.speechPitch
            p[Keys.DEFAULT_CITY] = next.defaultCity
            p[Keys.MUSIC_APP] = next.preferredMusicApp
            p[Keys.UPI_APP] = next.preferredUpiApp
            p[Keys.REDUCED_MOTION] = next.reducedMotion
            p[Keys.LOW_PERF] = next.lowPerformanceMode
            p[Keys.ANNOUNCE_CALLS] = next.announceIncomingCalls
            p[Keys.PARROT_COUNT] = next.parrotCount.coerceIn(ParrotPrefs.MIN_COUNT, ParrotPrefs.MAX_COUNT)
            p[Keys.PARROT_SPEED] = next.parrotSpeed.coerceIn(ParrotPrefs.MIN_SPEED, ParrotPrefs.MAX_SPEED)
            p[Keys.ONBOARDING_DONE] = next.onboardingCompleted
        }
    }

    suspend fun clearAllData() {
        context.dataStore.edit { it.clear() }
    }
}

// --- Merged from CoreExtras.kt ---
// ---- from AppName.kt ----
/**
 * The assistant's name as typed in Settings. Every screen, notification, pop-up and spoken sentence reads it from here,
 * so changing the name once changes it everywhere. It is Compose state, so open screens update the moment it changes.
 */
object AppName {
    var current: String by mutableStateOf("Vega")
        private set

    fun set(name: String) {
        val n = name.trim().ifBlank { "Vega" }
        if (n != current) current = n
    }
}

// ---- from AppForeground.kt ----
/** True while Vega's own UI is on screen (set from MainActivity onStart/onStop). */
object AppForeground {
    @Volatile
    var visible: Boolean = false
}

// ---- from AudioRoute.kt ----
/**
 * v17: keeps Bluetooth earbuds in their high-quality music mode.
 * Earbuds drop to muffled phone-call quality when an app records from their microphone or plays with the
 * "voice communication" usage. So while earbuds or headphones are connected, the assistant records from the phone's own
 * microphone and plays its voice as a normal assistant stream.
 */
object AudioRoute {
    @Volatile var appContext: Context? = null

    private val privateTypes = setOf(
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_USB_HEADSET,
        26 // TYPE_BLE_HEADSET (API 31)
    )

    /** True when sound goes to earbuds / headphones instead of the phone speaker. */
    fun isPrivateOutput(): Boolean = runCatching {
        val am = appContext?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return@runCatching false
        am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in privateTypes }
    }.getOrDefault(false)

    /** Records from the phone's own microphone, never the earbud microphone. */
    fun preferBuiltInMic(rec: AudioRecord) {
        runCatching {
            val am = appContext?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            val mic = am.getDevices(AudioManager.GET_DEVICES_INPUTS).firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }
            if (mic != null) rec.setPreferredDevice(mic)
        }
    }

    /**
     * v17: after a command, put the sound back to normal music quality.
     * While she listens, the phone may switch Bluetooth earbuds to call mode (Bluetooth SCO, mono, muffled). That mode can
     * stay on after the command is done, so this ends it: audio mode back to normal, Bluetooth SCO off, and (Android 12+)
     * no forced communication device. It never touches a real phone call.
     */
    fun restoreNormalSound() {
        runCatching {
            val am = appContext?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            if (am.mode == AudioManager.MODE_IN_CALL || am.mode == AudioManager.MODE_RINGTONE) return
            if (am.mode != AudioManager.MODE_NORMAL) am.mode = AudioManager.MODE_NORMAL
            @Suppress("DEPRECATION")
            if (am.isBluetoothScoOn) {
                am.stopBluetoothSco()
                am.isBluetoothScoOn = false
            }
            if (android.os.Build.VERSION.SDK_INT >= 31) am.clearCommunicationDevice()
        }
    }
}

// ---- from AppIdentity.kt ----
/**
 * Keeps the home-screen icon in step with the assistant's name.
 *
 * Android does not let an app rename its own installed launcher icon, so Vega keeps ONE home-screen shortcut of her own
 * (label = the assistant's name, icon = a glowing orb with the name's first letter). The first time it is added the phone asks
 * once; after that every rename updates the label and the icon of that shortcut automatically, with no further question.
 */
object AppIdentity {
    private const val ID = "assistant_home_icon"
    private const val PREFS = "assistant_identity"
    private const val KEY_PROMPTED = "pin_prompted"

    /** Round orb icon: gradient background and the first letter of the name. Drawn full-bleed so it also works as an adaptive icon. */
    fun iconBitmap(name: String, size: Int = 432): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, size.toFloat(), size.toFloat(), Color.parseColor("#0EA5E9"), Color.parseColor("#7C3AED"), Shader.TileMode.CLAMP)
        }
        c.drawRect(0f, 0f, size.toFloat(), size.toFloat(), bg)
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = size * 0.035f; color = Color.argb(150, 255, 255, 255)
        }
        c.drawCircle(size / 2f, size / 2f, size * 0.30f, ring)
        val letter = name.trim().firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "A"
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; textSize = size * 0.34f; textAlign = Paint.Align.CENTER; isFakeBoldText = true
        }
        c.drawText(letter, size / 2f, size / 2f - (text.descent() + text.ascent()) / 2f, text)
        return bmp
    }

    private fun shortcut(ctx: Context, name: String): ShortcutInfo {
        val launch = Intent(ctx, com.vega.assistant.MainActivity::class.java).setAction(Intent.ACTION_MAIN)
        return ShortcutInfo.Builder(ctx, ID)
            .setShortLabel(name)
            .setLongLabel("Talk to $name")
            .setIcon(Icon.createWithAdaptiveBitmap(iconBitmap(name)))
            .setIntent(launch)
            .build()
    }

    /** Updates the long-press shortcut and the pinned home-screen icon (if the user added it) to the current name. */
    fun apply(ctx: Context, name: String) {
        runCatching {
            val sm = ctx.getSystemService(ShortcutManager::class.java) ?: return
            val sc = shortcut(ctx, name)
            sm.setDynamicShortcuts(listOf(sc))
            sm.updateShortcuts(listOf(sc))
        }
    }

    fun isPinned(ctx: Context): Boolean = runCatching {
        ctx.getSystemService(ShortcutManager::class.java)?.pinnedShortcuts?.any { it.id == ID } == true
    }.getOrDefault(false)

    /** Asks the phone (one confirmation) to add the named icon to the home screen. */
    fun requestPin(ctx: Context, name: String): Boolean = runCatching {
        val sm = ctx.getSystemService(ShortcutManager::class.java) ?: return false
        if (!sm.isRequestPinShortcutSupported) return false
        sm.requestPinShortcut(shortcut(ctx, name), null)
    }.getOrDefault(false)

    /** After a rename: refresh everything; if the icon was never added, offer it once. */
    fun onNameChanged(ctx: Context, name: String) {
        apply(ctx, name)
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!isPinned(ctx) && !prefs.getBoolean(KEY_PROMPTED, false)) {
            prefs.edit().putBoolean(KEY_PROMPTED, true).apply()
            requestPin(ctx, name)
        }
    }
}
