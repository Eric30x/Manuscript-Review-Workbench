package com.newsreview.workbench.data

import android.content.Context
import com.newsreview.workbench.domain.model.AddTeamMemberPayload
import com.newsreview.workbench.domain.model.DirectoryUser
import com.newsreview.workbench.domain.model.Role
import com.newsreview.workbench.domain.model.TeamMember
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicLong
import org.json.JSONArray
import org.json.JSONObject

/**
 * 团队通讯录独立服务层（为云后端预留极简对接契约）。
 *
 * =========================================================================
 * 云后端 REST API 预留契约（对接就绪后将 [USE_MOCK] 切换为 false 即可启用）
 * =========================================================================
 * 鉴权头：Authorization: Bearer <token>
 *
 * 1. 获取当前用户的团队通讯录列表
 *    GET  /api/team/members
 *    Response 200:
 *    {
 *      "members": [
 *        {
 *          "id": "tm-shenjia",
 *          "name": "沈佳",
 *          "account": "shenjia",
 *          "department": "融媒体中心",
 *          "title": "编辑",
 *          "role": "REVIEW_L1",
 *          "added_at": 1733700000000
 *        }
 *      ]
 *    }
 *
 * 2. 检索组织内候选用户（支持按姓名、账号/手机号、部门模糊匹配）
 *    GET  /api/users/search?keyword={keyword}
 *    Response 200:
 *    {
 *      "users": [
 *        {
 *          "id": "u-zhouning",
 *          "name": "周宁",
 *          "account": "zhouning",
 *          "department": "融媒体中心",
 *          "title": "校对编辑",
 *          "role": "REVIEW_L1"
 *        }
 *      ]
 *    }
 *
 * 3. 单向直加已有成员 / 创建新成员账号并直接加入团队通讯录（无需对方同意）
 *    POST /api/team/members
 *    Request Body:
 *    {
 *      "user_id": "u-zhouning",          // 可选：存在时表示直加已有用户；为空时表示创建新成员账号
 *      "name": "陈默",
 *      "account": "chenmo",              // 账号或手机号（唯一）
 *      "initial_password": "******",     // 仅新建账号时必填
 *      "department": "宣传部",
 *      "title": "特约审稿人",
 *      "role": "REVIEW_L1"               // WRITER | REVIEW_L1 | REVIEW_L2 | FINAL
 *    }
 *    Response 200 / 201:
 *    {
 *      "member": {
 *        "id": "tm-1733700001000-1",
 *        "name": "陈默",
 *        "account": "chenmo",
 *        "department": "宣传部",
 *        "title": "特约审稿人",
 *        "role": "REVIEW_L1",
 *        "added_at": 1733700001000
 *      }
 *    }
 *
 * 4. 从团队通讯录移除成员（仅影响后续选人列表，不影响历史审核记录）
 *    DELETE /api/team/members/{memberId}
 *    Response 200:
 *    {
 *      "ok": true,
 *      "removed_id": "tm-1733700001000-1"
 *    }
 * =========================================================================
 */
interface TeamContactStorage {
    fun isInitialized(): Boolean
    fun markInitialized()
    fun loadMembersJson(): String?
    fun saveMembersJson(raw: String)
    fun loadCustomUsersJson(): String?
    fun saveCustomUsersJson(raw: String)
}

/** 基于 SharedPreferences 的本地持久化存储，关闭重启 App 后通讯录数据不丢失。 */
class AndroidPrefsTeamContactStorage(context: Context) : TeamContactStorage {
    private val prefs = context.getSharedPreferences("workbench_team_contacts_v1", Context.MODE_PRIVATE)

    override fun isInitialized(): Boolean = prefs.getBoolean(KEY_INIT, false)

    override fun markInitialized() {
        prefs.edit().putBoolean(KEY_INIT, true).apply()
    }

    override fun loadMembersJson(): String? = prefs.getString(KEY_MEMBERS, null)

    override fun saveMembersJson(raw: String) {
        prefs.edit().putString(KEY_MEMBERS, raw).apply()
    }

    override fun loadCustomUsersJson(): String? = prefs.getString(KEY_CUSTOM_USERS, null)

    override fun saveCustomUsersJson(raw: String) {
        prefs.edit().putString(KEY_CUSTOM_USERS, raw).apply()
    }

