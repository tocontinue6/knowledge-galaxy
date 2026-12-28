type Dict = Record<string, unknown>

function isDict(value: unknown): value is Dict {
  return typeof value === 'object' && value !== null && !Array.isArray(value)
}

function asText(value: unknown): string {
  return typeof value === 'string' ? value.trim() : ''
}

function asList(value: unknown): string[] {
  if (!Array.isArray(value)) {
    return []
  }
  return value
    .filter((item): item is string | number | boolean => ['string', 'number', 'boolean'].includes(typeof item))
    .map((item) => String(item).trim())
    .filter(Boolean)
}

function hasLegacyShape(content: Dict): boolean {
  return (
    Array.isArray(content.commonMethods) ||
    Array.isArray(content.dataProcessingComparison) ||
    Array.isArray(content.experimentComparison) ||
    Array.isArray(content.paperProsCons) ||
    Array.isArray(content.sources)
  )
}

function convertCommonMethods(raw: unknown): Dict {
  const result: Dict = {}
  if (!Array.isArray(raw) || raw.length === 0) {
    result['【说明】'] = ['所选论文图谱间暂未识别到共同的研究方法实体或知识体系。']
    return result
  }
  raw.forEach((entry) => {
    if (!isDict(entry)) {
      return
    }
    const name = asText(entry.knowledgeName) || '共同研究方法'
    const meta = [asText(entry.knowledgeType), asText(entry.relationType)].filter(Boolean).join(' · ')
    let heading = `【${name}】${meta ? `（${meta}）` : ''}`
    if (heading in result) {
      heading = `${heading}（${Object.keys(result).length + 1}）`
    }
    const lines: string[] = []
    const papers = Array.isArray(entry.papers) ? entry.papers : []
    papers.forEach((paper) => {
      if (!isDict(paper)) {
        return
      }
      const paperId = paper.paperId ?? ''
      const paperTitle = asText(paper.paperTitle)
      const parts: string[] = []
      const nodeTitle = asText(paper.nodeTitle)
      if (nodeTitle) {
        parts.push(`图谱节点「${nodeTitle}」，`)
      }
      const methodNature = asText(paper.methodNature)
      if (methodNature) {
        parts.push(`方法性质：${methodNature}。`)
      }
      const clause = (label: string, value: unknown) => {
        const text = asText(value)
        if (text) {
          parts.push(`${label}：${text}${/[。；！？.]$/.test(text) ? '' : '。'}`)
        }
      }
      clause('在本文中的作用', paper.usage)
      clause('差异', paper.differences)
      clause('改进点', paper.improvements)
      lines.push(`论文${paperId}${paperTitle ? `《${paperTitle}》` : ''}：${parts.join('')}`)
    })
    const comparison = asText(entry.comparison)
    if (comparison) {
      lines.push(`【对比结论】${comparison}`)
    }
    result[heading] = lines
  })
  return result
}

function convertNarrative(raw: unknown): Dict {
  if (isDict(raw)) {
    return raw
  }
  const result: Dict = {}
  if (!Array.isArray(raw)) {
    return result
  }
  raw.forEach((entry, index) => {
    if (!isDict(entry)) {
      return
    }
    const aspect = asText(entry.aspect) || '对比方面'
    const lines: string[] = []
    const papers = Array.isArray(entry.papers) ? entry.papers : []
    papers.forEach((paper) => {
      if (!isDict(paper)) {
        return
      }
      const paperId = paper.paperId ?? ''
      const paperTitle = asText(paper.paperTitle)
      const approach = asText(paper.approach) || '图谱中未明确说明'
      const clauses = [`${approach}${/[。；！？.]$/.test(approach) ? '' : '。'}`]
      const differences = asText(paper.differences)
      if (differences) {
        clauses.push(`差异：${differences}${/[。；！？.]$/.test(differences) ? '' : '。'}`)
      }
      const improvements = asText(paper.improvements)
      if (improvements) {
        clauses.push(`改进点：${improvements}${/[。；！？.]$/.test(improvements) ? '' : '。'}`)
      }
      lines.push(`论文${paperId}${paperTitle ? `《${paperTitle}》` : ''}：${clauses.join('')}`)
    })
    const comparison = asText(entry.comparison)
    if (comparison) {
      lines.push(`【对比结论】${comparison}`)
    }
    let heading = `【${aspect}】`
    if (heading in result) {
      heading = `【${aspect} ${index + 1}】`
    }
    result[heading] = lines
  })
  return result
}

