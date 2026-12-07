package com.newsreview.workbench.ui.components

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.newsreview.workbench.domain.model.ArticleImage
import com.newsreview.workbench.domain.model.ArticleTable
import com.newsreview.workbench.ui.theme.AppColors
import com.newsreview.workbench.ui.theme.AppSpacing

/*
 * 正文里的图与表。版式口径照 v3 设计系统 .doc table / .fig / .caption：
 *  - 表格走「三线表」：只有顶线、表头下线、底线三根横线，竖线一根不画，
 *    表头 600 字重、数字列右对齐（中文公文与新闻稿里表格就长这样）；
 *  - 图片按原比例铺满正文栏宽，圆角 8，下方居中图注；
 *  - 图注与正文一样用衬线字（读起来是"印刷品"而不是"App 里的一个模块"）。
 */

/** 图注 / 表题的衬线小字（12.5sp，居中，InkFaint）。 */
private val captionStyle = TextStyle(
    fontFamily = FontFamily.Serif,
    fontSize = 12.5.sp,
    lineHeight = 19.sp,
    color = AppColors.InkFaint,
    textAlign = TextAlign.Center
)

/** 表格文字：14.5sp，行高 1.7，正文色。 */
private val cellStyle = TextStyle(
    fontSize = 14.5.sp,
    lineHeight = 25.sp,
    color = AppColors.Ink
)

/** word/media 里的文件名不该当图注显示（image1.png 这种没有阅读价值）。 */
private fun isFileName(caption: String): Boolean =
    Regex("(?i)^(image|picture|photo|img|media)[-_]?\\d*\\.(png|jpe?g|gif|bmp|webp|emf|wmf|tiff?)$")
        .matches(caption.trim())

/**
 * 一张图。三种兜底顺序：真实位图（Word 导入）→ 内置资源 → 老数据的文字占位。
 * 位图解码失败时不留白框，直接退回下一档。
 */
@Composable
fun DocumentFigure(image: ArticleImage, modifier: Modifier = Modifier) {
    val bitmap = remember(image.bytes) {
        image.bytes?.let { bytes ->
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
        }
    }
    val shape = RoundedCornerShape(8.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = AppSpacing.sm, bottom = AppSpacing.xxs),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        when {
            bitmap != null -> Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = image.caption,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape),
                contentScale = ContentScale.FillWidth
            )

            image.resId != 0 -> Image(
                painter = painterResource(image.resId),
                contentDescription = image.caption,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(shape),
                contentScale = ContentScale.Crop
            )
        }
        // 没有位图的老数据只留一行图注，不放灰色占位块（占位块在演示里就是"没做完"）。
        val caption = image.caption.takeIf { it.isNotBlank() && !isFileName(it) }
            ?: image.placeholder.takeIf { it.isNotBlank() && !isFileName(it) }
        if (caption != null) {
            Text(
                text = caption,
                style = captionStyle,
                modifier = Modifier.padding(top = AppSpacing.sm, start = AppSpacing.lg, end = AppSpacing.lg)
            )
        }
    }
}

/**
 * 一张三线表。列数取表头与数据行的最大值，列宽均分；
 * 整列都是数字（含 % / 小数）时该列右对齐 —— 统计表的数字列就该齐边。
 */
@Composable
fun DocumentTable(table: ArticleTable, modifier: Modifier = Modifier) {
    val colCount = maxOf(table.headers.size, table.rows.maxOfOrNull { it.size } ?: 0)
    if (colCount == 0) return
    val numericColumns = remember(table) {
        (0 until colCount).map { col ->
            val cells = table.rows.mapNotNull { it.getOrNull(col) }.filter { it.isNotBlank() }
            cells.isNotEmpty() && cells.all { cell ->
                cell.replace("%", "").replace(",", "").replace("—", "-").trim().toDoubleOrNull() != null
            }
        }
    }
    // 列宽按内容长短分（而不是均分）：不然「09:00–11:00」这种长单元格会被挤成两行。
    val columnWeights = remember(table) {
        (0 until colCount).map { col ->
            val longest = (listOf(table.headers.getOrNull(col).orEmpty()) +
                table.rows.map { it.getOrNull(col).orEmpty() }).maxOf { it.length }
            (longest / 6f).coerceIn(1f, 2.2f)
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = AppSpacing.md, bottom = AppSpacing.sm)
    ) {
        table.caption?.takeIf { it.isNotBlank() }?.let { caption ->
            Text(
                text = caption,
                style = captionStyle.copy(color = AppColors.InkSoft),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = AppSpacing.sm)
            )
        }
        // 顶线
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.5.dp)
                .background(AppColors.Ink)
        )
        if (table.headers.isNotEmpty()) {
            Row(Modifier.fillMaxWidth()) {
                table.headers.forEachIndexed { index, header ->
                    Text(
                        text = header,
                        style = cellStyle.copy(fontWeight = FontWeight.SemiBold),
                        textAlign = if (numericColumns[index]) TextAlign.End else TextAlign.Start,
                        modifier = Modifier
                            .weight(columnWeights[index])
                            .padding(horizontal = 6.dp, vertical = AppSpacing.sm)
                    )
                }
            }
            // 表头下线
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(AppColors.Ink)
            )
        }
        table.rows.forEachIndexed { rowIndex, row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top
            ) {
                (0 until colCount).forEach { col ->
                    Text(
                        text = row.getOrNull(col).orEmpty(),
                        style = cellStyle,
                        textAlign = if (numericColumns[col]) TextAlign.End else TextAlign.Start,
                        modifier = Modifier
                            .weight(columnWeights[col])
                            .padding(horizontal = 6.dp, vertical = AppSpacing.sm)
                    )
                }
            }
            val lastRow = rowIndex == table.rows.lastIndex
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(if (lastRow) 1.5.dp else 1.dp)
                    .background(if (lastRow) AppColors.Ink else AppColors.Line)
            )
        }
    }
}
