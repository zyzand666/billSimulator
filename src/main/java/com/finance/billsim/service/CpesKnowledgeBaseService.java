package com.finance.billsim.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * CPES 官方规范全文知识库与附录 2 基础数据清单索引服务（零外部依赖，纯 Java 8 内存索引）。
 *
 * <p><b>职责契约：</b>启动时自动加载打包在类路径 {@code cpes-kb} 目录
 * （本地开发缺失时自动回退文件系统 {@code 项目业务与接口约束_md/}）的全部官方 CPES V1.4 接口分册、
 * 附录、业务指南与 Schema Markdown 文档，按标题切片建立可检索章节索引，并完整解析
 * {@code 附录2：基础数据清单.md} 中的全部 {@code CDS00001..CDS00026} 官方码值表。
 * <p>同时驱动 MCP 工具（{@code cpes_kb_search} / {@code cpes_kb_read_section} /
 * {@code cpes_kb_lookup_appendix_code}）与 MCP 原生 {@code resources/list}、{@code resources/read}。
 */
@Service
public class CpesKnowledgeBaseService {
    private static final Logger LOGGER = LoggerFactory.getLogger(CpesKnowledgeBaseService.class);

    public static final String CAT_V14_SPEC = "V1.4_SPEC";
    public static final String CAT_APPENDIX = "APPENDIX";
    public static final String CAT_BATCH_FILES = "BATCH_FILES";
    public static final String CAT_BUSINESS_GUIDE = "BUSINESS_GUIDE";
    public static final String CAT_SCHEMA_DOC = "SCHEMA_DOC";

    private static final Pattern HEADING_PATTERN = Pattern.compile("^(#{1,6})\\s+(.+?)\\s*$");
    private static final Pattern APPENDIX_NO_PATTERN = Pattern.compile("附录([0-9]+(?:-[0-9]+)?)");
    private static final Pattern ALNUM_TOKEN_PATTERN = Pattern.compile("[a-z0-9]+(?:[._-][a-z0-9]+)*");
    private static final Pattern CJK_SPAN_PATTERN = Pattern.compile("[\\u4e00-\\u9fff]+");
    private static final Pattern FULL_MSG_CODE_PATTERN = Pattern.compile("^([a-z]{3})\\.(\\d{3})\\.(\\d{3})$");
    private static final Pattern DOTLESS_MSG_CODE_PATTERN = Pattern.compile("^([a-z]{3})(\\d{3})(?:(\\d{3}))?$");
    private static final Pattern CODE_LIKE_PATTERN = Pattern.compile("^(?:[a-z]{2,4}[._-]?\\d{2,6}|cds\\d{5}|cd\\d{6}|re\\d{4}|et\\d{2}|ar\\d{2}|nt\\d{2}|bt\\d{2}|rbt\\d{2}|st\\d{2}|ts\\d{2}|tt\\d{2}|ac\\d{2}|me\\d{2}|su\\d{2}|em\\d{2}|ot\\d{2}|ss\\d{2}|fa\\d{2}|cc\\d{2}|tdd\\d{2}|crd\\d{2}|cqt\\d{2}|tm\\d{3}|[a-z]{3,16})$");
    private static final String SEMANTICS_RESOURCE = "cpes-kb-semantics.json";
    private static final double BM25_K1 = 1.2d;
    private static final double BM25_B = 0.75d;
    private static final int DEFAULT_MAX_CHARS = 12000;
    private static final int HARD_MAX_CHARS = 30000;

    private final Map<String, KbDocument> docsById = new LinkedHashMap<String, KbDocument>();
    private final List<AppendixCodeEntry> appendixCodes = new ArrayList<AppendixCodeEntry>();
    private final Map<String, List<AppendixCodeEntry>> appendixCodesByCategory =
        new LinkedHashMap<String, List<AppendixCodeEntry>>();

    // 离线语义词表与纯 Java 8 内存 BM25 倒排索引
    private final Set<String> stopWords = new HashSet<String>();
    private final Set<String> domainTermSet = new HashSet<String>();
    private final Map<Character, List<String>> domainTermsByFirstChar = new HashMap<Character, List<String>>();
    private final Map<String, Set<String>> synonymIndex = new HashMap<String, Set<String>>();
    private final List<IntentRoute> intentRoutes = new ArrayList<IntentRoute>();
    private final List<IndexedSection> indexedSections = new ArrayList<IndexedSection>();
    private final Map<String, List<Posting>> invertedIndex = new HashMap<String, List<Posting>>();
    private double avgSectionTokenLength = 1.0d;

    /**
     * 构造知识库服务并初始化全文文档、附录 2 码表、离线语义词典与 BM25 倒排索引。
     */
    public CpesKnowledgeBaseService() {
        loadSemanticsLexicon();
        loadAllDocuments();
        parseAppendix2Codes();
        buildInvertedIndex();
        LOGGER.info(
            "CPES Knowledge Base indexed {} documents ({} core, {} schema), {} sections, {} inverted terms, {} domain terms, {} intents, and {} Appendix-2 code rows across {} CDS categories",
            docsById.size(),
            countCoreDocs(),
            docsById.size() - countCoreDocs(),
            indexedSections.size(),
            invertedIndex.size(),
            domainTermSet.size(),
            intentRoutes.size(),
            appendixCodes.size(),
            appendixCodesByCategory.size()
        );
    }

