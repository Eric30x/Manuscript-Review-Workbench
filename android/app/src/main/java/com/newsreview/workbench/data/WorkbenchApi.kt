package com.newsreview.workbench.data

import com.newsreview.workbench.domain.model.*
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.OffsetDateTime
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/** 上传文件流包装。 */
data class WordUpload(val name: String, val open: () -> InputStream)

/** 送审选人名单项。 */
data class ReviewerOption(val role: String, val name: String)

/** 词库响应（含权限、分类统计与已学习反馈条数）。 */
data class LexiconPayload(
    val entries: List<LexiconEntry>,
    val canEdit: Boolean,
    val updatedAt: Long,
    val feedbackCount: Int = 0
)

/** 批注处置 / 采纳写操作响应（附带后端是否触发跨多篇共识自动沉淀词库标记）。 */
data class ArticleMutationResult(
    val article: Article,
    val lexiconPromoted: Boolean = false
)

/** 健康检查结果。 */
data class HealthInfo(
    val status: String,
    val model: String,
    val aiReady: Boolean,
    val apiVersion: String,
    val requireCheck: Boolean
)

class WorkbenchApi(private val baseUrl: String) {
    private var token: String? = null

    fun health(): HealthInfo {
        val data = json("/health")
        return HealthInfo(
            status = data.optString("status", "ok"),
            model = data.optString("model", ""),
            aiReady = data.optBoolean("ai_ready", false),
            apiVersion = data.optString("api_version", "1.0"),
            requireCheck = data.optBoolean("require_check", false)
        )
    }

    fun accounts(): List<AccountOption> =
        json("/api/accounts").optJSONArray("accounts")?.objects().orEmpty().mapNotNull { item ->
            val role = runCatching { Role.valueOf(item.optString("role")) }.getOrNull() ?: return@mapNotNull null
            AccountOption(
                role = role,
                name = item.optString("name", role.displayName),
                title = item.optString("title", role.label),
                duty = item.optString("duty", role.duty),
                initial = item.optString("initial", role.initial)
            )
        }

    fun login(role: Role, password: String) {
        token = json("/api/session", JSONObject().put("role", role.name).put("password", password))
            .getString("token")
    }

    fun loginMember(account: String, password: String): TeamMember {
        val session = json("/api/session", JSONObject().put("account", account).put("password", password))
        val member = session.teamMember("member_id")
        token = session.getString("token")
        return member
    }

    fun teamMembers(): List<TeamMember> =
        json("/api/contacts").getJSONArray("members").objects().map { it.teamMember() }

    fun searchTeamDirectory(keyword: String): List<DirectoryUser> {
        val encoded = URLEncoder.encode(keyword, "UTF-8")
        return json("/api/contacts/search?keyword=$encoded").getJSONArray("users").objects().map { item ->
            val member = item.teamMember()
            DirectoryUser(member.id, member.name, member.account, member.department, member.title, member.role)
        }
    }

    fun addTeamMember(payload: AddTeamMemberPayload): TeamMember {
        val body = if (payload.userId != null) {
            JSONObject().put("member_id", payload.userId)
        } else {
            JSONObject()
                .put("name", payload.name)
                .put("account", payload.account)
                .put("initial_password", requireNotNull(payload.initialPassword))
                .put("department", payload.department)
                .put("title", payload.title)
        }
        return json("/api/contacts", body).getJSONObject("member").teamMember()
    }

    fun removeTeamMember(memberId: String) {
        val encoded = URLEncoder.encode(memberId, "UTF-8")
        request("/api/contacts/$encoded", "DELETE") { it.body() }
    }

    private fun JSONObject.teamMember(idKey: String = "id") = TeamMember(
        id = getString(idKey),
        name = getString("name"),
        account = getString("account"),
        department = optString("department"),
        title = optString("title").ifBlank { if (optString("role") == "REVIEWER") "审稿人" else "" },
        role = when (val serverRole = getString("role")) {
            "REVIEWER" -> Role.REVIEW_L1
            else -> Role.valueOf(serverRole)
        },
        canReview = optBoolean("can_review", optString("role") != "WRITER")
    )

