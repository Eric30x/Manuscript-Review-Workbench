package com.newsreview.workbench.domain.diff

import com.newsreview.workbench.domain.model.ArticleVersion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalDiffTest {

    @Test
    fun detectsCharInsertDeleteAndUnchangedParagraphs() {
        val v1 = ArticleVersion(
            no = 1,
            createdAt = 1000L,
            author = "林小舟",
            note = "初稿",
            paragraphs = listOf("活动现场反应热烈。", "共有120名师生参加。")
        )
        val v2 = ArticleVersion(
            no = 2,
            createdAt = 2000L,
            author = "沈佳",
            note = "审稿修订",
            paragraphs = listOf("活动现场反响热烈。", "共有120名师生参加。", "下一步将持续推进。")
        )

        val diff = LocalDiff.compare(v1, v2)
        assertEquals(2, diff.changedParagraphs)
        assertEquals("changed", diff.paragraphs[0].type)
        assertEquals("same", diff.paragraphs[1].type)
        assertEquals("added", diff.paragraphs[2].type)
        assertTrue(diff.paragraphs[0].ops.any { it.op == "delete" && it.text == "应" })
        assertTrue(diff.paragraphs[0].ops.any { it.op == "insert" && it.text == "响" })
    }
}
