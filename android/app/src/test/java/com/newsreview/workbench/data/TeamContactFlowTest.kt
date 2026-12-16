package com.newsreview.workbench.data

import com.newsreview.workbench.domain.model.AddTeamMemberPayload
import com.newsreview.workbench.domain.model.Article
import com.newsreview.workbench.domain.model.ArticleStatus
import com.newsreview.workbench.domain.model.ChainMember
import com.newsreview.workbench.domain.model.Role
import com.newsreview.workbench.domain.model.TeamMember
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 覆盖「团队通讯录 & 添加团队成员」全链路单测：
 * 1. 默认预置 4 名成员 + 重启持久化不丢失（含全部清空后不复活）
 * 2. 检索候选用户 + 单向直加 + 防重复添加
 * 3. 搜不到人时新建成员账号并自动加入团队通讯录
 * 4. 移除成员不影响历史审稿链与签发记录
 * 5. 端到端闭环：A 添加 B → A 送审给 B → 切到 B 视角看到待办 → B 转交 C → C 签发动态署名
 */
class TeamContactFlowTest {

    @Test
    fun connectedPendingUsesMemberIdAndKeepsDemoContactsSeparate() {
        val repo = WorkbenchRepository()
        val demoContacts = repo.state.value.teamMembers
        val reviewer = TeamMember("member-a", "王老师", "wang.a", "", "编辑")
        val sameName = reviewer.copy(id = "member-b", account = "wang.b")
        val article = Article(
            id = "manuscript",
            title = "测试稿件",
            pushText = "",
            paragraphs = emptyList(),
            status = ArticleStatus.IN_REVIEW,
            handler = ChainMember(1, "初审", null, reviewer.name, memberId = reviewer.id)
        )

        repo.useServer(reviewer.role, "http://localhost", listOf(article), members = listOf(sameName), activeMember = reviewer)
        assertEquals(listOf(article), repo.state.value.pendingForMe)
        assertEquals(listOf(sameName), repo.state.value.teamMembers)
        assertTrue(repo.state.value.switchableIdentities.isEmpty())

        repo.useServer(sameName.role, "http://localhost", listOf(article), activeMember = sameName)
        assertTrue(repo.state.value.pendingForMe.isEmpty())
        assertTrue(repo.state.value.teamMembers.isEmpty())

        repo.leaveServer()
        assertEquals(demoContacts, repo.state.value.teamMembers)
    }

    @Test
    fun seedsDefaultMembersAndPersistsAcrossRestarts() {
        val storage = InMemoryTeamContactStorage()
        val firstSession = TeamContactService(storage)
        val initial = firstSession.getTeamMembers()
        assertEquals(4, initial.size)
        assertTrue(initial.any { it.name == "沈佳" })
        assertTrue(initial.any { it.name == "顾言" })
        assertTrue(initial.any { it.name == "郑毅" })

        // 添加一位目录中的同事（周宁）
        val added = firstSession.addTeamMember(
            AddTeamMemberPayload(
                userId = "u-zhouning",
                name = "周宁",
                account = "zhouning",
                department = "融媒体中心",
                title = "校对编辑",
                role = Role.REVIEW_L1
            )
        )
        assertEquals("周宁", added.name)

        // 模拟杀进程重启：同一存储重新构造 Service，数据完全保留
        val restartedSession = TeamContactService(storage)
        val afterRestart = restartedSession.getTeamMembers()
        assertEquals(5, afterRestart.size)
        assertEquals("周宁", afterRestart.first().name)
    }

    @Test
    fun emptyStatePersistsAfterRemovingAllMembers() {
        val storage = InMemoryTeamContactStorage()
        val service = TeamContactService(storage)
        service.getTeamMembers().forEach { member ->
            assertTrue(service.removeTeamMember(member.id))
        }
        assertTrue(service.getTeamMembers().isEmpty())

        // 重启后不应被默认数据覆盖复活
        val restarted = TeamContactService(storage)
        assertTrue(restarted.getTeamMembers().isEmpty())
    }

