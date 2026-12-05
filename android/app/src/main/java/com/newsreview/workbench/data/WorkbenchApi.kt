package com.newsreview.workbench.data

import com.newsreview.workbench.domain.model.*
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.time.OffsetDateTime
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/** An uploaded file is streamed from its Android document URI. */
data class WordUpload(val name: String, val open: () -> InputStream)

/** 送审时可选的"下一位审稿人"（PG-08 实名名单）。 */
data class ReviewerOption(val role: String, val name: String)

class WorkbenchApi(private val baseUrl: String) {
    private var token: String? = null

    fun login(role: Role, password: String) {
        token = json("/api/session", JSONObject().put("role", role.name).put("password", password))
            .getString("token")
    }

    fun articles(): List<Article> = json("/api/manuscripts").getJSONArray("articles").objects().map {
        Article(
            id = it.getString("article_id"),
            title = it.getString("title"),
            pushText = "",
            paragraphs = emptyList(),
            status = ArticleStatus.valueOf(it.getString("status")),
            currentStep = it.text("current_step")?.let(ReviewStep::valueOf),
            handler = it.optJSONObject("handler")?.let(::chainMember),
            updatedAt = it.timestamp("updated_at"),
            summaryVersionNo = it.optIntOrNull("latest_version"),
            draftOverride = it.optBooleanOrNull("is_current_draft"),
            latestSubmittedNoOverride = it.optIntOrNull("latest_submitted_version_no")
        )
    }

    /** 送审选人用的审稿人实名名单（不含写稿人自己）。 */
    fun reviewers(): List<ReviewerOption> =
        json("/api/reviewers").getJSONArray("reviewers").objects().map {
            ReviewerOption(role = it.optString("role"), name = it.optString("name"))
        }

    fun article(id: String): Article = readArticle(json("/api/manuscripts/$id"))

    fun originalParagraph(id: String, version: Int, index: Int): String =
        json("/api/manuscripts/$id/versions/$version/paragraphs").getString("P${index + 1}")

