/// <reference types="vite/client" />

interface ImportMetaEnv {
  /** 接口前缀，默认 /api */
  readonly VITE_API_BASE: string
  /** 是否启用 Mock 层，'true' 生效 */
  readonly VITE_USE_MOCK: string
}

interface ImportMeta {
  readonly env: ImportMetaEnv
}
