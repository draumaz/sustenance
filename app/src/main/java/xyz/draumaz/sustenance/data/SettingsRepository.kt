package xyz.draumaz.sustenance.data

import android.content.Context
import androidx.datastore.core.DataMigration
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import xyz.draumaz.sustenance.util.AiAnalyzers
import org.json.JSONArray
import org.json.JSONObject
import xyz.draumaz.sustenance.R
import xyz.draumaz.sustenance.util.AiProviders
import xyz.draumaz.sustenance.util.GeminiManager
import java.util.Locale
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore by preferencesDataStore(name = "sustenance_settings")

/** Preferred display unit for body weight. Defaults to the device's region (lbs in US/LR/MM, kg elsewhere). */
enum class WeightUnit(val storageKey: String, val unitRes: Int) {
    LB("lb", R.string.unit_lb),
    KG("kg", R.string.unit_kg);

    /** Converts a canonical kilogram value into this display unit. */
    fun fromKg(kg: Float): Float = if (this == LB) (kg / KG_PER_LB).toFloat() else kg

    /** Converts a value in this display unit into canonical kilograms for storage/sync. */
    fun toKg(value: Float): Float = if (this == LB) (value * KG_PER_LB).toFloat() else value

    companion object {
        private const val KG_PER_LB = 0.45359237
        private val IMPERIAL_REGIONS = setOf("US", "LR", "MM")

        fun defaultForRegion(locale: Locale = Locale.getDefault()): WeightUnit =
            if (locale.country.uppercase(Locale.ROOT) in IMPERIAL_REGIONS) LB else KG

        fun fromStored(value: String?): WeightUnit? =
            entries.firstOrNull { it.storageKey.equals(value, ignoreCase = true) }
    }
}

/** How the app reacts when the same food is logged again within the binge-check window. */
enum class BingeCheckMode(val storageKey: String) {
    OFF("off"),
    GENTLE("gentle"),
    STRICT("strict");

    companion object {
        fun fromStored(value: String?): BingeCheckMode? =
            entries.firstOrNull { it.storageKey == value }
    }
}

/** Result of the last "verify" tap in Settings. Stored as its lowercase name. */
enum class VerificationStatus {
    IDLE, SUCCESS, ERROR;

    companion object {
        fun fromStored(value: String?): VerificationStatus =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: IDLE
    }
}

private val apiKeyKey = stringPreferencesKey("api_key")

// Keys for the chat providers added alongside Gemini. Every key lives in the secrets store like
// the Gemini one; "google" reuses apiKeyKey because AI Studio's OpenAI-compatible endpoint takes
// the same key the native Gemini SDK uses.
private val openRouterApiKeyKey = stringPreferencesKey("openrouter_api_key")
private val selfHostedUrlKey = stringPreferencesKey("self_hosted_url")
private val selfHostedApiKey = stringPreferencesKey("self_hosted_api_key")
private val openAiApiKeyKey = stringPreferencesKey("openai_api_key")
private val anthropicApiKeyKey = stringPreferencesKey("anthropic_api_key")
private val syncServerTokenKey = stringPreferencesKey("sync_server_token")
private val aiProviderKey = stringPreferencesKey("ai_provider")

// The Gemini API key lives in its own file so it can be excluded from backups (see
// res/xml/data_extraction_rules.xml). Older installs kept it in sustenance_settings; move it over.
private val Context.secretsDataStore by preferencesDataStore(
    name = "sustenance_secrets",
    produceMigrations = { context ->
        listOf(object : DataMigration<Preferences> {
            override suspend fun shouldMigrate(currentData: Preferences) =
                currentData[apiKeyKey] == null &&
                    context.settingsDataStore.data.first()[apiKeyKey] != null

            override suspend fun migrate(currentData: Preferences): Preferences {
                val legacyKey = context.settingsDataStore.data.first()[apiKeyKey]
                return currentData.toMutablePreferences().apply {
                    if (legacyKey != null) this[apiKeyKey] = legacyKey
                }
            }

            override suspend fun cleanUp() {
                context.settingsDataStore.edit { it.remove(apiKeyKey) }
            }
        })
    },
)

class SettingsRepository(private val context: Context) {
    private val dynamicColorKey = booleanPreferencesKey("dynamic_color")
    private val weightUnitKey = stringPreferencesKey("weight_unit")
    private val ketoModeKey = booleanPreferencesKey("keto_mode")
    private val lastLogTimerEnabledKey = booleanPreferencesKey("last_log_timer_enabled")
    private val judgementalModeKey = booleanPreferencesKey("judgemental_mode")
    private val bingeCheckModeKey = stringPreferencesKey("binge_check_mode")
    private val bingeCheckEnabledKey = booleanPreferencesKey("binge_check_enabled")
    // Barcode requests are a per-device network preference.
    private val barcodeKey = booleanPreferencesKey("barcode_lookup")
    val barcodeLookup = context.settingsDataStore.data.map { it[barcodeKey] ?: true }
    suspend fun setBarcodeLookup(enabled: Boolean) {
        context.settingsDataStore.edit { it[barcodeKey] = enabled }
    }

