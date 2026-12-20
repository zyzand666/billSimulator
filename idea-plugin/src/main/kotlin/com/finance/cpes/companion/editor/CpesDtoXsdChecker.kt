package com.finance.cpes.companion.editor

import com.google.gson.JsonArray
import com.intellij.psi.PsiArrayInitializerMemberValue
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiField
import com.intellij.psi.PsiLiteralExpression
import com.intellij.psi.PsiModifier

/**
 * JAXB DTO 与官方 XSD 字段/顺序一致性静态体检器（Batch 3）：
 * 扫描 Java DTO 的 @XmlElement / @XmlType(propOrder=...) 及字段声明顺序，
 * 与仿真器 `/api/ide/messages/{code}/sample` 返回的官方 XSD 字段清单做静态比对。
 */
object CpesDtoXsdChecker {

    data class DtoFieldInfo(
        val fieldName: String,
        val xmlTag: String,
        val orderIndex: Int,
        val offsetInFile: Int
    )

    data class CheckFinding(
        val severity: String, // "ERROR" | "WARN" | "OK"
        val xmlTag: String,
        val chineseName: String,
        val detail: String,
        val dtoFieldOffset: Int = -1
    )

    data class DtoCheckReport(
        val className: String,
        val messageCode: String,
        val dtoFieldCount: Int,
        val xsdFieldCount: Int,
        val findings: List<CheckFinding>
    )

    fun extractDtoFields(psiClass: PsiClass): List<DtoFieldInfo> {
        val propOrder = extractXmlTypePropOrder(psiClass)
        val rawFields = psiClass.allFields.filter { field ->
            !field.hasModifierProperty(PsiModifier.STATIC) &&
                !field.hasModifierProperty(PsiModifier.TRANSIENT) &&
                field.getAnnotation("javax.xml.bind.annotation.XmlTransient") == null &&
                field.getAnnotation("jakarta.xml.bind.annotation.XmlTransient") == null
        }

        val orderedFields = if (propOrder.isNotEmpty()) {
            val rankMap = propOrder.withIndex().associate { (i, name) -> name.lowercase() to i }
            rawFields.sortedWith(compareBy<PsiField> { rankMap[it.name.lowercase()] ?: Int.MAX_VALUE })
        } else {
            rawFields
        }

        return orderedFields.mapIndexed { idx, field ->
            val xmlName = extractXmlElementName(field) ?: field.name
            DtoFieldInfo(
                fieldName = field.name,
                xmlTag = xmlName,
                orderIndex = idx,
                offsetInFile = field.textOffset
            )
        }
    }