    /**
     * 跨全部官方 CPES V1.4 分册、附录、业务指南与 Schema Markdown 执行 BM25 + 离线语义混合检索。
     *
     * <p>同时支持自然语言中文大白话（如 "票到期拒付后怎么追索"、"质押式回购首期金额怎么算"）与
     * 精确报文号/无点简写/XML 标签/码值（如 "NES006 拆包"、"SetAmt"、"AR03"）。
     *
     * @param query 检索词或自然语言问题。
     * @param category 可选分类过滤：ALL / CORE(不含269份单报文Schema) / V1.4_SPEC / APPENDIX / BATCH_FILES / BUSINESS_GUIDE / SCHEMA_DOC。
     * @param docId 可选限定单篇文档 ID（支持前缀或精确匹配）。
     * @param limit 返回命中章节上限（1..30，默认 10）。
     * @return 带出处、章节路径、行号、语义扩展意图与上下文片段的结构化检索结果。
     */
    public Map<String, Object> search(String query, String category, String docId, int limit) {
        String cleanQuery = query == null ? "" : query.trim();
        if (cleanQuery.isEmpty()) {
            throw new AiAccessException(HttpStatus.BAD_REQUEST, "KB_QUERY_REQUIRED", "请提供检索关键字 query");
        }
        String cat = category == null ? "" : category.trim().toUpperCase(Locale.ROOT);
        if (cat.isEmpty()) {
            cat = "CORE";
        }
        String docFilter = docId == null ? "" : docId.trim().toLowerCase(Locale.ROOT);
        int safeLimit = Math.max(1, Math.min(limit <= 0 ? 10 : limit, 30));

        QueryAnalysis analysis = analyzeQuery(cleanQuery);
        String fullLower = cleanQuery.toLowerCase(Locale.ROOT);
        int totalSections = Math.max(1, indexedSections.size());

        // 1. 倒排索引快速收集候选章节并累加 BM25 + 标题/文档标题权重
        Map<Integer, CandidateScore> candidates = new HashMap<Integer, CandidateScore>();
        for (Map.Entry<String, QueryTerm> entry : analysis.weightedTerms.entrySet()) {
            String term = entry.getKey();
            QueryTerm qt = entry.getValue();
            List<Posting> postings = invertedIndex.get(term);
            if (postings == null || postings.isEmpty()) {
                continue;
            }
            int df = postings.size();
            double idf = Math.log(1.0d + (totalSections - df + 0.5d) / (df + 0.5d));
            for (Posting p : postings) {
                IndexedSection isec = indexedSections.get(p.sectionGlobalId);
                if (!matchesCategory(isec.doc, cat)) {
                    continue;
                }
                if (!docFilter.isEmpty()
                    && !isec.doc.docId.toLowerCase(Locale.ROOT).contains(docFilter)
                    && !isec.doc.title.toLowerCase(Locale.ROOT).contains(docFilter)) {
                    continue;
                }
                CandidateScore cs = candidates.get(p.sectionGlobalId);
                if (cs == null) {
                    cs = new CandidateScore(isec);
                    candidates.put(p.sectionGlobalId, cs);
                }
                double termScore = 0.0d;
                if (p.bodyTf > 0) {
                    double norm = p.bodyTf * (BM25_K1 + 1.0d)
                        / (p.bodyTf + BM25_K1 * (1.0d - BM25_B + BM25_B * isec.bodyTokenLength / avgSectionTokenLength));
                    termScore += norm * idf * qt.weight;
                }
                if (p.inHeading) {
                    termScore += idf * qt.weight * 2.8d;
                }
                if (p.inTitle) {
                    termScore += idf * qt.weight * 1.1d;
                }
                cs.score += termScore;
                if (qt.original) {
                    cs.matchedOriginalTerms.add(term);
                } else {
                    cs.matchedExpandedTerms.add(term);
                }
            }
        }

        // 2. 兜底子串精确扫（防止特殊符号、短英文片段或完整短语未被切词命中）
        if (candidates.size() < safeLimit && fullLower.length() >= 2) {
            for (IndexedSection isec : indexedSections) {
                if (!matchesCategory(isec.doc, cat)) {
                    continue;
                }
                if (!docFilter.isEmpty()
                    && !isec.doc.docId.toLowerCase(Locale.ROOT).contains(docFilter)
                    && !isec.doc.title.toLowerCase(Locale.ROOT).contains(docFilter)) {
                    continue;
                }
                if (isec.headingLower.contains(fullLower) || isec.section.contentLower.contains(fullLower)) {
                    CandidateScore cs = candidates.get(isec.globalId);
                    if (cs == null) {
                        cs = new CandidateScore(isec);
                        candidates.put(isec.globalId, cs);
                    }
                    cs.score += isec.headingLower.contains(fullLower) ? 14.0d : 6.0d;
                }
            }
        }

        // 3. 精排加权：整句精确命中 + 原词覆盖率 + 意图权威文档加权 + 规范体裁微调
        int originalCount = analysis.originalTerms.size();
        List<SearchHit> hits = new ArrayList<SearchHit>(candidates.size());
        for (CandidateScore cs : candidates.values()) {
            IndexedSection isec = cs.indexedSection;
            double finalScore = cs.score;
            if (fullLower.length() >= 2) {
                if (isec.headingLower.contains(fullLower)) {
                    finalScore += 14.0d;
                } else if (isec.section.contentLower.contains(fullLower)) {
                    finalScore += 6.0d;
                }
            }
            if (originalCount > 1 && !cs.matchedOriginalTerms.isEmpty()) {
                double ratio = (double) cs.matchedOriginalTerms.size() / (double) originalCount;
                finalScore += ratio * 8.0d;
                if (cs.matchedOriginalTerms.size() == originalCount) {
                    finalScore += 5.0d;
                }
            }
            if (analysis.boostedDocIds.contains(isec.doc.docId) && finalScore > 0.0d) {
                finalScore += 3.5d;
            }
            if (CAT_V14_SPEC.equals(isec.doc.category) || CAT_APPENDIX.equals(isec.doc.category)) {
                finalScore += 1.2d;
            }
            if (finalScore > 0.0d) {
                double rounded = Math.round(finalScore * 10.0d) / 10.0d;
                String snippet = buildSmartSnippet(
                    isec.section.content,
                    fullLower,
                    cs.matchedOriginalTerms,
                    cs.matchedExpandedTerms
                );
                hits.add(new SearchHit(isec.doc, isec.section, rounded, snippet));
            }
        }

        Collections.sort(hits, new Comparator<SearchHit>() {
            @Override
            public int compare(SearchHit a, SearchHit b) {
                int cmp = Double.compare(b.score, a.score);
                if (cmp != 0) {
                    return cmp;
                }
                return Integer.compare(a.section.startLine, b.section.startLine);
            }
        });

        List<Map<String, Object>> items = new ArrayList<Map<String, Object>>();
        int count = Math.min(safeLimit, hits.size());
        for (int i = 0; i < count; i++) {
            SearchHit hit = hits.get(i);
            Map<String, Object> row = new LinkedHashMap<String, Object>();
            row.put("docId", hit.doc.docId);
            row.put("resourceUri", "cpes://kb/" + hit.doc.docId);
            row.put("title", hit.doc.title);
            row.put("category", hit.doc.category);
            row.put("sectionIndex", hit.section.index);
            row.put("headingPath", hit.section.headingPath);
            row.put("startLine", hit.section.startLine);
            row.put("endLine", hit.section.endLine);
            row.put("score", hit.score);
            row.put("snippet", hit.snippet);
            items.add(row);
        }

        List<Map<String, Object>> intentSummaries = new ArrayList<Map<String, Object>>();
        for (IntentRoute route : analysis.matchedIntents) {
            Map<String, Object> im = new LinkedHashMap<String, Object>();
            im.put("id", route.id);
            im.put("label", route.label);
            im.put("recommendedDocs", route.docBoosts);
            intentSummaries.add(im);
        }

        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("query", cleanQuery);
        out.put("searchMode", "BM25_SEMANTIC");
        out.put("category", cat);
        out.put("extractedTerms", analysis.extractedDisplayTerms);
        if (!analysis.expandedDisplayTerms.isEmpty()) {
            out.put("expandedTerms", analysis.expandedDisplayTerms);
        }
        if (!intentSummaries.isEmpty()) {
            out.put("matchedIntents", intentSummaries);
        }
        out.put("totalMatches", hits.size());
        out.put("returned", items.size());
        out.put("indexedDocCount", docsById.size());
        out.put("hits", items);
        out.put("tip", "使用 cpes_kb_read_section(mode=READ, docId=..., sectionIndex=...) 可读取完整章节原文。");
        return out;
    }