    @Test
    fun searchAndCreateNewMemberPreventsDuplicates() {
        val service = TeamContactService(InMemoryTeamContactStorage())

        // 关键词搜索命中已有目录同事
        val hits = service.searchUsers("zhouning")
        assertEquals(1, hits.size)
        assertEquals("周宁", hits.first().name)

        // 搜索不存在的新人
        assertTrue(service.searchUsers("陈默").isEmpty())

        // 创建新成员账号并自动加入团队通讯录
        val created = service.addTeamMember(
            AddTeamMemberPayload(
                userId = null,
                name = "陈默",
                account = "chenmo",
                initialPassword = "pass1234",
                department = "本校宣传部",
                title = "特约审稿人",
                role = Role.REVIEW_L1
            )
        )
        assertEquals("陈默", created.name)
        assertEquals("chenmo", created.account)
        assertEquals("陈默", service.getTeamMembers().first().name)

        // 新建用户也已同步入候选目录，移除后可再次搜到
        assertTrue(service.searchUsers("陈默").any { it.account == "chenmo" })

        // 防止重复添加同一账号
        try {
            service.addTeamMember(
                AddTeamMemberPayload(
                    userId = created.id,
                    name = "陈默",
                    account = "chenmo",
                    department = "本校宣传部",
                    title = "特约审稿人",
                    role = Role.REVIEW_L1
                )
            )
            fail("Expected duplicate member rejection")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message.orEmpty().contains("已在团队通讯录中"))
        }
    }

    @Test
    fun endToEndAddSubmitSwitchPerspectiveAndSignLoop() {
        val storage = InMemoryTeamContactStorage()
        val service = TeamContactService(storage)
        val repo = WorkbenchRepository()
        repo.setTeamMembers(service.getTeamMembers())

        // 1. A（林小舟）登录并新建成员 B（陈默）
        repo.login(Role.WRITER)
        val memberB = service.addTeamMember(
            AddTeamMemberPayload(
                userId = null,
                name = "陈默",
                account = "chenmo",
                initialPassword = "init1234",
                department = "本校宣传部",
                title = "特约编辑",
                role = Role.REVIEW_L1
            )
        )
        repo.setTeamMembers(service.getTeamMembers())
        assertTrue(repo.state.value.switchableIdentities.any { it.name == "陈默" })

        // 2. A 起草稿件并送审给 B（陈默）
        val articleId = repo.importFromDocx(
            title = "本校春季融媒交流会顺利召开",
            paragraphs = listOf("4月12日，本校举办春季融媒交流会，各单位通讯员代表参加。"),
            runInitialCheck = true
        )
        repo.submit(articleId, nextReviewer = memberB.name)

        val submitted = repo.state.value.article(articleId)
        assertNotNull(submitted)
        assertEquals(ArticleStatus.IN_REVIEW, submitted!!.status)
        assertEquals("陈默", submitted.handlerName)

        // 3. 切到同为 REVIEW_L1 的沈佳视角：不应误看到指派给陈默的待办
        repo.login(Role.REVIEW_L1)
        assertFalse(repo.state.value.pendingForMe.any { it.id == articleId })

        // 4. 切到 B（陈默）视角：立即看到待办、收件箱与审批权限
        repo.switchToMember(memberB)
        assertEquals("陈默", repo.state.value.userName)
        assertTrue(repo.state.value.pendingForMe.any { it.id == articleId })
        assertTrue(repo.state.value.inbox.any { it.articleId == articleId && it.kind == "ASSIGNED" })
        val asB = repo.state.value.article(articleId)!!
        assertTrue("PASS" in asB.allowedActions)
        assertTrue("SIGN" in asB.allowedActions)

        // 5. B 通过并转交沈佳；沈佳签发，动态署名行完整保留二人
        repo.passToNext(articleId, nextReviewer = "沈佳")
        assertFalse(repo.state.value.pendingForMe.any { it.id == articleId })

        repo.login(Role.REVIEW_L1)
        assertTrue(repo.state.value.pendingForMe.any { it.id == articleId })
        repo.sign(articleId)

        val signed = repo.state.value.article(articleId)!!
        assertEquals(ArticleStatus.SIGNED, signed.status)
        assertTrue(signed.signedLine.orEmpty().contains("陈默"))
        assertTrue(signed.signedLine.orEmpty().contains("沈佳"))

        // 6. 事后从通讯录移除陈默，不影响已签发稿件的历史审核链与署名
        assertTrue(service.removeTeamMember(memberB.id))
        repo.setTeamMembers(service.getTeamMembers())
        assertFalse(repo.state.value.teamMembers.any { it.id == memberB.id })
        val afterRemove = repo.state.value.article(articleId)!!
        assertTrue(afterRemove.signedLine.orEmpty().contains("陈默"))
        assertTrue(afterRemove.chain.any { it.name == "陈默" })
    }

    @Test
    fun offlineSelfPassBlockedAndReturnedAdoptionCreatesNewDraftForResubmit() {
        val repo = WorkbenchRepository()
        repo.login(Role.WRITER)
        val id = repo.importFromDocx(
            title = "退回改稿与防自转闭环",
            paragraphs = listOf("本次活动将再接再励，各单位师生热烈参与。"),
            runInitialCheck = true
        )
        repo.submit(id, nextReviewer = "沈佳")

        // 1. 审稿人沈佳不能将稿件转交给自己
        repo.login(Role.REVIEW_L1)
        assertFalse(repo.passToNext(id, nextReviewer = "沈佳"))
        assertEquals("沈佳", repo.state.value.article(id)!!.handlerName)

        // 2. 退回给写稿人
        repo.returnToWriter(id, note = "修正错别字后再提交")
        repo.login(Role.WRITER)
        val returned = repo.state.value.article(id)!!
        assertEquals(ArticleStatus.RETURNED, returned.status)
        assertTrue(returned.needsRevisionBeforeResubmit)

        // 3. 通过一键采纳直接改入正文 -> 自动生成未封存新版并标记核验过时
        val typo = returned.findings.first { it.quote.contains("再接再励") }
        repo.recordAdoption(id, typo.id, "ADOPT", replacementOverride = "再接再厉")
        val afterAdopt = repo.state.value.article(id)!!
        assertEquals(2, afterAdopt.versions.size)
        assertFalse(afterAdopt.needsRevisionBeforeResubmit)
        assertTrue(afterAdopt.isCheckStale)

        // 4. 复检最新正文后核验恢复新鲜，可直接重新送审
        repo.recheckLocal(id)
        val rechecked = repo.state.value.article(id)!!
        assertFalse(rechecked.isCheckStale)
        assertFalse(rechecked.needsFreshCheckForSubmit)

        repo.submit(id, nextReviewer = "沈佳")
        assertEquals(ArticleStatus.IN_REVIEW, repo.state.value.article(id)!!.status)
    }
}
