import { useEffect, useMemo, useRef, useState, type ChangeEvent } from 'react';
import { Link } from 'react-router-dom';
import { useMutation, useQueries, useQueryClient } from '@tanstack/react-query';
import { toast } from 'sonner';
import {
  ArrowLeft,
  CheckCircle2,
  CircleAlert,
  Clock,
  FileJson,
  ListPlus,
  Loader2,
  RefreshCw,
  RotateCcw,
  Trash2,
  Upload,
  X,
  XCircle,
} from 'lucide-react';
import {
  createFlightPlanBatch,
  getCalcJob,
  type flightplanModels,
} from '@aerotally/api-client';
import { Pill } from '@/components/StatusBadge';
import { Alert } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import {
  Card,
  CardContent,
  CardDescription,
  CardHeader,
  CardTitle,
} from '@/components/ui/card';
import { Textarea } from '@/components/ui/textarea';
import { resolveApiError } from '@/lib/api-error';
import { useFormatUtc } from '@/lib/format';
import { useAuthStore } from '@/store/auth';
import {
  MAX_BATCH_ITEMS,
  parseBatchInput,
  readBatchJobs,
  sampleBatchItems,
  writeBatchJobs,
  type BatchJobEntry,
} from '@/pages/batch-input';

const MAX_UPLOAD_BYTES = 1024 * 1024;

type CalcJobStatus = flightplanModels.CalcJobStatus;

function isTerminalStatus(status: CalcJobStatus | undefined): boolean {
  return status === 'SUCCEEDED' || status === 'FAILED';
}

function statusBadge(status: CalcJobStatus | undefined): JSX.Element {
  switch (status) {
    case 'QUEUED':
      return (
        <Pill tone="neutral">
          <Clock className="mr-1 h-3 w-3" aria-hidden />
          排队中
        </Pill>
      );
    case 'RUNNING':
      return (
        <Pill tone="warning">
          <Loader2 className="mr-1 h-3 w-3 animate-spin" aria-hidden />
          计算中
        </Pill>
      );
    case 'SUCCEEDED':
      return (
        <Pill tone="success">
          <CheckCircle2 className="mr-1 h-3 w-3" aria-hidden />
          已完成
        </Pill>
      );
    case 'FAILED':
      return (
        <Pill tone="danger">
          <XCircle className="mr-1 h-3 w-3" aria-hidden />
          失败
        </Pill>
      );
    default:
      return (
        <Pill tone="neutral">
          <Loader2 className="mr-1 h-3 w-3 animate-spin" aria-hidden />
          查询中
        </Pill>
      );
  }
}

interface SubmitVariables {
  items: flightplanModels.FlightPlanInput[];
  replaceJobIds?: string[];
}

