/** 用户目录条目，用于定向分享选择接收人 */
export interface UserDirectoryItem {
  id: number
  displayName: string
  email: string
  mentorVerified: boolean
  researchField: string | null
}
