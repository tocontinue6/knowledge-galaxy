<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  approveGroupApplication,
  approveGroupExitRequest,
  createGroupAnnouncement,
  createGroupDiscussion,
  deleteGroup,
  deleteGroupAnnouncement,
  deleteGroupDiscussion,
  fetchGroup,
  fetchGroupAnnouncementReadStatus,
  fetchGroupAnnouncements,
  fetchGroupApplications,
  fetchGroupDiscussions,
  fetchGroupExitRequests,
  fetchGroupMembers,
  fetchGroupPapers,
  fetchMyGroupExitRequests,
  markGroupAnnouncementRead,
  rejectGroupApplication,
  rejectGroupExitRequest,
  removeGroupMember,
  removeGroupPaper,
  shareGroupPaper,
  submitGroupExitRequest,
  updateGroupAnnouncement,
} from '@/api/collab'
import { fetchGlobalPapers } from '@/api/paper'
import { isApiError } from '@/request/error'
import { useSessionStore } from '@/stores/session'
import { usePagination } from '@/composables/usePagination'
import { formatDateTime } from '@/utils/format'
import type {
  AnnouncementReadStatus,
  GroupAnnouncement,
  GroupAnnouncementPayload,
  GroupApplication,
  GroupApplicationStatus,
  GroupDiscussion,
  GroupExitRequest,
  GroupExitRequestStatus,
  GroupMember,
  GroupPaper,
  ResearchGroup,
} from '@/types/collab'
import StateWrapper from '@/components/common/StateWrapper.vue'
import EmptyState from '@/components/common/EmptyState.vue'
import ErrorState from '@/components/common/ErrorState.vue'
import LoadingSkeleton from '@/components/common/LoadingSkeleton.vue'
import GroupFormDialog from './components/GroupFormDialog.vue'
import GroupApplicationDialog from './components/GroupApplicationDialog.vue'

type TabName =
  | 'overview'
  | 'members'
  | 'papers'
  | 'discussions'
  | 'announcements'
  | 'applications'
  | 'exit-requests'

const route = useRoute()
const router = useRouter()
const session = useSessionStore()

const groupId = computed(() => Number(route.params.id))
const currentUserId = computed(() => session.user?.id ?? 0)
const group = ref<ResearchGroup | null>(null)
const loading = ref(true)
const errorMessage = ref('')
const activeTab = ref('overview')

const isMember = computed(() => group.value !== null && group.value.myRole !== 'NONE')
const canManage = computed(() => group.value?.canManage === true)

/** 从退出申请通知进入时，导师加载完成后直接切到退出申请页签 */
watch(canManage, (manage) => {
  if (manage && route.query.tab === 'exit-requests') {
    activeTab.value = 'exit-requests'
  }
})
const canEdit = computed(() => canManage.value || group.value?.myRole === 'LEADER')
/** 普通成员（非导师/管理员）可申请退出小组 */
const canExit = computed(() => isMember.value && !canManage.value)
/** 页头只允许一个主按钮：成员看编辑，访客看申请 */
const primaryAction = computed<'edit' | 'apply' | 'none'>(() => {
  if (isMember.value) {
    return canEdit.value ? 'edit' : 'none'
  }
  return 'apply'
})

const members = ref<GroupMember[]>([])
const membersLoading = ref(false)
const membersError = ref('')

const papers = ref<GroupPaper[]>([])
const papersLoading = ref(false)
const papersError = ref('')
const paperPaging = usePagination(10)

const discussions = ref<GroupDiscussion[]>([])
const discussionsLoading = ref(false)
const discussionsError = ref('')
const discussionContent = ref('')
const discussionSubmitting = ref(false)
const replyTo = ref<GroupDiscussion | null>(null)

const announcements = ref<GroupAnnouncement[]>([])
const announcementsLoading = ref(false)
const announcementsError = ref('')

const applications = ref<GroupApplication[]>([])
const applicationsLoading = ref(false)
const applicationsError = ref('')
const applicationStatus = ref<GroupApplicationStatus>('PENDING')
const applicationPaging = usePagination(10)

const exitRequests = ref<GroupExitRequest[]>([])
const exitRequestsLoading = ref(false)
const exitRequestsError = ref('')
const exitRequestStatus = ref<GroupExitRequestStatus>('PENDING')
const exitRequestPaging = usePagination(10)

const myExitRequests = ref<GroupExitRequest[]>([])
const exitDialogVisible = ref(false)
const exitReason = ref('')
const exitSubmitting = ref(false)
const exitError = ref('')
/** 当前用户在本组的退出申请（最近一条），用于展示按钮状态 */
const myExitRequest = computed(
  () => myExitRequests.value.find((item) => item.groupId === groupId.value) ?? null,
)
const exitRequestPending = computed(() => myExitRequest.value?.status === 'PENDING')

const readStatusVisible = ref(false)
const readStatusLoading = ref(false)
const readStatusError = ref('')
const readStatusAnnouncement = ref<GroupAnnouncement | null>(null)
const readStatus = ref<AnnouncementReadStatus | null>(null)

const formVisible = ref(false)
const applicationVisible = ref(false)
const shareVisible = ref(false)
const paperOptions = ref<{ paperId: number; title: string }[]>([])
const paperOptionsLoading = ref(false)
const sharePaperId = ref<number | null>(null)
const shareNote = ref('')
const sharing = ref(false)
const shareError = ref('')

const announcementVisible = ref(false)
const editingAnnouncement = ref<GroupAnnouncement | null>(null)
const announcementTitle = ref('')
const announcementContent = ref('')
const announcementPinned = ref(false)
const announcementSaving = ref(false)
const announcementError = ref('')

const loadedTabs = ref<Record<string, boolean>>({})

function resolveErrorMessage(error: unknown, fallback: string): string {
  return isApiError(error) && error.message ? error.message : fallback
}

