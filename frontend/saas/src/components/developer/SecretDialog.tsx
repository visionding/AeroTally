import { useEffect, useState } from 'react';
import { Check, Copy, KeyRound, ShieldAlert, X } from 'lucide-react';
import { toast } from 'sonner';
import { Alert } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';

export function SecretDialog({
  title,
  description,
  secret,
  testId,
  onClose,
}: {
  title: string;
  description: string;
  secret: string;
  testId: string;
  onClose: () => void;
}): JSX.Element {
  const [copied, setCopied] = useState(false);

  useEffect(() => {
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') onClose();
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [onClose]);

  const copy = async () => {
    try {
      await navigator.clipboard.writeText(secret);
      setCopied(true);
      toast.success('已复制到剪贴板');
      window.setTimeout(() => setCopied(false), 2000);
    } catch {
      toast.error('复制失败，请手动选择并复制');
    }
  };

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-ink/40 p-4"
      onMouseDown={(event) => {
        if (event.target === event.currentTarget) onClose();
      }}
    >
      <div
        role="dialog"
        aria-modal="true"
        aria-labelledby="secret-dialog-title"
        className="w-full max-w-lg rounded-lg border border-border bg-card shadow-xl"
      >
        <div className="flex items-start justify-between gap-4 border-b border-border px-6 py-4">
          <div className="flex items-start gap-3">
            <span className="mt-0.5 flex h-9 w-9 shrink-0 items-center justify-center rounded-md bg-secondary text-secondary-foreground">
              <KeyRound className="h-4 w-4" aria-hidden />
            </span>
            <div>
              <h2 id="secret-dialog-title" className="text-base font-semibold">
                {title}
              </h2>
              <p className="mt-0.5 text-xs text-muted-foreground">{description}</p>
            </div>
          </div>
          <button
            type="button"
            aria-label="关闭弹窗"
            className="rounded p-1 text-muted-foreground transition-colors hover:bg-secondary hover:text-foreground"
            onClick={onClose}
          >
            <X className="h-4 w-4" aria-hidden />
          </button>
        </div>
        <div className="space-y-4 px-6 py-5">
          <Alert variant="warning" className="flex items-start gap-2 text-xs">
            <ShieldAlert className="mt-0.5 h-4 w-4 shrink-0" aria-hidden />
            <span>该明文密钥仅展示这一次，关闭后将无法再次查看，请立即复制并妥善保存。</span>
          </Alert>
          <div className="flex items-center gap-2">
            <code
              data-testid={testId}
              className="block min-w-0 flex-1 select-all break-all rounded-md border border-border bg-secondary/50 px-3 py-2.5 font-mono text-xs"
            >
              {secret}
            </code>
            <Button type="button" variant="outline" className="h-10 shrink-0" onClick={() => void copy()}>
              {copied ? <Check className="h-4 w-4" aria-hidden /> : <Copy className="h-4 w-4" aria-hidden />}
              {copied ? '已复制' : '复制'}
            </Button>
          </div>
        </div>
        <div className="flex justify-end border-t border-border px-6 py-4">
          <Button type="button" onClick={onClose}>
            我已保存
          </Button>
        </div>
      </div>
    </div>
  );
}
