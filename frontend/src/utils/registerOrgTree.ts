export interface RegisterDeptOption {
  id: number
  deptName: string
  deptType: 'AGENCY' | 'SECTION' | 'WORKSHOP'
  status: 'ENABLED' | 'DISABLED'
}

export interface RegisterOrgNode {
  id: number | string
  deptName: string
  disabled?: boolean
  children?: RegisterOrgNode[]
}

function buildGroup(
  id: string,
  deptName: string,
  deptType: 'SECTION' | 'WORKSHOP',
  depts: readonly RegisterDeptOption[]
): RegisterOrgNode {
  const children = depts
    .filter((dept) => dept.deptType === deptType && dept.status === 'ENABLED')
    .map((dept) => ({ id: dept.id, deptName: dept.deptName }))

  return {
    id,
    deptName,
    children: children.length > 0
      ? children
      : [{ id: `${id}_EMPTY`, deptName: '暂无启用单位', disabled: true }]
  }
}

export function buildRegisterOrgTree(depts: readonly RegisterDeptOption[]): RegisterOrgNode[] {
  return [
    buildGroup('AGENCY_GROUP', '机关', 'SECTION', depts),
    buildGroup('WORKSHOP_GROUP', '车间', 'WORKSHOP', depts)
  ]
}
