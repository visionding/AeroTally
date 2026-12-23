import { cn } from '@/lib/utils';
import { planStatusClass, planStatusLabel } from '@/lib/format';

export function PlanStatusBadge({ status, className }: { status: string; className?: string }): JSX.Element {
  return (
    <span
      className={cn(
        'inline-flex items-center whitespace-nowrap rounded-full border px-2.5 py-0.5 text-xs font-medium',
        planStatusClass(status),
        className,
      )}
    >
      {planStatusLabel(status)}
    </span>
  );
}

export function Pill({
  children,
  tone = 'neutral',
  className,
}: {
  children: React.ReactNode;
  tone?: 'neutral' | 'success' | 'warning' | 'danger' | 'info';
  className?: string;
}): JSX.Element {
  const tones: Record<string, string> = {
    neutral: 'border-border bg-secondary/70 text-secondary-foreground',
    success: 'border-success/30 bg-success/10 text-success',
    warning: 'border-warning/40 bg-warning/10 text-warning',
    danger: 'border-destructive/30 bg-destructive/10 text-destructive',
    info: 'border-accent/40 bg-accent/10 text-foreground',
  };
  return (
    <span
      className={cn(
        'inline-flex items-center whitespace-nowrap rounded-full border px-2.5 py-0.5 text-xs font-medium',
        tones[tone],
        className,
      )}
    >
      {children}
    </span>
  );
}