    fun articles(pending: Boolean = false): List<Article> {
        val path = if (pending) "/api/manuscripts?pending=true" else "/api/manuscripts"
        return json(path).getJSONArray("articles").objects().map { obj ->
            Article(
                id = obj.getString("article_id"),
                title = obj.getString("title"),
                pushText = "",
                paragraphs = emptyList(),
                status = runCatching { ArticleStatus.valueOf(obj.getString("status")) }.getOrDefault(ArticleStatus.DRAFT),
                ownerName = obj.text("owner_name"),
                chain = obj.optJSONArray("chain")?.objects().orEmpty().map(::chainMember),
                currentStep = obj.text("current_step")?.let { runCatching { ReviewStep.valueOf(it) }.getOrNull() },
                handler = obj.optJSONObject("handler")?.let(::chainMember),
                updatedAt = obj.timestamp("updated_at"),
                summaryVersionNo = obj.optIntOrNull("latest_version"),
                draftOverride = obj.optBooleanOrNull("is_current_draft"),
                latestSubmittedNoOverride = obj.optIntOrNull("latest_submitted_version_no"),
                excerpt = obj.optString("excerpt", ""),
                wordCount = obj.optInt("word_count", 0),
                serverChecked = obj.optBoolean("checked", false),
                checkReady = obj.optBoolean("checked", false),
                listIssueOpen = obj.optInt("issue_open", 0),
                listIssueHigh = obj.optInt("issue_high", 0),
                canDelete = obj.optBoolean("can_delete", false),
                allowedActions = obj.optJSONArray("allowed_actions")?.strings().orEmpty().toSet()
            )
        }
    }

    fun reviewers(): List<ReviewerOption> =
        json("/api/reviewers").getJSONArray("reviewers").objects().map {
            ReviewerOption(role = it.optString("role"), name = it.optString("name"))
        }

    fun article(id: String): Article = readArticle(json("/api/manuscripts/$id"))

    fun createFromText(title: String, paragraphs: List<String>): String {
        val body = JSONObject()
            .put("title", title)
            .put("paragraphs", JSONArray(paragraphs))
        return json("/api/manuscripts/text", body).getString("article_id")
    }

    fun updateContent(
        id: String,
        title: String?,
        paragraphs: List<String>,
        baseVersion: Int,
        note: String? = null
    ): Article {
        val body = JSONObject()
            .put("paragraphs", JSONArray(paragraphs))
            .put("base_version", baseVersion)
        title?.let { body.put("title", it) }
        note?.takeIf { it.isNotBlank() }?.let { body.put("note", it) }
        return readArticle(jsonPut("/api/manuscripts/$id/content", body))
    }

    fun originalParagraph(id: String, version: Int, index: Int): String =
        json("/api/manuscripts/$id/versions/$version/paragraphs").getString("P${index + 1}")

    fun upload(
        manuscript: WordUpload,
        materials: List<WordUpload>,
        id: String? = null,
        title: String? = null,
        note: String? = null
    ): String {
        val boundary = "workbench-${UUID.randomUUID()}"
        val path = if (id == null) "/api/manuscripts" else "/api/manuscripts/$id/versions"
        return request(path, "POST") { connection ->
            connection.doOutput = true
            connection.setChunkedStreamingMode(64 * 1024)
            connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            connection.outputStream.buffered().use { output ->
                fun write(text: String) = output.write(text.toByteArray(Charsets.UTF_8))
                fun field(name: String, value: String) {
                    write("--$boundary\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n")
                }
                fun file(field: String, upload: WordUpload) {
                    val name = upload.name.replace(Regex("[\\r\\n\"\\\\/]"), "_")
                    write("--$boundary\r\nContent-Disposition: form-data; name=\"$field\"; filename=\"$name\"\r\n")
                    write("Content-Type: application/vnd.openxmlformats-officedocument.wordprocessingml.document\r\n\r\n")
                    upload.open().use { it.copyTo(output) }
                    write("\r\n")
                }
                title?.let { field("title", it) }
                note?.let { field("note", it) }
                file("manuscript", manuscript)
                materials.forEach { file("materials", it) }
                write("--$boundary--\r\n")
            }
            JSONObject(connection.body()).getString("article_id")
        }
    }

    fun startCheckJob(articleId: String): CheckJobStatus =
        parseCheckJob(json("/api/manuscripts/$articleId/check-jobs", JSONObject()))

