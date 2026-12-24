import { z } from 'zod';

export const TEAM_ROLE_CODES = ['TENANT_ADMIN', 'DISPATCHER', 'VIEWER'] as const;

export type TeamRoleCode = (typeof TEAM_ROLE_CODES)[number];

export const TEAM_ROLE_LABELS: Record<TeamRoleCode, string> = {
  TENANT_ADMIN: '租户管理员',
  DISPATCHER: '签派员',
  VIEWER: '只读成员',
};

export const TEAM_ROLE_DESCRIPTIONS: Record<TeamRoleCode, string> = {
  TENANT_ADMIN: '管理成员、机队、订阅与全部飞行计划',
  DISPATCHER: '新建、计算、重算、归档与导出飞行计划',
  VIEWER: '只读查看飞行计划、机队与基础数据',
};

export const addTeamMemberSchema = z.object({
  email: z
    .string()
    .trim()
    .min(1, '请输入邮箱')
    .max(254, '邮箱长度不能超过 254 个字符')
    .email('请输入有效的邮箱地址'),
  displayName: z
    .string()
    .trim()
    .min(1, '请输入姓名')
    .max(100, '姓名不能超过 100 个字符'),
  roleCode: z.enum(TEAM_ROLE_CODES, { required_error: '请选择角色' }),
});

export type AddTeamMemberFormValues = z.infer<typeof addTeamMemberSchema>;

export const defaultAddTeamMemberValues: AddTeamMemberFormValues = {
  email: '',
  displayName: '',
  roleCode: 'DISPATCHER',
};
