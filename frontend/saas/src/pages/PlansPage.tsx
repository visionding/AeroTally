import { useEffect, useState, type FormEvent } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { toast } from 'sonner';
import {
  Archive,
  Calculator,
  ChevronLeft,
  ChevronRight,
  Copy,
  Eye,
  FileDown,
  FilePlus2,
  FileText,
  GitCompareArrows,
  ListPlus,
  Loader2,
  Plus,
  RefreshCw,
  RotateCcw,
  Search,
  Trash2,
  X,
} from 'lucide-react';
import {
  deleteFlightPlan,
  listFlightPlans,
  recalculateFlightPlan,
  type flightplanModels,
} from '@aerotally/api-client';
import { exportOfp } from '@/lib/export-ofp';
import { ConfirmDialog } from '@/components/ConfirmDialog';
import { PlanStatusBadge } from '@/components/StatusBadge';
import { Alert } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Card, CardContent } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Select } from '@/components/ui/select';
import { extractApiError, resolveApiError } from '@/lib/api-error';
import { useFormatUtc } from '@/lib/format';
import { useTimeZoneLabel } from '@/store/timezone';
import { idempotencyHeaders, newIdempotencyKey } from '@/lib/idempotency';
import { usePermission } from '@/lib/permissions';
import { buildCompareHref } from '@/pages/compare-params';

const STATUS_VALUES = ['ALL', 'DRAFT', 'CALCULATED', 'ARCHIVED'] as const;
type StatusFilter = (typeof STATUS_VALUES)[number];
const SORT_VALUES = ['createdAtDesc', 'etdAsc'] as const;
type SortFilter = (typeof SORT_VALUES)[number];
const PAGE_SIZES = [20, 50, 100] as const;
const DATE_PATTERN = /^\d{4}-\d{2}-\d{2}$/;

function parseStatus(raw: string | null): StatusFilter {
  return STATUS_VALUES.includes(raw as StatusFilter) ? (raw as StatusFilter) : 'ALL';
}

function parseSort(raw: string | null): SortFilter {
  return SORT_VALUES.includes(raw as SortFilter) ? (raw as SortFilter) : 'createdAtDesc';
}

function parseSize(raw: string | null): number {
  const parsed = Number.parseInt(raw ?? '', 10);
  return (PAGE_SIZES as ReadonlyArray<number>).includes(parsed) ? parsed : 20;
}

interface FilterDraft {
  q: string;
  status: StatusFilter;
  from: string;
  to: string;
  sort: SortFilter;
}

type ConfirmTarget =
  | { type: 'recalc'; plan: flightplanModels.FlightPlanListItem }
  | { type: 'delete'; plan: flightplanModels.FlightPlanListItem };

