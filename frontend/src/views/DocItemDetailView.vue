<template>
  <div class="doc-detail-page">
    <div class="detail-header">
      <div>
        <el-button link type="primary" @click="router.push(`/${moduleBase}/${deptId}?restore=1`)">返回文件菜单</el-button>
        <h2>{{ item?.itemName || '文件详情' }}</h2>
        <p v-if="item" class="detail-meta">{{ [item.sectionDeptName, item.categoryName, item.docYear, '文件'].filter(Boolean).join(' / ') }}</p>
      </div>
      <el-button v-if="canManageFile && !primaryAttachment" type="primary" @click="attachmentUploadOpen = true">上传文件</el-button>
    </div>

    <section v-if="item?.contentHtml" class="detail-content">
      <div class="section-heading"><h3>文件内容</h3></div>
      <div class="rich-content" v-html="item.contentHtml"></div>
    </section>

    <section class="detail-content">
      <div class="section-heading preview-heading">
        <h3>文件预览</h3>
        <el-button v-if="primaryAttachment" type="primary" plain @click="downloadAttachment(primaryAttachment)">下载文件</el-button>
      </div>
      <div v-if="primaryAttachment" class="preview-paper">
        <iframe v-if="inlinePreviewKind === 'PDF' && inlinePreviewUrl" class="preview-content" :src="inlinePreviewUrl" title="PDF 文件预览"></iframe>
        <img v-else-if="inlinePreviewKind === 'IMAGE' && inlinePreviewUrl" class="preview-content image-preview" :src="inlinePreviewUrl" alt="image preview" />
        <div v-else-if="inlinePreviewKind === 'ONLYOFFICE'" id="onlyoffice-inline-preview-host" class="preview-content"></div>
        <div v-else class="preview-placeholder"><p>{{ inlinePreviewMessage }}</p></div>
      </div>
      <el-empty v-else description="暂无文件" />
    </section>

    <el-dialog v-model="attachmentUploadOpen" title="上传文件" width="720px" @closed="resetAttachmentUpload">
      <div v-if="selectedAttachmentFile" class="selected-upload-card">
        <span>待上传：{{ selectedAttachmentFile.name }}</span>
        <el-button link type="danger" @click="resetAttachmentUpload">移除</el-button>
      </div>
      <el-upload
        v-else
        ref="attachmentUploadRef"
        class="attachment-upload"
        drag
        :auto-upload="false"
        :limit="1"
        :on-change="onAttachmentFileChange"
        :on-remove="onAttachmentFileChange"
        :on-exceed="() => ElMessage.warning('一次只能上传一个文件')"
      >
        <div>拖拽文件到此处，或点击选择文件</div>
      </el-upload>
      <div class="upload-actions">
        <el-button type="primary" :loading="uploading" @click="submitAttachments">上传文件</el-button>
      </div>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ElMessage, type UploadFile, type UploadFiles, type UploadRawFile } from 'element-plus'
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { apiGet, http } from '../api/http'
import { useAuthStore } from '../stores/auth'

interface DocItemAttachment {
  id: number
  originalFileName: string
  extension?: string
}

interface DocItem {
  id: number
  itemName: string
  contentHtml?: string
  categoryName?: string
  sectionDeptName?: string
  docYear?: number
  issuedAttachments?: DocItemAttachment[]
}

interface AttachmentPreview {
  previewType: 'PDF' | 'IMAGE' | 'ONLYOFFICE' | 'UNCONFIGURED' | 'UNSUPPORTED'
  fileType: string
  title: string
  url?: string
  documentServerUrl?: string
  message?: string
}

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const deptId = computed(() => Number(route.params.deptId))
const itemId = computed(() => Number(route.params.itemId))
const moduleBase = computed(() => route.path.startsWith('/rules') ? 'rules' : 'internal')
const item = ref<DocItem>()
const attachmentUploadOpen = ref(false)
const attachmentFiles = ref<UploadRawFile[]>([])
const attachmentUploadRef = ref<any>()
const uploading = ref(false)
const inlinePreviewKind = ref<'PDF' | 'IMAGE' | 'ONLYOFFICE' | 'MESSAGE'>('MESSAGE')
const inlinePreviewUrl = ref('')
const inlinePreviewMessage = ref('暂无可预览文件')

