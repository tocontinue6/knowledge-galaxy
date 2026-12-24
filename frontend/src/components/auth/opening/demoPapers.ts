/**
 * 开屏动画论文卡片使用的固定演示文献。
 * 仅用于品牌视觉展示，均为公开可引用的学术论文元数据，不代表当前用户的真实文献。
 */
export interface DemoPaper {
  id: string
  venue: string
  year: string
  title: string
  authors: string
  abstract: string
  identifier: string
  accent: string
  /** 在椭圆轨道上的初始相位（弧度） */
  phase: number
  /** 沿轨道运行的周期（毫秒），不同卡片略有差异 */
  period: number
  /** 卡片静态倾斜角度（度） */
  tilt: number
}

export const DEMO_PAPERS: DemoPaper[] = [
  {
    id: 'attention',
    venue: 'NeurIPS',
    year: '2017',
    title: 'Attention Is All You Need',
    authors: 'Vaswani, Shazeer, Parmar et al.',
    abstract:
      'We propose a new simple network architecture, the Transformer, based solely on attention mechanisms, dispensing with recurrence and convolutions.',
    identifier: 'arXiv:1706.03762',
    accent: 'var(--ros-node-background, #6685a5)',
    phase: -0.45,
    period: 46000,
    tilt: -4,
  },
  {
    id: 'bert',
    venue: 'NAACL',
    year: '2019',
    title: 'BERT: Pre-training of Deep Bidirectional Transformers',
    authors: 'Devlin, Chang, Lee, Toutanova',
    abstract:
      'We introduce a new language representation model which pre-trains deep bidirectional representations from unlabeled text.',
    identifier: 'arXiv:1810.04805',
    accent: 'var(--ros-node-method, #5b8c78)',
    phase: 1.15,
    period: 52000,
    tilt: 3,
  },
  {
    id: 'resnet',
    venue: 'CVPR',
    year: '2016',
    title: 'Deep Residual Learning for Image Recognition',
    authors: 'He, Zhang, Ren, Sun',
    abstract:
      'We present a residual learning framework to ease the training of networks that are substantially deeper than those used previously.',
    identifier: 'DOI:10.1109/CVPR.2016.90',
    accent: 'var(--ros-node-result, #b18a5b)',
    phase: 2.85,
    period: 43000,
    tilt: -2,
  },
  {
    id: 'alphafold',
    venue: 'Nature',
    year: '2021',
    title: 'Highly Accurate Protein Structure Prediction with AlphaFold',
    authors: 'Jumper, Evans, Pritzel et al.',
    abstract:
      'We demonstrate that a neural network can predict protein structures with atomic accuracy even in cases where no similar structure is known.',
    identifier: 'DOI:10.1038/s41586-021-03819-2',
    accent: 'var(--ros-node-gap, #8276a6)',
    phase: 4.55,
    period: 56000,
    tilt: 2.5,
  },
]
