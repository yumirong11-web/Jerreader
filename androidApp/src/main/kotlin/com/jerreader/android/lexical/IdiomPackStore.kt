package com.jerreader.android.lexical

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/**
 * The personal idiom pack shipped in the APK (`assets/idioms`).
 *
 * SQLite cannot open an APK asset, so the pack is copied to the app's
 * no-backup directory once per pack version and opened read-only. A missing or
 * unreadable pack only means idioms return nothing; the reader keeps working.
 */
class IdiomPackStore(private val context: Context) {
    private val assetName = "idioms/idioms-en.sqlite"
    private val versionAssetName = "idioms/idioms-en.version"
    private val directory = File(context.noBackupFilesDir, "idiom-packs")
    private val preferences = context.getSharedPreferences("idiom-pack", Context.MODE_PRIVATE)

    private val database: SQLiteDatabase? by lazy { openPack() }

    val available: Boolean get() = database != null

    private fun openPack(): SQLiteDatabase? = try {
        val version = runCatching {
            context.assets.open(versionAssetName).bufferedReader().use { it.readText().trim() }
        }.getOrNull()?.takeIf(String::isNotEmpty)
        val installed = File(directory, "idioms-en.sqlite")
        val needsCopy = if (version != null) {
            preferences.getString(VERSION_KEY, null) != version || !installed.isFile
        } else {
            !installed.isFile
        }
        if (needsCopy) {
            copyAsset(installed)
            if (version != null) preferences.edit().putString(VERSION_KEY, version).apply()
        }
        SQLiteDatabase.openDatabase(
            installed.path,
            null,
            SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS
        )
    } catch (error: Exception) {
        Log.w(TAG, "Idiom pack is unavailable", error)
        null
    }

    private fun copyAsset(target: File) {
        check(directory.isDirectory || directory.mkdirs()) { "Cannot create the idiom directory" }
        val temporary = File(directory, "idioms-en.tmp")
        try {
            context.assets.open(assetName).use { input ->
                temporary.outputStream().use { output -> input.copyTo(output) }
            }
            check(temporary.renameTo(target)) { "Cannot install the idiom pack" }
        } finally {
            temporary.delete()
        }
    }

    /** Entry ids whose terms include any of [terms], in table order. */
    fun candidates(terms: Collection<String>, limit: Int = 300): List<Long> {
        val database = database ?: return emptyList()
        val unique = terms
            .map { it.lowercase() }
            .filter { it.isNotBlank() }
            .distinct()
            .take(MAX_QUERY_TERMS)
        if (unique.isEmpty()) return emptyList()
        val placeholders = unique.joinToString(",") { "?" }
        return database.rawQuery(
            "SELECT DISTINCT entry_id FROM terms WHERE term IN ($placeholders) LIMIT $limit",
            unique.toTypedArray()
        ).use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.getLong(0)) }
        }
    }

    fun entries(ids: Collection<Long>): List<IdiomEntry> {
        val database = database ?: return emptyList()
        if (ids.isEmpty()) return emptyList()
        val unique = ids.distinct()
        val placeholders = unique.joinToString(",") { "?" }
        val arguments = unique.map { it.toString() }.toTypedArray()
        return database.rawQuery(
            "SELECT id, phrase, definition, examples, payload FROM entries WHERE id IN ($placeholders)",
            arguments
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val entry = runCatching { cursor.toEntry() }.getOrNull()
                    if (entry != null) add(entry)
                }
            }
        }
    }

    /** One entry by its stable source id, for refreshing saved idiom definitions. */
    fun entry(id: Long): IdiomEntry? = entries(listOf(id)).firstOrNull()

    private fun android.database.Cursor.toEntry(): IdiomEntry {
        val payload = JSONObject(getString(4).orEmpty())
        val patterns = payload.optJSONArray("patterns").toStringListOfLists()
        val forms = payload.optJSONObject("forms").toStringMapOfLists()
        val verbs = payload.optJSONArray("verbs").toStringList()
        val examples = runCatching { JSONArray(getString(3).orEmpty()) }.getOrNull()
            ?.let { array -> (0 until array.length()).map { array.optString(it) } }
            .orEmpty()
            .filter(String::isNotBlank)
        return IdiomEntry(
            id = getLong(0),
            phrase = getString(1).orEmpty(),
            definitions = getString(2).orEmpty().split('\n').filter(String::isNotBlank),
            examples = examples,
            patterns = patterns,
            forms = forms,
            verbs = verbs
        )
    }

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        return (0 until length()).map { optString(it) }.filter(String::isNotBlank)
    }

    private fun JSONArray?.toStringListOfLists(): List<List<String>> {
        if (this == null) return emptyList()
        return (0 until length()).mapNotNull { index ->
            optJSONArray(index)?.toStringList()?.takeIf(List<String>::isNotEmpty)
        }
    }

    private fun JSONObject?.toStringMapOfLists(): Map<String, List<String>> {
        if (this == null) return emptyMap()
        val keys = keys()
        val result = LinkedHashMap<String, List<String>>()
        while (keys.hasNext()) {
            val key = keys.next()
            result[key] = optJSONArray(key).toStringList()
        }
        return result
    }

    private companion object {
        const val TAG = "JerreaderIdioms"
        const val VERSION_KEY = "version"
        const val MAX_QUERY_TERMS = 400
    }
}