    fun compare(
        className: String,
        messageCode: String,
        dtoFields: List<DtoFieldInfo>,
        xsdFields: JsonArray
    ): DtoCheckReport {
        val dtoByLower = LinkedHashMap<String, DtoFieldInfo>()
        dtoFields.forEach { dtoByLower.putIfAbsent(it.xmlTag.lowercase(), it) }

        val findings = ArrayList<CheckFinding>()
        val matchedPairs = ArrayList<Pair<Int, DtoFieldInfo>>()
        val xsdTagOrder = LinkedHashMap<String, Int>()
        val xsdRequiredTags = LinkedHashMap<String, String>()

        for (i in 0 until xsdFields.size()) {
            val f = xsdFields[i].asJsonObject
            val tag = f.get("tag")?.asString?.trim().orEmpty()
            if (tag.isEmpty()) continue
            val cn = f.get("chineseName")?.asString?.trim().orEmpty()
            val req = f.get("required")?.asBoolean == true
            xsdTagOrder.putIfAbsent(tag.lowercase(), i)
            if (req) {
                xsdRequiredTags.putIfAbsent(tag.lowercase(), "$tag|$cn")
            }
        }

        // 1) 检查缺失的 XSD 必填字段（仅对最外层/常见业务字段，忽略通用外框 Document/MainBody）
        val containerIgnore = setOf("document", "mainbody", "ptcptsgntr", "cdessgntr")
        for ((lowerTag, pairStr) in xsdRequiredTags) {
            if (lowerTag in containerIgnore) continue
            val parts = pairStr.split("|", limit = 2)
            val tag = parts[0]
            val cn = parts.getOrElse(1) { "" }
            val matched = dtoByLower[lowerTag]
            if (matched == null) {
                findings.add(
                    CheckFinding(
                        severity = "ERROR",
                        xmlTag = tag,
                        chineseName = cn,
                        detail = "官方 XSD 标记为必填节点，但当前 DTO 中未发现对应字段或 @XmlElement(name=\"$tag\")"
                    )
                )
            } else {
                matchedPairs.add(xsdTagOrder[lowerTag]!! to matched)
            }
        }

        // 补充命中的可选字段用于顺序检查
        for (dto in dtoFields) {
            val key = dto.xmlTag.lowercase()
            val xsdIdx = xsdTagOrder[key]
            if (xsdIdx != null && key !in xsdRequiredTags) {
                matchedPairs.add(xsdIdx to dto)
            }
        }

        // 2) 检查 <xs:sequence> 相对顺序是否倒置
        val byDtoOrder = matchedPairs.sortedBy { it.second.orderIndex }
        var maxXsdIdxSeen = -1
        var maxXsdTagSeen = ""
        for ((xsdIdx, dto) in byDtoOrder) {
            if (xsdIdx < maxXsdIdxSeen) {
                findings.add(
                    CheckFinding(
                        severity = "WARN",
                        xmlTag = dto.xmlTag,
                        chineseName = dto.fieldName,
                        detail = "DTO 字段顺序位于 <$maxXsdTagSeen> 之后，但官方 XSD <xs:sequence> 要求其出现在之前（请检查 @XmlType.propOrder）",
                        dtoFieldOffset = dto.offsetInFile
                    )
                )
            } else {
                maxXsdIdxSeen = xsdIdx
                maxXsdTagSeen = dto.xmlTag
                findings.add(
                    CheckFinding(
                        severity = "OK",
                        xmlTag = dto.xmlTag,
                        chineseName = dto.fieldName,
                        detail = "字段映射与 XSD 顺序一致（DTO 字段：${dto.fieldName}）",
                        dtoFieldOffset = dto.offsetInFile
                    )
                )
            }
        }

        val sortedFindings = findings.sortedBy {
            when (it.severity) {
                "ERROR" -> 0
                "WARN" -> 1
                else -> 2
            }
        }
        return DtoCheckReport(
            className = className,
            messageCode = messageCode,
            dtoFieldCount = dtoFields.size,
            xsdFieldCount = xsdTagOrder.size,
            findings = sortedFindings
        )
    }

    private fun extractXmlElementName(field: PsiField): String? {
        val ann = field.getAnnotation("javax.xml.bind.annotation.XmlElement")
            ?: field.getAnnotation("jakarta.xml.bind.annotation.XmlElement")
            ?: field.getAnnotation("com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlProperty")
            ?: return null
        val nameAttr = ann.findAttributeValue("name") ?: ann.findAttributeValue("localName") ?: return null
        val raw = (nameAttr as? PsiLiteralExpression)?.value as? String ?: return null
        return raw.trim().takeIf { it.isNotEmpty() && it != "##default" }
    }

    private fun extractXmlTypePropOrder(psiClass: PsiClass): List<String> {
        val ann = psiClass.getAnnotation("javax.xml.bind.annotation.XmlType")
            ?: psiClass.getAnnotation("jakarta.xml.bind.annotation.XmlType")
            ?: return emptyList()
        val valAttr = ann.findAttributeValue("propOrder") ?: return emptyList()
        return when (valAttr) {
            is PsiArrayInitializerMemberValue -> valAttr.initializers.mapNotNull {
                ((it as? PsiLiteralExpression)?.value as? String)?.trim()?.takeIf { s -> s.isNotEmpty() }
            }
            is PsiLiteralExpression -> listOfNotNull((valAttr.value as? String)?.trim()?.takeIf { it.isNotEmpty() })
            else -> emptyList()
        }
    }
}