    /**
     * 列出知识库文档目录、读取指定文档的标题大纲，或按章节号/标题关键字/行范围精准读取原文。
     *
     * @param mode 模式：LIST_DOCS / OUTLINE / READ。
     * @param category LIST_DOCS 时的分类过滤（默认 CORE）。
     * @param docId 文档 ID（如 spec/trade、appendix/6-state-transition、guide/shcpe-business-guide）或文件名关键字。
     * @param sectionIndex READ 模式可选章节序号（来自 OUTLINE 或 search）。
     * @param headingKeyword READ 模式可选章节标题关键字。
     * @param startLine READ 模式可选起始行号（1 起始）。
     * @param endLine READ 模式可选截止行号（1 起始）。
     * @param maxChars 最大返回字符数（500..30000，默认 12000）。
     * @return 文档清单、大纲或原文内容映射。
     */
    public Map<String, Object> readSection(
        String mode,
        String category,
        String docId,
        Integer sectionIndex,
        String headingKeyword,
        Integer startLine,
        Integer endLine,
        Integer maxChars
    ) {
        String safeMode = (mode == null || mode.trim().isEmpty())
            ? (docId == null || docId.trim().isEmpty() ? "LIST_DOCS" : "OUTLINE")
            : mode.trim().toUpperCase(Locale.ROOT);
        int limitChars = maxChars == null ? DEFAULT_MAX_CHARS : Math.max(500, Math.min(maxChars, HARD_MAX_CHARS));

        if ("LIST_DOCS".equals(safeMode)) {
            String cat = (category == null || category.trim().isEmpty()) ? "CORE" : category.trim().toUpperCase(Locale.ROOT);
            List<Map<String, Object>> docs = new ArrayList<Map<String, Object>>();
            for (KbDocument doc : docsById.values()) {
                if (!matchesCategory(doc, cat)) {
                    continue;
                }
                docs.add(doc.toSummaryMap());
            }
            Map<String, Object> out = new LinkedHashMap<String, Object>();
            out.put("mode", "LIST_DOCS");
            out.put("category", cat);
            out.put("total", docs.size());
            out.put("totalIndexedDocs", docsById.size());
            out.put("documents", docs);
            return out;
        }

        KbDocument doc = resolveDocument(docId);
        if (doc == null) {
            throw new AiAccessException(
                HttpStatus.NOT_FOUND,
                "KB_DOC_NOT_FOUND",
                "未找到知识库文档：" + docId + "（可先用 mode=LIST_DOCS 查看全部 docId）"
            );
        }

        if ("OUTLINE".equals(safeMode)) {
            List<Map<String, Object>> outline = new ArrayList<Map<String, Object>>();
            for (KbSection sec : doc.sections) {
                Map<String, Object> row = new LinkedHashMap<String, Object>();
                row.put("sectionIndex", sec.index);
                row.put("level", sec.level);
                row.put("heading", sec.heading);
                row.put("headingPath", sec.headingPath);
                row.put("startLine", sec.startLine);
                row.put("endLine", sec.endLine);
                row.put("charLength", sec.content.length());
                outline.add(row);
            }
            Map<String, Object> out = new LinkedHashMap<String, Object>();
            out.put("mode", "OUTLINE");
            out.put("docId", doc.docId);
            out.put("resourceUri", "cpes://kb/" + doc.docId);
            out.put("title", doc.title);
            out.put("category", doc.category);
            out.put("lineCount", doc.lines.size());
            out.put("charLength", doc.fullText.length());
            out.put("sectionCount", outline.size());
            out.put("outline", outline);
            return out;
        }

        if ("READ".equals(safeMode)) {
            String content;
            int actualStart;
            int actualEnd;
            String resolvedHeading = doc.title;

            if (startLine != null || endLine != null) {
                int s = startLine == null ? 1 : Math.max(1, startLine);
                int e = endLine == null ? Math.min(doc.lines.size(), s + 250) : Math.min(doc.lines.size(), endLine);
                if (e < s) {
                    e = s;
                }
                actualStart = s;
                actualEnd = e;
                StringBuilder sb = new StringBuilder();
                for (int i = s - 1; i < e && i < doc.lines.size(); i++) {
                    sb.append(doc.lines.get(i)).append('\n');
                }
                content = sb.toString();
            } else if (sectionIndex != null) {
                if (sectionIndex < 0 || sectionIndex >= doc.sections.size()) {
                    throw new AiAccessException(
                        HttpStatus.BAD_REQUEST,
                        "KB_SECTION_OUT_OF_RANGE",
                        "sectionIndex 越界：" + sectionIndex + "（有效范围 0.." + (doc.sections.size() - 1) + "）"
                    );
                }
                KbSection sec = doc.sections.get(sectionIndex);
                content = sec.content;
                actualStart = sec.startLine;
                actualEnd = sec.endLine;
                resolvedHeading = sec.headingPath;
            } else if (headingKeyword != null && !headingKeyword.trim().isEmpty()) {
                String hk = headingKeyword.trim().toLowerCase(Locale.ROOT);
                KbSection matched = null;
                for (KbSection sec : doc.sections) {
                    if (sec.headingPath.toLowerCase(Locale.ROOT).contains(hk)) {
                        matched = sec;
                        break;
                    }
                }
                if (matched == null) {
                    throw new AiAccessException(
                        HttpStatus.NOT_FOUND,
                        "KB_SECTION_NOT_FOUND",
                        "文档 " + doc.docId + " 中未找到标题包含 '" + headingKeyword + "' 的章节"
                    );
                }
                content = matched.content;
                actualStart = matched.startLine;
                actualEnd = matched.endLine;
                resolvedHeading = matched.headingPath;
            } else {
                content = doc.fullText;
                actualStart = 1;
                actualEnd = doc.lines.size();
            }

            boolean truncated = content.length() > limitChars;
            String body = truncated ? content.substring(0, limitChars) + "\n\n...（内容已按 maxChars=" + limitChars + " 截断，请传 startLine/endLine 或具体 sectionIndex 继续阅读）" : content;

            Map<String, Object> out = new LinkedHashMap<String, Object>();
            out.put("mode", "READ");
            out.put("docId", doc.docId);
            out.put("resourceUri", "cpes://kb/" + doc.docId);
            out.put("title", doc.title);
            out.put("category", doc.category);
            out.put("headingPath", resolvedHeading);
            out.put("startLine", actualStart);
            out.put("endLine", actualEnd);
            out.put("totalLines", doc.lines.size());
            out.put("truncated", truncated);
            out.put("content", body);
            return out;
        }

        throw new AiAccessException(HttpStatus.BAD_REQUEST, "INVALID_KB_MODE", "mode 仅支持 LIST_DOCS / OUTLINE / READ");
    }

    /**
     * 查询《附录2：基础数据清单》全量官方 CDS 码表（570+ 条，覆盖下发与不下发两张工作表）。
     *
     * @param categoryCode 可选类别代码（如 CDS00001 / CDS00017 / CDS00019 / CDS00021）。
     * @param code 可选码值/数据代码（如 RE1021 / ET05 / AR05 / 1100 / CD000005）。
     * @param keyword 可选模糊关键字（匹配类别名、名称、码值、参数值或备注）。
     * @param listCategories 是否列出全部 CDS 类别汇总。
     * @param limit 最多返回明细行数（1..200，默认 60）。
     * @return 结构化官方码表查询结果。
     */
    public Map<String, Object> lookupAppendixCode(
        String categoryCode,
        String code,
        String keyword,
        boolean listCategories,
        int limit
    ) {
        String catCode = categoryCode == null ? "" : categoryCode.trim().toUpperCase(Locale.ROOT);
        String codeFilter = code == null ? "" : code.trim().toUpperCase(Locale.ROOT);
        String kw = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
        int safeLimit = Math.max(1, Math.min(limit <= 0 ? 60 : limit, 200));

        if (listCategories || (catCode.isEmpty() && codeFilter.isEmpty() && kw.isEmpty())) {
            List<Map<String, Object>> cats = new ArrayList<Map<String, Object>>();
            for (Map.Entry<String, List<AppendixCodeEntry>> entry : appendixCodesByCategory.entrySet()) {
                List<AppendixCodeEntry> rows = entry.getValue();
                if (rows.isEmpty()) {
                    continue;
                }
                AppendixCodeEntry first = rows.get(0);
                Map<String, Object> c = new LinkedHashMap<String, Object>();
                c.put("categoryCode", entry.getKey());
                c.put("categoryName", first.categoryName);
                c.put("sheet", first.sheet);
                c.put("itemCount", rows.size());
                c.put("sampleCode", first.code);
                c.put("sampleValue", first.value);
                c.put("resourceUri", "cpes://appendix2/" + entry.getKey());
                cats.add(c);
            }
            Map<String, Object> out = new LinkedHashMap<String, Object>();
            out.put("source", "附录2：基础数据清单.md");
            out.put("totalCategories", cats.size());
            out.put("totalCodeRows", appendixCodes.size());
            out.put("categories", cats);
            return out;
        }

        List<Map<String, Object>> matched = new ArrayList<Map<String, Object>>();
        int totalMatched = 0;
        List<AppendixCodeEntry> pool = (!catCode.isEmpty() && appendixCodesByCategory.containsKey(catCode))
            ? appendixCodesByCategory.get(catCode)
            : appendixCodes;

        for (AppendixCodeEntry item : pool) {
            if (!catCode.isEmpty() && !item.categoryCode.equalsIgnoreCase(catCode)) {
                continue;
            }
            if (!codeFilter.isEmpty()
                && !item.code.equalsIgnoreCase(codeFilter)
                && !item.code.toUpperCase(Locale.ROOT).contains(codeFilter)
                && !item.value.toUpperCase(Locale.ROOT).contains(codeFilter)) {
                continue;
            }
            if (!kw.isEmpty() && !item.searchableText.contains(kw)) {
                continue;
            }
            totalMatched++;
            if (matched.size() < safeLimit) {
                matched.add(item.toMap());
            }
        }

        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("source", "附录2：基础数据清单.md");
        out.put("categoryCode", catCode);
        out.put("code", codeFilter);
        out.put("keyword", kw);
        out.put("totalMatched", totalMatched);
        out.put("returned", matched.size());
        out.put("items", matched);
        return out;
    }