    fun pollCheckJob(jobId: String): CheckJobStatus =
        parseCheckJob(json("/api/check-jobs/$jobId"))

    fun check(article: Article) {
        val version = article.latestVersionNo ?: 1
        json("/api/manuscripts/${article.id}/versions/$version/check", JSONObject())
    }

    fun setDisposition(
        articleId: String,
        issueId: String,
        state: String,
        note: String = "",
        addToWhitelist: Boolean = false
    ): ArticleMutationResult {
        val body = JSONObject().put("state", state)
        if (note.isNotBlank()) body.put("note", note)
        if (addToWhitelist) body.put("add_to_whitelist", true)
        val resp = json("/api/manuscripts/$articleId/issues/$issueId/disposition", body)
        return ArticleMutationResult(
            article = readArticle(resp),
            lexiconPromoted = resp.optJSONObject("lexicon_promoted") != null
        )
    }

    fun action(
        article: Article,
        action: String,
        note: String = "",
        paragraph: Int? = null,
        quote: String? = null,
        nextReviewerId: String? = null
    ): Article {
        val body = JSONObject()
            .put("action", action)
            .put("version", article.latestVersionNo ?: 1)
            .put("note", note)
        paragraph?.let { body.put("paragraph_id", "P${it + 1}") }
        quote?.let { body.put("quote", it) }
        nextReviewerId?.let { body.put("next_reviewer_id", it) }
        return readArticle(json("/api/manuscripts/${article.id}/actions", body))
    }

    fun recordAdoption(
        article: Article,
        issueId: String,
        mode: String,
        paragraph: Int? = null,
        quote: String? = null,
        suggestion: String? = null,
        apply: Boolean = false,
        replacement: String? = null
    ): ArticleMutationResult {
        val body = JSONObject()
            .put("version", article.latestVersionNo ?: 1)
            .put("action", mode)
            .put("issue_id", issueId)
            .put("suggestion", suggestion.orEmpty())
            .put("apply", apply)
        paragraph?.let { body.put("paragraph_id", "P${it + 1}") }
        quote?.let { body.put("quote", it) }
        if (replacement != null) body.put("replacement", replacement)
        val resp = json("/api/manuscripts/${article.id}/adoptions", body)
        val embedded = resp.optJSONObject("article")
        val updated = if (embedded != null) readArticle(embedded) else article(article.id)
        return ArticleMutationResult(
            article = updated,
            lexiconPromoted = resp.optJSONObject("lexicon_promoted") != null
        )
    }

    fun deleteDraft(articleId: String) {
        request("/api/manuscripts/$articleId", "DELETE") { it.checkStatus() }
    }

    fun diff(articleId: String, fromVersion: Int, toVersion: Int): VersionDiff {
        val data = json("/api/manuscripts/$articleId/diff?from_version=$fromVersion&to_version=$toVersion")
        val stats = data.optJSONObject("stats")
        val paragraphs = data.optJSONArray("paragraphs")?.objects().orEmpty().map { p ->
            DiffParagraph(
                type = p.optString("type", "same"),
                ops = p.optJSONArray("ops")?.objects().orEmpty().map { op ->
                    DiffOp(op = op.optString("op", "equal"), text = op.optString("text", ""))
                }
            )
        }
        val addedChars = paragraphs.sumOf { para ->
            para.ops.filter { it.op == "insert" }.sumOf { it.text.length }
        }
        val removedChars = paragraphs.sumOf { para ->
            para.ops.filter { it.op == "delete" }.sumOf { it.text.length }
        }
        val changedParagraphs = paragraphs.count { it.type != "same" }.takeIf { it > 0 }
            ?: (stats?.optInt("changed", 0) ?: 0)
        return VersionDiff(
            fromVersion = data.optInt("from_version", fromVersion),
            toVersion = data.optInt("to_version", toVersion),
            fromLabel = data.optString("from_label", "第 $fromVersion 版"),
            toLabel = data.optString("to_label", "第 $toVersion 版"),
            addedChars = addedChars,
            removedChars = removedChars,
            changedParagraphs = changedParagraphs,
            paragraphs = paragraphs
        )
    }

