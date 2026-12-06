package cn.rainafter.app.gazekeep.ui.text

import cn.rainafter.app.gazekeep.core.diagnostic.DiagnosticCatalog
import cn.rainafter.app.gazekeep.core.diagnostic.DiagnosticReason
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 中英字符串资源必须键集合一致、格式占位符一致；缺键或占位符错位会在切换语言后崩溃或错显。 */
class StringResourcesTest {
  // Gradle 主机测试的工作目录是模块目录。
  private val root = File("src/commonMain/composeResources")

  private fun strings(path: String): Map<String, String> {
    val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(root, path))
    val nodes = document.getElementsByTagName("string")
    val entries = (0 until nodes.length).map { nodes.item(it) as Element }.map {
      it.getAttribute("name") to
        it.textContent
    }
    val map = entries.toMap()
    assertEquals(entries.size, map.size, "$path 存在重复字符串键")
    return map
  }

  private fun placeholders(text: String?) = Regex("""%\d+\$[ds]""").findAll(text.orEmpty()).map {
    it.value
  }.sorted().toList()

  @Test
  fun englishResourcesCoverDefaultKeysWithMatchingPlaceholders() {
    val zh = strings("values/strings.xml")
    val en = strings("values-en/strings.xml")
    assertEquals(zh.keys.sorted(), en.keys.sorted())
    for ((key, value) in zh) assertEquals(placeholders(value), placeholders(en[key]), key)
  }

  @Test
  fun diagnosticReasonsMapToNonBlankChineseAndEnglishResources() {
    assertEquals(36, DiagnosticReason.entries.size)
    assertEquals(36, DiagnosticCatalog.all.size)
    val zh = strings("values/strings.xml")
    val en = strings("values-en/strings.xml")
    for (reason in DiagnosticReason.entries) {
      val res = diagnosticText(reason)
      for (key in listOf(res.title.key, res.summary.key, res.suggestion.key)) {
        assertTrue(!zh[key].isNullOrBlank(), "中文诊断文案缺失或为空: $reason -> $key")
        assertTrue(!en[key].isNullOrBlank(), "英文诊断文案缺失或为空: $reason -> $key")
      }
    }
  }
}
