<template>
  <div class="dept-management">
    <div class="page-title">
      <div>
        <h2>组织管理</h2>
        <p class="page-subtitle">组织类型决定普通用户的科室或车间身份</p>
      </div>
    </div>

    <section class="section org-group">
      <div class="group-header">
        <div>
          <h3>科室</h3>
          <p>科室用户可维护全部内业资料和规章制度</p>
        </div>
        <el-button type="primary" @click="openCreate('SECTION')">新增科室</el-button>
      </div>
      <el-table :data="sectionRows" stripe>
        <el-table-column prop="deptName" label="科室名称" min-width="240" />
        <el-table-column prop="deptCode" label="组织编码" min-width="180" />
        <el-table-column prop="userCount" label="直属用户" width="120" />
        <el-table-column prop="sortOrder" label="排序" width="100" />
        <el-table-column label="状态" width="110">
          <template #default="{ row }">
            <el-tag :type="row.status === 'ENABLED' ? 'success' : 'info'">
              {{ row.status === 'ENABLED' ? '启用' : '停用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="210">
          <template #default="{ row }">
            <el-button link type="primary" @click="edit(row)">编辑</el-button>
            <el-button link type="danger" @click="remove(row)">删除科室</el-button>
          </template>
        </el-table-column>
      </el-table>
    </section>

    <section class="section org-group">
      <div class="group-header">
        <div>
          <h3>车间</h3>
          <p>车间用户按内业资料目录范围查看或维护文件</p>
        </div>
        <el-button type="primary" @click="openCreate('WORKSHOP')">新增车间</el-button>
      </div>
      <el-table :data="workshopRows" stripe>
        <el-table-column prop="deptName" label="车间名称" min-width="240" />
        <el-table-column prop="deptCode" label="组织编码" min-width="180" />
        <el-table-column prop="userCount" label="直属用户" width="120" />
        <el-table-column prop="sortOrder" label="排序" width="100" />
        <el-table-column label="状态" width="110">
          <template #default="{ row }">
            <el-tag :type="row.status === 'ENABLED' ? 'success' : 'info'">
              {{ row.status === 'ENABLED' ? '启用' : '停用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="210">
          <template #default="{ row }">
            <el-button link type="primary" @click="edit(row)">编辑</el-button>
            <el-button link type="danger" @click="remove(row)">删除车间</el-button>
          </template>
        </el-table-column>
      </el-table>
    </section>

    <el-dialog v-model="dialogOpen" :title="dialogTitle" width="500px">
      <el-form label-position="top">
        <el-form-item :label="form.deptType === 'SECTION' ? '科室名称' : '车间名称'">
          <el-input v-model="form.deptName" maxlength="128" />
        </el-form-item>
        <el-form-item label="组织编码">
          <el-input v-model="form.deptCode" maxlength="64" />
        </el-form-item>
        <el-form-item label="排序">
          <el-input-number v-model="form.sortOrder" :min="0" />
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="form.status" style="width: 100%">
            <el-option label="启用" value="ENABLED" />
            <el-option label="停用" value="DISABLED" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogOpen = false">取消</el-button>
        <el-button type="primary" @click="save">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ElMessage, ElMessageBox } from 'element-plus'
import { computed, onMounted, reactive, ref } from 'vue'
import { apiDelete, apiGet, apiPost, apiPut } from '../api/http'

type DeptType = 'SECTION' | 'WORKSHOP'

interface DeptOverview {
  id: number
  parentId: number
  deptName: string
  deptCode: string
  deptType: DeptType
  sortOrder: number
  status: 'ENABLED' | 'DISABLED'
  userCount: number
}

const rows = ref<DeptOverview[]>([])
const dialogOpen = ref(false)
const editingId = ref<number>()
const form = reactive({
  deptName: '',
  deptCode: '',
  deptType: 'SECTION' as DeptType,
  sortOrder: 0,
  status: 'ENABLED' as 'ENABLED' | 'DISABLED'
})

const sectionRows = computed(() => rows.value.filter((row) => row.deptType === 'SECTION'))
const workshopRows = computed(() => rows.value.filter((row) => row.deptType === 'WORKSHOP'))
const dialogTitle = computed(() => `${editingId.value ? '编辑' : '新增'}${form.deptType === 'SECTION' ? '科室' : '车间'}`)

async function load() {
  rows.value = await apiGet<DeptOverview[]>('/depts/overview')
}

function openCreate(deptType: DeptType) {
  editingId.value = undefined
  Object.assign(form, { deptName: '', deptCode: '', deptType, sortOrder: 0, status: 'ENABLED' })
  dialogOpen.value = true
}

function edit(row: DeptOverview) {
  editingId.value = row.id
  Object.assign(form, {
    deptName: row.deptName,
    deptCode: row.deptCode,
    deptType: row.deptType,
    sortOrder: row.sortOrder || 0,
    status: row.status
  })
  dialogOpen.value = true
}

async function save() {
  if (!form.deptName.trim()) {
    ElMessage.warning('请输入组织名称')
    return
  }
  if (!form.deptCode.trim()) {
    ElMessage.warning('请输入组织编码')
    return
  }
  const body = { ...form, deptName: form.deptName.trim(), deptCode: form.deptCode.trim() }
  if (editingId.value) await apiPut(`/depts/${editingId.value}`, body)
  else await apiPost('/depts', body)
  ElMessage.success('保存成功')
  dialogOpen.value = false
  await load()
}

async function remove(row: DeptOverview) {
  const orgType = row.deptType === 'SECTION' ? '科室' : '车间'
  try {
    await ElMessageBox.confirm(
      `确定删除${orgType}“${row.deptName}”吗？只有未关联用户和资料的空组织可以删除。`,
      `删除${orgType}`,
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' }
    )
  } catch {
    return
  }
  await apiDelete(`/depts/${row.id}`)
  ElMessage.success(`${orgType}已删除`)
  await load()
}

onMounted(load)
</script>

<style scoped>
.org-group + .org-group {
  margin-top: 18px;
}

.group-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 14px;
}

.group-header h3,
.group-header p {
  margin: 0;
}

.group-header p {
  margin-top: 6px;
  color: #6b7280;
  font-size: 13px;
}
</style>
