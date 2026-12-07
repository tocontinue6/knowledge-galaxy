/** 公开成果条目，与后端 PublicAchievementItem 一致 */
export interface PublicAchievement {
  id: number
  title: string
  achievementType: string
  status: string
  achievedAt: string | null
  venue: string | null
  description: string | null
}

/** 公开小组条目，与后端 PublicGroupItem 一致 */
export interface PublicGroup {
  id: number
  name: string
  description: string | null
  researchFields: string | null
  keywords: string[]
  recruitStatus: string | null
  recruitCount: number | null
  maxMembers: number | null
  mentorName: string
}

/** 公开个人主页，与后端 PublicProfileResponse 一致；未公开时仅保留展示名与标记 */
export interface PublicProfile {
  id: number
  displayName: string
  mentorVerified: boolean
  researchField: string | null
  researchInterests: string | null
  bio: string | null
  profilePublic: boolean
  publicAchievements: PublicAchievement[]
  publicGroups: PublicGroup[]
}