    fun upload(manuscript: WordUpload, materials: List<WordUpload>, id: String? = null,
               title: String? = null, note: String? = null): String {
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

    fun check(article: Article) {
        json("/api/manuscripts/${article.id}/versions/${article.currentVersion!!.no}/check", JSONObject())
    }

    fun action(article: Article, action: String, note: String = "", paragraph: Int? = null,
               quote: String? = null, nextReviewer: String? = null): Article {
        val body = JSONObject()
            .put("action", action)
            .put("version", article.currentVersion!!.no)
            .put("note", note)
        paragraph?.let { body.put("paragraph_id", "P${it + 1}") }
        quote?.let { body.put("quote", it) }
        nextReviewer?.let { body.put("next_reviewer", it) }
        return readArticle(json("/api/manuscripts/${article.id}/actions", body))
    }

    /**
     * 登记 AI 建议的处置（COPY / ADOPT / UNDO）。后端只记账，"采用"对正文的替换由客户端
     * 写进新版正文；这里回读一次详情，把最新的留痕与正文一起带回来。
     */
    fun recordAdoption(
        article: Article, issueId: String, mode: String,
        paragraph: Int? = null, quote: String? = null, suggestion: String? = null
    ): Article {
        val body = JSONObject()
            .put("version", article.currentVersion!!.no)
            .put("action", mode)
            .put("issue_id", issueId)
            .put("suggestion", suggestion.orEmpty())
        paragraph?.let { body.put("paragraph_id", "P${it + 1}") }
        quote?.let { body.put("quote", it) }
        json("/api/manuscripts/${article.id}/adoptions", body)
        return article(article.id)
    }

    /** 删除本人名下的草稿（§5.1）。非草稿 / 非本人由后端 403 / 409 拒绝。 */
    fun deleteDraft(articleId: String) {
        request("/api/manuscripts/$articleId", "DELETE") { it.checkStatus() }
    }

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

    private fun json(path: String, payload: JSONObject? = null): JSONObject =
        request(path, if (payload == null) "GET" else "POST") { connection ->
            if (payload != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            }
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

    private fun readArticle(data: JSONObject): Article {
        val id = data.getString("article_id")
        val latest = data.getInt("latest_version")
        val source = data.getJSONObject("paragraphs")
        val paragraphs = (1..source.length()).map { source.getString("P$it") }
        val timeline = data.getJSONArray("timeline").objects()
        val lastReturn = timeline.lastOrNull { it.getString("action") == "RETURN" }
        val versions = data.getJSONArray("versions").objects()
        val version = versions.first { it.getInt("version") == latest }
        val signers = data.optJSONObject("signers")
        return Article(
            id = id,
            title = version.text("title") ?: data.getString("title"),
            pushText = "",
            paragraphs = paragraphs,
            status = ArticleStatus.valueOf(data.getString("status")),
            owner = data.text("owner")?.let { runCatching { Role.valueOf(it) }.getOrNull() },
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
                    undoneAt = item.text("undone_at")?.let { item.timestamp("undone_at") }
                )
            },
            resumedLevel = data.text("resumed_level")?.let {
                runCatching { ReviewStep.valueOf(it) }.getOrNull()
            },
            currentStep = data.text("current_step")?.let(ReviewStep::valueOf),
            returnedAt = lastReturn?.text("step")?.let(ReviewStep::valueOf),
            returnedBy = lastReturn?.text("actor"),
            returnNote = data.text("return_note"),
            passedSteps = data.getJSONArray("passed_steps").let { array ->
                (0 until array.length()).map { ReviewStep.valueOf(array.getString(it)) }.toSet()
            },
            versions = versions.map {
                val number = it.getInt("version")
                ArticleVersion(number, it.timestamp("created_at"), "写稿人", it.getString("note"),
                    if (number == latest) paragraphs else emptyList(),
                    submittedNo = it.optInt("submitted_no", 0).takeIf { no -> no > 0 })
            },
            findings = data.getJSONArray("issues").objects().mapIndexedNotNull { index, item ->
                val paragraph = item.paragraphIndex() ?: return@mapIndexedNotNull null
                val quote = item.text("quote").orEmpty()
                if (quote.isEmpty()) return@mapIndexedNotNull null
                // 服务端已经把 quote 在正文里的字符区间算好了（quote 一定找得到）。
                // 老服务端 / 缺字段时才回退到本段 indexOf；实在定位不到就留 -1，宁可不高亮也不画错。
                val located = paragraphs.getOrNull(paragraph)?.indexOf(quote) ?: -1
                val start = item.optInt("char_start", -1).takeIf { it >= 0 } ?: located
                val end = item.optInt("char_end", -1).takeIf { it > start } ?: (start + quote.length)
                Finding(
                    id = item.text("issue_id") ?: "$latest-$index",
                    level = item.text("level")?.let { runCatching { FindingLevel.valueOf(it) }.getOrNull() }
                        ?: FindingLevel.L2,
                    kind = item.text("kind")?.let { runCatching { FindingKind.valueOf(it) }.getOrNull() }
                        ?: FindingKind.CONSISTENCY,
                    paragraphIndex = paragraph, start = start, end = end,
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
                    category = FindingCategory.from(item.text("category")),
                    status = VerifyStatus.from(item.text("status"))
                )
            },
            comments = data.getJSONArray("comments").objects().map {
                ReviewComment(it.getString("id"), it.getString("actor"), Role.valueOf(it.getString("role")),
                    it.paragraphIndex(), it.text("quote"), it.getString("note"), it.timestamp("at"),
                    sourceVersion = it.getInt("version"))
            },
            timeline = timeline.map {
                TimelineEntry(it.timestamp("at"), it.getString("actor"), Role.valueOf(it.getString("role")),
                    ActorAction.valueOf(it.getString("action")), it.text("step")?.let(ReviewStep::valueOf),
                    it.text("note")?.takeIf(String::isNotBlank))
            },
            // 新后端把 signers 存成「级次文案 → 姓名」的字典（不再固定三审）；老客户端仍读它。
            // 取不到就留 null，署名行统一以 sign_line 为准。
            signers = signers?.let { obj ->
                Signers(
                    first = obj.optString("FIRST"),
                    second = obj.optString("SECOND"),
                    final = obj.optString("FINAL")
                ).takeIf { it.first.isNotBlank() || it.second.isNotBlank() || it.final.isNotBlank() }
            },
            attachments = version.getJSONArray("materials").objects().map {
                Attachment(it.getString("name"), "参考材料", "${it.getLong("size") / 1024} KB")
            },
            updatedAt = data.timestamp("updated_at"),
            serverChecked = version.optBoolean("checked"),
            reviewedReturnNote = data.optJSONObject("reviewed_return")?.text("note"),
            allowedActions = data.getJSONArray("allowed_actions").let { array ->
                (0 until array.length()).map { array.getString(it) }.toSet()
            },
            draftOverride = data.optBooleanOrNull("is_current_draft"),
            latestSubmittedNoOverride = data.optIntOrNull("latest_submitted_version_no")
        )
    }

    private fun JSONArray.objects() = (0 until length()).map(::getJSONObject)
    /** 把后端给的链节点 / 处理人映射成前端模型；role 认不出时留 null，不抛异常。 */
    private fun chainMember(node: JSONObject): ChainMember = ChainMember(
        level = node.optInt("level", 0),
        levelLabel = node.optString("level_label"),
        role = node.text("role")?.let { runCatching { Role.valueOf(it) }.getOrNull() },
        name = node.optString("name"),
        status = node.optString("status", "PENDING")
    )

    private fun JSONObject.text(name: String): String? = if (isNull(name)) null else optString(name)
    private fun JSONObject.timestamp(name: String): Long =
        text(name)?.let { OffsetDateTime.parse(it).toInstant().toEpochMilli() } ?: 0L
    private fun JSONObject.paragraphIndex(): Int? = text("paragraph_id")
        ?.removePrefix("P")?.toIntOrNull()?.minus(1)

    /** 只认后端真的给了值的字段：缺字段或显式 null 都返回 null，交给版本表推算。 */
    private fun JSONObject.optIntOrNull(name: String): Int? = optInt(name, 0).takeIf { it > 0 }

    private fun JSONObject.optBooleanOrNull(name: String): Boolean? =
        if (has(name) && !isNull(name)) getBoolean(name) else null
}