export function PlansPage(): JSX.Element {
  const formatUtc = useFormatUtc();
  const tzLabel = useTimeZoneLabel();
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const [searchParams, setSearchParams] = useSearchParams();

  const q = searchParams.get('q')?.trim() ?? '';
  const status = parseStatus(searchParams.get('status'));
  const rawFrom = searchParams.get('from') ?? '';
  const rawTo = searchParams.get('to') ?? '';
  const from = DATE_PATTERN.test(rawFrom) ? rawFrom : '';
  const to = DATE_PATTERN.test(rawTo) ? rawTo : '';
  const sort = parseSort(searchParams.get('sort'));
  const page = Math.max(1, Number.parseInt(searchParams.get('page') ?? '1', 10) || 1);
  const size = parseSize(searchParams.get('size'));

  const [draft, setDraft] = useState<FilterDraft>({ q, status, from, to, sort });
  const [confirmTarget, setConfirmTarget] = useState<ConfirmTarget | null>(null);
  const [exportingKey, setExportingKey] = useState<string | null>(null);
  const [selectedForCompare, setSelectedForCompare] = useState<string[]>([]);

  const canCreate = usePermission('flightplan:create');
  const canUpdate = usePermission('flightplan:update');
  const canDelete = usePermission('flightplan:delete');
  const canExport = usePermission('flightplan:export');

  useEffect(() => {
    setDraft({ q, status, from, to, sort });
  }, [q, status, from, to, sort]);

  useEffect(() => {
    setSelectedForCompare([]);
  }, [q, status, from, to, sort, page, size]);

  const params: flightplanModels.ListFlightPlansParams = {
    page,
    size,
    sort,
    status,
    ...(q ? { q } : {}),
    ...(from ? { from } : {}),
    ...(to ? { to } : {}),
  };

  const listQuery = useQuery({
    queryKey: ['flight-plans', 'list', params],
    queryFn: async () => {
      const response = await listFlightPlans(params);
      return (
        response.data ?? {
          items: [],
          page,
          size,
          total: 0,
        }
      );
    },
    placeholderData: keepPreviousData,
  });

  const items = listQuery.data?.items ?? [];
  const total = listQuery.data?.total ?? 0;
  const totalPages = Math.max(1, Math.ceil(total / size));
  const hasFilters = Boolean(q || status !== 'ALL' || from || to || sort !== 'createdAtDesc');

  const recalcMutation = useMutation({
    mutationFn: (plan: flightplanModels.FlightPlanListItem) =>
      recalculateFlightPlan(plan.id, {
        headers: idempotencyHeaders(newIdempotencyKey()),
      }),
    onSuccess: async (response, plan) => {
      const version = response.data?.version;
      toast.success(`计划 ${plan.planNo} 已重新计算${version ? `（v${version}）` : ''}`);
      setConfirmTarget(null);
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ['flight-plans'] }),
        queryClient.invalidateQueries({ queryKey: ['flight-plan', plan.id] }),
        queryClient.invalidateQueries({ queryKey: ['workspace'] }),
      ]);
      navigate(`/plans/${plan.id}`);
    },
    onError: (error) => {
      toast.error(resolveApiError(error, '重新计算失败，请稍后重试'));
    },
  });

  const deleteMutation = useMutation({
    mutationFn: (plan: flightplanModels.FlightPlanListItem) => deleteFlightPlan(plan.id),
    onSuccess: async (_response, plan) => {
      toast.success(plan.status === 'DRAFT' ? `草稿 ${plan.planNo} 已删除` : `计划 ${plan.planNo} 已归档`);
      setConfirmTarget(null);
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ['flight-plans'] }),
        queryClient.invalidateQueries({ queryKey: ['flight-plan', plan.id] }),
        queryClient.invalidateQueries({ queryKey: ['workspace'] }),
      ]);
      if (items.length === 1 && page > 1) {
        updatePage(page - 1);
      }
    },
    onError: (error) => {
      toast.error(resolveApiError(error, '操作失败，请稍后重试'));
    },
  });

  const setParams = (next: URLSearchParams) => {
    setSearchParams(next, { replace: true });
  };

  const applyFilters = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const next = new URLSearchParams();
    if (draft.q.trim()) next.set('q', draft.q.trim());
    if (draft.status !== 'ALL') next.set('status', draft.status);
    if (draft.from) next.set('from', draft.from);
    if (draft.to) next.set('to', draft.to);
    if (draft.sort !== 'createdAtDesc') next.set('sort', draft.sort);
    if (size !== 20) next.set('size', String(size));
    setParams(next);
  };

  const resetFilters = () => {
    setDraft({ q: '', status: 'ALL', from: '', to: '', sort: 'createdAtDesc' });
    setParams(new URLSearchParams());
  };

  const updatePage = (nextPage: number, nextSize: number = size) => {
    const next = new URLSearchParams(searchParams);
    if (nextPage <= 1) next.delete('page');
    else next.set('page', String(nextPage));
    if (nextSize !== 20) next.set('size', String(nextSize));
    else next.delete('size');
    setParams(next);
  };

  const toggleCompare = (id: string) => {
    setSelectedForCompare((prev) => {
      if (prev.includes(id)) return prev.filter((item) => item !== id);
      if (prev.length >= 2) return prev;
      return [...prev, id];
    });
  };

  const compareSelected = () => {
    const selected = selectedForCompare
      .map((id) => items.find((item) => item.id === id))
      .filter((item): item is flightplanModels.FlightPlanListItem => Boolean(item));
    if (selected.length !== 2) return;
    navigate(
      buildCompareHref(
        { planId: selected[0].id, version: selected[0].version },
        { planId: selected[1].id, version: selected[1].version },
      ),
    );
  };

  const handleExport = async (
    plan: flightplanModels.FlightPlanListItem,
    format: 'html' | 'pdf',
  ) => {
    const key = `${plan.id}-${format}`;
    setExportingKey(key);
    try {
      await exportOfp(plan.id, plan.planNo, format);
      toast.success(`已生成 ${plan.planNo} 的 ${format.toUpperCase()} OFP`);
    } catch (error) {
      const parsed = extractApiError(error, '导出 OFP 失败，请稍后重试');
      toast.error(parsed.message);
    } finally {
      setExportingKey(null);
    }
  };

  const confirmBusy = recalcMutation.isPending || deleteMutation.isPending;

  return (
    <div className="w-full space-y-4">
      <Alert variant="warning" className="flex items-start gap-2">
        <span>
          演示环境 · 所有计划与计算结果均为虚构演示数据（DEMO_DATA_NOT_FOR_DISPATCH），不作为实际飞行或签派依据。
        </span>
      </Alert>

      <Card className="w-full">
        <CardContent className="p-4">
          <form
            onSubmit={applyFilters}
            className="grid w-full gap-3 sm:grid-cols-2 xl:grid-cols-[minmax(220px,1.4fr)_150px_150px_150px_170px_auto]"
            aria-label="计划筛选"
          >
            <div className="space-y-1">
              <label htmlFor="plans-q" className="text-xs font-medium text-muted-foreground">
                搜索
              </label>
              <div className="relative">
                <Search
                  className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-muted-foreground"
                  aria-hidden
                />
                <Input
                  id="plans-q"
                  value={draft.q}
                  maxLength={64}
                  placeholder="计划号 / 起降机场"
                  className="pl-9"
                  onChange={(event) => setDraft((prev) => ({ ...prev, q: event.target.value }))}
                />
              </div>
            </div>
            <div className="space-y-1">
              <label htmlFor="plans-status" className="text-xs font-medium text-muted-foreground">
                状态
              </label>
              <Select
                id="plans-status"
                value={draft.status}
                onChange={(event) =>
                  setDraft((prev) => ({ ...prev, status: parseStatus(event.target.value) }))
                }
              >
                <option value="ALL">全部状态</option>
                <option value="DRAFT">草稿</option>
                <option value="CALCULATED">已计算</option>
                <option value="ARCHIVED">已归档</option>
              </Select>
            </div>
            <div className="space-y-1">
              <label htmlFor="plans-from" className="text-xs font-medium text-muted-foreground">
                创建日期（起，UTC）
              </label>
              <Input
                id="plans-from"
                type="date"
                value={draft.from}
                max={draft.to || undefined}
                onChange={(event) => setDraft((prev) => ({ ...prev, from: event.target.value }))}
              />
            </div>
            <div className="space-y-1">
              <label htmlFor="plans-to" className="text-xs font-medium text-muted-foreground">
                创建日期（止，UTC）
              </label>
              <Input
                id="plans-to"
                type="date"
                value={draft.to}
                min={draft.from || undefined}
                onChange={(event) => setDraft((prev) => ({ ...prev, to: event.target.value }))}
              />
            </div>
            <div className="space-y-1">
              <label htmlFor="plans-sort" className="text-xs font-medium text-muted-foreground">
                排序
              </label>
              <Select
                id="plans-sort"
                value={draft.sort}
                onChange={(event) =>
                  setDraft((prev) => ({ ...prev, sort: parseSort(event.target.value) }))
                }
              >
                <option value="createdAtDesc">创建时间倒序</option>
                <option value="etdAsc">ETD 升序</option>
              </Select>
            </div>
            <div className="flex items-end gap-2">
              <Button type="submit" size="sm" className="h-10 flex-1 px-4">
                <Search className="h-4 w-4" aria-hidden />
                查询
              </Button>
              <Button
                type="button"
                variant="outline"
                size="sm"
                className="h-10 px-3"
                onClick={resetFilters}
                disabled={!hasFilters && !draft.q}
              >
                <RotateCcw className="h-4 w-4" aria-hidden />
                重置
              </Button>
            </div>
          </form>
        </CardContent>
      </Card>

      <Card className="w-full overflow-hidden">
        <div className="flex flex-wrap items-center justify-between gap-3 border-b border-border px-4 py-3">
          <div className="flex items-center gap-2 text-sm">
            <h2 className="font-semibold">计划列表</h2>
            <span className="text-xs text-muted-foreground">
              共 {total.toLocaleString('en-US')} 条
              {listQuery.isFetching ? (
                <Loader2 className="ml-1.5 inline h-3.5 w-3.5 animate-spin align-[-2px]" aria-hidden />
              ) : null}
            </span>
            {hasFilters ? (
              <span className="inline-flex items-center gap-1 rounded-full bg-secondary px-2 py-0.5 text-[11px] text-muted-foreground">
                已筛选
                <button
                  type="button"
                  aria-label="清除筛选"
                  className="rounded-full p-0.5 hover:bg-background"
                  onClick={resetFilters}
                >
                  <X className="h-3 w-3" aria-hidden />
                </button>
              </span>
            ) : null}
          </div>
          <div className="flex flex-wrap items-center gap-2">
            {selectedForCompare.length > 0 ? (
              <Button
                type="button"
                variant="ghost"
                size="sm"
                className="h-9 text-xs text-muted-foreground"
                onClick={() => setSelectedForCompare([])}
              >
                <X className="h-3.5 w-3.5" aria-hidden />
                清除选择
              </Button>
            ) : null}
            <Button
              type="button"
              variant="outline"
              className="h-9 px-3.5"
              disabled={selectedForCompare.length !== 2}
              title={
                selectedForCompare.length === 2
                  ? '对比所选两份计划'
                  : '请勾选两份已计算或已归档的计划进行对比'
              }
              onClick={compareSelected}
            >
              <GitCompareArrows className="h-4 w-4" aria-hidden />
              对比所选
              {selectedForCompare.length > 0 ? ` (${selectedForCompare.length}/2)` : ''}
            </Button>
            {canCreate ? (
              <>
                <Link
                  to="/plans/batch"
                  className="inline-flex h-9 items-center justify-center gap-2 rounded-md border border-input bg-card px-3.5 text-sm font-medium transition-colors hover:bg-secondary"
                >
                  <ListPlus className="h-4 w-4" aria-hidden />
                  批量计算
                </Link>
                <Link
                  to="/plans/new"
                  className="inline-flex h-9 items-center justify-center gap-2 rounded-md bg-primary px-3.5 text-sm font-medium text-primary-foreground shadow-sm transition-colors hover:bg-primary/90"
                >
                  <Plus className="h-4 w-4" aria-hidden />
                  新建飞行计划
                </Link>
              </>
            ) : null}
          </div>
        </div>

        {listQuery.isLoading ? (
          <div className="space-y-2 p-4">
            {Array.from({ length: 6 }).map((_, index) => (
              <div key={index} className="h-11 animate-pulse rounded-md bg-secondary/60" />
            ))}
          </div>
        ) : listQuery.isError ? (
          <div className="flex flex-col items-center gap-3 px-4 py-12 text-center">
            <p className="text-sm font-medium text-destructive">
              {resolveApiError(listQuery.error, '加载计划库失败')}
            </p>
            <p className="text-xs text-muted-foreground">请检查网络或稍后重试。</p>
            <Button variant="outline" size="sm" onClick={() => void listQuery.refetch()}>
              <RefreshCw className="h-3.5 w-3.5" aria-hidden />
              重新加载
            </Button>
          </div>
        ) : items.length === 0 ? (
          <div className="flex flex-col items-center gap-3 px-4 py-14 text-center">
            <FilePlus2 className="h-9 w-9 text-muted-foreground/60" aria-hidden />
            {hasFilters || draft.q ? (
              <>
                <div>
                  <p className="text-sm font-medium">无匹配结果</p>
                  <p className="mt-1 text-xs text-muted-foreground">
                    当前筛选条件下没有飞行计划，试试调整或重置筛选。
                  </p>
                </div>
                <Button variant="outline" size="sm" onClick={resetFilters}>
                  <RotateCcw className="h-3.5 w-3.5" aria-hidden />
                  重置筛选
                </Button>
              </>
            ) : (
              <>
                <div>
                  <p className="text-sm font-medium">还没有飞行计划</p>
                  <p className="mt-1 text-xs text-muted-foreground">
                    从新建向导开始创建第一个飞行计划。
                  </p>
                </div>
                {canCreate ? (
                  <Link
                    to="/plans/new"
                    className="inline-flex h-9 items-center justify-center gap-2 rounded-md bg-primary px-4 text-sm font-medium text-primary-foreground transition-colors hover:bg-primary/90"
                  >
                    <Plus className="h-4 w-4" aria-hidden />
                    新建飞行计划
                  </Link>
                ) : null}
              </>
            )}
          </div>
        ) : (
          <div className="w-full overflow-x-auto">
            <table className="w-full min-w-[1020px] text-sm">
              <thead className="bg-secondary/50 text-left text-xs text-muted-foreground">
                <tr>
                  <th className="w-10 px-3 py-2.5 font-medium">
                    <span className="sr-only">选择对比</span>
                  </th>
                  <th className="whitespace-nowrap px-3 py-2.5 font-medium">计划号</th>
                  <th className="whitespace-nowrap px-3 py-2.5 font-medium">航线</th>
                  <th className="whitespace-nowrap px-3 py-2.5 font-medium">机型 / 机号</th>
                  <th className="whitespace-nowrap px-3 py-2.5 font-medium">ETD（{tzLabel}）</th>
                  <th className="whitespace-nowrap px-3 py-2.5 font-medium">状态</th>
                  <th className="whitespace-nowrap px-3 py-2.5 font-medium">创建人 / 时间（{tzLabel}）</th>
                  <th className="whitespace-nowrap px-3 py-2.5 text-right font-medium">操作</th>
                </tr>
              </thead>
              <tbody>
                {items.map((plan) => {
                  const compareChecked = selectedForCompare.includes(plan.id);
                  const compareDisabled =
                    plan.status === 'DRAFT' ||
                    (!compareChecked && selectedForCompare.length >= 2);
                  return (
                  <tr
                    key={plan.id}
                    className="border-t border-border/70 align-middle transition-colors hover:bg-secondary/20"
                  >
                    <td className="px-3 py-3">
                      <input
                        type="checkbox"
                        className="h-4 w-4 accent-primary disabled:cursor-not-allowed disabled:opacity-40"
                        aria-label={
                          plan.status === 'DRAFT'
                            ? `${plan.planNo} 为草稿，无法对比`
                            : `选择 ${plan.planNo} 用于对比`
                        }
                        title={
                          plan.status === 'DRAFT'
                            ? '草稿尚未计算，无法对比'
                            : compareDisabled
                              ? '最多选择两份计划进行对比'
                              : '选择用于对比'
                        }
                        checked={compareChecked}
                        disabled={compareDisabled}
                        onChange={() => toggleCompare(plan.id)}
                      />
                    </td>
                    <td className="whitespace-nowrap px-3 py-3">
                      <Link
                        to={`/plans/${plan.id}`}
                        className="font-mono text-xs font-semibold hover:underline"
                      >
                        {plan.planNo}
                      </Link>
                      <span className="ml-2 rounded bg-secondary px-1.5 py-0.5 text-[10px] text-muted-foreground">
                        v{plan.version}
                      </span>
                    </td>
                    <td className="whitespace-nowrap px-3 py-3 font-medium">
                      <span className="inline-flex items-center gap-1.5">
                        {plan.origin}
                        <span className="text-muted-foreground">→</span>
                        {plan.destination}
                      </span>
                    </td>
                    <td className="whitespace-nowrap px-3 py-3">
                      <span className="font-mono text-xs">{plan.aircraftType}</span>
                      <span className="ml-2 text-xs text-muted-foreground">
                        {plan.registration || '—'}
                      </span>
                    </td>
                    <td className="whitespace-nowrap px-3 py-3 text-xs tabular-nums text-muted-foreground">
                      {formatUtc(plan.etdUtc)}
                    </td>
                    <td className="px-3 py-3">
                      <PlanStatusBadge status={plan.status} />
                    </td>
                    <td className="whitespace-nowrap px-3 py-3 text-xs">
                      <div>{plan.createdBy || '—'}</div>
                      <div className="mt-0.5 tabular-nums text-muted-foreground">
                        {formatUtc(plan.createdAt)}
                      </div>
                    </td>
                    <td className="px-3 py-3">
                      <div className="flex flex-nowrap items-center justify-end gap-0.5 whitespace-nowrap">
                        <Link
                          to={`/plans/${plan.id}`}
                          title="查看计划"
                          aria-label={`查看 ${plan.planNo}`}
                          className="inline-flex h-7 w-7 items-center justify-center rounded text-muted-foreground transition-colors hover:bg-secondary hover:text-foreground"
                        >
                          <Eye className="h-3.5 w-3.5" aria-hidden />
                        </Link>
                        {canUpdate && plan.status === 'CALCULATED' ? (
                          <button
                            type="button"
                            title="重算"
                            aria-label={`重算 ${plan.planNo}`}
                            className="inline-flex h-7 w-7 items-center justify-center rounded text-muted-foreground transition-colors hover:bg-secondary hover:text-foreground"
                            onClick={() => setConfirmTarget({ type: 'recalc', plan })}
                          >
                            <Calculator className="h-3.5 w-3.5" aria-hidden />
                          </button>
                        ) : null}
                        {canCreate ? (
                          <Link
                            to={`/plans/new?copyFrom=${encodeURIComponent(plan.id)}`}
                            title="复制为新计划"
                            aria-label={`复制 ${plan.planNo}`}
                            className="inline-flex h-7 w-7 items-center justify-center rounded text-muted-foreground transition-colors hover:bg-secondary hover:text-foreground"
                          >
                            <Copy className="h-3.5 w-3.5" aria-hidden />
                          </Link>
                        ) : null}
                        {canExport && plan.status === 'CALCULATED' ? (
                          <>
                            <button
                              type="button"
                              title="导出 OFP HTML"
                              aria-label={`导出 ${plan.planNo} 的 OFP HTML`}
                              disabled={exportingKey !== null}
                              className="inline-flex h-7 w-7 items-center justify-center rounded text-muted-foreground transition-colors hover:bg-secondary hover:text-foreground disabled:opacity-50"
                              onClick={() => void handleExport(plan, 'html')}
                            >
                              {exportingKey === `${plan.id}-html` ? (
                                <Loader2 className="h-3.5 w-3.5 animate-spin" aria-hidden />
                              ) : (
                                <FileText className="h-3.5 w-3.5" aria-hidden />
                              )}
                            </button>
                            <button
                              type="button"
                              title="导出 OFP PDF"
                              aria-label={`导出 ${plan.planNo} 的 OFP PDF`}
                              disabled={exportingKey !== null}
                              className="inline-flex h-7 w-7 items-center justify-center rounded text-muted-foreground transition-colors hover:bg-secondary hover:text-foreground disabled:opacity-50"
                              onClick={() => void handleExport(plan, 'pdf')}
                            >
                              {exportingKey === `${plan.id}-pdf` ? (
                                <Loader2 className="h-3.5 w-3.5 animate-spin" aria-hidden />
                              ) : (
                                <FileDown className="h-3.5 w-3.5" aria-hidden />
                              )}
                            </button>
                          </>
                        ) : null}
                        {canDelete && plan.status !== 'ARCHIVED' ? (
                          <button
                            type="button"
                            title={plan.status === 'DRAFT' ? '删除草稿' : '归档计划'}
                            aria-label={
                              plan.status === 'DRAFT'
                                ? `删除 ${plan.planNo}`
                                : `归档 ${plan.planNo}`
                            }
                            className={`inline-flex h-7 w-7 items-center justify-center rounded transition-colors hover:bg-secondary ${
                              plan.status === 'DRAFT'
                                ? 'text-destructive'
                                : 'text-muted-foreground hover:text-foreground'
                            }`}
                            onClick={() => setConfirmTarget({ type: 'delete', plan })}
                          >
                            {plan.status === 'DRAFT' ? (
                              <Trash2 className="h-3.5 w-3.5" aria-hidden />
                            ) : (
                              <Archive className="h-3.5 w-3.5" aria-hidden />
                            )}
                          </button>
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

        {items.length > 0 && !listQuery.isError ? (
          <div className="flex flex-wrap items-center justify-between gap-3 border-t border-border px-4 py-3 text-xs text-muted-foreground">
            <div className="flex items-center gap-2">
              <span>
                第 <span className="font-medium text-foreground">{page}</span> / {totalPages} 页 · 共{' '}
                {total.toLocaleString('en-US')} 条
              </span>
              <label htmlFor="plans-size" className="ml-1 inline-flex items-center gap-1.5">
                每页
                <Select
                  id="plans-size"
                  className="h-8 w-20 py-1 text-xs"
                  value={size}
                  onChange={(event) => updatePage(1, parseSize(event.target.value))}
                >
                  {PAGE_SIZES.map((option) => (
                    <option key={option} value={option}>
                      {option} 条
                    </option>
                  ))}
                </Select>
              </label>
            </div>
            <div className="flex items-center gap-2">
              <Button
                variant="outline"
                size="sm"
                disabled={page <= 1 || listQuery.isFetching}
                onClick={() => updatePage(page - 1)}
              >
                <ChevronLeft className="h-3.5 w-3.5" aria-hidden />
                上一页
              </Button>
              <Button
                variant="outline"
                size="sm"
                disabled={page >= totalPages || listQuery.isFetching}
                onClick={() => updatePage(page + 1)}
              >
                下一页
                <ChevronRight className="h-3.5 w-3.5" aria-hidden />
              </Button>
            </div>
          </div>
        ) : null}
      </Card>

      <ConfirmDialog
        open={confirmTarget !== null}
        title={
          confirmTarget?.type === 'recalc'
            ? '重新计算并生成新版本'
            : confirmTarget?.plan.status === 'DRAFT'
              ? '删除草稿'
              : '归档计划'
        }
        description={
          confirmTarget?.type === 'recalc'
            ? `将对计划 ${confirmTarget.plan.planNo} 重新计算并生成新版本快照，同时消耗 1 次计算配额。`
            : confirmTarget?.type === 'delete'
              ? confirmTarget.plan.status === 'DRAFT'
                ? `删除草稿 ${confirmTarget.plan.planNo} 后不可恢复。`
                : `归档后计划 ${confirmTarget.plan?.planNo ?? ''} 将变为只读，不再参与重算。`
              : ''
        }
        confirmLabel={
          confirmTarget?.type === 'recalc'
            ? '确认重算'
            : confirmTarget?.plan.status === 'DRAFT'
              ? '确认删除'
              : '确认归档'
        }
        tone={
          confirmTarget?.type === 'delete' && confirmTarget.plan.status === 'DRAFT'
            ? 'destructive'
            : 'default'
        }
        busy={confirmBusy}
        onCancel={() => {
          if (!confirmBusy) setConfirmTarget(null);
        }}
        onConfirm={() => {
          if (!confirmTarget) return;
          if (confirmTarget.type === 'recalc') {
            recalcMutation.mutate(confirmTarget.plan);
          } else {
            deleteMutation.mutate(confirmTarget.plan);
          }
        }}
      />
    </div>
  );
}
