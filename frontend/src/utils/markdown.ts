/**
 * 轻量 Markdown 渲染：用于科研助手回答展示，不引入额外依赖。
 * 支持标题、段落、有序/无序列表、表格、代码块、引用块、分隔线、行内代码/粗体/斜体/链接与基础数学公式展示。
 * 渲染前统一转义 HTML，避免模型输出被当作原始 HTML 执行。
 */

function escapeHtml(text: string): string {
  return text
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;')
}

/** 行内格式：在已转义文本上处理代码、公式、粗体、斜体、链接 */
function renderInline(escaped: string): string {
  let result = escaped
  // 行内代码先占位，避免代码内符号被后续规则误处理
  const codeTokens: string[] = []
  result = result.replace(/`([^`\n]+)`/g, (_match, code: string) => {
    const token = `@@CODE${codeTokens.length}@@`
    codeTokens.push(`<code class="md-inline-code">${code}</code>`)
    return token
  })
  // 行内公式 $...$
  result = result.replace(/\$([^$\n]+)\$/g, '<span class="md-math-inline">$1</span>')
  // 链接：仅允许 http / https
  result = result.replace(/\[([^\]]+)\]\((https?:\/\/[^\s)]+)\)/g, (_match, label: string, url: string) => {
    return `<a class="md-link" href="${url}" target="_blank" rel="noopener noreferrer">${label}</a>`
  })
  // 粗体与斜体
  result = result.replace(/\*\*([^*\n]+)\*\*/g, '<strong>$1</strong>')
  result = result.replace(/(^|[^*])\*([^*\n]+)\*/g, '$1<em>$2</em>')
  // 还原行内代码
  codeTokens.forEach((html, index) => {
    result = result.replace(`@@CODE${index}@@`, html)
  })
  return result
}

function isTableSeparator(line: string): boolean {
  return /^\s*\|?\s*:?-{2,}:?\s*(\|\s*:?-{2,}:?\s*)+\|?\s*$/.test(line)
}

function splitTableRow(line: string): string[] {
  const trimmed = line.trim().replace(/^\|/, '').replace(/\|$/, '')
  return trimmed.split('|').map((cell) => cell.trim())
}

function isOrderedItem(line: string): boolean {
  return /^\s*\d+\.\s+/.test(line)
}

function isUnorderedItem(line: string): boolean {
  return /^\s*[-*+]\s+/.test(line)
}

export function renderMarkdown(source: string): string {
  if (!source) {
    return ''
  }
  const lines = source.replace(/\r\n/g, '\n').split('\n')
  const html: string[] = []
  let index = 0

  while (index < lines.length) {
    const line = lines[index]

    // 空行
    if (!line.trim()) {
      index += 1
      continue
    }

    // 代码块 ```
    if (/^\s*```/.test(line)) {
      const lang = line.trim().replace(/^```/, '').trim()
      const codeLines: string[] = []
      index += 1
      while (index < lines.length && !/^\s*```/.test(lines[index])) {
        codeLines.push(lines[index])
        index += 1
      }
      index += 1
      const langAttr = lang ? ` data-lang="${escapeHtml(lang)}"` : ''
      html.push(
        `<pre class="md-code-block"${langAttr}><code>${escapeHtml(codeLines.join('\n'))}</code></pre>`,
      )
      continue
    }

    // 独立公式块 $$
    if (/^\s*\$\$/.test(line)) {
      const first = line.trim().replace(/^\$\$/, '')
      const mathLines: string[] = []
      index += 1
      if (first.replace(/\$\$$/, '').trim()) {
        mathLines.push(first.replace(/\$\$$/, '').trim())
      }
      while (index < lines.length && !/\$\$\s*$/.test(lines[index])) {
        mathLines.push(lines[index])
        index += 1
      }
      if (index < lines.length) {
        const tail = lines[index].replace(/\$\$\s*$/, '').trim()
        if (tail) {
          mathLines.push(tail)
        }
        index += 1
      }
      html.push(`<div class="md-math-block">${escapeHtml(mathLines.join('\n'))}</div>`)
      continue
    }

    // 标题
    const headingMatch = /^\s*(#{1,4})\s+(.+)$/.exec(line)
    if (headingMatch) {
      const level = headingMatch[1].length
      html.push(`<h${level} class="md-heading md-heading-${level}">${renderInline(escapeHtml(headingMatch[2].trim()))}</h${level}>`)
      index += 1
      continue
    }

    // 分隔线
    if (/^\s*(-{3,}|\*{3,}|_{3,})\s*$/.test(line)) {
      html.push('<hr class="md-hr" />')
      index += 1
      continue
    }

    // 引用块
    if (/^\s*>\s?/.test(line)) {
      const quoteLines: string[] = []
      while (index < lines.length && /^\s*>\s?/.test(lines[index])) {
        quoteLines.push(lines[index].replace(/^\s*>\s?/, ''))
        index += 1
      }
      html.push(`<blockquote class="md-quote">${quoteLines.map((item) => renderInline(escapeHtml(item))).join('<br />')}</blockquote>`)
      continue
    }

    // 表格
    if (line.includes('|') && index + 1 < lines.length && isTableSeparator(lines[index + 1])) {
      const headerCells = splitTableRow(line)
      index += 2
      const rows: string[][] = []
      while (index < lines.length && lines[index].trim() && lines[index].includes('|')) {
        rows.push(splitTableRow(lines[index]))
        index += 1
      }
      const thead = `<thead><tr>${headerCells.map((cell) => `<th>${renderInline(escapeHtml(cell))}</th>`).join('')}</tr></thead>`
      const tbody = `<tbody>${rows
        .map(
          (row) =>
            `<tr>${headerCells
              .map((_cell, cellIndex) => `<td>${renderInline(escapeHtml(row[cellIndex] ?? ''))}</td>`)
              .join('')}</tr>`,
        )
        .join('')}</tbody>`
      html.push(`<div class="md-table-wrap"><table class="md-table">${thead}${tbody}</table></div>`)
      continue
    }

    // 无序列表
    if (isUnorderedItem(line)) {
      const items: string[] = []
      while (index < lines.length && isUnorderedItem(lines[index])) {
        items.push(lines[index].replace(/^\s*[-*+]\s+/, ''))
        index += 1
      }
      html.push(`<ul class="md-list">${items.map((item) => `<li>${renderInline(escapeHtml(item))}</li>`).join('')}</ul>`)
      continue
    }

    // 有序列表
    if (isOrderedItem(line)) {
      const items: string[] = []
      while (index < lines.length && isOrderedItem(lines[index])) {
        items.push(lines[index].replace(/^\s*\d+\.\s+/, ''))
        index += 1
      }
      html.push(`<ol class="md-list">${items.map((item) => `<li>${renderInline(escapeHtml(item))}</li>`).join('')}</ol>`)
      continue
    }

    // 普通段落：合并连续非空且非块级语法的行
    const paragraphLines: string[] = []
    while (
      index < lines.length &&
      lines[index].trim() &&
      !/^\s*```/.test(lines[index]) &&
      !/^\s*\$\$/.test(lines[index]) &&
      !/^\s*#{1,4}\s+/.test(lines[index]) &&
      !/^\s*>\s?/.test(lines[index]) &&
      !isUnorderedItem(lines[index]) &&
      !isOrderedItem(lines[index]) &&
      !/^\s*(-{3,}|\*{3,}|_{3,})\s*$/.test(lines[index])
    ) {
      // 表格起始行留给表格分支
      if (lines[index].includes('|') && index + 1 < lines.length && isTableSeparator(lines[index + 1])) {
        break
      }
      paragraphLines.push(lines[index])
      index += 1
    }
    if (paragraphLines.length === 0) {
      // 兜底推进，避免极端输入导致死循环
      paragraphLines.push(lines[index])
      index += 1
    }
    html.push(`<p class="md-paragraph">${paragraphLines.map((item) => renderInline(escapeHtml(item))).join('<br />')}</p>`)
  }

  return html.join('')
}