    /**
     * 返回供 MCP {@code resources/list} 展示的精选静态知识库资源目录。
     *
     * @return MCP Resource 描述对象列表。
     */
    public List<Map<String, Object>> listMcpResources() {
        List<Map<String, Object>> resources = new ArrayList<Map<String, Object>>();
        for (KbDocument doc : docsById.values()) {
            if (CAT_SCHEMA_DOC.equals(doc.category)) {
                continue;
            }
            Map<String, Object> res = new LinkedHashMap<String, Object>();
            res.put("uri", "cpes://kb/" + doc.docId);
            res.put("name", doc.title);
            res.put("description", "[" + doc.category + "] " + doc.title + "（" + doc.lines.size() + " 行 / " + doc.sections.size() + " 节）");
            res.put("mimeType", "text/markdown");
            resources.add(res);
        }
        return resources;
    }

    /**
     * 按 {@code docId} 读取整篇知识库文档原文（供 MCP {@code resources/read} 使用）。
     *
     * @param docId 文档 ID。
     * @return 文档原文；不存在时返回 {@code null}。
     */
    public String readFullDocumentById(String docId) {
        KbDocument doc = resolveDocument(docId);
        return doc == null ? null : doc.fullText;
    }

    /**
     * 返回当前已索引的知识库统计概览（供概览与测试验证）。
     *
     * @return 文档与码表统计映射。
     */
    public Map<String, Object> stats() {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("totalDocuments", docsById.size());
        out.put("coreDocuments", countCoreDocs());
        out.put("schemaDocuments", docsById.size() - countCoreDocs());
        out.put("appendix2Categories", appendixCodesByCategory.size());
        out.put("appendix2Rows", appendixCodes.size());
        return out;
    }

    // ==================== 加载与解析实现 ====================

    private void loadAllDocuments() {
        int loadedFromClasspath = loadFromClasspath();
        if (loadedFromClasspath == 0) {
            loadFromFilesystemFallback();
        }
    }

    private int loadFromClasspath() {
        int loaded = 0;
        try {
            PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
            Resource[] resources = resolver.getResources("classpath*:cpes-kb/**/*.md");
            List<Resource> sorted = Arrays.asList(resources);
            Collections.sort(sorted, new Comparator<Resource>() {
                @Override
                public int compare(Resource a, Resource b) {
                    return safeResourceDesc(a).compareTo(safeResourceDesc(b));
                }
            });
            for (Resource resource : sorted) {
                if (!resource.exists() || !resource.isReadable()) {
                    continue;
                }
                String relPath = extractClasspathRelativePath(resource);
                if (relPath == null || relPath.isEmpty()) {
                    continue;
                }
                String text = readStreamUtf8(resource.getInputStream());
                indexDocument(relPath, text);
                loaded++;
            }
        } catch (Exception ex) {
            LOGGER.warn("Failed to scan classpath cpes-kb markdown resources: {}", ex.getMessage());
        }
        return loaded;
    }