    fun lexicon(): LexiconPayload {
        val data = json("/api/lexicon")
        val entries = data.optJSONArray("entries")?.objects().orEmpty().map(::parseLexiconEntry)
        return LexiconPayload(
            entries = entries,
            canEdit = data.optBoolean("can_edit", false),
            updatedAt = data.timestamp("updated_at"),
            feedbackCount = data.optInt("feedback_count", 0)
        )
    }

    fun addLexicon(
        word: String,
        suggestion: String,
        replacement: String?,
        note: String,
        category: String,
        level: String
    ): LexiconEntry {
        val body = JSONObject()
            .put("word", word)
            .put("suggestion", suggestion)
            .put("note", note)
            .put("category", category)
            .put("level", level)
        if (!replacement.isNullOrBlank()) body.put("replacement", replacement)
        val resp = json("/api/lexicon", body)
        return parseLexiconEntry(resp.optJSONObject("entry") ?: resp)
    }

    fun updateLexicon(
        entryId: String,
        word: String? = null,
        suggestion: String? = null,
        replacement: String? = null,
        note: String? = null,
        category: String? = null,
        level: String? = null,
        enabled: Boolean? = null
    ): LexiconEntry {
        val body = JSONObject()
        word?.let { body.put("word", it) }
        suggestion?.let { body.put("suggestion", it) }
        replacement?.let { body.put("replacement", it) }
        note?.let { body.put("note", it) }
        category?.let { body.put("category", it) }
        level?.let { body.put("level", it) }
        enabled?.let { body.put("enabled", it) }
        val resp = jsonPut("/api/lexicon/$entryId", body)
        return parseLexiconEntry(resp.optJSONObject("entry") ?: resp)
    }

    fun deleteLexicon(entryId: String) {
        request("/api/lexicon/$entryId", "DELETE") { it.checkStatus() }
    }

    fun lexiconLog(): List<LexiconLogEntry> =
        json("/api/lexicon/log").optJSONArray("log")?.objects().orEmpty().map { item ->
            LexiconLogEntry(
                at = item.timestamp("at"),
                actor = item.optString("actor"),
                role = item.optString("role"),
                op = item.optString("op").ifBlank { item.optString("action") },
                word = item.optString("word"),
                before = item.text("before"),
                after = item.text("after") ?: item.text("detail")
            )
        }

    fun inbox(): List<InboxItem> =
        json("/api/inbox").optJSONArray("items")?.objects().orEmpty().map { item ->
            InboxItem(
                id = item.optString("id"),
                kind = item.optString("kind"),
                articleId = item.optString("article_id"),
                title = item.optString("title"),
                actor = item.optString("actor"),
                at = item.timestamp("at"),
                note = item.optString("note")
            )
        }

    fun resetDemo(): Int = json("/api/demo/reset", JSONObject()).optInt("seeded", 0)

    fun downloadSigned(article: Article, file: File) {
        request("/api/manuscripts/${article.id}/signed", "GET") { connection ->
            connection.checkStatus()
            try {
                connection.inputStream.use { input ->
                    file.outputStream().use { output -> input.copyTo(output) }
                }
            } catch (ex: Exception) {
                file.delete()
                throw ex
            }
        }
    }

    // ---------------------------------------------------------------- HTTP 工具

    private fun json(path: String, payload: JSONObject? = null): JSONObject =
        request(path, if (payload == null) "GET" else "POST") { connection ->
            if (payload != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            }
            JSONObject(connection.body())
        }

    private fun jsonPut(path: String, payload: JSONObject): JSONObject =
        request(path, "PUT") { connection ->
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            JSONObject(connection.body())
        }

    private fun <T> request(path: String, method: String, call: (HttpURLConnection) -> T): T {
        val connection = URL(baseUrl.trimEnd('/') + path).openConnection() as HttpURLConnection
        connection.instanceFollowRedirects = false
        connection.requestMethod = method
        connection.connectTimeout = 10_000
        connection.readTimeout = 150_000
        token?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
        return try {
            call(connection)
        } finally {
            connection.disconnect()
        }
    }

