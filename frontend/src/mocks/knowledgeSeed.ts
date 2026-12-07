import type {
  KnowledgeReviewStatus,
  KnowledgeSourceInput,
  KnowledgeType,
} from '@/types/knowledge'

/** 种子来源文献的引用信息，避免把整份文献对象传进种子工厂 */
export interface SeedPaperRef {
  paperId: number
  title: string
}

/** 项目知识种子条目，由 knowledge Mock 转换为带 id 的完整条目 */
export interface KnowledgeSeedItem {
  title: string
  content: string
  knowledgeType: KnowledgeType
  sourceType: string
  reviewStatus: KnowledgeReviewStatus
  confidence?: number | null
  reviewNote?: string | null
  reviewedAt?: string | null
  tags: string[]
  createdAt: string
  updatedAt: string
  sources: KnowledgeSourceInput[]
}

/** 种子数据固定时间，避免每次进入页面时间都在变化 */
const SEED_TIME_EARLY = '2026-11-28T10:12:00'
const SEED_TIME_MIDDLE = '2026-11-30T15:40:00'
const SEED_TIME_LATE = '2026-12-02T09:05:00'

/** 无已解析文献时的兜底条目：两条手工知识，覆盖待审核与已通过 */
function buildManualSeeds(): KnowledgeSeedItem[] {
  return [
    {
      title: '项目研究问题定义',
      content:
        '当前项目聚焦科研文献的结构化解析与知识复用，需先明确研究问题与预期产出，再进入文献筛选阶段。',
      knowledgeType: 'CONCEPT',
      sourceType: 'MANUAL',
      reviewStatus: 'PENDING',
      tags: ['研究问题'],
      createdAt: SEED_TIME_EARLY,
      updatedAt: SEED_TIME_EARLY,
      sources: [],
    },
    {
      title: '项目术语约定',
      content:
        '统一使用「知识条目」表示可审核的最小知识单元，「来源证据」表示支撑该条目的文献原文片段。',
      knowledgeType: 'CONCEPT',
      sourceType: 'MANUAL',
      reviewStatus: 'APPROVED',
      tags: ['术语', '约定'],
      reviewedAt: SEED_TIME_LATE,
      reviewNote: '术语定义清晰，可直接作为项目内的统一口径。',
      createdAt: SEED_TIME_EARLY,
      updatedAt: SEED_TIME_LATE,
      sources: [],
    },
  ]
}

/**
 * 按项目已解析文献生成种子条目，覆盖待审核、已通过、已驳回三种审核状态，
 * 便于演示橙色/绿色/红色三种视觉区分与审核流程。
 */
export function buildProjectSeedItems(papers: SeedPaperRef[]): KnowledgeSeedItem[] {
  const first = papers[0]
  const second = papers[1] ?? papers[0]
  if (!first) {
    return buildManualSeeds()
  }

  return [
    {
      title: `候选发现：${first.title} 的页级定位可降低引用核验成本`,
      content:
        '文献在抽取文本层时即绑定 PDF 物理页序号，引用可直接跳转到对应页，读者无需按章节重新检索，核验成本明显下降。',
      knowledgeType: 'FINDING',
      sourceType: 'AI_EXTRACTED',
      reviewStatus: 'PENDING',
      confidence: 0.86,
      tags: ['引用定位', '阅读效率'],
      createdAt: SEED_TIME_MIDDLE,
      updatedAt: SEED_TIME_MIDDLE,
      sources: [
        {
          paperId: first.paperId,
          pageNumber: 1,
          evidenceText: '系统先把 PDF 按物理页切分并抽取文本层，再依据标题模式识别章节。',
        },
      ],
    },
    {
      title: `候选方法：${first.title} 的章节感知分块策略`,
      content:
        '先识别章节边界，再以固定长度加重叠的方式切分语义块，减少跨章节断裂，并把每个分块与页码、章节绑定，供后续检索使用。',
      knowledgeType: 'METHOD',
      sourceType: 'AI_EXTRACTED',
      reviewStatus: 'PENDING',
      confidence: 0.79,
      tags: ['分块策略'],
      createdAt: SEED_TIME_MIDDLE,
      updatedAt: SEED_TIME_MIDDLE,
      sources: [
        {
          paperId: first.paperId,
          pageNumber: 2,
          evidenceText: '以固定长度加重叠的方式切分语义块，最终把分块与页码、章节绑定。',
        },
      ],
    },
    {
      title: '已确认结论：分块粒度与重叠长度需要联合调优',
      content:
        '分块粒度为 400 至 800 字、重叠 50 至 100 字时，检索命中率与引用可读性取得较好平衡，过大或过小都会带来副作用。',
      knowledgeType: 'FINDING',
      sourceType: 'AI_EXTRACTED',
      reviewStatus: 'APPROVED',
      confidence: 0.91,
      tags: ['实验结论', '检索质量'],
      reviewedAt: SEED_TIME_LATE,
      reviewNote: '与原文证据一致，纳入检索范围。',
      createdAt: SEED_TIME_MIDDLE,
      updatedAt: SEED_TIME_LATE,
      sources: [
        {
          paperId: first.paperId,
          pageNumber: 3,
          evidenceText:
            '分块粒度为 400 至 800 字、重叠 50 至 100 字时，检索命中率与引用可读性取得较好平衡。',
        },
        {
          paperId: second.paperId,
          pageNumber: 1,
          evidenceText: '页级定位能够直接从引用跳转到原文对应页，显著降低核验成本。',
        },
      ],
    },
    {
      title: '候选概念：跨项目知识共享',
      content: '候选条目提出把知识条目在多个项目之间共享复用，以降低重复录入成本。',
      knowledgeType: 'CONCEPT',
      sourceType: 'AI_EXTRACTED',
      reviewStatus: 'REJECTED',
      confidence: 0.52,
      tags: ['知识共享'],
      reviewedAt: SEED_TIME_LATE,
      reviewNote: 'MVP 阶段知识必须归属单一项目，该结论与当前数据边界冲突。',
      createdAt: SEED_TIME_MIDDLE,
      updatedAt: SEED_TIME_LATE,
      sources: [
        {
          paperId: second.paperId,
          pageNumber: 2,
          evidenceText: '知识条目是否可以跨项目复用，原文未给出明确结论。',
        },
      ],
    },
  ]
}