async function loadGroup(): Promise<void> {
  loading.value = true
  errorMessage.value = ''
  try {
    group.value = await fetchGroup(groupId.value)
  } catch (error) {
    group.value = null
    errorMessage.value = resolveErrorMessage(error, '小组详情加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

async function loadMembers(): Promise<void> {
  membersLoading.value = true
  membersError.value = ''
  try {
    members.value = await fetchGroupMembers(groupId.value)
    loadedTabs.value.members = true
  } catch (error) {
    members.value = []
    membersError.value = resolveErrorMessage(error, '成员列表加载失败，请稍后重试')
  } finally {
    membersLoading.value = false
  }
}

async function loadPapers(): Promise<void> {
  papersLoading.value = true
  papersError.value = ''
  try {
    const result = await fetchGroupPapers(groupId.value, {
      pageNum: paperPaging.pageNum.value,
      pageSize: paperPaging.pageSize.value,
    })
    papers.value = result.records
    paperPaging.applyPage(result)
    loadedTabs.value.papers = true
  } catch (error) {
    papers.value = []
    papersError.value = resolveErrorMessage(error, '共享文献加载失败，请稍后重试')
  } finally {
    papersLoading.value = false
  }
}

async function loadDiscussions(): Promise<void> {
  discussionsLoading.value = true
  discussionsError.value = ''
  try {
    discussions.value = await fetchGroupDiscussions(groupId.value)
    loadedTabs.value.discussions = true
  } catch (error) {
    discussions.value = []
    discussionsError.value = resolveErrorMessage(error, '讨论加载失败，请稍后重试')
  } finally {
    discussionsLoading.value = false
  }
}

async function loadAnnouncements(): Promise<void> {
  announcementsLoading.value = true
  announcementsError.value = ''
  try {
    announcements.value = await fetchGroupAnnouncements(groupId.value)
    loadedTabs.value.announcements = true
  } catch (error) {
    announcements.value = []
    announcementsError.value = resolveErrorMessage(error, '公告加载失败，请稍后重试')
  } finally {
    announcementsLoading.value = false
  }
}

async function loadApplications(): Promise<void> {
  applicationsLoading.value = true
  applicationsError.value = ''
  try {
    const result = await fetchGroupApplications(groupId.value, {
      status: applicationStatus.value,
      pageNum: applicationPaging.pageNum.value,
      pageSize: applicationPaging.pageSize.value,
    })
    applications.value = result.records
    applicationPaging.applyPage(result)
    loadedTabs.value.applications = true
  } catch (error) {
    applications.value = []
    applicationsError.value = resolveErrorMessage(error, '申请列表加载失败，请稍后重试')
  } finally {
    applicationsLoading.value = false
  }
}

async function loadExitRequests(): Promise<void> {
  exitRequestsLoading.value = true
  exitRequestsError.value = ''
  try {
    const result = await fetchGroupExitRequests(groupId.value, {
      status: exitRequestStatus.value,
      pageNum: exitRequestPaging.pageNum.value,
      pageSize: exitRequestPaging.pageSize.value,
    })
    exitRequests.value = result.records
    exitRequestPaging.applyPage(result)
    loadedTabs.value['exit-requests'] = true
  } catch (error) {
    exitRequests.value = []
    exitRequestsError.value = resolveErrorMessage(error, '退出申请加载失败，请稍后重试')
  } finally {
    exitRequestsLoading.value = false
  }
}

/** 「我的退出申请」只用于判断当前用户在本组是否已有待审/已驳回申请 */
async function loadMyExitRequests(): Promise<void> {
  try {
    const result = await fetchMyGroupExitRequests({ pageNum: 1, pageSize: 50 })
    myExitRequests.value = result.records
  } catch {
    myExitRequests.value = []
  }
}

/** 页签内容按需加载：非成员不请求成员内容，非导师不请求申请/退出申请列表 */
async function ensureTab(tab: TabName): Promise<void> {
  if (!isMember.value) {
    return
  }
  if ((tab === 'applications' || tab === 'exit-requests') && !canManage.value) {
    return
  }
  if (loadedTabs.value[tab]) {
    return
  }
  if (tab === 'members') {
    await loadMembers()
  } else if (tab === 'papers') {
    await loadPapers()
  } else if (tab === 'discussions') {
    await loadDiscussions()
  } else if (tab === 'announcements') {
    await loadAnnouncements()
  } else if (tab === 'applications') {
    await loadApplications()
  } else if (tab === 'exit-requests') {
    await loadExitRequests()
  }
}

watch(activeTab, (tab) => {
  void ensureTab(tab as TabName)
})

onMounted(async () => {
  await loadGroup()
  void loadMyExitRequests()
  await ensureTab(activeTab.value as TabName)
})

watch(groupId, async () => {
  loadedTabs.value = {}
  members.value = []
  papers.value = []
  discussions.value = []
  announcements.value = []
  applications.value = []
  exitRequests.value = []
  myExitRequests.value = []
  activeTab.value = 'overview'
  await loadGroup()
  void loadMyExitRequests()
})

function reloadGroupAndMembers(): void {
  void loadGroup()
  if (loadedTabs.value.members) {
    void loadMembers()
  }
}

function openEdit(): void {
  formVisible.value = true
}

async function handleDisband(): Promise<void> {
  const current = group.value
  if (!current) {
    return
  }
  try {
    await ElMessageBox.confirm(
      `解散后「${current.name}」将不再对小组成员可见，共享文献与讨论一并失效。确认解散吗？`,
      '解散小组',
      { type: 'warning', confirmButtonText: '解散', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    await deleteGroup(current.id)
    ElMessage.success('小组已解散')
    await router.push('/groups')
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '解散失败，请稍后重试'))
  }
}

async function handleRemoveMember(member: GroupMember): Promise<void> {
  try {
    await ElMessageBox.confirm(
      `确认将「${member.displayName}」移出小组吗？移除后该成员将无法查看组内内容。`,
      '移除成员',
      { type: 'warning', confirmButtonText: '移除', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    await removeGroupMember(groupId.value, member.userId)
    ElMessage.success('成员已移除')
    reloadGroupAndMembers()
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '移除失败，请稍后重试'))
  }
}

function handlePaperPageChange(value: number): void {
  if (value === paperPaging.pageNum.value) {
    return
  }
  paperPaging.pageNum.value = value
  loadedTabs.value.papers = false
  void loadPapers()
}

function handlePaperSizeChange(value: number): void {
  paperPaging.pageSize.value = value
  paperPaging.pageNum.value = 1
  loadedTabs.value.papers = false
  void loadPapers()
}

async function openShare(): Promise<void> {
  shareVisible.value = true
  sharePaperId.value = null
  shareNote.value = ''
  shareError.value = ''
  await loadPaperOptions('')
}

/** 文献选择器只展示当前用户可访问的文献，后端会再次校验 */
async function loadPaperOptions(keyword: string): Promise<void> {
  paperOptionsLoading.value = true
  try {
    const result = await fetchGlobalPapers({ keyword, pageNum: 1, pageSize: 20 })
    paperOptions.value = result.records.map((paper) => ({
      paperId: paper.id,
      title: paper.title,
    }))
  } catch {
    paperOptions.value = []
  } finally {
    paperOptionsLoading.value = false
  }
}

async function handleSharePaper(): Promise<void> {
  if (sharing.value) {
    return
  }
  if (sharePaperId.value === null) {
    shareError.value = '请选择要共享的文献'
    return
  }
  sharing.value = true
  shareError.value = ''
  try {
    await shareGroupPaper(groupId.value, {
      paperId: sharePaperId.value,
      note: shareNote.value.trim() ? shareNote.value.trim() : null,
    })
    ElMessage.success('已共享到小组')
    shareVisible.value = false
    loadedTabs.value.papers = false
    await loadPapers()
  } catch (error) {
    shareError.value = isApiError(error) ? error.message : '共享失败，请稍后重试'
  } finally {
    sharing.value = false
  }
}

async function handleRemovePaper(paper: GroupPaper): Promise<void> {
  try {
    await ElMessageBox.confirm(
      `确认撤销共享《${paper.paperTitle}》吗？撤销后小组内不再可见该文献。`,
      '撤销共享',
      { type: 'warning', confirmButtonText: '撤销', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    await removeGroupPaper(groupId.value, paper.id)
    ElMessage.success('已撤销共享')
    loadedTabs.value.papers = false
    await loadPapers()
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '撤销失败，请稍后重试'))
  }
}

async function handleCreateDiscussion(): Promise<void> {
  if (discussionSubmitting.value) {
    return
  }
  const content = discussionContent.value.trim()
  if (!content) {
    ElMessage.warning('请填写讨论内容')
    return
  }
  discussionSubmitting.value = true
  try {
    await createGroupDiscussion(groupId.value, {
      content,
      paperId: null,
      parentId: replyTo.value ? replyTo.value.id : null,
    })
    discussionContent.value = ''
    replyTo.value = null
    loadedTabs.value.discussions = false
    await loadDiscussions()
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '发送失败，请稍后重试'))
  } finally {
    discussionSubmitting.value = false
  }
}

function handleReply(discussion: GroupDiscussion): void {
  replyTo.value = discussion
}

async function handleDeleteDiscussion(discussion: GroupDiscussion): Promise<void> {
  try {
    await ElMessageBox.confirm('确认删除这条讨论吗？删除后不可恢复。', '删除讨论', {
      type: 'warning',
      confirmButtonText: '删除',
      cancelButtonText: '取消',
    })
  } catch {
    return
  }
  try {
    await deleteGroupDiscussion(groupId.value, discussion.id)
    ElMessage.success('讨论已删除')
    loadedTabs.value.discussions = false
    await loadDiscussions()
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '删除失败，请稍后重试'))
  }
}

