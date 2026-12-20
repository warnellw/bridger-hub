package com.local.bridgerhub

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class ShortCodeEntry(
    val code: String,
    val targetNumber: String,
    val label: String = "",
)

data class ResolvedDial(
    val dialedNumber: String,
    val finalNumber: String,
    val matchedEntry: ShortCodeEntry?,
)

object ShortCodeStore {
    private const val PREFS_NAME = "bridger_hub_prefs"
    private const val KEY_SHORT_CODES_JSON = "short_codes_json"

    fun getAll(context: Context): List<ShortCodeEntry> {
        val raw = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_SHORT_CODES_JSON, null)
            .orEmpty()
        if (raw.isBlank()) return emptyList()

        return try {
            val arr = JSONArray(raw)
            val result = mutableListOf<ShortCodeEntry>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val code = obj.optString("code").trim()
                val target = obj.optString("target").trim()
                val label = obj.optString("label").trim()
                if (code.isNotEmpty() && target.isNotEmpty()) {
                    result.add(ShortCodeEntry(code = code, targetNumber = target, label = label))
                }
            }
            result
        } catch (t: Throwable) {
            BridgeState.logWarn("Failed to parse short codes", t)
            emptyList()
        }
    }

    fun upsert(context: Context, rawCode: String, rawTarget: String, rawLabel: String = ""): Boolean {
        val code = normalizeCode(rawCode)
        val target = rawTarget.trim()
        val label = rawLabel.trim()
        if (code.isEmpty() || target.isEmpty()) return false

        val updated = getAll(context)
            .filterNot { normalizeCode(it.code).equals(code, ignoreCase = true) }
            .toMutableList()
        updated.add(ShortCodeEntry(code = code, targetNumber = target, label = label))
        updated.sortBy { it.code }
        saveAll(context, updated)
        BridgeState.log("Saved short code \"$code\" -> \"$target\"${if (label.isNotEmpty()) " ($label)" else ""}")
        return true
    }

    fun remove(context: Context, rawCode: String): Boolean {
        val code = normalizeCode(rawCode)
        val current = getAll(context)
        val updated = current.filterNot { normalizeCode(it.code).equals(code, ignoreCase = true) }
        if (updated.size == current.size) return false
        saveAll(context, updated)
        BridgeState.log("Removed short code \"$code\"")
        return true
    }

    fun resolve(context: Context, dialedNumber: String): ResolvedDial {
        val normalizedDialed = normalizeCode(dialedNumber)
        if (normalizedDialed.isEmpty()) {
            return ResolvedDial(dialedNumber = dialedNumber, finalNumber = dialedNumber, matchedEntry = null)
        }
        val match = getAll(context).firstOrNull { entry ->
            normalizeCode(entry.code).equals(normalizedDialed, ignoreCase = true)
        }
        return if (match != null) {
            ResolvedDial(
                dialedNumber = dialedNumber,
                finalNumber = match.targetNumber,
                matchedEntry = match,
            )
        } else {
            ResolvedDial(
                dialedNumber = dialedNumber,
                finalNumber = dialedNumber,
                matchedEntry = null,
            )
        }
    }

    private fun normalizeCode(input: String): String {
        return input.trim().replace(" ", "").replace("-", "")
    }

    private fun saveAll(context: Context, entries: List<ShortCodeEntry>) {
        val arr = JSONArray()
        for (entry in entries) {
            val obj = JSONObject()
                .put("code", entry.code)
                .put("target", entry.targetNumber)
                .put("label", entry.label)
            arr.put(obj)
        }
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SHORT_CODES_JSON, arr.toString())
            .apply()
    }
}
