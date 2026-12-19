package com.researchos.papergraph;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.literature.Paper;
import com.researchos.literature.PaperChunk;
import com.researchos.literature.PaperPage;
import com.researchos.literature.mapper.PaperChunkMapper;
import com.researchos.literature.mapper.PaperMapper;
import com.researchos.literature.mapper.PaperPageMapper;
import com.researchos.papergraph.PaperGraphValidation.ChunkRef;
import com.researchos.papergraph.PaperGraphValidation.PageRef;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 单篇论文解析上下文：保留原文文本、章节、物理页码，并识别图/表/公式题注线索。
 * 只针对当前目标论文，不加载其他论文全文。
 */
@Component
public class PaperGraphContextBuilder {

    private static final Pattern ANCHOR_PATTERN = Pattern.compile(
            "^\\s*(图|表|公式|figure|fig\\.?|table|tab\\.?|equation|eq\\.?)\\s*[0-9一二三四五六七八九十]+",
            Pattern.CASE_INSENSITIVE);
    private static final int MAX_ANCHOR_LABEL = 160;

    private final PaperMapper paperMapper;
    private final PaperChunkMapper paperChunkMapper;
    private final PaperPageMapper paperPageMapper;
    private final int maxContextChars;

    public PaperGraphContextBuilder(PaperMapper paperMapper, PaperChunkMapper paperChunkMapper,
                                    PaperPageMapper paperPageMapper,
                                    @Value("${app.paper-graph.max-context-chars:48000}") int maxContextChars) {
        this.paperMapper = paperMapper;
        this.paperChunkMapper = paperChunkMapper;
        this.paperPageMapper = paperPageMapper;
        this.maxContextChars = Math.max(maxContextChars, 4000);
    }

    public record SourceAnchor(String kind, String label, int pageNumber, String section, String snippet) {
    }

    public record Segment(int index, int total, int fromPage, int toPage, String text) {
    }

    public record PaperContext(Paper paper, List<PaperChunk> chunks, List<PaperPage> pages,
                               List<SourceAnchor> anchors, List<Segment> segments, String fullText) {
        public List<ChunkRef> chunkRefs() {
            List<ChunkRef> refs = new ArrayList<>();
            for (PaperChunk chunk : chunks) {
                refs.add(new ChunkRef(chunk.getId(), chunk.getPageNumber(), chunk.getSectionTitle(),
                        chunk.getChunkText()));
            }
            return refs;
        }

        public List<PageRef> pageRefs() {
            List<PageRef> refs = new ArrayList<>();
            for (PaperPage page : pages) {
                refs.add(new PageRef(page.getPageNumber(), page.getPageText()));
            }
            return refs;
        }
    }

    public PaperContext build(Long paperId) {
        Paper paper = paperMapper.selectById(paperId);
        if (paper == null || (paper.getDeleted() != null && paper.getDeleted() != 0L)) {
            return null;
        }
        List<PaperChunk> chunks = paperChunkMapper.selectList(new LambdaQueryWrapper<PaperChunk>()
                .eq(PaperChunk::getPaperId, paperId)
                .eq(PaperChunk::getDeleted, 0L)
                .orderByAsc(PaperChunk::getChunkIndex));
        List<PaperPage> pages = paperPageMapper.selectList(new LambdaQueryWrapper<PaperPage>()
                .eq(PaperPage::getPaperId, paperId)
                .eq(PaperPage::getDeleted, 0L)
                .orderByAsc(PaperPage::getPageNumber));
        List<SourceAnchor> anchors = extractAnchors(chunks);
        List<Segment> segments = buildSegments(chunks);
        StringBuilder full = new StringBuilder();
        for (Segment segment : segments) {
            if (full.length() > 0) {
                full.append('\n');
            }
            full.append(segment.text());
        }
        return new PaperContext(paper, chunks, pages, anchors, segments, full.toString());
    }

    private List<Segment> buildSegments(List<PaperChunk> chunks) {
        List<Segment> segments = new ArrayList<>();
        if (chunks.isEmpty()) {
            segments.add(new Segment(1, 1, 0, 0, ""));
            return segments;
        }
        List<List<PaperChunk>> groups = new ArrayList<>();
        List<PaperChunk> current = new ArrayList<>();
        int currentChars = 0;
        for (PaperChunk chunk : chunks) {
            int chunkChars = chunk.getChunkText() == null ? 0 : chunk.getChunkText().length();
            if (!current.isEmpty() && currentChars + chunkChars > maxContextChars) {
                groups.add(current);
                current = new ArrayList<>();
                currentChars = 0;
            }
            current.add(chunk);
            currentChars += chunkChars;
        }
        if (!current.isEmpty()) {
            groups.add(current);
        }
        int total = groups.size();
        for (int i = 0; i < total; i++) {
            List<PaperChunk> group = groups.get(i);
            String text = renderChunks(group);
            int fromPage = group.get(0).getPageNumber() == null ? 0 : group.get(0).getPageNumber();
            int toPage = group.get(group.size() - 1).getPageNumber() == null ? fromPage
                    : group.get(group.size() - 1).getPageNumber();
            segments.add(new Segment(i + 1, total, fromPage, toPage, text));
        }
        return segments;
    }

    private String renderChunks(List<PaperChunk> chunks) {
        StringBuilder builder = new StringBuilder();
        int lastPage = -1;
        String lastSection = null;
        for (PaperChunk chunk : chunks) {
            Integer page = chunk.getPageNumber();
            if (page != null && page != lastPage) {
                builder.append("\n[第").append(page).append("页]\n");
                lastPage = page;
            }
            String section = chunk.getSectionTitle();
            if (section != null && !section.isBlank() && !section.equals(lastSection)) {
                builder.append("【章节：").append(section.trim()).append("】\n");
                lastSection = section;
            }
            if (chunk.getChunkText() != null) {
                builder.append(chunk.getChunkText().trim()).append('\n');
            }
        }
        return builder.toString().trim();
    }

    private List<SourceAnchor> extractAnchors(List<PaperChunk> chunks) {
        Map<String, SourceAnchor> anchors = new LinkedHashMap<>();
        for (PaperChunk chunk : chunks) {
            if (chunk.getChunkText() == null) {
                continue;
            }
            for (String rawLine : chunk.getChunkText().split("\n")) {
                String line = rawLine.trim();
                if (line.isEmpty() || line.length() > 320) {
                    continue;
                }
                Matcher matcher = ANCHOR_PATTERN.matcher(line);
                if (!matcher.find()) {
                    continue;
                }
                String kind = classifyAnchor(matcher.group(1));
                String label = line.length() > MAX_ANCHOR_LABEL
                        ? line.substring(0, MAX_ANCHOR_LABEL) : line;
                int page = chunk.getPageNumber() == null ? 0 : chunk.getPageNumber();
                String key = page + "|" + kind + "|" + label;
                anchors.putIfAbsent(key, new SourceAnchor(kind, label, page,
                        chunk.getSectionTitle(), label));
            }
        }
        return new ArrayList<>(anchors.values());
    }

    private String classifyAnchor(String prefix) {
        String lower = prefix.toLowerCase();
        if (lower.startsWith("图") || lower.startsWith("fig") || lower.startsWith("figure")) {
            return PaperGraphSchema.SOURCE_FIGURE;
        }
        if (lower.startsWith("表") || lower.startsWith("tab") || lower.startsWith("table")) {
            return PaperGraphSchema.SOURCE_TABLE;
        }
        return PaperGraphSchema.SOURCE_FORMULA;
    }
}