const primaryAttachment = computed(() => item.value?.issuedAttachments?.[0])
const selectedAttachmentFile = computed(() => attachmentFiles.value[0])
const canManageFile = computed(() =>
  auth.user?.identityType === 'SUPER_ADMIN'
  || auth.user?.identityType === 'SECTION_USER'
  || (auth.user?.identityType === 'WORKSHOP_USER' && moduleBase.value === 'internal')
)

async function load() {
  resetAttachmentUpload()
  destroyOfficePreview()
  inlinePreviewKind.value = 'MESSAGE'
  inlinePreviewUrl.value = ''
  inlinePreviewMessage.value = '正在加载预览'
  item.value = await apiGet<DocItem>(`/doc-items/${itemId.value}`)
  await loadPrimaryPreview()
}

function onAttachmentFileChange(_file: UploadFile, files: UploadFiles) {
  attachmentFiles.value = files.slice(0, 1)
    .map((file) => file.raw)
    .filter((file): file is UploadRawFile => Boolean(file))
}

async function submitAttachments() {
  if (!selectedAttachmentFile.value) {
    ElMessage.warning('请选择文件')
    return
  }
  uploading.value = true
  try {
    const form = new FormData()
    form.append('files', selectedAttachmentFile.value)
    await http.post(`/doc-items/${itemId.value}/body-attachments`, form)
    ElMessage.success('上传成功')
    attachmentUploadOpen.value = false
    await load()
  } finally {
    uploading.value = false
  }
}

function resetAttachmentUpload() {
  attachmentFiles.value = []
  attachmentUploadRef.value?.clearFiles()
}

async function downloadAttachment(attachment: DocItemAttachment) {
  const response = await http.get(`/doc-item-attachments/${attachment.id}/download`, { responseType: 'blob' })
  downloadBlob(response.data, attachment.originalFileName || '文件')
}

async function loadPrimaryPreview() {
  const attachment = primaryAttachment.value
  if (!attachment) {
    inlinePreviewKind.value = 'MESSAGE'
    inlinePreviewUrl.value = ''
    inlinePreviewMessage.value = '暂无可预览文件'
    return
  }
  const preview = await apiGet<AttachmentPreview>(`/doc-item-attachments/${attachment.id}/preview`)
  if ((preview.previewType === 'PDF' || preview.previewType === 'IMAGE') && preview.url) {
    inlinePreviewKind.value = preview.previewType
    inlinePreviewUrl.value = new URL(preview.url, window.location.origin).toString()
    inlinePreviewMessage.value = ''
    return
  }
  if (preview.previewType === 'ONLYOFFICE' && preview.documentServerUrl && preview.url) {
    inlinePreviewKind.value = 'ONLYOFFICE'
    inlinePreviewUrl.value = ''
    inlinePreviewMessage.value = ''
    await openOfficePreview(preview, attachment)
    return
  }
  inlinePreviewKind.value = 'MESSAGE'
  inlinePreviewUrl.value = ''
  inlinePreviewMessage.value = preview.previewType === 'UNCONFIGURED'
    ? '本地预览服务未启动，请确认 Docker 和 OnlyOffice 已运行'
    : preview.message || '该格式暂不支持在线预览'
}

async function openOfficePreview(preview: AttachmentPreview, attachment: DocItemAttachment) {
  if (!preview.documentServerUrl || !preview.url) return
  try {
    await loadOnlyOfficeScript(preview.documentServerUrl)
  } catch {
    inlinePreviewKind.value = 'MESSAGE'
    inlinePreviewMessage.value = '本地预览服务未启动，请确认 Docker 和 OnlyOffice 已运行'
    return
  }
  setTimeout(() => {
    destroyOfficePreview()
    const DocsAPI = (window as any).DocsAPI
    if (!DocsAPI?.DocEditor) {
      inlinePreviewKind.value = 'MESSAGE'
      inlinePreviewMessage.value = '本地预览服务未启动，请确认 Docker 和 OnlyOffice 已运行'
      return
    }
    ;(window as any).__docEditor = new DocsAPI.DocEditor('onlyoffice-inline-preview-host', {
      document: {
        fileType: (attachment.extension || preview.fileType || '').toLowerCase(),
        key: `${attachment.id}-${Date.now()}`,
        title: preview.title || attachment.originalFileName,
        url: onlyOfficeFileUrl(preview.url as string)
      },
      documentType: onlyOfficeDocumentType(attachment.extension || preview.fileType),
      editorConfig: { lang: 'zh-CN', mode: 'view' },
      height: '100%',
      width: '100%'
    })
  }, 0)
}

