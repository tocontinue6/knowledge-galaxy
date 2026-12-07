/** 生成 16 位十六进制链路追踪号，与后端响应头 X-Trace-Id 同构 */
export function createTraceId(): string {
  const bytes = new Uint8Array(8)
  if (typeof crypto !== 'undefined' && typeof crypto.getRandomValues === 'function') {
    crypto.getRandomValues(bytes)
  } else {
    for (let index = 0; index < bytes.length; index += 1) {
      bytes[index] = Math.floor(Math.random() * 256)
    }
  }
  return Array.from(bytes, (byte) => byte.toString(16).padStart(2, '0')).join('')
}

/** 生成与后端 LocalDateTime 序列化一致的本地时间字符串（无时区偏移） */
export function nowLocalDateTime(): string {
  const date = new Date()
  const pad = (input: number): string => String(input).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}T${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`
}

/** 将字节数格式化为易读大小，非法或非正数按 0 B 处理 */
export function formatFileSize(bytes: number): string {
  if (!Number.isFinite(bytes) || bytes <= 0) {
    return '0 B'
  }
  const units = ['B', 'KB', 'MB', 'GB']
  const exponent = Math.min(Math.floor(Math.log(bytes) / Math.log(1024)), units.length - 1)
  const value = bytes / 1024 ** exponent
  return exponent === 0 ? `${value} ${units[exponent]}` : `${value.toFixed(1)} ${units[exponent]}`
}

/** 将 ISO-8601 时间格式化为“年-月-日 时:分”，非法输入原样返回 */
export function formatDateTime(value: string): string {
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) {
    return value
  }
  const pad = (input: number): string => String(input).padStart(2, '0')
  const month = pad(date.getMonth() + 1)
  const day = pad(date.getDate())
  const hour = pad(date.getHours())
  const minute = pad(date.getMinutes())
  return `${date.getFullYear()}-${month}-${day} ${hour}:${minute}`
}
