import { GlobalWorkerOptions, getDocument } from 'pdfjs-dist'
import type { PDFDocumentProxy } from 'pdfjs-dist'
// worker 用 Vite 的 ?url 方式引入，构建后会被改写成真实产物地址，避免 404
import workerSrc from 'pdfjs-dist/build/pdf.worker.min.mjs?url'

GlobalWorkerOptions.workerSrc = workerSrc

/** 从 PDF 二进制创建文档实例，调用方负责在卸载时 destroy */
export function loadPdfDocument(data: ArrayBuffer): Promise<PDFDocumentProxy> {
  return getDocument({ data }).promise
}
