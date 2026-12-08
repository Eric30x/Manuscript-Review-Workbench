package com.newsreview.workbench.domain.docx

import android.util.Xml
import com.newsreview.workbench.domain.model.ArticleImage
import com.newsreview.workbench.domain.model.ArticleTable
import com.newsreview.workbench.domain.model.RevisionKind
import com.newsreview.workbench.domain.model.TrackedRevision
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.io.StringReader
import java.util.zip.ZipInputStream

data class DocxContent(
    val title: String?,
    val paragraphs: List<String>,
    val revisions: List<TrackedRevision>,
    /** 正文里的表格（按在原文档中的前后顺序）。 */
    val tables: List<ArticleTable> = emptyList(),
    /** 正文里的图片（word/media 目录 的真实字节）。 */
    val images: List<ArticleImage> = emptyList()
)

/**
 * .docx 解析。
 *
 * 选型说明：Android 上引 Apache POI 需要拖进 xmlbeans 等一大堆依赖，还要开脱糖，
 * 很容易在真机上崩。而 .docx 本身就是"zip + word/document.xml"，用系统自带的
 * java.util.zip 与 XmlPullParser 解析正文段落足够稳，零依赖、体积为零。
 *
 * v3 起补上两样：表格（w:tbl）与图片（w:drawing 里的 r:embed → word/media 目录）。
 * 读法：先按「文档里的先后顺序」扫一遍，段 / 表 / 图各自记下"排在第几段之后"，
 * 渲染时按这个下标原位插回去，正文顺序与原文档一致。
 * 仍然不解析：样式、页眉页脚、文本框、公式。
 */
object DocxReader {

    private const val DOCUMENT_ENTRY = "word/document.xml"
    private const val RELS_ENTRY = "word/_rels/document.xml.rels"
    private const val RELS_NS = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"