function openAnnouncement(announcement: GroupAnnouncement | null): void {
  editingAnnouncement.value = announcement
  announcementTitle.value = announcement?.title ?? ''
  announcementContent.value = announcement?.content ?? ''
  announcementPinned.value = announcement?.pinned ?? false
  announcementError.value = ''
  announcementVisible.value = true
}

async function handleSaveAnnouncement(): Promise<void> {
  if (announcementSaving.value) {
    return
  }
  if (!announcementTitle.value.trim()) {
    announcementError.value = '请填写公告标题'
    return
  }
  if (!announcementContent.value.trim()) {
    announcementError.value = '请填写公告内容'
    return
  }
  const payload: GroupAnnouncementPayload = {
    title: announcementTitle.value.trim(),
    content: announcementContent.value.trim(),
    pinned: announcementPinned.value,
  }
  announcementSaving.value = true
  announcementError.value = ''
  try {
    const current = editingAnnouncement.value
    if (current) {
      await updateGroupAnnouncement(groupId.value, current.id, payload)
    } else {
      await createGroupAnnouncement(groupId.value, payload)
    }
    ElMessage.success(current ? '公告已更新' : '公告已发布')
    announcementVisible.value = false
    loadedTabs.value.announcements = false
    await loadAnnouncements()
  } catch (error) {
    announcementError.value = isApiError(error) ? error.message : '保存失败，请稍后重试'
  } finally {
    announcementSaving.value = false
  }
}

async function handleDeleteAnnouncement(announcement: GroupAnnouncement): Promise<void> {
  try {
    await ElMessageBox.confirm(
      `确认删除公告「${announcement.title}」吗？删除后成员不再看到该公告。`,
      '删除公告',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    await deleteGroupAnnouncement(groupId.value, announcement.id)
    ElMessage.success('公告已删除')
    loadedTabs.value.announcements = false
    await loadAnnouncements()
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '删除失败，请稍后重试'))
  }
}

function handleApplicationStatusChange(): void {
  applicationPaging.pageNum.value = 1
  loadedTabs.value.applications = false
  void loadApplications()
}

function handleApplicationPageChange(value: number): void {
  if (value === applicationPaging.pageNum.value) {
    return
  }
  applicationPaging.pageNum.value = value
  loadedTabs.value.applications = false
  void loadApplications()
}

async function handleApprove(application: GroupApplication): Promise<void> {
  try {
    await ElMessageBox.confirm(
      `确认通过「${application.name}」的加入申请吗？通过后将自动加入小组。`,
      '通过申请',
      { type: 'info', confirmButtonText: '通过', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    await approveGroupApplication(groupId.value, application.id)
    ElMessage.success('已通过申请')
    loadedTabs.value.applications = false
    await loadApplications()
    void loadGroup()
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '审核失败，请稍后重试'))
  }
}

