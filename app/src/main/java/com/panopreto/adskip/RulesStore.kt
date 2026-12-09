package com.panopreto.adskip

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "pano_preto")

/**
 * A learned close-button signature for one app, saved when the user teaches
 * the button once. Serialized as viewId|text|contentDescription|className|x|y|w|h
 * (bounds in screen pixels, used as a last-resort tap target).
 */
data class LearnedRule(
    val viewId: String?,
    val text: String?,
    val contentDescription: String?,
    val className: String?,
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int
) {
    fun serialize(): String = listOf(
        viewId ?: "",
        text ?: "",
        contentDescription ?: "",
        className ?: "",
        x.toString(),
        y.toString(),
        width.toString(),
        height.toString()
    ).joinToString("|")

    companion object {
        fun deserialize(raw: String): LearnedRule? {
            val parts = raw.split("|")
            if (parts.size != 8) return null
            return LearnedRule(
                parts[0].ifEmpty { null },
                parts[1].ifEmpty { null },
                parts[2].ifEmpty { null },
                parts[3].ifEmpty { null },
                parts[4].toIntOrNull() ?: 0,
                parts[5].toIntOrNull() ?: 0,
                parts[6].toIntOrNull() ?: 0,
                parts[7].toIntOrNull() ?: 0
            )
        }
    }
}

class RulesStore(private val context: Context) {

    companion object {
        const val ACTION_RELOAD = "com.panopreto.adskip.RELOAD_CONFIG"
        private val KEY_ENABLED = booleanPreferencesKey("enabled")
        private val KEY_MONITORED = stringSetPreferencesKey("monitored_packages")
        private val KEY_HAS_MONITORED = booleanPreferencesKey("has_monitored")
        private val KEY_TEACHING = stringPreferencesKey("teaching_package")
        private val KEY_ADS_SKIPPED = intPreferencesKey("ads_skipped")
        private val KEY_SECONDS_SAVED = longPreferencesKey("seconds_saved")
        private fun ruleKey(pkg: String) = stringPreferencesKey("rule_$pkg")
    }

    suspend fun isEnabled(): Boolean =
        context.dataStore.data.map { it[KEY_ENABLED] ?: true }.first()

    suspend fun setEnabled(value: Boolean) {
        context.dataStore.edit { it[KEY_ENABLED] = value }
    }

    suspend fun hasMonitoredSet(): Boolean =
        context.dataStore.data.map { it[KEY_HAS_MONITORED] ?: false }.first()

    suspend fun getMonitored(): Set<String> =
        context.dataStore.data.map { it[KEY_MONITORED] ?: emptySet() }.first()

    suspend fun setMonitored(packages: Set<String>) {
        context.dataStore.edit {
            it[KEY_MONITORED] = packages
            it[KEY_HAS_MONITORED] = true
        }
    }

    suspend fun getRule(pkg: String): LearnedRule? {
        val raw = context.dataStore.data.map { it[ruleKey(pkg)] }.first() ?: return null
        return LearnedRule.deserialize(raw)
    }

    suspend fun saveRule(pkg: String, rule: LearnedRule) {
        context.dataStore.edit { it[ruleKey(pkg)] = rule.serialize() }
    }

    suspend fun getTeachingPackage(): String? =
        context.dataStore.data.map { it[KEY_TEACHING] }.first()

    suspend fun setTeachingPackage(pkg: String?) {
        context.dataStore.edit {
            if (pkg == null) it.remove(KEY_TEACHING) else it[KEY_TEACHING] = pkg
        }
    }

    suspend fun recordSkip(secondsSaved: Long) {
        context.dataStore.edit {
            it[KEY_ADS_SKIPPED] = (it[KEY_ADS_SKIPPED] ?: 0) + 1
            it[KEY_SECONDS_SAVED] = (it[KEY_SECONDS_SAVED] ?: 0L) + secondsSaved
        }
    }

    suspend fun stats(): Pair<Int, Long> =
        context.dataStore.data.map {
            (it[KEY_ADS_SKIPPED] ?: 0) to (it[KEY_SECONDS_SAVED] ?: 0L)
        }.first()
}