    fun read(input: InputStream): DocxContent {
        // zip 里只需要三样：正文、关系表、media 下的位图。其余条目（样式表等）直接跳过，
        // 顺序读一遍即可，不用把整个包解到内存里。
        var xml: String? = null
        var rels: String? = null
        val media = LinkedHashMap<String, ByteArray>()
        ZipInputStream(input).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                when {
                    entry.name == DOCUMENT_ENTRY -> xml = zip.readBytes().toString(Charsets.UTF_8)
                    entry.name == RELS_ENTRY -> rels = zip.readBytes().toString(Charsets.UTF_8)
                    entry.name.startsWith("word/media/") -> {
                        // 演示用：单张图超过 4MB 就不再收，避免一张大图把页面的内存吃满。
                        val bytes = zip.readBytes()
                        if (bytes.size <= 4 * 1024 * 1024) media[entry.name] = bytes
                    }
                }
                entry = zip.nextEntry
            }
        }
        val documentXml = xml
            ?: throw IllegalArgumentException("不是有效的 .docx 文件（缺少 $DOCUMENT_ENTRY）")
        return parse(documentXml, rels.orEmpty(), media)
    }

    private fun parse(xml: String, relsXml: String, media: Map<String, ByteArray>): DocxContent {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        parser.setInput(StringReader(xml))

        val paragraphs = ArrayList<String>()
        val revisions = ArrayList<TrackedRevision>()
        val tables = ArrayList<Pair<ArticleTable, Int>>()
        val images = ArrayList<Pair<ArticleImage, Int>>()
        val paragraph = StringBuilder()
        val insertBuffer = StringBuilder()
        val deleteBuffer = StringBuilder()

        var inText = false
        var inInsert = false
        var inDelete = false
        var inInstruction = false
        // 表格解析状态：tblDepth 允许一层嵌套；单元格文本按 tc 收口。
        var inTable = false
        var cellBuffer: StringBuilder? = null
        var rowCells: MutableList<String>? = null
        var tableRows: MutableList<List<String>>? = null

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "tbl" -> if (!inTable) {
                        inTable = true
                        tableRows = ArrayList()
                    }
                    "tr" -> if (inTable) rowCells = ArrayList()
                    "tc" -> if (inTable) cellBuffer = StringBuilder()
                    "p" -> if (!inTable) paragraph.setLength(0)
                    "t" -> inText = true
                    "delText" -> {
                        inText = true
                        inDelete = true
                    }
                    "instrText" -> inInstruction = true
                    "ins" -> inInsert = true
                    "del" -> inDelete = true
                    "br" -> if (!inTable) paragraph.append('\n')
                    "tab" -> if (!inTable) paragraph.append('\t')
                    // 图片：w:drawing 里的 a:blip 带 r:embed；老式 v:imagedata 带 r:id。
                    "blip" -> attr(parser, "embed")?.let { rid ->
                        mediaOf(rid, relsXml, media)?.let { images.add(it to paragraphs.size - 1) }
                    }
                    "imagedata" -> attr(parser, "id")?.let { rid ->
                        mediaOf(rid, relsXml, media)?.let { images.add(it to paragraphs.size - 1) }
                    }
                }

                XmlPullParser.TEXT -> if (inText && !inInstruction) {
                    if (inTable) {
                        // 表格里所有文字都进单元格（含修订文字，按"接受修订"口径取插入、丢删除）。
                        if (!inDelete) cellBuffer?.append(parser.text)
                    } else {
                        // Word 自带修订默认接受：正文保留插入的文字，删除的文字不进正文
                        if (!inDelete) paragraph.append(parser.text)
                        if (inInsert) insertBuffer.append(parser.text)
                        if (inDelete) deleteBuffer.append(parser.text)
                    }
                }

                XmlPullParser.END_TAG -> when (parser.name) {
                    "t" -> inText = false
                    "delText" -> {
                        inText = false
                        inDelete = false
                    }
                    "instrText" -> inInstruction = false
                    "ins" -> {
                        inInsert = false
                        if (insertBuffer.isNotBlank()) {
                            revisions.add(TrackedRevision(RevisionKind.INSERT, insertBuffer.toString().trim()))
                            insertBuffer.setLength(0)
                        }
                    }
                    "del" -> {
                        inDelete = false
                        if (deleteBuffer.isNotBlank()) {
                            revisions.add(TrackedRevision(RevisionKind.DELETE, deleteBuffer.toString().trim()))
                            deleteBuffer.setLength(0)
                        }
                    }
                    "tc" -> if (inTable) {
                        rowCells?.add(cellBuffer?.toString()?.trim().orEmpty())
                        cellBuffer = null
                    }
                    "tr" -> if (inTable) {
                        rowCells?.let { cells -> if (cells.any { it.isNotEmpty() }) tableRows?.add(cells) }
                        rowCells = null
                    }
                    "tbl" -> if (inTable) {
                        val rows = tableRows.orEmpty().filter { row -> row.any { it.isNotBlank() } }
                        if (rows.size >= 2) {
                            tables.add(
                                ArticleTable(
                                    headers = rows.first(),
                                    rows = rows.drop(1),
                                    caption = null
                                ) to paragraphs.size - 1
                            )
                        }
                        inTable = false
                        tableRows = null
                    }
                    "p" -> {
                        if (!inTable) {
                            val text = paragraph.toString().trim()
                            if (text.isNotEmpty()) paragraphs.add(text)
                            paragraph.setLength(0)
                        }
                    }
                }
            }
            event = parser.next()
        }

        // 首段当标题的判据不变：不超 40 字、不是以句号/分号收尾的句子。
        val hasTitle = paragraphs.firstOrNull()
            ?.let { paragraphs.size > 1 && it.length <= 40 && !it.endsWith("。") && !it.endsWith("；") } == true
        val title = if (hasTitle) paragraphs.first() else null
        // 标题从正文里摘掉后，表 / 图的"排在第几段之后"整体前移一位，下标跟着修一次。
        fun shift(after: Int): Int = (if (hasTitle) after - 1 else after).coerceAtLeast(-1)

        return DocxContent(
            title = title,
            paragraphs = if (title == null) paragraphs else paragraphs.drop(1),
            revisions = revisions,
            tables = tables.map { (table, after) -> table.copy(afterParagraph = shift(after)) },
            images = images.map { (image, after) -> image.copy(afterParagraph = shift(after)) }
        )
    }

    /**
     * rId → word/media 里的真实字节。找不到就返回 null（宁可少一张图，也不放一个空框）。
     * 图注用文件名（image1.png 这类）兜底，界面上只作为图注的文字说明。
     */
    private fun mediaOf(rid: String, relsXml: String, media: Map<String, ByteArray>): ArticleImage? {
        val target = rels(relsXml)[rid] ?: return null
        val name = target.substringAfterLast('/')
        val bytes = media["word/$target"] ?: media.entries.firstOrNull { it.key.endsWith(name) }?.value
        return ArticleImage(caption = name, bytes = bytes)
    }

    /** word/_rels/document.xml.rels：Id → Target（相对 word/ 目录）。 */
    private fun rels(xml: String): Map<String, String> {
        if (xml.isBlank()) return emptyMap()
        val map = HashMap<String, String>()
        runCatching {
            val parser = Xml.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
            parser.setInput(StringReader(xml))
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG && parser.name == "Relationship") {
                    val id = parser.getAttributeValue(null, "Id")
                    val target = parser.getAttributeValue(null, "Target")
                    if (id != null && target != null && !target.startsWith("http")) map[id] = target
                }
                event = parser.next()
            }
        }
        return map
    }

    private fun attr(parser: XmlPullParser, name: String): String? =
        parser.getAttributeValue(RELS_NS, name) ?: parser.getAttributeValue(null, "r:$name")
}