async function handleReject(application: GroupApplication): Promise<void> {
  let reason = ''
  try {
    const result = await ElMessageBox.prompt('请填写驳回说明，将随通知发送给申请人', '驳回申请', {
      confirmButtonText: '驳回',
      cancelButtonText: '取消',
      inputPlaceholder: '例如：本次名额已满，欢迎下一轮再申请',
      inputValidator: (value: string) => (value && value.trim() ? true : '请填写驳回说明'),
    })
    reason = result.value.trim()
  } catch {
    return
  }
  try {
    await rejectGroupApplication(groupId.value, application.id, reason)
    ElMessage.success('已驳回申请')
    loadedTabs.value.applications = false
    await loadApplications()
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '审核失败，请稍后重试'))
  }
}

function statusLabel(status: GroupApplicationStatus): string {
  if (status === 'APPROVED') {
    return '已通过'
  }
  if (status === 'REJECTED') {
    return '已驳回'
  }
  return '待审核'
}

function statusTagType(status: GroupApplicationStatus): 'success' | 'danger' | 'warning' {
  if (status === 'APPROVED') {
    return 'success'
  }
  if (status === 'REJECTED') {
    return 'danger'
  }
  return 'warning'
}

function openExitDialog(): void {
  exitReason.value = ''
  exitError.value = ''
  exitDialogVisible.value = true
}

async function handleSubmitExitRequest(): Promise<void> {
  if (exitSubmitting.value) {
    return
  }
  exitSubmitting.value = true
  exitError.value = ''
  try {
    const reason = exitReason.value.trim()
    await submitGroupExitRequest(groupId.value, reason ? reason : null)
    ElMessage.success('退出申请已提交，等待导师审核')
    exitDialogVisible.value = false
    await loadMyExitRequests()
  } catch (error) {
    exitError.value = isApiError(error) ? error.message : '提交失败，请稍后重试'
  } finally {
    exitSubmitting.value = false
  }
}

function handleExitStatusChange(): void {
  exitRequestPaging.pageNum.value = 1
  loadedTabs.value['exit-requests'] = false
  void loadExitRequests()
}

function handleExitPageChange(value: number): void {
  if (value === exitRequestPaging.pageNum.value) {
    return
  }
  exitRequestPaging.pageNum.value = value
  loadedTabs.value['exit-requests'] = false
  void loadExitRequests()
}

async function handleApproveExit(request: GroupExitRequest): Promise<void> {
  try {
    await ElMessageBox.confirm(
      `通过后「${request.userName}」将立即退出小组，失去组内内容访问权限。确认通过吗？`,
      '通过退出申请',
      { type: 'warning', confirmButtonText: '通过', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    await approveGroupExitRequest(groupId.value, request.id)
    ElMessage.success('已通过退出申请')
    loadedTabs.value['exit-requests'] = false
    await loadExitRequests()
    void loadGroup()
    void loadMembers()
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '审核失败，请稍后重试'))
  }
}

async function handleRejectExit(request: GroupExitRequest): Promise<void> {
  let rejectReason = ''
  try {
    const result = await ElMessageBox.prompt('请填写驳回说明，将随通知发送给申请人', '驳回退出申请', {
      confirmButtonText: '驳回',
      cancelButtonText: '取消',
      inputPlaceholder: '例如：项目结题在即，建议结题后再退出',
      inputValidator: (value: string) => (value && value.trim() ? true : '请填写驳回说明'),
    })
    rejectReason = result.value.trim()
  } catch {
    return
  }
  try {
    await rejectGroupExitRequest(groupId.value, request.id, rejectReason)
    ElMessage.success('已驳回退出申请')
    loadedTabs.value['exit-requests'] = false
    await loadExitRequests()
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '审核失败，请稍后重试'))
  }
}

/** 标记公告已读：后端幂等，重复点击不报错 */
async function handleMarkAnnouncementRead(announcement: GroupAnnouncement): Promise<void> {
  try {
    await markGroupAnnouncementRead(groupId.value, announcement.id)
    loadedTabs.value.announcements = false
    await loadAnnouncements()
  } catch (error) {
    ElMessage.error(resolveErrorMessage(error, '标记已读失败，请稍后重试'))
  }
}

async function openReadStatus(announcement: GroupAnnouncement): Promise<void> {
  readStatusAnnouncement.value = announcement
  readStatus.value = null
  readStatusError.value = ''
  readStatusVisible.value = true
  readStatusLoading.value = true
  try {
    readStatus.value = await fetchGroupAnnouncementReadStatus(groupId.value, announcement.id)
  } catch (error) {
    readStatusError.value = resolveErrorMessage(error, '已读情况加载失败，请稍后重试')
  } finally {
    readStatusLoading.value = false
  }
}

function retryReadStatus(): void {
  if (readStatusAnnouncement.value) {
    void openReadStatus(readStatusAnnouncement.value)
  }
}

function handleSaved(): void {
  void loadGroup()
}

function handleApplied(): void {
  void loadGroup()
}
</script>