    // Consent to share food details is local to this installation. Keep it out of
    // settings sync and Android backups, even when both devices have Tabletka.
    private val autoLogCaffeineKey = booleanPreferencesKey("auto_log_caffeine")
    val autoLogCaffeine = context.secretsDataStore.data.map { it[autoLogCaffeineKey] ?: false }

    suspend fun setAutoLogCaffeine(enabled: Boolean) {
        context.secretsDataStore.edit { it[autoLogCaffeineKey] = enabled }
    }

    private val alwaysBatchKey = booleanPreferencesKey("always_batch")
    private val gramIncrementEnabledKey = booleanPreferencesKey("gram_increment_enabled")
    private val gramIncrementKey = androidx.datastore.preferences.core.intPreferencesKey("gram_increment")
    private val calorieFastEnabledKey = booleanPreferencesKey("calorie_fast_enabled")
    private val calorieFastKcalKey = androidx.datastore.preferences.core.intPreferencesKey("calorie_fast_kcal")
    private val fastBreakingCaloriesKey = androidx.datastore.preferences.core.intPreferencesKey("fast_breaking_calories")
    private val fastingGoalHoursKey = androidx.datastore.preferences.core.floatPreferencesKey("fasting_goal_hours_v2")
    private val fastingGoalHoursOldKey = androidx.datastore.preferences.core.intPreferencesKey("fasting_goal_hours")
    private val fastingNotificationsEnabledKey = booleanPreferencesKey("fasting_notifications_enabled")
    private val lastFastingNotificationTimeKey = androidx.datastore.preferences.core.longPreferencesKey("last_fasting_notification_time")
    private val caloricBalanceNotificationsEnabledKey = booleanPreferencesKey("caloric_balance_notifications_enabled")
    private val lastCaloricBalanceNotificationDateKey = stringPreferencesKey("last_caloric_balance_notification_date")
    private val strictFastingEnabledKey = booleanPreferencesKey("strict_fasting_enabled")
    private val strictFastingStartKey = stringPreferencesKey("strict_fasting_start")
    private val strictFastingStopKey = stringPreferencesKey("strict_fasting_stop")
    private val apiKeyEnabledKey = booleanPreferencesKey("api_key_enabled")
    private val apiKeyVerificationStatusKey = stringPreferencesKey("api_key_verification_status")
    private val geminiModelKey = stringPreferencesKey("gemini_model")
    private val geminiModelVerificationStatusKey = stringPreferencesKey("gemini_model_verification_status")
    private val openRouterModelKey = stringPreferencesKey("model_openrouter")
    private val selfHostedModelKey = stringPreferencesKey("model_self_hosted")
    private val openAiModelKey = stringPreferencesKey("model_openai")
    private val anthropicModelKey = stringPreferencesKey("model_anthropic")
    private val pinnedHistoryItemsKey = stringSetPreferencesKey("pinned_history_items")
    private val goalSetupPendingKey = booleanPreferencesKey("goal_setup_pending")
    private val goalSetupDeferredKey = booleanPreferencesKey("goal_setup_deferred")
    private val syncServerEnabledKey = booleanPreferencesKey("sync_server_enabled")
    private val syncServerUrlKey = stringPreferencesKey("sync_server_url")
    private val syncServerVerificationStatusKey = stringPreferencesKey("sync_server_verification_status")
    private val syncServerGoalsEnabledKey = booleanPreferencesKey("sync_server_sync_goals")
    private val syncServerGoalsNeedsPullKey = booleanPreferencesKey("sync_server_goals_needs_pull")
    private val syncServerSettingsEnabledKey = booleanPreferencesKey("sync_server_sync_settings")
    private val syncServerSettingsNeedsPullKey = booleanPreferencesKey("sync_server_settings_needs_pull")
    private val settingsUpdatedAtKey = longPreferencesKey("settings_updated_at")

    /** Invoked after a local syncable preference edit so the sync worker can push immediately. */
    @Volatile
    var onLocalSettingsChanged: (() -> Unit)? = null

    val dynamicColor: Flow<Boolean> = context.settingsDataStore.data.map { prefs ->
        prefs[dynamicColorKey] ?: false
    }

    val weightUnit: Flow<WeightUnit> = context.settingsDataStore.data.map { prefs ->
        WeightUnit.fromStored(prefs[weightUnitKey]) ?: WeightUnit.defaultForRegion()
    }

    val ketoMode: Flow<Boolean> = context.settingsDataStore.data.map { prefs ->
        prefs[ketoModeKey] ?: false
    }

    val lastLogTimerEnabled: Flow<Boolean> = context.settingsDataStore.data.map { prefs ->
        prefs[lastLogTimerEnabledKey] ?: false
    }

    val judgementalMode: Flow<Boolean> = context.settingsDataStore.data.map { prefs ->
        prefs[judgementalModeKey] ?: false
    }

