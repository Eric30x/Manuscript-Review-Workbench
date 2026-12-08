package com.newsreview.workbench.domain.diff

import com.newsreview.workbench.domain.model.ArticleVersion
import com.newsreview.workbench.domain.model.DiffOp
import com.newsreview.workbench.domain.model.DiffParagraph
import com.newsreview.workbench.domain.model.VersionDiff

/**
 * 纯 Kotlin 轻量版本 Diff 引擎（用于离线演示态版本对比；联机时直接走后端 `/diff`）。
 * 采用段落对齐 + 字符级 LCS，生成与后端一致的 `VersionDiff` 结构。
 */
object LocalDiff {

    fun compare(from: ArticleVersion, to: ArticleVersion): VersionDiff {
        val a = from.paragraphs
        val b = to.paragraphs
        val result = mutableListOf<DiffParagraph>()
        var addedChars = 0
        var removedChars = 0
        var changedCount = 0

        val maxLen = maxOf(a.size, b.size)
        for (i in 0 until maxLen) {
            val left = a.getOrNull(i)
            val right = b.getOrNull(i)
            when {
                left == null && right != null -> {
                    addedChars += right.length
                    changedCount++
                    result += DiffParagraph("added", listOf(DiffOp("insert", right)))
                }
                left != null && right == null -> {
                    removedChars += left.length
                    changedCount++
                    result += DiffParagraph("removed", listOf(DiffOp("delete", left)))
                }
                left == right && left != null -> {
                    result += DiffParagraph("same", listOf(DiffOp("equal", left)))
                }
                left != null && right != null -> {
                    val ops = diffChars(left, right)
                    addedChars += ops.filter { it.op == "insert" }.sumOf { it.text.length }
                    removedChars += ops.filter { it.op == "delete" }.sumOf { it.text.length }
                    changedCount++
                    result += DiffParagraph("changed", ops)
                }
            }
        }
        return VersionDiff(
            fromVersion = from.no,
            toVersion = to.no,
            fromLabel = from.displayLabel,
            toLabel = to.displayLabel,
            addedChars = addedChars,
            removedChars = removedChars,
            changedParagraphs = changedCount,
            paragraphs = result
        )
    }

    private fun diffChars(a: String, b: String): List<DiffOp> {
        if (a == b) return listOf(DiffOp("equal", a))
        // 过长段落退化为公共前后缀，避免 O(n*m) 内存膨胀
        if (a.length * b.length > 160_000) {
            return prefixSuffixDiff(a, b)
        }
        val n = a.length
        val m = b.length
        val dp = Array(n + 1) { IntArray(m + 1) }
        for (i in n - 1 downTo 0) {
            for (j in m - 1 downTo 0) {
                dp[i][j] = if (a[i] == b[j]) dp[i + 1][j + 1] + 1 else maxOf(dp[i + 1][j], dp[i][j + 1])
            }
        }
        val ops = mutableListOf<DiffOp>()
        fun push(op: String, ch: Char) {
            val last = ops.lastOrNull()
            if (last != null && last.op == op) {
                ops[ops.lastIndex] = last.copy(text = last.text + ch)
            } else {
                ops += DiffOp(op, ch.toString())
            }
        }
        var i = 0
        var j = 0
        while (i < n && j < m) {
            when {
                a[i] == b[j] -> {
                    push("equal", a[i])
                    i++
                    j++
                }
                dp[i + 1][j] >= dp[i][j + 1] -> {
                    push("delete", a[i])
                    i++
                }
                else -> {
                    push("insert", b[j])
                    j++
                }
            }
        }
        while (i < n) {
            push("delete", a[i++])
        }
        while (j < m) {
            push("insert", b[j++])
        }
        return ops
    }

    private fun prefixSuffixDiff(a: String, b: String): List<DiffOp> {
        var pre = 0
        while (pre < a.length && pre < b.length && a[pre] == b[pre]) pre++
        var suf = 0
        while (suf < a.length - pre && suf < b.length - pre &&
            a[a.length - 1 - suf] == b[b.length - 1 - suf]
        ) suf++
        val ops = mutableListOf<DiffOp>()
        if (pre > 0) ops += DiffOp("equal", a.substring(0, pre))
        val del = a.substring(pre, a.length - suf)
        val ins = b.substring(pre, b.length - suf)
        if (del.isNotEmpty()) ops += DiffOp("delete", del)
        if (ins.isNotEmpty()) ops += DiffOp("insert", ins)
        if (suf > 0) ops += DiffOp("equal", a.substring(a.length - suf))
        return ops
    }
}
