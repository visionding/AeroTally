import { z } from 'zod';

export const loginSchema = z.object({
  email: z
    .string()
    .trim()
    .min(1, '请输入邮箱')
    .email('邮箱格式不正确')
    .max(128, '邮箱长度不能超过 128 个字符'),
  password: z.string().min(1, '请输入密码').max(128, '密码长度不能超过 128 个字符'),
  tenantCode: z.string().trim().max(32, '租户代码长度不能超过 32 个字符'),
});

export type LoginFormValues = z.infer<typeof loginSchema>;