    val bingeCheckMode: Flow<BingeCheckMode> = context.settingsDataStore.data.map { prefs ->
        BingeCheckMode.fromStored(prefs[bingeCheckModeKey])
            ?: if (prefs[bingeCheckEnabledKey] == false) BingeCheckMode.OFF else BingeCheckMode.GENTLE
    }

    /** Open the camera from +Log straight into batch mode. */
    val alwaysBatch: Flow<Boolean> = context.settingsDataStore.data.map { prefs ->
        prefs[alwaysBatchKey] ?: true
    }

    val gramIncrementEnabled: Flow<Boolean> = context.settingsDataStore.data.map { prefs ->
        prefs[gramIncrementEnabledKey] ?: false
    }

    /** The custom +/− step in grams, or null when none is set: the buttons then step by one serving. */
    val gramIncrement: Flow<Int?> = context.settingsDataStore.data.map { prefs ->
        prefs[gramIncrementKey]?.takeIf { it > 0 }
    }

    val fastBreakingCalories: Flow<Int> = context.settingsDataStore.data.map { prefs ->
        prefs[fastBreakingCaloriesKey] ?: 0
    }

    private fun Preferences.fastHours() = this[fastingGoalHoursKey] ?: this[fastingGoalHoursOldKey]?.toFloat() ?: 16f

    val fastingGoalHours: Flow<Float> = context.settingsDataStore.data.map { it.fastHours() }

    // Older settings used a nonzero limit as the switch.
    private fun Preferences.calorieFastEnabled() =
        this[calorieFastEnabledKey] ?: ((this[calorieFastKcalKey] ?: 0) > 0)

    suspend fun setCalorieFastEnabled(enabled: Boolean) {
        editSyncable { it[calorieFastEnabledKey] = enabled }
    }

    val calorieFastRule = context.settingsDataStore.data.map { prefs ->
        CalorieFastRule(
            kcal = prefs[calorieFastKcalKey] ?: 0,
            hours = prefs.fastHours(),
            enabled = prefs.calorieFastEnabled(),
            fastBreakingCalories = prefs[fastBreakingCaloriesKey] ?: 0,
        )
    }

    suspend fun setCalorieFastKcal(kcal: Int) {
        editSyncable { prefs -> prefs[calorieFastKcalKey] = kcal.coerceAtLeast(0) }
    }

    val fastingNotificationsEnabled: Flow<Boolean> = context.settingsDataStore.data.map { prefs ->
        prefs[fastingNotificationsEnabledKey] ?: false
    }

    val lastFastingNotificationTime: Flow<Long> = context.settingsDataStore.data.map { prefs ->
        prefs[lastFastingNotificationTimeKey] ?: 0L
    }

    val caloricBalanceNotificationsEnabled: Flow<Boolean> = context.settingsDataStore.data.map { prefs ->
        prefs[caloricBalanceNotificationsEnabledKey] ?: false
    }

    val lastCaloricBalanceNotificationDate: Flow<String> = context.settingsDataStore.data.map { prefs ->
        prefs[lastCaloricBalanceNotificationDateKey] ?: ""
    }

    /**
     * Strict fasting: while the clock sits inside the daily window below, the app behaves as if
     * photo logging were off and re-logging a previously logged food is blocked too. Times are
     * "HH:mm"; a stop at or before the start wraps past midnight (an overnight fast). Missing
     * or unparseable times leave the mode inert rather than blocking everything.
     */
    val strictFastingEnabled: Flow<Boolean> = context.settingsDataStore.data.map { prefs ->
        prefs[strictFastingEnabledKey] ?: false
    }

    val strictFastingStart: Flow<String> = context.settingsDataStore.data.map { prefs ->
        prefs[strictFastingStartKey] ?: ""
    }

    val strictFastingStop: Flow<String> = context.settingsDataStore.data.map { prefs ->
        prefs[strictFastingStopKey] ?: ""
    }

    val apiKeyEnabled: Flow<Boolean> = context.settingsDataStore.data.map { prefs ->
        prefs[apiKeyEnabledKey] ?: false
    }

    val apiKey: Flow<String> = context.secretsDataStore.data.map { prefs ->
        prefs[apiKeyKey] ?: ""
    }

    val apiKeyVerificationStatus: Flow<VerificationStatus> = context.settingsDataStore.data.map { prefs ->
        VerificationStatus.fromStored(prefs[apiKeyVerificationStatusKey])
    }

    val geminiModel: Flow<String> = context.settingsDataStore.data.map { prefs ->
        prefs[geminiModelKey] ?: GeminiManager.DEFAULT_MODEL
    }

    val geminiModelVerificationStatus: Flow<VerificationStatus> = context.settingsDataStore.data.map { prefs ->
        VerificationStatus.fromStored(prefs[geminiModelVerificationStatusKey])
    }

    /**
     * The provider food logging and the day summary run through. Defaults to Gemini so existing
     * installs keep their configured key and model untouched.
     */
    val aiProvider: Flow<String> = context.settingsDataStore.data.map { prefs ->
        prefs[aiProviderKey] ?: AiProviders.PROVIDER_GEMINI
    }