<template>
  <section class="group-detail">
    <StateWrapper :loading="loading" :error="errorMessage" @retry="loadGroup">
      <template #loading>
        <LoadingSkeleton :rows="8" />
      </template>
      <template #error>
        <ErrorState :message="errorMessage" @retry="loadGroup" />
      </template>

      <template v-if="group">
        <header class="page-header">
          <div class="page-header__main">
            <div class="page-header__title">
              <h2 class="page-title">{{ group.name }}</h2>
              <el-tag v-if="group.visibility === 'PRIVATE'" type="info" size="small">私密</el-tag>
              <el-tag v-else type="success" size="small">公开</el-tag>
              <el-tag v-if="group.myRole === 'MENTOR'" size="small">导师</el-tag>
              <el-tag v-else-if="group.myRole === 'LEADER'" size="small">组长</el-tag>
            </div>
            <p class="page-desc">
              导师：{{ group.mentorName || '未填写' }} · {{ group.memberCount }}/{{ group.maxMembers }} 人 ·
              {{ group.recruitStatus === 'OPEN' ? '招募中' : '已停止招募' }}
            </p>
          </div>
          <div class="page-header__actions">
            <el-tag v-if="exitRequestPending" type="warning" size="small">退出申请待审核</el-tag>
            <el-tag
              v-else-if="canExit && myExitRequest && myExitRequest.status === 'REJECTED'"
              type="danger"
              size="small"
              effect="plain"
            >
              退出申请已驳回
            </el-tag>
            <el-button v-if="canExit" :disabled="exitRequestPending" @click="openExitDialog">
              申请退出小组
            </el-button>
            <el-button
              v-if="canEdit"
              :type="primaryAction === 'edit' ? 'primary' : 'default'"
              @click="openEdit"
            >
              编辑资料
            </el-button>
            <el-button
              v-if="!isMember"
              :type="primaryAction === 'apply' ? 'primary' : 'default'"
              @click="applicationVisible = true"
            >
              申请加入
            </el-button>
            <el-button v-if="canManage" type="danger" plain @click="handleDisband">解散小组</el-button>
          </div>
        </header>

        <el-card shadow="never" class="detail-card">
          <el-tabs v-model="activeTab">
            <el-tab-pane label="概况" name="overview">
              <div class="overview">
                <p class="overview__text">{{ group.description || '该小组暂未填写简介。' }}</p>
                <div class="overview__grid">
                  <div class="overview__item">
                    <span class="overview__label">研究领域</span>
                    <span class="overview__value">{{ group.researchFields || '未填写' }}</span>
                  </div>
                  <div class="overview__item">
                    <span class="overview__label">招募人数</span>
                    <span class="overview__value">{{ group.recruitCount }} 人</span>
                  </div>
                  <div class="overview__item">
                    <span class="overview__label">创建时间</span>
                    <span class="overview__value">{{ formatDateTime(group.createdAt) }}</span>
                  </div>
                  <div class="overview__item">
                    <span class="overview__label">最近更新</span>
                    <span class="overview__value">{{ formatDateTime(group.updatedAt) }}</span>
                  </div>
                </div>
                <div v-if="group.keywords.length > 0" class="overview__tags">
                  <el-tag v-for="word in group.keywords" :key="word" size="small" type="info">
                    {{ word }}
                  </el-tag>
                </div>
                <div class="overview__section">
                  <h3 class="section-title">招募要求</h3>
                  <p class="overview__text">{{ group.recruitRequirements || '未填写' }}</p>
                </div>
                <div class="overview__section">
                  <h3 class="section-title">团队特色</h3>
                  <p class="overview__text">{{ group.teamFeatures || '未填写' }}</p>
                </div>
                <div class="overview__section">
                  <h3 class="section-title">已有成果</h3>
                  <p class="overview__text">{{ group.achievements || '未填写' }}</p>
                </div>
                <div class="overview__section">
                  <h3 class="section-title">导师简介</h3>
                  <p class="overview__text">{{ group.mentorIntro || '未填写' }}</p>
                </div>
              </div>
            </el-tab-pane>

            <el-tab-pane label="成员" name="members">
              <EmptyState
                v-if="!isMember"
                title="成员列表仅组内可见"
                description="申请加入并通过审核后即可查看小组成员"
              />
              <StateWrapper
                v-else
                :loading="membersLoading"
                :error="membersError"
                :empty="members.length === 0"
                @retry="loadMembers"
              >
                <template #loading>
                  <LoadingSkeleton :rows="4" />
                </template>
                <template #error>
                  <ErrorState :message="membersError" @retry="loadMembers" />
                </template>
                <template #empty>
                  <EmptyState title="暂无成员" description="通过加入申请后成员会出现在这里" />
                </template>
                <el-table :data="members" stripe>
                  <el-table-column prop="displayName" label="成员" min-width="160" />
                  <el-table-column label="组内角色" width="120">
                    <template #default="{ row }">
                      {{ row.memberRole === 'LEADER' ? '组长' : '成员' }}
                    </template>
                  </el-table-column>
                  <el-table-column label="加入时间" width="180">
                    <template #default="{ row }">
                      {{ row.joinedAt ? formatDateTime(row.joinedAt) : '未记录' }}
                    </template>
                  </el-table-column>
                  <el-table-column v-if="canManage" label="操作" width="120" fixed="right">
                    <template #default="{ row }">
                      <el-button
                        v-if="row.userId !== group.mentorId"
                        link
                        type="danger"
                        @click="handleRemoveMember(row)"
                      >
                        移除
                      </el-button>
                    </template>
                  </el-table-column>
                </el-table>
              </StateWrapper>
            </el-tab-pane>

            <el-tab-pane label="共享文献" name="papers">
              <EmptyState
                v-if="!isMember"
                title="共享文献仅组内可见"
                description="申请加入并通过审核后即可查看小组共享的文献"
              />
              <template v-else>
                <div class="tab-toolbar">
                  <el-button @click="openShare">共享文献</el-button>
                </div>
                <StateWrapper
                  :loading="papersLoading"
                  :error="papersError"
                  :empty="papers.length === 0"
                  @retry="loadPapers"
                >
                  <template #loading>
                    <LoadingSkeleton :rows="4" />
                  </template>
                  <template #error>
                    <ErrorState :message="papersError" @retry="loadPapers" />
                  </template>
                  <template #empty>
                    <EmptyState title="暂无共享文献" description="点击「共享文献」把可访问的文献推荐给组内成员" />
                  </template>
                  <el-table :data="papers" stripe>
                    <el-table-column prop="paperTitle" label="文献标题" min-width="240" show-overflow-tooltip />
                    <el-table-column prop="note" label="共享说明" min-width="180" show-overflow-tooltip>
                      <template #default="{ row }">{{ row.note || '无' }}</template>
                    </el-table-column>
                    <el-table-column prop="sharedByName" label="共享者" width="120" />
                    <el-table-column label="共享时间" width="180">
                      <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
                    </el-table-column>
                    <el-table-column label="操作" width="110" fixed="right">
                      <template #default="{ row }">
                        <el-button
                          v-if="canManage || row.sharedBy === currentUserId"
                          link
                          type="danger"
                          @click="handleRemovePaper(row)"
                        >
                          撤销
                        </el-button>
                      </template>
                    </el-table-column>
                  </el-table>
                </StateWrapper>
                <div v-if="paperPaging.total.value > 0" class="pager">
                  <el-pagination
                    :current-page="paperPaging.pageNum.value"
                    :page-size="paperPaging.pageSize.value"
                    :total="paperPaging.total.value"
                    :page-sizes="[10, 20, 50]"
                    layout="total, sizes, prev, pager, next"
                    background
                    @current-change="handlePaperPageChange"
                    @size-change="handlePaperSizeChange"
                  />
                </div>
              </template>
            </el-tab-pane>

            <el-tab-pane label="讨论" name="discussions">
              <EmptyState
                v-if="!isMember"
                title="讨论区仅组内可见"
                description="申请加入并通过审核后即可参与小组讨论"
              />
              <template v-else>
                <div class="discussion-editor">
                  <el-input
                    v-model="discussionContent"
                    type="textarea"
                    :rows="3"
                    placeholder="分享读文献的疑问、实验进展或合作想法"
                  />
                  <div class="discussion-editor__foot">
                    <span v-if="replyTo" class="discussion-editor__reply">
                      正在回复 {{ replyTo.userName }}
                      <el-button link type="primary" @click="replyTo = null">取消回复</el-button>
                    </span>
                    <el-button :loading="discussionSubmitting" @click="handleCreateDiscussion">
                      发布
                    </el-button>
                  </div>
                </div>
                <StateWrapper
                  :loading="discussionsLoading"
                  :error="discussionsError"
                  :empty="discussions.length === 0"
                  @retry="loadDiscussions"
                >
                  <template #loading>
                    <LoadingSkeleton :rows="4" />
                  </template>
                  <template #error>
                    <ErrorState :message="discussionsError" @retry="loadDiscussions" />
                  </template>
                  <template #empty>
                    <EmptyState title="还没有讨论" description="发起第一条讨论，把组内的想法沉淀下来" />
                  </template>
                  <ul class="discussion-list">
                    <li v-for="item in discussions" :key="item.id" class="discussion-item">
                      <div class="discussion-item__head">
                        <span class="discussion-item__author">{{ item.userName }}</span>
                        <span class="discussion-item__time">{{ formatDateTime(item.createdAt) }}</span>
                        <el-tag v-if="item.parentId" size="small" type="info">回复</el-tag>
                      </div>
                      <p class="discussion-item__content">{{ item.content }}</p>
                      <div class="discussion-item__actions">
                        <el-button link type="primary" @click="handleReply(item)">回复</el-button>
                        <el-button
                          v-if="canManage || item.userId === currentUserId"
                          link
                          type="danger"
                          @click="handleDeleteDiscussion(item)"
                        >
                          删除
                        </el-button>
                      </div>
                    </li>
                  </ul>
                </StateWrapper>
              </template>
            </el-tab-pane>

            <el-tab-pane label="公告" name="announcements">
              <EmptyState
                v-if="!isMember"
                title="公告仅组内可见"
                description="申请加入并通过审核后即可查看小组公告"
              />
              <template v-else>
                <div v-if="canManage" class="tab-toolbar">
                  <el-button @click="openAnnouncement(null)">发布公告</el-button>
                </div>
                <StateWrapper
                  :loading="announcementsLoading"
                  :error="announcementsError"
                  :empty="announcements.length === 0"
                  @retry="loadAnnouncements"
                >
                  <template #loading>
                    <LoadingSkeleton :rows="4" />
                  </template>
                  <template #error>
                    <ErrorState :message="announcementsError" @retry="loadAnnouncements" />
                  </template>
                  <template #empty>
                    <EmptyState title="暂无公告" description="导师发布的公告会展示在这里" />
                  </template>
                  <ul class="announcement-list">
                    <li v-for="item in announcements" :key="item.id" class="announcement-item">
                      <div class="announcement-item__head">
                        <h3 class="announcement-item__title">
                          <el-tag v-if="item.pinned" size="small">置顶</el-tag>
                          {{ item.title }}
                          <el-tag v-if="!canManage" :type="item.readByMe ? 'success' : 'info'" size="small">
                            {{ item.readByMe ? '已读' : '未读' }}
                          </el-tag>
                        </h3>
                        <span class="announcement-item__time">
                          {{ item.publishedByName }} · {{ formatDateTime(item.createdAt) }}
                          <template v-if="canManage"> · 已读 {{ item.readCount }} 人</template>
                        </span>
                      </div>
                      <p class="announcement-item__content">{{ item.content }}</p>
                      <div v-if="canManage || !item.readByMe" class="announcement-item__actions">
                        <el-button
                          v-if="!canManage && !item.readByMe"
                          link
                          type="primary"
                          @click="handleMarkAnnouncementRead(item)"
                        >
                          标记已读
                        </el-button>
                        <template v-if="canManage">
                          <el-button link type="primary" @click="openReadStatus(item)">已读情况</el-button>
                          <el-button link type="primary" @click="openAnnouncement(item)">编辑</el-button>
                          <el-button link type="danger" @click="handleDeleteAnnouncement(item)">删除</el-button>
                        </template>
                      </div>
                    </li>
                  </ul>
                </StateWrapper>
              </template>
            </el-tab-pane>

            <el-tab-pane v-if="canManage" label="申请审核" name="applications">
              <div class="tab-toolbar">
                <el-select
                  v-model="applicationStatus"
                  class="toolbar-status"
                  @change="handleApplicationStatusChange"
                >
                  <el-option label="待审核" value="PENDING" />
                  <el-option label="已通过" value="APPROVED" />
                  <el-option label="已驳回" value="REJECTED" />
                </el-select>
                <span class="tab-hint">通过后申请人自动成为小组成员，并收到站内通知</span>
              </div>
              <StateWrapper
                :loading="applicationsLoading"
                :error="applicationsError"
                :empty="applications.length === 0"
                @retry="loadApplications"
              >
                <template #loading>
                  <LoadingSkeleton :rows="4" />
                </template>
                <template #error>
                  <ErrorState :message="applicationsError" @retry="loadApplications" />
                </template>
                <template #empty>
                  <EmptyState title="暂无申请" description="学生提交加入申请后会出现在这里" />
                </template>
                <el-table :data="applications" stripe>
                  <el-table-column prop="name" label="申请人" width="120" />
                  <el-table-column prop="major" label="专业" min-width="140" show-overflow-tooltip>
                    <template #default="{ row }">{{ row.major || '未填写' }}</template>
                  </el-table-column>
                  <el-table-column prop="grade" label="年级" width="100">
                    <template #default="{ row }">{{ row.grade || '未填写' }}</template>
                  </el-table-column>
                  <el-table-column label="研究兴趣" min-width="180" show-overflow-tooltip>
                    <template #default="{ row }">{{ row.interests || '未填写' }}</template>
                  </el-table-column>
                  <el-table-column label="状态" width="100">
                    <template #default="{ row }">
                      <el-tag :type="statusTagType(row.status)" size="small">
                        {{ statusLabel(row.status) }}
                      </el-tag>
                    </template>
                  </el-table-column>
                  <el-table-column label="提交时间" width="180">
                    <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
                  </el-table-column>
                  <el-table-column label="操作" width="150" fixed="right">
                    <template #default="{ row }">
                      <template v-if="row.status === 'PENDING'">
                        <el-button link type="primary" @click="handleApprove(row)">通过</el-button>
                        <el-button link type="danger" @click="handleReject(row)">驳回</el-button>
                      </template>
                      <span v-else class="tab-hint">{{ row.rejectReason || '已处理' }}</span>
                    </template>
                  </el-table-column>
                </el-table>
              </StateWrapper>
              <div v-if="applicationPaging.total.value > 0" class="pager">
                <el-pagination
                  :current-page="applicationPaging.pageNum.value"
                  :page-size="applicationPaging.pageSize.value"
                  :total="applicationPaging.total.value"
                  layout="total, prev, pager, next"
                  background
                  @current-change="handleApplicationPageChange"
                />
              </div>
            </el-tab-pane>

            <el-tab-pane v-if="canManage" label="退出申请" name="exit-requests">
              <div class="tab-toolbar">
                <el-select
                  v-model="exitRequestStatus"
                  class="toolbar-status"
                  @change="handleExitStatusChange"
                >
                  <el-option label="待审核" value="PENDING" />
                  <el-option label="已通过" value="APPROVED" />
                  <el-option label="已驳回" value="REJECTED" />
                </el-select>
                <span class="tab-hint">通过后该成员立即退出小组并收到站内通知</span>
              </div>
              <StateWrapper
                :loading="exitRequestsLoading"
                :error="exitRequestsError"
                :empty="exitRequests.length === 0"
                @retry="loadExitRequests"
              >
                <template #loading>
                  <LoadingSkeleton :rows="4" />
                </template>
                <template #error>
                  <ErrorState :message="exitRequestsError" @retry="loadExitRequests" />
                </template>
                <template #empty>
                  <EmptyState title="暂无退出申请" description="成员提交退出申请后会出现在这里" />
                </template>
                <el-table :data="exitRequests" stripe>
                  <el-table-column prop="userName" label="申请人" width="140" />
                  <el-table-column label="退出理由" min-width="220" show-overflow-tooltip>
                    <template #default="{ row }">{{ row.reason || '未填写' }}</template>
                  </el-table-column>
                  <el-table-column label="状态" width="100">
                    <template #default="{ row }">
                      <el-tag :type="statusTagType(row.status)" size="small">
                        {{ statusLabel(row.status) }}
                      </el-tag>
                    </template>
                  </el-table-column>
                  <el-table-column label="提交时间" width="180">
                    <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
                  </el-table-column>
                  <el-table-column label="操作" width="150" fixed="right">
                    <template #default="{ row }">
                      <template v-if="row.status === 'PENDING'">
                        <el-button link type="primary" @click="handleApproveExit(row)">通过</el-button>
                        <el-button link type="danger" @click="handleRejectExit(row)">驳回</el-button>
                      </template>
                      <span v-else class="tab-hint">{{ row.rejectReason || '已处理' }}</span>
                    </template>
                  </el-table-column>
                </el-table>
              </StateWrapper>
              <div v-if="exitRequestPaging.total.value > 0" class="pager">
                <el-pagination
                  :current-page="exitRequestPaging.pageNum.value"
                  :page-size="exitRequestPaging.pageSize.value"
                  :total="exitRequestPaging.total.value"
                  layout="total, prev, pager, next"
                  background
                  @current-change="handleExitPageChange"
                />
              </div>
            </el-tab-pane>
          </el-tabs>
        </el-card>
      </template>
    </StateWrapper>

    <GroupFormDialog v-model:visible="formVisible" :group="group" @saved="handleSaved" />
    <GroupApplicationDialog
      v-model:visible="applicationVisible"
      :group="group"
      @submitted="handleApplied"
    />

    <el-dialog v-model="shareVisible" title="共享文献到小组" width="560px" :close-on-click-modal="false">
      <el-alert
        v-if="shareError"
        class="form-alert"
        :title="shareError"
        type="error"
        :closable="false"
        show-icon
      />
      <el-form label-position="top">
        <el-form-item label="选择文献" required>
          <el-select
            v-model="sharePaperId"
            class="full-width"
            filterable
            remote
            clearable
            :remote-method="loadPaperOptions"
            :loading="paperOptionsLoading"
            placeholder="输入标题关键字搜索你有权限的文献"
          >
            <el-option
              v-for="option in paperOptions"
              :key="option.paperId"
              :label="option.title"
              :value="option.paperId"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="共享说明">
          <el-input
            v-model="shareNote"
            type="textarea"
            :rows="3"
            :maxlength="500"
            show-word-limit
            placeholder="可选，说明推荐理由或阅读重点"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="shareVisible = false">取消</el-button>
        <el-button type="primary" :loading="sharing" @click="handleSharePaper">共享</el-button>
      </template>
    </el-dialog>

    <el-dialog
      v-model="announcementVisible"
      :title="editingAnnouncement ? '编辑公告' : '发布公告'"
      width="640px"
      :close-on-click-modal="false"
    >
      <el-alert
        v-if="announcementError"
        class="form-alert"
        :title="announcementError"
        type="error"
        :closable="false"
        show-icon
      />
      <el-form label-position="top">
        <el-form-item label="公告标题" required>
          <el-input
            v-model="announcementTitle"
            :maxlength="255"
            show-word-limit
            placeholder="例如：本周组会安排"
          />
        </el-form-item>
        <el-form-item label="公告内容" required>
          <el-input v-model="announcementContent" type="textarea" :rows="6" placeholder="写清时间、地点与需要准备的材料" />
        </el-form-item>
        <el-form-item label="置顶">
          <el-switch v-model="announcementPinned" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="announcementVisible = false">取消</el-button>
        <el-button type="primary" :loading="announcementSaving" @click="handleSaveAnnouncement">
          保存
        </el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="exitDialogVisible" title="申请退出小组" width="520px" :close-on-click-modal="false">
      <el-alert
        v-if="exitError"
        class="form-alert"
        :title="exitError"
        type="error"
        :closable="false"
        show-icon
      />
      <p class="dialog-hint">提交后需导师审核，通过后你将立即退出小组并失去组内内容访问权限。</p>
      <el-form label-position="top">
        <el-form-item label="退出理由">
          <el-input
            v-model="exitReason"
            type="textarea"
            :rows="4"
            :maxlength="500"
            show-word-limit
            placeholder="可选，向导师说明退出原因"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="exitDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="exitSubmitting" @click="handleSubmitExitRequest">
          提交申请
        </el-button>
      </template>
    </el-dialog>

    <el-dialog
      v-model="readStatusVisible"
      :title="`已读情况 · ${readStatusAnnouncement?.title ?? ''}`"
      width="560px"
    >
      <StateWrapper :loading="readStatusLoading" :error="readStatusError" @retry="retryReadStatus">
        <template #loading>
          <LoadingSkeleton :rows="3" />
        </template>
        <template #error>
          <ErrorState :message="readStatusError" @retry="retryReadStatus" />
        </template>
        <div v-if="readStatus" class="read-status">
          <p class="read-status__summary">
            已读 {{ readStatus.readCount }} 人 · 未读 {{ readStatus.unreadCount }} 人 · 成员共
            {{ readStatus.totalMembers }} 人
          </p>
          <EmptyState
            v-if="readStatus.readers.length === 0"
            title="还没有成员标记已读"
            description="成员在公告上点击「标记已读」后会记录在这里"
          />
          <ul v-else class="read-status__list">
            <li v-for="reader in readStatus.readers" :key="reader.userId" class="read-status__item">
              <span>{{ reader.displayName }}</span>
              <span class="read-status__time">{{ formatDateTime(reader.readAt) }}</span>
            </li>
          </ul>
        </div>
      </StateWrapper>
    </el-dialog>
  </section>