    private fun HttpURLConnection.body(): String {
        checkStatus()
        return inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    private fun HttpURLConnection.checkStatus() {
        val code = responseCode
        if (code in 200..299) return
        val raw = errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
        val detail = raw?.let { runCatching { JSONObject(it).optString("detail") }.getOrNull() }
        throw IllegalStateException(detail?.takeIf { it.isNotBlank() } ?: "后端请求失败（HTTP $code）")
    }

    // ---------------------------------------------------------------- JSON 解析

    private fun parseCheckJob(obj: JSONObject): CheckJobStatus = CheckJobStatus(
        jobId = obj.optString("job_id"),
        articleId = obj.optString("article_id"),
        version = obj.optInt("version", 1),
        status = obj.optString("status", "RUNNING"),
        stage = obj.optString("stage", "PARSE"),
        stageLabel = obj.optString("stage_label", "准备核验…"),
        progress = obj.optDouble("progress", 0.0).toFloat().coerceIn(0f, 1f),
        found = obj.optInt("found", 0),
        ruleCount = obj.optInt("rule_count", 0),
        aiCount = obj.optInt("ai_count", 0),
        degraded = obj.optBoolean("degraded", false),
        aiError = obj.text("ai_error"),
        error = obj.text("error")
    )

    private fun parseLexiconEntry(obj: JSONObject): LexiconEntry = LexiconEntry(
        id = obj.optString("id"),
        word = obj.optString("word"),
        suggestion = obj.optString("suggestion"),
        replacement = obj.text("replacement"),
        note = obj.optString("note", ""),
        category = obj.optString("category", "TYPO"),
        level = obj.optString("level", "MEDIUM"),
        enabled = obj.optBoolean("enabled", true)
    )

    private fun readArticle(data: JSONObject): Article {
        val id = data.getString("article_id")
        val latest = data.getInt("latest_version")
        val source = data.getJSONObject("paragraphs")
        val paragraphs = (1..source.length()).map { source.getString("P$it") }
        val timeline = data.optJSONArray("timeline")?.objects().orEmpty()
        val lastReturn = timeline.lastOrNull { it.optString("action") == "RETURN" }
        val versions = data.optJSONArray("versions")?.objects().orEmpty()
        val version = versions.firstOrNull { it.optInt("version") == latest }
        val signers = data.optJSONObject("signers")

        val checkSummaryObj = data.optJSONObject("check_summary")
        val checkSummary = checkSummaryObj?.let { s ->
            val byCatObj = s.optJSONObject("by_category")
            val byCat = buildMap {
                byCatObj?.keys()?.forEach { k -> put(k, byCatObj.optInt(k, 0)) }
            }
            CheckSummary(
                rounds = s.optInt("rounds", 1),
                lastCheckedAt = s.timestamp("last_checked_at"),
                total = s.optInt("total", 0),
                open = s.optInt("open", 0),
                high = s.optInt("high", 0),
                medium = s.optInt("medium", 0),
                low = s.optInt("low", 0),
                byCategory = byCat,
                stale = s.optBoolean("stale", false),
                model = s.optString("model", ""),
                degraded = s.optBoolean("degraded", false),
                aiError = s.text("ai_error")
            )
        }

        val findings = data.optJSONArray("issues")?.objects().orEmpty().mapIndexedNotNull { index, item ->
            val paragraph = item.paragraphIndex() ?: 0
            val quote = item.text("quote").orEmpty()
            if (quote.isEmpty()) return@mapIndexedNotNull null
            val located = paragraphs.getOrNull(paragraph)?.indexOf(quote) ?: -1
            val start = item.optInt("char_start", -1).takeIf { it >= 0 } ?: located
            val end = item.optInt("char_end", -1).takeIf { it > start } ?: if (start >= 0) start + quote.length else -1
            val dispObj = item.optJSONObject("disposition")
            val disp = dispObj?.let {
                IssueDisposition(
                    state = it.optString("state", "OPEN"),
                    actor = it.optString("actor", ""),
                    role = it.text("role"),
                    at = it.timestamp("at"),
                    note = it.optString("note", "")
                )
            }
            Finding(
                id = item.text("issue_id") ?: "$latest-$index",
                level = item.text("level")?.let { runCatching { FindingLevel.valueOf(it) }.getOrNull() } ?: FindingLevel.L2,
                kind = item.text("kind")?.let { runCatching { FindingKind.valueOf(it) }.getOrNull() } ?: FindingKind.CONSISTENCY,
                paragraphIndex = paragraph,
                start = start,
                end = end,
                quote = quote,
                title = item.text("title")?.takeIf { it.isNotBlank() } ?: "待核实",
                detail = item.text("reason").orEmpty(),
                evidence = item.optJSONArray("evidence")?.objects().orEmpty().map { evidence ->
                    val relation = EvidenceRelation.from(evidence.text("relation"))
                    Evidence(
                        label = when (relation) {
                            EvidenceRelation.CONFLICTS -> "冲突证据"
                            EvidenceRelation.SUPPORTS -> "支持证据"
                            EvidenceRelation.UNKNOWN -> "材料摘录"
                        },
                        delta = 0.0,
                        source = evidence.text("source"),
                        quote = evidence.text("quote"),
                        relation = relation
                    )
                },
                confidence = 0.0,
                suggestions = listOfNotNull(item.text("suggestion")?.takeIf { it.isNotBlank() }),
                needsConfirm = item.optBoolean("needs_human", true),
                resolved = disp?.state == "FIXED",
                ignored = disp?.state == "IGNORED",
                category = FindingCategory.from(item.text("category")),
                status = VerifyStatus.from(item.text("status")),
                replacement = item.text("replacement"),
                source = item.optString("source", "AI"),
                risk = item.optString("risk", "MEDIUM"),
                anchorState = item.optString("anchor_state", "OK"),
                round = item.optInt("round", 1),
                disposition = disp
            )
        }

        return Article(
            id = id,
            title = version?.text("title") ?: data.getString("title"),
            pushText = "",
            paragraphs = paragraphs,
            status = runCatching { ArticleStatus.valueOf(data.getString("status")) }.getOrDefault(ArticleStatus.DRAFT),
            owner = data.text("owner")?.let { runCatching { Role.valueOf(it) }.getOrNull() },
            ownerName = data.text("owner_name"),
            chain = data.optJSONArray("chain")?.objects().orEmpty().map(::chainMember),
            handler = data.optJSONObject("handler")?.let(::chainMember),
            signLineText = data.text("sign_line"),
            checkRound = data.optIntOrNull("check_round"),
            adoptions = data.optJSONArray("adoptions")?.objects().orEmpty().map { item ->
                Adoption(
                    issueId = item.optString("issue_id"),
                    mode = item.optString("mode", "ADOPT"),
                    actor = item.optString("actor"),
                    at = item.timestamp("at"),
                    suggestion = item.optString("suggestion"),
                    replacement = item.text("replacement"),
                    applied = item.optBoolean("applied", false),
                    undoneAt = item.text("undone_at")?.let { item.timestamp("undone_at") }
                )
            },
            resumedLevel = data.text("resumed_level")?.let { runCatching { ReviewStep.valueOf(it) }.getOrNull() },
            currentStep = data.text("current_step")?.let { runCatching { ReviewStep.valueOf(it) }.getOrNull() },
            returnedAt = lastReturn?.text("step")?.let { runCatching { ReviewStep.valueOf(it) }.getOrNull() },
            returnedBy = lastReturn?.text("actor"),
            returnedByRole = lastReturn?.text("role")?.let { runCatching { Role.valueOf(it) }.getOrNull() },
            returnNote = data.text("return_note"),
            passedSteps = data.optJSONArray("passed_steps")?.strings().orEmpty()
                .mapNotNull { runCatching { ReviewStep.valueOf(it) }.getOrNull() }.toSet(),
            versions = versions.map { v ->
                val number = v.optInt("version", 1)
                ArticleVersion(
                    no = number,
                    createdAt = v.timestamp("created_at"),
                    author = v.optString("author", "林小舟"),
                    note = v.optString("note", ""),
                    paragraphs = if (number == latest) paragraphs else emptyList(),
                    submittedNo = v.optInt("submitted_no", 0).takeIf { no -> no > 0 },
                    label = v.text("label"),
                    authorRole = v.text("author_role")?.let { runCatching { Role.valueOf(it) }.getOrNull() },
                    sealed = v.optBoolean("sealed", false),
                    wordCount = v.optInt("word_count", 0),
                    excerpt = v.optString("excerpt", "")
                )
            },
            findings = findings,
            comments = data.optJSONArray("comments")?.objects().orEmpty().map {
                ReviewComment(
                    id = it.optString("id"),
                    author = it.optString("actor"),
                    authorRole = runCatching { Role.valueOf(it.optString("role")) }.getOrDefault(Role.REVIEW_L1),
                    paragraphIndex = it.paragraphIndex(),
                    anchorText = it.text("quote"),
                    text = it.optString("note"),
                    createdAt = it.timestamp("at"),
                    sourceVersion = it.optInt("version", latest)
                )
            },
            timeline = timeline.mapNotNull {
                val act = runCatching { ActorAction.valueOf(it.optString("action")) }.getOrNull() ?: return@mapNotNull null
                TimelineEntry(
                    at = it.timestamp("at"),
                    actor = it.optString("actor"),
                    role = runCatching { Role.valueOf(it.optString("role")) }.getOrDefault(Role.WRITER),
                    action = act,
                    step = it.text("step")?.let { s -> runCatching { ReviewStep.valueOf(s) }.getOrNull() },
                    note = it.text("note")?.takeIf(String::isNotBlank),
                    toName = it.text("to_name")
                )
            },
            activity = data.optJSONArray("activity")?.objects().orEmpty().map {
                ActivityEntry(
                    action = it.optString("action"),
                    role = it.text("role")?.let { r -> runCatching { Role.valueOf(r) }.getOrNull() },
                    actor = it.optString("actor"),
                    at = it.timestamp("at"),
                    version = it.optIntOrNull("version"),
                    note = it.text("note"),
                    paragraphIndex = it.paragraphIndex(),
                    quote = it.text("quote")
                )
            },
            signers = signers?.let { obj ->
                Signers(
                    first = obj.optString("FIRST"),
                    second = obj.optString("SECOND"),
                    final = obj.optString("FINAL")
                ).takeIf { it.first.isNotBlank() || it.second.isNotBlank() || it.final.isNotBlank() }
            },
            attachments = version?.optJSONArray("materials")?.objects().orEmpty().map {
                Attachment(it.optString("name"), "参考材料", "${it.optLong("size") / 1024} KB")
            },
            updatedAt = data.timestamp("updated_at"),
            serverChecked = version?.optBoolean("checked", false) ?: false,
            reviewedReturnNote = data.optJSONObject("reviewed_return")?.text("note"),
            allowedActions = data.optJSONArray("allowed_actions")?.strings().orEmpty().toSet(),
            draftOverride = data.optBooleanOrNull("is_current_draft"),
            latestSubmittedNoOverride = data.optIntOrNull("latest_submitted_version_no"),
            canEdit = data.optBoolean("can_edit", false),
            editMode = data.text("edit_mode"),
            canDelete = data.optBoolean("can_delete", false) || ("DELETE" in data.optJSONArray("allowed_actions")?.strings().orEmpty()),
            excerpt = version?.optString("excerpt", "") ?: paragraphs.firstOrNull().orEmpty().take(80),
            wordCount = data.optInt("word_count", 0),
            checkSummary = checkSummary,
            checkRequired = data.optBoolean("check_required", false),
            checkReady = data.optBoolean("check_ready", checkSummary != null),
            checkFresh = data.optBooleanOrNull("check_fresh")
        )
    }

    private fun JSONArray.objects() = (0 until length()).map(::getJSONObject)
    private fun JSONArray.strings() = (0 until length()).map(::getString)

    private fun chainMember(node: JSONObject): ChainMember = ChainMember(
        level = node.optInt("level", 0),
        levelLabel = node.optString("level_label"),
        role = node.text("role")?.let { runCatching { Role.valueOf(it) }.getOrNull() },
        name = node.optString("name"),
        status = node.optString("status", "PENDING"),
        memberId = node.text("member_id") ?: node.text("role")
    )

    private fun JSONObject.text(name: String): String? =
        if (!has(name) || isNull(name)) null else optString(name).takeIf { it.isNotEmpty() }

    private fun JSONObject.timestamp(name: String): Long =
        text(name)?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() } ?: 0L

    private fun JSONObject.paragraphIndex(): Int? =
        text("paragraph_id")?.removePrefix("P")?.toIntOrNull()?.minus(1)

    private fun JSONObject.optIntOrNull(name: String): Int? =
        if (has(name) && !isNull(name)) optInt(name, 0).takeIf { it > 0 } else null

    private fun JSONObject.optBooleanOrNull(name: String): Boolean? =
        if (has(name) && !isNull(name)) getBoolean(name) else null
}