    val selfHostedUrl = context.secretsDataStore.data.map { it[selfHostedUrlKey].orEmpty() }

    suspend fun setSelfHostedUrl(url: String) {
        context.secretsDataStore.edit { prefs ->
            // A key entered for one server must never follow an endpoint edit to another.
            if (AiProviders.normalizeUrl(prefs[selfHostedUrlKey]) != AiProviders.normalizeUrl(url)) {
                prefs.remove(selfHostedApiKey)
            }
            prefs[selfHostedUrlKey] = url
        }
    }

    data class AiConfig(val provider: String, val model: String, private val key: String, private val url: String) {
        fun analyzer() = AiAnalyzers.forProvider(provider, key, model, url)
        override fun toString() = "AiConfig(provider=$provider)"
    }

    // Resolve the selected provider and its credentials together. Independent collectors
    // could briefly send the previous provider's key to a newly selected server.
    val aiConfig: Flow<AiConfig?> = combine(context.settingsDataStore.data, context.secretsDataStore.data) { prefs, secrets ->
        if (prefs[apiKeyEnabledKey] != true) return@combine null
        val provider = prefs[aiProviderKey] ?: AiProviders.PROVIDER_GEMINI
        val model = prefs[modelKeyFor(provider)].orEmpty().trim()
        val key = secrets[secretKeyFor(provider)].orEmpty().trim()
        val url = if (provider == AiProviders.PROVIDER_SELF_HOSTED) secrets[selfHostedUrlKey].orEmpty() else ""
        if (!AiAnalyzers.isConfigured(provider, key, model, url)) return@combine null
        AiConfig(provider, model, key, url)
    }.distinctUntilChanged()

    /** The key for [providerId]; "gemini" and "google" share the one AI Studio key. */
    fun apiKeyFor(providerId: String): Flow<String> = context.secretsDataStore.data.map { prefs ->
        prefs[secretKeyFor(providerId)] ?: ""
    }

    /** The model for [providerId] as entered in Settings (Gemini without its "gemini-" prefix). */
    fun modelFor(providerId: String): Flow<String> = context.settingsDataStore.data.map { prefs ->
        prefs[modelKeyFor(providerId)] ?: ""
    }

    /**
     * The last "verify" result for [providerId]'s key or model. Gemini keeps its original two
     * keys so an existing install's status survives; other providers get per-provider keys.
     */
    fun apiKeyVerificationStatusFor(providerId: String): Flow<VerificationStatus> =
        if (providerId == AiProviders.PROVIDER_GEMINI) apiKeyVerificationStatus
        else statusFlow("ai_key_status_$providerId")

    fun modelVerificationStatusFor(providerId: String): Flow<VerificationStatus> =
        if (providerId == AiProviders.PROVIDER_GEMINI) geminiModelVerificationStatus
        else statusFlow("ai_model_status_$providerId")

    private fun statusFlow(key: String): Flow<VerificationStatus> =
        context.settingsDataStore.data.map { prefs ->
            VerificationStatus.fromStored(prefs[stringPreferencesKey(key)])
        }

    private fun secretKeyFor(providerId: String) = when (providerId) {
        AiProviders.PROVIDER_OPENROUTER -> openRouterApiKeyKey
        AiProviders.PROVIDER_SELF_HOSTED -> selfHostedApiKey
        AiProviders.PROVIDER_OPENAI -> openAiApiKeyKey
        AiProviders.PROVIDER_ANTHROPIC -> anthropicApiKeyKey
        // Gemini's key is the AI Studio key; everything else has its own.
        else -> apiKeyKey
    }

    private fun modelKeyFor(providerId: String) = when (providerId) {
        AiProviders.PROVIDER_GEMINI -> geminiModelKey
        AiProviders.PROVIDER_OPENROUTER -> openRouterModelKey
        AiProviders.PROVIDER_SELF_HOSTED -> selfHostedModelKey
        AiProviders.PROVIDER_OPENAI -> openAiModelKey
        AiProviders.PROVIDER_ANTHROPIC -> anthropicModelKey
        else -> geminiModelKey
    }

    val pinnedHistoryItems: Flow<Set<String>> = context.settingsDataStore.data.map { prefs ->
        prefs[pinnedHistoryItemsKey] ?: emptySet()
    }

    val syncServerEnabled: Flow<Boolean> = context.settingsDataStore.data.map { prefs ->
        prefs[syncServerEnabledKey] ?: false
    }

    val syncServerUrl: Flow<String> = context.settingsDataStore.data.map { prefs ->
        prefs[syncServerUrlKey] ?: ""
    }

    val syncServerToken: Flow<String> = context.secretsDataStore.data.map { prefs ->
        prefs[syncServerTokenKey] ?: ""
    }

    val syncServerVerificationStatus: Flow<VerificationStatus> = context.settingsDataStore.data.map { prefs ->
        VerificationStatus.fromStored(prefs[syncServerVerificationStatusKey])
    }