</template>

<style scoped>
.page-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-4);
  margin-bottom: var(--space-5);
}

.page-header__main {
  min-width: 0;
}

.page-header__title {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.page-header__actions {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  flex-shrink: 0;
}

.page-title {
  margin: 0;
  font-size: var(--font-size-xl);
  color: var(--color-text-primary);
}

.page-desc {
  margin: var(--space-1) 0 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.detail-card {
  border-radius: var(--radius-lg);
}

.overview {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
}

.overview__text {
  margin: 0;
  font-size: var(--font-size-sm);
  line-height: var(--line-height-base);
  color: var(--color-text-secondary);
  white-space: pre-wrap;
}

.overview__grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(220px, 1fr));
  gap: var(--space-3);
}

.overview__item {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  padding: var(--space-3);
  background-color: var(--color-bg-subtle);
  border-radius: var(--radius-md);
}

.overview__label {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.overview__value {
  font-size: var(--font-size-sm);
  color: var(--color-text-primary);
}

.overview__tags {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-1);
}

.overview__section {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
}

.section-title {
  margin: 0;
  font-size: var(--font-size-base);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.tab-toolbar {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  margin-bottom: var(--space-3);
}

.toolbar-status {
  width: 160px;
}

.tab-hint {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.discussion-editor {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  margin-bottom: var(--space-4);
}

.discussion-editor__foot {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: var(--space-3);
}

.discussion-editor__reply {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.discussion-list,
.announcement-list {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  margin: 0;
  padding: 0;
  list-style: none;
}

.discussion-item,
.announcement-item {
  padding: var(--space-3) var(--space-4);
  background-color: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.discussion-item__head,
.announcement-item__head {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  margin-bottom: var(--space-2);
}

.discussion-item__author {
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.discussion-item__time,
.announcement-item__time {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.discussion-item__content,
.announcement-item__content {
  margin: 0;
  font-size: var(--font-size-sm);
  line-height: var(--line-height-base);
  color: var(--color-text-secondary);
  white-space: pre-wrap;
}

.discussion-item__actions,
.announcement-item__actions {
  display: flex;
  justify-content: flex-end;
  gap: var(--space-2);
  margin-top: var(--space-2);
}

.announcement-item__title {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  margin: 0;
  font-size: var(--font-size-base);
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: var(--space-3);
}

.full-width {
  width: 100%;
}

.form-alert {
  margin-bottom: var(--space-4);
}

.dialog-hint {
  margin: 0 0 var(--space-3);
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.read-status {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.read-status__summary {
  margin: 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
}

.read-status__list {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  max-height: 320px;
  margin: 0;
  padding: 0;
  overflow-y: auto;
  list-style: none;
}

.read-status__item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: var(--space-2) var(--space-3);
  font-size: var(--font-size-sm);
  color: var(--color-text-primary);
  background-color: var(--color-bg-subtle);
  border-radius: var(--radius-md);
}

.read-status__time {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}
</style>