    companion object {
        private const val KEY_INIT = "initialized"
        private const val KEY_MEMBERS = "team_members_json"
        private const val KEY_CUSTOM_USERS = "custom_directory_users_json"
    }
}

/** 内存实现，便于单元测试与无 Context 预览环境使用。 */
class InMemoryTeamContactStorage : TeamContactStorage {
    private var init = false
    private var membersJson: String? = null
    private var customUsersJson: String? = null

    override fun isInitialized(): Boolean = init
    override fun markInitialized() {
        init = true
    }

    override fun loadMembersJson(): String? = membersJson
    override fun saveMembersJson(raw: String) {
        membersJson = raw
    }

    override fun loadCustomUsersJson(): String? = customUsersJson
    override fun saveCustomUsersJson(raw: String) {
        customUsersJson = raw
    }
}

class TeamContactService(
    private val storage: TeamContactStorage,
    private val baseUrlProvider: () -> String = { "" },
    private val tokenProvider: () -> String? = { null }
) {
    companion object {
        /** 联调切换开关：true 走本地持久化模拟，false 走预留云后端 REST API。 */
        const val USE_MOCK: Boolean = true

        private val idSeq = AtomicLong(1L)

        /** 预置的 4 位默认团队成员（与演示稿件审稿链完全对齐，开箱即用）。 */
        fun defaultTeamMembers(): List<TeamMember> {
            val baseTime = 1_733_700_000_000L
            return listOf(
                TeamMember(
                    id = "tm-shenjia",
                    name = "沈佳",
                    account = "shenjia",
                    department = "融媒体中心",
                    title = "编辑",
                    role = Role.REVIEW_L1,
                    addedAt = baseTime + 4000L
                ),
                TeamMember(
                    id = "tm-guyan",
                    name = "顾言",
                    account = "guyan",
                    department = "本校宣传部",
                    title = "指导老师",
                    role = Role.REVIEW_L2,
                    addedAt = baseTime + 3000L
                ),
                TeamMember(
                    id = "tm-zhengyi",
                    name = "郑毅",
                    account = "zhengyi",
                    department = "本校宣传部",
                    title = "负责人",
                    role = Role.FINAL,
                    addedAt = baseTime + 2000L
                ),
                TeamMember(
                    id = "tm-suqing",
                    name = "苏青",
                    account = "suqing",
                    department = "新媒体编辑部",
                    title = "责编",
                    role = Role.REVIEW_L1,
                    addedAt = baseTime + 1000L
                )
            )
        }

        /** 预置的校内候选用户库（含本人、已在通讯录成员与待添加同事，方便完整演示搜索状态）。 */
        fun builtInDirectoryUsers(): List<DirectoryUser> = listOf(
            DirectoryUser(
                id = "u-linxiaozhou",
                name = "林小舟",
                account = "linxiaozhou",
                department = "融媒体中心",
                title = "写稿人",
                role = Role.WRITER
            ),
            DirectoryUser(
                id = "tm-shenjia",
                name = "沈佳",
                account = "shenjia",
                department = "融媒体中心",
                title = "编辑",
                role = Role.REVIEW_L1
            ),
            DirectoryUser(
                id = "tm-guyan",
                name = "顾言",
                account = "guyan",
                department = "本校宣传部",
                title = "指导老师",
                role = Role.REVIEW_L2
            ),
            DirectoryUser(
                id = "tm-zhengyi",
                name = "郑毅",
                account = "zhengyi",
                department = "本校宣传部",
                title = "负责人",
                role = Role.FINAL
            ),
            DirectoryUser(
                id = "tm-suqing",
                name = "苏青",
                account = "suqing",
                department = "新媒体编辑部",
                title = "责编",
                role = Role.REVIEW_L1
            ),
            DirectoryUser(
                id = "u-zhouning",
                name = "周宁",
                account = "zhouning",
                department = "融媒体中心",
                title = "校对编辑",
                role = Role.REVIEW_L1
            ),
            DirectoryUser(
                id = "u-xuchen",
                name = "许晨",
                account = "xuchen",
                department = "教务新闻组",
                title = "审校老师",
                role = Role.REVIEW_L2
            ),
            DirectoryUser(
                id = "u-fangyuan",
                name = "方远",
                account = "fangyuan",
                department = "信息公开办",
                title = "副主任",
                role = Role.FINAL
            )
        )
    }

    init {
        ensureSeeded()
    }

    /** 1. 获取当前团队通讯录全部成员（按最近添加倒序）。 */
    fun getTeamMembers(): List<TeamMember> {
        if (!USE_MOCK) {
            return remoteGetTeamMembers()
        }
        ensureSeeded()
        return decodeMembers(storage.loadMembersJson().orEmpty())
    }

    /** 2. 按姓名、账号或部门职务实时检索组织候选用户。 */
    fun searchUsers(keyword: String): List<DirectoryUser> {
        if (!USE_MOCK) {
            return remoteSearchUsers(keyword)
        }
        ensureSeeded()
        val q = keyword.trim()
        val all = mergedDirectoryUsers()
        if (q.isEmpty()) return all
        return all.filter { u ->
            u.name.contains(q, ignoreCase = true) ||
                u.account.contains(q, ignoreCase = true) ||
                u.department.contains(q, ignoreCase = true) ||
                u.title.contains(q, ignoreCase = true)
        }
    }

    /**
     * 3. 单向直加已有用户，或新建成员账号并自动加入团队通讯录（无需对方同意）。
     * 若重复添加同一账号，抛出带友好中文提示的异常。
     */
    fun addTeamMember(payload: AddTeamMemberPayload): TeamMember {
        if (!USE_MOCK) {
            return remoteAddTeamMember(payload)
        }
        ensureSeeded()
        val cleanName = payload.name.trim()
        val cleanAccount = payload.account.trim()
        val cleanDept = payload.department.trim().ifBlank { "融媒体中心" }
        val cleanTitle = payload.title.trim().ifBlank { payload.role.label }

        require(cleanName.isNotEmpty()) { "请填写成员姓名" }
        require(cleanAccount.isNotEmpty()) { "请填写账号或手机号" }

        val current = decodeMembers(storage.loadMembersJson().orEmpty()).toMutableList()
        val dup = current.firstOrNull {
            it.account.equals(cleanAccount, ignoreCase = true) ||
                (payload.userId != null && it.id == payload.userId)
        }
        if (dup != null) {
            throw IllegalStateException("「${dup.name}」已在团队通讯录中")
        }

        val now = System.currentTimeMillis()
        val existingDirectory = mergedDirectoryUsers()
        val matchedDir = payload.userId?.let { uid -> existingDirectory.firstOrNull { it.id == uid } }
            ?: existingDirectory.firstOrNull { it.account.equals(cleanAccount, ignoreCase = true) }

        val memberId = matchedDir?.id ?: "tm-$now-${idSeq.getAndIncrement()}"
        if (matchedDir == null) {
            val pwd = payload.initialPassword?.trim().orEmpty()
            require(pwd.length >= 4) { "请设置至少 4 位初始密码" }
            val customUsers = decodeDirectoryUsers(storage.loadCustomUsersJson().orEmpty()).toMutableList()
            if (customUsers.none { it.account.equals(cleanAccount, ignoreCase = true) }) {
                customUsers.add(
                    0,
                    DirectoryUser(
                        id = memberId,
                        name = cleanName,
                        account = cleanAccount,
                        department = cleanDept,
                        title = cleanTitle,
                        role = payload.role
                    )
                )
                storage.saveCustomUsersJson(encodeDirectoryUsers(customUsers))
            }
        }

        val member = TeamMember(
            id = memberId,
            name = matchedDir?.name ?: cleanName,
            account = matchedDir?.account ?: cleanAccount,
            department = matchedDir?.department ?: cleanDept,
            title = matchedDir?.title ?: cleanTitle,
            role = matchedDir?.role ?: payload.role,
            addedAt = now
        )
        current.add(0, member)
        storage.saveMembersJson(encodeMembers(current))
        return member
    }

    /** 4. 从团队通讯录移除成员（仅从后续选人列表移除，不影响历史审核记录）。 */
    fun removeTeamMember(memberId: String): Boolean {
        if (!USE_MOCK) {
            return remoteRemoveTeamMember(memberId)
        }
        ensureSeeded()
        val current = decodeMembers(storage.loadMembersJson().orEmpty())
        val next = current.filterNot { it.id == memberId }
        if (next.size == current.size) return false
        storage.saveMembersJson(encodeMembers(next))
        return true
    }

    // ------------------------------------------------------------ 本地初始化与目录合并

    private fun ensureSeeded() {
        if (storage.isInitialized()) return
        storage.saveMembersJson(encodeMembers(defaultTeamMembers()))
        storage.saveCustomUsersJson(encodeDirectoryUsers(emptyList()))
        storage.markInitialized()
    }

    private fun mergedDirectoryUsers(): List<DirectoryUser> {
        val custom = decodeDirectoryUsers(storage.loadCustomUsersJson().orEmpty())
        val seen = LinkedHashMap<String, DirectoryUser>()
        (custom + builtInDirectoryUsers()).forEach { u ->
            val key = u.account.lowercase()
            if (key !in seen) seen[key] = u
        }
        return seen.values.toList()
    }

    // ------------------------------------------------------------ 预留云后端 REST 调用骨架（USE_MOCK = false 时启用）

    private fun remoteGetTeamMembers(): List<TeamMember> {
        val data = requestJson("GET", "/api/team/members")
        val arr = data.optJSONArray("members") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { idx ->
            arr.optJSONObject(idx)?.toTeamMember()
        }
    }

    private fun remoteSearchUsers(keyword: String): List<DirectoryUser> {
        val encoded = URLEncoder.encode(keyword.trim(), "UTF-8")
        val data = requestJson("GET", "/api/users/search?keyword=$encoded")
        val arr = data.optJSONArray("users") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { idx ->
            arr.optJSONObject(idx)?.toDirectoryUser()
        }
    }

    private fun remoteAddTeamMember(payload: AddTeamMemberPayload): TeamMember {
        val body = JSONObject()
            .put("name", payload.name.trim())
            .put("account", payload.account.trim())
            .put("department", payload.department.trim())
            .put("title", payload.title.trim())
            .put("role", payload.role.name)
        payload.userId?.takeIf { it.isNotBlank() }?.let { body.put("user_id", it) }
        payload.initialPassword?.takeIf { it.isNotBlank() }?.let { body.put("initial_password", it) }
        val data = requestJson("POST", "/api/team/members", body)
        val obj = data.optJSONObject("member") ?: data
        return obj.toTeamMember()
    }

    private fun remoteRemoveTeamMember(memberId: String): Boolean {
        val encoded = URLEncoder.encode(memberId, "UTF-8")
        val data = requestJson("DELETE", "/api/team/members/$encoded")
        return data.optBoolean("ok", true)
    }

    private fun requestJson(method: String, path: String, body: JSONObject? = null): JSONObject {
        val base = baseUrlProvider().trim().trimEnd('/')
        if (base.isEmpty()) throw IOException("未配置云后端服务地址")
        val conn = (URL("$base$path").openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("Accept", "application/json")
            tokenProvider()?.takeIf { it.isNotBlank() }?.let {
                setRequestProperty("Authorization", "Bearer $it")
            }
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        try {
            if (body != null) {
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val detail = runCatching { JSONObject(text).optString("detail") }.getOrNull()
                throw IOException(detail?.takeIf { it.isNotBlank() } ?: "请求失败（HTTP $code）")
            }
            return if (text.isBlank()) JSONObject() else JSONObject(text)
        } finally {
            conn.disconnect()
        }
    }

    private fun JSONObject.toTeamMember(): TeamMember = TeamMember(
        id = optString("id"),
        name = optString("name"),
        account = optString("account"),
        department = optString("department"),
        title = optString("title"),
        role = runCatching { Role.valueOf(optString("role")) }.getOrDefault(Role.REVIEW_L1),
        addedAt = optLong("added_at", System.currentTimeMillis())
    )

    private fun JSONObject.toDirectoryUser(): DirectoryUser = DirectoryUser(
        id = optString("id"),
        name = optString("name"),
        account = optString("account"),
        department = optString("department"),
        title = optString("title"),
        role = runCatching { Role.valueOf(optString("role")) }.getOrDefault(Role.REVIEW_L1)
    )

    // ------------------------------------------------------------ 纯 Kotlin JSON 编解码（Android 与 JVM 单测共用）

    private fun encodeMembers(list: List<TeamMember>): String = buildString {
        append('[')
        list.forEachIndexed { idx, m ->
            if (idx > 0) append(',')
            append('{')
            append("\"id\":\"").append(escapeJson(m.id)).append("\",")
            append("\"name\":\"").append(escapeJson(m.name)).append("\",")
            append("\"account\":\"").append(escapeJson(m.account)).append("\",")
            append("\"department\":\"").append(escapeJson(m.department)).append("\",")
            append("\"title\":\"").append(escapeJson(m.title)).append("\",")
            append("\"role\":\"").append(escapeJson(m.role.name)).append("\",")
            append("\"added_at\":").append(m.addedAt)
            append('}')
        }
        append(']')
    }

    private fun decodeMembers(raw: String): List<TeamMember> =
        parseFlatObjectArray(raw).mapNotNull { obj ->
            val id = obj["id"]?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val name = obj["name"]?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val account = obj["account"]?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            TeamMember(
                id = id,
                name = name,
                account = account,
                department = obj["department"].orEmpty(),
                title = obj["title"].orEmpty(),
                role = obj["role"]?.let { runCatching { Role.valueOf(it) }.getOrNull() } ?: Role.REVIEW_L1,
                addedAt = obj["added_at"]?.toLongOrNull() ?: 0L
            )
        }

    private fun encodeDirectoryUsers(list: List<DirectoryUser>): String = buildString {
        append('[')
        list.forEachIndexed { idx, u ->
            if (idx > 0) append(',')
            append('{')
            append("\"id\":\"").append(escapeJson(u.id)).append("\",")
            append("\"name\":\"").append(escapeJson(u.name)).append("\",")
            append("\"account\":\"").append(escapeJson(u.account)).append("\",")
            append("\"department\":\"").append(escapeJson(u.department)).append("\",")
            append("\"title\":\"").append(escapeJson(u.title)).append("\",")
            append("\"role\":\"").append(escapeJson(u.role.name)).append("\"")
            append('}')
        }
        append(']')
    }

    private fun decodeDirectoryUsers(raw: String): List<DirectoryUser> =
        parseFlatObjectArray(raw).mapNotNull { obj ->
            val id = obj["id"]?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val name = obj["name"]?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val account = obj["account"]?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            DirectoryUser(
                id = id,
                name = name,
                account = account,
                department = obj["department"].orEmpty(),
                title = obj["title"].orEmpty(),
                role = obj["role"]?.let { runCatching { Role.valueOf(it) }.getOrNull() } ?: Role.REVIEW_L1
            )
        }

    private fun escapeJson(value: String): String = buildString(value.length + 8) {
        value.forEach { ch ->
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(ch)
            }
        }
    }

    /** 轻量解析扁平 JSON 对象数组（用于持久化结构），避免测试环境依赖 Android org.json stub。 */
    private fun parseFlatObjectArray(raw: String): List<Map<String, String>> {
        val text = raw.trim()
        if (!text.startsWith("[") || !text.endsWith("]")) return emptyList()
        val result = mutableListOf<Map<String, String>>()
        var i = 1
        val n = text.length - 1
        while (i < n) {
            while (i < n && (text[i].isWhitespace() || text[i] == ',')) i++
            if (i >= n || text[i] != '{') break
            i++ // skip '{'
            val map = LinkedHashMap<String, String>()
            while (i < n) {
                while (i < n && (text[i].isWhitespace() || text[i] == ',')) i++
                if (i >= n || text[i] == '}') {
                    i++
                    break
                }
                val (key, nextAfterKey) = readJsonString(text, i) ?: return result
                i = nextAfterKey
                while (i < n && (text[i].isWhitespace() || text[i] == ':')) i++
                if (i < n && text[i] == '"') {
                    val (v, nextAfterVal) = readJsonString(text, i) ?: return result
                    map[key] = v
                    i = nextAfterVal
                } else {
                    val start = i
                    while (i < n && text[i] != ',' && text[i] != '}') i++
                    map[key] = text.substring(start, i).trim()
                }
            }
            if (map.isNotEmpty()) result += map
        }
        return result
    }

    private fun readJsonString(text: String, startIndex: Int): Pair<String, Int>? {
        if (startIndex >= text.length || text[startIndex] != '"') return null
        val sb = StringBuilder()
        var i = startIndex + 1
        while (i < text.length) {
            val ch = text[i]
            if (ch == '\\' && i + 1 < text.length) {
                when (val esc = text[i + 1]) {
                    '\\' -> sb.append('\\')
                    '"' -> sb.append('"')
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    else -> sb.append(esc)
                }
                i += 2
            } else if (ch == '"') {
                return sb.toString() to (i + 1)
            } else {
                sb.append(ch)
                i++
            }
        }
        return null
    }
}
