import {
  getFlightPlanOfp,
  type flightplanModels,
} from '@aerotally/api-client';

export async function exportOfp(
  planId: string,
  planNo: string,
  format: flightplanModels.GetFlightPlanOfpFormat,
  version?: number,
): Promise<void> {
  const blob = await getFlightPlanOfp(planId, { format, ...(version ? { version } : {}) });
  const url = URL.createObjectURL(blob);
  if (format === 'html') {
    const opened = window.open(url, '_blank', 'noopener,noreferrer');
    if (!opened) {
      triggerDownload(url, `OFP-${planNo}.html`);
    }
    window.setTimeout(() => URL.revokeObjectURL(url), 60_000);
    return;
  }
  triggerDownload(url, `OFP-${planNo}.pdf`);
  window.setTimeout(() => URL.revokeObjectURL(url), 5_000);
}

function triggerDownload(url: string, filename: string): void {
  const anchor = document.createElement('a');
  anchor.href = url;
  anchor.download = filename;
  document.body.appendChild(anchor);
  anchor.click();
  anchor.remove();
}