    private void loadFromFilesystemFallback() {
        File root = new File("项目业务与接口约束_md");
        if (!root.exists() || !root.isDirectory()) {
            return;
        }
        List<File> files = new ArrayList<File>();
        collectMarkdownFiles(root, files);
        Collections.sort(files, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return a.getPath().compareTo(b.getPath());
            }
        });
        String rootAbs = root.getAbsolutePath();
        for (File file : files) {
            try (InputStream in = new FileInputStream(file)) {
                String rel = file.getAbsolutePath().substring(rootAbs.length())
                    .replace('\\', '/');
                if (rel.startsWith("/")) {
                    rel = rel.substring(1);
                }
                indexDocument(rel, readStreamUtf8(in));
            } catch (Exception ex) {
                LOGGER.warn("Failed to read KB file {}: {}", file.getPath(), ex.getMessage());
            }
        }
    }

    private void collectMarkdownFiles(File dir, List<File> out) {
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        for (File f : children) {
            if (f.isDirectory()) {
                if ("_assets".equals(f.getName())) {
                    continue;
                }
                collectMarkdownFiles(f, out);
            } else if (f.getName().toLowerCase(Locale.ROOT).endsWith(".md")) {
                out.add(f);
            }
        }
    }

    private void indexDocument(String relPath, String text) {
        String normalizedPath = relPath.replace('\\', '/');
        String docId = deriveDocId(normalizedPath);
        String category = deriveCategory(normalizedPath);
        String title = deriveTitle(normalizedPath, text);
        List<String> lines = splitLines(text);
        List<KbSection> sections = parseSections(title, lines);
        docsById.put(docId, new KbDocument(docId, normalizedPath, title, category, text, lines, sections));
    }

    private void parseAppendix2Codes() {
        KbDocument app2 = docsById.get("appendix/2-base-data");
        if (app2 == null) {
            for (KbDocument doc : docsById.values()) {
                if (doc.relativePath.contains("附录2：基础数据清单")) {
                    app2 = doc;
                    break;
                }
            }
        }
        if (app2 == null) {
            return;
        }
        String currentSheet = "公共类基础数据";
        for (String rawLine : app2.lines) {
            String line = rawLine.trim();
            if (line.startsWith("## 工作表：")) {
                currentSheet = line.substring("## 工作表：".length()).trim();
                continue;
            }
            if (!line.startsWith("| 第 ")) {
                continue;
            }
            List<String> cols = splitMarkdownTableRow(line);
            if (cols.size() < 7) {
                continue;
            }
            String rowLabel = cols.get(0);
            if (rowLabel.contains("第 1 行")) {
                continue;
            }
            String categoryName = cols.get(1);
            String categoryCode = cols.get(2).toUpperCase(Locale.ROOT);
            if (!categoryCode.startsWith("CDS")) {
                continue;
            }
            String itemName = cols.get(3);
            String code = cols.get(4);
            String value = cols.get(5).replace("<br>", " / ");
            String fieldType = cols.get(6);
            String remark = cols.size() > 7 ? cols.get(7).replace("<br>", " / ") : "";
            String supplyChain = cols.size() > 8 ? cols.get(8) : "";

            AppendixCodeEntry entry = new AppendixCodeEntry(
                currentSheet, rowLabel, categoryName, categoryCode, itemName, code, value, fieldType, remark, supplyChain
            );
            appendixCodes.add(entry);
            List<AppendixCodeEntry> bucket = appendixCodesByCategory.get(categoryCode);
            if (bucket == null) {
                bucket = new ArrayList<AppendixCodeEntry>();
                appendixCodesByCategory.put(categoryCode, bucket);
            }
            bucket.add(entry);
        }
    }

    private List<String> splitMarkdownTableRow(String line) {
        String inner = line;
        if (inner.startsWith("|")) {
            inner = inner.substring(1);
        }
        if (inner.endsWith("|")) {
            inner = inner.substring(0, inner.length() - 1);
        }
        List<String> cells = new ArrayList<String>();
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < inner.length(); i++) {
            char c = inner.charAt(i);
            if (c == '\\' && i + 1 < inner.length() && inner.charAt(i + 1) == '|') {
                cur.append('|');
                i++;
            } else if (c == '|') {
                cells.add(cur.toString().trim());
                cur.setLength(0);
            } else {
                cur.append(c);
            }
        }
        cells.add(cur.toString().trim());
        return cells;
    }

    private List<KbSection> parseSections(String docTitle, List<String> lines) {
        List<KbSection> sections = new ArrayList<KbSection>();
        String[] headingStack = new String[7];
        headingStack[0] = docTitle;

        int curLevel = 1;
        String curHeading = docTitle;
        String curPath = docTitle;
        int curStart = 1;
        StringBuilder curBuf = new StringBuilder();

        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            int lineNo = i + 1;
            Matcher m = HEADING_PATTERN.matcher(line);
            if (m.matches()) {
                int level = m.group(1).length();
                String headingText = m.group(2).trim();
                if (curBuf.length() > 0 && i > 0) {
                    sections.add(new KbSection(sections.size(), curLevel, curHeading, curPath, curStart, lineNo - 1, curBuf.toString()));
                    curBuf.setLength(0);
                }
                headingStack[level] = headingText;
                for (int j = level + 1; j < headingStack.length; j++) {
                    headingStack[j] = null;
                }
                curLevel = level;
                curHeading = headingText;
                curPath = buildHeadingPath(headingStack, level);
                curStart = lineNo;
                curBuf.append(line).append('\n');
            } else {
                curBuf.append(line).append('\n');
            }
        }
        if (curBuf.length() > 0) {
            sections.add(new KbSection(sections.size(), curLevel, curHeading, curPath, curStart, Math.max(curStart, lines.size()), curBuf.toString()));
        }
        return sections;
    }

    private String buildHeadingPath(String[] stack, int maxLevel) {
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i <= maxLevel; i++) {
            if (stack[i] != null && !stack[i].isEmpty()) {
                if (sb.length() > 0) {
                    sb.append(" > ");
                }
                sb.append(stack[i]);
            }
        }
        return sb.length() == 0 ? (stack[0] == null ? "" : stack[0]) : sb.toString();
    }

    private KbDocument resolveDocument(String docId) {
        if (docId == null || docId.trim().isEmpty()) {
            return null;
        }
        String key = docId.trim();
        if (key.startsWith("cpes://kb/")) {
            key = key.substring("cpes://kb/".length());
        }
        KbDocument exact = docsById.get(key);
        if (exact != null) {
            return exact;
        }
        String lower = key.toLowerCase(Locale.ROOT);
        for (KbDocument doc : docsById.values()) {
            if (doc.docId.equalsIgnoreCase(key) || doc.relativePath.equalsIgnoreCase(key)) {
                return doc;
            }
        }
        for (KbDocument doc : docsById.values()) {
            if (doc.docId.toLowerCase(Locale.ROOT).contains(lower)
                || doc.title.toLowerCase(Locale.ROOT).contains(lower)
                || doc.relativePath.toLowerCase(Locale.ROOT).contains(lower)) {
                return doc;
            }
        }
        return null;
    }

    private boolean matchesCategory(KbDocument doc, String cat) {
        if ("ALL".equals(cat) || "*".equals(cat)) {
            return true;
        }
        if ("CORE".equals(cat)) {
            return !CAT_SCHEMA_DOC.equals(doc.category);
        }
        return doc.category.equalsIgnoreCase(cat);
    }

    private void loadSemanticsLexicon() {
        try {
            ClassPathResource resource = new ClassPathResource(SEMANTICS_RESOURCE);
            if (!resource.exists()) {
                LOGGER.warn("CPES semantics lexicon {} not found on classpath; using pure lexical BM25", SEMANTICS_RESOURCE);
                return;
            }
            ObjectMapper mapper = new ObjectMapper();
            JsonNode root;
            try (InputStream in = resource.getInputStream()) {
                root = mapper.readTree(in);
            }
            if (root == null) {
                return;
            }
            JsonNode stopNode = root.get("stopWords");
            if (stopNode != null && stopNode.isArray()) {
                for (JsonNode n : stopNode) {
                    String w = n.asText("").trim().toLowerCase(Locale.ROOT);
                    if (!w.isEmpty()) {
                        stopWords.add(w);
                    }
                }
            }
            JsonNode domainNode = root.get("domainTerms");
            if (domainNode != null && domainNode.isArray()) {
                for (JsonNode n : domainNode) {
                    String term = n.asText("").trim().toLowerCase(Locale.ROOT);
                    if (term.length() >= 2) {
                        registerDomainTerm(term);
                    }
                }
            }
            JsonNode synNode = root.get("synonymGroups");
            if (synNode != null && synNode.isArray()) {
                for (JsonNode group : synNode) {
                    JsonNode termsNode = group.get("terms");
                    if (termsNode == null || !termsNode.isArray()) {
                        continue;
                    }
                    List<String> normalized = new ArrayList<String>();
                    for (JsonNode tn : termsNode) {
                        String raw = tn.asText("").trim().toLowerCase(Locale.ROOT);
                        if (!raw.isEmpty()) {
                            normalized.add(raw);
                            if (containsCjk(raw) && raw.length() >= 2) {
                                registerDomainTerm(raw);
                            }
                        }
                    }
                    for (String t : normalized) {
                        Set<String> siblings = synonymIndex.get(t);
                        if (siblings == null) {
                            siblings = new LinkedHashSet<String>();
                            synonymIndex.put(t, siblings);
                        }
                        for (String other : normalized) {
                            if (!other.equals(t)) {
                                siblings.add(other);
                            }
                        }
                    }
                }
            }
            JsonNode intentNode = root.get("intentRoutes");
            if (intentNode != null && intentNode.isArray()) {
                for (JsonNode item : intentNode) {
                    String id = item.path("id").asText("").trim();
                    String label = item.path("label").asText("").trim();
                    if (id.isEmpty()) {
                        continue;
                    }
                    List<String> triggers = readStringListLower(item.get("triggers"));
                    List<String> expandTerms = readStringListRaw(item.get("expandTerms"));
                    List<String> docBoosts = readStringListRaw(item.get("docBoosts"));
                    for (String tr : triggers) {
                        if (containsCjk(tr) && tr.length() >= 2) {
                            registerDomainTerm(tr);
                        }
                    }
                    intentRoutes.add(new IntentRoute(id, label, triggers, expandTerms, docBoosts));
                }
            }
            for (List<String> list : domainTermsByFirstChar.values()) {
                Collections.sort(list, new Comparator<String>() {
                    @Override
                    public int compare(String a, String b) {
                        return Integer.compare(b.length(), a.length());
                    }
                });
            }
        } catch (Exception ex) {
            LOGGER.warn("Failed to load {}: {}", SEMANTICS_RESOURCE, ex.getMessage());
        }
    }

    private void registerDomainTerm(String term) {
        if (domainTermSet.add(term)) {
            char first = term.charAt(0);
            List<String> bucket = domainTermsByFirstChar.get(first);
            if (bucket == null) {
                bucket = new ArrayList<String>();
                domainTermsByFirstChar.put(first, bucket);
            }
            bucket.add(term);
        }
    }

    private List<String> readStringListLower(JsonNode arr) {
        List<String> out = new ArrayList<String>();
        if (arr != null && arr.isArray()) {
            for (JsonNode n : arr) {
                String v = n.asText("").trim().toLowerCase(Locale.ROOT);
                if (!v.isEmpty()) {
                    out.add(v);
                }
            }
        }
        return out;
    }

    private List<String> readStringListRaw(JsonNode arr) {
        List<String> out = new ArrayList<String>();
        if (arr != null && arr.isArray()) {
            for (JsonNode n : arr) {
                String v = n.asText("").trim();
                if (!v.isEmpty()) {
                    out.add(v);
                }
            }
        }
        return out;
    }

    private void buildInvertedIndex() {
        long totalBodyTokens = 0L;
        for (KbDocument doc : docsById.values()) {
            Set<String> titleTokens = extractTokens(doc.title, false).keySet();
            for (KbSection sec : doc.sections) {
                int globalId = indexedSections.size();
                Set<String> headingTokens = extractTokens(sec.headingPath, false).keySet();
                Map<String, Integer> bodyTf = extractTokens(sec.contentLower, true);
                int bodyLen = 0;
                for (Integer tf : bodyTf.values()) {
                    bodyLen += tf;
                }
                int safeBodyLen = Math.max(1, bodyLen);
                totalBodyTokens += safeBodyLen;
                IndexedSection isec = new IndexedSection(
                    globalId,
                    doc,
                    sec,
                    sec.headingPath.toLowerCase(Locale.ROOT),
                    safeBodyLen
                );
                indexedSections.add(isec);

                Set<String> allTerms = new HashSet<String>(bodyTf.keySet());
                allTerms.addAll(headingTokens);
                allTerms.addAll(titleTokens);
                for (String term : allTerms) {
                    int tf = bodyTf.containsKey(term) ? bodyTf.get(term) : 0;
                    boolean inHeading = headingTokens.contains(term);
                    boolean inTitle = titleTokens.contains(term);
                    List<Posting> postings = invertedIndex.get(term);
                    if (postings == null) {
                        postings = new ArrayList<Posting>();
                        invertedIndex.put(term, postings);
                    }
                    postings.add(new Posting(globalId, tf, inHeading, inTitle));
                }
            }
        }
        if (!indexedSections.isEmpty()) {
            avgSectionTokenLength = Math.max(1.0d, (double) totalBodyTokens / (double) indexedSections.size());
        }
    }

    private Map<String, Integer> extractTokens(String text, boolean includeSubBigrams) {
        Map<String, Integer> tf = new HashMap<String, Integer>();
        if (text == null || text.isEmpty()) {
            return tf;
        }
        String lower = text.toLowerCase(Locale.ROOT);

        // 1. 字母数字、报文编号、XML 标签、码值（如 NES.006.001 / NES006 / SetAmt / 10-7）
        Matcher alnum = ALNUM_TOKEN_PATTERN.matcher(lower);
        while (alnum.find()) {
            String tok = alnum.group();
            if (tok.length() < 2 || stopWords.contains(tok)) {
                continue;
            }
            addTf(tf, tok);
            Matcher fullMsg = FULL_MSG_CODE_PATTERN.matcher(tok);
            if (fullMsg.matches()) {
                addTf(tf, fullMsg.group(1) + "." + fullMsg.group(2));
                addTf(tf, fullMsg.group(1) + fullMsg.group(2));
            } else {
                Matcher dotless = DOTLESS_MSG_CODE_PATTERN.matcher(tok);
                if (dotless.matches()) {
                    addTf(tf, dotless.group(1) + "." + dotless.group(2));
                    if (dotless.group(3) != null) {
                        addTf(tf, dotless.group(1) + "." + dotless.group(2) + "." + dotless.group(3));
                    }
                }
            }
        }

        // 2. 中文片段：优先按 CPES 领域词典最长前向匹配，同时补充 2-gram 保证子词与未登录词均可命中
        Matcher cjk = CJK_SPAN_PATTERN.matcher(lower);
        while (cjk.find()) {
            String span = cjk.group();
            if (span.length() < 2) {
                continue;
            }
            int i = 0;
            while (i < span.length()) {
                String matched = matchLongestDomainTerm(span, i);
                if (matched != null) {
                    addTf(tf, matched);
                    if (includeSubBigrams && matched.length() > 2) {
                        addCjkBigrams(tf, matched);
                    }
                    i += matched.length();
                } else {
                    if (i + 2 <= span.length()) {
                        String bg = span.substring(i, i + 2);
                        if (!isStopBigram(bg)) {
                            addTf(tf, bg);
                        }
                    }
                    i++;
                }
            }
        }
        return tf;
    }

    private String matchLongestDomainTerm(String span, int start) {
        List<String> candidates = domainTermsByFirstChar.get(span.charAt(start));
        if (candidates == null) {
            return null;
        }
        for (String term : candidates) {
            int len = term.length();
            if (start + len <= span.length() && span.regionMatches(start, term, 0, len)) {
                return term;
            }
        }
        return null;
    }

    private void addCjkBigrams(Map<String, Integer> tf, String text) {
        for (int i = 0; i + 2 <= text.length(); i++) {
            String bg = text.substring(i, i + 2);
            if (!isStopBigram(bg)) {
                addTf(tf, bg);
            }
        }
    }

    private boolean isStopBigram(String bg) {
        if (stopWords.contains(bg)) {
            return true;
        }
        String c1 = bg.substring(0, 1);
        String c2 = bg.substring(1, 2);
        return stopWords.contains(c1) || stopWords.contains(c2);
    }

    private void addTf(Map<String, Integer> tf, String token) {
        Integer existing = tf.get(token);
        tf.put(token, existing == null ? 1 : existing + 1);
    }

    private boolean containsCjk(String text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= '\u4e00' && c <= '\u9fff') {
                return true;
            }
        }
        return false;
    }

    private QueryAnalysis analyzeQuery(String cleanQuery) {
        String lower = cleanQuery.toLowerCase(Locale.ROOT);
        Map<String, QueryTerm> weighted = new LinkedHashMap<String, QueryTerm>();
        Set<String> originalTerms = new LinkedHashSet<String>();
        List<String> extractedDisplay = new ArrayList<String>();
        Set<String> expandedDisplaySet = new LinkedHashSet<String>();

        // 1. 提取字母数字/编码原词（含无点报文号归一化，如 NES006 -> nes.006）
        Matcher alnum = ALNUM_TOKEN_PATTERN.matcher(lower);
        while (alnum.find()) {
            String tok = alnum.group();
            if (tok.length() < 2 || stopWords.contains(tok)) {
                continue;
            }
            double w = CODE_LIKE_PATTERN.matcher(tok).matches() ? 1.35d : 1.05d;
            putOriginalTerm(weighted, originalTerms, extractedDisplay, tok, w);
            Matcher fullMsg = FULL_MSG_CODE_PATTERN.matcher(tok);
            if (fullMsg.matches()) {
                putQueryTerm(weighted, fullMsg.group(1) + "." + fullMsg.group(2), 1.15d, true);
                putQueryTerm(weighted, fullMsg.group(1) + fullMsg.group(2), 1.0d, true);
            } else {
                Matcher dotless = DOTLESS_MSG_CODE_PATTERN.matcher(tok);
                if (dotless.matches()) {
                    String dotted = dotless.group(1) + "." + dotless.group(2);
                    putQueryTerm(weighted, dotted, 1.35d, true);
                    expandedDisplaySet.add(dotted.toUpperCase(Locale.ROOT));
                    if (dotless.group(3) != null) {
                        String full = dotted + "." + dotless.group(3);
                        putQueryTerm(weighted, full, 1.35d, true);
                        expandedDisplaySet.add(full.toUpperCase(Locale.ROOT));
                    }
                }
            }
        }

        // 2. 提取中文领域词与高信噪比 2-gram（跳过停用词）
        Matcher cjk = CJK_SPAN_PATTERN.matcher(lower);
        while (cjk.find()) {
            String span = cjk.group();
            if (span.length() < 2) {
                continue;
            }
            int i = 0;
            StringBuilder uncovered = new StringBuilder();
            while (i < span.length()) {
                String matched = matchLongestDomainTerm(span, i);
                if (matched != null) {
                    flushUncoveredCjk(uncovered, weighted, originalTerms, extractedDisplay);
                    if (!stopWords.contains(matched)) {
                        putOriginalTerm(weighted, originalTerms, extractedDisplay, matched, 1.25d);
                    }
                    i += matched.length();
                } else {
                    String ch = span.substring(i, i + 1);
                    if (stopWords.contains(ch)) {
                        flushUncoveredCjk(uncovered, weighted, originalTerms, extractedDisplay);
                    } else {
                        uncovered.append(ch);
                    }
                    i++;
                }
            }
            flushUncoveredCjk(uncovered, weighted, originalTerms, extractedDisplay);
        }

        // 3. 匹配业务意图路由（支持大白话整句触发）
        List<ScoredIntent> triggeredIntents = new ArrayList<ScoredIntent>();
        for (IntentRoute route : intentRoutes) {
            int hits = 0;
            for (String trigger : route.triggers) {
                if (originalTerms.contains(trigger) || lower.contains(trigger)) {
                    hits++;
                }
            }
            if (hits > 0) {
                triggeredIntents.add(new ScoredIntent(route, hits));
            }
        }
        Collections.sort(triggeredIntents, new Comparator<ScoredIntent>() {
            @Override
            public int compare(ScoredIntent a, ScoredIntent b) {
                return Integer.compare(b.hitCount, a.hitCount);
            }
        });
        List<IntentRoute> topIntents = new ArrayList<IntentRoute>();
        Set<String> boostedDocs = new HashSet<String>();
        int intentCap = Math.min(3, triggeredIntents.size());
        for (int idx = 0; idx < intentCap; idx++) {
            IntentRoute route = triggeredIntents.get(idx).route;
            topIntents.add(route);
            boostedDocs.addAll(route.docBoosts);
            for (String exp : route.expandTerms) {
                String expLower = exp.toLowerCase(Locale.ROOT);
                if (!weighted.containsKey(expLower)) {
                    putQueryTerm(weighted, expLower, 0.55d, false);
                    addShortTokenVariants(weighted, expLower, 0.48d);
                    if (expandedDisplaySet.size() < 12) {
                        expandedDisplaySet.add(exp);
                    }
                }
            }
        }

        // 4. 同义词扩展（对已命中的原词补充规范同义表达）
        int synAdded = 0;
        for (String orig : new ArrayList<String>(originalTerms)) {
            Set<String> syns = synonymIndex.get(orig);
            if (syns == null) {
                continue;
            }
            for (String s : syns) {
                if (synAdded >= 14) {
                    break;
                }
                if (!weighted.containsKey(s)) {
                    putQueryTerm(weighted, s, 0.42d, false);
                    addShortTokenVariants(weighted, s, 0.36d);
                    if (expandedDisplaySet.size() < 12) {
                        expandedDisplaySet.add(s);
                    }
                    synAdded++;
                }
            }
        }

        return new QueryAnalysis(
            weighted,
            originalTerms,
            extractedDisplay,
            new ArrayList<String>(expandedDisplaySet),
            topIntents,
            boostedDocs
        );
    }

    private void flushUncoveredCjk(
        StringBuilder buf,
        Map<String, QueryTerm> weighted,
        Set<String> originalTerms,
        List<String> extractedDisplay
    ) {
        if (buf.length() == 0) {
            return;
        }
        String chunk = buf.toString();
        buf.setLength(0);
        if (chunk.length() < 2 || stopWords.contains(chunk)) {
            return;
        }
        if (chunk.length() <= 4 && !isStopBigram(chunk.substring(0, 2))) {
            putOriginalTerm(weighted, originalTerms, extractedDisplay, chunk, 1.0d);
        }
        if (chunk.length() >= 3) {
            for (int j = 0; j + 2 <= chunk.length(); j++) {
                String bg = chunk.substring(j, j + 2);
                if (!isStopBigram(bg)) {
                    putQueryTerm(weighted, bg, 0.85d, true);
                    originalTerms.add(bg);
                }
            }
        }
    }

    private void putOriginalTerm(
        Map<String, QueryTerm> weighted,
        Set<String> originalTerms,
        List<String> display,
        String term,
        double weight
    ) {
        originalTerms.add(term);
        if (!display.contains(term)) {
            display.add(term);
        }
        putQueryTerm(weighted, term, weight, true);
    }

    private void putQueryTerm(
        Map<String, QueryTerm> weighted,
        String term,
        double weight,
        boolean original
    ) {
        QueryTerm existing = weighted.get(term);
        if (existing == null) {
            weighted.put(term, new QueryTerm(term, weight, original));
        } else if (weight > existing.weight || (original && !existing.original)) {
            weighted.put(term, new QueryTerm(term, Math.max(weight, existing.weight), original || existing.original));
        }
    }

    private void addShortTokenVariants(Map<String, QueryTerm> weighted, String term, double weight) {
        Matcher fullMsg = FULL_MSG_CODE_PATTERN.matcher(term);
        if (fullMsg.matches()) {
            putQueryTerm(weighted, fullMsg.group(1) + "." + fullMsg.group(2), weight, false);
        }
    }

    private String buildSmartSnippet(
        String content,
        String fullLower,
        Set<String> matchedOriginal,
        Set<String> matchedExpanded
    ) {
        String lower = content.toLowerCase(Locale.ROOT);
        int pos = fullLower.length() >= 2 ? lower.indexOf(fullLower) : -1;
        if (pos < 0) {
            // 优先定位较长的命中原词（领域词/报文号优先于泛词）
            List<String> orderedOrig = new ArrayList<String>(matchedOriginal);
            Collections.sort(orderedOrig, new Comparator<String>() {
                @Override
                public int compare(String a, String b) {
                    return Integer.compare(b.length(), a.length());
                }
            });
            for (String term : orderedOrig) {
                pos = lower.indexOf(term);
                if (pos >= 0) {
                    break;
                }
            }
        }
        if (pos < 0) {
            List<String> orderedExp = new ArrayList<String>(matchedExpanded);
            Collections.sort(orderedExp, new Comparator<String>() {
                @Override
                public int compare(String a, String b) {
                    return Integer.compare(b.length(), a.length());
                }
            });
            for (String term : orderedExp) {
                pos = lower.indexOf(term);
                if (pos >= 0) {
                    break;
                }
            }
        }
        if (pos < 0) {
            pos = 0;
        }
        int start = Math.max(0, pos - 90);
        int end = Math.min(content.length(), pos + 290);
        String slice = content.substring(start, end).replace('\r', ' ').replace('\n', ' ').trim();
        if (start > 0) {
            slice = "..." + slice;
        }
        if (end < content.length()) {
            slice = slice + "...";
        }
        return slice;
    }

    private String deriveDocId(String relPath) {
        String name = relPath;
        int slash = relPath.lastIndexOf('/');
        String fileName = slash >= 0 ? relPath.substring(slash + 1) : relPath;
        String baseName = fileName.endsWith(".md") ? fileName.substring(0, fileName.length() - 3) : fileName;

        if ("上海票据交易所业务指南".equals(baseName)) {
            return "guide/shcpe-business-guide";
        }
        if ("新一代票据业务系统业务方案V1.0".equals(baseName)) {
            return "guide/new-gen-bill-plan";
        }
        if ("业务知识地图".equals(baseName)) {
            return "guide/knowledge-map";
        }
        if ("索引".equals(baseName)) {
            return "guide/index";
        }
        if (baseName.contains("概述分册")) {
            return "spec/overview";
        }
        if (baseName.contains("业务主体分册")) {
            return "spec/subject";
        }
        if (baseName.contains("非交易分册")) {
            return "spec/non-trade";
        }
        if (baseName.contains("票据交易分册")) {
            return "spec/trade";
        }
        if (baseName.contains("清算结算分册")) {
            return "spec/clearing";
        }
        if (baseName.contains("通用信息分册")) {
            return "spec/common";
        }
        if (baseName.contains("公共控制分册")) {
            return "spec/public-control";
        }
        if (baseName.contains("安全控制分册")) {
            return "spec/security";
        }
        if (baseName.startsWith("附录1：")) {
            return "appendix/1-messages";
        }
        if (baseName.startsWith("附录2：")) {
            return "appendix/2-base-data";
        }
        if (baseName.startsWith("附录6：")) {
            return "appendix/6-state-transition";
        }
        if (baseName.startsWith("附录7：")) {
            return "appendix/7-sequence";
        }
        Matcher appMatcher = APPENDIX_NO_PATTERN.matcher(baseName);
        if (appMatcher.find()) {
            return "appendix/" + appMatcher.group(1);
        }
        if (name.contains("报文校验文件")) {
            if ("Schema业务字段总览".equals(baseName)) {
                return "schema/overview";
            }
            if ("Schema字段约束总索引".equals(baseName)) {
                return "schema/constraints";
            }
            if (name.contains("/up/")) {
                return "schema/up/" + baseName;
            }
            if (name.contains("/down/")) {
                return "schema/down/" + baseName;
            }
            return "schema/" + baseName;
        }
        return "doc/" + baseName;
    }

    private String deriveCategory(String relPath) {
        if (relPath.contains("报文校验文件")) {
            return CAT_SCHEMA_DOC;
        }
        if (relPath.contains("分册）.md")) {
            return CAT_V14_SPEC;
        }
        if (relPath.contains("附录10-") || relPath.contains("附录4-") || relPath.contains("附录8：") || relPath.contains("附录9-")) {
            return CAT_BATCH_FILES;
        }
        if (relPath.contains("附录")) {
            return CAT_APPENDIX;
        }
        return CAT_BUSINESS_GUIDE;
    }

    private String deriveTitle(String relPath, String text) {
        int slash = relPath.lastIndexOf('/');
        String fileName = slash >= 0 ? relPath.substring(slash + 1) : relPath;
        String baseName = fileName.endsWith(".md") ? fileName.substring(0, fileName.length() - 3) : fileName;
        if (text != null) {
            int nl = text.indexOf('\n');
            String firstLine = (nl >= 0 ? text.substring(0, nl) : text).trim();
            if (firstLine.startsWith("# ")) {
                String h1 = firstLine.substring(2).trim();
                if (!h1.isEmpty() && h1.length() <= 100) {
                    return h1;
                }
            }
        }
        return baseName;
    }

    private String extractClasspathRelativePath(Resource resource) {
        try {
            String urlStr = URLDecoder.decode(resource.getURL().toString(), "UTF-8").replace('\\', '/');
            int idx = urlStr.indexOf("cpes-kb/");
            if (idx >= 0) {
                return urlStr.substring(idx + "cpes-kb/".length());
            }
        } catch (Exception ex) {
            return resource.getFilename();
        }
        return resource.getFilename();
    }

    private String safeResourceDesc(Resource r) {
        try {
            return r.getURL().toString();
        } catch (Exception ex) {
            return String.valueOf(r.getFilename());
        }
    }

    private String readStreamUtf8(InputStream in) throws Exception {
        try (InputStream stream = in; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int len;
            while ((len = stream.read(buf)) != -1) {
                out.write(buf, 0, len);
            }
            String text = new String(out.toByteArray(), StandardCharsets.UTF_8);
            if (!text.isEmpty() && text.charAt(0) == '\uFEFF') {
                text = text.substring(1);
            }
            return text;
        }
    }

    private List<String> splitLines(String text) {
        String normalized = text.replace("\r\n", "\n").replace('\r', '\n');
        return Arrays.asList(normalized.split("\n", -1));
    }

    private int countCoreDocs() {
        int n = 0;
        for (KbDocument doc : docsById.values()) {
            if (!CAT_SCHEMA_DOC.equals(doc.category)) {
                n++;
            }
        }
        return n;
    }

    private static final class KbDocument {
        private final String docId;
        private final String relativePath;
        private final String title;
        private final String category;
        private final String fullText;
        private final List<String> lines;
        private final List<KbSection> sections;

        private KbDocument(
            String docId,
            String relativePath,
            String title,
            String category,
            String fullText,
            List<String> lines,
            List<KbSection> sections
        ) {
            this.docId = docId;
            this.relativePath = relativePath;
            this.title = title;
            this.category = category;
            this.fullText = fullText;
            this.lines = lines;
            this.sections = sections;
        }

        private Map<String, Object> toSummaryMap() {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("docId", docId);
            m.put("resourceUri", "cpes://kb/" + docId);
            m.put("title", title);
            m.put("category", category);
            m.put("lineCount", lines.size());
            m.put("sectionCount", sections.size());
            m.put("charLength", fullText.length());
            return m;
        }
    }

    private static final class KbSection {
        private final int index;
        private final int level;
        private final String heading;
        private final String headingPath;
        private final int startLine;
        private final int endLine;
        private final String content;
        private final String contentLower;

        private KbSection(
            int index,
            int level,
            String heading,
            String headingPath,
            int startLine,
            int endLine,
            String content
        ) {
            this.index = index;
            this.level = level;
            this.heading = heading;
            this.headingPath = headingPath;
            this.startLine = startLine;
            this.endLine = endLine;
            this.content = content;
            this.contentLower = content.toLowerCase(Locale.ROOT);
        }
    }

    private static final class SearchHit {
        private final KbDocument doc;
        private final KbSection section;
        private final double score;
        private final String snippet;

        private SearchHit(KbDocument doc, KbSection section, double score, String snippet) {
            this.doc = doc;
            this.section = section;
            this.score = score;
            this.snippet = snippet;
        }
    }

    private static final class IndexedSection {
        private final int globalId;
        private final KbDocument doc;
        private final KbSection section;
        private final String headingLower;
        private final int bodyTokenLength;

        private IndexedSection(
            int globalId,
            KbDocument doc,
            KbSection section,
            String headingLower,
            int bodyTokenLength
        ) {
            this.globalId = globalId;
            this.doc = doc;
            this.section = section;
            this.headingLower = headingLower;
            this.bodyTokenLength = bodyTokenLength;
        }
    }

    private static final class Posting {
        private final int sectionGlobalId;
        private final int bodyTf;
        private final boolean inHeading;
        private final boolean inTitle;

        private Posting(int sectionGlobalId, int bodyTf, boolean inHeading, boolean inTitle) {
            this.sectionGlobalId = sectionGlobalId;
            this.bodyTf = bodyTf;
            this.inHeading = inHeading;
            this.inTitle = inTitle;
        }
    }

    private static final class CandidateScore {
        private final IndexedSection indexedSection;
        private double score;
        private final Set<String> matchedOriginalTerms = new LinkedHashSet<String>();
        private final Set<String> matchedExpandedTerms = new LinkedHashSet<String>();

        private CandidateScore(IndexedSection indexedSection) {
            this.indexedSection = indexedSection;
        }
    }

    private static final class QueryTerm {
        private final String term;
        private final double weight;
        private final boolean original;

        private QueryTerm(String term, double weight, boolean original) {
            this.term = term;
            this.weight = weight;
            this.original = original;
        }
    }

    private static final class IntentRoute {
        private final String id;
        private final String label;
        private final List<String> triggers;
        private final List<String> expandTerms;
        private final List<String> docBoosts;

        private IntentRoute(
            String id,
            String label,
            List<String> triggers,
            List<String> expandTerms,
            List<String> docBoosts
        ) {
            this.id = id;
            this.label = label;
            this.triggers = triggers;
            this.expandTerms = expandTerms;
            this.docBoosts = docBoosts;
        }
    }

    private static final class ScoredIntent {
        private final IntentRoute route;
        private final int hitCount;

        private ScoredIntent(IntentRoute route, int hitCount) {
            this.route = route;
            this.hitCount = hitCount;
        }
    }

    private static final class QueryAnalysis {
        private final Map<String, QueryTerm> weightedTerms;
        private final Set<String> originalTerms;
        private final List<String> extractedDisplayTerms;
        private final List<String> expandedDisplayTerms;
        private final List<IntentRoute> matchedIntents;
        private final Set<String> boostedDocIds;

        private QueryAnalysis(
            Map<String, QueryTerm> weightedTerms,
            Set<String> originalTerms,
            List<String> extractedDisplayTerms,
            List<String> expandedDisplayTerms,
            List<IntentRoute> matchedIntents,
            Set<String> boostedDocIds
        ) {
            this.weightedTerms = weightedTerms;
            this.originalTerms = originalTerms;
            this.extractedDisplayTerms = extractedDisplayTerms;
            this.expandedDisplayTerms = expandedDisplayTerms;
            this.matchedIntents = matchedIntents;
            this.boostedDocIds = boostedDocIds;
        }
    }

    private static final class AppendixCodeEntry {
        private final String sheet;
        private final String rowLabel;
        private final String categoryName;
        private final String categoryCode;
        private final String itemName;
        private final String code;
        private final String value;
        private final String fieldType;
        private final String remark;
        private final String supplyChain;
        private final String searchableText;

        private AppendixCodeEntry(
            String sheet,
            String rowLabel,
            String categoryName,
            String categoryCode,
            String itemName,
            String code,
            String value,
            String fieldType,
            String remark,
            String supplyChain
        ) {
            this.sheet = sheet;
            this.rowLabel = rowLabel;
            this.categoryName = categoryName;
            this.categoryCode = categoryCode;
            this.itemName = itemName;
            this.code = code;
            this.value = value;
            this.fieldType = fieldType;
            this.remark = remark;
            this.supplyChain = supplyChain;
            this.searchableText = (categoryName + " " + categoryCode + " " + itemName + " " + code + " " + value + " " + remark)
                .toLowerCase(Locale.ROOT);
        }

        private Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("sheet", sheet);
            m.put("categoryCode", categoryCode);
            m.put("categoryName", categoryName);
            m.put("itemName", itemName);
            m.put("code", code);
            m.put("value", value);
            m.put("fieldType", fieldType);
            if (!remark.isEmpty()) {
                m.put("remark", remark);
            }
            if (!supplyChain.isEmpty()) {
                m.put("supplyChainApplicable", supplyChain);
            }
            return m;
        }
    }
}
