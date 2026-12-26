import { useEffect, useRef, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useNavigate } from 'react-router-dom';
import { Bell, CheckCheck, Loader2, RefreshCw } from 'lucide-react';
import {
  listNotifications,
  readAllNotifications,
  readNotification,
  type Notification,
} from '@aerotally/api-client';
import { useFormatUtc } from '@/lib/format';
import { cn } from '@/lib/utils';

const QUERY_KEY = ['notifications'] as const;

export function NotificationBell(): JSX.Element {
  const formatUtc = useFormatUtc();
  const [open, setOpen] = useState(false);
  const containerRef = useRef<HTMLDivElement | null>(null);
  const queryClient = useQueryClient();
  const navigate = useNavigate();

  const notificationsQuery = useQuery({
    queryKey: [...QUERY_KEY, { page: 1, size: 10 }],
    queryFn: async () => {
      const response = await listNotifications({ page: 1, size: 10 });
      return (
        response.data ?? { items: [], page: 1, size: 10, total: 0, unreadCount: 0 }
      );
    },
    refetchInterval: 30_000,
  });

  useEffect(() => {
    if (!open) return;
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') setOpen(false);
    };
    document.addEventListener('keydown', onKeyDown);
    return () => document.removeEventListener('keydown', onKeyDown);
  }, [open]);

  const invalidate = () => queryClient.invalidateQueries({ queryKey: QUERY_KEY });

  const readOneMutation = useMutation({
    mutationFn: (id: string) => readNotification(id),
    onSuccess: invalidate,
  });

  const readAllMutation = useMutation({
    mutationFn: () => readAllNotifications(),
    onSuccess: invalidate,
  });

  const unreadCount = notificationsQuery.data?.unreadCount ?? 0;
  const items = notificationsQuery.data?.items ?? [];

  const onSelect = (item: Notification) => {
    if (!item.read) {
      readOneMutation.mutate(item.id);
    }
    if (item.resourceType === 'flight_plan' && item.resourceId) {
      setOpen(false);
      navigate(`/plans/${item.resourceId}`);
    }
  };

  return (
    <div className="relative" ref={containerRef}>
      <button
        type="button"
        aria-label={unreadCount > 0 ? `通知（${unreadCount} 条未读）` : '通知'}
        aria-expanded={open}
        aria-haspopup="dialog"
        onClick={() => setOpen((value) => !value)}
        className={cn(
          'relative inline-flex h-9 w-9 items-center justify-center rounded-md border border-input bg-background text-foreground transition-colors hover:bg-secondary',
          open && 'bg-secondary',
        )}
      >
        <Bell className="h-4 w-4" aria-hidden />
        {unreadCount > 0 ? (
          <span className="absolute -right-1 -top-1 flex h-4 min-w-4 items-center justify-center rounded-full bg-destructive px-1 text-[10px] font-semibold leading-none text-destructive-foreground">
            {unreadCount > 99 ? '99+' : unreadCount}
          </span>
        ) : null}
      </button>

      {open ? (
        <>
          <button
            type="button"
            aria-label="关闭通知面板"
            className="fixed inset-0 z-40 cursor-default"
            onClick={() => setOpen(false)}
          />
          <div
            role="dialog"
            aria-label="通知中心"
            className="absolute right-0 top-full z-50 mt-2 w-[min(22rem,calc(100vw-2rem))] overflow-hidden rounded-lg border border-border bg-card shadow-lg"
          >
            <div className="flex items-center justify-between gap-2 border-b border-border px-4 py-3">
              <div>
                <p className="text-sm font-semibold">通知中心</p>
                <p className="text-[11px] text-muted-foreground">
                  {unreadCount > 0 ? `${unreadCount} 条未读` : '全部已读'}
                </p>
              </div>
              <button
                type="button"
                className="inline-flex items-center gap-1 rounded-md px-2 py-1 text-xs text-muted-foreground transition-colors hover:bg-secondary hover:text-foreground disabled:cursor-not-allowed disabled:opacity-50"
                disabled={unreadCount === 0 || readAllMutation.isPending}
                onClick={() => readAllMutation.mutate()}
              >
                {readAllMutation.isPending ? (
                  <Loader2 className="h-3.5 w-3.5 animate-spin" aria-hidden />
                ) : (
                  <CheckCheck className="h-3.5 w-3.5" aria-hidden />
                )}
                全部已读
              </button>
            </div>

            <div className="max-h-[22rem] overflow-y-auto">
              {notificationsQuery.isLoading ? (
                <div className="flex items-center justify-center gap-2 px-4 py-10 text-xs text-muted-foreground">
                  <Loader2 className="h-4 w-4 animate-spin" aria-hidden />
                  正在加载通知…
                </div>
              ) : notificationsQuery.isError ? (
                <div className="flex flex-col items-center gap-2 px-4 py-8 text-center">
                  <p className="text-xs text-destructive">加载通知失败</p>
                  <button
                    type="button"
                    className="inline-flex items-center gap-1 rounded-md border border-input px-2.5 py-1 text-xs transition-colors hover:bg-secondary"
                    onClick={() => void notificationsQuery.refetch()}
                  >
                    <RefreshCw className="h-3 w-3" aria-hidden />
                    重试
                  </button>
                </div>
              ) : items.length === 0 ? (
                <div className="flex flex-col items-center gap-2 px-4 py-10 text-center">
                  <Bell className="h-7 w-7 text-muted-foreground/50" aria-hidden />
                  <p className="text-xs text-muted-foreground">暂无通知</p>
                </div>
              ) : (
                <ul className="divide-y divide-border/70">
                  {items.map((item) => (
                    <li key={item.id}>
                      <button
                        type="button"
                        className={cn(
                          'flex w-full items-start gap-2.5 px-4 py-3 text-left transition-colors hover:bg-secondary/40',
                          !item.read && 'bg-primary/5',
                        )}
                        onClick={() => onSelect(item)}
                      >
                        <span
                          className={cn(
                            'mt-1.5 h-2 w-2 shrink-0 rounded-full',
                            item.read ? 'bg-border' : 'bg-primary',
                          )}
                          aria-hidden
                        />
                        <span className="min-w-0 flex-1">
                          <span className="flex items-baseline justify-between gap-2">
                            <span
                              className={cn(
                                'truncate text-sm',
                                item.read ? 'text-muted-foreground' : 'font-medium text-foreground',
                              )}
                            >
                              {item.title}
                            </span>
                            <span className="shrink-0 text-[10px] tabular-nums text-muted-foreground">
                              {formatUtc(item.createdAt)}
                            </span>
                          </span>
                          <span className="mt-0.5 line-clamp-2 block text-xs leading-relaxed text-muted-foreground">
                            {item.body}
                          </span>
                        </span>
                      </button>
                    </li>
                  ))}
                </ul>
              )}
            </div>
          </div>
        </>
      ) : null}
    </div>
  );
}