    val syncServerGoalsEnabled: Flow<Boolean> = context.settingsDataStore.data.map { prefs ->
        prefs[syncServerGoalsEnabledKey] ?: true
    }

    val syncServerGoalsNeedsPull: Flow<Boolean> = context.settingsDataStore.data.map { prefs ->
        prefs[syncServerGoalsNeedsPullKey] ?: true
    }

    val syncServerSettingsEnabled: Flow<Boolean> = context.settingsDataStore.data.map { prefs ->
        prefs[syncServerSettingsEnabledKey] ?: false
    }

    val syncServerSettingsNeedsPull: Flow<Boolean> = context.settingsDataStore.data.map { prefs ->
        prefs[syncServerSettingsNeedsPullKey] ?: false
    }

    suspend fun setSyncServerEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { prefs -> prefs[syncServerEnabledKey] = enabled }
    }

    suspend fun setSyncServerGoalsEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { prefs ->
            prefs[syncServerGoalsEnabledKey] = enabled
            // Enabling goals sync always checks the server first and pulls if goals exist,
            // rather than overwriting the server with this device's local targets.
            prefs[syncServerGoalsNeedsPullKey] = enabled
        }
    }

    suspend fun markSyncServerGoalsPulled() {
        context.settingsDataStore.edit { prefs ->
            prefs[syncServerGoalsNeedsPullKey] = false
        }
    }

    suspend fun setSyncServerSettingsEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { prefs ->
            prefs[syncServerSettingsEnabledKey] = enabled
            // Enabling settings sync always checks the server first and pulls if settings exist,
            // rather than overwriting the server with this device's defaults.
            prefs[syncServerSettingsNeedsPullKey] = enabled
        }
    }

    suspend fun markSyncServerSettingsInitialized(stampIfUnset: Boolean) {
        context.settingsDataStore.edit { prefs ->
            prefs[syncServerSettingsNeedsPullKey] = false
            if (stampIfUnset && (prefs[settingsUpdatedAtKey] ?: 0L) == 0L) {
                prefs[settingsUpdatedAtKey] = System.currentTimeMillis()
            }
        }
    }

    private suspend fun editSyncable(block: (MutablePreferences) -> Unit) {
        context.settingsDataStore.edit { prefs ->
            block(prefs)
            prefs[settingsUpdatedAtKey] = System.currentTimeMillis()
        }
        onLocalSettingsChanged?.invoke()
    }

    /**
     * Snapshot of non-secret app preferences for optional server sync. API keys and per-device
     * sync/notification state are intentionally excluded.
     */
    suspend fun syncableSettingsSnapshot(): Pair<JSONObject, Long> {
        val prefs = context.settingsDataStore.data.first()
        val updatedAt = prefs[settingsUpdatedAtKey] ?: 0L
        val obj = JSONObject().apply {
            put("dynamic_color", prefs[dynamicColorKey] ?: false)
            put("weight_unit", (WeightUnit.fromStored(prefs[weightUnitKey]) ?: WeightUnit.defaultForRegion()).storageKey)
            put("keto_mode", prefs[ketoModeKey] ?: false)
            put("last_log_timer_enabled", prefs[lastLogTimerEnabledKey] ?: false)
            put("judgemental_mode", prefs[judgementalModeKey] ?: false)
            put("binge_check_mode", prefs[bingeCheckModeKey] ?: BingeCheckMode.GENTLE.storageKey)
            put("always_batch", prefs[alwaysBatchKey] ?: true)
            put("gram_increment_enabled", prefs[gramIncrementEnabledKey] ?: false)
            prefs[gramIncrementKey]?.takeIf { it > 0 }?.let { put("gram_increment", it) }
            put("fast_breaking_calories", prefs[fastBreakingCaloriesKey] ?: 0)
            put("fasting_goal_hours", prefs.fastHours().toDouble())
            put("calorie_fast_enabled", prefs.calorieFastEnabled())
            put("calorie_fast_kcal", prefs[calorieFastKcalKey] ?: 0)
            put("fasting_notifications_enabled", prefs[fastingNotificationsEnabledKey] ?: false)
            put("caloric_balance_notifications_enabled", prefs[caloricBalanceNotificationsEnabledKey] ?: false)
            put("strict_fasting_enabled", prefs[strictFastingEnabledKey] ?: false)
            put("strict_fasting_start", prefs[strictFastingStartKey] ?: "")
            put("strict_fasting_stop", prefs[strictFastingStopKey] ?: "")
            put("ai_provider", prefs[aiProviderKey] ?: AiProviders.PROVIDER_GEMINI)
            put("gemini_model", prefs[geminiModelKey] ?: GeminiManager.DEFAULT_MODEL)
            put("model_openrouter", prefs[openRouterModelKey] ?: "")
            put("model_self_hosted", prefs[selfHostedModelKey] ?: "")
            put("model_openai", prefs[openAiModelKey] ?: "")
            put("model_anthropic", prefs[anthropicModelKey] ?: "")
            put("pinned_history_items", JSONArray((prefs[pinnedHistoryItemsKey] ?: emptySet()).sorted()))
        }
        return obj to updatedAt
    }

    /** The initial pull prefers server settings even when the local timestamp is newer. */
    suspend fun applySyncedSettings(obj: JSONObject, updatedAtEpochMs: Long, initialPull: Boolean = false): Boolean {
        if (obj.length() == 0) return false
        var applied = false
        context.settingsDataStore.edit { prefs ->
            val localUpdated = prefs[settingsUpdatedAtKey] ?: 0L
            if (initialPull || updatedAtEpochMs >= localUpdated) {
                if (obj.has("dynamic_color")) prefs[dynamicColorKey] = obj.optBoolean("dynamic_color")
                if (obj.has("weight_unit")) {
                    WeightUnit.fromStored(obj.optString("weight_unit"))?.let {
                        prefs[weightUnitKey] = it.storageKey
                    }
                }
                if (obj.has("keto_mode")) prefs[ketoModeKey] = obj.optBoolean("keto_mode")
                if (obj.has("last_log_timer_enabled")) prefs[lastLogTimerEnabledKey] = obj.optBoolean("last_log_timer_enabled")
                if (obj.has("judgemental_mode")) prefs[judgementalModeKey] = obj.optBoolean("judgemental_mode")
                if (obj.has("binge_check_mode")) {
                    val mode = BingeCheckMode.fromStored(obj.optString("binge_check_mode"))
                    if (mode != null) {
                        prefs[bingeCheckModeKey] = mode.storageKey
                        prefs.remove(bingeCheckEnabledKey)
                    }
                }
                if (obj.has("always_batch")) prefs[alwaysBatchKey] = obj.optBoolean("always_batch")
                if (obj.has("gram_increment_enabled")) prefs[gramIncrementEnabledKey] = obj.optBoolean("gram_increment_enabled")
                if (obj.has("gram_increment") && !obj.isNull("gram_increment")) {
                    val v = obj.optInt("gram_increment", 0)
                    if (v > 0) prefs[gramIncrementKey] = v else prefs.remove(gramIncrementKey)
                } else {
                    prefs.remove(gramIncrementKey)
                }
                if (obj.has("fast_breaking_calories")) prefs[fastBreakingCaloriesKey] = obj.optInt("fast_breaking_calories", 0)
                if (obj.has("calorie_fast_enabled")) {
                    prefs[calorieFastEnabledKey] = obj.optBoolean("calorie_fast_enabled")
                } else if (obj.has("calorie_fast_kcal")) {
                    prefs.remove(calorieFastEnabledKey)
                }
                if (obj.has("calorie_fast_kcal")) prefs[calorieFastKcalKey] = obj.optInt("calorie_fast_kcal", 0).coerceAtLeast(0)
                if (obj.has("fasting_goal_hours")) prefs[fastingGoalHoursKey] = obj.optDouble("fasting_goal_hours", 16.0).toFloat()
                if (obj.has("fasting_notifications_enabled")) prefs[fastingNotificationsEnabledKey] = obj.optBoolean("fasting_notifications_enabled")
                if (obj.has("caloric_balance_notifications_enabled")) prefs[caloricBalanceNotificationsEnabledKey] = obj.optBoolean("caloric_balance_notifications_enabled")
                if (obj.has("strict_fasting_enabled")) prefs[strictFastingEnabledKey] = obj.optBoolean("strict_fasting_enabled")
                if (obj.has("strict_fasting_start")) prefs[strictFastingStartKey] = obj.optString("strict_fasting_start", "")
                if (obj.has("strict_fasting_stop")) prefs[strictFastingStopKey] = obj.optString("strict_fasting_stop", "")
                if (obj.has("ai_provider")) prefs[aiProviderKey] = obj.optString("ai_provider", AiProviders.PROVIDER_GEMINI)
                if (obj.has("gemini_model")) prefs[geminiModelKey] = obj.optString("gemini_model", GeminiManager.DEFAULT_MODEL)
                if (obj.has("model_openrouter")) prefs[openRouterModelKey] = obj.optString("model_openrouter", "")
                if (obj.has("model_self_hosted")) prefs[selfHostedModelKey] = obj.optString("model_self_hosted", "")
                if (obj.has("model_openai")) prefs[openAiModelKey] = obj.optString("model_openai", "")
                if (obj.has("model_anthropic")) prefs[anthropicModelKey] = obj.optString("model_anthropic", "")
                obj.optJSONArray("pinned_history_items")?.let { arr ->
                    prefs[pinnedHistoryItemsKey] = (0 until arr.length()).mapNotNull { i ->
                        arr.optString(i).takeIf { it.isNotBlank() }
                    }.toSet()
                }
                // Commit setup with the restore so a restart cannot leave the reminder behind.
                if (initialPull) prefs.finishGoalSetup(deferred = false)
                prefs[settingsUpdatedAtKey] = updatedAtEpochMs
                applied = true
            }
        }
        return applied
    }

    suspend fun setSyncServerUrl(url: String) {
        context.settingsDataStore.edit { prefs ->
            prefs[syncServerUrlKey] = url.trim()
            prefs[syncServerVerificationStatusKey] = VerificationStatus.IDLE.name.lowercase()
        }
    }

    suspend fun setSyncServerToken(token: String) {
        context.secretsDataStore.edit { prefs -> prefs[syncServerTokenKey] = token.trim() }
        context.settingsDataStore.edit { prefs ->
            prefs[syncServerVerificationStatusKey] = VerificationStatus.IDLE.name.lowercase()
        }
    }

    suspend fun setSyncServerVerificationStatus(status: VerificationStatus) {
        context.settingsDataStore.edit { prefs ->
            prefs[syncServerVerificationStatusKey] = status.name.lowercase()
        }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        editSyncable { prefs -> prefs[dynamicColorKey] = enabled }
    }

    suspend fun setWeightUnit(unit: WeightUnit) {
        editSyncable { prefs -> prefs[weightUnitKey] = unit.storageKey }
    }

    /** Set once Health Connect is first linked; cleared when the user leaves the goal setup sheet. */
    val goalSetupPending: Flow<Boolean> = context.settingsDataStore.data.map { prefs ->
        prefs[goalSetupPendingKey] ?: false
    }

    suspend fun setGoalSetupPending(pending: Boolean) {
        context.settingsDataStore.edit { prefs ->
            prefs[goalSetupPendingKey] = pending
        }
    }

    /** True once the user taps "Not now" on goal setup, until they save goals or restore settings. */
    val goalSetupDeferred: Flow<Boolean> = context.settingsDataStore.data.map { prefs ->
        prefs[goalSetupDeferredKey] ?: false
    }

    /** Closes the goal setup step; [deferred] keeps a prompt in Settings to finish it later. */
    suspend fun finishGoalSetup(deferred: Boolean) {
        context.settingsDataStore.edit { it.finishGoalSetup(deferred) }
    }

    private fun MutablePreferences.finishGoalSetup(deferred: Boolean) {
        this[goalSetupPendingKey] = false
        this[goalSetupDeferredKey] = deferred
    }

    suspend fun setKetoMode(enabled: Boolean) {
        editSyncable { prefs -> prefs[ketoModeKey] = enabled }
    }

    suspend fun setLastLogTimerEnabled(enabled: Boolean) {
        editSyncable { prefs -> prefs[lastLogTimerEnabledKey] = enabled }
    }

    suspend fun setJudgementalMode(enabled: Boolean) {
        editSyncable { prefs -> prefs[judgementalModeKey] = enabled }
    }

    suspend fun setBingeCheckMode(mode: BingeCheckMode) {
        editSyncable { prefs ->
            prefs[bingeCheckModeKey] = mode.storageKey
            prefs.remove(bingeCheckEnabledKey)
        }
    }

    suspend fun setAlwaysBatch(enabled: Boolean) {
        editSyncable { prefs -> prefs[alwaysBatchKey] = enabled }
    }

    suspend fun setGramIncrementEnabled(enabled: Boolean) {
        editSyncable { prefs -> prefs[gramIncrementEnabledKey] = enabled }
    }

    suspend fun setGramIncrement(increment: Int?) {
        editSyncable { prefs ->
            if (increment == null || increment <= 0) prefs.remove(gramIncrementKey)
            else prefs[gramIncrementKey] = increment
        }
    }

    suspend fun setFastBreakingCalories(calories: Int) {
        editSyncable { prefs -> prefs[fastBreakingCaloriesKey] = calories }
    }

    suspend fun setFastingGoalHours(hours: Float) {
        editSyncable { prefs -> prefs[fastingGoalHoursKey] = hours }
    }

    suspend fun setFastingNotificationsEnabled(enabled: Boolean) {
        editSyncable { prefs -> prefs[fastingNotificationsEnabledKey] = enabled }
    }

    suspend fun setLastFastingNotificationTime(time: Long) {
        context.settingsDataStore.edit { prefs ->
            prefs[lastFastingNotificationTimeKey] = time
        }
    }

    suspend fun setCaloricBalanceNotificationsEnabled(enabled: Boolean) {
        editSyncable { prefs -> prefs[caloricBalanceNotificationsEnabledKey] = enabled }
    }

    suspend fun setLastCaloricBalanceNotificationDate(date: String) {
        context.settingsDataStore.edit { prefs ->
            prefs[lastCaloricBalanceNotificationDateKey] = date
        }
    }

    suspend fun setStrictFastingEnabled(enabled: Boolean) {
        editSyncable { prefs -> prefs[strictFastingEnabledKey] = enabled }
    }

    suspend fun setStrictFastingStart(time: String) {
        editSyncable { prefs -> prefs[strictFastingStartKey] = time }
    }

    suspend fun setStrictFastingStop(time: String) {
        editSyncable { prefs -> prefs[strictFastingStopKey] = time }
    }

    suspend fun setApiKeyEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { prefs ->
            prefs[apiKeyEnabledKey] = enabled
        }
    }

    suspend fun setApiKey(key: String) {
        context.secretsDataStore.edit { prefs ->
            prefs[apiKeyKey] = key
        }
    }

    suspend fun setApiKeyVerificationStatus(status: VerificationStatus) {
        context.settingsDataStore.edit { prefs ->
            prefs[apiKeyVerificationStatusKey] = status.name.lowercase()
        }
    }

    suspend fun setGeminiModel(model: String) {
        editSyncable { prefs -> prefs[geminiModelKey] = model }
    }

    suspend fun setGeminiModelVerificationStatus(status: VerificationStatus) {
        context.settingsDataStore.edit { prefs ->
            prefs[geminiModelVerificationStatusKey] = status.name.lowercase()
        }
    }

    suspend fun setAiProvider(providerId: String) {
        editSyncable { prefs -> prefs[aiProviderKey] = providerId }
    }

    suspend fun setApiKeyFor(providerId: String, key: String) {
        context.secretsDataStore.edit { prefs ->
            prefs[secretKeyFor(providerId)] = key
        }
    }

    suspend fun setModelFor(providerId: String, model: String) {
        editSyncable { prefs -> prefs[modelKeyFor(providerId)] = model }
    }

    suspend fun setApiKeyVerificationStatusFor(providerId: String, status: VerificationStatus) {
        val key = stringPreferencesKey(
            if (providerId == AiProviders.PROVIDER_GEMINI) "api_key_verification_status" else "ai_key_status_$providerId"
        )
        context.settingsDataStore.edit { prefs ->
            prefs[key] = status.name.lowercase()
        }
    }

    suspend fun setModelVerificationStatusFor(providerId: String, status: VerificationStatus) {
        val key = stringPreferencesKey(
            if (providerId == AiProviders.PROVIDER_GEMINI) "gemini_model_verification_status" else "ai_model_status_$providerId"
        )
        context.settingsDataStore.edit { prefs ->
            prefs[key] = status.name.lowercase()
        }
    }

    suspend fun togglePinnedHistoryItem(foodName: String) {
        editSyncable { prefs ->
            val current = prefs[pinnedHistoryItemsKey] ?: emptySet()
            if (current.contains(foodName)) {
                prefs[pinnedHistoryItemsKey] = current - foodName
            } else {
                prefs[pinnedHistoryItemsKey] = current + foodName
            }
        }
    }

    fun getCachedDashboardSummaries(): List<MetricSummary>? {
        val prefs = context.getSharedPreferences("sustenance_dashboard_cache", Context.MODE_PRIVATE)
        val cachedDate = prefs.getString("date", null) ?: return null
        if (cachedDate != java.time.LocalDate.now().toString()) return null
        val json = prefs.getString("json", null) ?: return null
        return summariesFromJson(json)
    }

    fun saveCachedDashboardSummaries(summaries: List<MetricSummary>) {
        val prefs = context.getSharedPreferences("sustenance_dashboard_cache", Context.MODE_PRIVATE)
        val json = summariesToJson(summaries)
        prefs.edit()
            .putString("date", java.time.LocalDate.now().toString())
            .putString("json", json)
            .apply()
    }

    fun getCachedLastLogTime(): java.time.Instant? {
        val prefs = context.getSharedPreferences("sustenance_dashboard_cache", Context.MODE_PRIVATE)
        val epochMilli = prefs.getLong("last_log_time", -1L)
        return if (epochMilli != -1L) java.time.Instant.ofEpochMilli(epochMilli) else null
    }

    fun saveCachedLastLogTime(instant: java.time.Instant?) {
        val prefs = context.getSharedPreferences("sustenance_dashboard_cache", Context.MODE_PRIVATE)
        prefs.edit().apply {
            if (instant != null) {
                putLong("last_log_time", instant.toEpochMilli())
            } else {
                remove("last_log_time")
            }
        }.apply()
    }
}

/**
 * Parses a 24-hour "H:mm"/"HH:mm" time. The minutes must be two digits so a half-typed
 * "9:3" never lands as 09:03; null when the text isn't a valid time.
 */
fun parseTimeOfDay(value: String): java.time.LocalTime? {
    val parts = value.split(":")
    if (parts.size != 2 || parts[1].length != 2) return null
    val hour = parts[0].toIntOrNull() ?: return null
    val minute = parts[1].toIntOrNull() ?: return null
    return runCatching { java.time.LocalTime.of(hour, minute) }.getOrNull()
}

/**
 * True when [now] falls in the strict-fasting window [start, stop). A stop at or before the
 * start wraps past midnight (an overnight fast); equal times block the whole day. Null bounds
 * (missing or unparseable) keep the mode inert.
 */
fun isStrictFastingWindowActive(start: java.time.LocalTime?, stop: java.time.LocalTime?, now: java.time.LocalTime): Boolean {
    if (start == null || stop == null) return false
    return if (start.isBefore(stop)) {
        !now.isBefore(start) && now.isBefore(stop)
    } else {
        !now.isBefore(start) || now.isBefore(stop)
    }
}
