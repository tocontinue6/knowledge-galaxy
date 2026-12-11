/** 公开个人主页，与后端 PublicProfileResponse 一致；未公开时仅保留展示名与标记 */
export interface PublicProfile {
  id: number
  displayName: string
  mentorVerified: boolean
  researchField: string | null
  researchInterests: string | null
  bio: string | null
  profilePublic: boolean
}