function onlyOfficeFileUrl(downloadUrl: string) {
  const isLocalHost = ['localhost', '127.0.0.1'].includes(window.location.hostname)
  const defaultBase = isLocalHost ? 'http://host.docker.internal:8010' : window.location.origin
  return new URL(downloadUrl, import.meta.env.VITE_ONLYOFFICE_FILE_BASE || defaultBase).toString()
}

function loadOnlyOfficeScript(documentServerUrl: string) {
  const scriptUrl = `${documentServerUrl.replace(/\/$/, '')}/web-apps/apps/api/documents/api.js`
  const existing = Array.from(document.scripts).find((script) => script.src === scriptUrl)
  if (existing) return Promise.resolve()
  return new Promise<void>((resolve, reject) => {
    const script = document.createElement('script')
    script.src = scriptUrl
    script.onload = () => resolve()
    script.onerror = () => reject(new Error('OnlyOffice 预览服务加载失败'))
    document.head.appendChild(script)
  })
}

function onlyOfficeDocumentType(extension?: string) {
  const normalized = (extension || '').toLowerCase()
  if (['xls', 'xlsx'].includes(normalized)) return 'cell'
  if (['ppt', 'pptx'].includes(normalized)) return 'slide'
  return 'word'
}

function destroyOfficePreview() {
  const editor = (window as any).__docEditor
  if (editor?.destroyEditor) editor.destroyEditor()
  ;(window as any).__docEditor = undefined
}

function downloadBlob(data: BlobPart, filename: string) {
  const url = URL.createObjectURL(new Blob([data]))
  const link = document.createElement('a')
  link.href = url
  link.download = filename
  document.body.appendChild(link)
  link.click()
  document.body.removeChild(link)
  URL.revokeObjectURL(url)
}

onMounted(load)
watch(() => [route.path, route.params.itemId], load)
</script>

<style scoped>
.doc-detail-page { display: flex; flex-direction: column; gap: 14px; }
.detail-header { display: flex; align-items: flex-start; justify-content: space-between; gap: 16px; }
.detail-header h2 { margin: 8px 0 0; }
.detail-meta { margin: 8px 0 0; color: #637083; }
.detail-content { padding: 18px; background: #fff; border: 1px solid var(--line); border-radius: 6px; }
.section-heading { margin-bottom: 14px; }
.section-heading h3 { margin: 0; font-size: 16px; }
.preview-heading { display: flex; align-items: center; justify-content: space-between; gap: 12px; }
.rich-content { min-height: 120px; color: #1f2d3d; line-height: 1.8; word-break: break-word; }
.rich-content :deep(img) { max-width: 100%; height: auto; }
.rich-content :deep(table) { width: 100%; border-collapse: collapse; }
.rich-content :deep(th), .rich-content :deep(td) { padding: 8px 10px; border: 1px solid var(--line); }
.preview-paper { width: min(100%, 880px); aspect-ratio: 210 / 297; margin: 0 auto; overflow: hidden; background: #fff; border: 1px solid #d8e0ea; box-shadow: 0 18px 42px rgba(31, 45, 61, 0.14); }
.preview-content { width: 100%; height: 100%; border: 0; }
.image-preview { display: block; object-fit: contain; background: #f6f8fb; }
.preview-placeholder { height: 100%; padding: 28px; display: flex; align-items: center; justify-content: center; color: #637083; text-align: center; }
.attachment-upload, .attachment-upload :deep(.el-upload), .attachment-upload :deep(.el-upload-dragger) { width: 100%; }
.upload-actions { display: flex; justify-content: flex-end; margin-top: 12px; }
.selected-upload-card { min-height: 46px; padding: 10px 12px; display: flex; align-items: center; justify-content: space-between; gap: 12px; color: #1f2d3d; background: #f8fafc; border: 1px solid var(--line); border-radius: 6px; }
@media (max-width: 900px) { .detail-header { flex-direction: column; } }
</style>
