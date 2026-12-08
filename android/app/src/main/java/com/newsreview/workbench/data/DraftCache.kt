package com.newsreview.workbench.data

import android.content.Context
import org.json.JSONObject

/**
 * 本地草稿自动暂存（防丢草稿）：
 * 编辑页每有改动即轻量持久化到 SharedPreferences，应用异常退出、切后台或误返回后再次打开可一键恢复。
 */
data class SavedDraft(
    val key: String,
    val title: String,
    val body: String,
    val note: String,
    val savedAt: Long
)

class DraftCache(context: Context) {
    private val prefs = context.getSharedPreferences("workbench_draft_cache", Context.MODE_PRIVATE)

    fun save(key: String, title: String, body: String, note: String = "") {
        val json = JSONObject()
            .put("title", title)
            .put("body", body)
            .put("note", note)
            .put("saved_at", System.currentTimeMillis())
        prefs.edit().putString(key, json.toString()).apply()
    }

    fun load(key: String): SavedDraft? {
        val raw = prefs.getString(key, null) ?: return null
        return runCatching {
            val obj = JSONObject(raw)
            SavedDraft(
                key = key,
                title = obj.optString("title"),
                body = obj.optString("body"),
                note = obj.optString("note"),
                savedAt = obj.optLong("saved_at", 0L)
            )
        }.getOrNull()
    }

    fun clear(key: String) {
        prefs.edit().remove(key).apply()
    }
}