export function BatchPage(): JSX.Element {
  const formatUtc = useFormatUtc();
  const queryClient = useQueryClient();
  const tenantCode = useAuthStore((state) => state.me?.tenant?.code ?? '');
  const [entries, setEntries] = useState<BatchJobEntry[]>(() => readBatchJobs(tenantCode));
  const [rawInput, setRawInput] = useState('');
  const [showErrors, setShowErrors] = useState(false);
  const fileInputRef = useRef<HTMLInputElement>(null);

  useEffect(() => {
    setEntries(readBatchJobs(tenantCode));
  }, [tenantCode]);

  useEffect(() => {
    writeBatchJobs(tenantCode, entries);
  }, [tenantCode, entries]);

  const parsed = useMemo(() => parseBatchInput(rawInput), [rawInput]);
  const visibleErrors = showErrors && !parsed.ok ? parsed.errors : [];

  const jobQueries = useQueries({
    queries: entries.map((entry) => ({
      queryKey: ['calc-job', entry.jobId],
      queryFn: async (): Promise<flightplanModels.CalcJob | undefined> => {
        const response = await getCalcJob(entry.jobId);
        return response.data;
      },
      refetchInterval: (query: { state: { data?: flightplanModels.CalcJob } }) => {
        const status = query.state.data?.status;
        return status === 'QUEUED' || status === 'RUNNING' ? 2000 : false;
      },
      staleTime: 0,
    })),
  });

  const jobStateById = new Map<string, (typeof jobQueries)[number]>();
  entries.forEach((entry, index) => {
    const query = jobQueries[index];
    if (query) jobStateById.set(entry.jobId, query);
  });

  const submitMutation = useMutation({
    mutationFn: (variables: SubmitVariables) =>
      createFlightPlanBatch({ items: variables.items }),
    onSuccess: (response, variables) => {
      const jobIds = response.data?.jobIds ?? [];
      const now = new Date().toISOString();
      const fallbackItem = variables.items[0];
      const created: BatchJobEntry[] = jobIds.map((jobId, index) => ({
        jobId,
        item: variables.items[index] ?? fallbackItem!,
        submittedAt: now,
      }));
      const replaced = new Set(variables.replaceJobIds ?? []);
      setEntries((previous) => [
        ...created,
        ...previous.filter((entry) => !replaced.has(entry.jobId)),
      ]);
      const isRetry = replaced.size > 0;
      setRawInput('');
      setShowErrors(false);
      if (created.length > 0) {
        toast.success(
          isRetry ? `已重新提交 ${created.length} 个任务` : `已提交 ${created.length} 个批量任务`,
        );
      }
    },
    onError: (error) => {
      toast.error(resolveApiError(error, '提交批量任务失败，请稍后重试'));
    },
  });

  const liveStatusById = new Map<string, CalcJobStatus | undefined>();
  entries.forEach((entry) => {
    liveStatusById.set(entry.jobId, jobStateById.get(entry.jobId)?.data?.status);
  });

  const terminalSignature = entries
    .filter((entry) => isTerminalStatus(liveStatusById.get(entry.jobId)))
    .map((entry) => `${entry.jobId}:${liveStatusById.get(entry.jobId)}`)
    .join('|');

  useEffect(() => {
    if (!terminalSignature) return;
    void queryClient.invalidateQueries({ queryKey: ['flight-plans'] });
    void queryClient.invalidateQueries({ queryKey: ['workspace'] });
  }, [terminalSignature, queryClient]);

  const activeCount = entries.filter((entry) => {
    const status = liveStatusById.get(entry.jobId);
    return status === 'QUEUED' || status === 'RUNNING';
  }).length;
  const succeededCount = entries.filter(
    (entry) => liveStatusById.get(entry.jobId) === 'SUCCEEDED',
  ).length;
  const failedEntries = entries.filter(
    (entry) => liveStatusById.get(entry.jobId) === 'FAILED',
  );
  const clearableEntries = entries.filter((entry) => {
    const status = liveStatusById.get(entry.jobId);
    return status === 'SUCCEEDED' || status === 'FAILED';
  });

  const handleSubmit = () => {
    setShowErrors(true);
    if (!parsed.ok) return;
    submitMutation.mutate({ items: parsed.items });
  };

  const handleFillSample = () => {
    setRawInput(JSON.stringify({ items: sampleBatchItems() }, null, 2));
    setShowErrors(false);
  };

  const handleUploadClick = () => {
    fileInputRef.current?.click();
  };

  const handleFileChange = async (event: ChangeEvent<HTMLInputElement>) => {
    const file = event.target.files?.[0];
    event.target.value = '';
    if (!file) return;
    if (file.size > MAX_UPLOAD_BYTES) {
      toast.error('JSON 文件不能超过 1 MB');
      return;
    }
    try {
      const text = await file.text();
      setRawInput(text);
      setShowErrors(false);
    } catch {
      toast.error('读取文件失败，请确认文件可访问');
    }
  };

  const handleRetry = (entry: BatchJobEntry) => {
    submitMutation.mutate({ items: [entry.item], replaceJobIds: [entry.jobId] });
  };

  const handleRetryAllFailed = () => {
    const batch = failedEntries.slice(0, MAX_BATCH_ITEMS);
    if (batch.length === 0) return;
    submitMutation.mutate({
      items: batch.map((entry) => entry.item),
      replaceJobIds: batch.map((entry) => entry.jobId),
    });
    const remaining = failedEntries.length - batch.length;
    if (remaining > 0) {
      toast.info(`单次最多重试 ${MAX_BATCH_ITEMS} 项，剩余 ${remaining} 项请稍后再次重试`);
    }
  };

  const handleClearFinished = () => {
    setEntries((previous) =>
      previous.filter((entry) => {
        const status = liveStatusById.get(entry.jobId);
        return status !== 'SUCCEEDED' && status !== 'FAILED';
      }),
    );
  };

  const handleRemoveEntry = (jobId: string) => {
    setEntries((previous) => previous.filter((entry) => entry.jobId !== jobId));
  };

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div className="space-y-1">
          <Link
            to="/plans"
            className="inline-flex items-center gap-1.5 text-xs text-muted-foreground transition-colors hover:text-foreground"
          >
            <ArrowLeft className="h-3.5 w-3.5" aria-hidden />
            返回计划库
          </Link>
          <h1 className="text-xl font-semibold tracking-tight">批量计算</h1>
          <p className="max-w-2xl text-sm text-muted-foreground">
            一次提交 1–{MAX_BATCH_ITEMS} 份飞行计划输入，后台按任务逐个保存与计算（各自扣减配额、生成 version 1）。
            提交后每 2 秒查询任务状态，失败项可查看原因并重试。
          </p>
        </div>
      </div>

      <Alert>
        <div className="flex items-start gap-2">
          <CircleAlert className="mt-0.5 h-4 w-4 shrink-0" aria-hidden />
          <p className="text-xs leading-relaxed">
            演示环境（DEMO_DATA_NOT_FOR_DISPATCH）：计算结果为虚构演示数据，不作为实际飞行或签派依据。
          </p>
        </div>
      </Alert>

      <div className="grid items-start gap-5 lg:grid-cols-5">
        <Card className="lg:col-span-2">
          <CardHeader>
            <CardTitle className="flex items-center gap-2 text-base">
              <FileJson className="h-4 w-4 text-primary" aria-hidden />
              批量任务输入
            </CardTitle>
            <CardDescription>
              粘贴 JSON 数组（或 {'{ "items": [...] }'}），字段同新建计划输入：origin、destination、etdUtc（带时区 ISO 8601）、aircraftType、payloadKg、cruiseAltitudeFt、fuelPolicyId 等。
            </CardDescription>
          </CardHeader>
          <CardContent className="space-y-3">
            <label htmlFor="batch-json" className="text-xs font-medium text-foreground">
              计划输入 JSON
            </label>
            <Textarea
              id="batch-json"
              value={rawInput}
              onChange={(event) => {
                setRawInput(event.target.value);
                setShowErrors(false);
              }}
              placeholder={'[\n  {\n    "origin": "ZSPD",\n    "destination": "ZBAA",\n    "etdUtc": "2026-12-23T08:00:00Z",\n    "routeMode": "AIRWAY",\n    "routeText": "ZSPD A593 PUD ZBAA",\n    "aircraftType": "A320",\n    "payloadKg": 12000,\n    "cruiseAltitudeFt": 33000,\n    "fuelPolicyId": "standard-jet"\n  }\n]'}
              className="min-h-[300px] font-mono text-xs leading-relaxed"
              spellCheck={false}
              aria-invalid={visibleErrors.length > 0 || undefined}
            />
            <input
              ref={fileInputRef}
              type="file"
              accept="application/json,.json"
              className="hidden"
              onChange={(event) => void handleFileChange(event)}
            />
            <div className="flex flex-wrap items-center gap-2">
              <Button variant="outline" size="sm" onClick={handleFillSample}>
                <ListPlus className="h-3.5 w-3.5" aria-hidden />
                填入示例
              </Button>
              <Button variant="outline" size="sm" onClick={handleUploadClick}>
                <Upload className="h-3.5 w-3.5" aria-hidden />
                上传 JSON
              </Button>
              {rawInput ? (
                <Button
                  variant="ghost"
                  size="sm"
                  onClick={() => {
                    setRawInput('');
                    setShowErrors(false);
                  }}
                >
                  <X className="h-3.5 w-3.5" aria-hidden />
                  清空
                </Button>
              ) : null}
            </div>

            {parsed.ok ? (
              <Alert variant="success">
                <p className="text-xs font-medium">已识别 {parsed.items.length} 项输入</p>
                <ul className="mt-1.5 space-y-0.5 text-xs text-muted-foreground">
                  {parsed.items.map((item, index) => (
                    <li key={`${item.origin}-${item.destination}-${index}`}>
                      {index + 1}. {item.origin} → {item.destination} · {formatUtc(item.etdUtc)} ·{' '}
                      {item.aircraftType}
                    </li>
                  ))}
                </ul>
              </Alert>
            ) : null}

            {visibleErrors.length > 0 ? (
              <Alert variant="destructive">
                <p className="text-xs font-medium">输入校验未通过（{visibleErrors.length} 项）</p>
                <ul className="mt-1.5 max-h-44 space-y-0.5 overflow-y-auto font-mono text-xs leading-relaxed">
                  {visibleErrors.map((message, index) => (
                    <li key={`${message}-${index}`}>{message}</li>
                  ))}
                </ul>
              </Alert>
            ) : null}

            <Button
              className="w-full"
              disabled={!parsed.ok || submitMutation.isPending}
              onClick={handleSubmit}
            >
              {submitMutation.isPending ? (
                <Loader2 className="h-4 w-4 animate-spin" aria-hidden />
              ) : (
                <Upload className="h-4 w-4" aria-hidden />
              )}
              {submitMutation.isPending
                ? '提交中…'
                : parsed.ok
                  ? `提交批量计算（${parsed.items.length} 项）`
                  : '提交批量计算'}
            </Button>
          </CardContent>
        </Card>

        <Card className="lg:col-span-3">
          <CardHeader>
            <div className="flex flex-wrap items-start justify-between gap-3">
              <div>
                <CardTitle className="text-base">任务状态</CardTitle>
                <CardDescription>
                  共 {entries.length} 个任务
                  {entries.length > 0
                    ? ` · 进行中 ${activeCount} · 已完成 ${succeededCount} · 失败 ${failedEntries.length}`
                    : ''}
                  ；任务记录保存在当前浏览器（按租户隔离）。
                </CardDescription>
              </div>
              <div className="flex flex-wrap items-center gap-2">
                {failedEntries.length > 0 ? (
                  <Button
                    variant="outline"
                    size="sm"
                    disabled={submitMutation.isPending}
                    onClick={handleRetryAllFailed}
                  >
                    <RotateCcw className="h-3.5 w-3.5" aria-hidden />
                    重试失败（{failedEntries.length}）
                  </Button>
                ) : null}
                {clearableEntries.length > 0 ? (
                  <Button variant="ghost" size="sm" onClick={handleClearFinished}>
                    <Trash2 className="h-3.5 w-3.5" aria-hidden />
                    清除已结束
                  </Button>
                ) : null}
              </div>
            </div>
          </CardHeader>
          <CardContent>
            {entries.length === 0 ? (
              <div className="flex flex-col items-center gap-2 px-4 py-12 text-center">
                <ListPlus className="h-9 w-9 text-muted-foreground/60" aria-hidden />
                <p className="text-sm font-medium">尚未提交批量任务</p>
                <p className="max-w-sm text-xs text-muted-foreground">
                  在左侧粘贴或上传 JSON 输入，点击「填入示例」可快速生成两份演示输入。
                </p>
              </div>
            ) : (
              <div className="w-full overflow-x-auto">
                <table className="w-full min-w-[640px] border-collapse text-sm">
                  <thead>
                    <tr className="border-b border-border text-left text-xs text-muted-foreground">
                      <th className="py-2 pr-3 font-medium">任务 / 航线</th>
                      <th className="py-2 pr-3 font-medium">状态</th>
                      <th className="py-2 pr-3 font-medium">提交时间</th>
                      <th className="py-2 text-right font-medium">操作</th>
                    </tr>
                  </thead>
                  <tbody>
                    {entries.map((entry) => {
                      const query = jobStateById.get(entry.jobId);
                      const job = query?.data;
                      const queryFailed = query?.isError === true;
                      return (
                        <tr key={entry.jobId} className="border-b border-border/70 align-top last:border-b-0">
                          <td className="py-3 pr-3">
                            <div className="font-medium">
                              {entry.item.origin} → {entry.item.destination}
                            </div>
                            <div className="mt-0.5 text-xs text-muted-foreground">
                              {entry.item.aircraftType} · {formatUtc(entry.item.etdUtc)} · {entry.item.routeMode === 'AIRWAY' ? '航路' : '大圆航线'}
                            </div>
                            <div className="mt-0.5 font-mono text-[11px] text-muted-foreground">
                              {entry.jobId}
                            </div>
                          </td>
                          <td className="py-3 pr-3">
                            {queryFailed ? (
                              <div className="space-y-1">
                                <Pill tone="danger">查询失败</Pill>
                                <p className="max-w-[220px] text-xs text-destructive">
                                  {resolveApiError(query?.error, '任务状态查询失败')}
                                </p>
                              </div>
                            ) : (
                              <div className="space-y-1">
                                {statusBadge(job?.status)}
                                {job?.status === 'FAILED' ? (
                                  <p className="max-w-[240px] text-xs text-destructive">
                                    {job.errorCode ? `${job.errorCode}：` : ''}
                                    {job.errorMessage || '任务计算失败'}
                                  </p>
                                ) : null}
                              </div>
                            )}
                          </td>
                          <td className="py-3 pr-3 text-xs text-muted-foreground">
                            {formatUtc(entry.submittedAt)}
                            {job?.finishedAt ? (
                              <div className="mt-0.5">完成 {formatUtc(job.finishedAt)}</div>
                            ) : null}
                          </td>
                          <td className="py-3 text-right">
                            <div className="flex flex-wrap items-center justify-end gap-1.5">
                              {job?.status === 'SUCCEEDED' && job.planId ? (
                                <Link
                                  to={`/plans/${job.planId}`}
                                  className="inline-flex h-8 items-center justify-center rounded-md border border-input bg-card px-3 text-xs font-medium transition-colors hover:bg-secondary"
                                >
                                  查看计划
                                </Link>
                              ) : null}
                              {queryFailed ? (
                                <Button
                                  variant="outline"
                                  size="sm"
                                  onClick={() => void query?.refetch()}
                                >
                                  <RefreshCw className="h-3.5 w-3.5" aria-hidden />
                                  刷新状态
                                </Button>
                              ) : null}
                              {job?.status === 'FAILED' ? (
                                <Button
                                  variant="outline"
                                  size="sm"
                                  disabled={submitMutation.isPending}
                                  onClick={() => handleRetry(entry)}
                                >
                                  <RotateCcw className="h-3.5 w-3.5" aria-hidden />
                                  重试
                                </Button>
                              ) : null}
                              {queryFailed || isTerminalStatus(job?.status) ? (
                                <Button
                                  variant="ghost"
                                  size="sm"
                                  onClick={() => handleRemoveEntry(entry.jobId)}
                                  aria-label={`移除任务 ${entry.jobId}`}
                                >
                                  <Trash2 className="h-3.5 w-3.5" aria-hidden />
                                </Button>
                              ) : null}
                            </div>
                          </td>
                        </tr>
                      );
                    })}
                  </tbody>
                </table>
              </div>
            )}
          </CardContent>
        </Card>
      </div>
    </div>
  );
}
