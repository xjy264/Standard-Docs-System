import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import test from 'node:test'
import assert from 'node:assert/strict'

const orgFilesView = readFileSync(resolve('src/views/OrgFilesView.vue'), 'utf8')
const detailView = readFileSync(resolve('src/views/DocItemDetailView.vue'), 'utf8')
const recycleBinView = readFileSync(resolve('src/views/DocRecycleBinView.vue'), 'utf8')
const routerSource = readFileSync(resolve('src/router/index.ts'), 'utf8')

test('document tree uses identity type and optional exclusive workshop editor', () => {
  assert.match(orgFilesView, /identityType\s*===\s*'SECTION_USER'/)
  assert.match(orgFilesView, /identityType\s*===\s*'WORKSHOP_USER'/)
  assert.match(orgFilesView, /nodeForm\.workshopDeptId/)
  assert.match(orgFilesView, /指定车间编辑/)
  assert.match(orgFilesView, /<el-checkbox\s+v-model="assignWorkshopEditor"/)
  assert.match(orgFilesView, /v-if="assignWorkshopEditor"/)
  assert.doesNotMatch(orgFilesView, /仅科室可见/)
  assert.doesNotMatch(orgFilesView, /指定一个车间/)
  assert.doesNotMatch(orgFilesView, /submissionCount/)
  assert.doesNotMatch(orgFilesView, /workshopUploadEnabled/)
  assert.doesNotMatch(orgFilesView, /visibleWorkshopIds/)
  const manageNodeBody = orgFilesView.match(/function canManageNode\(node: DocNode\) \{([\s\S]*?)\n\}/)?.[1] ?? ''
  assert.match(manageNodeBody, /effectiveWorkshopDeptId\(node\)/)
})

test('file detail exposes only ordinary file attachment operations', () => {
  assert.match(detailView, /identityType\s*===\s*'WORKSHOP_USER'/)
  assert.match(detailView, /\/doc-item-attachments\/\$\{attachment\.id\}\/download/)
  assert.match(detailView, /\/doc-items\/\$\{itemId\.value\}\/body-attachments/)
  assert.doesNotMatch(detailView, /\/submissions/)
  assert.doesNotMatch(detailView, /my-submission/)
  assert.doesNotMatch(detailView, /doc-attachments/)
  assert.doesNotMatch(detailView, /businessType/)
  assert.doesNotMatch(detailView, /requirements/)
})

test('workshop users have no recycle-bin entry or direct route', () => {
  assert.doesNotMatch(recycleBinView, /submissionCount/)
  assert.match(routerSource, /identityType\s*===\s*'WORKSHOP_USER'/)
  assert.match(routerSource, /includes\(to\.name as string\)/)
})