function convertProsCons(raw: unknown): Dict {
  if (isDict(raw)) {
    return raw
  }
  const result: Dict = {}
  if (!Array.isArray(raw)) {
    return result
  }
  raw.forEach((entry) => {
    if (!isDict(entry)) {
      return
    }
    const paperTitle = asText(entry.paperTitle) || '未命名论文'
    let heading = `《${paperTitle}》`
    if (heading in result) {
      heading = `${heading}（文献 #${entry.paperId ?? '?'}）`
    }
    const nonEmpty = (items: string[], placeholder: string) => (items.length ? items : [placeholder])
    result[heading] = {
      优点: nonEmpty(asList(entry.advantages), '图谱中未明确说明明显优点'),
      缺点: nonEmpty(asList(entry.disadvantages), '图谱中未明确说明明显缺点'),
      作者明确指出的局限: nonEmpty(asList(entry.authorLimitations), '图谱中未记录作者明确指出的局限'),
      'AI 分析的潜在局限': nonEmpty(asList(entry.aiLimitations), '图谱中未记录 AI 分析的潜在局限'),
    }
  })
  return result
}

function convertSources(raw: unknown, titles: Record<string, string>): string[] {
  if (!Array.isArray(raw)) {
    return []
  }
  const lines: string[] = []
  raw.forEach((entry) => {
    if (typeof entry === 'string') {
      if (entry.trim()) {
        lines.push(entry.trim())
      }
      return
    }
    if (!isDict(entry)) {
      return
    }
    const paperId = entry.paperId ?? ''
    const title = titles[String(paperId)] ?? ''
    const page = entry.pageNumber ?? null
    const nature = asText(entry.evidenceNature)
    const text = asText(entry.evidenceText)
    if (!text) {
      return
    }
    let line = `论文${paperId}${title ? `《${title}》` : ''}`
    if (page !== null) {
      line += ` 第${page}页`
    }
    if (nature) {
      line += `（${nature}）`
    }
    line += `：${text}`
    lines.push(line)
  })
  return lines
}

/**
 * 兼容早期已生成的多文献比较报告：将结构化字段转换为「章节 → 子标题 → 要点」的易读正文。
 * 新生成的报告已是易读结构，原样返回。
 */
export function normalizeCompareReportContent(content: Dict): Dict {
  if (!hasLegacyShape(content)) {
    return content
  }
  const titles: Record<string, string> = {}
  if (Array.isArray(content.participatingPapers)) {
    content.participatingPapers.forEach((entry) => {
      if (isDict(entry) && entry.paperId !== undefined && entry.paperId !== null) {
        titles[String(entry.paperId)] = asText(entry.paperTitle)
      }
    })
  }
  if (Array.isArray(content.paperProsCons)) {
    content.paperProsCons.forEach((entry) => {
      if (isDict(entry) && entry.paperId !== undefined && entry.paperId !== null && !titles[String(entry.paperId)]) {
        titles[String(entry.paperId)] = asText(entry.paperTitle)
      }
    })
  }
  const result: Dict = {}
  const basis = asText(content.analysisBasis)
  if (basis) {
    result.analysisBasis = basis
  }
  if (isDict(content.researchRelations)) {
    result.researchRelations = content.researchRelations
  }
  const notice = asText(content.graphNotice)
  if (notice) {
    result.graphNotice = notice
  }
  result.commonMethods = convertCommonMethods(content.commonMethods)
  result.dataProcessingComparison = convertNarrative(content.dataProcessingComparison)
  result.experimentComparison = convertNarrative(content.experimentComparison)
  const prosCons = convertProsCons(content.paperProsCons)
  if (Object.keys(prosCons).length > 0) {
    result.paperProsCons = prosCons
  }
  const overallSummary = asText(content.overallSummary)
  if (overallSummary) {
    result.overallSummary = overallSummary
  }
  const sources = convertSources(content.sources, titles)
  if (sources.length > 0) {
    result.sources = sources
  }
  return result
}
