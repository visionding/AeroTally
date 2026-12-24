import { useEffect, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  Banner,
  Button,
  Card,
  Input,
  Layout,
  Spin,
  Switch,
  TextArea,
  Toast,
  Typography,
} from '@douyinfe/semi-ui';
import { getSettings, updateSettings, type UpdateSettingsRequest } from '@aerotally/api-client';
import { useAuthStore } from '@/app/auth';
import { AdminHeader } from '@/components/AdminHeader';
import { resolveApiError } from '@/lib/api-error';
import { formatUtc } from '@/lib/format';

const { Content } = Layout;
const { Title, Text } = Typography;

function parseRadius(value: string): number {
  const parsed = Number(value.trim());
  if (!value.trim() || !Number.isInteger(parsed) || parsed < 50 || parsed > 500) {
    throw new Error('默认备降半径必须为 50–500 之间的整数（NM）');
  }
  return parsed;
}

export function SettingsPage(): JSX.Element {
  const me = useAuthStore((state) => state.me);
  const canManage = me?.permissions.includes('setting:manage') ?? false;
  const queryClient = useQueryClient();

  const [radius, setRadius] = useState('');
  const [announcement, setAnnouncement] = useState('');
  const [demoBannerEnabled, setDemoBannerEnabled] = useState(true);
  const [formError, setFormError] = useState<string | null>(null);

  const query = useQuery({
    queryKey: ['settings'],
    queryFn: () => getSettings(),
    enabled: canManage,
  });

  useEffect(() => {
    const data = query.data?.data;
    if (!data) return;
    setRadius(String(data.defaultAlternateRadiusNm));
    setAnnouncement(data.announcement);
    setDemoBannerEnabled(data.demoBannerEnabled);
  }, [query.data]);

  const saveMutation = useMutation({
    mutationFn: (request: UpdateSettingsRequest) => updateSettings(request),
    onSuccess: (response) => {
      const data = response.data;
      setRadius(String(data.defaultAlternateRadiusNm));
      setAnnouncement(data.announcement);
      setDemoBannerEnabled(data.demoBannerEnabled);
      setFormError(null);
      Toast.success('系统配置已保存');
      void queryClient.invalidateQueries({ queryKey: ['settings'] });
    },
    onError: (error) => setFormError(resolveApiError(error, '保存系统配置失败')),
  });

  const handleSave = () => {
    setFormError(null);
    try {
      const request: UpdateSettingsRequest = {
        defaultAlternateRadiusNm: parseRadius(radius),
        announcement: announcement.trim(),
        demoBannerEnabled,
      };
      if (request.announcement.length > 500) {
        throw new Error('公告文案不能超过 500 个字符');
      }
      saveMutation.mutate(request);
    } catch (error) {
      setFormError(error instanceof Error ? error.message : '参数格式无效');
    }
  };

  const settings = query.data?.data;

  return (
    <Layout>
      <AdminHeader active="settings" />
      <Content className="dashboard-content page-content">
        <Banner
          className="demo-notice"
          type="info"
          description="演示数据，非签派依据（DEMO_DATA_NOT_FOR_DISPATCH）。系统配置为平台级参数，修改后影响全部租户的默认值与展示文案。"
          closeIcon={null}
        />
        <div className="page-header">
          <div>
            <Title heading={2}>系统配置</Title>
            <div className="page-header-sub">系统参数与功能默认开关（需要 setting:manage 权限）</div>
          </div>
        </div>
        {!canManage ? (
          <Banner
            type="warning"
            description="当前账号缺少 setting:manage 权限，无法查看或修改系统配置。"
            closeIcon={null}
          />
        ) : query.isLoading ? (
          <Spin />
        ) : query.isError ? (
          <Banner
            type="danger"
            description={resolveApiError(query.error, '加载系统配置失败')}
            closeIcon={null}
          />
        ) : (
          <Card>
            {formError ? (
              <Banner
                type="danger"
                description={formError}
                closeIcon={null}
                style={{ marginBottom: 16 }}
              />
            ) : null}
            <div className="form-grid">
              <div className="form-field">
                <label htmlFor="settings-alt-radius">默认备降半径（NM，50–500）</label>
                <Input
                  id="settings-alt-radius"
                  value={radius}
                  onChange={(value) => setRadius(value)}
                  placeholder="如 200"
                />
                <span className="form-hint">
                  新建飞行计划时作为备降搜索半径的默认值，飞行员仍可在单次计划中覆盖。
                </span>
              </div>
              <div className="form-field">
                <label htmlFor="settings-demo-banner">演示环境提示横幅</label>
                <div style={{ display: 'flex', alignItems: 'center', gap: 10, minHeight: 32 }}>
                  <Switch
                    id="settings-demo-banner"
                    checked={demoBannerEnabled}
                    onChange={(checked) => setDemoBannerEnabled(checked)}
                    aria-label="演示环境提示横幅"
                  />
                  <Text>{demoBannerEnabled ? '已开启' : '已关闭'}</Text>
                </div>
                <span className="form-hint">
                  控制运营界面是否展示演示数据提示横幅（DEMO_DATA_NOT_FOR_DISPATCH）。
                </span>
              </div>
              <div className="form-field form-field-full">
                <label htmlFor="settings-announcement">公告文案（最多 500 个字符）</label>
                <TextArea
                  id="settings-announcement"
                  value={announcement}
                  onChange={(value) => setAnnouncement(value)}
                  placeholder="面向运营人员展示的公告，留空表示不展示"
                  maxCount={500}
                  autosize={{ minRows: 3, maxRows: 6 }}
                />
              </div>
            </div>
            <div className="toolbar-actions" style={{ marginTop: 18 }}>
              <Button
                theme="solid"
                type="primary"
                loading={saveMutation.isPending}
                onClick={handleSave}
              >
                保存配置
              </Button>
              {settings ? (
                <Text type="tertiary" size="small">
                  最近更新：{formatUtc(settings.updatedAt)}
                  {settings.updatedBy ? ` · ${settings.updatedBy}` : ''}
                </Text>
              ) : null}
            </div>
          </Card>
        )}
      </Content>
    </Layout>
  );
}
